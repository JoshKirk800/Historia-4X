package com.unciv.logic.battle

import com.unciv.logic.map.mapunit.VpPlague

/**
 *  Where combat hands plagues over (slice P4): the five calls of CvUnit::DoPlagueTransfer in Vox Populi's combat generators, all only with the ModConstants `plagueLikeVp`.
 *  [Battle.takeDamage] is where both of its callers meet, so the two entry points below are called from there. A plague row is read from the promotions of the real unit,
 *  also for the extra ranged attack ([Battle.FakeUnitForExtraRangedAttack] is a [MapUnitCombatant] of the real unit), and only a unit takes part: a city neither inflicts nor receives.
 *
 *  - A melee attack on a unit that does not get captured: V:CvUnitCombat.cpp:201-206 (CvUnitCombat::GenerateMeleeCombatInfo). The attacker infects the defender, then the defender infects the attacker
 *    unless the defender [can attack at range][defenderCanAttackRanged], a range of CvUnit::IsCanAttackRanged. This runs after the damage is worked out, so the ailment never changes the damage of that attack.
 *    A melee attack on a city is a branch of its own in VP (V:CvUnitCombat.cpp:101-182) and calls nothing. VP never rolls melee against a civilian: it captures it (CvUnitCombat::Attack), as [Battle.takeDamage] does.
 *  - A ranged attack on a unit: V:CvUnitCombat.cpp:612-637 (CvUnitCombat::GenerateRangedCombatInfo): attacker to defender only, after the damage is capped. A city target (and the city's own ranged attack) calls nothing.
 *    The Zulu spear throw ([Battle.tryExtraRangedAttack]) is a ranged attack of the real unit in VP (V:CvUnitCombat.cpp:3489-3491), so it transfers like any.
 *  - An air strike on a unit: V:CvUnitCombat.cpp:1425-1448 (CvUnitCombat::GenerateAirCombatInfo): attacker to defender, then defender to attacker if the defender's air strike defence damage is above 0,
 *    BOTH BEFORE the damage of the attack is worked out (CvUnit::GetAirCombatDamage), so a plague can change that very attack. A successful interception ends the attack before that point
 *    ([Battle.attack] returns before [Battle.takeDamage]); a bombing of a city and an air sweep (CvUnitCombat::GenerateAirSweepCombatInfo) call nothing.
 *
 *  The defender's air strike defence damage is [BattleDamage.calculateDamageToAttacker] of the same two combatants, which is what the defender would do to the bomber: CvUnit::GetAirStrikeDefenseDamage with `airDefenseLikeVp`
 *  ([BattleDamage.airStrikeDefenseDamage]), the ordinary retaliation without it. It draws nothing from a random generator: its randomness is the turn and the attacker's tile, as everything in [BattleDamage].
 */
internal object BattlePlague {
    private enum class Kind { None, Melee, Ranged, AirStrike }

    private fun kindOf(attacker: ICombatant, defender: ICombatant): Kind {
        if (attacker !is MapUnitCombatant || defender !is MapUnitCombatant) return Kind.None
        if (attacker.isAirUnit()) return if (defender.isAirUnit()) Kind.None else Kind.AirStrike
        if (attacker.isRanged()) return Kind.Ranged
        return if (defender.unit.isCivilian()) Kind.None else Kind.Melee
    }

    private fun switchOn(attacker: ICombatant) = attacker.getCivInfo().gameInfo.ruleset.modOptions.constants.plagueLikeVp

    /** CvUnit::IsCanAttackRanged (V:CvUnit.cpp:31370-31375): a range and a ranged strength. */
    private fun defenderCanAttackRanged(defender: MapUnitCombatant) = defender.isRanged() && defender.unit.getRange() > 0

    /** The transfers of an air strike on a unit, called before the damage of [attacker] and [defender] is worked out (V:CvUnitCombat.cpp:1441-1443). */
    fun beforeDamageIsWorkedOut(attacker: ICombatant, defender: ICombatant) {
        if (!switchOn(attacker) || kindOf(attacker, defender) != Kind.AirStrike) return
        attacker as MapUnitCombatant
        defender as MapUnitCombatant
        VpPlague.doPlagueTransfer(attacker.unit, defender.unit, attacking = true)
        if (BattleDamage.calculateDamageToAttacker(attacker, defender) > 0)
            VpPlague.doPlagueTransfer(defender.unit, attacker.unit, attacking = false)
    }

    /** The transfers of a melee or ranged attack on a unit, called when the damage is worked out and before it is dealt (V:CvUnitCombat.cpp:204-206, 637). */
    fun afterDamageIsWorkedOut(attacker: ICombatant, defender: ICombatant) {
        if (!switchOn(attacker)) return
        val kind = kindOf(attacker, defender)
        if (kind != Kind.Melee && kind != Kind.Ranged) return
        attacker as MapUnitCombatant
        defender as MapUnitCombatant
        VpPlague.doPlagueTransfer(attacker.unit, defender.unit, attacking = true)
        if (kind == Kind.Melee && !defenderCanAttackRanged(defender))
            VpPlague.doPlagueTransfer(defender.unit, attacker.unit, attacking = false)
    }
}
