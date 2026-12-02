package com.unciv.ui.screens.overviewscreen

import com.unciv.logic.civilization.transients.UnitSupplyBreakdown

internal data class SupplyRow(val label: String, val value: Int)

internal data class UnitSupplyPresentation(
    val components: List<SupplyRow>,
    val total: Int,
    val inUse: Int,
    val deficit: Int,
    val remaining: Int,
) {
    val status: SupplyRow get() = if (deficit > 0) SupplyRow("Supply Deficit", deficit) else SupplyRow("Supply Remaining", remaining)
}

/** MilitaryOverview.lua Supply Details (VP 5.4.8): differences between the reported stages explain the total. */
internal fun unitSupplyPresentation(
    overviewLikeVp: Boolean,
    supplyLikeVp: Boolean,
    inUse: Int,
    breakdown: () -> UnitSupplyBreakdown,
): UnitSupplyPresentation? {
    if (!overviewLikeVp || !supplyLikeVp) return null
    val supply = breakdown()
    val difficultyAdjustment = supply.beforeWarWeariness - supply.afterEmpireSize
    val rows = mutableListOf(
        SupplyRow("Base Supply", supply.difficultyGross),
        SupplyRow("Cities", supply.citiesGross),
        SupplyRow("Population", supply.populationGross),
        SupplyRow("Great People", supply.greatPeople),
        SupplyRow("Technology Reduction", supply.difficultyNet - supply.difficultyGross +
            supply.citiesNet - supply.citiesGross + supply.populationNet - supply.populationGross),
        SupplyRow("Empire Size Adjustment", supply.afterEmpireSize - supply.subtotal),
    )
    if (difficultyAdjustment != 0) rows.add(SupplyRow("Difficulty Modifier", difficultyAdjustment))
    rows.add(SupplyRow("War Weariness Adjustment", supply.total - supply.beforeWarWeariness))
    return UnitSupplyPresentation(rows, supply.total, inUse, (inUse - supply.total).coerceAtLeast(0),
        (supply.total - inUse).coerceAtLeast(0))
}
