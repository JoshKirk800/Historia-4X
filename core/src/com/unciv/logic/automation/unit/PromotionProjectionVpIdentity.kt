package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.models.ruleset.unit.VpPromotionIdentity

/**
 * The columns of VP's UnitPromotions that Historia has no effect for (V:CvUnit.cpp:32309 ranged defense, 32938-32940 heal on pillage, 33412-33415 rough from,
 * 33425 recon change, 33526 extra XP on kill, 33534 goody hut yield, 33612-33619 conditional promotions), read from the generator's identity metadata
 * ([VpPromotionIdentity]; `python -m rulegen vpidentity`).
 *
 * A promotion, unit or civilization that the generator identified with its Vox Populi types has a zero there exactly when none of its rows has a value; one
 * that is not identified (no metadata) is unknown. Historia would play a non-zero row as nothing, so a non-zero value is never projected either: the column
 * is unprojectable with the reason, because projecting VP's number would credit an effect that Historia's promotion does not have.
 *
 * A unit's own side is every promotion that VP would have on it: the held promotions and statuses, the unit's free promotions (Unit_FreePromotions) and the
 * promotions of its civilization's trait for its combat class (Trait_FreePromotionUnitCombats, Trait_FreePromotions). VP does not sum a type twice and
 * a zero stays zero, so the sources need no deduplication here.
 */
object PromotionVpIdentityProjectors {
    private class Source(val label: String, val entry: VpPromotionIdentity)

    private fun unidentified(what: String) = PromotionProjection.Unprojectable("$what has no Vox Populi promotion identity, so its columns Historia has no effect for are unknown")

    private fun candidateSources(promotion: Promotion): PromotionProjection<List<Source>> =
        promotion.vpTypes?.let { types -> PromotionProjection.Value(types.map { Source(promotion.name, it) }) }
            ?: unidentified("Promotion ${promotion.name}")

    private fun ownSources(unit: MapUnit): PromotionProjection<List<Source>> {
        val ruleset = unit.civ.gameInfo.ruleset
        val sources = ArrayList<Source>()
        val held = unit.promotions.getPromotions(sorted = true).toList() +
            unit.statusMap.keys.sorted().map { ruleset.unitPromotions[it] ?: return unidentified("Status $it") }
        for (promotion in held)
            sources += (promotion.vpTypes ?: return unidentified("Promotion ${promotion.name}")).map { Source(promotion.name, it) }
        sources += (unit.baseUnit.vpFreePromotions ?: return unidentified("Unit ${unit.baseUnit.name}")).map { Source(unit.baseUnit.name + " (free)", it) }
        val trait = unit.civ.nation.vpTraitPromotions ?: return unidentified("Civilization ${unit.civ.nation.name}")
        val combatClass = unit.baseUnit.vpCombatClass
        for (entry in trait) {
            if (entry.unitCombats.isNotEmpty() && (combatClass == null || combatClass == "NO_VP_COUNTERPART"))
                return PromotionProjection.Unprojectable("Unit ${unit.baseUnit.name} has no verified Vox Populi combat class for ${unit.civ.nation.name}'s trait promotion ${entry.type}")
            if (entry.unitCombats.isEmpty() || combatClass in entry.unitCombats) sources += Source(unit.civ.nation.name + " (trait)", entry)
        }
        return PromotionProjection.Value(sources)
    }

    private class Column<T>(
        private val reason: String,
        private val read: (VpPromotionIdentity) -> Int,
        private val zero: T,
        private val convert: (Int) -> T,
    ) : PromotionFieldProjector<T> {
        private fun fromSources(sources: PromotionProjection<List<Source>>): PromotionProjection<T> {
            val list = when (sources) {
                is PromotionProjection.Unprojectable -> return sources
                is PromotionProjection.Value -> sources.value
            }
            for (source in list) {
                val value = read(source.entry)
                if (value != 0) return PromotionProjection.Unprojectable("$reason; ${source.label} stands for ${source.entry.type}, ${convert(value)}")
            }
            return PromotionProjection.Value(zero)
        }

        override fun candidate(unit: MapUnit, promotion: Promotion) = fromSources(candidateSources(promotion))
        override fun own(unit: MapUnit) = fromSources(ownSources(unit))
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = when (val result = fromSources(candidateSources(promotion))) {
            is PromotionProjection.Value -> PromotionProjection.Value(Unit)
            is PromotionProjection.Unprojectable -> result
        }
    }

    private fun int(reason: String, read: (VpPromotionIdentity) -> Int): PromotionFieldProjector<Int> = Column(reason, read, 0) { it }
    private fun flag(reason: String, read: (VpPromotionIdentity) -> Boolean): PromotionFieldProjector<Boolean> =
        Column(reason, { if (read(it)) 1 else 0 }, false) { it != 0 }

    private const val HEAL_ON_PILLAGE = "Historia has no effect for VP's full heal on pillage (CvUnit::getPillageHealAmount, V:CvUnit.cpp:10388)"
    private const val ROUGH_FROM = "Historia has no effect for VP's RoughFromMod (CvUnit::setPromotionActive, V:CvUnit.cpp:28222)"
    private const val CONDITIONAL = "Historia has no conditional promotion: VP's minimum effective health and leadership requirement deactivate the promotion " +
        "(CvUnit::arePromotionConditionsFulfilled, V:CvUnit.cpp:27795-27817)"

    private val healOnPillage = flag(HEAL_ON_PILLAGE) { it.healOnPillage != 0 }
    private val roughFrom = int(ROUGH_FROM) { it.roughFromPercent }

    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "healOnPillage" to healOnPillage,
        "ownHealOnPillage" to PromotionUnitContextField { healOnPillage.own(it) },
        "roughFromPercent" to roughFrom,
        "ownRoughFromPercent" to PromotionUnitContextField { roughFrom.own(it) },
        "reconChange" to int("Historia has no effect for VP's air recon range change (V:CvUnit.cpp:28171)") { it.reconChange },
        "extraXpOnKill" to int("Historia has no effect for VP's extra XP on kill (CvPlayer::DoYieldsFromKill, V:CvPlayer.cpp:18412-18414)") { it.extraXpOnKill },
        "goodyHutYieldBonus" to int("Historia has no effect for VP's goody hut yield bonus (CvPlayer::receiveGoody, V:CvPlayer.cpp:12474)") { it.goodyHutYieldBonus },
        "rangedDefenseMod" to int(
            "VP's RangedDefenseMod applies when the attack is a ranged attack (CvUnit::GetMaxDefenseStrength, V:CvUnit.cpp:16829-16830) and when " +
                "a unit defends in GetMaxRangedCombatStrength (V:CvUnit.cpp:17603); Historia has only `vs [Ranged] units <when defending>`, " +
                "which tests the opponent's unit type, not the kind of attack") { it.rangedDefenseMod },
        "minEffectiveHealth" to int(CONDITIONAL) { it.minEffectiveHealth },
        "requiresLeadership" to flag(CONDITIONAL) { it.requiresLeadership != 0 },
        // CvPromotionEntry::IsConditionalPromotion (V:CvPromotionClasses.cpp:2896-2905)
        "isConditionalPromotion" to flag(CONDITIONAL) { it.minEffectiveHealth > 0 || it.requiresLeadership != 0 },
    )
}
