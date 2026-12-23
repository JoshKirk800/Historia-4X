package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion

/**
 * The tail columns of CvUnit::AI_promotionValue (V:CvUnit.cpp:33399-33610), read as the candidate's own column and the unit's stored
 * sum of it (CvUnit::setPromotionActive, V:CvUnit.cpp:28106-28252). Owned sums leave out civilization effects, which grant no promotion.
 *
 * A column is projected in one of three ways:
 * - a Historia unique carries it and its exact shape is read (golden age from kills, capital defense, XP from pillaging, no unit supply,
 *   the nearby enemy aura); a shape that is not exactly the generator's form for that column is unprojectable, never summed elsewhere;
 * - VP's pinned database and loader never populate it (see [inert]), so every promotion has zero or false there and Historia, whose
 *   ruleset is the source of the promotion data, has nothing to carry: those are projected as zero;
 * - VP's data does populate it and Historia has no effect for it: it is read from the generator's identity metadata in [PromotionVpIdentityProjectors]
 *   (rough from, recon change, extra XP on kill, goody hut yield, conditional promotions, heal on pillage, the ranged defense filter): zero where the
 *   Vox Populi type has none, unprojectable where it has a value or the object is not identified.
 *   The strength columns attack fortified, ranged flank, no adjacent unit, combat change, fortified modifier and City-State alliance strength have
 *   a Historia unique each (read behind `promotionStrengthColumnsLikeVp`) and are projected in [PromotionCombatProjectors] and here (ranged flank);
 *   so have the combat result columns tile damage, damage value and combat XP influence (behind `promotionCombatResultColumnsLikeVp`).
 *
 * `Strength` shaped columns (friendly lands, fully healed attack) are read by [PromotionStrengthClassifier], which also owns their
 * conditional shapes.
 */
object PromotionTailProjectors {
    private fun coverage(result: PromotionProjection<*>): PromotionProjection<Unit> = when (result) {
        is PromotionProjection.Value -> PromotionProjection.Value(Unit)
        is PromotionProjection.Unprojectable -> result
    }

    /**
     * A column that VP's pinned data and loader leave at zero: UnitPromotions has no row with a value for CityDefense, HillsAttack,
     * HillsDefense, OpenFromMod, MaxHitPointsModifier, GainsXPFromSpotting (this one also in Units), and CaptureDefeatedEnemyChance
     * and the VP CityDefense/HillsAttack/HillsDefense/OpenFromMod mods are not defined by the pinned SQL at all; the loader still reads
     * them (V:CvPromotionClasses.cpp:431,609-617). AdjacentMod, VsUnhappyMod, AdjacentEnemySapMovement and CombatModPerLevel are in the table
     * and no row has a value (V:CvPromotionClasses.cpp:581,647,650,681). A promotion that works on the same ground in Historia is VP's
     * terrain, feature or city column, which their own projectors decide.
     */
    private class Inert<T>(private val value: T) : PromotionFieldProjector<T> {
        override fun candidate(unit: MapUnit, promotion: Promotion) = PromotionProjection.Value(value)
        override fun own(unit: MapUnit) = PromotionProjection.Value(value)
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = PromotionProjection.Value(Unit)
    }

    private fun inert(): PromotionFieldProjector<Int> = Inert(0)

