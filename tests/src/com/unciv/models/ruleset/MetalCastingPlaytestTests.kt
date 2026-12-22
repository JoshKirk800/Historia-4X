package com.unciv.models.ruleset

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.actions.UnitActionsFromUniques
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.stats.Stats
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 *  The playtest report "Metal Casting shows no benefits": Vox Populi gives the tech the Lumber mill (V:BuildChanges.sql:9-12), +3 on the Manufactory
 *  (V:ImprovementChanges.sql:132-135,251-253), the Bath, the Jail and the Circus Maximus, and the Danish, Swedish, Hunnic and Celtic replacements.
 *  Expected numbers are typed from the Vox Populi database (`ref/db/vp.sqlite`), not read back from the ruleset.
 */
@RunWith(GdxTestRunner::class)
class MetalCastingPlaytestTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)

    init { game.makeHexagonalMap(4) }

    private fun civ(nation: String? = null, vararg techs: String): Civilization {
        val civ = if (nation == null) game.addCiv() else game.addCiv(game.ruleset.nations.getValue(nation))
        for (tech in techs) civ.tech.addTechnology(tech)
        return civ
    }

    @Test
    fun `a Lumber mill needs Metal Casting and one that exists keeps its yield without it`() {
        val civ = civ(null, "Construction")
        val city = game.addCity(civ, game.tileMap[0, 0])
        val tile = game.setTileTerrainAndFeatures(game.tileMap[1, 0].position, "Plains", "Forest")
        val mill = game.ruleset.tileImprovements.getValue("Lumber mill")
        val context = GameContext(civInfo = civ, tile = tile)
        assertFalse(tile.improvementFunctions.canBuildImprovement(mill, context))
        civ.tech.addTechnology("Metal Casting")
        assertTrue(tile.improvementFunctions.canBuildImprovement(mill, context))
        // a mill built before the change stays: Forest 1 food 1 production, the mill 1 production
        val oldCiv = civ(null, "Construction")
        tile.setImprovement("Lumber mill")
        assertEquals("Lumber mill", tile.improvement)
        val stats = tile.stats.getTileStats(city, oldCiv)
        assertEquals(1f, stats.food, 0f)
        assertEquals(2f, stats.production, 0f)
    }

    @Test
    fun `a Manufactory gives 6 Production, and 3 more at Metal Casting, Fertilizer and Combined Arms`() {
        val civ = civ()
        val city = game.addCity(civ, game.tileMap[0, 0])
        val tile = game.setTileTerrainAndFeatures(game.tileMap[1, 0].position, "Desert")
        tile.setImprovement("Manufactory")
        fun production() = tile.stats.getTileStats(city, civ).production
        assertEquals(6f, production(), 0f)
        civ.tech.addTechnology("Metal Casting")
        assertEquals(9f, production(), 0f)
        civ.tech.addTechnology("Fertilizer")
        assertEquals(12f, production(), 0f)
        civ.tech.addTechnology("Combined Arms")
        assertEquals(15f, production(), 0f)
    }

    @Test
    fun `Denmark's Berserker replaces the Pikeman and needs no Iron, the Longswordsman stays`() {
        val denmark = civ("Denmark")
        assertEquals("Berserker", denmark.getEquivalentUnit("Pikeman").name)
        assertEquals("Longswordsman", denmark.getEquivalentUnit("Longswordsman").name)
        assertEquals("Pikeman", civ().getEquivalentUnit("Pikeman").name)
        assertEquals(null, game.ruleset.units.getValue("Berserker").requiredResource)
        assertEquals("Metal Casting", game.ruleset.units.getValue("Berserker").requiredTech)
    }

    @Test
    fun `Sweden builds a Bastu and the Huns an Ulticur for the Bath and the Circus Maximus`() {
        assertEquals("Bastu", civ("Sweden").getEquivalentBuilding("Bath").name)
        assertEquals("Bath", civ().getEquivalentBuilding("Bath").name)
        assertEquals("Ulticur", civ("The Huns").getEquivalentBuilding("Circus Maximus").name)
        assertEquals("Circus Maximus", civ("Sweden").getEquivalentBuilding("Circus Maximus").name)
    }

    @Test
    fun `the Circus Maximus needs Metal Casting and an Arena in its city, no longer Trade`() {
        val civ = civ(null, "Trade", "Masonry")
        val city = game.addCity(civ, game.tileMap[0, 0], initialPopulation = 18)
        val circus = game.ruleset.buildings.getValue("Circus Maximus")
        assertFalse(circus.isBuildable(city.cityConstructions))
        civ.tech.addTechnology("Metal Casting")
        assertFalse("no Arena in the city", circus.isBuildable(city.cityConstructions))
        city.cityConstructions.addBuilding("Arena")
        assertTrue(circus.isBuildable(city.cityConstructions))
        // 80 and 25 more for each city of the civilization (Standard speed and starting era do not scale it)
        val oneCity = circus.getProductionCost(civ, city)
        game.addCity(civ, game.tileMap[0, 3])
        assertEquals(25, circus.getProductionCost(civ, city) - oneCity)
        // +2 Gold from the Arena it needs, once it stands
        val arena = game.ruleset.buildings.getValue("Arena")
        val arenaGold = arena.getStats(city).gold
        city.cityConstructions.addBuilding("Circus Maximus")
        assertEquals(2f, arena.getStats(city).gold - arenaGold, 0f)
    }

    @Test
    fun `the Bath needs fresh water and gives 2 Culture and a Temple 1 Gold and 1 Culture more`() {
        val civ = civ(null, "Metal Casting", "Philosophy")
        val city = game.addCity(civ, game.tileMap[0, 0])
        val bath = game.ruleset.buildings.getValue("Bath")
        assertFalse("no fresh water", bath.isBuildable(city.cityConstructions))
        game.setTileFeatures(game.tileMap[1, 0].position, "Oasis")
        assertTrue(bath.isBuildable(city.cityConstructions))
        city.cityConstructions.addBuilding("Temple")
        val temple = game.ruleset.buildings.getValue("Temple")
        val before = temple.getStats(city)
        city.cityConstructions.addBuilding("Bath")
        assertEquals(2f, bath.getStats(city).culture, 0f)
        val after = temple.getStats(city)
        assertEquals(1f, after.gold - before.gold, 0f)
        assertEquals(1f, after.culture - before.culture, 0f)
    }

    @Test
    fun `the Jail is built at Metal Casting and gives 2 Production`() {
        val civ = civ(null)
        val city = game.addCity(civ, game.tileMap[0, 0])
        val jail = game.ruleset.buildings.getValue("Jail")
        assertFalse(jail.isBuildable(city.cityConstructions))
        civ.tech.addTechnology("Metal Casting")
        assertTrue(jail.isBuildable(city.cityConstructions))
        assertEquals(2f, jail.getStats(city).production, 0f)
    }

    @Test
    fun `the Longhouse of the Iroquois comes with Calendar, not Metal Casting`() {
        val longhouse = game.ruleset.buildings.getValue("Longhouse")
        assertEquals("Calendar", longhouse.requiredTech)
        val iroquois = civ("Iroquois", "Metal Casting")
        val city = game.addCity(iroquois, game.tileMap[0, 0])
        assertFalse(longhouse.isBuildable(city.cityConstructions))
        iroquois.tech.addTechnology("Calendar")
        assertTrue(longhouse.isBuildable(city.cityConstructions))
    }

    @Test
    fun `only a Celtic Great Engineer can build the Oppidum, and it gains at Metal Casting`() {
        val celts = civ("Celts")
        val city = game.addCity(celts, game.tileMap[0, 0])
        val tile = game.setTileTerrainAndFeatures(game.tileMap[1, 0].position, "Desert")
        val other = civ()
        val otherCity = game.addCity(other, game.tileMap[0, 3])
        val otherTile = otherCity.getCenterTile()
        fun oppidumActions(civ: Civilization, at: com.unciv.logic.map.tile.Tile) = UnitActionsFromUniques
            .getImprovementConstructionActionsFromGeneralUnique(game.addUnit("Great Engineer", civ, at), at)
            .filter { it.title.contains("Oppidum") }.toList()
        assertEquals(1, oppidumActions(celts, tile).size)
        assertEquals(0, oppidumActions(other, otherTile).size)
        tile.setImprovement("Oppidum")
        // 6 desert neighbours give 6 Production and 6 Faith each: 2 Food, 1+6 Production, 1 Gold, 1 Science, 1 Culture, 1+6 Faith
        assertEquals(Stats(food = 2f, production = 7f, gold = 1f, science = 1f, culture = 1f, faith = 7f).toString(), tile.stats.getTileStats(city, celts).toString())
        celts.tech.addTechnology("Metal Casting")
        assertEquals(Stats(food = 2f, production = 8f, gold = 1f, science = 1f, culture = 2f, faith = 7f).toString(), tile.stats.getTileStats(city, celts).toString())
        assertNotNull(game.ruleset.tileImprovements["Oppidum"]!!.uniqueTo)
    }
}
