package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.Ruleset
import com.unciv.models.ruleset.unit.Promotion

/**
 * Compares live movement costs with the VP 5.4.8 Terrains.Movement column in ID order.
 * A different live cost is not evidence that VP's movement valuation applies to the live terrain.
 * CvUnit::AI_promotionValue reads this metadata before scoring ignore-cost effects
 * (V:CvUnit.cpp:33117-33208).
 */
object PromotionTerrainMovementCost : PromotionFieldProjector<List<Int>> {
    private val vpMovementCosts = listOf(1, 1, 2, 1, 2, 1, 1, 3, 1)

    fun read(ruleset: Ruleset): List<PromotionProjection<Int>> =
        PromotionTerrainCrosswalk.slots.mapIndexed { index, slot ->
            val expected = vpMovementCosts[index]
            val missing = slot.historiaNames.firstOrNull { it !in ruleset.terrains }
            val different = slot.historiaNames.firstOrNull { ruleset.terrains[it]?.movementCost != expected }
            when {
                missing != null -> PromotionProjection.Unprojectable("No Historia terrain $missing for ${slot.vpType}")
                different != null -> PromotionProjection.Unprojectable("Movement cost of $different differs from ${slot.vpType}")
                else -> PromotionProjection.Value(expected)
            }
        }

    override fun candidate(unit: MapUnit, promotion: Promotion) = own(unit)
    override fun own(unit: MapUnit): PromotionProjection<List<Int>> {
        val costs = read(unit.civ.gameInfo.ruleset)
        val missing = costs.filterIsInstance<PromotionProjection.Unprojectable>().firstOrNull()
        if (missing != null) return missing
        return PromotionProjection.Value(costs.map { (it as PromotionProjection.Value).value })
    }
    override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
        PromotionProjection.Unprojectable("Terrain movement metadata requires a ruleset")
}
