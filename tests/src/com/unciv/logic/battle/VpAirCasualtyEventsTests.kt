package com.unciv.logic.battle

import com.unciv.logic.automation.diplomacy.WarDamageAi
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpAirCasualtyEventsTests {
    private fun scenario(block: (TestGame, Civilization, Civilization, Civilization) -> Unit) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val constants = game.ruleset.modOptions.constants
        val casualty = constants.airCasualtyEventsLikeVp
        val interception = constants.airInterceptionLikeVp
        val defense = constants.airDefenseLikeVp
        val cityCombat = constants.cityCombatLikeVp
        val weariness = constants.warWearinessLikeVp
        try {
            constants.airCasualtyEventsLikeVp = true
            constants.airInterceptionLikeVp = true
            constants.airDefenseLikeVp = true
            constants.cityCombatLikeVp = true
            constants.warWearinessLikeVp = true
            game.makeHexagonalMap(12)
            val a = game.addCiv()
            val b = game.addCiv()
            val c = game.addCiv()
            game.addCity(a, game.getTile(0, 0))
            game.addCity(b, game.getTile(3, 0))
            game.addCity(c, game.getTile(-3, 0))
            for ((x, y) in listOf(a to b, a to c, b to c)) {
                x.diplomacyFunctions.makeCivilizationsMeet(y)
                x.getDiplomacyManager(y)!!.declareWar()
            }
            block(game, a, b, c)
        } finally {
            constants.airCasualtyEventsLikeVp = casualty
            constants.airInterceptionLikeVp = interception
            constants.airDefenseLikeVp = defense
            constants.cityCombatLikeVp = cityCombat
            constants.warWearinessLikeVp = weariness
        }
    }

    private fun aircraft(game: TestGame, civ: Civilization, health: Int = 100, vararg uniques: String): MapUnit {
        val base = game.createBaseUnit("Bomber", *uniques)
        base.strength = 45
        base.rangedStrength = 45
        base.range = 8
        base.movement = 2
        return game.addUnit(base.name, civ, game.getTile(0, 0)).also { it.health = health }
    }

    private fun guard(game: TestGame, civ: Civilization, health: Int = 100, vararg uniques: String): MapUnit {
        val base = game.createBaseUnit("Sword", *uniques)
        base.strength = 45
        base.movement = 2
        base.interceptRange = 8
        return game.addUnit(base.name, civ, game.getTile(2, 0)).also { it.health = health }
    }

    private fun loss(owner: Civilization, killer: Civilization, value: Int, otherLoss: Int = 0) {
        val memory = owner.ai.diplomacy.memoryOf(killer)
        assertEquals(value, memory.warValueLost)
        assertEquals(value + otherLoss / 2, memory.warWeariness)
    }

    @Test
    fun `simultaneous deaths are independent with the switch and one sided without it`() {
        for (enabled in listOf(false, true)) scenario { game, a, b, _ ->
            game.ruleset.modOptions.constants.airCasualtyEventsLikeVp = enabled
            val bomber = aircraft(game, a, 1)
            val target = guard(game, b, 1, "[50] air defense")
            val av = WarDamageAi.unitWarValue(bomber.baseUnit, a)
            val bv = WarDamageAi.unitWarValue(target.baseUnit, b)
            Battle.attack(MapUnitCombatant(bomber), MapUnitCombatant(target))
            assertTrue(bomber.health <= 0 && target.health <= 0)
            loss(b, a, bv, if (enabled) av else 0)
            loss(a, b, if (enabled) av else 0, bv)
        }
    }

    @Test
    fun `lethal third party interception credits the unit or city target owner`() {
        for (city in listOf(false, true)) scenario { game, a, b, c ->
            val bomber = aircraft(game, a, 1)
            val base = game.createBaseUnit("Fighter", "[100]% chance to intercept air attacks")
            base.strength = 100
            base.rangedStrength = 100
            base.interceptRange = 8
            game.addUnit(base.name, c, game.getTile(-3, 0))
            val defender = if (city) CityCombatant(b.cities.first()) else MapUnitCombatant(guard(game, b))
            val before = defender.getHealth()
            val av = WarDamageAi.unitWarValue(bomber.baseUnit, a)
            Battle.attack(MapUnitCombatant(bomber), defender)
            assertTrue(bomber.health <= 0)
            assertEquals(before, defender.getHealth())
            loss(a, b, av)
            loss(a, c, 0)
        }
    }

    @Test
    fun `nonlethal interception and an evaded interception do not record attacker loss`() {
        for (evades in listOf(false, true)) scenario { game, a, b, c ->
            val bomber = if (evades) aircraft(game, a, 100, "[100]% chance to evade interception") else aircraft(game, a)
            val base = game.createBaseUnit("Fighter", "[100]% chance to intercept air attacks")
            base.strength = 45
            base.rangedStrength = 45
            base.interceptRange = 8
            game.addUnit(base.name, c, game.getTile(-3, 0))
            val target = guard(game, b)
            Battle.attack(MapUnitCombatant(bomber), MapUnitCombatant(target))
            assertTrue(bomber.health > 0)
            loss(a, b, 0)
            loss(a, c, 0)
        }
    }

    @Test
    fun `sweep without an interceptor records no loss`() = scenario { game, a, b, _ ->
        val sweeper = aircraft(game, a)
        AirInterception.airSweep(MapUnitCombatant(sweeper), game.getTile(2, 0))
        loss(a, b, 0)
        loss(b, a, 0)
    }

    @Test
    fun `nonlethal ground sweep records no casualty`() = scenario { game, a, b, _ ->
        val sweeper = aircraft(game, a)
        val aa = guard(game, b, 100, "[100]% chance to intercept air attacks")
        AirInterception.airSweep(MapUnitCombatant(sweeper), game.getTile(2, 0))
        assertTrue(sweeper.health in 1..99)
        assertEquals(100, aa.health)
        loss(a, b, 0)
        loss(b, a, 0)
    }

    @Test
    fun `air sweep records either participant and ground AA`() {
        for (ground in listOf(false, true)) for (killAttacker in listOf(false, true)) {
            if (ground && !killAttacker) continue
            scenario { game, a, b, _ ->
                val sweeper = aircraft(game, a, if (killAttacker) 1 else 100)
                val enemy = if (ground) guard(game, b, 100, "[100]% chance to intercept air attacks") else {
                    val base = game.createBaseUnit("Fighter", "[100]% chance to intercept air attacks")
                    base.strength = 45
                    base.rangedStrength = 45
                    base.movement = 2
                    base.interceptRange = 8
                    game.addUnit(base.name, b, game.getTile(3, 0)).also { it.health = 1 }
                }
                val av = WarDamageAi.unitWarValue(sweeper.baseUnit, a)
                val bv = WarDamageAi.unitWarValue(enemy.baseUnit, b)
                AirInterception.airSweep(MapUnitCombatant(sweeper), game.getTile(2, 0))
                val aLoss = if (sweeper.health <= 0) av else 0
                val bLoss = if (enemy.health <= 0) bv else 0
                assertTrue(if (killAttacker) aLoss > 0 else bLoss > 0)
                loss(a, b, aLoss, bLoss)
                loss(b, a, bLoss, aLoss)
            }
        }
    }

    @Test
    fun `air strike credits only a killed garrison`() {
        for (health in listOf(1, 100)) scenario { game, a, b, _ ->
            val bomber = aircraft(game, a)
            val garrison = game.addUnit("Warrior", b, game.getTile(3, 0)).also { it.health = health }
            val value = WarDamageAi.unitWarValue(garrison.baseUnit, b)
            Battle.attack(MapUnitCombatant(bomber), CityCombatant(b.cities.first()))
            assertEquals(health == 1, garrison.health <= 0)
            loss(b, a, if (health == 1) value else 0)
        }
    }

    @Test
    fun `surviving suicide attacker is not credited as a kill`() = scenario { game, a, b, _ ->
        val bomber = aircraft(game, a, 100, "Self-destructs when attacking")
        val target = guard(game, b)
        Battle.attack(MapUnitCombatant(bomber), MapUnitCombatant(target))
        loss(a, b, 0)
    }
}
