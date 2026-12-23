package com.unciv.models.ruleset

import com.unciv.logic.civilization.Civilization
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.UniqueTriggerActivation
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.UnitNameGroup
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The names of the Great People come in the order of CvUnit::init (V:CvUnit.cpp:620-680): the names of the era of the player and the eras before it,
 * if there are none those of the next era, else any name; the era of a name is `Unit_UniqueNames.EraType`.
 */
@RunWith(GdxTestRunner::class)
class UnitNameErasTests {
    private lateinit var game: TestGame
    private val ruleset get() = game.ruleset

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
    }

    private fun group(vararg names: Pair<String, String?>) = UnitNameGroup().apply {
        unitNames.addAll(names.map { it.first })
        for ((name, era) in names) if (era != null) unitNameEras[name] = era
    }

    private fun choices(groups: List<UnitNameGroup>, eraNumber: Int) =
        UnitNameGroup.namesToChooseFrom(groups.flatMap { g -> g.unitNames.map { it to g } }, ruleset, eraNumber).map { it.first }

    @Test
    fun `a unit takes the names of its era and the eras before it`() {
        val names = group("a" to "Ancient era", "b" to "Classical era", "c" to "Medieval era", "d" to null)
        assertEquals(listOf("a", "b"), choices(listOf(names), ruleset.eras["Classical era"]!!.eraNumber))
        assertEquals(listOf("a"), choices(listOf(names), ruleset.eras["Ancient era"]!!.eraNumber))
    }

    @Test
    fun `without a name of its eras the unit takes one of the next era, and no other`() {
        val names = group("b" to "Classical era", "c" to "Medieval era", "d" to null)
        assertEquals(listOf("b"), choices(listOf(names), ruleset.eras["Ancient era"]!!.eraNumber))
    }

    @Test
    fun `with no name of the next era either, any name will do, those without an era too`() {
        val names = group("c" to "Medieval era", "d" to null)
        assertEquals(listOf("c", "d"), choices(listOf(names), ruleset.eras["Ancient era"]!!.eraNumber))
        // a name of an era that is not in the ruleset has no era: it is not one of the early names (the unit is in the classical era), the next era is
        assertEquals(listOf("m"), choices(listOf(group("x" to "Bronze era", "m" to "Medieval era")), ruleset.eras["Classical era"]!!.eraNumber))
        assertEquals(listOf("x"), choices(listOf(group("x" to "Bronze era")), 3))
    }

    @Test
    fun `groups without eras offer all their names, and the eras of each group are its own`() {
        val plain = group("p" to null, "q" to null)
        assertEquals(listOf("p", "q"), choices(listOf(plain), 5))
        val one = group("a" to "Ancient era", "e" to "Renaissance era")
        val two = group("a2" to "Medieval era", "f" to null)
        assertEquals(listOf("a", "a2"), choices(listOf(one, two), ruleset.eras["Medieval era"]!!.eraNumber))
    }

    /** The era of the name each draw of a Great Artist gives, [civ] being in its era and having no name taken before */
    private fun drawsOfArtists(civ: Civilization, count: Int): List<String?> {
        val artists = ruleset.unitNameGroups["Artist"]!!
        game.gameInfo.unitNamesTaken.clear()
        val tiles = game.tileMap.values.filter { it.isLand }.take(count)
        return tiles.map { tile ->
            val unit = game.addUnit("Great Artist", civ, tile)
            val naming = unit.baseUnit.uniqueObjects.single { it.type == UniqueType.OneTimeUnitGetsName }
            assertTrue(UniqueTriggerActivation.triggerUnique(naming, unit))
            artists.unitNameEras[unit.instanceName!!]
        }
    }

    @Test
    fun `great artists of an ancient civilization are named of the ancient and classical eras first`() {
        // Unit_UniqueNames of UNIT_ARTIST: 9 names of ERA_ANCIENT and 5 of ERA_CLASSICAL (Lawrence Alma-Tadema is not among them)
        val civ = game.addCiv(isPlayer = true)
        assertEquals(0, civ.getEraNumber())
        val eras = drawsOfArtists(civ, 15)
        assertEquals(List(9) { "Ancient era" }, eras.take(9))
        assertEquals(List(5) { "Classical era" }, eras.drop(9).take(5))
        assertTrue(eras[14] != "Ancient era" && eras[14] != "Classical era")
    }

    @Test
    fun `great artists of a medieval civilization have the names up to the medieval era, then those of the renaissance`() {
        // 9 ancient, 5 classical and 9 medieval names of UNIT_ARTIST, then the next era has 46
        val civ = game.addCiv(isPlayer = true)
        civ.tech.addTechnology(ruleset.technologies.values.first { it.era() == "Medieval era" }.name)
        assertEquals(2, civ.getEraNumber())
        val eras = drawsOfArtists(civ, 24)
        assertTrue(eras.take(23).all { it == "Ancient era" || it == "Classical era" || it == "Medieval era" })
        assertEquals(9, eras.take(23).count { it == "Medieval era" })
        assertEquals("Renaissance era", eras[23])
    }

    @Test
    fun `the eras of the names are in the files of Brave New World and not in those of Gods and Kings`() {
        assertEquals("Ancient era", ruleset.unitNameGroups["Artist"]!!.unitNameEras["Kalhu"])
        assertEquals("Atomic era", ruleset.unitNameGroups["Musician"]!!.unitNameEras["Ben E. King"])
        assertTrue(ruleset.unitNameGroups["Khan"]!!.unitNameEras.isEmpty())
        val gk = RulesetCache[BaseRuleset.Civ_V_GnK.fullName]!!
        assertTrue(gk.unitNameGroups.values.all { it.unitNameEras.isEmpty() })
    }

    @Test
    fun `a name given an era that does not exist, or that is not its own, is an error`() {
        val broken = group("Known" to "Bronze era", "Other" to null)
        broken.name = "Broken"
        broken.unitNameEras["Stranger"] = "Ancient era"
        ruleset.unitNameGroups["Broken"] = broken
        val errors = ruleset.getErrorList().map { it.text }.filter { "Broken" in it }
        assertTrue(errors.toString(), errors.any { "Known born in Bronze era" in it })
        assertTrue(errors.toString(), errors.any { "gives an era to Stranger" in it })
        assertEquals(2, errors.size)
    }
}
