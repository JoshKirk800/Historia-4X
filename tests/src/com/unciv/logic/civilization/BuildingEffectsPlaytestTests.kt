package com.unciv.logic.civilization

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.g2d.TextureAtlas
import com.unciv.logic.city.City
import com.unciv.logic.city.GreatPersonPointsBreakdown
import com.unciv.models.ruleset.RejectionReasonType
import com.unciv.models.ruleset.ai.Flavor
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** VP's Buildings, Building_BuildingClassYieldChanges and Building_BuildingClassLocalYieldChanges tables. */
@RunWith(GdxTestRunner::class)
class BuildingEffectsPlaytestTests {
    private lateinit var game: TestGame
    private lateinit var civ: Civilization
    private lateinit var capital: City
    private lateinit var second: City
    private lateinit var third: City

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.gameInfo.gameParameters.baseRuleset = BaseRuleset.Civ_V_BNW.fullName
        game.makeHexagonalMap(8)
        civ = game.addCiv(isPlayer = true)
        capital = game.addCity(civ, game.tileMap[0, 0], replacePalace = true)
        second = game.addCity(civ, game.tileMap[0, 5], replacePalace = true)
        third = game.addCity(civ, game.tileMap[0, -5], replacePalace = true)
    }

    private fun City.build(name: String) = cityConstructions.addBuilding(game.ruleset.buildings[name]!!)

    @Test
    fun `opera house requires a theater in the same city`() {
        val opera = game.ruleset.buildings["Opera House"]!!
        fun rejected() = opera.getRejectionReasons(capital.cityConstructions).any { it.type == RejectionReasonType.RequiresBuildingInThisCity }
        second.build("Theater")
        assertTrue(rejected())
        capital.build("Theater")
        assertFalse(rejected())
    }

    @Test
    fun `bath gives theater yields only in its own city`() {
        capital.build("Bath")
        second.build("Theater")
        capital.cityStats.update()
        second.cityStats.update()
        val beforeCapital = capital.cityStats.currentCityStats.clone()
        val beforeSecond = second.cityStats.currentCityStats.clone()
        capital.build("Theater")
        capital.cityStats.update()
        second.cityStats.update()
        // Theater's own 2 culture, plus Bath's 1 culture and 1 gold.
        assertEquals(3f, capital.cityStats.currentCityStats.culture - beforeCapital.culture, 0.001f)
        assertEquals(1f, capital.cityStats.currentCityStats.gold - beforeCapital.gold, 0.001f)
        assertEquals(beforeSecond.culture, second.cityStats.currentCityStats.culture, 0.001f)
        assertEquals(beforeSecond.gold, second.cityStats.currentCityStats.gold, 0.001f)
    }

    @Test
    fun `theater adds culture to lapis lazuli and dye tiles of its own city`() {
        val lapis = game.tileMap[0, 1].apply { setTileResource("Lapis Lazuli") }
        val dyes = game.tileMap[1, 0].apply { setTileResource("Dyes") }
        val lapisBefore = lapis.stats.getTileStats(capital, civ).culture
        val dyesBefore = dyes.stats.getTileStats(capital, civ)
        capital.build("Theater")
        // Building_ResourceYieldChanges of the Amphitheater: Lapis +2 culture, Dye +1 culture +1 gold
        assertEquals(lapisBefore + 2, lapis.stats.getTileStats(capital, civ).culture, 0.001f)
        val dyesAfter = dyes.stats.getTileStats(capital, civ)
        assertEquals(dyesBefore.culture + 1, dyesAfter.culture, 0.001f)
        assertEquals(dyesBefore.gold + 1, dyesAfter.gold, 0.001f)
        assertEquals(lapisBefore, lapis.stats.getTileStats(second, civ).culture, 0.001f)
    }

    @Test
    fun `circus maximus grants tourism in each city with an arena`() {
        capital.build("Arena")
        second.build("Arena")
        val before = listOf(capital, second, third).map { civ.culture.getCityTourismBeforeModifiers(it) }
        capital.build("Circus Maximus")
        assertEquals(before[0] + 2, civ.culture.getCityTourismBeforeModifiers(capital))
        assertEquals(before[1] + 2, civ.culture.getCityTourismBeforeModifiers(second))
        assertEquals(before[2], civ.culture.getCityTourismBeforeModifiers(third))
    }

    @Test
    fun `opera increases musician rate without increasing writer rate`() {
        val points = game.createBuilding().apply { greatPersonPoints.add("Great Writer", 100); greatPersonPoints.add("Great Musician", 100) }
        capital.cityConstructions.addBuilding(points)
        capital.build("Opera House")
        val rates = GreatPersonPointsBreakdown(capital).sumFixedPoint()
        assertEquals(100000, rates["Great Writer"])
        assertEquals(133000, rates["Great Musician"])
    }

    @Test
    fun `ulticur grants tourism in each city with an arena like the circus maximus`() {
        capital.build("Arena")
        second.build("Arena")
        val before = listOf(capital, second, third).map { civ.culture.getCityTourismBeforeModifiers(it) }
        capital.build("Ulticur")
        // Building_BuildingClassYieldChanges BUILDING_ULTICUR / BUILDINGCLASS_COLOSSEUM / YIELD_TOURISM 2
        assertEquals(before[0] + 2, civ.culture.getCityTourismBeforeModifiers(capital))
        assertEquals(before[1] + 2, civ.culture.getCityTourismBeforeModifiers(second))
        assertEquals(before[2], civ.culture.getCityTourismBeforeModifiers(third))
    }

    @Test
    fun `castle makes tourism of each jail in its own city only`() {
        capital.build("Jail")
        second.build("Jail")
        val before = listOf(capital, second).map { civ.culture.getCityTourismBeforeModifiers(it) }
        capital.build("Castle")
        // Building_BuildingClassLocalYieldChanges BUILDING_CASTLE / BUILDINGCLASS_JAIL / YIELD_TOURISM 1
        assertEquals(before[0] + 1, civ.culture.getCityTourismBeforeModifiers(capital))
        assertEquals(before[1], civ.culture.getCityTourismBeforeModifiers(second))
        // ... and BUILDINGCLASS_CONSTABLE (the Constabulary) 1 as well
        capital.build("Constabulary")
        assertEquals(before[0] + 2, civ.culture.getCityTourismBeforeModifiers(capital))
    }

    @Test
    fun `a city founded in the industrial era starts with a theater but not in the renaissance`() {
        civ.tech.addTechnology("Drama and Poetry")
        game.gameInfo.gameParameters.startingEra = "Renaissance era"
        val early = game.addCity(civ, game.tileMap[5, 0])
        assertFalse(early.cityConstructions.isBuilt("Theater"))
        // Buildings.FreeStartEra ERA_INDUSTRIAL of BUILDING_AMPHITHEATER
        game.gameInfo.gameParameters.startingEra = "Industrial era"
        val late = game.addCity(civ, game.tileMap[-5, 0])
        assertTrue(late.cityConstructions.isBuilt("Theater"))
    }

    @Test
    fun `every shipped building has a construction icon`() {
        val atlas = Gdx.files.local("ConstructionIcons.atlas")
        val data = TextureAtlas.TextureAtlasData(atlas, atlas.parent(), false)
        val regions = data.regions.map { it.name }.toSet()
        val buildings = com.badlogic.gdx.utils.JsonReader().parse(Gdx.files.local("jsons/Civ V - Brave New World/Buildings.json"))
        val missing = buildings.map { it.getString("name") }.filter { "BuildingIcons/$it" !in regions }
        assertTrue("Buildings without icons: $missing", missing.isEmpty())
    }

    @Test
    fun `broadcast tower requires an opera house in the same city`() {
        val tower = game.ruleset.buildings["Broadcast Tower"]!!
        fun rejected() = tower.getRejectionReasons(capital.cityConstructions).any { it.type == RejectionReasonType.RequiresBuildingInThisCity }
        capital.build("Museum")
        second.build("Opera House")
        assertTrue(rejected())
        capital.build("Opera House")
        assertFalse(rejected())
    }

    @Test
    fun `arts policies give their theater yields only to cities with a theater`() {
        capital.build("Theater")
        val theater = game.ruleset.buildings.getValue("Theater")
        civ.policies.adopt(game.ruleset.policies.getValue("Flourishing of the Arts"), true)
        assertEquals(2f, theater.getStats(capital).production, 0.001f)
        assertEquals(4f, theater.getStats(capital).culture, 0.001f)
        civ.policies.adopt(game.ruleset.policies.getValue("Creative Expression"), true)
        assertEquals(7f, theater.getStats(capital).culture, 0.001f)
        assertEquals(3, civ.goldenAges.pointsPerTurnFromUniques())
        second.build("Theater")
        assertEquals(6, civ.goldenAges.pointsPerTurnFromUniques())
    }

    @Test
    fun `faith of the masses adds theater culture and permits faith purchase for followers`() {
        val religion = game.addReligion(civ)
        religion.addBeliefs(listOf(game.createBelief(com.unciv.models.ruleset.BeliefType.Founder), game.ruleset.beliefs.getValue("Faith of the Masses")))
        capital.religion.religionThisIsTheHolyCityOf = religion.name
        capital.religion.addPressure(religion.name, 1000)
        val theater = game.ruleset.buildings.getValue("Theater")
        assertEquals(4f, theater.getStats(capital).culture, 0.001f)
        assertEquals(2f, theater.getStats(second).culture, 0.001f)
        assertEquals(300, theater.getStatBuyCost(capital, com.unciv.models.stats.Stat.Faith))
        assertEquals(null, theater.getStatBuyCost(second, com.unciv.models.stats.Stat.Faith))
    }

    @Test
    fun `legacy Underground Sect remains loadable but is not an available belief`() {
        val oldBelief = game.ruleset.beliefs.getValue("Underground Sect")
        assertTrue(oldBelief.hasUnique(com.unciv.models.ruleset.unique.UniqueType.Unavailable, civ.state))
        assertFalse(game.ruleset.beliefs.getValue("Faith of the Masses").hasUnique(com.unciv.models.ruleset.unique.UniqueType.Unavailable, civ.state))
        val reformationCount = game.ruleset.beliefs.values.count { it.type == com.unciv.models.ruleset.BeliefType.Reformation }
        assertEquals(reformationCount - 1, civ.religionManager.numberOfBeliefsAvailable(com.unciv.models.ruleset.BeliefType.Reformation))
        val religion = game.addReligion(civ)
        religion.addBelief(oldBelief)
        assertTrue(religion.hasBelief("Underground Sect"))
    }

    @Test
    fun `an old queued tower keeps its work and can finish without an opera house`() {
        civ.tech.addTechnology("Radio")
        capital.build("Museum")
        val constructions = capital.cityConstructions
        constructions.setCurrentConstruction("Broadcast Tower")
        constructions.inProgressConstructions["Broadcast Tower"] = 100
        game.gameInfo.broadcastTowerQueueMigrated = false
        with(com.unciv.logic.BackwardCompatibility) { game.gameInfo.migrateBroadcastTowerQueues() }
        assertTrue(game.gameInfo.clone().broadcastTowerQueueMigrated)
        assertTrue("Broadcast Tower" in constructions.clone().legacyQueuedBuildingPrerequisites)
        val json = com.badlogic.gdx.utils.Json()
        val savedConstructions = json.fromJson(com.unciv.logic.city.CityConstructions::class.java, json.toJson(constructions))
        assertTrue("Broadcast Tower" in savedConstructions.legacyQueuedBuildingPrerequisites)
        constructions.endTurn(com.unciv.models.stats.Stats())
        assertEquals("Broadcast Tower", constructions.currentConstructionName())
        assertEquals(100, constructions.getWorkDone("Broadcast Tower"))
        val tower = game.ruleset.buildings.getValue("Broadcast Tower")
        constructions.inProgressConstructions["Broadcast Tower"] = tower.getProductionCost(civ, capital)
        constructions.constructIfEnough()
        assertTrue(constructions.isBuilt("Broadcast Tower"))
        assertFalse("Broadcast Tower" in constructions.legacyQueuedBuildingPrerequisites)
    }

    @Test
    fun `grandfathering does not bypass unrelated construction requirements`() {
        capital.build("Museum")
        val constructions = capital.cityConstructions
        constructions.setCurrentConstruction("Broadcast Tower")
        game.gameInfo.broadcastTowerQueueMigrated = false
        with(com.unciv.logic.BackwardCompatibility) { game.gameInfo.migrateBroadcastTowerQueues() }
        constructions.endTurn(com.unciv.models.stats.Stats())
        assertFalse(constructions.isBeingConstructedOrEnqueued("Broadcast Tower"))
    }

    @Test
    fun `a cancelled old tower is not grandfathered when queued again`() {
        civ.tech.addTechnology("Radio")
        capital.build("Museum")
        val constructions = capital.cityConstructions
        constructions.setCurrentConstruction("Broadcast Tower")
        game.gameInfo.broadcastTowerQueueMigrated = false
        with(com.unciv.logic.BackwardCompatibility) { game.gameInfo.migrateBroadcastTowerQueues() }
        constructions.editQueue { clear() }
        assertFalse("Broadcast Tower" in constructions.legacyQueuedBuildingPrerequisites)
        assertFalse(constructions.canAddToQueue(game.ruleset.buildings.getValue("Broadcast Tower")))
        constructions.setCurrentConstruction("Broadcast Tower")
        constructions.endTurn(com.unciv.models.stats.Stats())
        assertFalse(constructions.isBeingConstructedOrEnqueued("Broadcast Tower"))
    }

    @Test
    fun `the AI weighs the theater by its Building_Flavors rows`() {
        val flavors = game.ruleset.ai.flavorsOf(game.ruleset.buildings["Theater"]!!)
        // Building_Flavors BUILDING_AMPHITHEATER: FLAVOR_CULTURE 20, FLAVOR_GREAT_PEOPLE 2
        assertEquals(20, flavors[Flavor.Culture.ordinal])
        assertEquals(2, flavors[Flavor.GreatPeople.ordinal])
        assertEquals(0, flavors[Flavor.Production.ordinal])
    }

    @Test
    fun `theater increases only its city's writer rate`() {
        val points = game.createBuilding().apply { greatPersonPoints.add("Great Writer", 100); greatPersonPoints.add("Great Musician", 100) }
        capital.cityConstructions.addBuilding(points)
        second.cityConstructions.addBuilding(points)
        capital.build("Theater")
        val firstRates = GreatPersonPointsBreakdown(capital).sumFixedPoint()
        val secondRates = GreatPersonPointsBreakdown(second).sumFixedPoint()
        assertEquals(133000, firstRates["Great Writer"])
        assertEquals(100000, firstRates["Great Musician"])
        assertEquals(100000, secondRates["Great Writer"])
    }
}
