package com.unciv.logic.battle

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The trait promotions of the live Brave New World ruleset that are given to units by combat class or by unit class: America's Sentry
 * (Trait_FreePromotionUnitCombats TRAIT_RIVER_EXPANSION), Mongolia's Logistics and Great Generals I (Trait_FreePromotionUnitClass TRAIT_TERROR),
 * England's Can Enter Rival Territory (TRAIT_OCEAN_MOVEMENT) and the Inca's Chasqui Training (Trait_FreePromotions TRAIT_GREAT_ANDEAN_ROAD, whose
 * CanCrossMountains is read at V:CvUnit.cpp:4751). Units are made the way the game makes them, with the free promotions of their civilization.
 */
@RunWith(BaseTestRunner::class)
class VpTraitGrantLiveTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(7) }
    private fun civ(nation: String): Civilization = game.addCiv(game.ruleset.nations.getValue(nation))
    private val america = civ("America")
    private val mongolia = civ("Mongolia")
    private val england = civ("England")
    private val inca = civ("Inca")
    private val other: Civilization = game.addCiv()

    private var next = -6
    private fun unit(name: String, civ: Civilization): MapUnit = civ.units.placeUnitNearTile(game.getTile(next++, 0).position, name)!!

    private fun MapUnit.has(name: String) = name in promotions.promotions

    // region America

    @Test
    fun everyAmericanUnitOfTheSevenClassesIsMadeWithSentry() {
        for (name in listOf("Warrior", "Archer", "Scout", "Horseman", "Catapult", "Rifleman", "Tank"))
            assertTrue(name, unit(name, america).has("Sentry"))
    }

    @Test
    fun noOtherUnitOfAmericaAndNoOtherCivilizationGetsSentry() {
        assertFalse(unit("Settler", america).has("Sentry"))
        assertFalse(unit("Worker", america).has("Sentry"))
        assertFalse(unit("Warrior", other).has("Sentry"))
        assertFalse(unit("Warrior", mongolia).has("Sentry"))
    }

    @Test
    fun anAmericanLandUnitSeesOneTileMoreThanAnotherCivilizationsAndNotTwo() {
        // Sentry is the only sight America has; the +1 Sight of the old nation unique would stack on it
        for (name in listOf("Warrior", "Archer", "Horseman", "Rifleman"))
            assertEquals(name, unit(name, other).getVisibilityRange() + 1, unit(name, america).getVisibilityRange())
        assertEquals(unit("Settler", other).getVisibilityRange(), unit("Settler", america).getVisibilityRange())
    }

    @Test
    fun americaBuysTilesForAQuarterLessAsTheTraitSaysNotHalf() {
        // PlotBuyCostModifier -25 of TRAIT_RIVER_EXPANSION
        assertEquals(listOf("-25"), america.getMatchingUniques(UniqueType.TileCostPercentage).map { it.params[0] }.toList())
        assertEquals(listOf<String>(), other.getMatchingUniques(UniqueType.TileCostPercentage).map { it.params[0] }.toList())
    }

    // endregion

    // region Mongolia

    @Test
    fun theUnitsOfTheMongolClassesAreMadeWithLogisticsAndGreatGeneralsI() {
        for (name in listOf("Chariot Archer", "Cavalry", "Anti-Tank Gun", "Helicopter Gunship", "Keshik", "Camel Archer", "Hakkapeliitta")) {
            val unit = unit(name, mongolia)
            assertTrue("$name Logistics", unit.has("Logistics"))
            assertTrue("$name Great Generals I", unit.has("Great Generals I"))
        }
    }

    @Test
    fun theUnitsThatReplaceAUnitOfTheClassAreMadeWithThemToo() {
        // the filter is the unit it replaces: War Chariot and War Elephant replace the Chariot Archer, the Cossack and the Hussar the Cavalry
        for (name in listOf("War Chariot", "War Elephant", "Horse Archer", "Cossack", "Hussar", "Berber Cavalry", "Comanche Riders"))
            assertTrue(name, unit(name, mongolia).has("Logistics"))
    }

    @Test
    fun theOtherUnitsOfMongoliaAndTheUnitsOfOtherCivilizationsAreMadeWithoutThem() {
        // Knight and Lancer are the units the Keshik, the Camel Archer and the Hakkapeliitta replace, not units of the class
        for (name in listOf("Warrior", "Archer", "Knight", "Lancer", "Swordsman", "Horseman", "Settler"))
            assertFalse(name, unit(name, mongolia).has("Logistics"))
        assertFalse(unit("Cavalry", other).has("Logistics"))
        assertFalse(unit("Cavalry", america).has("Great Generals I"))
    }

    // endregion

    // region England

    @Test
    fun anEnglishArchaeologistIsMadeWithCanEnterRivalTerritory() {
        assertTrue(unit("Archaeologist", england).has("Can Enter Rival Territory"))
        assertFalse(unit("Archaeologist", america).has("Can Enter Rival Territory"))
        assertFalse(unit("Settler", england).has("Can Enter Rival Territory"))
        assertFalse(unit("Warrior", england).has("Can Enter Rival Territory"))
    }

    @Test
    fun anEnglishArchaeologistMayEnterForeignTilesWithoutOpenBorders() {
        val english = unit("Archaeologist", england)
        val american = unit("Archaeologist", america)
        assertTrue(english.hasUnique(UniqueType.CanEnterForeignTiles))
        assertFalse(american.hasUnique(UniqueType.CanEnterForeignTiles))
        val city = game.addCity(other, game.getTile(0, 4))
        val foreign = city.getCenterTile().neighbors.first { it.getOwner() == other && !it.isCityCenter() }
        england.diplomacyFunctions.makeCivilizationsMeet(other)
        america.diplomacyFunctions.makeCivilizationsMeet(other)
        assertTrue(english.movement.canPassThrough(foreign))
        assertFalse(american.movement.canPassThrough(foreign))
    }

    // endregion

    // region Inca

    @Test
    fun theIncaUnitsThatCanTakeChasquiTrainingAreMadeWithIt() {
        for (name in listOf("Worker", "Settler", "Scout", "Archaeologist"))
            assertTrue(name, unit(name, inca).has("Chasqui Training"))
        assertFalse(unit("Warrior", inca).has("Chasqui Training"))
        assertFalse(unit("Worker", other).has("Chasqui Training"))
    }

    @Test
    fun anIncaWorkerMayEnterAMountainAndAnotherWorkerMayNot() {
        val mountain = game.setTileTerrain(game.getTile(3, 3).position, "Mountain")
        assertTrue(mountain.isImpassible())
        assertTrue(unit("Worker", inca).movement.canPassThrough(mountain))
        assertFalse(unit("Worker", other).movement.canPassThrough(mountain))
        assertFalse(unit("Warrior", inca).movement.canPassThrough(mountain))
    }

    // endregion
}
