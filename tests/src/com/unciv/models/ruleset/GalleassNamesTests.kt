package com.unciv.models.ruleset

import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The ships of the Venetian Great Galleass (Unit_UniqueNames of UNIT_VENETIAN_GALLEASS) are named by CvUnit::initWithNameOffset (V:CvUnit.cpp:620-680) */
@RunWith(GdxTestRunner::class)
class GalleassNamesTests {
    private lateinit var game: TestGame

    @Before
    fun setup() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(4)
        for (tile in game.tileMap.values) game.setTileTerrain(tile.position, "Coast")
    }

    @Test
    fun `the 25 ships of the Venetian galleass are 25 distinct names and the next ship has none`() {
        val names = game.ruleset.unitNameGroups["Galleass"]!!.unitNames
        assertEquals(25, names.size)
        assertEquals(25, names.toSet().size)
        assertEquals("la nave Armera", names.first())
        assertEquals("la nave dita la Mema", names.last())
        val civ = game.addCiv()
        val galleass = game.ruleset.units["Great Galleass"]!!
        val named = (1..25).map { civ.units.placeUnitNearTile(HexCoord.Zero, galleass)!!.instanceName }
        assertEquals(names.toSet(), named.toSet())
        assertNull(civ.units.placeUnitNearTile(HexCoord.Zero, galleass)!!.instanceName)
    }

    @Test
    fun `the ordinary galleass and other ships get no name`() {
        val civ = game.addCiv()
        for (unit in listOf("Galleass", "Frigate"))
            assertNull(unit, civ.units.placeUnitNearTile(HexCoord.Zero, game.ruleset.units[unit]!!)!!.instanceName)
    }
}
