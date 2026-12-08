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

    private val amphib = Flag(UniqueType.AttackAcrossCoast)
    private val river = Flag(UniqueType.AttackAcrossRiver)
    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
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
