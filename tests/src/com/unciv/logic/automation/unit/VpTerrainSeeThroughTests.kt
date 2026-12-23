package com.unciv.logic.automation.unit

import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class VpTerrainSeeThroughTests {
    @Test
    fun `the ruleset preserves VP row identity and zero as distinct from unknown`() {
        val terrains = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).ruleset.terrains
        fun row(name: String) = terrains.getValue(name).vpSeeThrough!!
        assertEquals("TERRAIN_GRASS", row("Grassland").type)
        assertEquals(1, row("Grassland").value)
        assertEquals("TERRAIN_HILL", row("Hill").type)
        assertEquals(0, row("Hill").value)
        assertEquals("FEATURE_FOREST", row("Forest").type)
        assertEquals(1, row("Forest").value)
        assertEquals("FEATURE_FUJI", row("Mount Fuji").type)
        assertEquals(3, row("Mount Fuji").value)
        assertEquals("TERRAIN_COAST", row("Lakes").type)
        assertEquals(0, row("Lakes").value)
        assertNull(terrains.getValue("River").vpSeeThrough)
    }
}
