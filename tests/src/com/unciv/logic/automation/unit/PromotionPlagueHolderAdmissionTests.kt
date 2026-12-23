package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A unit that holds Greek Fire or the Statue of Zeus promotion must project exactly like the same unit without it: the held plague inflicter and blocker are fully representable
 * (plagueApplyChances, blockedPromotionCount, cityAttack), so they refuse no pair that the plain unit is admitted for.
 */
@RunWith(GdxTestRunner::class)
class PromotionPlagueHolderAdmissionTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(3) }
    private val civ = game.addCiv(game.ruleset.nations.getValue("America"))

    private fun admitted(unit: MapUnit) =
        game.ruleset.unitPromotions.values.filter { PromotionPairAdmission.evaluate(unit, it).admitted }.map { it.name }.toSet()

    private fun place(name: String, x: Int): MapUnit {
        val position = game.getTile(x, 0).position
        if (game.ruleset.units[name]!!.isWaterUnit) game.setTileTerrain(position, "Coast")
        return civ.units.placeUnitNearTile(position, name)!!
    }

    @Test
    fun `a Warrior holding the Statue of Zeus is admitted for what a plain Warrior is`() {
        val plain = place("Warrior", -2)
        game.addCity(civ, game.getTile(0, 3)).cityConstructions.addBuilding("Statue of Zeus")
        val held = place("Warrior", -1)
        assertTrue("Statue of Zeus" in held.promotions.promotions)
        val expected = admitted(plain)
        assertTrue(expected.size > 100)
        assertEquals(expected, admitted(held))
    }

    @Test
    fun `a Dromon holding Greek Fire is admitted for what a Trireme is`() {
        val dromon = place("Dromon", -2)
        assertTrue("Greek Fire" in dromon.promotions.promotions)
        val trireme = place("Trireme", -1)
        val expected = admitted(trireme)
        assertTrue(expected.size > 100)
        assertEquals(expected, admitted(dromon))
    }
}
