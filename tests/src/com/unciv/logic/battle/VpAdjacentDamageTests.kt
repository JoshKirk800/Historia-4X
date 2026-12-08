package com.unciv.logic.battle

import com.unciv.Constants
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.NotificationIcon
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpAdjacentDamageTests {
    private val five = "[5] splash damage from VP promotion"
    private val fort = "Blocks follow-up damage from VP promotions"

    private fun setup(vararg civUniques: String): Triple<TestGame, Civilization, Civilization> {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val attacker = game.addCiv(*civUniques)
        val defender = game.addCiv(isPlayer = true)
        attacker.diplomacyFunctions.makeCivilizationsMeet(defender)
        attacker.getDiplomacyManager(defender)!!.declareWar()
        return Triple(game, attacker, defender)
    }

    private fun attacker(game: TestGame, civ: Civilization, vararg uniques: String): MapUnit {
        val unit = game.createBaseUnit("Archery", *uniques)
        unit.range = 4
        return game.addUnit(unit.name, civ, game.getTile(-2, 0))
    }

    @Test
    fun `values sum effective promotion and base sources but not civilization`() {
        val (game, a) = setup("[99] splash damage from VP promotion")
        val unit = attacker(game, a, five)
        val promotion = game.createUnitPromotion(five)
        unit.promotions.addPromotion(promotion.name, isFree = true)
        assertEquals(10, vpSplashAmount(unit)) // SPLASH_1 and SPLASH_2: 5 + 5
        unit.destroy()
        val freeOnly = attacker(game, a, five)
        assertEquals(5, vpSplashAmount(freeOnly))
    }

    @Test
    fun `six neighbours only and stable snapshot order`() {
        val (game, a, b) = setup()
        val unit = attacker(game, a)
        val target = game.getTile(0, 0)
        val neighbors = target.neighbors.toList()
        assertEquals(6, neighbors.size)
        val victims = neighbors.map { game.addUnit("Warrior", b, it) }
        val centre = game.addUnit("Warrior", b, target)
        val outside = game.addUnit("Warrior", b, game.getTile(2, 0))
        val found = vpAdjacentVictims(unit, target, false)
        assertEquals(victims.toSet(), found.toSet())
        assertFalse(centre in found)
        assertFalse(outside in found)
        assertEquals(found.sortedWith(compareBy({ it.currentTile.position.x }, { it.currentTile.position.y })), found)
        dealVpAdjacentDamage(unit, target, 5, false)
        assertTrue(victims.all { it.health == 95 })
        assertEquals(100, centre.health)
        assertEquals(100, outside.health)
    }

    @Test
    fun `diplomacy trade and fortification filters`() {
        val (game, a, b) = setup()
        val neutral = game.addCiv()
        val barb = game.addBarbarianCiv()
        val unit = attacker(game, a)
        val target = game.getTile(0, 0)
        val neighbors = target.neighbors.toList()
        val enemy = game.addUnit("Warrior", b, neighbors[0])
        val neutralUnit = game.addUnit("Warrior", neutral, neighbors[1])
        val barbarian = game.addUnit("Warrior", barb, neighbors[2])
        val trade = game.createBaseUnit("Civilian", "Can establish trade routes with a base range of [10] tiles, travelling [2] tiles per turn")
        val trader = game.addUnit(trade.name, b, neighbors[3])
        val marked = game.createTileImprovement(fort)
        val protected = game.addUnit("Warrior", b, neighbors[4])
        neighbors[4].setImprovement(marked.name)
        val unmarked = game.createTileImprovement()
        val unprotected = game.addUnit("Warrior", b, neighbors[5])
        neighbors[5].setImprovement(unmarked.name)
        val victims = vpAdjacentVictims(unit, target, false)
        assertTrue(enemy in victims)
        assertTrue(barbarian in victims)
        assertTrue(unprotected in victims)
        assertFalse(neutralUnit in victims)
        assertFalse(trader in victims)
        assertFalse(protected in victims)
        neighbors[4].improvementIsPillaged = true
        assertTrue(protected in vpAdjacentVictims(unit, target, false))
        unprotected.destroy()
        val friend = game.addUnit("Warrior", a, neighbors[5])
        assertFalse(friend in vpAdjacentVictims(unit, target, false))
    }

    @Test
    fun `stacked military civilian and embarked units all take damage`() {
        val (game, a, b) = setup()
        val unit = attacker(game, a)
        val target = game.getTile(0, 0)
        val sea = game.setTileTerrain(game.getTile(1, 0).position, "Coast")
        for (tech in game.ruleset.technologies.keys) b.tech.addTechnology(tech)
        val ship = game.addUnit("Frigate", b, sea)
        val embarked = game.addUnit("Warrior", b, sea)
        val land = game.getTile(0, 1)
        val soldier = game.addUnit("Warrior", b, land)
        val civilian = game.addUnit("Worker", b, land)
        assertTrue(embarked.isEmbarked())
        dealVpAdjacentDamage(unit, target, 5, false)
        for (victim in listOf(ship, embarked, soldier, civilian)) assertEquals(95, victim.health)
    }

    @Test
    fun `cities and forts protect only eligible occupants`() {
        val (game, a, b) = setup()
        val unit = attacker(game, a)
        val target = game.getTile(0, 0)
        val city = game.addCity(b, game.getTile(1, 0))
        val garrison = game.addUnit("Warrior", b, city.getCenterTile())
        val fortTile = game.getTile(0, 1)
        val victim = game.addUnit("Warrior", b, fortTile)
        fortTile.setImprovement(game.createTileImprovement(fort).name)
        fortTile.setOwningCity(city)
        assertFalse(garrison in vpAdjacentVictims(unit, target, false))
        assertFalse(victim in vpAdjacentVictims(unit, target, false))
        val enemyCity = game.addCity(a, game.getTile(-4, -2))
        fortTile.setOwningCity(enemyCity)
        assertTrue(victim in vpAdjacentVictims(unit, target, false))
    }

    @Test
    fun `indirect fire bypasses line of sight but not range`() {
        val (game, a, b) = setup()
        val unit = attacker(game, a)
        val target = game.getTile(0, 0)
        val victim = game.addUnit("Warrior", b, game.getTile(1, 0))
        game.setTileTerrain(game.getTile(-1, 0).position, "Mountain")
        a.viewableTiles = a.viewableTiles + victim.currentTile
        assertFalse(victim in vpAdjacentVictims(unit, target))
        unit.destroy()
        val indirect = attacker(game, a, "Ranged attacks may be performed over obstacles")
        a.viewableTiles = emptySet()
        assertFalse(victim in vpAdjacentVictims(indirect, target))
        a.viewableTiles = a.viewableTiles + victim.currentTile
        assertTrue(victim in vpAdjacentVictims(indirect, target))
        indirect.baseUnit.range = 2
        assertFalse(victim in vpAdjacentVictims(indirect, target))
    }

    @Test
    fun `visible forested hill may still block ranged fire`() {
        val (game, a, b) = setup()
        val unit = attacker(game, a)
        unit.baseUnit.range = 2
        game.setTileTerrainAndFeatures(game.getTile(-1, 0).position, Constants.grassland, Constants.hill)
        val tile = game.setTileTerrainAndFeatures(game.getTile(0, 0).position, Constants.grassland, Constants.hill, Constants.forest)
        val victim = game.addUnit("Warrior", b, tile)
        a.viewableTiles = a.viewableTiles + tile
        assertTrue(tile in tile.tileMap.getViewableTiles(unit.currentTile.position, 2))
        assertFalse(victim in vpAdjacentVictims(unit, game.getTile(1, 0)))
    }

    @Test
    fun `air ignores direct line of sight`() {
        val (game, a, b) = setup()
        game.addCity(a, game.getTile(-2, 0))
        val base = game.createBaseUnit("Bomber")
        base.range = 4
        val unit = game.addUnit(base.name, a, game.getTile(-2, 0))
        val victim = game.addUnit("Warrior", b, game.getTile(1, 0))
        game.setTileTerrain(game.getTile(-1, 0).position, Constants.mountain)
        a.viewableTiles = a.viewableTiles + victim.currentTile
        assertTrue(victim in vpAdjacentVictims(unit, game.getTile(0, 0)))
    }

    @Test
    fun `civilization indirect fire also bypasses line of sight`() {
        val (game, a, b) = setup("Ranged attacks may be performed over obstacles")
        val unit = attacker(game, a)
        val victim = game.addUnit("Warrior", b, game.getTile(1, 0))
        game.setTileTerrain(game.getTile(-1, 0).position, "Mountain")
        a.viewableTiles = a.viewableTiles + victim.currentTile
        assertTrue(victim in vpAdjacentVictims(unit, game.getTile(0, 0)))
    }

    @Test
    fun `centered attacker bypasses range geometry`() {
        val (game, a, b) = setup()
        val unit = attacker(game, a)
        unit.baseUnit.range = 0
        val victim = game.addUnit("Warrior", b, game.getTile(-1, 0))
        assertTrue(victim in vpAdjacentVictims(unit, unit.currentTile))
    }

    @Test
    fun `embarked ranged source cannot strike adjacent plots`() {
        val (game, a, b) = setup()
        game.setTileTerrain(game.getTile(-2, 0).position, "Coast")
        for (tech in game.ruleset.technologies.keys) a.tech.addTechnology(tech)
        val unit = attacker(game, a)
        val victim = game.addUnit("Warrior", b, game.getTile(-1, 0))
        assertTrue(unit.isEmbarked())
        assertFalse(victim in vpAdjacentVictims(unit, game.getTile(0, 0)))
        assertTrue(victim in vpAdjacentVictims(unit, game.getTile(0, 0), false))
    }

    @Test
    fun `range constraint can be bypassed for on kill effects`() {
        val (game, a, b) = setup()
        val unit = attacker(game, a)
        unit.baseUnit.range = 1
        val target = game.getTile(0, 0)
        val victim = game.addUnit("Warrior", b, game.getTile(1, 0))
        val edge = game.addUnit("Warrior", b, game.getTile(-1, 0))
        assertFalse(victim in vpAdjacentVictims(unit, target))
        assertTrue(edge in vpAdjacentVictims(unit, target))
        assertTrue(victim in vpAdjacentVictims(unit, target, false))
        val noticeCount = b.notifications.size
        dealVpAdjacentDamage(unit, target, 0, false)
        assertEquals(100, victim.health)
        assertEquals(noticeCount, b.notifications.size)
        dealVpAdjacentDamage(unit, target, 5)
        assertEquals(100, victim.health)
        dealVpAdjacentDamage(unit, target, 5, false)
        assertEquals(95, victim.health)
        dealVpAdjacentDamage(unit, target, 1, false)
        assertEquals(94, victim.health)
    }

    @Test
    fun `only military collateral earns victory yields and collateral does not chain`() {
        val (game, a, b) = setup("Gain [7] [Gold] <upon defeating a [All] unit>")
        game.addCity(a, game.getTile(-5, 0))
        val unit = attacker(game, a, five)
        val target = game.getTile(0, 0)
        val military = game.addUnit("Warrior", b, game.getTile(1, 0))
        val civilian = game.addUnit("Worker", b, game.getTile(0, 1))
        val survivor = game.addUnit("Warrior", b, game.getTile(1, 1))
        val outside = game.addUnit("Warrior", b, game.getTile(2, 0))
        military.health = 5
        civilian.health = 5
        survivor.health = 6
        val before = a.gold
        dealVpAdjacentDamage(unit, target, 5, false)
        assertTrue(military.isDestroyed)
        assertTrue(civilian.isDestroyed)
        assertEquals(before + 7, a.gold)
        assertEquals(100, outside.health)
        assertEquals(0, unit.promotions.XP)
    }

    @Test
    fun `city winner selects its city for victory yields`() {
        val (game, a, b) = setup()
        val capital = game.addCity(a, game.getTile(-5, 0))
        capital.cityConstructions.addBuilding(game.createBuilding("Gain [1000] [Gold] <upon defeating a [Military] unit> <in this city>"))
        val city = game.addCity(a, game.getTile(-3, -3))
        val building = game.createBuilding("Gain [7] [Gold] <upon defeating a [Military] unit> <in this city>")
        city.cityConstructions.addBuilding(building)
        val victim = game.addUnit("Warrior", b, game.getTile(-2, -3))
        victim.health = 1
        val before = a.gold
        Battle.attack(CityCombatant(city), MapUnitCombatant(victim))
        assertTrue(victim.isDestroyed)
        assertEquals(before + 7, a.gold)
    }

    @Test
    fun `victory yield uses greater ranged strength`() {
        val (game, a, b) = setup("Gain [100]% of the triggering amount as [Gold] <upon defeating a [Military] unit>")
        game.addCity(a, game.getTile(-5, 0))
        val unit = attacker(game, a)
        val base = game.createBaseUnit("Archery")
        base.strength = 1
        base.rangedStrength = 10
        val victim = game.addUnit(base.name, b, game.getTile(1, 0))
        victim.health = 5
        val before = a.gold
        dealVpAdjacentDamage(unit, game.getTile(0, 0), 5, false)
        assertEquals(before + 10, a.gold)
    }

    @Test
    fun `kill yield sees victim health before lethal damage`() {
        val (game, a, b) = setup("Gain [7] [Gold] <upon defeating a [Wounded] unit>")
        game.addCity(a, game.getTile(-5, 0))
        val unit = attacker(game, a)
        val target = game.getTile(0, 0)
        val victim = game.addUnit("Warrior", b, game.getTile(1, 0))
        val before = a.gold
        dealVpAdjacentDamage(unit, target, 100, false)
        assertTrue(victim.isDestroyed)
        assertEquals(before, a.gold)
    }

    @Test
    fun `lethal boundary removes unit notifies and awards no combat XP`() {
        val (game, a, b) = setup()
        val unit = attacker(game, a)
        val target = game.getTile(0, 0)
        val exact = game.addUnit("Warrior", b, game.getTile(1, 0))
        val short = game.addUnit("Warrior", b, game.getTile(0, 1))
        exact.health = 5
        short.health = 6
        dealVpAdjacentDamage(unit, target, 5, false)
        assertTrue(exact.isDestroyed)
        assertEquals(1, short.health)
        assertEquals(0, unit.promotions.XP)
        val notices = b.notifications.filter { it.text.contains("splash damage") }
        assertEquals(2, notices.size)
        assertTrue(NotificationIcon.War in notices[0].icons)
        assertTrue(NotificationIcon.Death in notices[1].icons)
        assertEquals(5, short.damageTakenThisTurn)
    }
}
