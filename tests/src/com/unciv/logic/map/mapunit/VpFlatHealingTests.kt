package com.unciv.logic.map.mapunit

import com.unciv.logic.automation.civilization.AutomationCache
import com.unciv.logic.automation.unit.tactical.*
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpFlatHealingTests {
    @Test
    fun `barbarians heal only when stationary on native unowned land`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(5)
        val barbarians = game.addBarbarianCiv()
        val major = game.addCiv()
        val city = game.addCity(major, game.getTile(3, 0))
        val unit = game.addUnit("Warrior", barbarians, game.getTile(0, 0))
        val owned = game.getTile(2, 0)
        if (owned.getOwner() == null) city.expansion.takeOwnership(owned)
        val constants = game.ruleset.modOptions.constants
        val old = constants.flatHealingLikeVp
        val oldBarbarian = constants.barbarianHealLikeVp
        try {
            constants.flatHealingLikeVp = true
            constants.barbarianHealLikeVp = true
            unit.health = 50
            assertEquals(0, unit.actualVpHealRate(unit.getTile(), moved = false))
            UnitTurnManager(unit).endTurn()
            assertEquals(60, unit.health)
            unit.promotions.addPromotion("Supply", isFree = true)
            UnitTurnManager(unit).endTurn()
            assertEquals(75, unit.health)
            unit.currentMovement = 0f
            UnitTurnManager(unit).endTurn()
            assertEquals(75, unit.health)
            val trespasser = game.addUnit("Warrior", barbarians, owned)
            trespasser.health = 75
            UnitTurnManager(trespasser).endTurn()
            assertEquals(75, trespasser.health)
        } finally {
            constants.flatHealingLikeVp = old
            constants.barbarianHealLikeVp = oldBarbarian
        }
    }

    @Test
    fun `Supply lets ships heal at normal neutral and enemy sea rates`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(5)
        val civ = game.addCiv()
        val enemy = game.addCiv()
        val city = game.addCity(enemy, game.getTile(3, 0))
        civ.diplomacyFunctions.makeCivilizationsMeet(enemy)
        civ.getDiplomacyManager(enemy)!!.declareWar()
        val neutral = game.getTile(0, 0)
        val hostile = game.getTile(2, 0)
        game.setTileTerrain(neutral.position, "Coast")
        game.setTileTerrain(hostile.position, "Coast")
        if (hostile.getOwner() == null) city.expansion.takeOwnership(hostile)
        val ship = game.addUnit("Trireme", civ, neutral)
        val constants = game.ruleset.modOptions.constants
        val oldFlat = constants.flatHealingLikeVp
        val oldHealing = constants.unitHealingLikeVp
        try {
            constants.unitHealingLikeVp = true
            constants.flatHealingLikeVp = true
            ship.health = 50
            assertEquals(0, ship.actualVpHealRate(neutral, moved = false))
            ship.promotions.addPromotion("Supply", isFree = true)
            // VP neutral sea 10 + Supply 5, enemy sea 5 + Supply 5.
            assertEquals(15, ship.actualVpHealRate(neutral, moved = false))
            assertEquals(10, ship.actualVpHealRate(hostile, moved = false))
            UnitTurnManager(ship).endTurn()
            assertEquals(65, ship.health)
            constants.flatHealingLikeVp = false
            assertEquals(5, ship.healingAmountForTile(neutral, noTerrainDamage = true))
        } finally {
            constants.flatHealingLikeVp = oldFlat
            constants.unitHealingLikeVp = oldHealing
        }
    }

    @Test
    fun `ships require Supply even in foreign cities`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(5)
        val civ = game.addCiv()
        val foreign = game.addCiv()
        val city = game.addCity(foreign, game.getTile(3, 0))
        val water = game.setTileTerrain(game.getTile(0, 0).position, "Coast")
        val ship = game.addUnit("Trireme", civ, water)
        val constants = game.ruleset.modOptions.constants
        val oldFlat = constants.flatHealingLikeVp
        val oldHealing = constants.unitHealingLikeVp
        try {
            constants.flatHealingLikeVp = true
            constants.unitHealingLikeVp = true
            assertEquals(0, ship.actualVpHealRate(city.getCenterTile(), moved = false))
            ship.promotions.addPromotion("Supply", isFree = true)
            assertEquals(25, ship.actualVpHealRate(city.getCenterTile(), moved = false))
        } finally {
            constants.flatHealingLikeVp = oldFlat
            constants.unitHealingLikeVp = oldHealing
        }
    }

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
            game.setTileTerrain(unit.getTile().position, "Mountain")
            assertEquals(0, unit.actualVpHealRate(unit.getTile(), moved = false))
            assertEquals(0, unit.actualVpHealRate(unit.getTile(), moved = true))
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

    @Test
    fun `current tile heal amount follows the VP rate so units are not told to wait where nothing heals`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val civ = game.addCiv(isPlayer = true)
        val constants = game.ruleset.modOptions.constants
        val old = constants.flatHealingLikeVp
        try {
            constants.flatHealingLikeVp = true
            val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
            unit.health = 50
            assertEquals(10, unit.getHealAmountForCurrentTile())
            assertTrue(unit.canHealInCurrentTile())
            game.setTileTerrain(unit.getTile().position, "Mountain")
            assertEquals(0, unit.getHealAmountForCurrentTile())
            assertFalse(unit.canHealInCurrentTile())
            game.setTileTerrain(unit.getTile().position, "Grassland")
            val city = game.addCity(civ, game.getTile(4, 0))
            for (tile in city.getCenterTile().neighbors) game.setTileTerrain(tile.position, "Mountain")
            assertEquals(true, city.isVpBlockaded())
            val inCity = game.addUnit("Warrior", civ, city.getCenterTile())
            inCity.health = 50
            assertEquals(0, inCity.getHealAmountForCurrentTile())
            assertFalse(inCity.canHealInCurrentTile())
        } finally {
            constants.flatHealingLikeVp = old
        }
    }

    @Test
    fun `cities on mountains still heal`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(4)
        val civ = game.addCiv()
        val constants = game.ruleset.modOptions.constants
        val old = constants.flatHealingLikeVp
        try {
            constants.flatHealingLikeVp = true
            val city = game.addCity(civ, game.getTile(0, 0))
            val unit = game.addUnit("Warrior", civ, city.getCenterTile())
            game.setTileTerrain(city.getCenterTile().position, "Mountain")
            unit.health = 50
            assertEquals(20, unit.actualVpHealRate(city.getCenterTile(), moved = false))
        } finally {
            constants.flatHealingLikeVp = old
        }
    }

    @Test
    fun `barbarian healing takes neutral territory extras and excludes aircraft`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(5)
        val barbarians = game.addBarbarianCiv()
        val constants = game.ruleset.modOptions.constants
        val old = constants.flatHealingLikeVp
        val oldBarbarian = constants.barbarianHealLikeVp
        try {
            constants.flatHealingLikeVp = true
            constants.barbarianHealLikeVp = true
            val medic = game.addUnit("Warrior", barbarians, game.getTile(0, 0))
            medic.promotions.addPromotion("Medic II", isFree = true)
            medic.health = 50
            UnitTurnManager(medic).endTurn()
            assertEquals(65, medic.health)
            val city = game.addCity(barbarians, game.getTile(3, 0))
            val jet = game.addUnit("Fighter", barbarians, city.getCenterTile())
            jet.health = 50
            UnitTurnManager(jet).endTurn()
            assertEquals(50, jet.health)
        } finally {
            constants.flatHealingLikeVp = old
            constants.barbarianHealLikeVp = oldBarbarian
        }
    }

    @Test
    fun `units that move on water and cargo heal at neutral sea like land units`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(5)
        val civ = game.addCiv()
        val embark = game.ruleset.technologies.values.first { "Enables embarkation for land units" in it.uniques }.name
        civ.tech.addTechnology(embark)
        val water = game.setTileTerrain(game.getTile(0, 0).position, "Coast")
        val constants = game.ruleset.modOptions.constants
        val oldFlat = constants.flatHealingLikeVp
        val oldHealing = constants.unitHealingLikeVp
        val name = "Test VP walks on water"
        try {
            constants.flatHealingLikeVp = true
            constants.unitHealingLikeVp = true
            val cargo = game.addUnit("Warrior", civ, water)
            cargo.health = 50
            assertEquals(0, cargo.actualVpHealRate(water, moved = false))
            cargo.isTransported = true
            assertEquals(10, cargo.actualVpHealRate(water, moved = false))
            val walker = game.addUnit("Warrior", civ, game.getTile(2, 0))
            walker.health = 50
            game.ruleset.unitPromotions[name] = Promotion().apply {
                this.name = name
                unitTypes = listOf(walker.type.name)
                uniques = arrayListOf("May travel on Water tiles without embarking")
            }
            walker.promotions.addPromotion(name, isFree = true)
            assertEquals(10, walker.actualVpHealRate(water, moved = false))
        } finally {
            constants.flatHealingLikeVp = oldFlat
            constants.unitHealingLikeVp = oldHealing
            game.ruleset.unitPromotions.remove(name)
        }
    }

    @Test
    fun `barbarians heal like any civilization without the barbarian switch`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(5)
        val barbarians = game.addBarbarianCiv()
        val major = game.addCiv()
        val constants = game.ruleset.modOptions.constants
        val oldFlat = constants.flatHealingLikeVp
        val oldBarbarian = constants.barbarianHealLikeVp
        val name = "Test no barbarian healing"
        try {
            constants.flatHealingLikeVp = true
            val tile = game.getTile(0, 0)
            val barbarian = game.addUnit("Warrior", barbarians, tile)
            val otherTile = game.getTile(0, 1)
            val other = game.addUnit("Warrior", major, otherTile)
            barbarian.health = 50
            other.health = 50
            for (switch in listOf(false, true)) {
                constants.barbarianHealLikeVp = switch
                // the ruleset's rule: with the switch the barbarian rate is 0 and doHeal decides, without it a barbarian heals the rate of any unit
                assertEquals(if (switch) 0 else other.actualVpHealRate(otherTile, moved = false), barbarian.actualVpHealRate(tile, moved = false))
                assertEquals(if (switch) 0 else 10, barbarian.getHealAmountForCurrentTile())
            }
            constants.barbarianHealLikeVp = false
            barbarian.promotions.addPromotion("Medic II", isFree = true)
            other.promotions.addPromotion("Medic II", isFree = true)
            UnitTurnManager(barbarian).endTurn()
            UnitTurnManager(other).endTurn()
            assertEquals(other.health, barbarian.health)
            assertEquals(true, barbarian.health > 60)
            barbarian.health = 50
            barbarian.attacksThisTurn = 1
            UnitTurnManager(barbarian).endTurn()
            assertEquals(50, barbarian.health) // normal healing is lost after an action, as for every civilization
            barbarian.attacksThisTurn = 0
            val mountain = game.setTileTerrain(game.getTile(1, 0).position, "Mountain")
            assertEquals(0, barbarian.actualVpHealRate(mountain, moved = false))
            val camp = game.addCity(barbarians, game.getTile(3, 0))
            val jet = game.addUnit("Fighter", barbarians, camp.getCenterTile())
            jet.health = 50
            UnitTurnManager(jet).endTurn()
            assertEquals(true, jet.health > 50)
            game.ruleset.unitPromotions[name] = Promotion().apply {
                this.name = name
                unitTypes = listOf(barbarian.type.name)
                uniques = arrayListOf("Can only heal by pillaging")
            }
            barbarian.promotions.addPromotion(name, isFree = true)
            UnitTurnManager(barbarian).endTurn()
            assertEquals(50, barbarian.health)
        } finally {
            constants.flatHealingLikeVp = oldFlat
            constants.barbarianHealLikeVp = oldBarbarian
            game.ruleset.unitPromotions.remove(name)
        }
    }
}
