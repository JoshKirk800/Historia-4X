package com.unciv.logic.civilization

import com.unciv.Constants
import com.unciv.logic.civilization.transients.UnitSupplyBreakdown
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class UnitSupplyDeadPlayerTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private val constants = game.ruleset.modOptions.constants

    private inline fun withSupplyRules(test: () -> Unit) {
        val vp = constants.unitSupplyLikeVp
        val dead = constants.unitSupplyDeadPlayerLikeVp
        val gp = constants.unitSupplyExpendedGreatPeopleLikeVp
        try {
            SupplyTable.communityPatch(game.ruleset)
            constants.unitSupplyLikeVp = true
            constants.unitSupplyDeadPlayerLikeVp = true
            constants.unitSupplyExpendedGreatPeopleLikeVp = true
            game.makeHexagonalMap(4, Constants.grassland)
            test()
        } finally {
            constants.unitSupplyLikeVp = vp
            constants.unitSupplyDeadPlayerLikeVp = dead
            constants.unitSupplyExpendedGreatPeopleLikeVp = gp
            SupplyTable.restore(game.ruleset)
        }
    }

    @Test
    fun `defeated former capital owner has zero supply and revival restores earned supply`() = withSupplyRules {
        val civ = game.addCiv()
        game.addCity(civ, game.getTile(0, 0), initialPopulation = 1)
        civ.hasEverOwnedOriginalCapital = true
        civ.unitSupplyFromExpendedGreatPeople = 4
        val cities = civ.cities
        civ.cities = listOf()
        assertTrue(civ.isDefeated())
        val zero = UnitSupplyBreakdown(citiesTechDivisorPercent = 0, populationTechDivisorPercent = 0,
            empireSizeDivisorPercent = 0, difficultyModifierPercent = 0)
        assertEquals(zero, civ.stats.getUnitSupplyBreakdown())
        assertEquals(zero, civ.stats.getUnitSupplyBreakdown(false))
        assertEquals(0, civ.stats.getUnitSupply())
        assertEquals(4, civ.unitSupplyFromExpendedGreatPeople)

        constants.unitSupplyDeadPlayerLikeVp = false
        val old = civ.stats.getUnitSupplyBreakdown()
        assertEquals(4, old.greatPeople)
        assertTrue(old.difficultyNet > 0)
        assertTrue(old.total > 4)
        assertEquals(old.total, civ.stats.getUnitSupply())
        constants.unitSupplyDeadPlayerLikeVp = true
        civ.cities = cities
        assertFalse(civ.isDefeated())
        assertEquals(4, civ.stats.getUnitSupplyBreakdown().greatPeople)
        assertTrue(civ.stats.getUnitSupply() > 0)
    }

    @Test
    fun `settler without a capital remains alive and barbarians remain unlimited`() = withSupplyRules {
        val civ = game.addCiv()
        game.addUnit("Settler", civ, game.getTile(0, 0))
        civ.unitSupplyFromExpendedGreatPeople = 4
        assertFalse(civ.isDefeated())
        assertEquals(4, civ.stats.getUnitSupplyBreakdown().greatPeople)
        assertTrue(civ.stats.getUnitSupply() > 4)
        val barbarians = game.addBarbarianCiv()
        assertEquals(Int.MAX_VALUE, barbarians.stats.getUnitSupply())
        assertEquals(Int.MAX_VALUE, barbarians.stats.getUnitSupplyBreakdown().total)
    }

    @Test
    fun `the switch does not change legacy supply when VP supply is disabled`() = withSupplyRules {
        val civ = game.addCiv()
        civ.hasEverOwnedOriginalCapital = true
        civ.unitSupplyFromExpendedGreatPeople = 4
        constants.unitSupplyLikeVp = false
        constants.unitSupplyDeadPlayerLikeVp = false
        val oldTotal = civ.stats.getUnitSupply()
        val oldBreakdown = civ.stats.getUnitSupplyBreakdown()
        constants.unitSupplyDeadPlayerLikeVp = true
        assertTrue(civ.isDefeated())
        assertTrue(oldTotal > 0)
        assertEquals(oldTotal, civ.stats.getUnitSupply())
        assertEquals(oldBreakdown, civ.stats.getUnitSupplyBreakdown())
    }
}
