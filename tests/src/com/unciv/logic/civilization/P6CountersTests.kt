package com.unciv.logic.civilization

import com.unciv.logic.automation.P6Counters
import com.unciv.logic.automation.diplomacy.ApproachPart6Ai
import com.unciv.logic.automation.diplomacy.PeaceAi
import com.unciv.logic.automation.diplomacy.WarDamageAi
import com.unciv.logic.automation.strategy.WarState
import com.unciv.logic.map.HexCoord
import com.unciv.models.ModConstants
import com.unciv.models.ruleset.ai.MajorCivApproach
import com.unciv.models.stats.Stat
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class P6CountersTests {
    private lateinit var game: TestGame
    private lateinit var civ: Civilization
    private lateinit var enemy: Civilization

    @Before fun setup() {
        P6Counters.enabled = false
        P6Counters.reset()
        game = TestGame()
        game.makeHexagonalMap(8)
        civ = game.addCiv(isPlayer = true)
        enemy = game.addCiv()
        game.addCity(civ, game.getTile(HexCoord.Zero), initialPopulation = 30)
        game.addCity(enemy, game.getTile(HexCoord(6, 0)), initialPopulation = 30)
        civ.diplomacyFunctions.makeCivilizationsMeet(enemy)
        civ.getDiplomacyManager(enemy)!!.declareWar()
        civ.ai.diplomacy.cachedWarValue = 650
        civ.ai.diplomacy.memoryOf(enemy).warWeariness = 260
        game.ruleset.modOptions.constants.apply {
            warWearinessLikeVp = true
            unitSupplyLikeVp = true
            unitSupplyWarWearinessLikeVp = true
            needsWarWearinessLikeVp = true
            unitCostWarWearinessLikeVp = true
            purchase = ModConstants.PurchaseConstants(goldPerProduction = 4.0, exponent = 0.88, visibleDivisor = 1)
        }
    }

    @After fun cleanup() { P6Counters.enabled = false; P6Counters.reset() }

    @Test fun `disabled calls and lifecycle`() {
        P6Counters.hit(P6Counters.SUPPLY_DEAD)
        P6Counters.add(P6Counters.SUPPLY_SLOTS_REMOVED, 5)
        assertTrue(P6Counters.snapshot().all { it == 0L })
        P6Counters.enabled = true
        P6Counters.hit(P6Counters.SUPPLY_DEAD)
        P6Counters.add(P6Counters.SUPPLY_SLOTS_REMOVED, -5)
        assertEquals(1L, P6Counters.snapshot()[P6Counters.SUPPLY_DEAD])
        assertEquals(-5L, P6Counters.snapshot()[P6Counters.SUPPLY_SLOTS_REMOVED])
        P6Counters.reset()
        assertTrue(P6Counters.snapshot().all { it == 0L })
    }

    @Test fun `supply needs and quote observations leave results unchanged`() {
        val sword = game.createBaseUnit("Sword").apply { cost = 100; strength = 8; movement = 2 }
        val city = civ.cities.first()
        val supply = civ.stats.getUnitSupplyBreakdown(false)
        val needs = civ.stats.needs.warWeariness()
        val price = sword.getStatBuyCost(city, Stat.Gold)
        P6Counters.reset()
        P6Counters.enabled = true
        val observedSupply = civ.stats.getUnitSupplyBreakdown(false)
        assertEquals(supply, observedSupply)
        assertEquals(needs, civ.stats.needs.warWeariness())
        assertEquals(price, sword.getStatBuyCost(city, Stat.Gold))
        val counts = P6Counters.snapshot()
        assertEquals(1L, counts[P6Counters.SUPPLY_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.SUPPLY_NONZERO])
        assertEquals(1L, counts[P6Counters.SUPPLY_LOWER])
        assertEquals((supply.beforeWarWeariness - supply.total).toLong(), counts[P6Counters.SUPPLY_SLOTS_REMOVED])
        assertEquals(1L, counts[P6Counters.NEEDS_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.NEEDS_NONZERO])
        assertEquals(needs.toLong(), counts[P6Counters.NEEDS_UNHAPPINESS])
        assertEquals(1L, counts[P6Counters.UNIT_COST_QUOTES])
        assertEquals(1L, counts[P6Counters.UNIT_COST_NONZERO])
        assertEquals(1L, counts[P6Counters.UNIT_COST_PRICE_CHANGED])
    }

    @Test fun `zero weariness is evaluated without a nonzero result`() {
        civ.ai.diplomacy.memoryOf(enemy).warWeariness = 0
        P6Counters.enabled = true
        assertEquals(0, civ.stats.needs.warWeariness())
        val counts = P6Counters.snapshot()
        assertEquals(1L, counts[P6Counters.NEEDS_EVALUATIONS])
        assertEquals(0L, counts[P6Counters.NEEDS_NONZERO])
    }

    @Test fun `off switches have no entries`() {
        val constants = game.ruleset.modOptions.constants
        constants.warWearinessLikeVp = false
        constants.unitSupplyWarWearinessLikeVp = false
        constants.needsWarWearinessLikeVp = false
        constants.unitCostWarWearinessLikeVp = false
        P6Counters.enabled = true
        civ.stats.getUnitSupplyBreakdown(false)
        assertEquals(0, civ.stats.needs.warWeariness())
        assertEquals(0, WarDamageAi.unitCostIncreasePercent(civ))
        assertTrue(P6Counters.snapshot().all { it == 0L })
    }

    @Test fun `war updates and approach effects count observed values`() {
        val constants = game.ruleset.modOptions.constants
        constants.cityNeedsLikeVp = false
        constants.warStateWarWearinessLikeVp = true
        constants.approachWarWearinessLikeVp = true
        constants.approachWeightsWarWearinessLikeVp = true
        civ.stats.happiness = -100
        civ.ai.diplomacy.memoryOf(enemy).warWeariness = 650
        P6Counters.enabled = true
        assertEquals(-80, WarDamageAi.warStateScore(civ, enemy, -40))
        assertTrue(WarDamageAi.isWarWearinessPenalty(civ, enemy))
        val weights = IntArray(MajorCivApproach.entries.size)
        ApproachPart6Ai.addWarWearinessWeights(civ, enemy, weights)
        val sum = weights.sumOf { it.toLong() }
        assertTrue(weights.any { it != 0 })
        WarDamageAi.applyWarDamage(civ, enemy, 100, noRating = true, noCommonFoe = true)
        val counts = P6Counters.snapshot()
        assertEquals(1L, counts[P6Counters.WAR_STATE_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.WAR_STATE_CHANGED])
        assertEquals(1L, counts[P6Counters.APPROACH_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.APPROACH_PENALTIES])
        assertEquals(1L, counts[P6Counters.WEIGHTS_CALLS])
        assertEquals(1L, counts[P6Counters.WEIGHTS_NONZERO])
        assertEquals(sum, counts[P6Counters.WEIGHTS_DELTA_SUM])
        assertEquals(1L, counts[P6Counters.WAR_DAMAGE_UPDATES])
        assertEquals(2L, counts[P6Counters.WAR_CHANGES])
        assertEquals(150L, counts[P6Counters.WAR_CHANGE_SUM])
        assertTrue(counts[P6Counters.WAR_READS] > 0)
        assertTrue(counts[P6Counters.WAR_TEAM_READS] > 0)
        WarDamageAi.doTurn(civ)
        assertEquals(1L, P6Counters.snapshot()[P6Counters.WAR_TURN_UPDATES])
    }

    @Test fun `peace evaluations count input and score effects`() {
        val constants = game.ruleset.modOptions.constants
        constants.cityNeedsLikeVp = false
        constants.peaceWillingnessWarWearinessLikeVp = true
        constants.peaceOffersWarWearinessLikeVp = true
        enemy.stats.happiness = -1
        enemy.ai.diplomacy.cachedWarValue = 650
        enemy.ai.diplomacy.memoryOf(civ).warWeariness = 650
        enemy.ai.diplomacy.memoryOf(civ).warProgress = -100
        enemy.ai.warStates.warStates[civ.civID] = WarState.Calm
        enemy.ai.warStates.turnsAtWar[civ.civID] = 30
        civ.ai.diplomacy.memoryOf(enemy).warValueLost = 100
        P6Counters.enabled = true
        PeaceAi.update(enemy, listOf(civ), game.ruleset.ai)
        val counts = P6Counters.snapshot()
        assertEquals(1L, counts[P6Counters.PEACE_WILLINGNESS_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.PEACE_WILLINGNESS_NONZERO])
        assertEquals(1L, counts[P6Counters.PEACE_OFFERS_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.PEACE_OFFERS_NONZERO])
        assertEquals(1L, counts[P6Counters.PEACE_OFFERS_SCORE_CHANGED])
    }

    @Test fun `defeated supply queries count only the enabled path`() {
        val constants = game.ruleset.modOptions.constants
        civ.hasEverOwnedOriginalCapital = true
        civ.cities = listOf()
        constants.unitSupplyDeadPlayerLikeVp = true
        P6Counters.enabled = true
        assertEquals(0, civ.stats.getUnitSupplyBreakdown(false).total)
        assertEquals(1L, P6Counters.snapshot()[P6Counters.SUPPLY_DEAD])
        constants.unitSupplyDeadPlayerLikeVp = false
        civ.stats.getUnitSupplyBreakdown(false)
        assertEquals(1L, P6Counters.snapshot()[P6Counters.SUPPLY_DEAD])
    }

    @Test fun `report has fixed names and order`() {
        val report = P6Counters.report()
        assertTrue(report.startsWith("## P6 switch counters\n"))
        assertTrue(report.indexOf("unitSupplyDeadPlayerLikeVp") < report.indexOf("warWearinessLikeVp"))
        assertTrue(report.indexOf("warWearinessLikeVp") < report.indexOf("peaceOffersWarWearinessLikeVp"))
        assertTrue(report.contains("not observable in the headless sim"))
        assertTrue(report.contains("not instrumented yet"))
        assertTrue(report.contains("supply-cap slots removed sum: 0"))
    }
}
