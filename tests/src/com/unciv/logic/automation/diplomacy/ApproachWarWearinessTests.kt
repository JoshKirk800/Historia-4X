package com.unciv.logic.automation.diplomacy

import com.unciv.logic.automation.strategy.CityDangerAi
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

/**
 *  War weariness in the approach (CvDiplomacyAI::SelectBestApproachTowardsMajorCiv, AT WAR RIGHT NOW, V:CvDiplomacyAI.cpp:18473-18488): a war that is going better than troubled against
 *  an easy target, a player in terrible shape for war or a phony war is ignored, unless the enemy is the one the empire is wearier of and that weariness would cost it 10 unhappiness or
 *  more. Then the war lowers the war and hostility weights by 5 x bias like any other war.
 *
 *  Empire as in the war state tests: [a] has 37 citizens and a cached war value of 650, so a weariness of 650 against [b] is 100 percent (cap 34 of the population: 37 x 34 / 100 = 12
 *  unhappiness), 260 is 40 percent (5 unhappiness) and 58 is 8 percent (1). [d] is the civilization the approach is thought about; [a] fights [b] and [c], not [d].
 */
@RunWith(GdxTestRunner::class)
class ApproachWarWearinessTests {
    private lateinit var game: TestGame
    private lateinit var a: Civilization
    private lateinit var b: Civilization
    private lateinit var c: Civilization
    private lateinit var d: Civilization

