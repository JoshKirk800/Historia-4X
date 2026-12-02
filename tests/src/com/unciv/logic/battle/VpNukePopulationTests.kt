package com.unciv.logic.battle

import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpNukePopulationTests {
    private fun populationLoss(population: Int, percent: Int, modifier: Int, level: Int): Int {
        val method = Nuke::class.java.declaredMethods.single { it.name.startsWith("vpPopulationLoss") }
        return method.invoke(Nuke, population, percent, modifier, level) as Int
    }

    @Test
    fun `integer stages and minimum deaths`() {
        // 10 * 35 / 100 = 3, then 3 * 150 / 100 = 4; one rounding gives 5.
        assertEquals(4, populationLoss(10, 35, 50, 1))
        // 9 * 67 / 100 = 6, then 6 * 50 / 100 = 3.
        assertEquals(3, populationLoss(9, 67, -50, 2))
        assertEquals(1, populationLoss(8, 30, -100, 1))
        assertEquals(2, populationLoss(8, 60, -100, 2))
        assertEquals(0, populationLoss(1, 60, -100, 2))
        assertEquals(4, populationLoss(5, 78, 100, 2))
    }

    private fun attack(strength: Int, enabled: Boolean, tracking: Boolean, population: Int, shelters: Int, cityCombat: Boolean = false) {
        val game = TestGame()
        game.makeHexagonalMap(4)
        val constants = game.ruleset.modOptions.constants
        val oldSwitch = constants.nukePopulationLossLikeVp
        val oldCombat = constants.cityCombatLikeVp
        val oldTracking = constants.cityDamageTrackingLikeVp
        try {
            constants.nukePopulationLossLikeVp = enabled
            constants.cityCombatLikeVp = cityCombat
            constants.cityDamageTrackingLikeVp = tracking
            val attacker = game.addCiv()
            val defender = game.addCiv()
            val city = game.addCity(defender, game.getTile(2, 0), initialPopulation = population)
            for (i in 0 until shelters) {
                val building = game.createBuilding("Population loss from nuclear attacks [-50]% [in this city]")
                city.cityConstructions.addBuilding(building.name)
            }
            game.addCity(attacker, game.getTile(0, 1))
            val unit = game.addUnit(if (strength == 1) "Atomic Bomb" else "Nuclear Missile", attacker, game.getTile(0, 1))
            if (cityCombat) city.health = 10
            val healthBefore = city.health
            Battle.attackOrNuke(MapUnitCombatant(unit), AttackableTile(unit.getTile(), city.getCenterTile(), 0f, null))
            assertTrue(city.getCenterTile().isCityCenter())
            val expectedLoss = if (enabled) minOf(strength, population - 1) else 0
            assertEquals(population - expectedLoss, city.population.population)
            if (cityCombat && enabled) assertEquals(1, city.health)
            // The fixture has a uranium deficit, so the normal half-health hit is halved again.
            if (cityCombat) assertEquals(if (tracking) 0 else healthBefore / 4, city.damageTakenThisTurn)
        } finally {
            constants.nukePopulationLossLikeVp = oldSwitch
            constants.cityCombatLikeVp = oldCombat
            constants.cityDamageTrackingLikeVp = oldTracking
        }
    }

    @Test
    fun `shelters add and minimum applies for both strengths`() {
        for (strength in 1..2) for (tracking in listOf(false, true))
            attack(strength, true, tracking, 20, 2, true)
    }

    @Test
    fun `level two uses its own population percentage`() {
        val game = TestGame()
        game.makeHexagonalMap(4)
        val constants = game.ruleset.modOptions.constants
        val old = constants.nukePopulationLossLikeVp
        try {
            constants.nukePopulationLossLikeVp = true
            val attacker = game.addCiv()
            val defender = game.addCiv()
            val city = game.addCity(defender, game.getTile(2, 0), initialPopulation = 100)
            game.addCity(attacker, game.getTile(0, 1))
            val unit = game.addUnit("Nuclear Missile", attacker, game.getTile(0, 1))
            Battle.attackOrNuke(MapUnitCombatant(unit), AttackableTile(unit.getTile(), city.getCenterTile(), 0f, null))
            assertTrue(city.population.population in 22..40)
        } finally {
            constants.nukePopulationLossLikeVp = old
        }
    }

    @Test
    fun `capital at one population survives`() {
        attack(2, true, true, 1, 2)
    }

    @Test
    fun `disabled switch preserves multiplicative shelter protection`() {
        // Two -50% shelters multiply to 25%, so a small population rounds down to zero.
        attack(1, false, false, 2, 2)
    }
}
