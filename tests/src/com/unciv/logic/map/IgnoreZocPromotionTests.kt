package com.unciv.logic.map

import com.unciv.logic.map.mapunit.movement.MovementCost
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class IgnoreZocPromotionTests {
    @Test
    fun `promotion mapping follows switch and removal restores zone control`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val constants = game.ruleset.modOptions.constants
        val previous = constants.ignoreZocPromotionMappingLikeVp
        try {
            constants.ignoreZocPromotionMappingLikeVp = false
            val civ = game.addCiv()
            val enemy = game.addCiv()
            civ.diplomacyFunctions.makeCivilizationsMeet(enemy)
            civ.getDiplomacyManager(enemy)!!.declareWar()
            val from = game.getTile(0, 0)
            val to = game.getTile(1, 0)
            val enemyUnit = game.addUnit("Warrior", enemy, from.neighbors.first { it in to.neighbors })
            assertTrue(civ.isAtWarWith(enemy))
            assertTrue(from.neighbors.contains(enemyUnit.getTile()))
            assertEquals(1, enemyUnit.getTile().aerialDistanceTo(to))
            val unit = game.addUnit("Warrior", civ, from)
            val promotion = Promotion().apply {
                name = "Test VP ZOC"
                unitTypes = listOf(unit.type.name)
                uniques = arrayListOf("Ignores Zone of Control from VP promotion")
            }
            game.ruleset.unitPromotions[promotion.name] = promotion
            unit.promotions.addPromotion(promotion.name, isFree = true)
            assertFalse(unit.cache.ignoresZoneOfControl)
            assertEquals(100f, MovementCost.getMovementCostBetweenAdjacentTiles(unit, from, to), 0f)
            constants.ignoreZocPromotionMappingLikeVp = true
            unit.updateUniques()
            assertTrue(unit.cache.ignoresZoneOfControl)
            assertEquals(1f, MovementCost.getMovementCostBetweenAdjacentTiles(unit, from, to), 0f)
            unit.movement.moveToTile(to)
            assertTrue(unit.currentMovement > 0f)
            unit.promotions.removePromotion(promotion.name)
            assertFalse(unit.cache.ignoresZoneOfControl)
            assertEquals(100f, MovementCost.getMovementCostBetweenAdjacentTiles(unit, to, from), 0f)
        } finally {
            constants.ignoreZocPromotionMappingLikeVp = previous
            game.ruleset.unitPromotions.remove("Test VP ZOC")
        }
    }

    @Test
    fun `original global unique works with either switch value`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val constants = game.ruleset.modOptions.constants
        val previous = constants.ignoreZocPromotionMappingLikeVp
        try {
            val civ = game.addCiv("Ignores Zone of Control <for [Armored] units>")
            val tank = game.addUnit("Tank", civ, game.getTile(0, 0))
            val swordsman = game.addUnit("Swordsman", civ, game.getTile(1, 0))
            for (enabled in listOf(false, true)) {
                constants.ignoreZocPromotionMappingLikeVp = enabled
                tank.updateUniques()
                swordsman.updateUniques()
                assertTrue(tank.cache.ignoresZoneOfControl)
                assertFalse(swordsman.cache.ignoresZoneOfControl)
            }
        } finally {
            constants.ignoreZocPromotionMappingLikeVp = previous
        }
    }
}
