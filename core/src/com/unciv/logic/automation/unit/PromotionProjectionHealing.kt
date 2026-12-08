package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion

/**
 * Promotion values are stored by CvUnit::setPromotionActive (V:CvUnit.cpp:27994-28189).
 * The candidate and own values are the unmultiplied promotion counters, not healing received:
 * CvUnit::GetFlatHealRate (V:CvUnit.cpp:22488-22492), CvUnit::getSameTileHeal (V:CvUnit.cpp:23037-23041)
 * and CvUnit::getAdjacentTileHeal (V:CvUnit.cpp:23053-23057) return stored values; isAlwaysHeal is a flag.
 * Historia's HealingEffectsDoubled acts on the recipient's healing, not these values. It therefore neither
 * doubles them nor makes them unprojectable, whether supplied by a promotion or civilization. A candidate
 * containing only that unique contributes zero/false to these fields. VP applies its terrain/feature doubles
 * later in CvUnit::healRate (V:CvUnit.cpp:8086-8103), not in the promotion counters.
 */
object PromotionHealingProjectors {
    private class Amount(
        private val type: UniqueType,
        private val enabled: (MapUnit) -> Boolean = { true },
    ) : PromotionFieldProjector<Int> {
        private fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template != type) continue
                if (effect.modifiers.isNotEmpty())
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

        override fun candidate(unit: MapUnit, promotion: Promotion) = gated(unit, PromotionEffectProvenance.candidate(promotion))
        // VP's stored counters do not include policy effects that do not grant promotions.
        override fun own(unit: MapUnit) = gated(unit,
            PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })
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

    private val city = Amount(UniqueType.CityAssaultDamageReduction) {
        it.civ.gameInfo.ruleset.modOptions.constants.combatHealthStrengthLikeVp
    }
    private val same = Amount(UniqueType.HealSameTileUnits) { it.civ.gameInfo.ruleset.modOptions.constants.unitHealingLikeVp }
    private val adjacent = Amount(UniqueType.HealAdjacentUnits)
    private val flat = Amount(UniqueType.FlatHealingVpPromotion) { it.civ.gameInfo.ruleset.modOptions.constants.flatHealingLikeVp }
    private val always = Flag(UniqueType.HealsEvenAfterAction)
    private val outside = Flag(UniqueType.HealsOutsideFriendlyTerritory)
    private val pillage = Flag(UniqueType.NoMovementToPillage)
    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "damageReductionCityAssault" to city,
        "ownDamageReductionCityAssault" to PromotionUnitContextField { city.own(it) },
        "extraAttacks" to Amount(UniqueType.AdditionalAttacks),
        "rangeChange" to Amount(UniqueType.Range),
        "sameTileHealChange" to same,
        "ownSameTileHeal" to PromotionUnitContextField { same.own(it) },
        "adjacentTileHealChange" to adjacent,
        "ownAdjacentTileHeal" to PromotionUnitContextField { adjacent.own(it) },
        "alwaysHeal" to always,
        "ownAlwaysHeal" to PromotionUnitContextField { always.own(it) },
        "flatHealRate" to flat,
        "ownFlatHealRate" to PromotionUnitContextField { flat.own(it) },
        "healOutsideFriendly" to outside,
        "ownHealOutsideFriendly" to PromotionUnitContextField { outside.own(it) },
        "freePillageMoves" to pillage,
        "ownFreePillageMoves" to PromotionUnitContextField { pillage.own(it) },
    )
}
