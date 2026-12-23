package com.unciv.logic.battle

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The plague content of the live Brave New World ruleset, not fixture promotions: what the Dromon inflicts and what the Statue of Zeus gives and blocks.
 * VP: Unit_FreePromotions UNIT_BYZANTINE_DROMON, UnitPromotions_Plagues PROMOTION_GREEK_FIRE, Buildings.FreePromotion BUILDING_STATUE_ZEUS (CvPlayer::processBuilding,
 * V:CvPlayer.cpp:16130-16133, CvPlayer::ChangeFreePromotionCount, V:CvPlayer.cpp:40185-40216), UnitPromotions_BlockedPromotions PROMOTION_STATUE_ZEUS.
 */
@RunWith(BaseTestRunner::class)
class VpPlagueContentLiveTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(7) }
    private val a: Civilization = game.addCiv()
    private val b: Civilization = game.addCiv(isPlayer = true)

    /** Units are made the way the game makes them, with the free promotions of their type and of their civilization, on consecutive tiles of the middle row. */
    private val world = object {
        private var next = -6
        fun unit(name: String, civ: Civilization): MapUnit {
            val position = game.getTile(next++, 0).position
            if (game.ruleset.units[name]!!.isWaterUnit) game.setTileTerrain(position, "Coast")
            return civ.units.placeUnitNearTile(position, name)!!
        }
    }

    private fun MapUnit.has(name: String) = name in promotions.promotions

    private fun atWar() {
        a.diplomacyFunctions.makeCivilizationsMeet(b)
        a.getDiplomacyManager(b)!!.declareWar()
    }

    private fun ownZeus(civ: Civilization) {
        val city = game.addCity(civ, game.getTile(0, 5))
        city.cityConstructions.addBuilding("Statue of Zeus")
    }

    // region Greek Fire

    @Test
    fun aDromonIsMadeWithGreekFireAndNoOtherNavalUnitIs() {
        assertTrue(world.unit("Dromon", a).has("Greek Fire"))
        assertFalse(world.unit("Trireme", a).has("Greek Fire"))
    }

    @Test
    fun aDromonSetsTheLandUnitAndTheShipItAttacksOnFire() {
        atWar()
        val landDromon = world.unit("Dromon", a)
        val land = world.unit("Warrior", b)
        val seaDromon = world.unit("Dromon", a)
        val ship = world.unit("Trireme", b)
        Battle.takeDamage(MapUnitCombatant(landDromon), MapUnitCombatant(land))
        Battle.takeDamage(MapUnitCombatant(seaDromon), MapUnitCombatant(ship))
        assertTrue(land.has("On Fire"))
        assertTrue(ship.has("On Fire"))
    }

    @Test
    fun greekFireBurnsOnlyWhenTheDromonAttacks() {
        atWar()
        val attacker = world.unit("Trireme", a)
        val defender = world.unit("Dromon", b)
        Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(defender))
        assertFalse("the plague rows are ApplyOnAttack only", attacker.has("On Fire"))
    }

    // endregion

    // region Statue of Zeus

    @Test
    fun theWonderGivesThePromotionToTheUnitsOfItsCombatClassesThatExistAndToNewOnes() {
        val warrior = world.unit("Warrior", a)
        val worker = world.unit("Worker", a)
        val settler = world.unit("Settler", a)
        val foreign = world.unit("Warrior", b)
        ownZeus(a)
        assertTrue(warrior.has("Statue of Zeus"))
        assertTrue(worker.has("Statue of Zeus"))
        assertFalse("a settler is not one of the wonder's combat classes", settler.has("Statue of Zeus"))
        assertFalse(foreign.has("Statue of Zeus"))
        assertTrue(world.unit("Archer", a).has("Statue of Zeus"))
        assertFalse(world.unit("Settler", a).has("Statue of Zeus"))
        assertFalse(world.unit("Archer", b).has("Statue of Zeus"))
    }

    @Test
    fun conqueringTheWondersCityGivesThePromotionToTheConquerorsExistingUnitsOfItsClasses() {
        ownZeus(a)
        val warrior = world.unit("Warrior", b)
        val worker = world.unit("Worker", b)
        val settler = world.unit("Settler", b)
        assertFalse(warrior.has("Statue of Zeus"))
        a.cities.single().moveToCiv(b)
        assertTrue(warrior.has("Statue of Zeus"))
        assertTrue(worker.has("Statue of Zeus"))
        assertFalse("a settler is not one of the wonder's combat classes", settler.has("Statue of Zeus"))
        assertTrue("a unit made after the conquest gets it as well", world.unit("Archer", b).has("Statue of Zeus"))
    }

    @Test
    fun withoutTheSwitchTheWonderGivesNoPromotion() {
        val constants = game.ruleset.modOptions.constants
        val old = constants.traitCombatClassPromotionsLikeVp
        try {
            constants.traitCombatClassPromotionsLikeVp = false
            val warrior = world.unit("Warrior", a)
            ownZeus(a)
            assertFalse(warrior.has("Statue of Zeus"))
            assertFalse(world.unit("Warrior", a).has("Statue of Zeus"))
        } finally {
            constants.traitCombatClassPromotionsLikeVp = old
        }
    }

    @Test
    fun theWondersStrengthAgainstCitiesIsThePromotionsAndNoLongerEveryUnits() {
        val enemyCity = game.addCity(b, game.getTile(-2, 3))
        val tile = game.getTile(-2, 2)
        fun cityBonus(unit: MapUnit): Int {
            val modifiers = BattleDamage.getAttackModifiers(MapUnitCombatant(unit), CityCombatant(enemyCity), tile)
            return modifiers.values.sum()
        }
        val before = world.unit("Warrior", a)
        val baseline = cityBonus(before)
        ownZeus(a)
        assertEquals(baseline + 25, cityBonus(before))
        assertEquals("one +25% only, not the promotion's and the wonder's", baseline + 25, cityBonus(world.unit("Warrior", a)))
        assertEquals("units of other civilizations get nothing", baseline, cityBonus(world.unit("Warrior", b)))
    }

    @Test
    fun aWorkerCapturedByTheWonderOwnerGetsNoPrisonersOfWarWhileOthersDo() {
        atWar()
        fun captured(captorCivilization: Civilization, victimCivilization: Civilization): MapUnit {
            val before = captorCivilization.units.getCivUnits().toSet()
            val captor = world.unit("Warrior", captorCivilization)
            val worker = world.unit("Worker", victimCivilization).also { it.originalOwner = victimCivilization.civID }
            BattleUnitCapture.captureCivilianUnit(MapUnitCombatant(captor), MapUnitCombatant(worker), checkDefeat = false)
            return captorCivilization.units.getCivUnits().first { it !in before && it.baseUnit.name == "Worker" }
        }
        assertTrue("without the wonder the captive is a prisoner", captured(a, b).has("Prisoners of War"))
        ownZeus(a)
        val captive = captured(a, b)
        assertTrue(captive.has("Statue of Zeus"))
        assertFalse(captive.has("Prisoners of War"))
    }

    // endregion
}
