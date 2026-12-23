package com.unciv.logic.automation.unit.tactical

import com.unciv.logic.automation.civilization.AutomationCache
import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.CityCombatant
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.TemporaryUnique
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** VP CvUnit::getMeleeCombatDamageCity: the simulated garrison absorbs damage until destroyed. */
@RunWith(BaseTestRunner::class)
class VpCitySimulationTests {
    @Test fun returnedUnitLosesFortificationInDangerCacheAndMoveScoring() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        game.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp = true
        val city = game.addCity(them, game.getTile(0, 0))
        us.viewableTiles = game.tileMap.values.toSet()
        us.ai.invalidateTurnCaches()
        val map = us.ai.tactical.map
        // The same warrior with and without the fortified state: what is scored differs only while the unit is still where it stood
        fun scores(fortified: Boolean): Triple<Int, Int, Pair<Int, Int>> {
            val unit = game.addUnit("Warrior", us, game.getTile(0, 1))
            unit.vpFortified = fortified
            val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), listOf(unit), TacticalTargets.find(us, map))
            val world = SimWorld(ctx, city.getCenterTile(), listOf(unit), AggressionLevel.Medium, false, false, 0f)
            val scoring = SimScoring(world)
            val pos = SimPosition.root(world)
            pos.startUnits(scoring)
            val origin = world.plotOf(unit.getTile())
            val neighbor = world.plotOf(game.getTile(1, 1))
            val stationary = scoring.scorePlotForMove(pos, pos.stats(0), origin, EvalMode.Intermediate, pos.damage).plotScore
            val start = pos.moves[0]
            assertEquals(AddResult.Added, pos.addAssignment(SimAssignment(AssignmentType.Move, 0, origin, neighbor, start - 0.5f, MoveStrategy.FirstLine, 0)))
            assertEquals(AddResult.Added, pos.addAssignment(SimAssignment(AssignmentType.Move, 0, neighbor, origin, start - 1f, MoveStrategy.FirstLine, 0)))
            val returned = scoring.scorePlotForMove(pos, pos.stats(0), origin, EvalMode.Intermediate, pos.damage).plotScore
            val danger = world.danger(0, unit.getTile(), 0, pos.damage, moved = false) to world.danger(0, unit.getTile(), 0, pos.damage, moved = true)
            unit.destroy()
            return Triple(stationary, returned, danger)
        }
        val fortified = scores(true)
        val plain = scores(false)
        assertTrue("fortification lowers the danger of a unit that stayed", fortified.third.first < plain.third.first)
        assertEquals("a unit that moved away and came back is not fortified", plain.third.second, fortified.third.second)
        assertTrue("and so is scored as the unfortified one", fortified.first > plain.first)
        assertEquals(plain.second, fortified.second)
    }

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

    @Test fun blockadeScoringUsesRealOrHypotheticalBlockadeAndIndependentIntegerScaling() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        val constants = game.ruleset.modOptions.constants
        val oldCity = constants.cityCombatLikeVp
        val oldScoring = constants.tacticalBlockadeScoringLikeVp
        val oldGarrison = constants.tacticalGarrisonScoringLikeVp
        val oldStrength = constants.cityBlockadeStrengthLikeVp
        val oldEspionage = constants.espionageLikeVp
        val oldModifier = constants.cityCombat.blockadedCityAttackModifier
        val oldRange = constants.cityCombat.landBlockadeRange
        try {
            constants.cityCombatLikeVp = true
            constants.tacticalBlockadeScoringLikeVp = true
            constants.tacticalGarrisonScoringLikeVp = true
            constants.cityBlockadeStrengthLikeVp = false
            constants.espionageLikeVp = true
            constants.cityCombat.landBlockadeRange = 0
            constants.cityCombat.blockadedCityAttackModifier = 25
            val city = game.addCity(them, game.getTile(0, 0))
            val garrison = game.addUnit("Warrior", them, city.getCenterTile())
            val attacker = game.addUnit("Archer", us, game.getTile(0, 1))
            val others = city.getCenterTile().getTilesInDistance(2)
                .filter { it.aerialDistanceTo(city.getCenterTile()) == 2 }.take(5)
                .map { game.addUnit("Warrior", us, it) }.toList()
            val units = listOf(attacker) + others
            us.viewableTiles = game.tileMap.values.toSet()
            us.ai.invalidateTurnCaches()
            val map = us.ai.tactical.map
            val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), units, TacticalTargets.find(us, map))
            val world = SimWorld(ctx, city.getCenterTile(), units, AggressionLevel.Medium, false, false, 0f)
            val scoring = SimScoring(world)
            val position = SimPosition.root(world)
            position.startUnits(scoring)
            val from = world.plotOf(attacker.getTile())
            val target = world.plotOf(city.getCenterTile())
            val cityIndex = position.enemyCityAt(target)
            // Seed the raw cache to isolate the solver multiplier from combat-strength calculations.
            world.cachedAttack(0, from, -1, cityIndex, 0, 0, 0) { intArrayOf(23, 0, 17) }
            fun attack(): SimAssignment {
                val result = SimAssignment(AssignmentType.RangeAttack, 0, from, target, 0f, MoveStrategy.FirstLine, 0)
                scoring.scoreAttackDamage(position, position.stats(0), from, target, result, position.damage)
                return result
            }
            fun expect(cityDamage: Int, garrisonDamage: Int) {
                val result = attack()
                assertEquals(cityDamage, result.cityDamage)
                assertEquals(garrisonDamage, result.garrisonDamage)
            }
            expect(23, 17) // neither actual nor simulated blockade
            city.missionEffects.add(TemporaryUnique().apply { unique = "City is sapped"; turnsLeft = 3 })
            assertTrue(city.isVpBlockaded())
            // 23 * 125 / 100 = 28; 17 * 125 / 100 = 21, separately truncated.
            expect(28, 21)
            garrison.health = 10
            val overkill = attack()
            assertEquals(21, overkill.garrisonDamage)
            assertEquals(AssignmentType.RangeKill, overkill.type)
            // Kill bonus 15, overkill capped at 10, focus capped by 28 + 10 actual damage.
            assertEquals(15 + 10 + 30, overkill.bonusScore)
            garrison.health = 100
            constants.tacticalGarrisonScoringLikeVp = false
            position.garrisonDamage[cityIndex] = 90
            world.cachedAttack(0, from, -1, cityIndex, 0, 90, 0) { intArrayOf(23, 0, 17) }
            // Ten HP remain: 17 * 125 / 100 = 21, then cap to 10.
            expect(28, 10)
            constants.cityCombat.blockadedCityAttackModifier = -60
            // 17 * 40 / 100 = 6, rather than scaling the pre-capped 10 to 4.
            expect(9, 6)
            constants.tacticalBlockadeScoringLikeVp = false
            expect(23, 10)
            constants.tacticalBlockadeScoringLikeVp = true
            constants.tacticalGarrisonScoringLikeVp = true
            constants.cityCombat.blockadedCityAttackModifier = 25
            position.garrisonDamage[cityIndex] = 0
            constants.tacticalBlockadeScoringLikeVp = false
            expect(23, 17)
            constants.tacticalBlockadeScoringLikeVp = true
            constants.cityCombatLikeVp = false
            expect(23, 17) // legacy projection retains its capped garrison damage
            constants.cityCombatLikeVp = true
            constants.cityCombat.blockadedCityAttackModifier = -20
            expect(18, 13) // 23 * 80 / 100 and 17 * 80 / 100
            constants.cityCombat.blockadedCityAttackModifier = -150
            expect(0, 0)
            constants.cityCombat.blockadedCityAttackModifier = 25
            constants.espionageLikeVp = false
            assertTrue(!city.isVpBlockaded())
            val neighbors = city.getCenterTile().neighbors.filter { !it.isImpassible() && it != attacker.getTile() }.toList()
            for (i in others.indices) position.plot[i + 1] = world.plotOf(neighbors[i])
            assertEquals(world.passableNeighbors(target), position.adjacentFriendlies(target, SimDomain.Both, -1))
            expect(28, 21) // hypothetical surround, without a real blockade
            constants.tacticalBlockadeScoringLikeVp = false
            expect(23, 17)
        } finally {
            constants.cityCombatLikeVp = oldCity
            constants.tacticalBlockadeScoringLikeVp = oldScoring
            constants.tacticalGarrisonScoringLikeVp = oldGarrison
            constants.cityBlockadeStrengthLikeVp = oldStrength
            constants.espionageLikeVp = oldEspionage
            constants.cityCombat.blockadedCityAttackModifier = oldModifier
            constants.cityCombat.landBlockadeRange = oldRange
        }
    }

    @Test fun rangedBlockadeScoringStacksWithActualStrengthBonus() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        val constants = game.ruleset.modOptions.constants
        val oldCity = constants.cityCombatLikeVp
        val oldScoring = constants.tacticalBlockadeScoringLikeVp
        val oldStrength = constants.cityBlockadeStrengthLikeVp
        val oldEspionage = constants.espionageLikeVp
        val oldModifier = constants.cityCombat.blockadedCityAttackModifier
        try {
            constants.cityCombatLikeVp = true
            constants.tacticalBlockadeScoringLikeVp = true
            constants.espionageLikeVp = true
            constants.cityCombat.blockadedCityAttackModifier = 20
            val city = game.addCity(them, game.getTile(0, 0))
            city.missionEffects.add(TemporaryUnique().apply { unique = "City is sapped"; turnsLeft = 3 })
            val attacker = game.addUnit("Archer", us, game.getTile(0, 1))
            us.viewableTiles = game.tileMap.values.toSet()
            us.ai.invalidateTurnCaches()
            val map = us.ai.tactical.map
            val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), listOf(attacker), TacticalTargets.find(us, map))
            val world = SimWorld(ctx, city.getCenterTile(), listOf(attacker), AggressionLevel.Medium, false, false, 0f)
            constants.cityBlockadeStrengthLikeVp = false
            val unboosted = world.damageOnCity(attacker, attacker.getTile(), attacker.health, city, 0).first
            constants.cityBlockadeStrengthLikeVp = true
            val boosted = world.damageOnCity(attacker, attacker.getTile(), attacker.health, city, 0).first
            assertTrue(boosted > unboosted)
            val scoring = SimScoring(world)
            val position = SimPosition.root(world)
            position.startUnits(scoring)
            val from = world.plotOf(attacker.getTile())
            val target = world.plotOf(city.getCenterTile())
            val result = SimAssignment(AssignmentType.RangeAttack, 0, from, target, 0f, MoveStrategy.FirstLine, 0)
            scoring.scoreAttackDamage(position, position.stats(0), from, target, result, position.damage)
            assertEquals(boosted * 120 / 100, result.cityDamage)
        } finally {
            constants.cityCombatLikeVp = oldCity
            constants.tacticalBlockadeScoringLikeVp = oldScoring
            constants.cityBlockadeStrengthLikeVp = oldStrength
            constants.espionageLikeVp = oldEspionage
            constants.cityCombat.blockadedCityAttackModifier = oldModifier
        }
    }

    @Test fun blockadeMultiplierDoesNotChangeMeleeEarlySurvivalGate() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(6)
        val us = game.addCiv()
        val them = game.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        val constants = game.ruleset.modOptions.constants
        val oldCity = constants.cityCombatLikeVp
        val oldScoring = constants.tacticalBlockadeScoringLikeVp
        val oldEspionage = constants.espionageLikeVp
        val oldModifier = constants.cityCombat.blockadedCityAttackModifier
        try {
            constants.cityCombatLikeVp = true
            constants.tacticalBlockadeScoringLikeVp = true
            constants.espionageLikeVp = true
            constants.cityCombat.blockadedCityAttackModifier = 1900
            val city = game.addCity(them, game.getTile(0, 0))
            city.missionEffects.add(TemporaryUnique().apply { unique = "City is sapped"; turnsLeft = 3 })
            val attacker = game.addUnit("Warrior", us, game.getTile(0, 1))
            attacker.health = 20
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
            val cityIndex = position.enemyCityAt(target)
            world.cachedAttack(0, from, -1, cityIndex, 0, 0, 0) { intArrayOf(23, 40, 0) }
            val result = SimAssignment(AssignmentType.MeleeAttack, 0, from, target, 0f, MoveStrategy.FirstLine, 0)
            // Raw 23 cannot capture; 23 * 2000 / 100 = 460 would capture if scaled before the gate.
            scoring.scoreAttackDamage(position, position.stats(0), from, target, result, position.damage)
            assertTrue(!result.isAcceptable)
        } finally {
            constants.cityCombatLikeVp = oldCity
            constants.tacticalBlockadeScoringLikeVp = oldScoring
            constants.espionageLikeVp = oldEspionage
            constants.cityCombat.blockadedCityAttackModifier = oldModifier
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
