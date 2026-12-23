package com.unciv.logic.battle

import com.unciv.logic.automation.unit.PromotionContextProjector
import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.automation.unit.PromotionProjectionCoverage
import com.unciv.logic.automation.unit.tactical.SimCombatant
import com.unciv.logic.map.mapunit.actions.UnitActions
import com.unciv.models.UnitActionType
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.mapunit.UnitTurnManager
import com.unciv.logic.map.tile.Tile
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The constants are set by name, so that this class compiles without the Historia effects (the red run of the slice) */
private fun TestGame.setConstant(name: String, value: Any) {
    val constants = ruleset.modOptions.constants
    val type = if (value is Boolean) Boolean::class.javaPrimitiveType else Int::class.javaPrimitiveType
    constants.javaClass.getMethod("set" + name.replaceFirstChar { it.uppercase() }, type).invoke(constants, value)
}

/**
 *  The strength columns of VP's UnitPromotions that carry a Historia unique behind `promotionStrengthColumnsLikeVp`
 *  (CombatChange, AttackFortifiedMod, FortifiedModifier, NoAdjacentUnitMod, CombatModPerCSAlliance, RangedFlankAttack),
 *  as the strength of a fight and as the projection of the promotion. A Warrior of strength 8 is the unit of every number;
 *  the map is flat desert, so nothing but the unique changes the strength.
 */
