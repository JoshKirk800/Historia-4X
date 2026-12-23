package com.unciv.models.ruleset

import com.unciv.logic.city.GreatWorkFunctions
import com.unciv.logic.map.tile.ArchaeologyFunctions
import com.unciv.logic.map.tile.ArchaeologyRecord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.UniqueTriggerActivation
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/**
 * The names of the Great People and the works that go with them, as Vox Populi's database has them
 * (`Unit_UniqueNames` with its `GreatWorkType`, and `GreatWorks` with `ArtifactClassType`, of the database of 5.4.8).
 */
@RunWith(GdxTestRunner::class)
class GreatPeopleContentTests {
    private lateinit var game: TestGame
    private val ruleset get() = game.ruleset

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
    }

    @Test
    fun `each group has the names Vox Populi gives its units`() {
        // The rows of Unit_UniqueNames per UnitType; the Great Merchant and the Venetian Merchant (145 and 12 rows) share a group, as in Unciv.
        // The 199 of the Great Artist lack Lawrence Alma-Tadema, whose work the Parthenon wonder gives (see below)
        val rows = mapOf(
            "Artist" to 199 - 1, "Writer" to 124, "Musician" to 160, "Scientist" to 136, "Engineer" to 122,
            "General" to 158, "Admiral" to 132, "Merchant" to 145 + 12, "Khan" to 10
        )
        for ((group, count) in rows) assertEquals(group, count, ruleset.unitNameGroups[group]!!.unitNames.toSet().size)
    }

    @Test
    fun `a name that Vox Populi writes another way replaces the old one`() {
        val scientists = ruleset.unitNameGroups["Scientist"]!!.unitNames
        assertTrue("Rene Descartes" in scientists)   // TXT_KEY_GREAT_PERSON_RENE_DESCARTES
        assertFalse("René Descartes" in scientists)
        assertTrue("Hannibal" in ruleset.unitNameGroups["General"]!!.unitNames)
        assertFalse("Hannibal Barca" in ruleset.unitNameGroups["General"]!!.unitNames)
    }

    @Test
    fun `works of Vox Populi are tied to their creators and are of the type of the creator's unit`() {
        // GreatWorkType of the Unit_UniqueNames row, class of the GreatWorks row
        val expected = listOf(
            Triple("Ashurbanipal Slaying Lions", "Kalhu", GreatWorkType.Art),                // UNIT_ARTIST, GREAT_WORK_ASHURBANIPAL
            Triple("Stand by Me", "Ben E. King", GreatWorkType.Music),                       // UNIT_MUSICIAN, GREAT_WORK_MW_310
            Triple("Solaris", "Stanislaw Lem", GreatWorkType.Literature)                     // UNIT_WRITER, GREAT_WORK_WW_320
        )
        val groupOfType = mapOf(GreatWorkType.Art to "Artist", GreatWorkType.Music to "Musician", GreatWorkType.Literature to "Writer")
        for ((name, creator, type) in expected) {
            val work = ruleset.greatWorks[name]
            assertNotNull(name, work)
            assertEquals(name, creator, work!!.creator)
            assertEquals(name, type, work.type)
            assertTrue(name, creator in ruleset.unitNameGroups[groupOfType[type]]!!.unitNames)
        }
    }

    @Test
    fun `no Great Artist makes the work that a wonder gives`() {
        // Vox Populi's Unit_UniqueNames row of Lawrence Alma-Tadema is tied to GREAT_WORK_PARTHENON_FRIEZE, which its BUILDING_PARTHENON (the
        // Scrivener's Office) no longer gives (FreeGreatWork NULL); here the Parthenon wonder gives it, and the artist's work would be a second copy
        val gifts = ruleset.buildings.values.flatMap { b -> b.uniques.filter { it.startsWith("Gain the [") }.map { it.removePrefix("Gain the [").removeSuffix("] Great Work") } }
        assertTrue("Parthenon gives its work", gifts.isNotEmpty())
        for (gift in gifts) assertNull(gift, ruleset.greatWorks[gift]!!.creator)
        assertFalse("Lawrence Alma-Tadema" in ruleset.unitNameGroups["Artist"]!!.unitNames)
    }

    @Test
    fun `a Great Person that takes the one name left in its group has its work and can create it`() {
        val civ = game.addCiv(isPlayer = true)
        val city = game.addCity(civ, game.tileMap[0, 0], replacePalace = true)
        // The slot string of each type of work, as the buildings of the ruleset write them
        class Case(val unitName: String, val name: String, val workName: String, val slot: String) {
            val group = unitName.removePrefix("Great ")
        }
        val cases = listOf(
            Case("Great Artist", "Kalhu", "Ashurbanipal Slaying Lions", "Has [1] [Art/Artifact] Great Work slots"),
            Case("Great Musician", "Ben E. King", "Stand by Me", "Has [1] [Music] Great Work slots"),
            Case("Great Writer", "Stanislaw Lem", "Solaris", "Has [1] [Literature] Great Work slots")
        )
        val tiles = city.getCenterTile().neighbors.toList()   // next to the city is enough to create a work, and a tile takes one civilian
        for ((index, case) in cases.withIndex()) {
            val unitName = case.unitName
            val name = case.name
            game.gameInfo.unitNamesTaken.clear()
            game.gameInfo.unitNamesTaken.addAll(ruleset.unitNameGroups[case.group]!!.unitNames - name)
            city.cityConstructions.addBuilding(game.createBuilding(case.slot))
            val unit = game.addUnit(unitName, civ, tiles[index])
            val naming = unit.baseUnit.uniqueObjects.single { it.type == UniqueType.OneTimeUnitGetsName }

            assertTrue(unitName, UniqueTriggerActivation.triggerUnique(naming, unit))

            assertEquals(unitName, name, unit.instanceName)
            assertEquals(unitName, case.workName, GreatWorkFunctions.getWorkOfUnit(unit)?.name)
            assertTrue(unitName, GreatWorkFunctions.canCreateWork(unit))
        }
    }

    @Test
    fun `a sarcophagus site gives one of the sarcophagi and never another artifact`() {
        val civ = game.addCiv(isPlayer = true)
        val tile = game.tileMap[0, 0]
        tile.archaeologyRecord = ArchaeologyRecord(ArtifactClasses.Sarcophagus, "Ancient era", civ.civName)
        val sarcophagi = ruleset.greatWorks.values.filter { it.artifactClass == ArtifactClasses.Sarcophagus }
        assertEquals(17, sarcophagi.size)   // GREAT_WORK_EGYPT_SARCOPHAGUS_1..17 of ARTIFACT_SARCOPHAGUS
        val found = (0 until 200).map { ArchaeologyFunctions.getArtifact(tile, Random(it)) }
        assertTrue(found.all { it in sarcophagi })
        assertTrue("the draw reaches several of them", found.toSet().size > 10)
    }

    @Test
    fun `the other sites give no sarcophagus`() {
        val tile = game.tileMap[0, 0]
        for (kind in ArtifactClasses.all) {
            tile.archaeologyRecord = ArchaeologyRecord(kind, "Ancient era", "A", "B")
            for (seed in 0 until 100) {
                val work = ArchaeologyFunctions.getArtifact(tile, Random(seed))
                assertNotNull(kind, work)
                assertFalse(kind, work!!.name.startsWith("Sarcophagus of "))
            }
        }
        tile.archaeologyRecord = null
        assertNull(ArchaeologyFunctions.getArtifact(tile))
    }
}
