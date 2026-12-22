package com.unciv.models.ruleset

import com.unciv.logic.city.City
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.managers.PublicOpinionType
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Citizen Earth Protocol (VP PROJECT_UTOPIA_PROJECT, CvPlayer::canCreate V:CvPlayer.cpp:14783-15035): visible once Popular with every other
 * living major, buildable once Influential over all of them, with an ideology whose opinion is Content and two level 3 tenets.
 * The Cultural victory then needs the project (V:CvGame.cpp:9475-9510).
 */
@RunWith(GdxTestRunner::class)
class CitizenEarthPlaytestTests {
    private lateinit var game: TestGame
    private lateinit var civ: Civilization
    private lateinit var rivalA: Civilization
    private lateinit var rivalB: Civilization
    private lateinit var city: City
    private lateinit var protocol: Building

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(8)
        civ = game.addCiv(isPlayer = true)
        rivalA = game.addCiv()
        rivalB = game.addCiv()
        city = game.addCity(civ, game.getTile(0, 0), replacePalace = true)
        game.addCity(rivalA, game.getTile(0, 6), replacePalace = true)
        game.addCity(rivalB, game.getTile(0, -6), replacePalace = true)
        for (other in listOf(rivalA, rivalB)) {
            civ.diplomacyFunctions.makeCivilizationsMeet(other)
            other.totalCultureForContests = 100
        }
        game.gameInfo.gameParameters.victoryTypes = arrayListOf("Cultural")
        protocol = game.ruleset.buildings.getValue("Citizen Earth Protocol")
    }

    private fun buildable() = protocol.isBuildable(city.cityConstructions)
    private fun visible() = protocol.shouldBeDisplayed(city.cityConstructions, emptyList())

    private fun influence(percent: Int, over: Civilization = rivalA) = civ.culture.addInfluence(over, percent)
    private fun popularWithAll() { influence(60, rivalA); influence(60, rivalB) }
    private fun influentialOverAll() { influence(100, rivalA); influence(100, rivalB) }
    private fun adoptIdeologyWithTenets(tenets: Int) {
        civ.tech.addTechnology(game.ruleset.technologies.values.first { it.era() == "Modern era" }.name)
        civ.policies.adopt(game.ruleset.policyBranches.getValue("Freedom"))
        val level3 = game.ruleset.policies.values.filter { it.branch.name == "Freedom" && it.tenetLevel == 3 }
        civ.policies.freeTenets = tenets
        for (tenet in level3.take(tenets)) civ.policies.adopt(tenet)
    }

    /** A rival that follows another ideology presses harder on us than we on it */
    private fun restless() {
        rivalA.tech.addTechnology(game.ruleset.technologies.values.first { it.era() == "Modern era" }.name)
        rivalA.policies.adopt(game.ruleset.policyBranches.getValue("Autocracy"))
        civ.totalCultureForContests = 100
        rivalA.culture.addInfluence(civ, 200)
        assertEquals(PublicOpinionType.Dissidents, civ.culture.publicOpinion.apply { update() }.type)
    }

    @Test
    fun `a content populace without an ideology does not satisfy the ideology condition`() {
        val building = game.createBuilding("Can only be built <while following an ideology with a content populace>")
        assertFalse(building.isBuildable(city.cityConstructions))
        adoptIdeologyWithTenets(0)
        assertTrue(building.isBuildable(city.cityConstructions))
    }

    @Test
    fun `only level three tenets count for the tenet condition`() {
        val building = game.createBuilding("Can only be built <with at least [1] level 3 tenets>")
        civ.tech.addTechnology(game.ruleset.technologies.values.first { it.era() == "Modern era" }.name)
        civ.policies.adopt(game.ruleset.policyBranches.getValue("Freedom"))
        civ.policies.freeTenets = 2
        for (tenet in game.ruleset.policies.values.filter { it.branch.name == "Freedom" && it.tenetLevel == 1 }.take(2)) civ.policies.adopt(tenet)
        assertFalse(building.isBuildable(city.cityConstructions))
        civ.policies.freeTenets = 1
        civ.policies.adopt(game.ruleset.policies.values.first { it.branch.name == "Freedom" && it.tenetLevel == 3 })
        assertTrue(building.isBuildable(city.cityConstructions))
    }

    @Test
    fun `turn one civilization cannot see or build the protocol`() {
        assertFalse(visible())
        assertFalse(buildable())
    }

    @Test
    fun `popular with every major shows the protocol but does not allow production`() {
        popularWithAll()
        assertTrue(visible())
        assertFalse(buildable())
    }

    @Test
    fun `one major below popular hides the protocol`() {
        influence(60, rivalA)
        influence(59, rivalB)
        assertFalse(visible())
    }

    @Test
    fun `influence over every major but no ideology still blocks production`() {
        influentialOverAll()
        assertTrue(visible())
        assertFalse(buildable())
    }

    @Test
    fun `one major only popular blocks production even with ideology and tenets`() {
        influence(100, rivalA)
        influence(60, rivalB)
        adoptIdeologyWithTenets(2)
        assertTrue(visible())
        assertFalse(buildable())
    }

    @Test
    fun `one level three tenet is not enough`() {
        influentialOverAll()
        adoptIdeologyWithTenets(1)
        assertFalse(buildable())
    }

    @Test
    fun `a populace that is not content blocks production`() {
        influentialOverAll()
        adoptIdeologyWithTenets(2)
        restless()
        assertFalse(buildable())
    }

    @Test
    fun `influence ideology content opinion and two level three tenets allow production`() {
        influentialOverAll()
        adoptIdeologyWithTenets(2)
        civ.culture.publicOpinion.update()
        assertEquals(PublicOpinionType.Content, civ.culture.publicOpinion.type)
        assertTrue(buildable())
    }

    @Test
    fun `a defeated major does not need to be influenced`() {
        influence(100, rivalA)
        adoptIdeologyWithTenets(2)
        rivalB.cities.toList().forEach { it.destroyCity(overrideSafeties = true) }
        assertTrue(buildable())
    }

    @Test
    fun `disabled cultural victory hides the protocol`() {
        influentialOverAll()
        adoptIdeologyWithTenets(2)
        game.gameInfo.gameParameters.victoryTypes = arrayListOf("Domination")
        assertFalse(visible())
        assertFalse(buildable())
    }

    @Test
    fun `a queued protocol is dropped when the people stop being content and stays queued while they are`() {
        influentialOverAll()
        adoptIdeologyWithTenets(2)
        city.cityConstructions.editQueue { add(protocol.name) }
        city.cityConstructions.endTurn(com.unciv.models.stats.Stats())
        assertEquals(protocol.name, city.cityConstructions.currentConstructionName())
        restless()
        city.cityConstructions.endTurn(com.unciv.models.stats.Stats())
        assertTrue(city.cityConstructions.constructionQueue.none { it == protocol.name })
    }

    @Test
    fun `production already put into a protocol that is no longer allowed is not deleted`() {
        city.cityConstructions.inProgressConstructions[protocol.name] = 1234
        city.cityConstructions.endTurn(com.unciv.models.stats.Stats())
        assertEquals(1234, city.cityConstructions.getWorkDone(protocol.name))
    }

    @Test
    fun `a protocol that is already built stays built when the conditions stop holding`() {
        city.cityConstructions.addBuilding(protocol.name)
        city.cityConstructions.endTurn(com.unciv.models.stats.Stats())
        assertTrue(city.cityConstructions.isBuilt(protocol.name))
        assertFalse("cannot be started a second time", buildable())
    }

    @Test
    fun `influence alone does not win the cultural victory`() {
        influentialOverAll()
        adoptIdeologyWithTenets(2)
        assertNull(civ.victoryManager.getVictoryTypeAchieved())
    }

    @Test
    fun `influence content ideology and a built protocol win it, and a restless populace does not`() {
        influentialOverAll()
        adoptIdeologyWithTenets(2)
        city.cityConstructions.addBuilding(protocol.name)
        civ.culture.publicOpinion.update()
        assertEquals("Cultural", civ.victoryManager.getVictoryTypeAchieved())
        restless()
        assertNull(civ.victoryManager.getVictoryTypeAchieved())
    }
}
