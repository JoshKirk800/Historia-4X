package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion

/**
 * Assigns each `Strength` effect to the one VP promotion field that reads it, from the effect's raw conditional text.
 * CvUnit::AI_promotionValue scores the promotion's own columns and adds the unit's stored sums of the same columns
 * (V:CvUnit.cpp:32167-32644); the stored sums are made by CvUnit::setPromotionActive (V:CvUnit.cpp:27994-28189).
 * Each column is read by a different strength function and plot, so a conditional is mapped only when Historia's
 * condition and VP's getter agree on who attacks, whom and what is tested:
 *
 * - exact: no condition (combatPercent), `when attacking`, `when defending`, `when making a ranged attack`,
 *   `vs units above half health` and `vs units at or below half health` alone, `vs [Wounded] units` and `vs cities`
 *   with `when attacking`, and `vs fully healed units` (attackFullyHealedMod, added to the attack strength only against a unit with no
 *   damage, V:CvUnit.cpp:16771,17461; Historia's condition is true only for an attack on a fully healed unit, never against a city).
 *   VP applies attackWounded and cityAttack only when attacking (V:CvUnit.cpp:16597-16803,
 *   V:CvUnit.cpp:17450-17467, 17547-17556). Bare promotion `vs` conditions also apply while defending in Historia, but become
 *   attack-only behind `promotionStrengthColumnsLikeVp`; the half-health pair follows the attacked unit's damage in both engines.
 * - open/rough: with `promotionTerrainCombatLikeVp`, map to each affected attack or defense field; live combat uses
 *   VP's see-through plot flag and excludes city targets. Without that switch, these fields remain unprojectable.
 * - friendly and outside-friendly: `promotionTerritoryCombatLikeVp` uses VP's melee battle plot and ranged source plot;
 *   friendly attack-only uses the source plot. Direction-restricted outside-friendly or defense-only friendly effects remain unrepresented
 *   because VP's corresponding stored columns cannot express them (V:CvUnit.cpp:16414-16417, 16729-16730, 17287-17292, 17311-17314).
 * - other projector: terrain, feature, unit-class and domain strength, decided by those projectors.
 * - unknown: any other shape; every strength field that sums this effect stays unprojectable.
 *
 * An absent effect is a zero only where Historia could carry the effect, because the ruleset is the source of the
 * promotion data. A rejected shape is never summed into a neighbouring field.
 */
object PromotionStrengthClassifier {
    sealed class Slot {
        data class Exact(val field: String) : Slot()
        data class ExactFields(val fields: Set<String>) : Slot()
        data class Unrepresented(val fields: Set<String>, val reason: String) : Slot()
        object OtherProjector : Slot()
        /** An effect VP stores in a column its promotion scorer never reads; it is in no strength field. */
        object NotScored : Slot()
        /** VP's RoughFromMod, projected by its own field. */
        object RoughFrom : Slot()
        data class Unknown(val reason: String) : Slot()
    }

    private val versus = Regex("^vs \\[([^\\]]+)] units$")
    private val fighting = Regex("^when fighting in \\[([^\\]]+)] tiles$")
    private const val ATTACKING = "when attacking"
    private const val DEFENDING = "when defending"
    private const val RANGED = "when making a ranged attack"
    private const val ABOVE = "vs units above half health"
    private const val BELOW = "vs units at or below half health"
    private const val CITIES = "vs cities"
    private const val FULLY_HEALED = "vs fully healed units"
    private const val FROM_ROUGH = "when fighting from rough ground"
    private const val EMBARKED = "when [Embarked]"
    private const val STACKED_GENERAL = "when stacked with a [Great General] unit"

    private const val GROUND_REASON = "VP open and rough ground is a see-through plot flag, not Historia's Rough terrain, and VP leaves cities out"
    private const val LANDS_REASON = "VP tests the battle plot for melee and the shooter's own plot for ranged, Historia the attacked tile"
    private const val DEFENDING_REASON = "Historia applies this while defending against such an enemy, VP only when attacking"

