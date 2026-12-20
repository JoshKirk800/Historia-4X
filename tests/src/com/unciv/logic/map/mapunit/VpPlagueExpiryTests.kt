package com.unciv.logic.map.mapunit

import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.logic.map.mapunit.VpPlagueFixture.boarded1
import com.unciv.logic.map.mapunit.VpPlagueFixture.boarded2
import com.unciv.logic.map.mapunit.VpPlagueFixture.dazed
import com.unciv.logic.map.mapunit.VpPlagueFixture.maimed
import com.unciv.logic.map.mapunit.VpPlagueFixture.onFire
import com.unciv.logic.map.mapunit.VpPlagueFixture.pow
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import com.unciv.json.json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Expiry at the global-turn boundary of CvUnit::doTurn (V:CvUnit.cpp:3179-3194). */
@RunWith(BaseTestRunner::class)
class VpPlagueExpiryTests {
    private fun scenario(on: Boolean = true, block: (TestGame, VpPlagueFixture.World) -> Unit) {
        val game = VpPlagueFixture.game()
        VpPlagueFixture.withSwitch(game, on) { block(game, VpPlagueFixture.World(game)) }
    }
    private fun MapUnit.gain(name: String) = promotions.addPromotion(name, true)
    private fun MapUnit.has(name: String) = name in promotions.promotions
    private fun advance(game: TestGame, unit: MapUnit, turn: Int) {
        game.gameInfo.turns = turn
        UnitTurnManager(unit).startTurn()
    }

    @Test fun enemyTurnGainUsesStrictGlobalBoundaryAndRestoresFullMovement() = scenario { game, world ->
        val unit = world.unit("Trireme")
        game.gameInfo.turns = 10
        val full = unit.getMaxMovement()
        unit.gain(boarded1)
        assertEquals(full - 2, unit.getMaxMovement())
        unit.currentMovement = 0f
        advance(game, unit, 11)
        assertTrue(unit.has(boarded1))
        assertEquals((full - 2).toFloat(), unit.currentMovement)
        unit.currentMovement = 0f
        advance(game, unit, 12)
        assertFalse(unit.has(boarded1))
        assertFalse(unit.promotions.plagueGainedTurns.containsKey(boarded1))
        assertEquals(full.toFloat(), unit.currentMovement)
    }

    @Test fun differentDurationsExpireIndependentlyAndRestoreCurrentMaximum() = scenario { game, world ->
        val unit = world.unit("Worker")
        game.gameInfo.turns = 10
        unit.gain(maimed); unit.gain(dazed); unit.gain(pow)
        val original = unit.getMaxMovement()
        advance(game, unit, 11)
        assertTrue(unit.has(maimed)); assertTrue(unit.has(dazed)); assertTrue(unit.has(pow))
        advance(game, unit, 12)
        assertFalse(unit.has(maimed)); assertTrue(unit.has(dazed)); assertTrue(unit.has(pow))
        assertEquals((original + 1).toFloat(), unit.currentMovement)
        advance(game, unit, 15); assertTrue(unit.has(dazed))
        advance(game, unit, 16); assertFalse(unit.has(dazed)); assertTrue(unit.has(pow))
        advance(game, unit, 60); assertTrue(unit.has(pow))
        advance(game, unit, 61); assertFalse(unit.has(pow))
    }

    @Test fun missingTimerStartsNowAndReacquisitionRestartsIt() = scenario { game, world ->
        val unit = world.unit("Warrior")
        game.gameInfo.turns = 10
        unit.gain(dazed)
        unit.promotions.plagueGainedTurns.clear()
        advance(game, unit, 30)
        assertTrue(unit.has(dazed)); assertEquals(30, unit.promotions.plagueGainedTurns[dazed])
        advance(game, unit, 35); assertTrue(unit.has(dazed))
        unit.promotions.removePromotion(dazed)
        game.gameInfo.turns = 37; unit.gain(dazed)
        assertEquals(37, unit.promotions.plagueGainedTurns[dazed])
        advance(game, unit, 42); assertTrue(unit.has(dazed))
        advance(game, unit, 43); assertFalse(unit.has(dazed))
    }

    @Test fun timerSurvivesSerializationAndContinues() = scenario { game, world ->
        val unit = world.unit("Warrior")
        game.gameInfo.turns = 10; unit.gain(dazed)
        val saved = json().toJson(unit.promotions)
        unit.promotions = json().fromJson(UnitPromotions::class.java, saved)
        unit.promotions.setTransients(unit); unit.updateUniques()
        advance(game, unit, 15); assertTrue(unit.has(dazed))
        advance(game, unit, 16); assertFalse(unit.has(dazed))
    }

