package com.unciv.logic.automation.civilization

import com.unciv.Constants
import com.unciv.models.ModConstants
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What the barbarians know (CvTeam::DoBarbarianTech): the techs that 75% of the living majors know, city-states not counted */
@RunWith(BaseTestRunner::class)
class BarbarianTechTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private val tech = "Pottery"

    @Before
    fun setUp() {
        game.makeHexagonalMap(4)
        game.addBarbarianCiv().setTransients()
        game.gameInfo.barbarians.setTransients(game.gameInfo)
    }

    private fun barbariansKnow() = game.gameInfo.getBarbarianCivilization().tech.isResearched(tech)

    private fun majorsKnowing(known: Int, of: Int) {
        repeat(of) { index ->
            val civ = game.addCiv()
            game.addUnit("Warrior", civ, game.tileMap.values.elementAt(index)) // a civilization without units or cities is defeated
            if (index < known) civ.tech.addTechnology(tech, showNotification = false)
        }
    }

    private fun thresholdCase(vp: Boolean, known: Int, living: Int, expected: Boolean, defeatedKnows: Boolean? = null) {
        val fixture = BarbarianTechTests()
        fixture.setUp()
        val constants = fixture.game.gameInfo.ruleset.modOptions.constants
        val previous = constants.barbarianTechLikeVp
        try {
            constants.barbarianTechLikeVp = vp
            fixture.majorsKnowing(known, living)
            if (defeatedKnows != null) {
                val defeated = fixture.game.addCiv()
                if (defeatedKnows) defeated.tech.addTechnology(tech, showNotification = false)
            }
            fixture.game.gameInfo.barbarians.updateBarbarianTech()
            assertEquals("vp=$vp known=$known living=$living defeated=$defeatedKnows", expected, fixture.barbariansKnow())
        } finally {
            constants.barbarianTechLikeVp = previous
        }
    }

    @Test
    fun `threshold switch defaults off including in BNW`() {
        assertFalse(ModConstants().barbarianTechLikeVp)
        assertFalse(game.gameInfo.ruleset.modOptions.constants.barbarianTechLikeVp)
    }

    @Test
    fun `thresholds round down independently in both modes`() {
        // Floors: 5 -> 3/4, 9 -> 6/7, 10 -> 7/8; 4 -> 3 and 6 -> 4 in both modes.
        for ((living, legacy, vp) in listOf(Triple(5, 3, 4), Triple(9, 6, 7), Triple(10, 7, 8), Triple(4, 3, 3), Triple(6, 4, 4))) {
            for ((mode, threshold) in listOf(false to legacy, true to vp)) {
                thresholdCase(mode, threshold - 1, living, false)
                thresholdCase(mode, threshold, living, true)
            }
        }
    }

    @Test
    fun `at least one living major must know the technology`() {
        for (mode in listOf(false, true)) {
            thresholdCase(mode, 0, 0, false)
            thresholdCase(mode, 0, 1, false)
            thresholdCase(mode, 1, 1, true)
        }
    }

    @Test
    fun `defeated majors do not affect either threshold or knowers`() {
        thresholdCase(true, 3, 4, true, defeatedKnows = false)
        thresholdCase(false, 3, 5, true, defeatedKnows = true)
        thresholdCase(true, 3, 5, false, defeatedKnows = true)
    }

    @Test
    fun `the barbarians learn a tech that three of four majors know`() {
        majorsKnowing(known = 3, of = 4)
        game.gameInfo.barbarians.updateBarbarianTech()
        assertTrue(barbariansKnow())
    }

    @Test
    fun `the barbarians do not learn a tech that only half of the majors know`() {
        majorsKnowing(known = 2, of = 4)
        game.gameInfo.barbarians.updateBarbarianTech()
        assertFalse(barbariansKnow())
    }

    @Test
    fun `the techs of city-states do not count`() {
        majorsKnowing(known = 1, of = 4)
        repeat(3) {
            val cityState = game.addCiv(cityStateType = "Cultured")
            game.addUnit("Warrior", cityState, game.tileMap.values.elementAt(10 + it))
            cityState.tech.addTechnology(tech, showNotification = false)
        }
        game.gameInfo.barbarians.updateBarbarianTech()
        assertFalse(barbariansKnow())
    }

    @Test
    fun `city states do not increase the VP threshold`() {
        val constants = game.gameInfo.ruleset.modOptions.constants
        val previous = constants.barbarianTechLikeVp
        try {
            constants.barbarianTechLikeVp = true
            majorsKnowing(known = 3, of = 4)
            val cityState = game.addCiv(cityStateType = "Cultured")
            game.addUnit("Warrior", cityState, game.tileMap.values.elementAt(10))
            game.gameInfo.barbarians.updateBarbarianTech()
            assertTrue(barbariansKnow()) // 4 living majors need 3; counting the city-state would require 4.
        } finally {
            constants.barbarianTechLikeVp = previous
        }
    }

    @Test
    fun `a tech once learned is not lost`() {
        majorsKnowing(known = 3, of = 4)
        game.gameInfo.barbarians.updateBarbarianTech()
        game.gameInfo.civilizations.filter { it.isMajorCiv }.forEach { it.tech.techsResearched.remove(tech) }
        game.gameInfo.barbarians.updateBarbarianTech()
        assertTrue(barbariansKnow())
    }

    @Test
    fun `bulk grants immediately update movement and do not duplicate techs or uniques`() {
        majorsKnowing(known = 0, of = 4)
        val majors = game.gameInfo.civilizations.filter { it.isMajorCiv }
        val barbarians = game.gameInfo.getBarbarianCivilization()
        val techManager = barbarians.tech
        val alerts = barbarians.popupAlerts.size
        val unit = game.addUnit("Warrior", barbarians, game.tileMap.values.elementAt(8))
        val coast = game.tileMap.values.elementAt(9).apply { baseTerrain = Constants.coast; setTransients() }
        val ocean = game.tileMap.values.elementAt(10).apply { baseTerrain = Constants.ocean; setTransients() }

        assertFalse(techManager.unitsCanEmbark)
        assertFalse(techManager.embarkedUnitsCanEnterOcean)
        assertFalse(unit.movement.canPassThrough(coast))
        majors.take(3).forEach { it.tech.addTechnology("Fishing", showNotification = false) }
        game.gameInfo.barbarians.updateBarbarianTech()
        assertTrue(techManager.isResearched("Fishing"))
        assertTrue(techManager.unitsCanEmbark)
        assertTrue(unit.movement.canPassThrough(coast))
        assertFalse(unit.movement.canPassThrough(ocean))

        majors.take(3).forEach { it.tech.addTechnology("Astronomy", showNotification = false) }
        game.gameInfo.barbarians.updateBarbarianTech()
        assertTrue(techManager.isResearched("Astronomy"))
        assertTrue(techManager.embarkedUnitsCanEnterOcean)
        assertTrue(unit.movement.canPassThrough(ocean))
        assertEquals(game.ruleset.technologies.getValue("Astronomy").era(), barbarians.getEra().name)
        val embarkUniques = barbarians.getMatchingUniques(UniqueType.LandUnitEmbarkation).count()
        val oceanUniques = barbarians.getMatchingUniques(UniqueType.UnitsMayEnterOcean).count()
        assertEquals(1, embarkUniques)
        assertEquals(1, oceanUniques)
        val researchedCount = techManager.researchedTechnologies.size
        assertEquals(alerts, barbarians.popupAlerts.size)

        game.gameInfo.barbarians.updateBarbarianTech()
        assertEquals(researchedCount, techManager.researchedTechnologies.size)
        assertEquals(1, techManager.researchedTechnologies.count { it.name == "Fishing" })
        assertEquals(1, techManager.researchedTechnologies.count { it.name == "Astronomy" })
        assertEquals(embarkUniques, barbarians.getMatchingUniques(UniqueType.LandUnitEmbarkation).count())
        assertEquals(oceanUniques, barbarians.getMatchingUniques(UniqueType.UnitsMayEnterOcean).count())
        assertEquals(alerts, barbarians.popupAlerts.size)
    }

    @Test
    fun `the barbarians' era follows their techs`() {
        majorsKnowing(known = 4, of = 4)
        game.gameInfo.barbarians.updateBarbarianTech()
        assertEquals(game.ruleset.technologies.getValue(tech).era(), game.gameInfo.getBarbarianCivilization().getEra().name)
    }
}
