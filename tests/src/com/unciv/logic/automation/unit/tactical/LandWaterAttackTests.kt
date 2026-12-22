package com.unciv.logic.automation.unit.tactical

import com.unciv.logic.automation.civilization.AutomationCache
import com.unciv.logic.battle.AttackableTile
import com.unciv.logic.battle.Battle
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.logic.battle.TargetHelper
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class LandWaterAttackTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private val land get() = game.tileMap[0, 0]
    private val coast get() = game.tileMap[0, 1]
    private lateinit var us: com.unciv.logic.civilization.Civilization
    private lateinit var enemy: com.unciv.logic.civilization.Civilization

    @Before
    fun setup() {
        game.makeHexagonalMap(4)
        game.setTileTerrain(coast.position, "Coast")
        us = game.addCiv()
        enemy = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(enemy)
        us.getDiplomacyManager(enemy)!!.declareWar()
        us.tech.addTechnology("Fishing")
        enemy.tech.addTechnology("Fishing")
        us.viewableTiles = game.tileMap.values.toSet()
    }

    /** A land tile two tiles from [land] that touches neither it nor the coast tile (no zone of control while disembarking) */
    private fun twoAwayFromLand() = game.tileMap.values.first {
        !it.isWater && it.aerialDistanceTo(land) == 2 && it.aerialDistanceTo(coast) >= 2
    }

    @Test
    fun `embarkation does not permit horseman to attack military on water`() {
        val attacker = game.addUnit("Horseman", us, land)
        val defender = game.addUnit("Warrior", enemy, coast)
        assertFalse(TargetHelper.containsAttackableEnemy(coast, MapUnitCombatant(attacker)))
        assertTrue(TacticalAttacks.attackOptions(attacker, coast, true).isEmpty())
        Battle.attackOrNuke(MapUnitCombatant(attacker), AttackableTile(land, coast, 0f, MapUnitCombatant(defender)))
        assertEquals(100, defender.health)
        assertEquals(0, attacker.attacksThisTurn)
        assertEquals(land, attacker.currentTile)
    }

    @Test
    fun `ships and civilian boats are not land melee targets`() {
        val attacker = game.addUnit("Horseman", us, land)
        game.addUnit("Trireme", enemy, coast).destroy()
        val boat = game.addUnit("Work Boats", enemy, coast)
        assertTrue(TacticalAttacks.attackOptions(attacker, coast, true).isEmpty())
        boat.destroy()
        game.addUnit("Trireme", enemy, coast)
        assertTrue(TacticalAttacks.attackOptions(attacker, coast, true).isEmpty())
    }

    @Test
    fun `a barbarian horseman cannot attack an embarked unit either, with or without embarkation`() {
        val barbarians = game.addBarbarianCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(barbarians)
        barbarians.getDiplomacyManager(us)!!.declareWar()
        barbarians.tech.addTechnology("Fishing")
        val horseman = game.addUnit("Horseman", barbarians, land)
        game.addUnit("Archer", us, coast) // embarked: our civ has Fishing
        barbarians.viewableTiles = game.tileMap.values.toSet()
        assertTrue(TacticalAttacks.attackOptions(horseman, coast, true).isEmpty())
        assertTrue(TacticalAttacks.attackOptions(horseman, coast, false).isEmpty())
    }

    @Test
    fun `an attack ordered through the movement step is refused before the unit moves`() {
        val start = land.neighbors.first { it != coast && !it.isWater }
        val attacker = game.addUnit("Horseman", us, start)
        val defender = game.addUnit("Warrior", enemy, coast)
        val order = AttackableTile(land, coast, 1f, MapUnitCombatant(defender))
        assertFalse(Battle.movePreparingAttack(MapUnitCombatant(attacker), order))
        assertEquals(start, attacker.currentTile)
    }

    @Test
    fun `embarkation still allows movement to empty water`() {
        val attacker = game.addUnit("Horseman", us, land)
        assertTrue(attacker.movement.canMoveTo(coast))
        attacker.movement.moveToTile(coast)
        assertTrue(attacker.isEmbarked())
    }

    @Test
    fun `water walkers and embarked attack unique retain their abilities`() {
        val walker = game.addDefaultMeleeUnitWithUniques(us, land, "May travel on Water tiles without embarking")
        game.addUnit("Trireme", enemy, coast)
        assertTrue(TargetHelper.containsAttackableEnemy(coast, MapUnitCombatant(walker)))
        walker.destroy()
        val otherCoast = game.setTileTerrain(game.tileMap[1, 0].position, "Coast")
        val amphibian = game.addDefaultMeleeUnitWithUniques(us, otherCoast, "May attack when embarked")
        us.viewableTiles = game.tileMap.values.toSet()
        assertTrue(TargetHelper.containsAttackableEnemy(coast, MapUnitCombatant(amphibian)))
        // the same kind of unit on land is not embarked and has no native-domain claim on the water
        val onLand = game.addDefaultMeleeUnitWithUniques(us, land, "May attack when embarked")
        us.viewableTiles = game.tileMap.values.toSet()
        assertTrue(TacticalAttacks.attackOptions(onLand, coast, true).isEmpty())
    }

    @Test
    fun `naval melee can attack water targets`() {
        val otherCoast = game.setTileTerrain(game.tileMap[1, 0].position, "Coast")
        val attacker = game.addUnit("Trireme", us, otherCoast)
        game.addUnit("Trireme", enemy, coast)
        assertTrue(TargetHelper.containsAttackableEnemy(coast, MapUnitCombatant(attacker)))
    }

    @Test
    fun `attack options use the tile the unit would attack from`() {
        // a second water tile next to both the land tile and the target: the unit can embark there and then attack
        val otherCoast = land.neighbors.first { it != coast && it in coast.neighbors }
        game.setTileTerrain(otherCoast.position, "Coast")
        val attacker = game.addDefaultMeleeUnitWithUniques(us, land, "May attack when embarked", "[1] Movement point cost to embark")
        game.addUnit("Trireme", enemy, coast)
        us.viewableTiles = game.tileMap.values.toSet()
        val options = TacticalAttacks.attackOptions(attacker, coast, false)
        assertFalse("from the land tile the unit is not embarked", options.any { it.tileToAttackFrom == land })
        assertTrue("after embarking it may attack", options.any { it.tileToAttackFrom == otherCoast })
    }

    @Test
    fun `the tactical simulation does not plan a horseman's attack on an embarked unit`() {
        val horseman = game.addUnit("Horseman", us, land)
        val skirmisher = game.addUnit("Archer", enemy, coast)
        skirmisher.health = 10 // a sure kill, if it were allowed
        us.viewableTiles = game.tileMap.values.toSet()
        us.ai.invalidateTurnCaches()
        val map = us.ai.tactical.map
        val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), listOf(horseman), TacticalTargets.find(us, map))
        TacticalSimulation.findAndExecuteBestUnitAssignments(ctx, listOf(horseman), coast, AggressionLevel.Medium)
        assertEquals(0, horseman.attacksThisTurn)
        assertEquals(10, skirmisher.health)
        assertEquals(land, horseman.currentTile)
    }

    @Test
    fun `a ranged unit that would embark first cannot shoot from the water tile`() {
        val attacker = game.addDefaultRangedUnitWithUniques(us, land, "[1] Movement point cost to embark")
        val target = twoAwayFromLand()
        game.addUnit("Warrior", enemy, target)
        us.viewableTiles = game.tileMap.values.toSet()
        val options = TacticalAttacks.attackOptions(attacker, target, false)
        assertTrue("it can shoot from land", options.any { it.tileToAttackFrom == land })
        assertTrue("never from an embarked tile", options.none { it.tileToAttackFrom.isWater })
    }

    @Test
    fun `an embarked ranged unit that disembarks first can shoot from the land tile`() {
        val archer = game.addDefaultRangedUnitWithUniques(us, coast, "[1] Movement point cost to disembark")
        val target = twoAwayFromLand()
        game.addUnit("Warrior", enemy, target)
        us.viewableTiles = game.tileMap.values.toSet()
        assertTrue(archer.isEmbarked())
        assertTrue(TacticalAttacks.attackOptions(archer, target, false).any { it.tileToAttackFrom == land })
    }

    @Test
    fun `an embarked unit with the embarked-attack unique cannot attack a ship from the land tile it disembarks onto`() {
        // W1 touches the land tile but not the ship; the land tile touches the ship
        val embarkedAt = land.neighbors.first { it != coast && it !in coast.neighbors }
        game.setTileTerrain(embarkedAt.position, "Coast")
        val attacker = game.addDefaultMeleeUnitWithUniques(us, embarkedAt, "May attack when embarked", "[1] Movement point cost to disembark")
        game.addUnit("Trireme", enemy, coast)
        us.viewableTiles = game.tileMap.values.toSet()
        assertTrue(attacker.isEmbarked())
        assertTrue(TacticalAttacks.attackOptions(attacker, coast, false).none { it.tileToAttackFrom == land })
    }

    @Test
    fun `land ranged fire against ships remains legal`() {
        val attacker = game.addUnit("Archer", us, land)
        game.addUnit("Trireme", enemy, coast)
        assertTrue(TargetHelper.containsAttackableEnemy(coast, MapUnitCombatant(attacker)))
    }

    @Test
    fun `embarked melee landing remains legal`() {
        val attacker = game.addUnit("Horseman", us, coast)
        game.addUnit("Warrior", enemy, land)
        assertTrue(TargetHelper.containsAttackableEnemy(land, MapUnitCombatant(attacker)))
    }
}
