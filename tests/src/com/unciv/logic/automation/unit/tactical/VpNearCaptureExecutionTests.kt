package com.unciv.logic.automation.unit.tactical

import com.unciv.logic.automation.civilization.AutomationCache
import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.CityCombatant
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpNearCaptureExecutionTests {
    private fun scenario(offset: Int, garrisonHealth: Int, cannotCapture: Boolean = false, block: (Fixture) -> Unit) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = if (cannotCapture) game.addCiv("Unable to capture cities") else game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        val constants = game.ruleset.modOptions.constants
        val oldCity = constants.cityCombatLikeVp
        val oldScoring = constants.tacticalGarrisonScoringLikeVp
        val oldHealth = constants.combatHealthStrengthLikeVp
        val oldDamage = constants.combatDamage
        try {
            constants.cityCombatLikeVp = true
            constants.tacticalGarrisonScoringLikeVp = true
            constants.combatHealthStrengthLikeVp = true
            constants.combatDamage = oldDamage.copy(meleeRandom = 0, rangedRandom = 0)
            val city = game.addCity(them, game.getTile(0, 0))
            val garrison = game.addUnit("Warrior", them, city.getCenterTile())
            garrison.health = garrisonHealth
            val first = game.addUnit("Warrior", us, game.getTile(0, 1))
            val second = game.addUnit("Archer", us, game.getTile(1, 0))
            val raw = BattleDamage.calculateDamageToDefenderAndGarrison(MapUnitCombatant(first), CityCombatant(city), first.getTile(), 0.5f).first
            city.health = raw + offset
            us.viewableTiles = game.tileMap.values.toSet()
            us.ai.invalidateTurnCaches()
            val map = us.ai.tactical.map
            val units = listOf(first, second)
            val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), units, TacticalTargets.find(us, map))
            val world = SimWorld(ctx, city.getCenterTile(), units, AggressionLevel.Braveheart, false, false, 0f)
            val scoring = SimScoring(world)
            val pos = SimPosition.root(world)
            pos.startUnits(scoring)
            block(Fixture(city, garrison, first, second, ctx, world, scoring, pos, raw))
        } finally {
            constants.cityCombatLikeVp = oldCity
            constants.tacticalGarrisonScoringLikeVp = oldScoring
            constants.combatHealthStrengthLikeVp = oldHealth
            constants.combatDamage = oldDamage
        }
    }

    private class Fixture(
        val city: com.unciv.logic.city.City,
        val garrison: com.unciv.logic.map.mapunit.MapUnit,
        val first: com.unciv.logic.map.mapunit.MapUnit,
        val second: com.unciv.logic.map.mapunit.MapUnit,
        val ctx: TacticalContext,
        val world: SimWorld,
        val scoring: SimScoring,
        val pos: SimPosition,
        val raw: Int,
    ) {
        val target = world.plotOf(city.getCenterTile())
        fun attack(unit: com.unciv.logic.map.mapunit.MapUnit): SimAssignment {
            val index = world.units.indexOfFirst { it.unit == unit }
            val from = world.plotOf(unit.getTile())
            val type = if (unit == second) AssignmentType.RangeAttack else AssignmentType.MeleeAttack
            val step = SimAssignment(type, index, from, target, 0f, MoveStrategy.FirstLine, 0)
            scoring.scoreAttackDamage(pos, pos.stats(index), from, target, step, pos.damage)
            return step
        }
        fun execute(vararg steps: SimAssignment) = TacticalSimulation.executeUnitAssignments(ctx, SimResult(world, steps.toList(), emptySet(), 1, 1))
    }

    @Test fun nearCaptureAbortsWhenRealGarrisonSurvives() = scenario(1, 100) { f ->
        val owner = f.city.civ
        val from = f.first.getTile()
        val first = f.attack(f.first)
        assertEquals(f.raw, first.cityDamage)
        assertEquals(AssignmentType.MeleeKillNoAdvance, first.type)
        assertEquals(100, first.garrisonDamage)
        assertEquals(AddResult.Added, f.pos.addAssignment(first))
        assertTrue(f.pos.enemyCityAt(f.target) >= 0)
        val later = f.attack(f.second)
        assertFalse(f.execute(first, later))
        assertEquals(owner, f.city.civ)
        assertFalse(f.garrison.isDestroyed)
        assertEquals(from, f.first.getTile())
        assertEquals(0, f.second.attacksThisTurn)
    }

    @Test fun realGarrisonDeathAllowsNextAttack() = scenario(1, 1) { f ->
        val first = f.attack(f.first)
        assertEquals(AssignmentType.MeleeKillNoAdvance, first.type)
        assertEquals(AddResult.Added, f.pos.addAssignment(first))
        assertTrue(f.pos.enemyCityAt(f.target) >= 0)
        val next = f.attack(f.second)
        assertEquals(0, next.garrisonDamage)
        assertTrue(f.execute(first, next))
        assertTrue(f.garrison.isDestroyed)
        assertEquals(1, f.second.attacksThisTurn)
    }

    @Test fun exactCaptureRestartsWithAnotherUnit() = scenario(0, 100) { f ->
        val step = f.attack(f.first)
        assertEquals(f.raw, step.cityDamage)
        assertEquals(AssignmentType.MeleeKill, step.type)
        assertEquals(AddResult.AddedWithRestart, f.pos.addAssignment(step))
        assertEquals(-1, f.pos.enemyCityAt(f.target))
        assertTrue(f.execute(step))
        assertEquals(f.first.civ, f.city.civ)
        assertEquals(f.city.getCenterTile(), f.first.getTile())
    }

    @Test fun belowBoundaryAndRangedDoNotPredictCapture() = scenario(2, 100) { f ->
        val melee = f.attack(f.first)
        assertEquals(f.raw, melee.cityDamage)
        assertEquals(AssignmentType.MeleeAttack, melee.type)
        assertTrue(melee.garrisonDamage < f.garrison.health)
        val index = f.pos.enemyCityAt(f.target)
        f.pos.cityDamage[index] = f.city.health - 1
        val ranged = f.attack(f.second)
        assertNotEquals(AssignmentType.MeleeKill, ranged.type)
        assertEquals(0, ranged.cityDamage)
    }

    @Test fun switchesIndependentlyDisableNearCaptureScoring() = scenario(1, 100) { f ->
        val constants = f.city.civ.gameInfo.ruleset.modOptions.constants
        assertEquals(AssignmentType.MeleeKillNoAdvance, f.attack(f.first).type)
        constants.tacticalGarrisonScoringLikeVp = false
        assertEquals(AssignmentType.MeleeAttack, f.attack(f.first).type)
        constants.tacticalGarrisonScoringLikeVp = true
        constants.cityCombatLikeVp = false
        assertEquals(AssignmentType.MeleeAttack, f.attack(f.first).type)
    }

    @Test fun unitsUnableToCaptureLeaveTheCityStanding() = scenario(0, 100, cannotCapture = true) { f ->
        val step = f.attack(f.first)
        assertNotEquals(AssignmentType.MeleeKill, step.type)
        assertTrue(step.cityDamage < f.city.health)
    }

    @Test fun precedingAttackSuppliesHypotheticalGarrisonDamage() = scenario(100, 100) { f ->
        val ranged = f.attack(f.second)
        assertTrue(ranged.garrisonDamage > 0)
        assertEquals(AddResult.Added, f.pos.addAssignment(ranged))
        val index = f.pos.enemyCityAt(f.target)
        assertEquals(ranged.garrisonDamage, f.pos.garrisonDamage[index])
        val rawAfter = f.world.damageOnCity(f.first, f.first.getTile(), f.first.health, f.city, ranged.garrisonDamage).first
        f.pos.cityDamage[index] = f.city.health - rawAfter - 1
        val melee = f.attack(f.first)
        assertEquals(AssignmentType.MeleeKillNoAdvance, melee.type)
        assertEquals(f.garrison.health - ranged.garrisonDamage, melee.garrisonDamage)
        assertEquals(AddResult.Added, f.pos.addAssignment(melee))
        assertTrue(f.pos.enemyCityAt(f.target) >= 0)
    }
}
