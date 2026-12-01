package com.unciv.logic.automation.diplomacy

import com.unciv.logic.automation.strategy.WarState
import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.ai.AiDefine
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PeaceOfferWarWearinessTests {
    @Test
    fun `winning and even scores reduce acceptance without becoming concessions`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(30)
        val a = game.addCiv()
        val b = game.addCiv()
        val c = game.addCiv()
        val capital = game.addCity(a, game.getTile(HexCoord(-20, 0)))
        for (spot in listOf(HexCoord(-16, 0), HexCoord(-20, 4), HexCoord(-24, 0), HexCoord(-20, -4)))
            game.addCity(a, game.getTile(spot), initialPopulation = 9)
        game.addCity(b, game.getTile(HexCoord(20, 0)))
        game.addCity(c, game.getTile(HexCoord(0, 20)))
        a.diplomacyFunctions.makeCivilizationsMeet(b)
        b.getDiplomacyManager(a)!!.declareWar()
        a.ai.warStates.warStates[b.civID] = WarState.Calm
        a.ai.warStates.turnsAtWar[b.civID] = 10
        val memory = a.ai.diplomacy.memoryOf(b)
        memory.warProgress = -100
        a.ai.diplomacy.cachedWarValue = 650
        memory.warWeariness = 260
        val enemyValue = WarDamageAi.empireWarValue(b)
        val winningLoss = enemyValue / 10
        b.ai.diplomacy.memoryOf(a).warValueLost = winningLoss
        val constants = game.ruleset.modOptions.constants
        constants.cityNeedsLikeVp = false
        constants.warWearinessLikeVp = true
        constants.peaceOffersWarWearinessLikeVp = false
        a.stats.happiness = -1
        assertTrue(a.isEmpireUnhappy() && !a.isEmpireSuperUnhappy())
        assertEquals(5, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        // Losing one tenth of b's value gives approximately 20; weariness subtracts five.
        val winningScore = winningLoss * 200 / enemyValue
        assertTrue(winningScore >= 5)
        assertEquals(winningScore, WarDamageAi.warScore(a, b))
        val defines = game.ruleset.ai.defines
        val acceptKey = AiDefine.PEACE_WILLINGNESS_ACCEPT_THRESHOLD_ARMISTICE.name
        val settlementKey = AiDefine.PEACE_WILLINGNESS_ACCEPT_THRESHOLD_SETTLEMENT.name
        val offerKey = AiDefine.PEACE_WILLINGNESS_OFFER_THRESHOLD_ARMISTICE.name
        val previous = listOf(acceptKey, settlementKey, offerKey).associateWith { defines[it] }
        try {
            defines[acceptKey] = winningScore.toFloat()
            defines[settlementKey] = 1000f
            defines[offerKey] = 1f
            fun update() = PeaceAi.update(a, listOf(b), game.ruleset.ai)
            fun acceptance() = a.ai.diplomacy.treatyWillingToAccept(b)
            fun offer() = a.ai.diplomacy.treatyWillingToOffer(b)

            update()
            assertEquals("offer switch off", PeaceTreatyType.Armistice, acceptance())
            constants.peaceOffersWarWearinessLikeVp = true
            update()
            assertEquals(PeaceTreatyType.WhitePeace, acceptance())
            assertEquals(PeaceTreatyType.WhitePeace, offer())

            a.diplomacyFunctions.makeCivilizationsMeet(c)
            a.ai.diplomacy.memoryOf(c).warWeariness = 650
            assertEquals(c, WarDamageAi.highestWarWearinessPlayer(a))
            update()
            assertEquals("different wearier enemy", PeaceTreatyType.Armistice, acceptance())
            a.ai.diplomacy.memoryOf(c).warWeariness = 0
            a.stats.happiness = 0
            update()
            assertEquals("happy and not in terrible shape", PeaceTreatyType.Armistice, acceptance())
            a.ai.warStates.terribleShapeForWar = true
            update()
            assertEquals("terrible shape enables penalty", PeaceTreatyType.WhitePeace, acceptance())
            constants.warWearinessLikeVp = false
            update()
            assertEquals("base switch off", PeaceTreatyType.Armistice, acceptance())
            constants.warWearinessLikeVp = true
            a.ai.warStates.terribleShapeForWar = false
            a.stats.happiness = -1

            // A zero threshold distinguishes a floored score of zero from a negative score.
            defines[acceptKey] = 0f
            val smallLoss = enemyValue / 50
            val smallScore = smallLoss * 200 / enemyValue
            assertTrue(smallScore in 1..4)
            for (lost in listOf(0, smallLoss)) {
                b.ai.diplomacy.memoryOf(a).warValueLost = lost
                assertEquals(lost * 200 / enemyValue, WarDamageAi.warScore(a, b))
                update()
                assertEquals("zero or smaller than the penalty", PeaceTreatyType.Armistice, acceptance())
                assertEquals("original nonnegative score selects acceptance", PeaceTreatyType.WhitePeace, offer())
            }
            b.ai.diplomacy.memoryOf(a).warValueLost = winningLoss
            capital.health = 1
            update()
            assertEquals("critical state overrides acceptance", PeaceTreatyType.WhitePeace, acceptance())
        } finally {
            for ((key, value) in previous) if (value == null) defines.remove(key) else defines[key] = value
        }
    }

    @Test
    fun `unhappy wearier enemy increases concessions only on a loss`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(30)
        val a = game.addCiv()
        val b = game.addCiv()
        val c = game.addCiv()
        game.addCity(a, game.getTile(HexCoord(-20, 0)))
        for (spot in listOf(HexCoord(-16, 0), HexCoord(-20, 4), HexCoord(-24, 0), HexCoord(-20, -4)))
            game.addCity(a, game.getTile(spot), initialPopulation = 9)
        game.addCity(b, game.getTile(HexCoord(20, 0)))
        game.addCity(c, game.getTile(HexCoord(0, 20)))
        a.diplomacyFunctions.makeCivilizationsMeet(b)
        b.getDiplomacyManager(a)!!.declareWar()
        a.ai.warStates.warStates[b.civID] = WarState.Calm
        a.ai.warStates.turnsAtWar[b.civID] = 10
        val memory = a.ai.diplomacy.memoryOf(b)
        memory.warProgress = -100
        memory.warValueLost = 1000
        a.ai.diplomacy.cachedWarValue = 650
        memory.warWeariness = 260
        val constants = game.ruleset.modOptions.constants
        constants.cityNeedsLikeVp = false
        constants.warWearinessLikeVp = true
        a.stats.happiness = -1
        assertTrue(a.isEmpireUnhappy() && !a.isEmpireSuperUnhappy())
        assertEquals(5, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        val score = WarDamageAi.warScore(a, b)
        assertTrue("premise: a is losing", score < 0)
        val key = AiDefine.PEACE_WILLINGNESS_OFFER_THRESHOLD_ARMISTICE.name
        val defines = game.ruleset.ai.defines
        val previous = defines[key]
        val settlementKey = AiDefine.PEACE_WILLINGNESS_OFFER_THRESHOLD_SETTLEMENT.name
        val previousSettlement = defines[settlementKey]
        try {
            // The loss alone is below the armistice threshold; adding five crosses it.
            defines[key] = (-score + 5).toFloat()
            defines[settlementKey] = 1000f
            constants.peaceOffersWarWearinessLikeVp = false
            PeaceAi.update(a, listOf(b), game.ruleset.ai)
            assertEquals(PeaceTreatyType.WhitePeace, a.ai.diplomacy.treatyWillingToOffer(b))
            constants.peaceOffersWarWearinessLikeVp = true
            PeaceAi.update(a, listOf(b), game.ruleset.ai)
            assertEquals(PeaceTreatyType.Armistice, a.ai.diplomacy.treatyWillingToOffer(b))
            a.diplomacyFunctions.makeCivilizationsMeet(c)
            a.ai.diplomacy.memoryOf(c).warWeariness = 650
            assertEquals(c, WarDamageAi.highestWarWearinessPlayer(a))
            PeaceAi.update(a, listOf(b), game.ruleset.ai)
            assertEquals("b is not the wearier enemy", PeaceTreatyType.WhitePeace, a.ai.diplomacy.treatyWillingToOffer(b))
            a.ai.diplomacy.memoryOf(c).warWeariness = 0
            a.stats.happiness = 0
            PeaceAi.update(a, listOf(b), game.ruleset.ai)
            assertEquals("happy and not in terrible shape", PeaceTreatyType.WhitePeace, a.ai.diplomacy.treatyWillingToOffer(b))
            a.ai.warStates.terribleShapeForWar = true
            PeaceAi.update(a, listOf(b), game.ruleset.ai)
            assertEquals("terrible shape also enables the penalty", PeaceTreatyType.Armistice, a.ai.diplomacy.treatyWillingToOffer(b))
            constants.warWearinessLikeVp = false
            PeaceAi.update(a, listOf(b), game.ruleset.ai)
            assertEquals("base switch off", PeaceTreatyType.WhitePeace, a.ai.diplomacy.treatyWillingToOffer(b))
        } finally {
            if (previous == null) defines.remove(key) else defines[key] = previous
            if (previousSettlement == null) defines.remove(settlementKey) else defines[settlementKey] = previousSettlement
        }
    }
}
