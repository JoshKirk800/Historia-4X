package com.unciv.logic.battle

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.LocationAction
import com.unciv.logic.civilization.NotificationIcon
import com.unciv.logic.map.HexCoord
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.tile.Tile
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** CvUnitCombat::ResolveMeleeCombat (V:CvUnitCombat.cpp:511-553): the area damage of a melee kill is dealt around the target plot after the attacker advanced onto it. */
@RunWith(BaseTestRunner::class)
class VpAoeOnKillTests {
    private val overrun = "[10] AOE damage on kill from VP promotion"
    private val breacher = "[15] AOE damage on kill from VP promotion"
    private val splash = "[5] splash damage from VP promotion"
    private val fort = "Blocks follow-up damage from VP promotions"
    private val supportFire = "Before engaging in combat performs an extra ranged attack with [100]% of melee combat strength"

    /** (-1,0) attacks (0,0): (1,0) touches only the new tile, (-2,0) only the old one, [shared] both */
    private class Ring(val game: TestGame, val a: Civilization, val b: Civilization) {
        val oldTile: Tile = game.getTile(-1, 0)
        val targetTile: Tile = game.getTile(0, 0)
        val shared: Tile = oldTile.neighbors.first { it in targetTile.neighbors }
        val newOnly: Tile = game.getTile(1, 0)
        val oldOnly: Tile = game.getTile(-2, 0)
        val outside: Tile = game.getTile(2, 0)
        lateinit var attacker: MapUnit
        lateinit var target: MapUnit
        lateinit var onNew: MapUnit
        lateinit var onShared: MapUnit
        lateinit var onOld: MapUnit
        lateinit var onOutside: MapUnit

        fun place(vararg uniques: String, strength: Int = 5, targetHealth: Int = 1, movement: Int = 2) {
            val base = game.createBaseUnit("Sword", *uniques)
            base.strength = strength
            base.movement = movement
            attacker = game.addUnit(base.name, a, oldTile)
            target = game.addUnit("Warrior", b, targetTile).also { it.health = targetHealth }
            onNew = game.addUnit("Warrior", b, newOnly)
            onShared = game.addUnit("Warrior", b, shared)
            onOld = game.addUnit("Warrior", b, oldOnly)
            onOutside = game.addUnit("Warrior", b, outside)
        }

        fun attack() = Battle.attack(MapUnitCombatant(attacker), MapUnitCombatant(target))
        val victims get() = listOf(onNew, onShared, onOld, onOutside)
    }

