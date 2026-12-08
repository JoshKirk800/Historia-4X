package com.unciv.logic.battle

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpSplashExecutionTests {
    private val five = "[5] splash damage from VP promotion"

    private fun scenario(enabled: Boolean = true, cityCombat: Boolean = false, civilianDamage: Int = 12,
                         civUnique: String? = null, block: (TestGame, Civilization, Civilization) -> Unit) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val c = game.ruleset.modOptions.constants
        val oldSplash = c.splashDamageLikeVp
        val oldCity = c.cityCombatLikeVp
        val oldCombat = c.combatHealthStrengthLikeVp
        val oldDamage = c.combatDamage
        try {
            c.splashDamageLikeVp = enabled
            c.cityCombatLikeVp = cityCombat
            c.combatHealthStrengthLikeVp = true
            c.combatDamage = c.combatDamage.copy(rangedBase = 1200, rangedRandom = 0, rangedCivilianDamage = civilianDamage)
            game.makeHexagonalMap(6)
            game.gameInfo.turns = 42
            val a = if (civUnique == null) game.addCiv() else game.addCiv(civUnique)
            val b = game.addCiv(isPlayer = true)
            a.diplomacyFunctions.makeCivilizationsMeet(b)
            a.getDiplomacyManager(b)!!.declareWar()
            block(game, a, b)
        } finally {
            c.splashDamageLikeVp = oldSplash
            c.cityCombatLikeVp = oldCity
            c.combatHealthStrengthLikeVp = oldCombat
            c.combatDamage = oldDamage
        }
    }

    private fun ranged(game: TestGame, civ: Civilization, vararg uniques: String, x: Int = -2, strength: Int = 10, range: Int = 4): MapUnit {
        val base = game.createBaseUnit("Archery", *uniques)
        base.strength = strength
        base.rangedStrength = strength
        base.range = range
        return game.addUnit(base.name, civ, game.getTile(x, 0))
    }

    private fun collateral(game: TestGame, a: Civilization, b: Civilization): MapUnit {
        val unit = game.addUnit("Warrior", b, game.getTile(1, 0))
        a.viewableTiles = a.viewableTiles + unit.currentTile
        return unit
    }

    @Test
    fun `unit splash uses summed values and capped primary damage`() {
        // VP SPLASH_1 + SPLASH_2 = 5 + 5 = 10. Civilian ranged damage is fixed by the fixture.
        for ((damage, health, expected) in listOf(Triple(3, 100, 3), Triple(10, 100, 10),
                Triple(12, 100, 10), Triple(12, 3, 3))) {
            scenario(civilianDamage = damage) { game, a, b ->
                val attacker = ranged(game, a, five, five)
                val target = game.addUnit("Worker", b, game.getTile(0, 0)).also { it.health = health }
                val neighbor = collateral(game, a, b)
                val outside = game.addUnit("Warrior", b, game.getTile(2, 0))
                Battle.attack(MapUnitCombatant(attacker), MapUnitCombatant(target))
                assertEquals("damage=$damage hp=$health", 100 - expected, neighbor.health)
                assertEquals(100, outside.health)
                assertEquals(health <= damage, target.isDestroyed)
            }
        }
    }

    @Test
    fun `splash occurs before the target is damaged`() = scenario { game, a, b ->
        val attacker = ranged(game, a, five, five)
        val target = game.addUnit("Worker", b, game.getTile(0, 0))
        val neighbor = collateral(game, a, b)
        var neighborHealthAtPrimary = -1
        val observingDefender = object : MapUnitCombatant(target) {
            override fun takeDamage(damage: Int) {
                neighborHealthAtPrimary = neighbor.health
                super.takeDamage(damage)
            }
        }
        Battle.takeDamage(MapUnitCombatant(attacker), observingDefender)
        assertEquals(90, neighborHealthAtPrimary)
        assertEquals(88, target.health)
    }

    @Test
    fun `city floor limits splash independently of city damage tracking`() {
        // expected = min(city damage, HP above the one-HP floor, 10); health 1 leaves nothing to store.
        for ((health, expectedFloor) in listOf(1 to 0, 2 to 1, 8 to 7, 200 to 10)) scenario { game, a, b ->
            val attacker = ranged(game, a, five, five)
            val city = game.addCity(b, game.getTile(0, 0))
            city.health = health
            val neighbor = collateral(game, a, b)
            val notifications = b.notifications.size
            val damage = BattleDamage.calculateDamageToDefender(MapUnitCombatant(attacker), CityCombatant(city))
            assertTrue("damage $damage", damage > 10)
            Battle.takeDamage(MapUnitCombatant(attacker), CityCombatant(city))
            assertEquals("health=$health", 100 - expectedFloor, neighbor.health)
            assertEquals(maxOf(1, health - damage), city.health)
            if (expectedFloor == 0) assertEquals(notifications, b.notifications.size)
        }
    }

    @Test
    fun `small city damage is the splash limit`() = scenario { game, a, b ->
        val base = game.createBaseUnit("Archery", five, five)
        base.strength = 6
        base.rangedStrength = 6
        base.range = 4
        val attacker = game.addUnit(base.name, a, game.getTile(-2, 0))
        val city = game.addCity(b, game.getTile(0, 0))
        val neighbor = collateral(game, a, b)
        val damage = BattleDamage.calculateDamageToDefender(MapUnitCombatant(attacker), CityCombatant(city))
        assertTrue("damage $damage", damage in 1..9)
        Battle.takeDamage(MapUnitCombatant(attacker), CityCombatant(city))
        assertEquals(100 - damage, neighbor.health)
    }

    @Test
    fun `military unit target uses its calculated ranged damage`() = scenario { game, a, b ->
        val attacker = ranged(game, a, five, five)
        val target = game.addUnit("Warrior", b, game.getTile(0, 0))
        val neighbor = collateral(game, a, b)
        val damage = BattleDamage.calculateDamageToDefender(MapUnitCombatant(attacker), MapUnitCombatant(target))
        assertTrue("damage $damage", damage > 10)
        Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
        assertEquals(90, neighbor.health)
        assertEquals(100 - damage, target.health)
    }

    @Test
    fun `garrison split uses the city share for splash`() = scenario(cityCombat = true) { game, a, b ->
        val attacker = ranged(game, a, five, five, strength = 10)
        val city = game.addCity(b, game.getTile(0, 0))
        val garrison = game.addUnit("Warrior", b, city.getCenterTile())
        val neighbor = collateral(game, a, b)
        val (cityShare, garrisonShare) = BattleDamage.calculateDamageToDefenderAndGarrison(MapUnitCombatant(attacker), CityCombatant(city))
        val whole = cityShare + garrisonShare
        assertTrue("share $cityShare + $garrisonShare", garrisonShare > 0 && cityShare < 10 && whole > cityShare && whole >= 10)
        val limitedByShare = cityShare.coerceAtMost(10)
        Battle.takeDamage(MapUnitCombatant(attacker), CityCombatant(city))
        assertEquals(100 - limitedByShare, neighbor.health)
        assertEquals(100 - garrisonShare, garrison.health)
    }

    @Test
    fun `lethal collateral awards killer victory yield before removal`() =
        scenario(civUnique = "Gain [7] [Gold] <upon defeating a [Military] unit>") { game, a, b ->
            game.addCity(a, game.getTile(-5, 0))
            val attacker = ranged(game, a, five, five)
            val target = game.addUnit("Worker", b, game.getTile(0, 0))
            val neighbor = collateral(game, a, b).also { it.health = 5 }
            val before = a.gold
            Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
            assertTrue(neighbor.isDestroyed)
            assertEquals(before + 7, a.gold)
        }

    @Test
    fun `melee and city bombard do not splash`() = scenario { game, a, b ->
        val meleeBase = game.createBaseUnit("Sword", five, five)
        meleeBase.strength = 10
        val melee = game.addUnit(meleeBase.name, a, game.getTile(-2, 0))
        val target = game.addUnit("Warrior", b, game.getTile(0, 0))
        val neighbor = collateral(game, a, b)
        Battle.takeDamage(MapUnitCombatant(melee), MapUnitCombatant(target))
        assertEquals(100, neighbor.health)
        val city = game.addCity(a, game.getTile(-5, 0))
        Battle.takeDamage(CityCombatant(city), MapUnitCombatant(target))
        assertEquals(100, neighbor.health)
    }

    @Test
    fun `air strikes do not splash`() = scenario { game, a, b ->
        game.addCity(a, game.getTile(-2, 0))
        val base = game.createBaseUnit("Bomber", five, five)
        base.strength = 20
        base.rangedStrength = 20
        base.range = 4
        val attacker = game.addUnit(base.name, a, game.getTile(-2, 0))
        val target = game.addUnit("Warrior", b, game.getTile(0, 0))
        val neighbor = collateral(game, a, b)
        Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
        assertEquals(100, neighbor.health)
    }

    @Test
    fun `support fire splashes using the real attacking unit`() = scenario { game, a, b ->
        val base = game.createBaseUnit("Sword", five, five, "Before engaging in combat performs an extra ranged attack with [100]% of melee combat strength")
        base.strength = 30
        // The real unit is melee (range 1), so the collateral tile must touch both attacker and target.
        val attackerTile = game.getTile(-1, 0)
        val targetTile = game.getTile(0, 0)
        val shared = attackerTile.neighbors.first { it in targetTile.neighbors }
        val attacker = game.addUnit(base.name, a, attackerTile)
        val target = game.addUnit("Warrior", b, targetTile).also { it.health = 1 }
        val neighbor = game.addUnit("Warrior", b, shared)
        a.viewableTiles = a.viewableTiles + shared
        Battle.attack(MapUnitCombatant(attacker), MapUnitCombatant(target))
        assertTrue(target.isDestroyed)
        assertEquals(attackerTile, attacker.getTile())
        assertEquals(99, neighbor.health) // stored support damage capped to the defender's 1 HP
    }

    @Test
    fun `main melee attack of a support fire unit does not splash again`() = scenario { game, a, b ->
        val base = game.createBaseUnit("Sword", five, five, "Before engaging in combat performs an extra ranged attack with [100]% of melee combat strength")
        base.strength = 30
        val attackerTile = game.getTile(-1, 0)
        val targetTile = game.getTile(0, 0)
        val shared = attackerTile.neighbors.first { it in targetTile.neighbors }
        val strong = game.createBaseUnit("Sword")
        strong.strength = 120
        val attacker = game.addUnit(base.name, a, attackerTile)
        val target = game.addUnit(strong.name, b, targetTile)
        val neighbor = game.addUnit("Warrior", b, shared)
        a.viewableTiles = a.viewableTiles + shared
        val support = BattleDamage.getExtraRangedAttackBonusDamage(MapUnitCombatant(attacker), MapUnitCombatant(target), targetTile).first
        assertTrue("support $support", support in 1..9)
        Battle.attack(MapUnitCombatant(attacker), MapUnitCombatant(target))
        assertTrue("melee also landed", target.health < 100 - support)
        assertEquals(100 - support, neighbor.health)
    }

    @Test
    fun `no unit splash source causes no collateral`() = scenario(civUnique = "[99] splash damage from VP promotion") { game, a, b ->
        val attacker = ranged(game, a)
        val target = game.addUnit("Worker", b, game.getTile(0, 0))
        val neighbor = collateral(game, a, b)
        Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
        assertEquals(100, neighbor.health)
    }

    @Test
    fun `defeated attacker causes no collateral`() = scenario { game, a, b ->
        val attacker = ranged(game, a, five)
        attacker.health = 0
        val target = game.addUnit("Worker", b, game.getTile(0, 0))
        val neighbor = collateral(game, a, b)
        Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
        assertEquals(100, neighbor.health)
    }

    @Test
    fun `neighbor beyond the attacker's range is not splashed`() = scenario { game, a, b ->
        val attacker = ranged(game, a, five, range = 2) // (1,0) is three tiles from (-2,0)
        val target = game.addUnit("Worker", b, game.getTile(0, 0))
        val neighbor = collateral(game, a, b)
        Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
        assertEquals(100, neighbor.health)
    }

    @Test
    fun `off path and enabled splash preserve primary damage and seeded randomness`() {
        fun run(enabled: Boolean, hasSplash: Boolean): Triple<Int, Float, Int> {
            var result = Triple(0, 0f, 0)
            scenario(enabled = enabled) { game, a, b ->
                val attacker = if (hasSplash) ranged(game, a, five, five) else ranged(game, a)
                val target = game.addUnit("Worker", b, game.getTile(0, 0))
                val neighbor = collateral(game, a, b)
                val defender = MapUnitCombatant(target)
                val damage = Battle.attack(MapUnitCombatant(attacker), defender)
                result = Triple(damage.attackerDealt, BattleDamage.getRandomness(defender), neighbor.health)
            }
            return result
        }
        val off = run(false, true)
        val noUnique = run(false, false)
        val on = run(true, true)
        assertEquals(noUnique, off)
        assertEquals(off.first, on.first)
        assertEquals(off.second, on.second)
        assertEquals(100, off.third)
        assertEquals(90, on.third)
    }
}
