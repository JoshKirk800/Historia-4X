package com.unciv.models.ruleset

import com.unciv.logic.battle.Battle
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.logic.battle.vpAoeOnKillAmount
import com.unciv.logic.battle.vpSplashAmount
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.tile.Tile
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 *  The AOE damage on kill content of the Brave New World ruleset: PROMOTION_OVERRUN (10, Sipahi and Conquistador), PROMOTION_BREACHER (15) and the
 *  unselectable PROMOTION_GRENADIER (15, Carolean) of Vox Populi (CvUnit::getAOEDamageOnKill, V:CvUnit.cpp:22592-22596), with the switch the ruleset sets.
 */
@RunWith(BaseTestRunner::class)
class AoeContentTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private val ruleset get() = game.ruleset
    private val overrun = "[10] AOE damage on kill from VP promotion"
    private val grenadier = "[15] AOE damage on kill from VP promotion"

    @Test
    fun `Overrun and Breacher are chosen promotions of Vox Populi and Grenadier cannot be chosen`() {
        val overrunPromotion = ruleset.unitPromotions["Overrun"]!!
        assertEquals(listOf("Shock III", "Buffalo Loins"), overrunPromotion.prerequisites)
        assertEquals(listOf("[+25]% to Flank Attack bonuses", overrun), overrunPromotion.uniques)
        assertEquals(listOf("Sword", "Gunpowder", "Mounted", "Armored"), overrunPromotion.unitTypes)
        val breacher = ruleset.unitPromotions["Breacher"]!!
        assertEquals(listOf("Coastal Raider II"), breacher.prerequisites)
        assertEquals(listOf(grenadier), breacher.uniques)
        assertEquals(listOf("Melee Water"), breacher.unitTypes)
        val grenadierPromotion = ruleset.unitPromotions["Grenadier"]!!
        assertEquals(listOf(grenadier), grenadierPromotion.uniques)
        assertTrue("no unit type: it is only given", grenadierPromotion.unitTypes.isEmpty())
    }

    @Test
    fun `Overrun follows its prerequisites for the unit types it is written for`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(3)
        val civ = world.addCiv()
        val swordsman = world.addUnit("Swordsman", civ, world.getTile(0, 0))
        fun available(unit: MapUnit) = unit.promotions.getAvailablePromotions().map { it.name }.toSet()
        assertEquals(0, vpAoeOnKillAmount(swordsman))
        assertFalse("Overrun" in available(swordsman))
        for (name in listOf("Shock I", "Shock II", "Shock III")) swordsman.promotions.addPromotion(name, isFree = true)
        assertTrue("Overrun" in available(swordsman))
        assertFalse("Grenadier" in available(swordsman))
        swordsman.promotions.addPromotion("Overrun", isFree = true)
        assertEquals(10, vpAoeOnKillAmount(swordsman))
        assertFalse("Overrun" in available(swordsman))

        val archer = world.addUnit("Archer", civ, world.getTile(1, 0))
        for (name in listOf("Shock I", "Shock II", "Shock III")) archer.promotions.addPromotion(name, isFree = true)
        assertFalse("Overrun is for melee, mounted, gunpowder and armored units", "Overrun" in available(archer))

        world.setTileTerrain(world.getTile(-1, 0).position, "Coast")
        val galley = world.addUnit("Trireme", civ, world.getTile(-1, 0))
        assertEquals("Melee Water", galley.baseUnit.unitType)
        assertFalse("Breacher" in available(galley))
        for (name in listOf("Coastal Raider I", "Coastal Raider II")) galley.promotions.addPromotion(name, isFree = true)
        assertTrue("Breacher" in available(galley))
        galley.promotions.addPromotion("Breacher", isFree = true)
        assertEquals(15, vpAoeOnKillAmount(galley))
    }

    private fun created(civ: Civilization, name: String, tile: Tile): MapUnit {
        val unit = civ.units.placeUnitNearTile(tile.position, name)!!
        assertEquals(tile, unit.getTile())
        return unit
    }

    @Test
    fun `the Sipahi, the Conquistador, the Carolean and the Camel Archer start with the promotions of Vox Populi`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(3)
        val civ = world.addCiv()
        val sipahi = created(civ, "Sipahi", world.getTile(0, 0))
        assertTrue("Overrun" in sipahi.promotions.promotions)
        assertTrue("the ability and Formation I stay", sipahi.promotions.promotions.containsAll(listOf("[Sipahi] ability", "Formation I")))
        assertEquals(10, vpAoeOnKillAmount(sipahi))
        val conquistador = created(civ, "Conquistador", world.getTile(1, 0))
        assertEquals(setOf("[Conquistador] ability", "Overrun"), conquistador.promotions.promotions)
        assertEquals(10, vpAoeOnKillAmount(conquistador))
        val carolean = created(civ, "Carolean", world.getTile(-1, 0))
        assertEquals(setOf("March", "Grenadier"), carolean.promotions.promotions)
        assertEquals(15, vpAoeOnKillAmount(carolean))
        assertTrue("Grenadier is not offered a second time", carolean.promotions.getAvailablePromotions().none { it.name == "Grenadier" })
        val camel = created(civ, "Camel Archer", world.getTile(0, 1))
        assertEquals(setOf("Splash I"), camel.promotions.promotions)
        assertEquals(5, vpSplashAmount(camel))
        assertEquals("only a Ship of the Line has both", 10, vpSplashAmount(created(civ, "Ship of the Line", world.getTile(0, -1).also { world.setTileTerrain(it.position, "Coast") })))
        val warrior = world.addUnit("Warrior", civ, world.getTile(-1, 1))
        assertEquals(0, vpAoeOnKillAmount(warrior))
    }

    @Test
    fun `a Conquistador keeps Overrun when it upgrades`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(3)
        val civ = world.addCiv()
        for (tech in world.ruleset.technologies.keys) civ.tech.addTechnology(tech)
        val conquistador = created(civ, "Conquistador", world.getTile(0, 0))
        val upgrade = conquistador.upgrade.getUpgrades().single()
        conquistador.upgrade.performUpgrade(upgrade, isFree = true)
        val upgraded = civ.units.getUnitById(conquistador.id)!!
        assertEquals(upgrade.upgradedUnit.name, upgraded.name)
        assertTrue("Overrun" in upgraded.promotions.promotions)
        assertEquals(10, vpAoeOnKillAmount(upgraded))
    }

    @Test
    fun `an old save gets Overrun, Grenadier and Splash I on the units that list them, once, and nothing is taken away`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(3)
        val civ = world.addCiv()
        val sipahi = created(civ, "Sipahi", world.getTile(0, 0))
        val conquistador = created(civ, "Conquistador", world.getTile(1, 0))
        val carolean = created(civ, "Carolean", world.getTile(-1, 0))
        val camel = created(civ, "Camel Archer", world.getTile(0, 1))
        val ship = created(civ, "Ship of the Line", world.getTile(0, -1).also { world.setTileTerrain(it.position, "Coast") })
        val warrior = world.addUnit("Warrior", civ, world.getTile(-1, 1))
        // as saved before the promotions were listed: the earlier free promotion migration has run, the units never had them
        for (unit in listOf(sipahi, conquistador, carolean, camel)) unit.promotions.promotions.removeAll(setOf("Overrun", "Grenadier", "Splash I"))
        ship.promotions.promotions.remove("Splash II")
        warrior.promotions.promotions.add("Shock I")
        for (unit in listOf(sipahi, conquistador, carolean, camel, ship, warrior)) unit.updateUniques()
        world.gameInfo.freePromotionsMigrated = true
        assertEquals(0, vpAoeOnKillAmount(sipahi) + vpAoeOnKillAmount(carolean) + vpSplashAmount(camel))

        with(com.unciv.logic.BackwardCompatibility) { world.gameInfo.addMissingSplashAoePromotions() }

        assertEquals(setOf("[Sipahi] ability", "Formation I", "Overrun"), sipahi.promotions.promotions)
        assertEquals(10, vpAoeOnKillAmount(sipahi))
        assertEquals(setOf("[Conquistador] ability", "Overrun"), conquistador.promotions.promotions)
        assertEquals(setOf("March", "Grenadier"), carolean.promotions.promotions)
        assertEquals(15, vpAoeOnKillAmount(carolean))
        assertEquals(setOf("Splash I"), camel.promotions.promotions)
        assertEquals(5, vpSplashAmount(camel))
        assertEquals("only the listed set is given back: Splash II is not", setOf("Splash I"), ship.promotions.promotions)
        assertEquals(setOf("Shock I"), warrior.promotions.promotions)
        assertEquals("not paid for with experience", 0, sipahi.promotions.numberOfPromotions)
        assertTrue(world.gameInfo.clone().splashAoeCarriersMigrated)

        sipahi.promotions.removePromotion("Overrun")
        with(com.unciv.logic.BackwardCompatibility) { world.gameInfo.addMissingSplashAoePromotions() }
        assertFalse("a promotion lost after the migration is not given again", "Overrun" in sipahi.promotions.promotions)
    }

    /** (-1,0) attacks (0,0): (1,0) touches only the new tile, (-2,0) only the old one, [shared] both. */
    private class Ring(val world: TestGame, val a: Civilization, val b: Civilization, unitName: String) {
        val oldTile: Tile = world.getTile(-1, 0)
        val targetTile: Tile = world.getTile(0, 0)
        val shared: Tile = oldTile.neighbors.first { it in targetTile.neighbors }
        val newOnly: Tile = world.getTile(1, 0)
        val oldOnly: Tile = world.getTile(-2, 0)
        val outside: Tile = world.getTile(2, 0)
        val attacker: MapUnit = a.units.placeUnitNearTile(oldTile.position, unitName)!!.also { assertEquals(oldTile, it.getTile()) }
        val target: MapUnit = world.addUnit("Warrior", b, targetTile).also { it.health = 1 }
        val onNew: MapUnit = world.addUnit("Warrior", b, newOnly)
        val onShared: MapUnit = world.addUnit("Warrior", b, shared)
        val onOld: MapUnit = world.addUnit("Warrior", b, oldOnly)
        val onOutside: MapUnit = world.addUnit("Warrior", b, outside)

        fun attack() {
            Battle.attack(MapUnitCombatant(attacker), MapUnitCombatant(target))
            assertTrue(target.isDestroyed)
            assertEquals("the attacker advanced onto the killed unit's tile", targetTile, attacker.getTile())
        }
    }

    private fun ring(unitName: String, block: (Ring) -> Unit) {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(7)
        world.gameInfo.turns = 42
        val a = world.addCiv()
        val b = world.addCiv(isPlayer = true)
        a.diplomacyFunctions.makeCivilizationsMeet(b)
        a.getDiplomacyManager(b)!!.declareWar()
        block(Ring(world, a, b, unitName))
    }

    @Test
    fun `a Sipahi, a Conquistador and a Carolean that kill damage the ring of their new tile by 10, 10 and 15`() {
        for ((unit, expected) in listOf("Sipahi" to 90, "Conquistador" to 90, "Carolean" to 85)) ring(unit) { r ->
            r.attack()
            assertEquals(unit, expected, r.onNew.health)
            assertEquals(unit, expected, r.onShared.health)
            assertEquals("only the tile the attacker left", 100, r.onOld.health)
            assertEquals(100, r.onOutside.health)
        }
    }

    @Test
    fun `a unit without the promotion does nothing, and units on a fortification are spared`() {
        ring("Swordsman") { r ->
            r.attack()
            for (victim in listOf(r.onNew, r.onShared, r.onOld, r.onOutside)) assertEquals(100, victim.health)
        }
        for (improvement in listOf("Fort", "Citadel", "Chateau", "Oppidum", "Barbarian encampment")) ring("Sipahi") { r ->
            r.newOnly.setImprovement(improvement)
            r.attack()
            assertEquals(improvement, 100, r.onNew.health)
            assertEquals(improvement, 90, r.onShared.health)
        }
        ring("Sipahi") { r ->
            r.newOnly.setImprovement("Farm")
            r.attack()
            assertEquals("a farm protects nobody", 90, r.onNew.health)
        }
    }

    @Test
    fun `the AOE damage on kill is off when the switch is off`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val constants = world.ruleset.modOptions.constants
        constants.aoeDamageOnKillLikeVp = false
        try {
            world.makeHexagonalMap(7)
            world.gameInfo.turns = 42
            val a = world.addCiv()
            val b = world.addCiv(isPlayer = true)
            a.diplomacyFunctions.makeCivilizationsMeet(b)
            a.getDiplomacyManager(b)!!.declareWar()
            val r = Ring(world, a, b, "Sipahi")
            r.attack()
            assertEquals(100, r.onNew.health)
        } finally {
            constants.aoeDamageOnKillLikeVp = true
        }
    }
}
