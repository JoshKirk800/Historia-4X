package com.unciv.logic.automation.unit

import com.unciv.logic.automation.civilization.NextTurnAutomation
import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import com.unciv.view.GameView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/** The promotion choice as the shipped ruleset runs it: the VP selector, with no test opting in. */
@RunWith(BaseTestRunner::class)
class PromotionSelectorLiveTests {
    private fun world() = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }

    /** Any use of the random stream of the legacy roll fails the test */
    private val noRandom = object : Random() {
        override fun nextBits(bitCount: Int): Int = throw AssertionError("the VP selector must not read a random stream")
    }

    @Test fun `the live ruleset ships the VP selector on`() {
        assertTrue(world().ruleset.modOptions.constants.promotionChoiceLikeVp)
    }

    /** The same saved situation each time: map seed, turn, tile, unit type and experience are what the draw reads */
    private fun swordsman(isPlayer: Boolean, promotions: Int = 3): com.unciv.logic.map.mapunit.MapUnit {
        val game = world()
        game.tileMap.mapParameters.seed = 1234L
        val civ = game.addCiv(isPlayer = isPlayer)
        val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(1, 0)))
        unit.promotions.XP = unit.promotions.xpForNextNPromotions(promotions)
        return unit
    }

    @Test fun `the choice depends only on the saved game, not on the player or a random stream`() {
        val ai = swordsman(isPlayer = false)
        val human = swordsman(isPlayer = true)
        PromotionAi.promote(ai, noRandom)
        PromotionAi.promote(human, noRandom)
        assertEquals(0, ai.promotions.XP)
        assertEquals(3, ai.promotions.numberOfPromotions)
        assertEquals(ai.promotions.promotions, human.promotions.promotions)
    }

    @Test fun `the automatic promotion of the AI takes the same choice as promote`() {
        val direct = swordsman(isPlayer = false, promotions = 2)
        val automatic = swordsman(isPlayer = false, promotions = 2)
        PromotionAi.promote(direct, noRandom)
        NextTurnAutomation.applyPromotions(GameView(automatic.civ.gameInfo, automatic.civ).getMapUnitView(automatic))
        assertEquals(2, automatic.promotions.numberOfPromotions)
        assertEquals(direct.promotions.promotions, automatic.promotions.promotions)
    }

    @Test fun `a unit with experience and no promotion to take keeps its experience`() {
        val game = world()
        val civ = game.addCiv()
        val worker = game.addUnit("Worker", civ, game.getTile(HexCoord(1, 0)))
        worker.promotions.XP = 500
        PromotionAi.promote(worker, noRandom)
        assertEquals(500, worker.promotions.XP)
        assertTrue(worker.promotions.promotions.isEmpty())
    }

    @Test fun `Targeting is a ranged ship's promotion and not a submarine's`() {
        val game = world()
        val civ = game.addCiv()
        for (tile in game.tileMap.values.toList()) game.setTileTerrain(tile.position, "Coast")
        val ranged = game.addUnit(game.ruleset.units.values.first { it.unitType == "Ranged Water" }.name, civ, game.getTile(HexCoord(1, 0)))
        val submarine = game.addUnit("Submarine", civ, game.getTile(HexCoord(0, 1)))
        ranged.promotions.XP = 1000
        submarine.promotions.XP = 1000
        assertTrue("Targeting I" in ranged.promotions.getAvailablePromotions().map { it.name }.toList())
        assertFalse("Targeting I" in submarine.promotions.getAvailablePromotions().map { it.name }.toList())
    }
}
