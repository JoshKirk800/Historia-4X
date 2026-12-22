package com.unciv.logic.map

import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** VP CoreImprovementSweeps.sql:1-2 and Celts.sql:95-102 set ConnectsAllResources on great improvements;
 *  Kasbah also has the flag independently of CreatedByGreatPerson. */
@RunWith(GdxTestRunner::class)
class PlaytestImprovementResourceTests {
    @Test
    fun `VP flagged improvements connect luxury resources until pillaged`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        game.addCity(civ, game.tileMap[0, 0])
        val tile = game.tileMap[1, 1]
        tile.setTileResource("Gold")
        game.ruleset.tileResources.getValue("Gold").revealedBy?.let { civ.tech.addTechnology(it) }
        for (name in listOf("Academy", "Manufactory", "Town", "Holy site", "Citadel", "Oppidum", "Kasbah")) {
            tile.setImprovement(name, civ)
            assertTrue(name, tile.providesResources(civ))
            assertEquals(name, 1, civ.getCivResourcesByName()["Gold"])
            tile.setPillaged()
            assertFalse(name, tile.providesResources(civ))
            assertEquals(name, 0, civ.getCivResourcesByName()["Gold"])
        }
    }

    @Test
    fun `an ordinary unrelated improvement does not connect a luxury`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        game.addCity(civ, game.tileMap[0, 0])
        val tile = game.tileMap[1, 1]
        tile.setTileResource("Gold")
        tile.setImprovement("Farm")
        game.ruleset.tileResources.getValue("Gold").revealedBy?.let { civ.tech.addTechnology(it) }
        assertFalse(tile.providesResources(civ))
        assertEquals(0, civ.getCivResourcesByName()["Gold"])
    }
}
