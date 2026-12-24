package com.unciv.models.ruleset

import com.unciv.logic.battle.Battle
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.logic.battle.vpSplashAmount
import com.unciv.logic.map.tile.Tile
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 *  The splash content of the Brave New World ruleset (Vox Populi's PROMOTION_SPLASH_1 and _2, the English Ship of the Line, and the
 *  improvements with Improvements.NoFollowUp) and what it does with the switch the ruleset sets.
 */
@RunWith(BaseTestRunner::class)
class SplashContentTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private val ruleset get() = game.ruleset
    private val blocker = "Blocks follow-up damage from VP promotions"
    private val splash = "[5] splash damage from VP promotion"

    @Test
    fun `the ruleset plays splash damage and AOE damage on kill through promotions, not unit uniques`() {
        val constants = ruleset.modOptions.constants
        assertTrue(constants.splashDamageLikeVp)
        assertTrue(constants.aoeDamageOnKillLikeVp)
        for (type in listOf(UniqueType.SplashDamageVpPromotion, UniqueType.AoeDamageOnKillVpPromotion))
            assertTrue("$type is a promotion effect", ruleset.units.values.none { unit -> unit.uniqueObjects.any { it.type == type } })
        assertEquals(setOf("Overrun", "Breacher", "Grenadier"),
            ruleset.unitPromotions.values.filter { promotion -> promotion.uniqueObjects.any { it.type == UniqueType.AoeDamageOnKillVpPromotion } }.map { it.name }.toSet())
    }

    @Test
    fun `Splash I and II are the promotions of Vox Populi`() {
        val first = ruleset.unitPromotions["Splash I"]!!
        val second = ruleset.unitPromotions["Splash II"]!!
        assertEquals(listOf("Field II", "Targeting III"), first.prerequisites)
        assertEquals(listOf("Splash I"), second.prerequisites)
        for (promotion in listOf(first, second)) {
            assertEquals(listOf(splash), promotion.uniques)
            assertEquals(listOf("Ranged Water", "Siege"), promotion.unitTypes)
        }
        for (name in first.prerequisites) assertTrue(name, ruleset.unitPromotions.containsKey(name))
    }

    @Test
    fun `the Ship of the Line is Vox Populi's English unit with both splash promotions free`() {
        val ship = ruleset.units["Ship of the Line"]!!
        assertEquals("Ranged Water", ship.unitType)
        assertEquals("England", ship.uniqueTo)
        assertEquals("Frigate", ship.replaces)
        assertEquals(4, ship.movement)
        assertEquals(28, ship.strength)
        assertEquals(38, ship.rangedStrength)
        assertEquals(375, ship.cost)
        assertEquals("Navigation", ship.requiredTech)
        assertEquals("Radio", ship.obsoleteTech)
        assertEquals("Cruiser", ship.upgradesTo)
        assertNull("Vox Populi's ship needs no Iron", ship.requiredResource)
        assertEquals("real free promotions of Vox Populi, not unit uniques", setOf("Splash I", "Splash II"), ship.promotions)
        assertTrue(ship.uniques.none { it == splash })
        assertTrue("Vox Populi's base sight of 3", "[+1] Sight" in ship.uniques)
        assertTrue("Can only be purchased in cities with [Harbor]" in ship.uniques)
        assertTrue(ruleset.units.containsKey("Cruiser"))
    }

    @Test
    fun `exactly the five Vox Populi fortifications of the ruleset block follow-up damage`() {
        val marked = ruleset.tileImprovements.values.filter { it.hasUnique(UniqueType.BlocksVpFollowUpDamage) }.map { it.name }
        assertEquals(listOf("Barbarian encampment", "Chateau", "Citadel", "Fort", "Oppidum"), marked.sorted())
    }

    /** A unit made the way the game makes one (TileMap.placeUnitNearTile gives the free promotions of its base unit; TestGame.addUnit does not). */
    private fun created(civ: com.unciv.logic.civilization.Civilization, name: String, tile: Tile): com.unciv.logic.map.mapunit.MapUnit {
        val unit = civ.units.placeUnitNearTile(tile.position, name)!!
        assertEquals(tile, unit.getTile())
        return unit
    }

    private fun scenario(shipName: String, terrain: String = "Coast", block: (neighbours: List<Tile>, damaged: (Tile) -> Int) -> Unit) {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(6)
        world.gameInfo.turns = 42
        val attackerCiv = world.addCiv()
        val defenderCiv = world.addCiv(isPlayer = true)
        attackerCiv.diplomacyFunctions.makeCivilizationsMeet(defenderCiv)
        attackerCiv.getDiplomacyManager(defenderCiv)!!.declareWar()
        val target = world.getTile(0, 0)
        val shipTile = target.neighbors.first()
        world.setTileTerrain(shipTile.position, terrain)
        val ship = created(attackerCiv, shipName, shipTile)
        attackerCiv.viewableTiles = attackerCiv.viewableTiles + target.neighbors + target
        val primary = world.addUnit("Warrior", defenderCiv, target)
        val neighbours = target.neighbors.filter { it != shipTile }.toList()
        val victims = neighbours.associateWith { world.addUnit("Warrior", defenderCiv, it) }
        block(neighbours) { tile ->
            if (primary.health == 100) Battle.takeDamage(MapUnitCombatant(ship), MapUnitCombatant(primary))
            assertTrue("the target was hit", primary.health < 100)
            100 - victims.getValue(tile).health
        }
    }

    @Test
    fun `a Ship of the Line splashes ten damage onto the units next to its target and a Frigate none`() {
        scenario("Ship of the Line") { neighbours, damaged ->
            for (tile in neighbours) assertEquals(10, damaged(tile))
        }
        scenario("Frigate") { neighbours, damaged ->
            for (tile in neighbours) assertEquals(0, damaged(tile))
        }
    }

    @Test
    fun `a Camel Archer splashes five damage, as its single free Splash I`() {
        scenario("Camel Archer", terrain = "Plains") { neighbours, damaged ->
            for (tile in neighbours) assertEquals(5, damaged(tile))
        }
    }

    @Test
    fun `units on a fort citadel chateau oppidum or barbarian encampment take no splash`() {
        for (improvement in listOf("Fort", "Citadel", "Chateau", "Oppidum", "Barbarian encampment")) {
            scenario("Ship of the Line") { neighbours, damaged ->
                neighbours[0].setImprovement(improvement)
                assertEquals(improvement, 0, damaged(neighbours[0]))
                assertEquals(improvement, 10, damaged(neighbours[1]))
            }
        }
        scenario("Ship of the Line") { neighbours, damaged ->
            neighbours[0].setImprovement("Farm")
            assertEquals("an improvement that is not a fortification protects nobody", 10, damaged(neighbours[0]))
        }
    }

    @Test
    fun `the splash promotions add 5 each and follow the prerequisites of their unit types`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(3)
        val civ = world.addCiv()
        val catapult = world.addUnit("Catapult", civ, world.getTile(0, 0))
        fun available() = catapult.promotions.getAvailablePromotions().map { it.name }.toSet()
        assertEquals(0, vpSplashAmount(catapult))
        assertTrue("Splash I" !in available())
        catapult.promotions.addPromotion("Field I", isFree = true)
        catapult.promotions.addPromotion("Field II", isFree = true)
        assertTrue("Splash I" in available())
        assertTrue("Splash II" !in available())
        catapult.promotions.addPromotion("Splash I", isFree = true)
        assertEquals(5, vpSplashAmount(catapult))
        assertTrue("Splash II" in available())
        catapult.promotions.addPromotion("Splash II", isFree = true)
        assertEquals(10, vpSplashAmount(catapult))

        world.setTileTerrain(world.getTile(1, 0).position, "Coast")
        val frigate = world.addUnit("Frigate", civ, world.getTile(1, 0))
        for (name in listOf("Targeting I", "Targeting II", "Targeting III")) frigate.promotions.addPromotion(name, isFree = true)
        assertTrue("Splash I" in frigate.promotions.getAvailablePromotions().map { it.name }.toSet())
        val swordsman = world.addUnit("Swordsman", civ, world.getTile(-1, 0))
        swordsman.promotions.addPromotion("Field II", isFree = true)
        assertTrue(swordsman.promotions.getAvailablePromotions().none { it.name.startsWith("Splash") })
    }

    @Test
    fun `the Ship of the Line starts with the splash promotions, cannot buy them again and keeps them in the Cruiser`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(3)
        val civ = world.addCiv()
        for (tech in world.ruleset.technologies.keys) civ.tech.addTechnology(tech)
        val coast = world.getTile(1, 0)
        world.setTileTerrain(coast.position, "Coast")
        val ship = created(civ, "Ship of the Line", coast)
        assertEquals(setOf("Splash I", "Splash II"), ship.promotions.promotions)
        assertEquals("5 + 5 as in Vox Populi, not 20", 10, vpSplashAmount(ship))
        assertEquals("base sight 3 against the Frigate's 2", 3, ship.getVisibilityRange())
        assertTrue(ship.promotions.getAvailablePromotions().none { it.name.startsWith("Splash") })
        assertEquals(2, world.addUnit("Frigate", civ, world.getTile(0, 1).also { world.setTileTerrain(it.position, "Coast") }).getVisibilityRange())

        val upgrade = ship.upgrade.getUpgrades().single()
        assertEquals("Cruiser", upgrade.upgradedUnit.name)
        ship.upgrade.performUpgrade(upgrade, isFree = true)
        val cruiser = civ.units.getUnitById(ship.id)!!
        assertEquals("Cruiser", cruiser.name)
        assertEquals(setOf("Splash I", "Splash II"), cruiser.promotions.promotions)
        assertEquals(10, vpSplashAmount(cruiser))
        assertTrue(cruiser.promotions.getAvailablePromotions().none { it.name.startsWith("Splash") })
    }
}
