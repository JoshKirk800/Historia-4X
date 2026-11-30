package com.unciv.logic.automation.diplomacy

import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.ai.AiDefine
import com.unciv.models.ruleset.ai.MajorCivApproach
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class ApproachWearinessWeightsTests {
    @Test
    fun `wearier enemy gains peaceful weights by unhappiness severity`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(12)
        val a = game.addCiv()
        val b = game.addCiv()
        val c = game.addCiv()
        game.addCity(a, game.getTile(HexCoord(0, 0)))
        for (spot in listOf(HexCoord(0, 4), HexCoord(4, 0), HexCoord(-4, 0), HexCoord(0, -4)))
            game.addCity(a, game.getTile(spot), initialPopulation = 9)
        game.addCity(b, game.getTile(HexCoord(8, 0)))
        game.addCity(c, game.getTile(HexCoord(-8, 0)))
        a.diplomacyFunctions.makeCivilizationsMeet(b)
        a.diplomacyFunctions.makeCivilizationsMeet(c)
        a.ai.diplomacy.cachedWarValue = 650
        a.ai.diplomacy.memoryOf(b).warWeariness = 260
        a.ai.diplomacy.memoryOf(c).warWeariness = 58
        val constants = game.ruleset.modOptions.constants
        constants.cityNeedsLikeVp = false
        constants.warWearinessLikeVp = true
        constants.approachWeightsWarWearinessLikeVp = true
        assertEquals(5, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        fun weights(other: com.unciv.logic.civilization.Civilization): IntArray {
            val w = IntArray(MajorCivApproach.entries.size)
            ApproachPart6Ai.addWarWearinessWeights(a, other, w)
            return w
        }
        val very = game.ruleset.ai.define(AiDefine.VERY_UNHAPPY_THRESHOLD)
        val superUnhappy = game.ruleset.ai.define(AiDefine.SUPER_UNHAPPY_THRESHOLD)
        a.stats.happiness = superUnhappy
        assertTrue(a.isEmpireSuperUnhappy())
        val w = weights(b)
        constants.approachWeightsWarWearinessLikeVp = false
        val before = ApproachAi.approachWeights(a, b, null, game.ruleset.ai)
        constants.approachWeightsWarWearinessLikeVp = true
        val after = ApproachAi.approachWeights(a, b, null, game.ruleset.ai)
        assertEquals(before[MajorCivApproach.Friendly.ordinal] + a.ai.majorCivApproachBias(MajorCivApproach.Friendly) * 10,
            after[MajorCivApproach.Friendly.ordinal])
        for (approach in listOf(MajorCivApproach.Friendly, MajorCivApproach.Neutral, MajorCivApproach.War, MajorCivApproach.Hostile, MajorCivApproach.Deceptive)) {
            val sign = if (approach == MajorCivApproach.Friendly || approach == MajorCivApproach.Neutral) 1 else -1
            assertEquals(sign * a.ai.majorCivApproachBias(approach) * 5 * 2, w[approach.ordinal])
        }
        assertTrue(weights(c).all { it == 0 })
        constants.approachWeightsWarWearinessLikeVp = false
        assertTrue(weights(b).all { it == 0 })
        constants.approachWeightsWarWearinessLikeVp = true
        a.stats.happiness = very
        assertTrue(a.isEmpireVeryUnhappy())
        assertEquals(a.ai.majorCivApproachBias(MajorCivApproach.Friendly) * 5, weights(b)[MajorCivApproach.Friendly.ordinal])
        a.stats.happiness = very + 1
        assertTrue(a.isEmpireUnhappy() && !a.isEmpireVeryUnhappy())
        assertEquals(a.ai.majorCivApproachBias(MajorCivApproach.Friendly) * 5 / 2, weights(b)[MajorCivApproach.Friendly.ordinal])
        constants.warWearinessLikeVp = false
        assertTrue(weights(b).all { it == 0 })
        constants.warWearinessLikeVp = true
        a.stats.happiness = 0
        assertTrue(weights(b).all { it == 0 })
    }
}