    private val constants get() = game.ruleset.modOptions.constants

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(12)
        constants.warWearinessLikeVp = true
        constants.approachWarWearinessLikeVp = true
        a = game.addCiv()
        b = game.addCiv()
        c = game.addCiv()
        d = game.addCiv()
        game.addCity(a, game.getTile(HexCoord(0, 0)))
        for (spot in listOf(HexCoord(0, 4), HexCoord(4, 0), HexCoord(-4, 0), HexCoord(0, -4)))
            game.addCity(a, game.getTile(spot), initialPopulation = 9)
        game.addCity(b, game.getTile(HexCoord(8, 0)))
        game.addCity(c, game.getTile(HexCoord(-8, 0)))
        game.addCity(d, game.getTile(HexCoord(0, 8)))
        for (x in listOf(b, c, d)) a.diplomacyFunctions.makeCivilizationsMeet(x)
        b.diplomacyFunctions.makeCivilizationsMeet(c)
        a.getDiplomacyManager(b)!!.declareWar()
        a.getDiplomacyManager(c)!!.declareWar()
        a.ai.diplomacy.cachedWarValue = 650
        a.ai.diplomacy.memoryOf(b).warWeariness = 650
        a.ai.diplomacy.memoryOf(c).warWeariness = 58
        // both wars are a stalemate (better than troubled) and both enemies are easy targets, so both are ignored unless weariness says otherwise
        for (x in listOf(b, c)) {
            a.ai.warStates.warStates[x.civID] = WarState.Stalemate
            a.ai.warStates.easyTargets.add(x.civID)
        }
    }

    private fun bias(approach: MajorCivApproach) = a.ai.majorCivApproachBias(approach)

    private fun weights(): IntArray {
        val w = IntArray(MajorCivApproach.entries.size)
        ApproachPart6Ai.addAtWarWeights(a, d, w)
        return w
    }

    private val war = MajorCivApproach.War.ordinal
    private val hostile = MajorCivApproach.Hostile.ordinal

    /** what one war that is not ignored takes off the war weight: 5 x bias, and a stalemate its lower term, their attack multiplier x bias */
    private fun warCost(): Int {
        val theirAttack = ApproachAi.attackMultipliers(a, d).second
        return bias(MajorCivApproach.War) * (5 + theirAttack)
    }

    private fun hostileCost(): Int {
        val theirAttack = ApproachAi.attackMultipliers(a, d).second
        return bias(MajorCivApproach.Hostile) * (5 + theirAttack)
    }

    @Test
    fun `premises the tests rest on`() {
        assertEquals("100 percent weary of b", 100, WarDamageAi.highestWarWearinessPercent(a))
        assertEquals(b, WarDamageAi.highestWarWearinessPlayer(a))
        assertEquals("12 unhappiness against b", 12, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        assertEquals("1 unhappiness against c", 1, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, c))
        assertTrue("a is at war with both", a.isAtWarWith(b) && a.isAtWarWith(c))
        assertTrue("a is not at war with d", !a.isAtWarWith(d))
        assertTrue("the biases that scale the weights are not 0", bias(MajorCivApproach.War) > 0 && bias(MajorCivApproach.Hostile) > 0)
    }

    @Test
    fun `the penalty is for the wearier enemy when the weariness costs 10 unhappiness`() {
        assertTrue(WarDamageAi.isWarWearinessPenalty(a, b))
        assertFalse("c is not the wearier enemy", WarDamageAi.isWarWearinessPenalty(a, c))
    }

    @Test
    fun `the penalty needs the switch`() {
        constants.approachWarWearinessLikeVp = false
        assertFalse(WarDamageAi.isWarWearinessPenalty(a, b))
        constants.approachWarWearinessLikeVp = true
        constants.warWearinessLikeVp = false
        assertFalse("no weariness at all without warWearinessLikeVp", WarDamageAi.isWarWearinessPenalty(a, b))
    }

    @Test
    fun `10 unhappiness is enough and 9 is not`() {
        // a weariness of x against a cached war value of 650 is x / 650 of the population cap: 37 x 34 / 100 = 12.58, cut to 12 at 100 percent. 80 percent is 10.06 -> 10, 70 percent 8.8 -> 8
        a.ai.diplomacy.memoryOf(b).warWeariness = 520
        assertEquals("premise: 80 percent costs exactly 10", 10, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        assertTrue(WarDamageAi.isWarWearinessPenalty(a, b))
        a.ai.diplomacy.memoryOf(b).warWeariness = 455
        assertEquals("premise: 70 percent costs 8", 8, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        assertFalse(WarDamageAi.isWarWearinessPenalty(a, b))
    }

    @Test
    fun `9 unhappiness is not enough even for the wearier enemy`() {
        // 75 percent of 650 = 487.5 -> 487 weariness is 74 percent (cut): 37 x 34 x 74 / 10000 = 9.3 -> 9
        a.ai.diplomacy.memoryOf(b).warWeariness = 487
        assertEquals("premise: costs exactly 9", 9, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        assertEquals("premise: b is still the wearier enemy", b, WarDamageAi.highestWarWearinessPlayer(a))
        assertFalse(WarDamageAi.isWarWearinessPenalty(a, b))
        assertEquals("both wars stay ignored", 0, weights()[war])
    }

    @Test
    fun `an enemy that costs 10 unhappiness but is not the wearier one is not the penalty`() {
        // b is 100 percent (12) and c 80 percent (10): both reach 10, only b is the wearier enemy
        a.ai.diplomacy.memoryOf(c).warWeariness = 520
        assertEquals("premise: c costs 10", 10, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, c))
        assertEquals("premise: b is the wearier enemy", b, WarDamageAi.highestWarWearinessPlayer(a))
        assertFalse(WarDamageAi.isWarWearinessPenalty(a, c))
        assertTrue(WarDamageAi.isWarWearinessPenalty(a, b))
        assertEquals("only b counts", -warCost(), weights()[war])
    }

    @Test
    fun `an ignored war adds nothing and the weary one counts`() {
        // b is ignored as an easy target in a stalemate unless weariness says otherwise; c always is (1 unhappiness). Both ignored = the weights when a fights no one
        constants.approachWarWearinessLikeVp = false
        val without = weights()
        // the neighbour and common-foe terms touch friendly and neutral only: an ignored war leaves war and hostility at 0
        assertEquals("both wars ignored: war stays 0", 0, without[war])
        assertEquals("both wars ignored: hostile stays 0", 0, without[hostile])
        constants.approachWarWearinessLikeVp = true
        val with = weights()
        assertEquals("only the weary war b counts: war lowered by 5 x bias and the stalemate term", -warCost(), with[war])
        assertEquals(-hostileCost(), with[hostile])
    }

    @Test
    fun `an enemy in terrible shape for war counts when it is the weary one`() {
        a.ai.warStates.easyTargets.clear()
        b.ai.warStates.terribleShapeForWar = true
        c.ai.warStates.terribleShapeForWar = true
        constants.approachWarWearinessLikeVp = false
        val without = weights()
        assertEquals("premise: both ignored", 0, without[war])
        constants.approachWarWearinessLikeVp = true
        val with = weights()
        assertEquals(-warCost(), with[war])
        assertEquals(-hostileCost(), with[hostile])
    }

    @Test
    fun `a phony war counts when it is the weary one`() {
        a.ai.warStates.easyTargets.clear()
        // declareWar made a the aggressor (it wants to conquer them) and the cities are neighbours on this map: neither is phony
        for (x in listOf(b, c)) {
            a.ai.diplomacy.memoryOf(x).aggressor = false
            a.proximity[x.civID] = com.unciv.logic.civilization.Proximity.Far
            d.proximity[x.civID] = com.unciv.logic.civilization.Proximity.Far
            x.proximity[a.civID] = com.unciv.logic.civilization.Proximity.Far
        }
        assertTrue("premise: the war with b is phony (no easy target, a stalemate, a score between the thresholds, far)", WarIntentAi.isPhonyWar(a, b, ignoreCurrentApproach = true))
        assertTrue("premise: and the war with c", WarIntentAi.isPhonyWar(a, c, ignoreCurrentApproach = true))
        constants.approachWarWearinessLikeVp = false
        val without = weights()
        assertEquals("both ignored as phony", 0, without[war])
        constants.approachWarWearinessLikeVp = true
        val with = weights()
        assertEquals("only the weary war b counts", -warCost(), with[war])
        assertEquals(-hostileCost(), with[hostile])
    }

    @Test
    fun `the weary enemy counts once the other is ignored too`() {
        // a weariness of 58 against b (1 unhappiness) leaves no weary enemy: both stay ignored with the switch on
        a.ai.diplomacy.memoryOf(b).warWeariness = 58
        a.ai.diplomacy.memoryOf(c).warWeariness = 57
        assertEquals("premise: under 10 unhappiness", 1, WarDamageAi.unhappinessFromWarWearinessWithTeam(a, b))
        val w = weights()
        assertEquals(0, w[war])
        assertEquals(0, w[hostile])
    }

    @Test
    fun `a war going troubled or worse counts either way`() {
        a.ai.warStates.warStates[b.civID] = WarState.Troubled
        a.ai.warStates.warStates[c.civID] = WarState.Troubled
        constants.approachWarWearinessLikeVp = false
        val without = weights()
        constants.approachWarWearinessLikeVp = true
        assertEquals(without.toList(), weights().toList())
    }

    @Test
    fun `no weariness no change`() {
        a.ai.diplomacy.memoryOf(b).warWeariness = 0
        constants.approachWarWearinessLikeVp = false
        val without = weights()
        constants.approachWarWearinessLikeVp = true
        assertEquals(without.toList(), weights().toList())
    }
}
