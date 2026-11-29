package com.unciv.logic.automation.diplomacy

import com.unciv.logic.automation.strategy.WarState
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.ai.MajorCivApproach
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PeaceWillingnessWarWearinessTests {
    private lateinit var game: TestGame
    private lateinit var a: Civilization
    private lateinit var b: Civilization
    private val constants get() = game.ruleset.modOptions.constants

    @Before
    fun setup() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(30)
        a = game.addCiv()
        b = game.addCiv()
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
        a.ai.diplomacy.memoryOf(b).approach = MajorCivApproach.War
        a.ai.diplomacy.cachedWarValue = 650
        a.ai.diplomacy.memoryOf(b).warWeariness = 260
        constants.cityNeedsLikeVp = false
        a.stats.happiness = 0
        assertFalse("premise: no critical unhappiness", a.isEmpireSuperUnhappy())
        constants.warWearinessLikeVp = true
        constants.peaceWillingnessWarWearinessLikeVp = true
    }

    private fun wantsPeace(): Boolean {
        PeaceAi.update(a, listOf(b), game.ruleset.ai)
        return a.ai.diplomacy.isWantsPeaceWith(b)
    }

    @Test
    fun `weariness can remove the last positive war progress`() {
        // 260 / 650 = 40%; 37 citizens * 34% * 40% = 5.032, cut to 5.
        assertEquals(5, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        a.ai.diplomacy.memoryOf(b).warProgress = 5
        constants.peaceWillingnessWarWearinessLikeVp = false
        assertFalse(wantsPeace())
        constants.peaceWillingnessWarWearinessLikeVp = true
        assertTrue(wantsPeace())
    }

    @Test
    fun `weariness does not force peace while progress remains positive`() {
        assertEquals(5, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        a.ai.diplomacy.memoryOf(b).warProgress = 6
        assertFalse(wantsPeace())
    }

    @Test
    fun `only the wearier enemy loses progress`() {
        val c = game.gameInfo.civilizations.first { it != a && it != b && it.isMajorCiv }
        a.diplomacyFunctions.makeCivilizationsMeet(c)
        c.getDiplomacyManager(a)!!.declareWar()
        a.ai.diplomacy.memoryOf(c).warWeariness = 650
        assertEquals(c, WarDamageAi.highestWarWearinessPlayer(a))
        assertEquals(5, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        a.ai.diplomacy.memoryOf(b).warProgress = 5
        assertFalse(wantsPeace())
    }

    @Test
    fun `severe weariness permits considering a hostile war`() {
        a.ai.diplomacy.memoryOf(b).warWeariness = 650
        a.ai.diplomacy.memoryOf(b).warProgress = 80
        a.ai.warStates.turnsAtWar[b.civID] = 20
        assertEquals(12, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        assertTrue(PeaceAi.isWarWeary(12, 37))
        constants.peaceWillingnessWarWearinessLikeVp = false
        assertFalse(wantsPeace())
        constants.peaceWillingnessWarWearinessLikeVp = true
        assertTrue(wantsPeace())
    }

    @Test
    fun `weariness peace score can cross the decision threshold`() {
        val key = com.unciv.models.ruleset.ai.AiDefine.REQUEST_PEACE_TURN_THRESHOLD.name
        val defines = game.ruleset.ai.defines
        val previous = defines[key]
        try {
            defines[key] = 1f
            a.ai.diplomacy.memoryOf(b).warWeariness = 650
            a.ai.diplomacy.memoryOf(b).warProgress = 80
            a.ai.diplomacy.memoryOf(b).approach = MajorCivApproach.Neutral
            constants.peaceWillingnessWarWearinessLikeVp = false
            assertFalse(wantsPeace())
            constants.peaceWillingnessWarWearinessLikeVp = true
            assertTrue(wantsPeace())
        } finally {
            if (previous == null) defines.remove(key) else defines[key] = previous
        }
    }

    @Test
    fun `population threshold and score divisions follow VP`() {
        assertFalse(PeaceAi.isWarWeary(7, 40))
        assertTrue(PeaceAi.isWarWeary(8, 40))
        assertFalse(PeaceAi.isWarWeary(0, 0))
        // 11 / 4 = 2, 11 / 3 = 3, 11 / 2 = 5; divisions are separate.
        assertEquals(2, PeaceAi.wearinessPeaceScore(11, false, false, false))
        assertEquals(5, PeaceAi.wearinessPeaceScore(11, true, false, false))
        assertEquals(5, PeaceAi.wearinessPeaceScore(11, false, true, false))
        assertEquals(7, PeaceAi.wearinessPeaceScore(11, true, true, false))
        assertEquals(7, PeaceAi.wearinessPeaceScore(11, false, true, true))
    }

    @Test
    fun `the base switch disables the peace effect`() {
        a.ai.diplomacy.memoryOf(b).warProgress = 5
        constants.warWearinessLikeVp = false
        assertFalse(wantsPeace())
    }
}
