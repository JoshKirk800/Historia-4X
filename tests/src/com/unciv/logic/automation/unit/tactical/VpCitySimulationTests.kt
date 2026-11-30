package com.unciv.logic.automation.unit.tactical

import com.unciv.logic.automation.civilization.AutomationCache
import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.CityCombatant
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** VP CvUnit::getMeleeCombatDamageCity: the simulated garrison absorbs damage until destroyed. */
@RunWith(BaseTestRunner::class)
class VpCitySimulationTests {
    @Test fun meleeProjectionUsesHypotheticalHealthForOverkill() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(4)
        val us = game.addCiv()
        val them = game.addCiv()
        game.ruleset.modOptions.constants.combatHealthStrengthLikeVp = true
        val attacker = game.addUnit("Warrior", us, game.getTile(0, 0))
        val defender = game.addUnit("Warrior", them, game.getTile(0, 1))
        val attack = SimCombatant(attacker, attacker.getTile(), 100)
        val defense = SimCombatant(defender, defender.getTile(), 1)
        val dealt = BattleDamage.calculateDamageToDefender(attack, defense, attacker.getTile(), 0.5f, ignoreFlanking = false)
        val taken = BattleDamage.calculateDamageToAttacker(attack, defense, attacker.getTile(), 0.5f, ignoreFlanking = false)
        val expected = BattleDamage.resolveMeleeDeaths(attack, defense, dealt, taken)
        assertEquals(expected, SimWorld.damageOnUnit(attacker, attacker.getTile(), 100, defender, defender.getTile(), 1, false))
        assertTrue(expected.second < taken)
    }

    @Test fun garrisonKillLeavesCityInThePlan() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        val constants = game.ruleset.modOptions.constants
        val oldCity = constants.cityCombatLikeVp
        val oldScoring = constants.tacticalGarrisonScoringLikeVp
        try {
            constants.cityCombatLikeVp = true
            constants.tacticalGarrisonScoringLikeVp = true
            val city = game.addCity(them, game.getTile(0, 0))
            val garrison = game.addUnit("Warrior", them, city.getCenterTile())
            garrison.health = 1
            val attacker = game.addUnit("Archer", us, game.getTile(0, 1))
            us.viewableTiles = game.tileMap.values.toSet()
            us.ai.invalidateTurnCaches()
            val map = us.ai.tactical.map
            val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), listOf(attacker), TacticalTargets.find(us, map))
            val world = SimWorld(ctx, city.getCenterTile(), listOf(attacker), AggressionLevel.Medium, false, false, 0f)
            val scoring = SimScoring(world)
            val position = SimPosition.root(world)
            position.startUnits(scoring)
            val from = world.plotOf(attacker.getTile())
            val target = world.plotOf(city.getCenterTile())
            fun attack(): SimAssignment {
                val result = SimAssignment(AssignmentType.RangeAttack, 0, from, target, 0f, MoveStrategy.SecondLine, 0)
                scoring.scoreAttackDamage(position, position.stats(0), from, target, result, position.damage)
                return result
            }
            constants.tacticalGarrisonScoringLikeVp = false
            val legacy = attack()
            assertEquals(AssignmentType.RangeAttack, legacy.type)
            constants.tacticalGarrisonScoringLikeVp = true
            val kill = attack()
            assertEquals(AssignmentType.RangeKill, kill.type)
            assertTrue(kill.garrisonDamage > 1)
            assertEquals(legacy.damageDelta, kill.damageDelta) // only one hit point can actually be dealt
            // VP: +15 for the kill, up to 10 for overkill, and a low-HP focus bonus capped by actual damage.
            assertEquals(15 + minOf(10, kill.garrisonDamage - 1) + minOf(30, kill.cityDamage + 1), kill.bonusScore)
            assertEquals(AddResult.Added, position.addAssignment(kill))
            assertTrue(position.enemyCityAt(target) >= 0)
            assertEquals(kill.garrisonDamage, position.garrisonDamage[kill.cityIndex])
            val next = attack()
            assertEquals(AssignmentType.RangeAttack, next.type)
            assertEquals(0, next.garrisonDamage)
            assertTrue(TacticalSimulation.executeUnitAssignments(ctx, SimResult(world, listOf(kill), emptySet(), 1, 1)))
            assertTrue(garrison.isDestroyed)
            assertEquals(them, city.civ)
        } finally {
            constants.cityCombatLikeVp = oldCity
            constants.tacticalGarrisonScoringLikeVp = oldScoring
        }
    }

    @Test fun cityCaptureScoresTheRemainingGarrison() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        val constants = game.ruleset.modOptions.constants
        val oldCity = constants.cityCombatLikeVp
        val oldScoring = constants.tacticalGarrisonScoringLikeVp
        try {
            constants.cityCombatLikeVp = true
            constants.tacticalGarrisonScoringLikeVp = true
            val city = game.addCity(them, game.getTile(0, 0))
            city.health = 1
            val garrison = game.addUnit("Warrior", them, city.getCenterTile())
            val attacker = game.addUnit("Warrior", us, game.getTile(0, 1))
            us.viewableTiles = game.tileMap.values.toSet()
            us.ai.invalidateTurnCaches()
            val map = us.ai.tactical.map
            val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), listOf(attacker), TacticalTargets.find(us, map))
            val world = SimWorld(ctx, city.getCenterTile(), listOf(attacker), AggressionLevel.Braveheart, false, false, 0f)
            val scoring = SimScoring(world)
            val position = SimPosition.root(world)
            position.startUnits(scoring)
            val from = world.plotOf(attacker.getTile())
            val target = world.plotOf(city.getCenterTile())
            constants.cityCombatLikeVp = false
            val disabled = SimAssignment(AssignmentType.MeleeAttack, 0, from, target, 0f, MoveStrategy.FirstLine, 0)
            scoring.scoreAttackDamage(position, position.stats(0), from, target, disabled, position.damage)
            assertEquals(0, disabled.garrisonDamage)
            constants.cityCombatLikeVp = true
            val result = SimAssignment(AssignmentType.MeleeAttack, 0, from, target, 0f, MoveStrategy.FirstLine, 0)
            assertTrue(scoring.scoreAttackDamage(position, position.stats(0), from, target, result, position.damage))
            assertEquals(AssignmentType.MeleeKill, result.type)
            assertEquals(garrison.health, result.garrisonDamage)
            assertEquals(AddResult.Added, position.addAssignment(result))
            assertEquals(-1, position.enemyCityAt(target))
        } finally {
            constants.cityCombatLikeVp = oldCity
            constants.tacticalGarrisonScoringLikeVp = oldScoring
        }
    }

    @Test fun nearCaptureEliminatesOnlyTheRemainingGarrison() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        val constants = game.ruleset.modOptions.constants
        val oldCity = constants.cityCombatLikeVp
        val oldScoring = constants.tacticalGarrisonScoringLikeVp
        try {
            constants.cityCombatLikeVp = true
            constants.tacticalGarrisonScoringLikeVp = true
            val city = game.addCity(them, game.getTile(0, 0))
            val garrison = game.addUnit("Warrior", them, city.getCenterTile())
            val attacker = game.addUnit("Warrior", us, game.getTile(0, 1))
            us.viewableTiles = game.tileMap.values.toSet()
            us.ai.invalidateTurnCaches()
            val map = us.ai.tactical.map
            val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), listOf(attacker), TacticalTargets.find(us, map))
            val world = SimWorld(ctx, city.getCenterTile(), listOf(attacker), AggressionLevel.Braveheart, false, false, 0f)
            val scoring = SimScoring(world)
            val position = SimPosition.root(world)
            position.startUnits(scoring)
            val from = world.plotOf(attacker.getTile())
            val target = world.plotOf(city.getCenterTile())
            val cityIndex = position.enemyCityAt(target)
            val priorGarrisonDamage = 20
            val dealt = world.damageOnCity(attacker, attacker.getTile(), attacker.health, city, priorGarrisonDamage).first
            position.cityDamage[cityIndex] = city.health - dealt - 1
            position.garrisonDamage[cityIndex] = priorGarrisonDamage
            val result = SimAssignment(AssignmentType.MeleeAttack, 0, from, target, 0f, MoveStrategy.FirstLine, 0)
            assertTrue(scoring.scoreAttackDamage(position, position.stats(0), from, target, result, position.damage))
            assertEquals(AssignmentType.MeleeKillNoAdvance, result.type)
            assertEquals(garrison.health - priorGarrisonDamage, result.garrisonDamage)
            assertEquals(AddResult.Added, position.addAssignment(result))
            assertTrue(position.enemyCityAt(target) >= 0)
        } finally {
            constants.cityCombatLikeVp = oldCity
            constants.tacticalGarrisonScoringLikeVp = oldScoring
        }
    }

    @Test fun simulatedGarrisonDamageUsesTheSharedSplitAndPriorDamage() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        game.ruleset.modOptions.constants.cityCombatLikeVp = true
        val city = game.addCity(them, game.getTile(0, 0))
        val garrison = game.addUnit("Warrior", them, city.getCenterTile())
        val attacker = game.addUnit("Warrior", us, game.getTile(0, 1))
        us.viewableTiles = game.tileMap.values.toSet()
        us.ai.invalidateTurnCaches()
        val map = us.ai.tactical.map
        val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), listOf(attacker), TacticalTargets.find(us, map))
        val world = SimWorld(ctx, city.getCenterTile(), listOf(attacker), AggressionLevel.Medium, false, false, 0f)
        val (cityDamage, _, garrisonDamage) = world.damageOnCity(attacker, attacker.getTile(), attacker.health, city, 0)
        val expected = BattleDamage.calculateDamageToDefenderAndGarrison(
            SimCombatant(attacker, attacker.getTile(), attacker.health), CityCombatant(city), attacker.getTile(), 0.5f,
            ignoreFlanking = true, garrisonMaxHealth = 100)
        assertEquals(expected.first, cityDamage)
        assertEquals(expected.second.coerceAtMost(garrison.health), garrisonDamage)
        assertTrue(garrisonDamage > 0)
        val (_, _, afterDeath) = world.damageOnCity(attacker, attacker.getTile(), attacker.health, city, garrison.health)
        assertEquals(0, afterDeath)
    }
}