    private class Effects<T>(
        private val none: T,
        private val enabled: (MapUnit) -> Boolean = { true },
        private val read: (List<PromotionEffect>) -> PromotionProjection<T>,
    ) : PromotionFieldProjector<T> {
        private fun gated(unit: MapUnit, effects: List<PromotionEffect>): PromotionProjection<T> =
            when (val result = read(effects)) {
                is PromotionProjection.Unprojectable -> result
                is PromotionProjection.Value -> if (enabled(unit)) result else PromotionProjection.Value(none)
            }

        override fun candidate(unit: MapUnit, promotion: Promotion) = gated(unit, PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit) =
            gated(unit, PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })
        override fun candidateCoverage(promotion: Promotion) = coverage(read(PromotionEffectProvenance.candidate(promotion)))
    }

    private fun amountOf(effect: PromotionEffect): PromotionProjection<Int> =
        effect.parameters.firstOrNull()?.toIntOrNull()?.let { PromotionProjection.Value(it) }
            ?: PromotionProjection.Unprojectable("Invalid ${effect.template} amount in ${effect.identity.historiaName}")

    /** The plain amounts of [type]; a conditional has no VP mapping. */
    internal fun amounts(type: UniqueType) = { effects: List<PromotionEffect> ->
        var total = 0
        var failure: PromotionProjection.Unprojectable? = null
        for (effect in effects) {
            if (effect.template != type) continue
            if (effect.modifiers.isNotEmpty()) {
                failure = PromotionProjection.Unprojectable("Unmapped $type modifiers in ${effect.identity.historiaName}")
                break
            }
            when (val amount = amountOf(effect)) {
                is PromotionProjection.Unprojectable -> { failure = amount; break }
                is PromotionProjection.Value -> total += amount.value
            }
        }
        failure ?: PromotionProjection.Value(total)
    }

    internal fun flag(type: UniqueType) = { effects: List<PromotionEffect> ->
        val matching = effects.filter { it.template == type }
        val conditional = matching.firstOrNull { it.modifiers.isNotEmpty() }
        if (conditional != null)
            PromotionProjection.Unprojectable("Unmapped $type modifiers in ${conditional.identity.historiaName}")
        else PromotionProjection.Value(matching.isNotEmpty())
    }

    /**
     * VP's GoldenAgeValueFromKills is a stored sum (CvUnit::GetGoldenAgeValueFromKills, V:CvUnit.cpp:19276-19280). The generator writes it as
     * exactly `Earn [N]% of killed [Military] unit's [Strength] as [Golden Age points]`; the same unique with another stockpile is another
     * column, and with another filter or measure it is not this one.
     */
    private val goldenAge = { effects: List<PromotionEffect> ->
        var total = 0
        var failure: PromotionProjection.Unprojectable? = null
        for (effect in effects) {
            if (effect.template != UniqueType.KillUnitPlunder || effect.parameters.getOrNull(3) != "Golden Age points") continue
            if (effect.modifiers.isNotEmpty() || effect.parameters.getOrNull(1) != "Military" || effect.parameters.getOrNull(2) != "Strength") {
                failure = PromotionProjection.Unprojectable("Golden age from kills is not VP's form: ${effect.text} in ${effect.identity.historiaName}")
                break
            }
            when (val amount = amountOf(effect)) {
                is PromotionProjection.Unprojectable -> { failure = amount; break }
                is PromotionProjection.Value -> total += amount.value
            }
        }
        failure ?: PromotionProjection.Value(total)
    }

    /**
     * VP's single nearby enemy aura (V:CvUnit.cpp:28194-28195 for the stored column, CvUnit::GetReverseGreatGeneralModifier for its use).
     * The generator writes range 1 as `in adjacent [All] tiles` and a longer range as `within [N] tiles`, both for enemy [Military] units.
     * VP stores one modifier and one range, so two auras or any other filter is not representable.
     */
    private data class Aura(val mod: Int, val range: Int)

    private val aura = { effects: List<PromotionEffect> ->
        val found = effects.filter { it.template == UniqueType.StrengthForAdjacentEnemies || it.template == UniqueType.EnemyStrengthAura }
        when {
            found.isEmpty() -> PromotionProjection.Value(Aura(0, 0))
            found.size > 1 -> PromotionProjection.Unprojectable(
                "VP stores one nearby enemy aura, not ${found.size}: ${found.joinToString { it.identity.historiaName }}")
            else -> {
                val effect = found.single()
                val adjacent = effect.template == UniqueType.StrengthForAdjacentEnemies
                val range = if (adjacent) (if (effect.parameters.getOrNull(2) == "All") 1 else null) else effect.parameters.getOrNull(2)?.toIntOrNull()
                val mod = effect.parameters.firstOrNull()?.toIntOrNull()
                if (effect.modifiers.isNotEmpty() || effect.parameters.getOrNull(1) != "Military" || range == null || range < 1 || mod == null)
                    PromotionProjection.Unprojectable("Nearby enemy aura is not VP's form: ${effect.text} in ${effect.identity.historiaName}")
                else PromotionProjection.Value(Aura(mod, range))
            }
        }
    }

    private class AuraField(private val range: Boolean) : PromotionFieldProjector<Int> {
        private val reader = Effects(Aura(0, 0), read = aura)
        private fun pick(result: PromotionProjection<Aura>): PromotionProjection<Int> = when (result) {
            is PromotionProjection.Unprojectable -> result
            is PromotionProjection.Value -> PromotionProjection.Value(if (range) result.value.range else result.value.mod)
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = pick(reader.candidate(unit, promotion))
        override fun own(unit: MapUnit) = pick(reader.own(unit))
        override fun candidateCoverage(promotion: Promotion) = reader.candidateCoverage(promotion)
    }

    private val capital = Effects(0, read = amounts(UniqueType.StrengthNearCapital))
    private val noSupply = Effects(false, { it.civ.gameInfo.ruleset.modOptions.constants.unitSupplyLikeVp }, flag(UniqueType.NoUnitSupply))
    private val pillageXp = Effects(0, { it.civ.gameInfo.ruleset.modOptions.constants.pillageXpLikeVp }, amounts(UniqueType.XpFromPillaging))
    private val goldenAgeKills = Effects(0, read = goldenAge)

    /** VP's RangedFlankAttack count (CvUnit::IsRangedFlankAttack, V:CvUnit.cpp:28216); Historia reads the unique only with `promotionStrengthColumnsLikeVp`. */
    private val rangedFlank = Effects(false, { it.civ.gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp }, flag(UniqueType.RangedFlankAttack))

    /**
     * VP's AdjacentCityDefenseMod is a stored sum (CvUnit::GetAdjacentCityDefenseMod, V:CvUnit.cpp:18461-18465; setPromotionActive, 28038) that the
     * scorer reads as the candidate's column and the unit's own sum (V:CvUnit.cpp:32495-32503). Historia carries it as
     * `[N]% defense for this and adjacent cities`, which only [CityCombatant] reads, and only with `cityCombatLikeVp`; without that switch it has
     * no effect, so it counts as zero.
     */
    private val adjacentCity = Effects(0, { it.civ.gameInfo.ruleset.modOptions.constants.cityCombatLikeVp }, amounts(UniqueType.AdjacentCityDefenseModifier))

    val projectors: Map<String, PromotionFieldProjector<*>> = buildMap {
        for (field in listOf("openFromPercent", "cityDefensePercent", "hillsAttackPercent", "hillsDefensePercent")) {
            put(field, inert())
            put("own" + field.replaceFirstChar(Char::uppercase), PromotionUnitContextField { inert().own(it) })
        }
        put("maxHitPointsModifier", inert())
        put("captureDefeatedEnemyChance", inert())
        // L9a: the combat columns that VP's pinned data never populates (see [inert]) and the one stored sum Historia carries.
        for (field in listOf("adjacent", "vsUnhappy", "adjacentEnemySapMovement", "combatPerLevel")) put(field, inert())
        put("adjacentCityDefense", adjacentCity)
        put("ownAdjacentCityDefense", PromotionUnitContextField { adjacentCity.own(it) })
        put("gainsXpFromSpotting", Inert(false))
        put("ownGainsXpFromSpotting", PromotionUnitContextField { Inert(false).own(it) })
        put("rangedFlankAttack", rangedFlank)
        put("ownRangedFlankAttack", PromotionUnitContextField { rangedFlank.own(it) })
        put("goldenAgeValueFromKills", goldenAgeKills)
        put("capitalDefenseModifier", capital)
        put("ownCapitalDefenseModifier", PromotionUnitContextField { capital.own(it) })
        put("noSupply", noSupply)
        put("ownNoSupply", PromotionUnitContextField { noSupply.own(it) })
        put("xpFromPillaging", pillageXp)
        put("nearbyEnemyCombatMod", AuraField(range = false))
        put("nearbyEnemyCombatRange", AuraField(range = true))
    }
}
