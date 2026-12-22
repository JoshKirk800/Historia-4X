package com.unciv.models.ruleset

import com.unciv.models.Counter
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.stats.Stats
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** VP construction predicates: CvPlayer::canConstruct (V:CvPlayer.cpp:14580-14665) and scaling
 * (V:CvPlayer.cpp:36223-36248). Expected thresholds are worked out from the database's base and 25% per city. */
@RunWith(GdxTestRunner::class)
class VpConstructionGatesTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private val civ = game.addCiv(isPlayer = true)
    init { game.makeHexagonalMap(6) }
    private val city by lazy { game.addCity(civ, game.tileMap[0, 0]) }

    private fun rejected(name: String, reason: RejectionReasonType) =
        game.ruleset.buildings.getValue(name).getRejectionReasons(city.cityConstructions).any { it.type == reason }

    @Test
    fun `all audited wonders count adopted policies, with the correct thresholds`() {
        val requirements = mapOf(
            "The Great Lighthouse" to 4, "The Great Library" to 4, "Colossus" to 4, "The Oracle" to 5,
            "Hanging Gardens" to 4, "Great Wall" to 5, "Angkor Wat" to 7, "Hagia Sophia" to 5,
            "Chichen Itza" to 10, "Machu Picchu" to 7, "Notre Dame" to 8, "Porcelain Tower" to 12,
            "Himeji Castle" to 10, "Sistine Chapel" to 11, "Kremlin" to 18, "Taj Mahal" to 11,
            "Brandenburg Gate" to 16, "Statue of Liberty" to 18, "Cristo Redentor" to 20, "Eiffel Tower" to 15,
            "Sydney Opera House" to 26, "Statue of Zeus" to 2, "Temple of Artemis" to 2, "Mausoleum of Halicarnassus" to 2,
            "Uffizi" to 11, "Globe Theatre" to 10, "Prora" to 20, "Borobudur" to 7, "CN Tower" to 25,
            "Hubble Space Telescope" to 27, "Leaning Tower of Pisa" to 10, "Neuschwanstein" to 14,
            "Petra" to 2, "Terracotta Army" to 4, "Great Firewall" to 24, "Karlstejn" to 8,
            "Soho Foundry" to 14, "The Motherland Calls" to 22, "CERN" to 27,
        )
        for (count in 0..27) {
            for ((name, threshold) in requirements)
                assertEquals("$name at $count policies", count < threshold, rejected(name, RejectionReasonType.RequiresPolicyCount))
            if (count < 27) {
                val policy = game.createPolicy()
                game.createPolicyBranch(policy = policy)
                civ.policies.adopt(policy, true)
            }
        }
    }

    @Test
    fun `seven national wonders compare total population with scaled requirements`() {
        val bases = mapOf("Heroic Epic" to 12, "School of Philosophy" to 15, "Circus Maximus" to 15,
            "Grand Temple" to 19, "Chartered Company" to 22, "Ironworks" to 22, "National Intelligence Agency" to 50)
        for ((name, base) in bases) {
            // One city: floor(base * 125 / 100), no later modifier.
            val threshold = base * 125 / 100
            city.population.setPopulation(threshold - 1)
            assertTrue(name, rejected(name, RejectionReasonType.PopulationRequirement))
            city.population.setPopulation(threshold)
            assertFalse(name, rejected(name, RejectionReasonType.PopulationRequirement))
        }
    }

    @Test
    fun `population scaling counts cities then truncates before OCC halves the result`() {
        // 15 * 125 / 100 = 18 with one city.
        city.population.setPopulation(17)
        assertTrue(rejected("Circus Maximus", RejectionReasonType.PopulationRequirement))
        city.population.setPopulation(18)
        assertFalse(rejected("Circus Maximus", RejectionReasonType.PopulationRequirement))
        // 15 * 150 / 100 = 22 with two cities.
        val second = game.addCity(civ, game.tileMap[0, 4])
        city.population.setPopulation(20)
        second.population.setPopulation(1)
        assertTrue(rejected("Circus Maximus", RejectionReasonType.PopulationRequirement))
        second.population.setPopulation(2)
        assertFalse(rejected("Circus Maximus", RejectionReasonType.PopulationRequirement))
        game.gameInfo.gameParameters.oneCityChallenge = true
        // 22 * 50 / 100 = 11 after truncating the first scaling step.
        city.population.setPopulation(9)
        second.population.setPopulation(1)
        assertTrue(rejected("Circus Maximus", RejectionReasonType.PopulationRequirement))
        second.population.setPopulation(2)
        assertFalse(rejected("Circus Maximus", RejectionReasonType.PopulationRequirement))
    }

    @Test
    fun `wonders require the right branch finisher, not just its opener`() {
        val branches = mapOf("Forbidden Palace" to "Liberty", "Alhambra" to "Honor", "University of Sankore" to "Tradition",
            "Red Fort" to "Piety", "The Louvre" to "Aesthetics", "Broadway" to "Commerce", "Pentagon" to "Exploration")
        for ((wonder, branch) in branches) {
            civ.policies.getAdoptedPolicies().add(branch)
            assertTrue(wonder, rejected(wonder, RejectionReasonType.ShouldNotBeDisplayed))
            civ.policies.getAdoptedPolicies().add("$branch Complete")
            assertFalse(wonder, rejected(wonder, RejectionReasonType.ShouldNotBeDisplayed))
            civ.policies.getAdoptedPolicies().remove("$branch Complete")
        }
    }

    @Test
    fun `a local Market and Jail or their civilization replacements satisfy the building prerequisites`() {
        val caravansary = game.ruleset.buildings.getValue("Caravansary")
        val constabulary = game.ruleset.buildings.getValue("Constabulary")
        assertTrue(rejected(caravansary.name, RejectionReasonType.RequiresBuildingInThisCity))
        assertTrue(rejected(constabulary.name, RejectionReasonType.RequiresBuildingInThisCity))
        city.cityConstructions.addBuilding("Market")
        city.cityConstructions.addBuilding("Jail")
        assertFalse(rejected(caravansary.name, RejectionReasonType.RequiresBuildingInThisCity))
        assertFalse(rejected(constabulary.name, RejectionReasonType.RequiresBuildingInThisCity))
        val arabia = game.addCiv(game.ruleset.nations.getValue("Arabia"))
        val arabianCity = game.addCity(arabia, game.tileMap[0, 4])
        assertTrue(caravansary.getRejectionReasons(arabianCity.cityConstructions).any { it.type == RejectionReasonType.RequiresBuildingInThisCity })
        arabianCity.cityConstructions.addBuilding("Bazaar")
        assertFalse(caravansary.getRejectionReasons(arabianCity.cityConstructions).any { it.type == RejectionReasonType.RequiresBuildingInThisCity })
    }

    @Test
    fun `Horse Archer and Carrier need their strategic resource`() {
        for ((name, resource) in listOf("Horse Archer" to "Horses", "Carrier" to "Oil")) {
            val unit = game.ruleset.units.getValue(name)
            fun rejected(resources: Counter<String>) = unit.getRejectionReasons(civ, city, resources)
                .any { it.type == RejectionReasonType.ConsumesResources }
            assertTrue(name, rejected(Counter()))
            val resources = Counter<String>()
            resources[resource] = 1
            assertFalse(name, rejected(resources))
        }
    }

    @Test
    fun `the same population rejection applies to human and AI cities`() {
        val ai = game.addCiv()
        val aiCity = game.addCity(ai, game.tileMap[0, 4])
        val circus = game.ruleset.buildings.getValue("Circus Maximus")
        city.population.setPopulation(17)
        aiCity.population.setPopulation(17)
        assertTrue(circus.getRejectionReasons(city.cityConstructions).any { it.type == RejectionReasonType.PopulationRequirement })
        assertTrue(circus.getRejectionReasons(aiCity.cityConstructions).any { it.type == RejectionReasonType.PopulationRequirement })
        city.population.setPopulation(18)
        aiCity.population.setPopulation(18)
        assertFalse(circus.getRejectionReasons(city.cityConstructions).any { it.type == RejectionReasonType.PopulationRequirement })
        assertFalse(circus.getRejectionReasons(aiCity.cityConstructions).any { it.type == RejectionReasonType.PopulationRequirement })
    }

    @Test
    fun `a queued national wonder that falls below the population threshold leaves its invested production`() {
        city.population.setPopulation(18)
        civ.tech.addTechnology("Metal Casting")
        city.cityConstructions.addBuilding("Arena")
        city.cityConstructions.inProgressConstructions["Circus Maximus"] = 42
        city.cityConstructions.editQueue { add("Circus Maximus") }
        city.population.setPopulation(17)
        city.cityConstructions.endTurn(Stats())
        assertFalse("Circus Maximus" in city.cityConstructions.constructionQueue)
        assertEquals(42, city.cityConstructions.getWorkDone("Circus Maximus"))
    }

    @Test
    fun `built wonders and invested production survive changed requirements`() {
        val wonder = game.ruleset.buildings.getValue("Circus Maximus")
        city.cityConstructions.inProgressConstructions[wonder.name] = 42
        city.cityConstructions.endTurn(Stats())
        assertEquals(42, city.cityConstructions.getWorkDone(wonder.name))
        city.cityConstructions.addBuilding(wonder.name)
        city.cityConstructions.endTurn(Stats())
        assertTrue(city.cityConstructions.isBuilt(wonder.name))
    }
}
