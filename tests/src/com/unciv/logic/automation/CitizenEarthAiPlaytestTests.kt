package com.unciv.logic.automation

import com.unciv.logic.automation.city.ConstructionAutomation
import com.unciv.logic.automation.strategy.SpaceshipProductionAi
import com.unciv.logic.city.City
import com.unciv.logic.civilization.Civilization
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.Building
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The AI plans the Citizen Earth Protocol on player level (V:CvPlayerAI.cpp:2469-2518, 2522-2565) and its city production leaves it alone
 * (V:CvCityAI.cpp:79-93), a human player's production is its own.
 */
@RunWith(GdxTestRunner::class)
class CitizenEarthAiPlaytestTests {
    private lateinit var game: TestGame
    private lateinit var ai: Civilization
    private lateinit var human: Civilization
    private lateinit var other: Civilization
    private lateinit var aiCity: City
    private lateinit var humanCity: City
    private lateinit var protocol: Building

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(8)
        ai = game.addCiv()
        human = game.addCiv(isPlayer = true)
        other = game.addCiv()
        aiCity = game.addCity(ai, game.getTile(0, 0), replacePalace = true)
        humanCity = game.addCity(human, game.getTile(0, 6), replacePalace = true)
        game.addCity(other, game.getTile(0, -6), replacePalace = true)
        game.gameInfo.gameParameters.victoryTypes = arrayListOf("Cultural")
        protocol = game.ruleset.buildings.getValue("Citizen Earth Protocol")
        for (civ in listOf(ai, human)) makeEligible(civ)
    }

    private fun makeEligible(civ: Civilization) {
        for (rival in listOf(ai, human, other).filter { it != civ }) {
            civ.diplomacyFunctions.makeCivilizationsMeet(rival)
            rival.totalCultureForContests = 100
            civ.culture.addInfluence(rival, 100)
        }
        civ.tech.addTechnology(game.ruleset.technologies.values.first { it.era() == "Modern era" }.name)
        civ.policies.adopt(game.ruleset.policyBranches.getValue("Freedom"))
        civ.policies.freeTenets = 2
        for (tenet in game.ruleset.policies.values.filter { it.branch.name == "Freedom" && it.tenetLevel == 3 }.take(2)) civ.policies.adopt(tenet)
    }

    @Test
    fun `an eligible AI civilization starts the protocol in its city`() {
        assertTrue(protocol.isBuildable(aiCity.cityConstructions))
        SpaceshipProductionAi.doCultureProjectProduction(ai)
        assertEquals(protocol.name, aiCity.cityConstructions.currentConstructionName())
    }

    @Test
    fun `a human player's production is not changed`() {
        assertTrue(protocol.isBuildable(humanCity.cityConstructions))
        val before = humanCity.cityConstructions.currentConstructionName()
        SpaceshipProductionAi.doCultureProjectProduction(human)
        assertEquals(before, humanCity.cityConstructions.currentConstructionName())
        assertNotEquals(protocol.name, humanCity.cityConstructions.currentConstructionName())
    }

    @Test
    fun `city production does not replace the protocol the player level planned`() {
        SpaceshipProductionAi.doCultureProjectProduction(ai)
        ConstructionAutomation(aiCity.cityConstructions).chooseNextConstruction(interruptWonders = true)
        assertEquals(protocol.name, aiCity.cityConstructions.currentConstructionName())
    }

    @Test
    fun `spaceship planning never interrupts a city producing the cultural project`() {
        game.gameInfo.gameParameters.victoryTypes = arrayListOf("Cultural", "Scientific")
        ai.tech.addTechnology("Nuclear Fusion")
        aiCity.cityConstructions.addBuilding("Apollo Program")
        aiCity.cityConstructions.addBuilding(game.createBuilding("Provides [10] [Aluminum]"))
        SpaceshipProductionAi.doCultureProjectProduction(ai)
        assertEquals(protocol.name, aiCity.cityConstructions.currentConstructionName())
        assertEquals(3, SpaceshipProductionAi.numPartsBuildableNow(ai))
        assertTrue("no other city can build parts", SpaceshipProductionAi.bestCitiesForParts(ai).isEmpty())
        SpaceshipProductionAi.doSpaceshipProduction(ai)
        assertEquals(protocol.name, aiCity.cityConstructions.currentConstructionName())
    }

    @Test
    fun `spaceship planning assigns parts to another city while the cultural project continues`() {
        game.gameInfo.gameParameters.victoryTypes = arrayListOf("Cultural", "Scientific")
        ai.tech.addTechnology("Nuclear Fusion")
        aiCity.cityConstructions.addBuilding("Apollo Program")
        aiCity.cityConstructions.addBuilding(game.createBuilding("Provides [10] [Aluminum]"))
        SpaceshipProductionAi.doCultureProjectProduction(ai)
        assertEquals(protocol.name, aiCity.cityConstructions.currentConstructionName())
        val otherCity = game.addCity(ai, game.getTile(4, 0))
        assertEquals(listOf(otherCity), SpaceshipProductionAi.bestCitiesForParts(ai))
        SpaceshipProductionAi.doSpaceshipProduction(ai)
        assertEquals(protocol.name, aiCity.cityConstructions.currentConstructionName())
        assertEquals("SS Booster", otherCity.cityConstructions.currentConstructionName())
    }

    @Test
    fun `an AI civilization without the influence plans nothing`() {
        val otherCity = other.cities.first()
        assertFalse(protocol.isBuildable(otherCity.cityConstructions))
        val before = otherCity.cityConstructions.currentConstructionName()
        SpaceshipProductionAi.doCultureProjectProduction(other)
        assertEquals(before, otherCity.cityConstructions.currentConstructionName())
    }

    @Test
    fun `nothing is planned while the cultural victory is disabled`() {
        game.gameInfo.gameParameters.victoryTypes = arrayListOf("Domination")
        assertFalse(protocol.isBuildable(aiCity.cityConstructions))
        val before = aiCity.cityConstructions.currentConstructionName()
        SpaceshipProductionAi.doCultureProjectProduction(ai)
        assertEquals(before, aiCity.cityConstructions.currentConstructionName())
    }
}
