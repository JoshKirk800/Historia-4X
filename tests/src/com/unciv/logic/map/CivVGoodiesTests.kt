package com.unciv.logic.map

import com.unciv.logic.GameInfo
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapgenerator.MapGenerator
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.metadata.GameParameters
import com.unciv.models.ruleset.RulesetCache
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import com.unciv.logic.map.tile.Tile
import com.unciv.ui.screens.mapeditorscreen.MapGeneratorSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** AddGoodies: one ruin per 40 land tiles on each landmass, 3 apart, more than 3 from a start, never on a resource */
@RunWith(GdxTestRunner::class)
class CivVGoodiesTests {
    private fun controlledRuinMap(): TestGame {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeRectangularMap(newHeight = 11, newWidth = 11, baseTerrain = "Mountain")
        for (tile in game.tileMap.values) game.setTileTerrainAndFeatures(tile.position, "Mountain")
        for (tile in game.tileMap.values) tile.setContinent(0)
        game.tileMap.continentSizes[0] = 40
        game.tileMap.mapParameters.seed = 73L
        return game
    }

    private fun makeCandidates(game: TestGame, vararg tiles: Tile) {
        for (tile in tiles) game.setTileTerrainAndFeatures(tile.position, "Plains")
    }

    private fun spread(game: TestGame) = MapGenerator(game.ruleset).generateSingleStep(game.tileMap, MapGeneratorSteps.AncientRuins)

    @Test
    fun `ruin placement reaches its target but never exceeds it`() {
        val game = controlledRuinMap()
        val map = game.tileMap
        val candidates = mutableListOf<Tile>()
        for (tile in map.values) if (candidates.all { it.aerialDistanceTo(tile) >= 3 }) candidates.add(tile)
        makeCandidates(game, *candidates.toTypedArray())
        spread(game)
        assertEquals(2, candidates.count { it.improvement == "Ancient ruins" })
    }

    @Test
    fun `ruin placement stops short when candidates are too close or occupied`() {
        for (distance in 2..3) {
            val game = controlledRuinMap()
            val first = game.tileMap[5, 5]
            val second = first.getTilesAtDistance(distance).first()
            makeCandidates(game, first, second)
            spread(game)
            assertEquals("distance $distance", if (distance == 2) 1 else 2,
                listOf(first, second).count { it.improvement == "Ancient ruins" })
        }
        val game = controlledRuinMap()
        val resource = game.tileMap[1, 1]
        val improvement = game.tileMap.values.first { it.aerialDistanceTo(resource) >= 4 }
        makeCandidates(game, resource, improvement)
        resource.setTileResource(game.ruleset.tileResources["Wheat"]!!, majorDeposit = true)
        improvement.setImprovementBasic("Farm")
        val constants = game.ruleset.modOptions.constants
        val before = constants.improvementsOnResourcesLikeCivV
        constants.improvementsOnResourcesLikeCivV = false
        try {
            spread(game)
            assertEquals("Wheat", resource.resource)
            assertEquals(null, resource.improvement)
            assertEquals("Farm", improvement.improvement)
        } finally {
            constants.improvementsOnResourcesLikeCivV = before
        }
    }

    @Test
    fun `ruins exclude distance three from starts but allow distance four`() {
        val game = controlledRuinMap()
        val start = game.tileMap[5, 5]
        val near = start.getTilesAtDistance(3).first()
        val far = start.getTilesAtDistance(4).first()
        makeCandidates(game, near, far)
        game.tileMap.addStartingLocation(game.ruleset.nations.values.first { it.isMajorCiv }.name, start)
        spread(game)
        assertEquals(null, near.improvement)
        assertEquals("Ancient ruins", far.improvement)
    }

    @Test
    fun `ruins follow the size of each landmass and keep their distances`() {
        RulesetCache.loadRulesets(noMods = true)
        val ruleset = RulesetCache[BaseRuleset.Civ_V_BNW.fullName]!!
        for (seed in 91L..93L) {
            val gameInfo = GameInfo().apply { gameId = "00000000-0000-0000-0000-000000000000" }
            gameInfo.ruleset = ruleset
            for (n in ruleset.nations.values.filter { it.isMajorCiv }.take(12) + ruleset.nations.values.filter { it.isCityState }.take(24)) {
                val civ = Civilization(n); civ.gameInfo = gameInfo; gameInfo.civilizations.add(civ)
            }
            val params = MapParameters().apply {
                this.seed = seed; type = MapType.continentsLikeCivV; mapSize = MapSize(128, 80); worldWrap = true; shape = MapShape.rectangular
            }
            val map = MapGenerator(ruleset).generateMap(params, GameParameters(), gameInfo)
            val ruins = map.values.filter { it.improvement == "Ancient ruins" }
            val starts = map.startingLocationsByNation.values.flatten()
            assertTrue(ruins.isNotEmpty())
            for (r in ruins) {
                assertTrue("seed $seed: ruin on a resource", r.resource == null)
                assertTrue("seed $seed: ruin near a start", starts.none { it.aerialDistanceTo(r) <= 3 })
                assertTrue("seed $seed: ruins close together", ruins.none { it != r && it.aerialDistanceTo(r) < 3 })
            }
            val largeContinents = map.continentSizes.filter { it.value >= 40 }
            assertEquals("seed $seed: large continents", if (seed == 91L) 5 else 4, largeContinents.size)
            for ((continent, size) in largeContinents) {
                val count = ruins.count { it.getContinent() == continent }
                val expected = MapGenerator.ruinsWanted(size, 40)
                // A landmass can be short of tiles that keep the distances, never over the number
                assertTrue("seed $seed continent $continent of $size has $count ruins, wanted $expected", count in (expected - 1)..expected)
            }
        }
    }
}
