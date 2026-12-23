package com.unciv.logic.automation.unit

import com.unciv.logic.map.HexCoord
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.tile.ImprovementBuildingProblem
import com.unciv.logic.map.tile.TileNormalizer
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** CvPlot::canHaveImprovement (V:CvPlot.cpp:2913-2965); CvPlot::canBuild (V:CvPlot.cpp:3111-3172). */
@RunWith(GdxTestRunner::class)
class NoTwoAdjacentTests {
    private lateinit var game: TestGame
    private val village get() = game.ruleset.tileImprovements["Village"]!!
    private val farm get() = game.ruleset.tileImprovements["Farm"]!!
    private fun tile(x: Int, y: Int) = game.tileMap[HexCoord(x, y)]

    @Before
    fun setup() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(4)
        for (tile in game.tileMap.values) game.setTileTerrain(tile.position, "Grassland")
    }

    @Test
    fun `present VP improvements have the restriction, farms do not`() {
        for (name in listOf("Village", "Fort", "Citadel", "Oppidum", "Brazilwood Camp", "Chateau", "Feitoria"))
            assertTrue(name, game.ruleset.tileImprovements[name]!!.hasUnique(UniqueType.NoAdjacentSameImprovement))
        assertFalse(farm.hasUnique(UniqueType.NoAdjacentSameImprovement))
    }

    @Test
    fun `completed, pillaged and unfinished adjacent same improvements block placement, different ones do not`() {
        val civ = game.addCiv(isPlayer = true)
        game.addCity(civ, tile(0, 0))
        civ.tech.techsResearched.add("Guilds")
        val target = tile(1, 0)
        val neighbor = tile(1, -1)
        val context = GameContext(civ, tile = target)
        assertTrue(target.improvementFunctions.canBuildImprovement(village, context))
        neighbor.improvementFunctions.setImprovement("Farm")
        assertTrue(target.improvementFunctions.canBuildImprovement(village, context))
        neighbor.improvementFunctions.setImprovement("Village")
        assertFalse(target.improvementFunctions.canBuildImprovement(village, context))
        assertTrue(ImprovementBuildingProblem.AdjacentSameImprovement in target.improvementFunctions.getImprovementBuildingProblems(village, context).toList())
        neighbor.improvementIsPillaged = true
        assertFalse(target.improvementFunctions.canBuildImprovement(village, context))
        neighbor.improvementFunctions.setImprovement("Farm")
        neighbor.queueImprovement("Village", 5)
        assertFalse(target.improvementFunctions.canBuildImprovement(village, context))
        neighbor.stopWorkingOnImprovement()
        assertTrue(target.improvementFunctions.canBuildImprovement(village, context))
        civ.tech.techsResearched.add("Agriculture")
        assertTrue(target.improvementFunctions.canBuildImprovement(farm, context))
    }

    @Test
    fun `a copy queued behind a feature removal reserves its tile`() {
        val civ = game.addCiv(isPlayer = true)
        game.addCity(civ, tile(0, 0))
        civ.tech.techsResearched.add("Guilds")
        val target = tile(1, 0)
        val neighbor = tile(1, -1)
        val context = GameContext(civ, tile = target)
        neighbor.queueImprovement("Remove Forest", 4)
        neighbor.queueImprovement("Village", 5)
        assertEquals("Remove Forest", neighbor.improvementInProgress)
        assertFalse(target.improvementFunctions.canBuildImprovement(village, context))
        neighbor.stopWorkingOnImprovement()
        neighbor.queueImprovement("Remove Forest", 4)
        assertTrue(target.improvementFunctions.canBuildImprovement(village, context))
    }

    @Test
    fun `loaded adjacent improvements and their construction are preserved on normalization`() {
        val a = tile(1, 0)
        val b = tile(1, -1)
        a.improvementFunctions.setImprovement("Village")
        b.improvementFunctions.setImprovement("Village")
        b.queueImprovement("Fort", 4)
        TileNormalizer.normalizeToRuleset(a, game.ruleset)
        TileNormalizer.normalizeToRuleset(b, game.ruleset)
        assertEquals("Village", a.improvement)
        assertEquals("Village", b.improvement)
        assertEquals("Fort", b.improvementInProgress)
    }

    @Test
    fun `two workers do not plan adjacent copies of a restricted improvement`() {
        val civ = game.addCiv()
        val city = game.addCity(civ, tile(0, 0))
        civ.tech.techsResearched.addAll(listOf("Guilds", "Agriculture"))
        for (tile in game.tileMap.values) tile.setExplored(civ, true)
        val a = tile(1, 0)
        val b = tile(1, -1)
        for (owned in listOf(a, b, tile(-1, 0))) { game.addTileToCity(city, owned); owned.setOwningCity(city) }
        val workerA = game.addUnit("Worker", civ, a)
        val workerB = game.addUnit("Worker", civ, b)
        val separated = tile(-1, 0)
        val workerC = game.addUnit("Worker", civ, separated)
        val ai = BuilderTaskingAi(civ)
        fun directive(improvement: com.unciv.models.ruleset.tile.TileImprovement, target: com.unciv.logic.map.tile.Tile) =
            BuilderDirective(BuilderDirective.Type.BuildImprovement, Build(improvement), target, false, true, PlotBuildScore(1000))
        // a plain +2 Food improvement keeps a positive score when re-scored next to a planned copy, so only the restriction can drop it
        val ridge = game.createTileImprovement("Cannot be built adjacent to another of this improvement")
        ridge.terrainsCanBeBuiltOn = listOf("Grassland")
        ridge.food = 2f; ridge.turnsToBuild = 5
        val plain = game.createTileImprovement()
        plain.terrainsCanBeBuiltOn = listOf("Grassland")
        plain.food = 2f; plain.turnsToBuild = 5
        fun picks(improvement: com.unciv.models.ruleset.tile.TileImprovement, other: com.unciv.logic.map.tile.Tile, otherWorker: MapUnit) =
            BuilderAssignment(civ, ai, listOf(directive(improvement, a), directive(improvement, other))).assign(listOf(workerA, otherWorker)).size
        assertEquals("adjacent copies of a restricted improvement are not both planned", 1, picks(ridge, b, workerB))
        assertEquals("an improvement without the restriction is", 2, picks(plain, b, workerB))
        assertEquals("a restricted improvement two plots away is", 2, picks(ridge, separated, workerC))
    }
}