    private fun scenario(aoe: Boolean = true, splashOn: Boolean = false, civUnique: String? = null, block: (Ring) -> Unit) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val c = game.ruleset.modOptions.constants
        val oldAoe = c.aoeDamageOnKillLikeVp
        val oldSplash = c.splashDamageLikeVp
        try {
            c.aoeDamageOnKillLikeVp = aoe
            c.splashDamageLikeVp = splashOn
            game.makeHexagonalMap(7)
            game.gameInfo.turns = 42
            val a = if (civUnique == null) game.addCiv() else game.addCiv(civUnique)
            val b = game.addCiv(isPlayer = true)
            a.diplomacyFunctions.makeCivilizationsMeet(b)
            a.getDiplomacyManager(b)!!.declareWar()
            block(Ring(game, a, b))
        } finally {
            c.aoeDamageOnKillLikeVp = oldAoe
            c.splashDamageLikeVp = oldSplash
        }
    }

    private fun assertUntouched(r: Ring) = r.victims.forEach { assertEquals(100, it.health) }

    private fun assertKilledAndAdvanced(r: Ring) {
        assertTrue(r.target.isDestroyed)
        assertEquals(r.targetTile, r.attacker.getTile())
    }

    @Test
    fun `kill and advance damage the ring of the new tile by the full summed amount`() = scenario { r ->
        r.place(overrun, breacher)
        val primary = BattleDamage.calculateDamageToDefender(MapUnitCombatant(r.attacker), MapUnitCombatant(r.target))
        assertTrue("primary $primary must be below the amount", primary in 1..24)
        r.attack()
        assertKilledAndAdvanced(r)
        assertEquals(75, r.onNew.health)
        assertEquals(75, r.onShared.health)
        assertEquals(100, r.onOld.health) // touches only the tile the attacker left
        assertEquals(100, r.onOutside.health)
    }

    @Test
    fun `single sources give their own amount`() {
        for ((unique, expected) in listOf(overrun to 90, breacher to 85)) scenario { r ->
            r.place(unique)
            r.attack()
            assertKilledAndAdvanced(r)
            assertEquals(expected, r.onNew.health)
            assertEquals(expected, r.onShared.health)
        }
    }

    @Test
    fun `lethal collateral yields before removal and notifies after the move`() {
        fun gold(on: Boolean): Pair<Int, Ring?> {
            var result = 0
            var ring: Ring? = null
            scenario(aoe = on, civUnique = "Gain [7] [Gold] <upon defeating a [Military] unit>") { r ->
                r.place(overrun)
                r.onNew.health = 10
                val before = r.a.gold
                r.attack()
                result = r.a.gold - before
                assertEquals(on, r.onNew.isDestroyed)
                if (on) ring = r
            }
            return result to ring
        }
        val (off, _) = gold(false)
        val (on, ring) = gold(true)
        assertEquals(off + 7, on)
        val notices = ring!!.b.notifications.filter { it.text.contains("splash damage") }
        assertEquals(2, notices.size) // the destroyed one and the wounded one on the shared tile
        assertTrue(notices.any { NotificationIcon.Death in it.icons })
        val field = LocationAction::class.java.getDeclaredField("location").also { it.isAccessible = true }
        for (notice in notices) {
            val located = notice.actions.filterIsInstance<LocationAction>().map { field.get(it) as HexCoord }
            assertTrue("attacker location is the new tile: $located", ring.targetTile.position in located)
            assertFalse(ring.oldTile.position in located)
        }
    }

    @Test
    fun `no collateral when the defender survives`() = scenario { r ->
        r.place(overrun, strength = 30, targetHealth = 100)
        r.attack()
        assertFalse(r.target.isDestroyed)
        assertEquals(r.oldTile, r.attacker.getTile())
        assertUntouched(r)
    }

    @Test
    fun `no collateral without an advance`() {
        for (reason in listOf("no movement", "cannot move")) scenario { r ->
            r.place(overrun, *(if (reason == "cannot move") arrayOf("Cannot move") else emptyArray()))
            if (reason == "no movement") r.attacker.currentMovement = 0f
            r.attack()
            assertTrue(reason, r.target.isDestroyed)
            assertEquals(reason, r.oldTile, r.attacker.getTile())
            assertUntouched(r)
        }
    }

    @Test
    fun `no collateral from a suicide attacker`() = scenario { r ->
        r.place(overrun, "Self-destructs when attacking")
        r.attack()
        assertTrue(r.target.isDestroyed)
        assertTrue(r.attacker.isDestroyed)
        assertUntouched(r)
    }

    @Test
    fun `no collateral from a ranged kill`() = scenario { r ->
        val base = r.game.createBaseUnit("Archery", overrun)
        base.strength = 10
        base.rangedStrength = 10
        base.range = 4
        base.movement = 2
        r.place()
        r.attacker.destroy()
        r.attacker = r.game.addUnit(base.name, r.a, r.game.getTile(-3, 0))
        r.attack()
        assertTrue(r.target.isDestroyed)
        assertEquals(r.game.getTile(-3, 0), r.attacker.getTile())
        assertUntouched(r)
    }

    @Test
    fun `no collateral from an air kill`() = scenario { r ->
        val base = r.game.createBaseUnit("Bomber", overrun)
        base.strength = 10
        base.rangedStrength = 20
        base.range = 4
        base.movement = 2
        r.place()
        r.game.addCity(r.a, r.game.getTile(-3, 0))
        r.attacker.destroy()
        r.attacker = r.game.addUnit(base.name, r.a, r.game.getTile(-3, 0))
        r.attack()
        assertTrue(r.target.isDestroyed)
        assertUntouched(r)
    }

    @Test
    fun `no collateral from a kill by the extra ranged attack`() = scenario { r ->
        r.place(overrun, supportFire, strength = 30)
        r.attack()
        assertKilledAndAdvanced(r)
        assertUntouched(r)
    }

    @Test
    fun `no collateral when conquering a city`() = scenario { r ->
        r.game.addCity(r.b, r.game.getTile(5, 5))
        r.place(overrun, strength = 30)
        r.target.destroy()
        val city = r.game.addCity(r.b, r.targetTile)
        city.health = 1
        r.attacker.currentMovement = 2f
        Battle.attack(MapUnitCombatant(r.attacker), CityCombatant(city))
        assertEquals(r.a, city.civ)
        assertEquals(r.targetTile, r.attacker.getTile())
        assertTrue(r.victims.filter { it != r.target }.all { it.health == 100 })
    }

    @Test
    fun `no collateral when conquering a city that keeps one hit point`() = scenario { r ->
        val c = r.game.ruleset.modOptions.constants
        val oldLikeVp = c.conquestLikeVp
        val oldConstants = c.conquestConstants
        try {
            c.conquestLikeVp = true
            c.conquestConstants = oldConstants.copy(cityCaptureDamagePercent = 100)
            r.game.addCity(r.b, r.game.getTile(5, 5))
            r.place(overrun, strength = 30)
            r.target.destroy()
            val city = r.game.addCity(r.b, r.targetTile)
            city.health = 1
            Battle.attack(MapUnitCombatant(r.attacker), CityCombatant(city))
            assertEquals(r.a, city.civ)
            assertEquals(1, city.health) // the conquered city still counts as defeated (CityCombatant.isDefeated), a unit would be
            assertEquals(r.targetTile, r.attacker.getTile())
            assertTrue(r.victims.filter { it != r.target }.all { it.health == 100 })
        } finally {
            c.conquestLikeVp = oldLikeVp
            c.conquestConstants = oldConstants
        }
    }

    @Test
    fun `no collateral when the kill captures the military unit`() = scenario(civUnique = "When defeating a [Military] unit, earn [0] Gold and recruit it") { r ->
        r.place(overrun)
        r.attack()
        assertTrue(r.target.isDestroyed)
        val captured = r.targetTile.getUnits().single()
        assertEquals(r.a, captured.civ)
        assertEquals(r.oldTile, r.attacker.getTile())
        assertUntouched(r)
    }

    @Test
    fun `no collateral when capturing or destroying a civilian`() {
        for (uncapturable in listOf(false, true)) scenario { r ->
            r.place(overrun, strength = 30)
            r.target.destroy()
            val base = r.game.createBaseUnit("Civilian", *(if (uncapturable) arrayOf("Uncapturable") else emptyArray()))
            val civilian = r.game.addUnit(base.name, r.b, r.targetTile)
            Battle.attack(MapUnitCombatant(r.attacker), MapUnitCombatant(civilian))
            if (uncapturable) assertTrue(civilian.isDestroyed) else assertEquals(r.a, civilian.civ)
            assertTrue(r.victims.filter { it != r.target }.all { it.health == 100 })
        }
    }

    @Test
    fun `no collateral from a fort or city the attacker left`() {
        for (kind in listOf("city", "unowned fort", "own fort")) scenario { r ->
            r.place(overrun)
            when (kind) {
                "city" -> { r.attacker.destroy(); r.game.addCity(r.a, r.oldTile); r.attacker = r.game.addUnit(r.attacker.name, r.a, r.oldTile) }
                "unowned fort" -> r.oldTile.setImprovement(r.game.createTileImprovement(fort).name)
                else -> {
                    val city = r.game.addCity(r.a, r.game.getTile(-5, 0))
                    r.oldTile.setImprovement(r.game.createTileImprovement(fort).name)
                    r.oldTile.setOwningCity(city)
                }
            }
            r.attack()
            assertKilledAndAdvanced(r)
            assertUntouched(r)
        }
    }

    @Test
    fun `an enemy owned fort the attacker left does not stop collateral`() = scenario { r ->
        r.place(overrun)
        val city = r.game.addCity(r.b, r.game.getTile(-5, 0))
        r.oldTile.setImprovement(r.game.createTileImprovement(fort).name)
        r.oldTile.setOwningCity(city)
        r.attack()
        assertKilledAndAdvanced(r)
        assertEquals(90, r.onNew.health)
    }

    @Test
    fun `switch off leaves neighbours alone and the battle unchanged`() {
        fun run(on: Boolean, withUnique: Boolean): List<Any> {
            var result: List<Any> = emptyList()
            scenario(aoe = on) { r ->
                if (withUnique) r.place(overrun, breacher) else r.place()
                val damage = r.attack()
                result = listOf(damage.attackerDealt, damage.defenderDealt, r.attacker.health, r.attacker.getTile().position, r.target.isDestroyed,
                    BattleDamage.getRandomness(MapUnitCombatant(r.attacker)), r.attacker.currentMovement, r.b.notifications.size) +
                    r.victims.map { it.health }
            }
            return result
        }
        val off = run(false, true)
        assertEquals(run(false, false), off)
        assertEquals(listOf(100, 100, 100, 100), off.takeLast(4))
        val on = run(true, true)
        assertEquals(off.take(7), on.take(7)) // the primary battle is identical
        assertEquals(listOf(75, 75, 100, 100), on.takeLast(4))
        assertEquals(run(true, false), off) // amount 0 changes nothing, not even notifications
    }

    @Test
    fun `civilization source is ignored`() = scenario(civUnique = "[99] AOE damage on kill from VP promotion") { r ->
        r.place()
        r.attack()
        assertKilledAndAdvanced(r)
        assertUntouched(r)
    }

    @Test
    fun `aoe and splash switches are independent`() {
        for (aoe in listOf(false, true)) for (splashOn in listOf(false, true)) {
            scenario(aoe = aoe, splashOn = splashOn) { r ->
                r.place(overrun, splash)
                r.attack()
                assertKilledAndAdvanced(r)
                assertEquals("melee aoe=$aoe splash=$splashOn", if (aoe) 90 else 100, r.onNew.health)
            }
            scenario(aoe = aoe, splashOn = splashOn) { r ->
                val base = r.game.createBaseUnit("Archery", overrun, splash)
                base.strength = 20
                base.rangedStrength = 20
                base.range = 4
                base.movement = 2
                r.place()
                r.attacker.destroy()
                r.attacker = r.game.addUnit(base.name, r.a, r.game.getTile(-3, 0))
                r.target.health = 100
                r.a.viewableTiles = r.a.viewableTiles + r.onNew.currentTile + r.onShared.currentTile
                val stored = BattleDamage.calculateDamageToDefender(MapUnitCombatant(r.attacker), MapUnitCombatant(r.target))
                assertTrue("stored $stored", stored >= 5)
                r.attack()
                assertFalse(r.target.isDestroyed)
                assertEquals("ranged aoe=$aoe splash=$splashOn", if (splashOn) 95 else 100, r.onNew.health)
            }
        }
    }

    @Test
    fun `collateral does not chain`() = scenario { r ->
        r.place(overrun)
        r.onNew.health = 5
        r.attack()
        assertTrue(r.onNew.isDestroyed)
        assertEquals(100, r.onOutside.health)
    }
}
