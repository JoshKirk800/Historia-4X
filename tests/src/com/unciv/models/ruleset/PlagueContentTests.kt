package com.unciv.models.ruleset

import com.unciv.logic.map.mapunit.VpPlague
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class PlagueContentTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)

    @Test
    fun `boarding promotions have VP effects and matching references`() {
        val promotions = game.ruleset.unitPromotions
        assertEquals(listOf("[+15]% Strength", "Inflicts VP plague [Boarded I] on [Water] units with a [100]% chance"), promotions.getValue("Boarding Party I").uniques)
        assertEquals(listOf("[+15]% Strength", "Blocks VP promotion [Boarded I]", "Blocks VP promotion [Boarded II]"), promotions.getValue("Boarding Party II").uniques)
        assertEquals(listOf("[+15]% Strength", "Inflicts VP plague [Boarded II] on [Water] units with a [100]% chance"), promotions.getValue("Boarding Party III").uniques)
        assertEquals(listOf("Targeting III", "Torpedo III"), promotions.getValue("Indomitable").prerequisites)
        assertEquals(listOf("[+25]% Strength <when defending>", "Blocks VP promotion [Boarded I]", "Blocks VP promotion [Boarded II]"),
            promotions.getValue("Indomitable").uniques)
        for (row in listOf(
            listOf("Boarded I", 1, 0, 1), listOf("Boarded II", 1, 1, 1), listOf("Dazed", 2, 0, 5),
            listOf("On Fire", 4, 0, 1), listOf("Maimed", 5, 0, 1), listOf("Prisoners of War", 3, 0, 50))) {
            val metadata = VpPlague.metadata(promotions.getValue(row[0] as String))!!
            assertEquals(row[1], metadata.id)
            assertEquals(row[2], metadata.priority)
            assertEquals(row[3], metadata.duration)
        }
        assertEquals("Prisoners of War", game.ruleset.modOptions.constants.prisonersOfWarPromotion)
    }

    @Test
    fun `live boarding party infects ships and indomitable blocks it`() {
        assertTrue(game.ruleset.modOptions.constants.plagueLikeVp)
        game.makeHexagonalMap(3)
        game.gameInfo.turns = 42
        val a = game.addCiv()
        val b = game.addCiv()
        val first = game.setTileTerrain(game.getTile(0, 0).position, "Coast")
        val second = game.setTileTerrain(game.getTile(1, 0).position, "Coast")
        val attacker = game.addUnit("Trireme", a, first)
        val defender = game.addUnit("Trireme", b, second)
        attacker.promotions.addPromotion("Boarding Party I", isFree = true)
        VpPlague.doPlagueTransfer(attacker, defender, attacking = true)
        assertTrue("Boarded I is applied by the live promotion", "Boarded I" in defender.promotions.promotions)
        assertEquals(42, defender.promotions.plagueGainedTurns["Boarded I"])
        defender.promotions.addPromotion("Indomitable", isFree = true)
        assertFalse("immunity removes the existing plague", "Boarded I" in defender.promotions.promotions)
        VpPlague.doPlagueTransfer(attacker, defender, attacking = true)
        assertFalse("immunity prevents re-infection", "Boarded I" in defender.promotions.promotions)
    }

    @Test
    fun `old boarding ships get their new blocks once, not when switch is off`() {
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        val tile = game.setTileTerrain(game.getTile(0, 0).position, "Coast")
        val ship = game.addUnit("Trireme", civ, tile)
        val otherTile = game.setTileTerrain(game.getTile(1, 0).position, "Coast")
        val other = game.addUnit("Trireme", civ, otherTile)
        ship.promotions.promotions.add("Boarding Party II") // held in a save before the promotion gained blocking effects
        ship.promotions.promotions.add("Boarded I")
        val constants = game.ruleset.modOptions.constants
        val old = constants.plagueLikeVp
        try {
            constants.plagueLikeVp = false
            VpPlague.migrateBoardingBlockers(game.gameInfo)
            assertFalse(game.gameInfo.boardingBlockersMigrated)
            assertTrue(ship.promotions.vpBlockedPromotions.isEmpty())
            constants.plagueLikeVp = true
            VpPlague.migrateBoardingBlockers(game.gameInfo)
            assertTrue(game.gameInfo.boardingBlockersMigrated)
            assertTrue("ships without Boarding Party II are untouched", other.promotions.vpBlockedPromotions.isEmpty())
            assertEquals(setOf("Boarded I", "Boarded II"), ship.promotions.vpBlockedPromotions)
            assertFalse("migration removes a newly blocked plague", "Boarded I" in ship.promotions.promotions)
            ship.promotions.vpBlockedPromotions.remove("Boarded I")
            VpPlague.migrateBoardingBlockers(game.gameInfo)
            assertEquals(setOf("Boarded II"), ship.promotions.vpBlockedPromotions)
            assertTrue(game.gameInfo.clone().boardingBlockersMigrated)
        } finally {
            constants.plagueLikeVp = old
        }
    }
}
