@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.unciv.ui.screens.overviewscreen

import com.unciv.logic.civilization.transients.UnitSupplyBreakdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnitSupplyPresentationTests {
    // Gross 10+20+30+3=63; tech -9, size -10, difficulty +8, weariness -6 => 46.
    private val breakdown = UnitSupplyBreakdown(
        difficultyGross = 10, difficultyNet = 8, citiesGross = 20, citiesNet = 17,
        populationGross = 30, populationNet = 26, greatPeople = 3, subtotal = 54,
        afterEmpireSize = 44, beforeWarWeariness = 52, total = 46,
    )

    @Test
    fun `each stage adds to total`() {
        var calls = 0
        val model = unitSupplyPresentation(true, true, 40) { calls++; breakdown }!!
        assertEquals(1, calls)
        assertEquals(listOf(10, 20, 30, 3, -9, -10, 8, -6), model.components.map { it.value })
        assertEquals(46, model.components.sumOf { it.value })
        assertEquals(46, model.total)
        assertEquals(40, model.inUse)
        assertEquals(SupplyRow("Supply Remaining", 6), model.status)
    }

    @Test
    fun `zero great people remains visible and deficit replaces remaining`() {
        val model = unitSupplyPresentation(true, true, 50) { breakdown.copy(greatPeople = 0) }!!
        assertEquals(SupplyRow("Great People", 0), model.components[3])
        assertEquals(SupplyRow("Supply Deficit", 4), model.status)
    }

    @Test
    fun `both switches are required and old display is selected without calculating breakdown`() {
        for ((overview, supply) in listOf(false to false, false to true, true to false)) {
            assertNull(unitSupplyPresentation(overview, supply, 0) { error("legacy display must not calculate breakdown") })
        }
    }

    @Test
    fun `zero difficulty adjustment is hidden`() {
        val model = unitSupplyPresentation(true, true, 46) { breakdown.copy(beforeWarWeariness = 44) }!!
        assertEquals(false, model.components.any { it.label == "Difficulty Modifier" })
        assertEquals(SupplyRow("Supply Remaining", 0), model.status)
    }
}
