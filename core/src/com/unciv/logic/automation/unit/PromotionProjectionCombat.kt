package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion

/** Candidate metadata, not current conditional truth (CvUnit::AI_promotionValue, V:CvUnit.cpp:32167-32309,32519-32529). */
object PromotionCombatProjectors {
    private class Amount(
        private val type: UniqueType,
        private val modifier: String? = null,
        private val enabled: (MapUnit) -> Boolean = { true },
    ) : PromotionFieldProjector<Int> {
        private fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template != type) continue
                if (modifier != null && effect.modifiers.isEmpty()) continue
                if (effect.modifiers != listOfNotNull(modifier))
                    return PromotionProjection.Unprojectable("Unmapped $type modifiers in ${effect.identity.historiaName}")
                val amount = effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid $type amount in ${effect.identity.historiaName}")
                total += amount
            }
            return PromotionProjection.Value(total)
        }

        private fun gated(unit: MapUnit, effects: List<PromotionEffect>): PromotionProjection<Int> =
            when (val result = total(effects)) {
                is PromotionProjection.Unprojectable -> result
                is PromotionProjection.Value -> if (enabled(unit)) result else PromotionProjection.Value(0)
            }

        override fun candidate(unit: MapUnit, promotion: Promotion): PromotionProjection<Int> =
            gated(unit, PromotionEffectProvenance.candidate(promotion))

        // CvUnit::setPromotionActive adds promotion values to the stored modifiers (V:CvUnit.cpp:28198-28199).
        override fun own(unit: MapUnit): PromotionProjection<Int> = gated(unit,
            PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })

        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = total(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    private object InstantHeal : PromotionFieldProjector<Boolean> {
        private fun read(promotion: Promotion): PromotionProjection<Boolean> {
            val candidate = PromotionEffectProvenance.candidate(promotion)
            val effects = candidate.filter { it.template == UniqueType.OneTimeUnitHeal }
            if (effects.isNotEmpty()) {
                val skip = candidate.filter { it.template == UniqueType.SkipPromotion }
                if (effects.size != 1 || skip.size != 1 || skip.single().modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Instant heal must not retain its promotion")
            }
            for (effect in effects) {
                if (effect.modifiers.isNotEmpty() || effect.parameters != listOf("This Unit", "50"))
                    return PromotionProjection.Unprojectable("Instant heal must target this unit for exactly 50 HP without modifiers")
            }
            return PromotionProjection.Value(effects.isNotEmpty())
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = read(promotion)
        override fun own(unit: MapUnit): PromotionProjection<Boolean> =
            PromotionProjection.Unprojectable("Instant heal is a candidate action, not an owned effect")
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = when (val result = read(promotion)) {
            is PromotionProjection.Value -> PromotionProjection.Value(Unit)
            is PromotionProjection.Unprojectable -> result
        }
    }

    private val attack = Amount(UniqueType.Strength, "when attacking")
    private val defense = Amount(UniqueType.Strength, "when defending")
    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "instantHeal" to InstantHeal,
        "attackMod" to attack,
        "ownAttackModifier" to PromotionUnitContextField { unit -> attack.own(unit) },
        "rangedAttackModifier" to Amount(UniqueType.Strength, "when making a ranged attack"),
        "defenseMod" to defense,
        // getDefenseModifier also includes friendly area promotions, whose VP mapping is unavailable.
        "ownDefenseModifier" to PromotionUnitContextField<Int> {
            PromotionProjection.Unprojectable("VP defense modifier includes an unresolved friendly promotion aura")
        },
        "damageTakenMod" to Amount(UniqueType.DamageTakenModifier, enabled = {
            it.civ.gameInfo.ruleset.modOptions.constants.combatHealthStrengthLikeVp
        }),
        "maxHitPointsChange" to Amount(UniqueType.MaxHitPointsChange, enabled = {
            it.civ.gameInfo.ruleset.modOptions.constants.unitMaxHitPointsLikeVp
        }),
        "extraFlankPower" to Amount(UniqueType.ExtraFlankPower, enabled = {
            it.civ.gameInfo.ruleset.modOptions.constants.flankPowerLikeVp
        }),
    )
}