@RunWith(GdxTestRunner::class)
class VpPromotionStrengthColumnsTests {
    private class Duel(switchOn: Boolean?) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(6) }
        val ours: Civilization = game.addCiv(isPlayer = true)
        val theirs: Civilization = game.addCiv(isPlayer = true)

        init {
            if (switchOn != null) game.setConstant("promotionStrengthColumnsLikeVp", switchOn)
            ours.diplomacyFunctions.makeCivilizationsMeet(theirs)
            ours.getDiplomacyManager(theirs)!!.declareWar()
        }

        fun tile(q: Int, r: Int): Tile = game.getTile(q, r)

        private var probes = 0

        /** A tile far from the fights, one for each call */
        fun probeTile(): Tile = tile(probes++ - 6, -6)

        /** A unit of strength 8 (a Warrior), or of strength 5 and ranged strength 10 (range 2) when [ranged], with the uniques on it from its creation */
        fun unit(civ: Civilization, tile: Tile, ranged: Boolean = false, vararg uniques: String): MapUnit {
            val base = game.createBaseUnit(if (ranged) "Archery" else "Sword", *uniques)
            base.movement = 2
            base.strength = if (ranged) 5 else 8
            base.rangedStrength = if (ranged) 10 else 0
            base.range = 2
            return game.addUnit(base.name, civ, tile)
        }

        fun fortified(unit: MapUnit, turns: Int): MapUnit {
            unit.fortify()
            unit.turnsFortified = turns
            return unit
        }

        fun attack(attacker: MapUnit, defender: MapUnit, from: Tile = attacker.getTile(), ignoreFlanking: Boolean = false, quickAndDirty: Boolean = false) =
            BattleDamage.getAttackingStrength(MapUnitCombatant(attacker), MapUnitCombatant(defender), from, ignoreFlanking, quickAndDirty)

        fun defend(attacker: MapUnit, defender: MapUnit, ignoreFlanking: Boolean = false) =
            BattleDamage.getDefendingStrength(MapUnitCombatant(attacker), MapUnitCombatant(defender), attacker.getTile(), ignoreFlanking)
    }

    // ---------------------------------------------------------------- CombatChange

    @Test
    fun `combat change adds to the melee attack and to the defense, not to a ranged attack`() {
        val duel = Duel(true)
        val change = "[3] base combat strength"
        val brute = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf(change, "[2] base combat strength"))
        val plain = duel.unit(duel.theirs, duel.tile(1, 0))
        // CvUnit::GetBaseCombatStrength is the entry's 8 plus every CombatChange: 8 + 3 + 2
        assertEquals(13f, duel.attack(brute, plain), 0.001f)
        assertEquals(8f, duel.attack(plain, brute), 0.001f)
        assertEquals(13f, duel.defend(plain, brute), 0.001f)

        // A ranged attack uses GetMaxRangedCombatStrength, the ranged base 10; a ranged unit defending against a ranged attack too; against a melee attack its 5 + 4
        val archer = duel.unit(duel.ours, duel.tile(-1, 0), ranged = true, "[4] base combat strength")
        val target = duel.unit(duel.theirs, duel.tile(1, -1), ranged = true, "[4] base combat strength")
        val melee = duel.unit(duel.ours, duel.tile(2, 2))
        assertEquals(10f, duel.attack(archer, target), 0.001f)
        assertEquals(10f, duel.defend(archer, target), 0.001f)
        assertEquals(9f, duel.defend(melee, target), 0.001f)
    }

    @Test
    fun `combat change is not read with the switch off`() {
        val duel = Duel(false)
        val brute = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[3] base combat strength"))
        val plain = duel.unit(duel.theirs, duel.tile(1, 0))
        assertEquals(8f, duel.attack(brute, plain), 0.001f)
        assertEquals(8f, duel.defend(plain, brute), 0.001f)
    }

    @Test
    fun `the live ruleset applies attack fortified without opting in`() {
        val duel = Duel(null)
        val attacker = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+50]% Strength when attacking fortified units"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        UnitTurnManager(target).endTurn()
        assertEquals(12f, duel.attack(attacker, target, ignoreFlanking = true), 0.001f)
    }

    // ---------------------------------------------------------------- AttackFortifiedMod

    @Test
    fun `attack fortified applies only against a unit that has built up fortification`() {
        val duel = Duel(true)
        val volley = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+50]% Strength when attacking fortified units"))
        val covering = duel.unit(duel.ours, duel.tile(0, 1), uniques = arrayOf("[-50]% Strength when attacking fortified units"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        // the flanking of the other attackers is left out, it is not what is measured
        assertEquals(8f, duel.attack(volley, target, ignoreFlanking = true), 0.001f)
        duel.fortified(target, 0) // has just begun to fortify: its Fortification bonus is 0, so it is not fortified here
        assertEquals(8f, duel.attack(volley, target, ignoreFlanking = true), 0.001f)
        duel.fortified(target, 2)
        assertEquals(12f, duel.attack(volley, target, ignoreFlanking = true), 0.001f)
        assertEquals(4f, duel.attack(covering, target, ignoreFlanking = true), 0.001f)

        // the ranged attack reads it too: 10 x (1 + 50%)
        val archer = duel.unit(duel.ours, duel.tile(-1, 0), ranged = true, "[+50]% Strength when attacking fortified units")
        assertEquals(15f, duel.attack(archer, target, ignoreFlanking = true), 0.001f)
    }

    @Test
    fun `stationary units fortify without an order and movement clears it`() {
        val duel = Duel(true)
        val volley = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+50]% Strength when attacking fortified units"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        assertEquals(null, target.action)
        assertEquals(8f, duel.attack(volley, target, ignoreFlanking = true), 0.001f)
        UnitTurnManager(target).endTurn()
        assertEquals(12f, duel.attack(volley, target, ignoreFlanking = true), 0.001f)
        assertEquals(9.6f, duel.defend(volley, target, ignoreFlanking = true), 0.001f)
        assertEquals(true, target.clone().vpFortified)
        UnitTurnManager(target).endTurn()
        assertEquals(9.6f, duel.defend(volley, target, ignoreFlanking = true), 0.001f)
        target.useMovementPoints(1f)
        assertEquals(8f, duel.attack(volley, target, ignoreFlanking = true), 0.001f)
        assertEquals(8f, duel.defend(volley, target, ignoreFlanking = true), 0.001f)
    }

    @Test
    fun `simulated movement removes both fortification and attack fortified strength`() {
        val duel = Duel(true)
        val attacker = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+50]% Strength when attacking fortified units"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        target.vpFortified = true
        val attack = MapUnitCombatant(attacker)
        fun strengths(tile: Tile, moved: Boolean) = SimCombatant(target, tile, target.health, moved).let {
            BattleDamage.getAttackingStrength(attack, it, attacker.getTile(), ignoreFlanking = true) to
                BattleDamage.getDefendingStrength(attack, it, attacker.getTile(), ignoreFlanking = true)
        }
        val stationary = strengths(target.getTile(), false)
        assertEquals(12f, stationary.first, 0.001f)
        assertEquals(9.6f, stationary.second, 0.001f)
        val returned = strengths(target.getTile(), true)
        assertEquals(8f, returned.first, 0.001f)
        assertEquals(8f, returned.second, 0.001f)
        val moved = strengths(duel.tile(2, 0), true)
        assertEquals(8f, moved.first, 0.001f)
        assertEquals(8f, moved.second, 0.001f)
        // Standing on another tile never keeps the fortification, whatever the caller says about movement
        val elsewhere = SimCombatant(target, duel.tile(2, 0), target.health, moved = false)
        assertEquals(8f, BattleDamage.getDefendingStrength(attack, elsewhere, attacker.getTile(), ignoreFlanking = true), 0.001f)
        assertEquals(true, target.vpFortified) // projecting a move must not change the live unit
    }

    @Test
    fun `attacking clears fortification when the attack exhausts movement`() {
        val duel = Duel(true)
        val archer = duel.unit(duel.ours, duel.tile(0, 0), ranged = true)
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        archer.vpFortified = true
        Battle.attack(MapUnitCombatant(archer), MapUnitCombatant(target))
        assertEquals(0f, archer.currentMovement, 0.001f)
        assertEquals(false, archer.vpFortified)
    }

    @Test
    fun `guard action shows the current VP fortification bonus`() {
        val duel = Duel(true)
        val unit = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf(
            "[+20]% extra fortification bonus", "Withdraws before melee combat <with [100]% chance>"))
        unit.action = UnitActionType.Guard.value
        unit.vpFortified = true
        unit.turnsFortified = 2
        val action = UnitActions.getUnitActions(unit, UnitActionType.Guard).single()
        assertTrue(action.title!!.contains("40%"))
        unit.vpFortified = false
        assertTrue(UnitActions.getUnitActions(unit, UnitActionType.Guard).single().title!!.contains("0%"))
    }

    @Test
    fun `moving to another tile or ending the turn after moving clears the fortified state`() {
        val duel = Duel(true)
        val unit = duel.unit(duel.theirs, duel.tile(1, 0))
        UnitTurnManager(unit).endTurn()
        assertEquals(true, unit.vpFortified)
        unit.moveThroughTile(duel.tile(2, 0))
        assertEquals(false, unit.vpFortified)
        UnitTurnManager(unit).endTurn()
        assertEquals(true, unit.vpFortified)
        unit.currentMovement = 0f // moved this turn without any movement call clearing the flag
        UnitTurnManager(unit).endTurn()
        assertEquals(false, unit.vpFortified)
    }

    @Test
    fun `the fortified state is never written with the switch off`() {
        val duel = Duel(false)
        val unit = duel.unit(duel.theirs, duel.tile(1, 0))
        unit.useMovementPoints(1f)
        unit.moveThroughTile(duel.tile(2, 0))
        UnitTurnManager(unit).endTurn()
        assertEquals(null, unit.vpFortified)
        assertEquals(null, unit.clone().vpFortified)
    }

    @Test
    fun `attack fortified is not read with the switch off`() {
        val duel = Duel(false)
        val volley = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+50]% Strength when attacking fortified units"))
        val target = duel.fortified(duel.unit(duel.theirs, duel.tile(1, 0)), 2)
        assertEquals(8f, duel.attack(volley, target, ignoreFlanking = true), 0.001f)
    }

    // ---------------------------------------------------------------- FortifiedModifier

    @Test
    fun `fortified modifier adds to the fortification bonus once and never below zero`() {
        val duel = Duel(true)
        val attacker = duel.unit(duel.ours, duel.tile(0, 0))
        val horse = duel.unit(duel.theirs, duel.tile(1, 0), uniques = arrayOf("[+20]% extra fortification bonus"))
        assertEquals(8f, duel.defend(attacker, horse, ignoreFlanking = true), 0.001f)
        // 1 turn of fortification is 20%, plus the 20% of the promotion: 8 x 1.4
        duel.fortified(horse, 1)
        assertEquals(11.2f, duel.defend(attacker, horse, ignoreFlanking = true), 0.001f)
        // VP fortification remains 20% after the second turn: 8 x (1 + .20 + .20).
        horse.turnsFortified = 2
        assertEquals(11.2f, duel.defend(attacker, horse, ignoreFlanking = true), 0.001f)
        // just begun to fortify: 0 turns, and the promotion adds nothing yet
        horse.turnsFortified = 0
        assertEquals(8f, duel.defend(attacker, horse, ignoreFlanking = true), 0.001f)

        val weak = duel.unit(duel.theirs, duel.tile(2, 0), uniques = arrayOf("[-50]% extra fortification bonus"))
        duel.fortified(weak, 1) // 20 - 50 is below 0: 0
        assertEquals(8f, duel.defend(attacker, weak, ignoreFlanking = true), 0.001f)
    }

    @Test
    fun `fortified modifier is not read with the switch off`() {
        val duel = Duel(false)
        val attacker = duel.unit(duel.ours, duel.tile(0, 0))
        val horse = duel.fortified(duel.unit(duel.theirs, duel.tile(1, 0), uniques = arrayOf("[+20]% extra fortification bonus")), 1)
        assertEquals(9.6f, duel.defend(attacker, horse, ignoreFlanking = true), 0.001f)
    }

    // ---------------------------------------------------------------- NoAdjacentUnitMod

    @Test
    fun `no adjacent unit counts only military units of the civilization next to the tile the unit fights from`() {
        val duel = Duel(true)
        val infiltrator = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+10]% Strength when no friendly military unit is adjacent"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        assertEquals(8.8f, duel.attack(infiltrator, target), 0.001f)

        // the enemy next to the attacker, and a friendly civilian, are not friendly military units
        duel.unit(duel.theirs, duel.tile(0, 1))
        duel.game.addUnit("Worker", duel.ours, duel.tile(-1, 0))
        assertEquals(8.8f, duel.attack(infiltrator, target), 0.001f)

        // a unit of the civilization on a neighbour of the tile the attack is made from; from a tile with no such neighbour the bonus stays
        val friend = duel.unit(duel.ours, duel.tile(-1, -1))
        assertTrue(friend.getTile() in infiltrator.getTile().neighbors)
        assertEquals(8f, duel.attack(infiltrator, target), 0.001f)
        val farTile = duel.tile(-4, 0)
        assertTrue(friend.getTile() !in farTile.neighbors)
        assertEquals(8.8f, duel.attack(infiltrator, target, from = farTile), 0.001f)

        // BattleDamage.getAttackModifiers(ignoreFlanking, quickAndDirty): VP leaves the adjacency bonuses out
        val loner = duel.unit(duel.ours, duel.tile(0, -3), uniques = arrayOf("[+10]% Strength when no friendly military unit is adjacent"))
        val farTarget = duel.unit(duel.theirs, duel.tile(1, -3))
        assertEquals(8.8f, duel.attack(loner, farTarget), 0.001f)
        assertEquals(8f, duel.attack(loner, farTarget, ignoreFlanking = true), 0.001f)
        assertEquals(8f, duel.attack(loner, farTarget, quickAndDirty = true), 0.001f)
    }

    @Test
    fun `no adjacent unit also applies to a defender with no friendly military unit next to it`() {
        val duel = Duel(true)
        val attacker = duel.unit(duel.ours, duel.tile(0, 0))
        val defender = duel.unit(duel.theirs, duel.tile(1, 0), uniques = arrayOf("[+10]% Strength when no friendly military unit is adjacent"))
        assertEquals(8.8f, duel.defend(attacker, defender), 0.001f)
        duel.unit(duel.theirs, duel.tile(2, 0))
        assertEquals(8f, duel.defend(attacker, defender), 0.001f)
    }

    @Test
    fun `no adjacent unit is not read with the switch off`() {
        val duel = Duel(false)
        val infiltrator = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+10]% Strength when no friendly military unit is adjacent"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        assertEquals(8f, duel.attack(infiltrator, target), 0.001f)
    }

    // ---------------------------------------------------------------- CombatModPerCSAlliance

    private fun allyCityStates(duel: Duel, count: Int) {
        repeat(count) { index ->
            val state = duel.game.addCiv(cityStateType = "Cultured")
            duel.game.addCity(state, duel.tile(index - 2, 4))
            state.allyCiv = duel.ours
        }
    }

    @Test
    fun `strength per allied City-State counts the allies up to the cap and ignores a negative amount`() {
        val duel = Duel(true)
        val philhellene = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+5]% Strength per allied City-State"))
        val penalised = duel.unit(duel.ours, duel.tile(0, 1), uniques = arrayOf("[-5]% Strength per allied City-State"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        assertEquals(8f, duel.attack(philhellene, target, ignoreFlanking = true), 0.001f)
        allyCityStates(duel, 2)
        assertEquals(8.8f, duel.attack(philhellene, target, ignoreFlanking = true), 0.001f)
        assertEquals(8f, duel.attack(penalised, target, ignoreFlanking = true), 0.001f)
        // 2 allies are over a cap of 1
        duel.game.setConstant("cityStateAllyStrengthCap", 1)
        assertEquals(8.4f, duel.attack(philhellene, target, ignoreFlanking = true), 0.001f)
        duel.game.setConstant("cityStateAllyStrengthCap", 5)
        // defense reads it too
        assertEquals(8.8f, duel.defend(target, philhellene, ignoreFlanking = true), 0.001f)
    }

    @Test
    fun `strength per allied City-State is not read with the switch off or for a City-State unit`() {
        val off = Duel(false)
        allyCityStates(off, 2)
        val philhellene = off.unit(off.ours, off.tile(0, 0), uniques = arrayOf("[+5]% Strength per allied City-State"))
        val target = off.unit(off.theirs, off.tile(1, 0))
        assertEquals(8f, off.attack(philhellene, target, ignoreFlanking = true), 0.001f)

        val on = Duel(true)
        val state = on.game.addCiv(cityStateType = "Cultured")
        on.game.addCity(state, on.tile(0, 4))
        state.allyCiv = on.ours
        val stateUnit = on.unit(state, on.tile(0, 0), uniques = arrayOf("[+5]% Strength per allied City-State"))
        state.diplomacyFunctions.makeCivilizationsMeet(on.theirs)
        state.getDiplomacyManager(on.theirs)!!.declareWar()
        assertEquals(8f, on.attack(stateUnit, on.unit(on.theirs, on.tile(1, 0)), ignoreFlanking = true), 0.001f)
    }

    // ---------------------------------------------------------------- AttackWoundedModifier

    @Test
    fun `wounded target promotion applies on attack but not on defense with VP strength enabled`() {
        val duel = Duel(true)
        val charge = duel.unit(duel.ours, duel.tile(0, 0))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        val promotion = duel.game.createUnitPromotion("[+50]% Strength <vs [Wounded] units>")
        charge.promotions.addPromotion(promotion.name, isFree = true)
        target.health = 90
        // 8 * 1.5 = 12 when the enemy is wounded and charge attacks.
        assertEquals(12f, duel.attack(charge, target, ignoreFlanking = true), 0.001f)
        // Defending against the same wounded enemy does not use AttackWoundedModifier.
        assertEquals(8f, duel.defend(target, charge, ignoreFlanking = true), 0.001f)
    }

    @Test
    fun `wounded target promotion retains defense bonus with VP strength disabled`() {
        val duel = Duel(false)
        val charge = duel.unit(duel.ours, duel.tile(0, 0))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        val promotion = duel.game.createUnitPromotion("[+50]% Strength <vs [Wounded] units>")
        charge.promotions.addPromotion(promotion.name, isFree = true)
        target.health = 90
        assertEquals(12f, duel.defend(target, charge, ignoreFlanking = true), 0.001f)
    }

    @Test
    fun `city attack promotion does not defend against a city strike`() {
        val duel = Duel(true)
        val siege = duel.unit(duel.ours, duel.tile(0, 0))
        val promotion = duel.game.createUnitPromotion("[+50]% Strength <vs cities>")
        siege.promotions.addPromotion(promotion.name, isFree = true)
        val city = CityCombatant(duel.game.addCity(duel.theirs, duel.tile(2, 0)))
        val unit = MapUnitCombatant(siege)
        assertEquals(12f, BattleDamage.getAttackingStrength(unit, city, siege.getTile(), ignoreFlanking = true), 0.001f)
        assertEquals(8f, BattleDamage.getDefendingStrength(city, unit, city.getTile(), ignoreFlanking = true), 0.001f)
    }

    // ---------------------------------------------------------------- FlankAttackModifier

    @Test
    fun `VP flanking adds promotion amounts and subtracts opposing flank power`() {
        val duel = Duel(true)
        val attacker = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+5]% to Flank Attack bonuses"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        duel.unit(duel.ours, duel.tile(2, 0))
        // One friend: 8 * (100 + 10 + 5) / 100 = 9.2.
        assertEquals(9.2f, duel.attack(attacker, target), 0.001f)
        duel.unit(duel.ours, duel.tile(1, 1))
        // Two friends: 8 * (100 + 2 * 15) / 100 = 10.4.
        assertEquals(10.4f, duel.attack(attacker, target), 0.001f)
        duel.unit(duel.theirs, duel.tile(-1, 0))
        // One opposing flanker reduces the count from two to one.
        assertEquals(9.2f, duel.attack(attacker, target), 0.001f)
    }

    @Test
    fun `flanking retains the old multiplier when VP strength columns are off`() {
        val duel = Duel(false)
        val attacker = duel.unit(duel.ours, duel.tile(0, 0), uniques = arrayOf("[+50]% to Flank Attack bonuses"))
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        duel.unit(duel.ours, duel.tile(2, 0))
        // Old arithmetic multiplies the 10% base by 1.5: 8 * 1.15 = 9.2.
        assertEquals(9.2f, duel.attack(attacker, target), 0.001f)
    }

    // ---------------------------------------------------------------- RangedFlankAttack

    @Test
    fun `a ranged attack with ranged flank attack gets the flanking bonus`() {
        val duel = Duel(true)
        val envelopment = duel.unit(duel.ours, duel.tile(-1, 0), ranged = true, "Ranged attacks get the flanking bonus")
        val plainArcher = duel.unit(duel.ours, duel.tile(-1, 1), ranged = true)
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        assertEquals(10f, duel.attack(envelopment, target), 0.001f)
        // a unit of ours next to the target, away from the archers: one flanking unit, 10%
        val helperTile = duel.tile(2, 0)
        assertTrue(helperTile in target.getTile().neighbors && helperTile !in envelopment.getTile().neighbors)
        duel.unit(duel.ours, helperTile)
        assertEquals(11f, duel.attack(envelopment, target), 0.001f)
        assertEquals(10f, duel.attack(plainArcher, target), 0.001f)
        // the tactical simulation asks without unit adjacency
        assertEquals(10f, duel.attack(envelopment, target, quickAndDirty = true), 0.001f)
        assertEquals(10f, duel.attack(envelopment, target, ignoreFlanking = true), 0.001f)
    }

    @Test
    fun `VP ranged flank adds flat points per friend without subtracting opposing flankers`() {
        val duel = Duel(true)
        val archer = duel.unit(duel.ours, duel.tile(-1, 0), ranged = true,
            "Ranged attacks get the flanking bonus", "[+5]% to Flank Attack bonuses")
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        duel.unit(duel.ours, duel.tile(2, 0))
        assertEquals(11.5f, duel.attack(archer, target), 0.001f)
        duel.unit(duel.ours, duel.tile(1, 1))
        duel.unit(duel.theirs, duel.tile(-2, 0))
        assertEquals(13f, duel.attack(archer, target), 0.001f)
    }

    @Test
    fun `ranged flank attack is not read with the switch off`() {
        val duel = Duel(false)
        val envelopment = duel.unit(duel.ours, duel.tile(-1, 0), ranged = true, "Ranged attacks get the flanking bonus")
        val target = duel.unit(duel.theirs, duel.tile(1, 0))
        duel.unit(duel.ours, duel.tile(2, 0))
        assertEquals(10f, duel.attack(envelopment, target), 0.001f)
    }

    // ---------------------------------------------------------------- projection

    private fun candidate(duel: Duel, field: String, vararg uniques: String): PromotionProjection<*> {
        val unit = duel.unit(duel.ours, duel.probeTile())
        val promotion = duel.game.createUnitPromotion(*uniques)
        return PromotionProjectionCoverage.project(unit, promotion).getValue(field)
    }

    private fun own(duel: Duel, field: String, vararg uniques: String): PromotionProjection<*> {
        val unit = duel.unit(duel.ours, duel.probeTile())
        unit.promotions.addPromotion(duel.game.createUnitPromotion(*uniques).name, isFree = true)
        return PromotionProjectionCoverage.projectors.getValue(field).own(unit)
    }

    private val columns = listOf(
        Triple("attackFortified", "[+50]% Strength when attacking fortified units", 50),
        Triple("noAdjacentUnit", "[+10]% Strength when no friendly military unit is adjacent", 10),
        Triple("combatChange", "[6] base combat strength", 6),
        Triple("fortifiedModifier", "[+20]% extra fortification bonus", 20),
        Triple("combatPerAlliance", "[+5]% Strength per allied City-State", 5),
    )

    @Test
    fun `the strength columns project the unique with the switch on and zero with it off`() {
        for ((field, unique, amount) in columns) {
            assertEquals(field, PromotionProjection.Value(amount), candidate(Duel(true), field, unique))
            assertEquals(field, PromotionProjection.Value(0), candidate(Duel(false), field, unique))
        }
    }

    @Test
    fun `a conditional strength column is unprojectable`() {
        val duel = Duel(true)
        val reason = candidate(duel, "attackFortified", "[+50]% Strength when attacking fortified units <when attacking>")
        assertTrue(reason is PromotionProjection.Unprojectable)
    }

    @Test
    fun `the held sums of the strength columns and of ranged flank attack are the unit's own`() {
        val duel = Duel(true)
        assertEquals(PromotionProjection.Value(50), own(duel, "ownAttackFortified", "[+50]% Strength when attacking fortified units"))
        assertEquals(PromotionProjection.Value(true), own(duel, "ownRangedFlankAttack", "Ranged attacks get the flanking bonus"))
        assertEquals(PromotionProjection.Value(true), candidate(duel, "rangedFlankAttack", "Ranged attacks get the flanking bonus"))
        assertEquals(PromotionProjection.Value(false), candidate(duel, "rangedFlankAttack", "[+10]% Strength"))
        val off = Duel(false)
        assertEquals(PromotionProjection.Value(false), own(off, "ownRangedFlankAttack", "Ranged attacks get the flanking bonus"))
        assertEquals(PromotionProjection.Value(0), own(off, "ownAttackFortified", "[+50]% Strength when attacking fortified units"))
    }

    @Test
    fun `base combat strength, allies and the ally cap of a unit follow the Historia effects`() {
        val duel = Duel(true)
        val unit = duel.unit(duel.ours, duel.tile(0, 0))
        unit.promotions.addPromotion(duel.game.createUnitPromotion("[3] base combat strength").name, isFree = true)
        unit.promotions.addPromotion(duel.game.createUnitPromotion("[2] base combat strength").name, isFree = true)
        allyCityStates(duel, 3)
        duel.game.setConstant("cityStateAllyStrengthCap", 4)
        val projected = PromotionContextProjector.project(unit)
        assertEquals(PromotionProjection.Value(13), projected.getValue("baseCombatStrength"))
        assertEquals(PromotionProjection.Value(3), projected.getValue("allies"))
        assertEquals(PromotionProjection.Value(4), projected.getValue("allianceCap"))

        val off = Duel(false)
        val offUnit = off.unit(off.ours, off.tile(0, 0), uniques = arrayOf("[3] base combat strength"))
        assertEquals(PromotionProjection.Value(8), PromotionContextProjector.project(offUnit).getValue("baseCombatStrength"))
    }
}
