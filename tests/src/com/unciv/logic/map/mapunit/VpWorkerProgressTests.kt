package com.unciv.logic.map.mapunit

import com.unciv.Constants
import com.unciv.json.json
import com.unciv.logic.automation.unit.AssignedBuilderDirective
import com.unciv.logic.automation.unit.Build
import com.unciv.logic.automation.unit.BuilderDirective
import com.unciv.logic.automation.unit.BuilderDirectives
import com.unciv.logic.automation.unit.BuilderTaskingAi
import com.unciv.logic.automation.unit.PlotBuildScore
import com.unciv.logic.automation.unit.PlannedRoutes
import com.unciv.logic.automation.unit.WorkerAutomation
import com.unciv.logic.map.mapunit.actions.UnitActionsFromUniques
import com.unciv.logic.map.tile.RoadStatus
import com.unciv.logic.map.tile.Tile
import com.unciv.testing.GdxTestRunner
import com.unciv.view.GameView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class VpWorkerProgressTests {
    private fun scene(on: Boolean = true, block: (VpPlagueFixture.World) -> Unit) {
        val game = VpPlagueFixture.game()
        game.setSpeed("Standard")
        VpPlagueFixture.withSwitch(game, on, VpPlagueFixture.pow) { block(VpPlagueFixture.World(game)) }
    }

    @Test
    fun `capture and liberation change only future work on an odd job`() = scene { world ->
        val game = world.game
        val worker = world.unit("Worker")
        val tile = worker.getTile()
        tile.queueImprovement("Farm", 3)
        assertFalse(tile.doWorkerTurn(worker)) // 300 - 100 = 200
        assertEquals(2, tile.getTurnsToImprovement(worker))
        VpPlague.applyPrisonersOfWar(worker, world.b, world.a.civID)
        game.gameInfo.turns++
        assertFalse(tile.doWorkerTurn(worker)) // 200 - 50 = 150
        assertEquals(3, tile.getTurnsToImprovement(worker))
        assertEquals(3, game.ruleset.tileImprovements["Farm"]!!.getTurnsToBuild(world.b, worker, tile))
        VpPlague.applyPrisonersOfWar(worker, world.b, world.b.civID)
        assertEquals(2, tile.getTurnsToImprovement(worker))
        game.gameInfo.turns++
        assertFalse(tile.doWorkerTurn(worker)) // 150 - 100 = 50
        assertEquals(1, tile.getTurnsToImprovement(worker))
        game.gameInfo.turns++
        assertTrue(tile.doWorkerTurn(worker))
        assertEquals("Farm", tile.improvement)
    }

    @Test
    fun `a different worker takes over saved fractional work`() = scene { world ->
        val game = world.game
        val first = world.unit("Worker")
        val second = world.unit("Worker")
        val tile = first.getTile()
        tile.queueImprovement("Farm", 2)
        first.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        assertFalse(tile.doWorkerTurn(first)) // 200 - 50 = 150
        first.removeFromTile()
        second.removeFromTile()
        second.putInTile(tile)
        game.gameInfo.turns++
        assertEquals(2, tile.getTurnsToImprovement(second))
        assertFalse(tile.doWorkerTurn(second)) // 150 - 100 = 50
        game.gameInfo.turns++
        assertTrue(tile.doWorkerTurn(second))
        assertEquals("Farm", tile.improvement)
    }

    @Test
    fun `newly queued work excludes the original workers penalty`() = scene { world ->
        val worker = world.unit("Worker")
        val tile = worker.getTile()
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        val farm = world.game.ruleset.tileImprovements["Farm"]!!
        // Standard/Ancient Farm: seven whole units, 50 work per action = 14 actions.
        assertEquals(14, farm.getTurnsToBuild(world.b, worker, tile))
        tile.startWorkingOnImprovement(farm, world.b, worker)
        assertEquals(7, tile.turnsToImprovement)
        assertEquals(14, tile.getTurnsToImprovement(worker))
        worker.promotions.removePromotion(VpPlagueFixture.pow)
        assertEquals(7, tile.getTurnsToImprovement(worker))
    }

    @Test
    fun `fast worker uses ceiling when enabled and legacy rounding when disabled`() = scene { world ->
        val worker = world.unit("Worker")
        val game = world.game
        val road = game.ruleset.tileImprovements["Road"]!!
        VpPlagueFixture.promotion(game, "Quick", "Can build [All] improvements at a [+25]% rate")
        worker.promotions.addPromotion("Quick", isFree = true)
        // Four baseline turns / 1.25 = 3.2: ceiling is 4, legacy nearest integer is 3.
        assertEquals(4, road.getTurnsToBuild(world.b, worker))
        VpPlagueFixture.withSwitch(game, on = false) { assertEquals(3, road.getTurnsToBuild(world.b, worker)) }
    }

    @Test
    fun `god mode preview and queue both finish in one action`() = scene { world ->
        val worker = world.unit("Worker")
        val tile = worker.getTile()
        val farm = world.game.ruleset.tileImprovements["Farm"]!!
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        world.game.gameInfo.gameParameters.godMode = true
        assertEquals(1, farm.getTurnsToBuild(world.b, worker, tile))
        tile.startWorkingOnImprovement(farm, world.b, worker)
        assertEquals(1, tile.getTurnsToImprovement(worker))
        assertTrue(tile.doWorkerTurn(worker))
    }

    @Test
    fun `archaeology feature work belongs to the job threshold`() = scene { world ->
        val worker = world.unit("Worker")
        val tile = worker.getTile()
        world.game.setTileTerrainAndFeatures(tile.position, "Grassland", "Forest")
        val dig = world.game.ruleset.tileImprovements["Archaeological Dig"]!!
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        // Standard/Ancient dig: 6 base + 4 forest = 10 units, 20 actions at 50 per action.
        tile.startWorkingOnImprovement(dig, world.b, worker)
        assertEquals(10, tile.turnsToImprovement)
        assertEquals(20, tile.getTurnsToImprovement(worker))
        world.game.setTileFeatures(tile.position, "Jungle")
        assertEquals(13, dig.getBaseWork(world.b, tile)) // 6 + 7
        world.game.setTileFeatures(tile.position, "Marsh")
        assertEquals(12, dig.getBaseWork(world.b, tile)) // 6 + 6
    }

    @Test
    fun `a normal worker and its replacement contribute only once per turn to the same job`() = scene { world ->
        // CvPlot::changeBuildProgress (V:CvPlot.cpp:12765-12779) blocks a second contribution to an existing build in the same game turn.
        val first = world.unit("Worker")
        val second = world.unit("Worker")
        val tile = first.getTile()
        tile.queueImprovement("Farm", 2)
        assertFalse(tile.doWorkerTurn(first))
        assertEquals(1, tile.getTurnsToImprovement(first))
        first.removeFromTile()
        second.removeFromTile()
        second.putInTile(tile)
        assertFalse("a replacement cannot add more to this job in the same turn", tile.doWorkerTurn(second))
        assertEquals(1, tile.getTurnsToImprovement(second))
        world.game.gameInfo.turns++
        assertTrue("the replacement finishes on the next turn", tile.doWorkerTurn(second))
        assertEquals("Farm", tile.improvement)
        second.removeFromTile()
        first.putInTile(tile)
        tile.queueImprovement("Road", 1)
        assertTrue("a newly started build may receive work in that same turn", tile.doWorkerTurn(first))
        assertEquals(RoadStatus.Road, tile.roadStatus)
    }

    @Test
    fun `same turn work remains blocked after clone and serialization`() = scene { world ->
        val worker = world.unit("Worker")
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        val tile = worker.getTile()
        tile.queueImprovement("Farm", 1)
        assertFalse(tile.doWorkerTurn(worker))
        assertEquals(1, tile.getTurnsToImprovement(worker))
        assertFalse(tile.doWorkerTurn(worker))
        assertEquals(1, tile.getTurnsToImprovement(worker))
        val copy = tile.clone(false)
        assertFalse(copy.canFinishImprovementThisTurn(worker))
        val loaded = json().fromJson(Tile::class.java, json().toJson(tile))
        loaded.tileMap = tile.tileMap
        loaded.ruleset = tile.ruleset
        loaded.setTerrainTransients()
        assertFalse(loaded.doWorkerTurn(worker))
        world.game.gameInfo.turns++
        assertTrue(loaded.doWorkerTurn(worker))
        assertEquals("Farm", loaded.improvement)
    }

    @Test
    fun `queued removal and following improvement keep separate progress`() = scene { world ->
        val game = world.game
        val worker = world.unit("Worker")
        val tile = worker.getTile()
        game.setTileTerrainAndFeatures(tile.position, "Grassland", "Forest")
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        tile.queueImprovement("Remove Forest", 1)
        tile.queueImprovement("Farm", 1)
        assertFalse(tile.doWorkerTurn(worker))
        game.gameInfo.turns++
        assertTrue(tile.doWorkerTurn(worker))
        assertFalse(tile.terrainFeatures.contains("Forest"))
        assertEquals("Farm", tile.improvementInProgress)
        assertEquals(2, tile.getTurnsToImprovement(worker))
        game.gameInfo.turns++
        assertFalse(tile.doWorkerTurn(worker))
        game.gameInfo.turns++
        assertTrue(tile.doWorkerTurn(worker))
        assertEquals("Farm", tile.improvement)
    }

    @Test
    fun `safe road completion uses current rate and does not spend a partial action`() = scene { world ->
        val worker = world.unit("Worker", world.a)
        val tile = worker.getTile()
        tile.queueImprovement("Road", 1)
        world.a.assignedBuilderDirectives[worker.id] = AssignedBuilderDirective(tile.position, "Road")
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        WorkerAutomation.finishBuildIfSafe(worker)
        assertEquals(RoadStatus.None, tile.roadStatus)
        assertEquals(2, tile.getTurnsToImprovement(worker))
        assertFalse(tile.doWorkerTurn(worker))
        assertEquals(1, tile.getTurnsToImprovement(worker))
        world.game.gameInfo.turns++
        WorkerAutomation.finishBuildIfSafe(worker)
        assertEquals(RoadStatus.Road, tile.roadStatus)
        assertTrue(worker.hasMovement())
    }

    @Test
    fun `rate combines additive bonuses and reciprocal duration before rounding`() = scene { world ->
        val worker = world.unit("Worker")
        val game = world.game
        VpPlagueFixture.promotion(game, "Quick", "Can build [All] improvements at a [+25]% rate")
        VpPlagueFixture.promotion(game, "Slow farms", "[+50]% construction time for [Farm] improvements")
        worker.promotions.addPromotion("Quick", isFree = true)
        worker.promotions.addPromotion("Slow farms", isFree = true)
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        val farm = game.ruleset.tileImprovements["Farm"]!!
        val road = game.ruleset.tileImprovements["Road"]!!
        // (100 + 25 - 50) / 1.5 = 50; roads do not match the farm duration.
        assertEquals(50, farm.getWorkerRate(world.b, worker))
        assertEquals(75, road.getWorkerRate(world.b, worker))
        worker.getTile().queueImprovement("Farm", 3)
        assertEquals(6, BuilderDirectives.turnsToBuild(world.b, worker, worker.getTile(), farm))
    }

    @Test
    fun `AI handicap is multiplicative and reciprocal duration rounds to a hundredth`() = scene { world ->
        val game = world.game
        val level = com.unciv.models.ruleset.nation.Difficulty().apply {
            name = "Worker rate test"
            aiWorkRateModifier = 0.2f
        }
        game.ruleset.difficulties[level.name] = level
        game.setDifficulty(level.name)
        val worker = world.unit("Worker", world.a)
        VpPlagueFixture.promotion(game, "Farm delay", "[+40]% construction time for [Farm] improvements")
        worker.promotions.addPromotion("Farm delay", isFree = true)
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        val farm = game.ruleset.tileImprovements["Farm"]!!
        // (100 - 50) * 1.2 / 1.4 = 42.857...; round to 43 hundredths per action.
        assertEquals(43, farm.getWorkerRate(world.a, worker))
        worker.getTile().queueImprovement("Farm", 1)
        assertEquals(3, worker.getTile().getTurnsToImprovement(worker))
    }

    @Test
    fun `zero duration completes on the next action without ignoring zero rate`() = scene { world ->
        val worker = world.unit("Worker")
        val game = world.game
        VpPlagueFixture.promotion(game, "Instant duration", "[-100]% construction time for [Farm] improvements")
        VpPlagueFixture.promotion(game, "Stopped", "Can build [All] improvements at a [-100]% rate")
        worker.promotions.addPromotion("Instant duration", isFree = true)
        val farm = game.ruleset.tileImprovements["Farm"]!!
        assertEquals(Int.MAX_VALUE, farm.getWorkerRate(world.b, worker))
        worker.promotions.addPromotion("Stopped", isFree = true)
        assertEquals(0, farm.getWorkerRate(world.b, worker))
        worker.promotions.removePromotion("Stopped")
        worker.getTile().queueImprovement("Farm", 7)
        assertTrue(worker.getTile().doWorkerTurn(worker))
    }

    @Test
    fun `tile display estimates only a present own worker`() = scene { world ->
        val worker = world.unit("Worker")
        val tile = worker.getTile()
        tile.queueImprovement("Farm", 2)
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        val ownView = GameView(world.game.gameInfo, world.b).tileMapView.getTile(tile)
        val foreignView = GameView(world.game.gameInfo, world.a).tileMapView.getTile(tile)
        assertEquals(4, ownView.getImprovementTurnsForDisplay())
        assertEquals(0, foreignView.getImprovementTurnsForDisplay())
        worker.removeFromTile()
        assertEquals(0, ownView.getImprovementTurnsForDisplay())
    }

    @Test
    fun `zero rate neither works nor offers a finite estimate`() = scene { world ->
        val worker = world.unit("Worker")
        VpPlagueFixture.promotion(world.game, "Stopped", "Can build [All] improvements at a [-100]% rate")
        worker.promotions.addPromotion("Stopped", isFree = true)
        val tile = worker.getTile()
        val farm = world.game.ruleset.tileImprovements["Farm"]!!
        assertEquals(Int.MAX_VALUE, farm.getTurnsToBuild(world.b, worker, tile))
        tile.queueImprovement("Farm", 1)
        assertEquals(Int.MAX_VALUE, tile.getTurnsToImprovement(worker))
        assertEquals(0, GameView(world.game.gameInfo, world.b).tileMapView.getTile(tile).getImprovementTurnsForDisplay())
        val directive = BuilderDirective(BuilderDirective.Type.BuildImprovement, Build(farm), tile, false, true, PlotBuildScore(100))
        assertEquals(Int.MIN_VALUE, BuilderDirectives.directiveWeight(directive, Int.MAX_VALUE, 0))
        assertFalse(tile.canFinishImprovementThisTurn(worker))
        assertFalse(tile.doWorkerTurn(worker))
        assertEquals(1, tile.turnsToImprovement)
        worker.promotions.removePromotion("Stopped")
        assertTrue("zero work must not consume this turn", tile.doWorkerTurn(worker))
    }

    @Test
    fun `repair action uses unmodified work and current worker rate`() = scene { world ->
        val worker = world.unit("Worker")
        val tile = worker.getTile()
        tile.setImprovement("Farm", world.b, worker)
        tile.setPillaged()
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        // Standard/Ancient: repair is 3 work units, less than the farm's 7; 50 work per turn takes 6.
        val tasking = BuilderTaskingAi(world.b)
        val repair = Build(world.game.ruleset.tileImprovements[Constants.repair]!!)
        assertEquals(6, tasking.turnsLeft(worker, tile, repair))
        VpPlagueFixture.promotion(world.game, "Stopped repair", "Can build [All] improvements at a [-100]% rate")
        worker.promotions.addPromotion("Stopped repair", isFree = true)
        assertEquals(Int.MAX_VALUE, tasking.turnsLeft(worker, tile, repair))
        worker.promotions.removePromotion("Stopped repair")
        val action = UnitActionsFromUniques.getRepairAction(worker)!!
        action.action!!.invoke()
        assertEquals(6, tasking.turnsLeft(worker, tile, repair))
        assertEquals(6, tile.getTurnsToImprovement(worker))
        repeat(5) {
            assertFalse(tile.doWorkerTurn(worker))
            world.game.gameInfo.turns++
        }
        assertTrue(tile.doWorkerTurn(worker))
        assertFalse(tile.improvementIsPillaged)
    }

    @Test
    fun `planned route estimates cap repair at road work`() = scene { world ->
        val game = world.game
        for (plot in game.tileMap.values) {
            game.setTileTerrain(plot.position, "Grassland")
            plot.setExplored(world.a, true)
        }
        world.a.tech.techsResearched.add("The Wheel")
        game.addCity(world.a, game.getTile(0, 0), initialPopulation = 10)
        game.addCity(world.a, game.getTile(4, 0), initialPopulation = 10)
        world.a.cache.citiesConnectedToCapitalToMediums = emptyMap()
        val repair = com.unciv.models.ruleset.tile.TileImprovement().apply { name = Constants.repair; turnsToBuild = 7 }
        game.ruleset.tileImprovements[Constants.repair] = repair
        val plot = game.getTile(1, 0)
        plot.roadStatus = RoadStatus.Road
        plot.roadIsPillaged = true
        val worker = world.unit("Worker", world.a)
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        // Three route tiles at 4 work each, including repair capped at 4 instead of 7: 12 / 0.5 = 24.
        assertEquals(24, PlannedRoutes(world.a).totalRouteBuildTime(worker, game.getTile(2, 0)))
        VpPlagueFixture.promotion(game, "Stopped route", "Can build [All] improvements at a [-100]% rate")
        worker.promotions.removePromotion(VpPlagueFixture.pow)
        worker.promotions.addPromotion("Stopped route", isFree = true)
        assertEquals(Int.MAX_VALUE, PlannedRoutes(world.a).totalRouteBuildTime(worker, game.getTile(2, 0)))
        game.getTile(2, 0).roadStatus = RoadStatus.Road
        game.getTile(3, 0).roadStatus = RoadStatus.Road
        assertEquals(Int.MAX_VALUE, PlannedRoutes(world.a).totalRouteBuildTime(worker, game.getTile(1, 0)))
    }

    @Test
    fun `instant construction remains direct even with prisoners of war`() = scene { world ->
        val game = world.game
        val worker = world.unit("Worker")
        val tile = worker.getTile()
        game.setTileTerrain(tile.position, "Grassland")
        val improvement = game.createTileImprovement("Can be built outside your borders").apply {
            terrainsCanBeBuiltOn = listOf("Grassland")
            turnsToBuild = 0
        }
        VpPlagueFixture.promotion(game, "Instant", "Can instantly construct a [${improvement.name}] improvement")
        worker.promotions.addPromotion("Instant", isFree = true)
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        assertTrue(worker.hasUnique(com.unciv.models.ruleset.unique.UniqueType.ConstructImprovementInstantly))
        val action = UnitActionsFromUniques.getImprovementConstructionActionsFromGeneralUnique(worker, tile)
            .first { it.title.contains("Create [${improvement.name}]") }
        action.action!!.invoke()
        assertEquals(improvement.name, tile.improvement)
        assertNull(tile.improvementInProgress)
    }

    @Test
    fun `switch off keeps legacy countdown and permits repeated calls`() = scene(on = false) { world ->
        val worker = world.unit("Worker")
        worker.promotions.addPromotion(VpPlagueFixture.pow, isFree = true)
        val tile = worker.getTile()
        tile.queueImprovement("Farm", 2)
        assertEquals(2, tile.getTurnsToImprovement(worker))
        assertFalse(tile.doWorkerTurn(worker))
        assertTrue(tile.doWorkerTurn(worker))
        assertEquals("Farm", tile.improvement)
    }
}
