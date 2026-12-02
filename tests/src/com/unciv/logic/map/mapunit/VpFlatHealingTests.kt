package com.unciv.logic.map.mapunit

import com.unciv.logic.automation.civilization.AutomationCache
import com.unciv.logic.automation.unit.tactical.*
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpFlatHealingTests {
    @Test
    fun `solver predicts moved healing`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val old = constants.flatHealingLikeVp
        val name = "Test VP solver healing"
        try {
            val p = Promotion().apply {
                this.name = name
                unitTypes = listOf(unit.type.name)
                uniques = arrayListOf("[10] HP healed per turn from VP promotion")
            }
            game.ruleset.unitPromotions[name] = p
            unit.promotions.addPromotion(name, isFree = true)
            constants.flatHealingLikeVp = true
            unit.health = 50
            civ.viewableTiles = game.tileMap.values.toSet()
            civ.ai.invalidateTurnCaches()
            val map = civ.ai.tactical.map
            val ctx = TacticalContext(civ, map, civ.ai.plotDanger, AutomationCache(), listOf(unit), TacticalTargets.find(civ, map))
            val world = SimWorld(ctx, unit.getTile(), listOf(unit), AggressionLevel.Medium, false, false, 0f)
            val scoring = SimScoring(world)
            val pos = SimPosition.root(world)
            pos.startUnits(scoring)
            val stats = pos.stats(0)
            stats.moves = 0f
            val prediction = scoring.scorePlotForMove(pos, stats, stats.plot, EvalMode.Intermediate, pos.damage)
            assertEquals(-10, prediction.selfDamage)
            unit.attacksThisTurn = 1
            UnitTurnManager(unit).endTurn()
            assertEquals(60, unit.health)
        } finally {
            constants.flatHealingLikeVp = old
            game.ruleset.unitPromotions.remove(name)
        }
    }

    @Test
    fun `terrain doubles normal healing but not moved flat healing`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(4)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val old = constants.flatHealingLikeVp
        val name = "Test VP terrain healing"
        try {
            val p = Promotion().apply {
                this.name = name
                unitTypes = listOf(unit.type.name)
                uniques = arrayListOf("[10] HP healed per turn from VP promotion",
                    "Double healing in [${unit.getTile().baseTerrain}] from VP promotion")
            }
            game.ruleset.unitPromotions[name] = p
            unit.promotions.addPromotion(name, isFree = true)
            constants.flatHealingLikeVp = true
            unit.health = 50
            assertEquals(40, TacticalSafety.actualHealRate(unit))
            UnitTurnManager(unit).endTurn()
            assertEquals(90, unit.health)
            unit.health = 50
            unit.attacksThisTurn = 1
            assertEquals(10, TacticalSafety.actualHealRate(unit))
            UnitTurnManager(unit).endTurn()
            assertEquals(60, unit.health)
        } finally {
            constants.flatHealingLikeVp = old
            game.ruleset.unitPromotions.remove(name)
        }
    }

    @Test
    fun `shortage embarkation and blockade prevent moved healing`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val civ = game.addCiv(isPlayer = true)
        val constants = game.ruleset.modOptions.constants
        val oldFlat = constants.flatHealingLikeVp
        val oldShortage = constants.resourceShortageLikeVp
        val name = "Test VP eligibility flat healing"
        try {
            val unit = game.addUnit("Swordsman", civ, game.getTile(0, 0))
            val p = Promotion().apply {
                this.name = name
                unitTypes = listOf(unit.type.name)
                uniques = arrayListOf("[10] HP healed per turn from VP promotion")
            }
            game.ruleset.unitPromotions[name] = p
            unit.promotions.addPromotion(name, isFree = true)
            constants.flatHealingLikeVp = true
            constants.resourceShortageLikeVp = true
            civ.cache.updateCivResources()
            unit.health = 50
            unit.attacksThisTurn = 1
            assertEquals(0, TacticalSafety.actualHealRate(unit))
            UnitTurnManager(unit).endTurn()
            assertEquals(50, unit.health)
            constants.resourceShortageLikeVp = false
            game.setTileTerrain(unit.getTile().position, "Coast")
            assertEquals(0, TacticalSafety.actualHealRate(unit))
            game.setTileTerrain(unit.getTile().position, "Grassland")
            val city = game.addCity(civ, game.getTile(4, 0))
            for (tile in city.getCenterTile().neighbors) game.setTileTerrain(tile.position, "Mountain")
            assertEquals(true, city.isVpBlockaded())
            assertEquals(0, TacticalSafety.actualHealRate(unit, city.getCenterTile(), checkMovement = true))
        } finally {
            constants.flatHealingLikeVp = oldFlat
            constants.resourceShortageLikeVp = oldShortage
            game.ruleset.unitPromotions.remove(name)
        }
    }

    @Test
    fun `flat healing stacks and respects action and eligibility`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(4)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val old = constants.flatHealingLikeVp
        val names = mutableListOf<String>()
        fun promotion(name: String, vararg uniques: String) {
            val p = Promotion().apply {
                this.name = name
                unitTypes = listOf(unit.type.name)
                this.uniques = arrayListOf(*uniques)
            }
            names.add(name)
            game.ruleset.unitPromotions[name] = p
            unit.promotions.addPromotion(name, isFree = true)
        }
        try {
            promotion("Test flat healing", "[10] HP healed per turn from VP promotion")
            unit.health = 50
            constants.flatHealingLikeVp = false
            assertEquals(10, TacticalSafety.actualHealRate(unit))
            unit.attacksThisTurn = 1
            UnitTurnManager(unit).endTurn()
            assertEquals(50, unit.health)
            unit.attacksThisTurn = 0
            constants.flatHealingLikeVp = true
            assertEquals(20, TacticalSafety.actualHealRate(unit))
            UnitTurnManager(unit).endTurn()
            assertEquals(70, unit.health)
            unit.health = 50
            unit.attacksThisTurn = 1
            assertEquals(10, TacticalSafety.actualHealRate(unit))
            UnitTurnManager(unit).endTurn()
            assertEquals(60, unit.health)
            promotion("Test always healing", "Unit will heal every turn, even if it performs an action")
            unit.health = 50
            assertEquals(20, TacticalSafety.actualHealRate(unit))
            UnitTurnManager(unit).endTurn()
            assertEquals(70, unit.health)
            promotion("Test second flat healing", "[10] HP healed per turn from VP promotion")
            unit.health = 50
            assertEquals(30, TacticalSafety.actualHealRate(unit))
            unit.health = 95
            UnitTurnManager(unit).endTurn()
            assertEquals(100, unit.health)
            promotion("Test pillage healing", "Can only heal by pillaging")
            unit.health = 50
            assertEquals(0, TacticalSafety.actualHealRate(unit))
            UnitTurnManager(unit).endTurn()
            assertEquals(50, unit.health)
        } finally {
            constants.flatHealingLikeVp = old
            for (name in names) game.ruleset.unitPromotions.remove(name)
        }
    }
}