    @Test fun upgradePreservesOriginalTimer() = scenario { game, world ->
        val unit = world.unit("Warrior")
        game.gameInfo.turns = 10
        unit.gain(dazed)
        game.gameInfo.turns = 13
        val manager = UnitUpgradeManager(unit)
        val upgrade = manager.getUpgrades().first { it.availability != UpgradeAvailability.Unavailable }
        manager.performUpgrade(upgrade, isFree = true)
        val upgraded = world.b.units.getCivUnits().single { it.id == unit.id }
        assertEquals(10, upgraded.promotions.plagueGainedTurns[dazed])
        advance(game, upgraded, 15); assertTrue(upgraded.has(dazed))
        advance(game, upgraded, 16); assertFalse(upgraded.has(dazed))
    }

    @Test fun untimedAndNonPlaguePromotionsNeverStartTimersOrExpire() = scenario { game, world ->
        val permanent = "Permanent plague"
        val ordinary = "Ordinary promotion"
        VpPlagueFixture.promotion(game, permanent, "VP plague ID [99] priority [0] duration [0]")
        VpPlagueFixture.promotion(game, ordinary, "[+1] Movement")
        val unit = world.unit("Warrior")
        game.gameInfo.turns = 10; unit.gain(permanent); unit.gain(ordinary)
        unit.promotions.plagueGainedTurns.clear()
        advance(game, unit, 100)
        assertTrue(unit.has(permanent)); assertTrue(unit.has(ordinary))
        assertTrue(unit.promotions.plagueGainedTurns.isEmpty())
    }

    @Test fun switchOffDoesNotStartOrExpireTimers() = scenario(false) { game, world ->
        val unit = world.unit("Warrior")
        unit.gain(dazed)
        advance(game, unit, 100)
        assertTrue(unit.has(dazed)); assertTrue(unit.promotions.plagueGainedTurns.isEmpty())
        unit.promotions.plagueGainedTurns[dazed] = 1
        advance(game, unit, 101)
        assertTrue(unit.has(dazed)); assertEquals(1, unit.promotions.plagueGainedTurns[dazed])
    }

    @Test fun movementPenaltiesClampOnDirectGain() = scenario { _, world ->
        val ship = world.unit("Trireme")
        val full = ship.getMaxMovement()
        ship.currentMovement = full.toFloat(); ship.gain(boarded1)
        assertEquals(full - 2, ship.getMaxMovement()); assertEquals((full - 2).toFloat(), ship.currentMovement)
        ship.promotions.removePromotion(boarded1); ship.currentMovement = full.toFloat(); ship.gain(boarded2)
        assertEquals((full - 4).coerceAtLeast(1), ship.getMaxMovement()); assertEquals(ship.getMaxMovement().toFloat(), ship.currentMovement)
        val soldier = world.unit("Warrior")
        val initial = soldier.getMaxMovement(); soldier.currentMovement = 0f; soldier.gain(maimed)
        assertEquals(initial - 1, soldier.getMaxMovement()); assertEquals(0f, soldier.currentMovement)
    }

    @Test fun legacyCombatIgnoresPlagueDamageWhenSwitchIsOff() = scenario(false) { game, world ->
        val constants = game.ruleset.modOptions.constants
        val old = constants.combatHealthStrengthLikeVp
        constants.combatHealthStrengthLikeVp = false
        try {
            val attacker = world.unit("Warrior", world.a)
            val defender = world.unit("Warrior", world.b)
            val a = MapUnitCombatant(attacker); val d = MapUnitCombatant(defender)
            val before = BattleDamage.calculateDamageToDefender(a, d, randomnessFactor = 0.5f)
            defender.gain(onFire)
            assertEquals(before, BattleDamage.calculateDamageToDefender(a, d, randomnessFactor = 0.5f))
        } finally {
            constants.combatHealthStrengthLikeVp = old
        }
    }

    @Test fun actualCombatUsesStrengthAndDamageTakenWithOtherSwitchesOff() = scenario { game, world ->
        val constants = game.ruleset.modOptions.constants
        val old = constants.combatHealthStrengthLikeVp
        constants.combatHealthStrengthLikeVp = false
        try {
        val attacker = world.unit("Warrior", world.a)
        val defender = world.unit("Warrior", world.b)
        val a = MapUnitCombatant(attacker); val d = MapUnitCombatant(defender)
        val strength = BattleDamage.getAttackingStrength(a, d, defender.getTile())
        attacker.gain(dazed)
        assertEquals(strength * 0.85f, BattleDamage.getAttackingStrength(a, d, defender.getTile()), 0.01f)
        attacker.promotions.removePromotion(dazed)
        val before = BattleDamage.calculateDamageToDefender(a, d, randomnessFactor = 0.5f)
        defender.gain(onFire)
        assertEquals(before * 120 / 100, BattleDamage.calculateDamageToDefender(a, d, randomnessFactor = 0.5f))
        defender.promotions.removePromotion(onFire)
        val retaliation = BattleDamage.calculateDamageToAttacker(a, d, randomnessFactor = 0.5f)
        attacker.gain(onFire)
        assertEquals(retaliation * 120 / 100, BattleDamage.calculateDamageToAttacker(a, d, randomnessFactor = 0.5f))
        } finally {
            constants.combatHealthStrengthLikeVp = old
        }
    }
}
