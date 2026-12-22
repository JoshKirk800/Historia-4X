package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion

/**
 * Candidate promotion columns used by CvUnit::AI_promotionValue (V:CvUnit.cpp:32973-33113).
 * VP's amphibious and river getters are stored promotion counters; civilization-only uniques do not
 * grant those counters. Sight from terrain, movement-cost doubles, carrier filters, CannotBeIntercepted,
 * and health-scaled interception are separate behaviors, not multipliers of these raw promotion columns.
 * Land air defense and evasion exist only with their respective VP switches. Damage reduction is a
 * multiplicative legacy effect unless both air switches use the VP additive modifier.
 */
object PromotionMovementProjectors {
    private class Amount(
        private val type: UniqueType,
        private val sign: Int = 1,
        private val mode: (MapUnit) -> Int = { 1 },
    ) : PromotionFieldProjector<Int> {
        private fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template != type) continue
                if (effect.modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Unmapped $type modifiers in ${effect.identity.historiaName}")
                val amount = effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid $type amount in ${effect.identity.historiaName}")
                total += amount * sign
            }
            return PromotionProjection.Value(total)
        }

        private fun gated(unit: MapUnit, effects: List<PromotionEffect>): PromotionProjection<Int> =
            when (val result = total(effects)) {
                is PromotionProjection.Unprojectable -> result
                is PromotionProjection.Value -> when (mode(unit)) {
                    0 -> PromotionProjection.Value(0)
                    -1 -> if (effects.none { it.template == type }) result
                        else PromotionProjection.Unprojectable("Legacy interception reduction is multiplicative")
                    else -> result
                }
            }

        override fun candidate(unit: MapUnit, promotion: Promotion) = gated(unit, PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit): PromotionProjection<Int> =
            PromotionProjection.Unprojectable("Candidate air column uses the registered context reader for owned values")
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = total(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    private class Flag(private val type: UniqueType) : PromotionFieldProjector<Boolean> {
        private fun read(effects: List<PromotionEffect>): PromotionProjection<Boolean> {
            var found = false
            for (effect in effects) {
                if (effect.template != type) continue
                if (effect.modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Unmapped $type modifiers in ${effect.identity.historiaName}")
                found = true
            }
            return PromotionProjection.Value(found)
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = read(PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit) = read(
            PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = read(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    /** The promotion-only columns of V:CvUnit.cpp:32955-33015 have no owned counterpart in the scorer. */
    private abstract class CandidateOnly : PromotionFieldProjector<Int> {
        protected abstract fun total(effects: List<PromotionEffect>): PromotionProjection<Int>
        override fun candidate(unit: MapUnit, promotion: Promotion) = total(PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit): PromotionProjection<Int> =
            PromotionProjection.Unprojectable("The scorer reads only the candidate value of this column")
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = total(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    /**
     * VP's VisibilityChange (CvUnit::setPromotionActive, V:CvUnit.cpp:28170) is written as an unconditional `[+N] Sight`; its
     * EmbarkExtraVisibility (V:CvUnit.cpp:28158), which the scorer does not read, is the same unique with `when [Embarked]`. The air
     * recon flag is also written as `[+4] Sight`, with `Can see over obstacles` (`tools/rulegen/units.py`), so a candidate that has both
     * cannot be split into the two columns. Any other condition is a different behavior (terrain, scouting) and stays unprojectable.
     */
    private class Visibility : CandidateOnly() {
        override fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            var plain = false
            for (effect in effects) {
                if (effect.template != UniqueType.Sight) continue
                when (effect.modifiers) {
                    emptyList<String>() -> plain = true
                    listOf("when [Embarked]") -> continue
                    else -> return PromotionProjection.Unprojectable("Sight condition of ${effect.identity.historiaName} is not VP visibility")
                }
                total += effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid Sight amount in ${effect.identity.historiaName}")
            }
            if (plain && effects.any { it.template == UniqueType.CanSeeOverObstacles })
                return PromotionProjection.Unprojectable("Sight with Can see over obstacles is the VP air recon form, not VisibilityChange")
            return PromotionProjection.Value(total)
        }
    }

    /**
     * VP's CargoChange adds to the carrier's capacity for its SpecialCargo (CvUnit::setPromotionActive, V:CvUnit.cpp:28259). The generator
     * writes a carrier promotion's value as `Can carry [N] extra [Aircraft] units` and has no form for a missile carrier
     * (`tools/rulegen/promotions.py`), so only that filter is a CargoChange. A promotion's base `Can carry [N] [X] units` sets slots
     * rather than adding to the capacity and is not this column.
     */
    private class Cargo : CandidateOnly() {
        override fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template == UniqueType.CarryAirUnits)
                    return PromotionProjection.Unprojectable("Base carrier slots of ${effect.identity.historiaName} are not VP CargoChange")
                if (effect.template != UniqueType.CarryExtraAirUnits) continue
                if (effect.modifiers.isNotEmpty() || effect.parameters.getOrNull(1) != "Aircraft")
                    return PromotionProjection.Unprojectable("Cargo of ${effect.identity.historiaName} is not the VP carrier capacity")
                total += effect.parameters.firstOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid cargo amount in ${effect.identity.historiaName}")
            }
            return PromotionProjection.Value(total)
        }
    }

    private val amphib = Flag(UniqueType.AttackAcrossCoast)
    private val river = Flag(UniqueType.AttackAcrossRiver)
    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "movesChange" to Amount(UniqueType.Movement),
        "visibilityChange" to Visibility(),
        "cargoChange" to Cargo(),
        "amphib" to amphib,
        "ownAmphibious" to PromotionUnitContextField { amphib.own(it) },
        "river" to river,
        "ownRiverCrossingNoPenalty" to PromotionUnitContextField { river.own(it) },
        "landAirDefenseValue" to Amount(UniqueType.AirDefense, mode = {
            if (it.civ.gameInfo.ruleset.modOptions.constants.airDefenseLikeVp) 1 else 0
        }),
        "interceptionCombatModifier" to Amount(UniqueType.DamageWhenIntercepting),
        "interceptChanceChange" to Amount(UniqueType.ChanceInterceptAirAttacks),
        "airInterceptRangeChange" to Amount(UniqueType.AirInterceptionRange),
        "airSweepCombatModifier" to Amount(UniqueType.StrengthWhenAirsweep),
        "evasionChange" to Amount(UniqueType.EvadeInterception, mode = {
            if (it.civ.gameInfo.ruleset.modOptions.constants.airInterceptionLikeVp) 1 else 0
        }),
        "numInterceptionChange" to Amount(UniqueType.ExtraInterceptionsPerTurn),
        "interceptionDefenseDamageModifier" to Amount(UniqueType.DamageFromInterceptionReduced, sign = -1, mode = {
            val constants = it.civ.gameInfo.ruleset.modOptions.constants
            if (constants.airInterceptionLikeVp && constants.airDefenseLikeVp) 1 else -1
        }),
    )
}