    private fun ground(prefix: String, attacking: Boolean, defending: Boolean): Set<String> {
        return buildSet {
            if (!defending) { add("${prefix}Attack"); add("${prefix}RangedAttack") }
            if (!attacking) add("${prefix}Defense")
        }
    }

    private val friendlyLands = setOf("friendlyLandsModifier", "friendlyLandsAttackModifier")
    private val outsideLands = setOf("outsideFriendlyLands")

    fun classify(modifiers: List<String>, attackOnlyPromotion: Boolean = false, groundPromotion: Boolean = false,
                 territoryPromotion: Boolean = false): Slot {
        if (modifiers.isEmpty()) return Slot.Exact("combatPercent")
        if (modifiers.toSet().size != modifiers.size) return Slot.Unknown("Repeated condition")
        // OpenAttack/RoughAttack are melee-only; ranged ground attack has a separate VP column.
        if (modifiers.size == 2 && "when making a melee attack" in modifiers) {
            val terrain = modifiers.single { it != "when making a melee attack" }
            val field = when (terrain) {
                "when fighting in [Open terrain] tiles" -> "openAttack"
                "when fighting in [Rough terrain] tiles" -> "roughAttack"
                else -> null
            }
            if (field != null) return if (groundPromotion) Slot.Exact(field) else Slot.Unrepresented(setOf(field), GROUND_REASON)
        }
        val attacking = ATTACKING in modifiers
        val defending = DEFENDING in modifiers
        if (attacking && defending) return Slot.Unknown("Attack and defense together")
        val rest = modifiers.filter { it != ATTACKING && it != DEFENDING }
        if (rest.isEmpty()) return Slot.Exact(if (attacking) "attackMod" else "defenseMod")
        val condition = rest.singleOrNull() ?: return Slot.Unknown("More than one condition")
        val versusFilter = versus.matchEntire(condition)?.groupValues?.get(1)
        val fightFilter = fighting.matchEntire(condition)?.groupValues?.get(1)
        val plain = !attacking && !defending
        return when {
            condition == RANGED && plain -> Slot.Exact("rangedAttackModifier")
            condition == ABOVE && plain -> Slot.Exact("attackAboveHealth")
            condition == BELOW && plain -> Slot.Exact("attackBelowHealth")
            condition == FULLY_HEALED && !defending -> Slot.Exact("attackFullyHealedMod")
            condition == CITIES && (attacking || plain && attackOnlyPromotion) -> Slot.Exact("cityAttack")
            condition == CITIES -> Slot.Unknown("$CITIES: $DEFENDING_REASON")
            versusFilter == "Wounded" && (attacking || plain && attackOnlyPromotion) -> Slot.Exact("attackWounded")
            versusFilter == "Wounded" -> Slot.Unknown("vs [Wounded] units: $DEFENDING_REASON")
            // EmbarkDefenseModifier (V:CvUnit.cpp:28159, read in CvUnit::GetEmbarkedUnitDefense V:CvUnit.cpp:16956-16970) and
            // GreatGeneralCombatModifier (V:CvUnit.cpp:28236, read at V:CvUnit.cpp:16389-16392 and 17183-17186) are not read by
            // CvUnit::AI_promotionValue (V:CvUnit.cpp:32167-32644), so the scorer sees no strength column from them.
            condition == FROM_ROUGH && plain -> Slot.RoughFrom
            condition == EMBARKED && defending -> Slot.NotScored
            condition == STACKED_GENERAL && plain -> Slot.NotScored
            versusFilter != null -> Slot.OtherProjector
            fightFilter == "Open terrain" -> if (groundPromotion) Slot.ExactFields(ground("open", attacking, defending))
                else Slot.Unrepresented(ground("open", attacking, defending), GROUND_REASON)
            fightFilter == "Rough terrain" -> if (groundPromotion) Slot.ExactFields(ground("rough", attacking, defending))
                else Slot.Unrepresented(ground("rough", attacking, defending), GROUND_REASON)
            fightFilter == "Foreign Land" -> if (territoryPromotion && plain) Slot.Exact("outsideFriendlyLands")
                else Slot.Unrepresented(outsideLands, LANDS_REASON)
            fightFilter == "Friendly Land" -> if (territoryPromotion && !defending)
                Slot.Exact(if (attacking) "friendlyLandsAttackModifier" else "friendlyLandsModifier")
                else Slot.Unrepresented(friendlyLands, LANDS_REASON)
            fightFilter != null -> Slot.OtherProjector
            else -> Slot.Unknown("Unmapped condition $condition")
        }
    }

