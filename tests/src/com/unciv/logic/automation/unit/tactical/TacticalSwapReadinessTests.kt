package com.unciv.logic.automation.unit.tactical

import com.unciv.logic.automation.civilization.AutomationCache
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.PriorityQueue

/** Exercises the actual candidate generator on a real game, not a stand-alone readiness predicate. */
@RunWith(BaseTestRunner::class)
class TacticalSwapReadinessTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private lateinit var civ: Civilization
    private lateinit var enemy: Civilization

    @Before
    fun setUp() {
        game.makeHexagonalMap(8)
        civ = game.addCiv("Provides [100] [Horses]")
        enemy = game.addCiv()
        civ.diplomacyFunctions.makeCivilizationsMeet(enemy)
        civ.getDiplomacyManager(enemy)!!.declareWar()
        for (tile in game.tileMap.values) tile.setExplored(civ, true)
    }

    private fun context(units: List<MapUnit>): TacticalContext {
        civ.viewableTiles = game.tileMap.values.toSet()
        civ.ai.invalidateTurnCaches()
        val map = civ.ai.tactical.map
        return TacticalContext(civ, map, civ.ai.plotDanger, AutomationCache(), units, TacticalTargets.find(civ, map))
    }

    private class CandidateFixture(val world: SimWorld, val pos: SimPosition, val search: Any, val context: TacticalContext) {
        fun children(): List<SimPosition> {
            pos.children.clear()
            val open = PriorityQueue<SimPosition>(compareBy { it.id })
            val completed = arrayListOf<SimPosition>()
            val method = search.javaClass.getDeclaredMethod(
                "makeNextAssignments", SimPosition::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType, PriorityQueue::class.java, MutableList::class.java,
            )
            method.isAccessible = true
            method.invoke(search, pos, 100, 100, false, open, completed)
            return pos.children.toList()
        }

        fun swaps() = children().filter { child ->
            child.assignments.drop(pos.assignments.size).any { it.type == AssignmentType.MoveSwap }
        }
    }

    private fun fixture(withEnemy: Boolean = false, withVacancy: Boolean = false): CandidateFixture {
        val a = game.tileMap[0, 0]
        val b = game.tileMap[0, 1]
        val enemyTile = game.tileMap[0, -1]
        // Enclose the occupied tiles, except for the enemy or the chain vacancy in those scenarios.
        for (tile in (a.neighbors + b.neighbors).toSet()) {
            if (tile == a || tile == b || withEnemy && tile == enemyTile || withVacancy && tile == game.tileMap[0, 2]) continue
            tile.baseTerrain = "Mountain"
            tile.setTransients()
        }
        if (withEnemy) game.addCity(civ, a)
        val first = game.addUnit("Camel Archer", civ, a)
        val second = game.addUnit(if (withEnemy) "Great War Infantry" else "Camel Archer", civ, b)
        if (withEnemy) game.addUnit("Warrior", enemy, enemyTile)
        val units = listOf(first, second)
        val ctx = context(units)
        val world = SimWorld(ctx, a, units, AggressionLevel.Braveheart, targetDistanceRelevant = false, returnToStart = false, saveMovement = 0f)
        val scoring = SimScoring(world)
        val pos = SimPosition.root(world)
        pos.startUnits(scoring)
        val cls = Class.forName("com.unciv.logic.automation.unit.tactical.TacticalSimSearch\$Search")
        val constructor = cls.getDeclaredConstructor(SimWorld::class.java, SimScoring::class.java)
        constructor.isAccessible = true
        return CandidateFixture(world, pos, constructor.newInstance(world, scoring), ctx)
    }

    private inline fun withSwitch(value: Boolean, block: () -> Unit) {
        val constants = game.ruleset.modOptions.constants
        val old = constants.tacticalSwapReadinessLikeVp
        constants.tacticalSwapReadinessLikeVp = value
        try { block() } finally { constants.tacticalSwapReadinessLikeVp = old }
    }

    @Test
    fun `a nonlethal shot can precede a generated swap and real execution`() {
        val f = fixture(withEnemy = true)
        withSwitch(true) {
            val blocker = f.world.units.indexOfFirst { it.unit.getTile() == game.tileMap[0, 0] }
            val attacker = f.world.units[blocker].unit
            val selected = TacticalSimSearch.findBestUnitAssignments(f.context, f.world.units.map { it.unit }, game.tileMap[0, 0], AggressionLevel.Braveheart, targetDistanceRelevant = false)
            fun attacksBeforeSwap(result: SimResult): Boolean {
                val shotIndex = result.assignments.indexOfFirst { it.type == AssignmentType.RangeAttack && it.unit == blocker }
                val swapIndex = result.assignments.indexOfFirst { it.type == AssignmentType.MoveSwapReverse && it.unit == blocker }
                return shotIndex >= 0 && swapIndex > shotIndex
            }
            assertTrue("selected plan: ${selected.assignments}", attacksBeforeSwap(selected))
            withSwitch(false) {
                val oldPlan = TacticalSimSearch.findBestUnitAssignments(f.context, f.world.units.map { it.unit }, game.tileMap[0, 0], AggressionLevel.Braveheart, targetDistanceRelevant = false)
                assertFalse("legacy selected plan: ${oldPlan.assignments}", attacksBeforeSwap(oldPlan))
            }
            val victim = f.world.enemies.single().unit
            val target = victim.getTile()
            val other = f.world.units[1 - blocker].unit
            val otherFrom = other.getTile()
            val shot = SimScoring(f.world).scorePlotForRangedAttack(f.pos, f.pos.stats(blocker), f.world.plotOf(victim.getTile()), f.pos.damage)
            assertEquals(AssignmentType.RangeAttack, shot.type)
            assertTrue("attack retains movement", shot.remainingMoves > 0f)
            assertEquals(AddResult.Added, f.pos.addAssignment(shot))
            val afterShot = f.swaps()
            assertTrue("post-shot swaps for blocker $blocker: ${afterShot.map { it.assignments }}", afterShot.any { child -> child.assignments.last { it.type == AssignmentType.MoveSwapReverse }.unit == blocker })
            val swap = afterShot.first { child -> child.assignments.last { it.type == AssignmentType.MoveSwapReverse }.unit == blocker }
            withSwitch(false) { assertTrue("legacy rejects the non-initial blocker", f.swaps().isEmpty()) }
            assertTrue("generated swap has the designated blocker", swap.assignments.any { it.type == AssignmentType.MoveSwapReverse && it.unit == blocker })
            assertTrue("selected plan executes: ${selected.assignments}", TacticalSimulation.executeUnitAssignments(f.context, selected))
            assertEquals(1, attacker.attacksThisTurn)
            assertEquals(otherFrom, attacker.getTile())
            assertTrue("the melee unit follows the swap with a kill", selected.assignments.any { it.type == AssignmentType.MeleeKill })
            assertEquals(target, other.getTile())
        }
    }

    @Test
    fun `an automated blocker can still vacate in a chain`() {
        val f = fixture(withVacancy = true)
        val blocker = f.world.units.indexOfFirst { it.unit.getTile() == game.tileMap[0, 1] }
        f.world.units[blocker].unit.automated = true
        // The legacy swap gate must reject this blocker so the generator reaches its vacating alternative.
        f.pos.last[blocker] = AssignmentType.RangeAttack
        fun hasChain() = f.children().any { child ->
            val steps = child.assignments.drop(f.pos.assignments.size)
            steps.size >= 2 && steps[0].type == AssignmentType.Move && steps[0].unit == blocker &&
                f.world.plots[steps[0].to] == game.tileMap[0, 2] && steps[1].type == AssignmentType.Move &&
                f.world.plots[steps[1].to] == game.tileMap[0, 1]
        }
        withSwitch(false) { assertTrue("legacy chain", hasChain()) }
        withSwitch(true) { assertTrue("readiness does not affect chains", hasChain()) }
    }

    @Test
    fun `automation is checked on the blocker only`() {
        val f = fixture()
        withSwitch(false) {
            val swap = f.swaps().first()
            val blocker = swap.assignments.last { it.type == AssignmentType.MoveSwapReverse }.unit
            f.world.units[blocker].unit.automated = true
            assertTrue("legacy admits an automated blocker", f.swaps().isNotEmpty())
            withSwitch(true) { assertTrue("automated blocker rejected", f.swaps().isEmpty()) }
            f.world.units[blocker].unit.automated = false
            withSwitch(true) { assertTrue("nonautomated control", f.swaps().isNotEmpty()) }
        }
    }

    @Test
    fun `standing actions and move orders do not prevent swap readiness`() {
        val f = fixture()
        withSwitch(true) {
            val blocker = f.swaps().first().assignments.last { it.type == AssignmentType.MoveSwapReverse }.unit
            for (action in listOf("Fortify", "Sleep", "Guard", "moveTo 0,2")) {
                f.world.units[blocker].unit.action = action
                assertTrue(action, f.swaps().isNotEmpty())
                withSwitch(false) { assertTrue("legacy $action", f.swaps().isNotEmpty()) }
            }
        }
    }

    @Test
    fun `real movement and just swapped guards remain in effect`() {
        val f = fixture()
        withSwitch(true) {
            val blocker = f.swaps().first().assignments.last { it.type == AssignmentType.MoveSwapReverse }.unit
            val unit = f.world.units[blocker].unit
            val oldMoves = unit.currentMovement
            unit.currentMovement = 0f
            assertTrue(f.swaps().isEmpty())
            withSwitch(false) { assertTrue("legacy ignores real movement", f.swaps().isNotEmpty()) }
            unit.currentMovement = oldMoves
            val simulatedMoves = f.pos.moves[blocker]
            f.pos.moves[blocker] = 0f
            assertTrue("zero simulated movement", f.swaps().isEmpty())
            withSwitch(false) { assertTrue("legacy zero simulated movement", f.swaps().isEmpty()) }
            f.pos.moves[blocker] = simulatedMoves
            val plot = f.pos.plot[blocker]
            val previous = SimAssignment(AssignmentType.MoveSwap, blocker, plot, plot, f.pos.moves[blocker], f.world.units[blocker].strategy, 0)
            previous.setScore(0, 0, 0)
            assertEquals(AddResult.Added, f.pos.addAssignment(previous))
            assertTrue(f.swaps().isEmpty())
            withSwitch(false) { assertTrue(f.swaps().isEmpty()) }
        }
    }
}