    /**
     * The exact [field] amounts by source, for the candidate field and its owned counterpart alike. Another field's effect is not
     * part of the sum and a rejected effect rejects the whole sum.
     */
    fun totals(effects: List<PromotionEffect>, field: String, attackOnlyPromotion: Boolean = false,
               groundPromotion: Boolean = false, territoryPromotion: Boolean = false): PromotionProjection<PromotionEffectTotals> =
        sumPromotionEffects(effects) { effect ->
            if (effect.template != UniqueType.Strength) return@sumPromotionEffects PromotionProjection.Value(null)
            val promotion = effect.source == PromotionEffectSource.CANDIDATE || effect.source == PromotionEffectSource.HELD_PROMOTION ||
                effect.source == PromotionEffectSource.STATUS
            when (val slot = classify(effect.modifiers, attackOnlyPromotion && promotion, groundPromotion && promotion,
                territoryPromotion && promotion)) {
                is Slot.Exact -> when {
                    slot.field != field -> PromotionProjection.Value(null)
                    else -> effect.parameters.singleOrNull()?.toIntOrNull()?.let { PromotionProjection.Value(it) }
                        ?: PromotionProjection.Unprojectable("Invalid Strength amount in ${effect.identity.historiaName}")
                }
                is Slot.ExactFields -> if (field !in slot.fields) PromotionProjection.Value(null)
                    else effect.parameters.singleOrNull()?.toIntOrNull()?.let { PromotionProjection.Value(it) }
                        ?: PromotionProjection.Unprojectable("Invalid Strength amount in ${effect.identity.historiaName}")
                is Slot.Unrepresented -> if (field in slot.fields)
                    PromotionProjection.Unprojectable("${slot.reason}: ${effect.text} in ${effect.identity.historiaName}")
                else PromotionProjection.Value(null)
                Slot.OtherProjector, Slot.NotScored, Slot.RoughFrom -> PromotionProjection.Value(null)
                is Slot.Unknown -> PromotionProjection.Unprojectable(
                    "Unmapped Strength modifiers in ${effect.identity.historiaName}: ${slot.reason}")
            }
        }

    fun total(effects: List<PromotionEffect>, field: String, attackOnlyPromotion: Boolean = false,
              groundPromotion: Boolean = false, territoryPromotion: Boolean = false): PromotionProjection<Int> =
        when (val result = totals(effects, field, attackOnlyPromotion, groundPromotion, territoryPromotion)) {
            is PromotionProjection.Value -> PromotionProjection.Value(result.value.total)
            is PromotionProjection.Unprojectable -> result
        }
}

/**
 * Dark candidate and owned VP combat counters read from raw effect metadata, not from the current fight
 * (CvUnit::AI_promotionValue V:CvUnit.cpp:32167-32644). Owned values are VP's stored sums, so civilization
 * effects, which grant no promotion, are left out (CvUnit::setPromotionActive V:CvUnit.cpp:27994-28189).
 *
 * Kill healing is the plain amount of both heal-after-kill uniques: VP's non-barbarian flag is not a scorer input
 * (CvUnitCombat::ApplyPostKillTraitEffects V:CvUnitCombat.cpp:4250-4353). Withdrawal chances add up like
 * CvUnit::getExtraWithdrawal (V:CvUnit.cpp:22879-22883) only where `withdrawLikeCivV` makes Historia roll once for the sum.
 * Flank attack is projected when `promotionStrengthColumnsLikeVp` makes the battle engine add the promotion's number to the per-unit base bonus
 * after subtracting opposing flank power (CvPlot::GetEffectiveFlankingBonus V:CvPlot.cpp:3869-3884). Without the switch it stays unprojectable.
 * Not built: fortified attack, ranged flank attack and the ranged defense column have no Historia effect, and nothing here
 * decides a fight.
 */
object PromotionCombatClassification {
    private fun coverage(result: PromotionProjection<*>): PromotionProjection<Unit> = when (result) {
        is PromotionProjection.Value -> PromotionProjection.Value(Unit)
        is PromotionProjection.Unprojectable -> result
    }

    private fun ownEffects(unit: MapUnit) =
        PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION }

    private class StrengthField(private val field: String) : PromotionFieldProjector<Int> {
        private fun total(unit: MapUnit, effects: List<PromotionEffect>): PromotionProjection<Int> {
            val constants = unit.civ.gameInfo.ruleset.modOptions.constants
            return PromotionStrengthClassifier.total(effects, field, constants.promotionStrengthColumnsLikeVp,
                constants.promotionTerrainCombatLikeVp, constants.promotionTerritoryCombatLikeVp)
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = total(unit, PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit) = total(unit, ownEffects(unit))
        override fun candidateCoverage(promotion: Promotion) =
            coverage(PromotionStrengthClassifier.total(PromotionEffectProvenance.candidate(promotion), field, true, true, true))
    }

    /** The amounts of [types] added up; a conditional on one of them has no mapping. */
    private class TypedAmount(private val types: Set<UniqueType>) : PromotionFieldProjector<Int> {
        private fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template !in types) continue
                if (effect.modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Unmapped ${effect.template} modifiers in ${effect.identity.historiaName}")
                total += effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid ${effect.template} amount in ${effect.identity.historiaName}")
            }
            return PromotionProjection.Value(total)
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = total(PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit) = total(ownEffects(unit))
        override fun candidateCoverage(promotion: Promotion) = coverage(total(PromotionEffectProvenance.candidate(promotion)))
    }

    /** VP's additive modifier is usable only while the battle engine uses the same flank arithmetic. */
    private object Flank : PromotionFieldProjector<Int> {
        private val amount = TypedAmount(setOf(UniqueType.FlankAttackBonus))
        private fun gated(unit: MapUnit, effects: List<PromotionEffect>, result: PromotionProjection<Int>): PromotionProjection<Int> = when {
            result !is PromotionProjection.Value || effects.none { it.template == UniqueType.FlankAttackBonus } -> result
            unit.civ.gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp -> result
            else -> PromotionProjection.Unprojectable("VP additive flanking requires promotionStrengthColumnsLikeVp")
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) =
            gated(unit, PromotionEffectProvenance.candidate(promotion), amount.candidate(unit, promotion))
        override fun own(unit: MapUnit) = gated(unit, ownEffects(unit), amount.own(unit))
        override fun candidateCoverage(promotion: Promotion) = amount.candidateCoverage(promotion)
    }

    /**
     * VP's RangedDefenseMod is a defense bonus against any ranged attack on a unit: CvUnit::GetMaxDefenseStrength (V:CvUnit.cpp:16829-16830) from
     * CvUnit::GetRangeCombatDamage (V:CvUnit.cpp:17742, also air strikes) and by a city in CvCity::rangeCombatUnitDefense (V:CvCity.cpp:33288). Historia's exact
     * `Strength <vs [Ranged] units> <when defending>` is the same test on every unit attacker; a city's bombardment counts only with
     * `promotionRangedDefenseLikeVp`. Every other effect belongs to another column.
     */
    private object RangedDefense : PromotionFieldProjector<Int> {
        const val FILTER = "vs [Ranged] units"
        fun isShape(effect: PromotionEffect) = effect.template == UniqueType.Strength && effect.modifiers.size == 2 &&
            FILTER in effect.modifiers && "when defending" in effect.modifiers

        private fun total(effects: List<PromotionEffect>, cities: Boolean?): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (!isShape(effect)) continue
                if (cities == false) return PromotionProjection.Unprojectable(
                    "Cities bombard like ranged attackers for VP's RangedDefenseMod only with promotionRangedDefenseLikeVp")
                total += effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid ranged defense amount in ${effect.identity.historiaName}")
            }
            return PromotionProjection.Value(total)
        }
        private fun cities(unit: MapUnit) = unit.civ.gameInfo.ruleset.modOptions.constants.promotionRangedDefenseLikeVp

        /** Historia's effect stands in for VP's column only where the two agree; a content difference stays unprojectable. */
        private fun agree(historia: PromotionProjection<Int>, vp: PromotionProjection<Int>, what: String): PromotionProjection<Int> {
            if (historia !is PromotionProjection.Value) return historia
            if (vp !is PromotionProjection.Value) return vp
            return if (historia.value == vp.value) historia
                else PromotionProjection.Unprojectable("Historia ranged defense ${historia.value} differs from VP's ${vp.value} for $what")
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = agree(
            total(PromotionEffectProvenance.candidate(promotion), cities(unit)),
            PromotionVpIdentityProjectors.candidateTotal(promotion) { it.rangedDefenseMod }, promotion.name)
        override fun own(unit: MapUnit) = agree(
            total(ownEffects(unit), cities(unit)), PromotionVpIdentityProjectors.ownTotal(unit) { it.rangedDefenseMod }, unit.name)
        override fun candidateCoverage(promotion: Promotion) = coverage(agree(
            total(PromotionEffectProvenance.candidate(promotion), null),
            PromotionVpIdentityProjectors.candidateTotal(promotion) { it.rangedDefenseMod }, promotion.name))
    }

    /**
     * VP's RoughFromMod (V:CvUnit.cpp:28222, scored at V:CvUnit.cpp:33412-33420): Historia's exact `Strength <when fighting from rough ground>`, which combat
     * reads with `promotionRoughFromLikeVp`. Like [RangedDefense], Historia's effect stands in for VP's column only where the two agree.
     */
    private object RoughFrom : PromotionFieldProjector<Int> {
        const val CONDITION = "when fighting from rough ground"
        private fun total(effects: List<PromotionEffect>, enabled: Boolean?): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template != UniqueType.Strength || effect.modifiers != listOf(CONDITION)) continue
                if (enabled == false) return PromotionProjection.Unprojectable("VP's RoughFromMod needs promotionRoughFromLikeVp")
                total += effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid rough from amount in ${effect.identity.historiaName}")
            }
            return PromotionProjection.Value(total)
        }
        private fun agree(historia: PromotionProjection<Int>, vp: PromotionProjection<Int>, what: String): PromotionProjection<Int> {
            if (historia !is PromotionProjection.Value) return historia
            if (vp !is PromotionProjection.Value) return vp
            return if (historia.value == vp.value) historia
                else PromotionProjection.Unprojectable("Historia rough from ${historia.value} differs from VP's ${vp.value} for $what")
        }
        private fun enabled(unit: MapUnit) = unit.civ.gameInfo.ruleset.modOptions.constants.promotionRoughFromLikeVp
        override fun candidate(unit: MapUnit, promotion: Promotion) = agree(
            total(PromotionEffectProvenance.candidate(promotion), enabled(unit)),
            PromotionVpIdentityProjectors.candidateTotal(promotion) { it.roughFromPercent }, promotion.name)
        override fun own(unit: MapUnit) = agree(
            total(ownEffects(unit), enabled(unit)), PromotionVpIdentityProjectors.ownTotal(unit) { it.roughFromPercent }, unit.name)
        override fun candidateCoverage(promotion: Promotion) = coverage(agree(
            total(PromotionEffectProvenance.candidate(promotion), null),
            PromotionVpIdentityProjectors.candidateTotal(promotion) { it.roughFromPercent }, promotion.name))
    }

    private val chance = Regex("^with \\[(\\d+)]% chance$")

    private object Withdrawal : PromotionFieldProjector<Int> {
        private fun read(effects: List<PromotionEffect>): PromotionProjection<Int?> {
            var total: Int? = null
            for (effect in effects) {
                if (effect.template != UniqueType.WithdrawsBeforeMeleeCombat) continue
                if (effect.modifiers.any { !chance.matches(it) } || effect.modifiers.size > 1)
                    return PromotionProjection.Unprojectable("Unmapped withdrawal modifiers in ${effect.identity.historiaName}")
                // A unique without a chance counts 100, as in Battle.getWithdrawBaseChance.
                total = (total ?: 0) + (effect.modifiers.singleOrNull()?.let { chance.matchEntire(it)!!.groupValues[1].toInt() } ?: 100)
            }
            return PromotionProjection.Value(total)
        }
        override fun candidate(unit: MapUnit, promotion: Promotion): PromotionProjection<Int> =
            when (val result = read(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Unprojectable -> result
                is PromotionProjection.Value -> when {
                    result.value == null -> PromotionProjection.Value(0)
                    unit.civ.gameInfo.ruleset.modOptions.constants.withdrawLikeCivV -> PromotionProjection.Value(result.value)
                    else -> PromotionProjection.Unprojectable("Withdrawal adds up chances like VP only with withdrawLikeCivV")
                }
            }
        override fun own(unit: MapUnit): PromotionProjection<Int> =
            PromotionProjection.Unprojectable("VP withdrawal chance is read from the candidate promotion")
        override fun candidateCoverage(promotion: Promotion) = coverage(read(PromotionEffectProvenance.candidate(promotion)))
    }

    private object IgnoreZoc : PromotionFieldProjector<Boolean> {
        private fun read(effects: List<PromotionEffect>, vpMapping: Boolean): PromotionProjection<Boolean> {
            var found = false
            for (effect in effects) {
                if (effect.template != UniqueType.IgnoresZOC && effect.template != UniqueType.IgnoresZocVpPromotion) continue
                if (effect.modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Unmapped ${effect.template} modifiers in ${effect.identity.historiaName}")
                if (effect.template == UniqueType.IgnoresZOC || vpMapping) found = true
            }
            return PromotionProjection.Value(found)
        }
        private fun mapping(unit: MapUnit) = unit.civ.gameInfo.ruleset.modOptions.constants.ignoreZocPromotionMappingLikeVp
        override fun candidate(unit: MapUnit, promotion: Promotion) = read(PromotionEffectProvenance.candidate(promotion), mapping(unit))
        override fun own(unit: MapUnit) = read(ownEffects(unit), mapping(unit))
        override fun candidateCoverage(promotion: Promotion) = coverage(read(PromotionEffectProvenance.candidate(promotion), true))
    }

    /** The exact `Strength <vs [Ranged] units> <when defending>` effect, which is VP's rangedDefenseMod. */
    fun isRangedDefense(effect: PromotionEffect) = RangedDefense.isShape(effect)

    fun strength(field: String): PromotionFieldProjector<Int> = StrengthField(field)

    private fun ownName(field: String) = "own" + field.replaceFirstChar(Char::uppercase)

    val projectors: Map<String, PromotionFieldProjector<*>> = buildMap {
        for (field in listOf("openAttack", "openRangedAttack", "openDefense", "roughAttack", "roughRangedAttack", "roughDefense",
            "outsideFriendlyLands", "attackAboveHealth", "attackBelowHealth", "attackWounded", "cityAttack",
            "friendlyLandsModifier", "friendlyLandsAttackModifier", "attackFullyHealedMod")) {
            val projector = StrengthField(field)
            put(field, projector)
            put(ownName(field), PromotionUnitContextField { projector.own(it) })
        }
        val killHeal = TypedAmount(setOf(UniqueType.HealsAfterKilling, UniqueType.HealsAfterKillingNonBarbarian))
        put("hpHealedIfDefeatEnemy", killHeal)
        put("ownHpHealedIfDefeatEnemy", PromotionUnitContextField { killHeal.own(it) })
        put("flankAttack", Flank)
        put("ownFlankAttack", PromotionUnitContextField { Flank.own(it) })
        put("ignoreZoc", IgnoreZoc)
        put("ownIgnoreZoc", PromotionUnitContextField { IgnoreZoc.own(it) })
        put("extraWithdrawal", Withdrawal)
        put("rangedDefenseMod", RangedDefense)
        put("roughFromPercent", RoughFrom)
        put("ownRoughFromPercent", PromotionUnitContextField { RoughFrom.own(it) })
    }
}
