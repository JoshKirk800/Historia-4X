package com.unciv.logic.automation.unit

import com.unciv.models.ModConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PromotionValueVpTests {
    private fun score(input: PromotionValueVpInput) = PromotionValueVp.partialValue(input)

    @Test
    fun `switch defaults off`() = assertFalse(ModConstants().promotionValueLikeVp)

    @Test
    fun `clamps flavors at both bounds and preserves interior`() {
        assertEquals(3.0, score(PromotionValueVpInput(offense = -4, defense = 0, cityDefense = 1, combatPercent = 1)), 0.0)
        assertEquals(60.0, score(PromotionValueVpInput(offense = 21, defense = 50, cityDefense = 20, combatPercent = 1)), 0.0)
        assertEquals(12.0, score(PromotionValueVpInput(offense = 3, defense = 4, cityDefense = 5, combatPercent = 1)), 0.0)
        assertEquals(3.0, score(PromotionValueVpInput(offense = 1, ranged = 100, vsUnhappy = 1)), 0.0)
    }

    @Test
    fun `instant heal needs half damage and the candidate flag`() {
        val input = PromotionValueVpInput(instantHeal = true, maxHitPoints = 100)
        assertEquals(0.0, score(input.copy(damage = 49)), 0.0)
        assertEquals(1000.0, score(input.copy(damage = 50)), 0.0)
        assertEquals(0.0, score(input.copy(damage = 50, instantHeal = false)), 0.0)
    }

    @Test
    fun `numeric terms use their independent factors`() {
        val input = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, ranged = 7)
        assertEquals(90.0, score(input.copy(combatPercent = 10)), 0.0)
        assertEquals(72.0, score(input.copy(combatPerAlliance = 2, allies = 4, allianceCap = 5)), 0.0)
        assertEquals(90.0, score(input.copy(combatPerAlliance = 2, allies = 5, allianceCap = 5)), 0.0)
        assertEquals(90.0, score(input.copy(combatPerAlliance = 2, allies = 7, allianceCap = 5)), 0.0)
        assertEquals(27.0, score(input.copy(combatPerLevel = 3, level = 1)), 0.0)
        assertEquals(108.0, score(input.copy(combatPerLevel = 3, level = 4)), 0.0)
        assertEquals(9.0, score(input.copy(vsUnhappy = 5)), 0.0)
        assertEquals(-9.0, score(input.copy(vsUnhappy = -5)), 0.0)
        assertEquals(0.0, score(input), 0.0)
    }

    @Test
    fun `combat terms preserve float widening and double division`() {
        // O=2 D=3 C=4: attack sum 9, defense sum 7. The f literals are binary32 widened.
        val base = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4,
            canAttackRanged = true, baseMoves = 2, range = 3)
        assertEquals(31.499999463558197, score(base.copy(attackMod = 3, ownAttackModifier = 2)), 0.0)
        assertEquals(0.0, score(base.copy(ownAttackModifier = 2)), 0.0)
        assertEquals(18.899999678134918, score(base.copy(rangedAttackModifier = 3)), 0.0)
        assertEquals(7.349999874830246, score(base.copy(defenseMod = 3)), 0.0)
        assertEquals(-126.0, score(base.copy(changeDamageValue = 3)), 0.0)
        assertEquals(-42.0, score(base.copy(damageTakenMod = 3)), 0.0)
        assertEquals(4.2, score(base.copy(influenceFromCombatXpTimes100 = 3)), 0.0)
        assertEquals(13.5, score(base.copy(maxHitPointsChange = 3)), 0.0)
        assertEquals(3.5, score(base.copy(rangedDefenseMod = 3)), 0.0)
        assertEquals(-3.5, score(base.copy(rangedDefenseMod = -3)), 0.0)
        assertEquals(21.0, score(base.copy(rangedDefenseMod = 3, baseMoves = 0, range = 0)), 0.0)
        assertEquals(21.0, score(base.copy(rangedDefenseMod = 3, baseMoves = 1, range = 1)), 0.0)
        val melee = base.copy(canAttackRanged = false)
        assertEquals(18.0000002682209, score(melee.copy(attackMod = 3, ownAttackModifier = 2)), 0.0)
        assertEquals(14.699999749660492, score(melee.copy(defenseMod = 3)), 0.0)
        assertEquals(21.0, score(melee.copy(maxHitPointsChange = 3)), 0.0)
        assertEquals(10.5, score(melee.copy(rangedDefenseMod = 3)), 0.0)
    }

    @Test
    fun `all combat terms follow the earlier terms`() {
        // O=2 D=3 C=4 R=7, F=9, G=7. At half health and allies 7 capped at 5:
        // A = 1000 + 10*9 + 2*5*9 + 3*4*9 + (5*11)/6 = 1297 (55/6 truncates).
        // B ranged: 45*.7f + 27*.7f + 21*.35f -126 -42 +21/5 +27*.5 +21/2/3.
        // B melee: 45*.4f + 27*.7f + 21*.7f -126 -42 +21/5 +21 +21/2.
        // Widen each f literal before multiplication; add the terms left to right.
        val input = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, ranged = 7,
            instantHeal = true, damage = 50, maxHitPoints = 100, combatPercent = 10,
            combatPerAlliance = 2, allies = 7, allianceCap = 5, combatPerLevel = 3, level = 4, vsUnhappy = 5,
            attackMod = 3, ownAttackModifier = 2, rangedAttackModifier = 3,
            defenseMod = 3, changeDamageValue = 3, damageTakenMod = 3,
            influenceFromCombatXpTimes100 = 3, maxHitPointsChange = 3, rangedDefenseMod = 3,
            canAttackRanged = true, baseMoves = 2, range = 3)
        assertEquals(1207.9499990165234, score(input), 0.0)
        assertEquals(1216.2999996960164, score(input.copy(canAttackRanged = false)), 0.0)
    }

    @Test
    fun `terrain terms use candidate guards existing modifiers and local multipliers`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, mobile = 5, canAttackRanged = true,
            combatPercent = 1)
        // Existing combat contributes 6; each candidate and own modifier sum to 5.
        assertEquals(21.0, score(b.copy(openAttack = 3, ownOpenAttack = 2)), 0.0)
        assertEquals(36.0, score(b.copy(openAttack = 3, ownOpenAttack = 2, mounted = true)), 0.0)
        assertEquals(23.5, score(b.copy(openRangedAttack = 3, ownOpenRangedAttack = 2)), 0.0)
        assertEquals(41.0, score(b.copy(openRangedAttack = 3, ownOpenRangedAttack = 2, mounted = true)), 0.0)
        assertEquals(6.0, score(b.copy(openRangedAttack = 3, canAttackRanged = false)), 0.0)
        assertEquals(16.5, score(b.copy(openDefense = 3, ownOpenDefense = 2)), 0.0)
        assertEquals(18.0, score(b.copy(roughAttack = 3, ownRoughAttack = 2)), 0.0)
        assertEquals(12.0, score(b.copy(roughAttack = 3, ownRoughAttack = 2, mounted = true)), 0.0)
        assertEquals(20.0, score(b.copy(roughRangedAttack = 3, ownRoughRangedAttack = 2)), 0.0)
        assertEquals(6.0, score(b.copy(roughRangedAttack = 3, canAttackRanged = false)), 0.0)
        assertEquals(16.5, score(b.copy(roughDefense = 3, ownRoughDefense = 2)), 0.0)
        assertEquals(11.25, score(b.copy(roughDefense = 3, ownRoughDefense = 2, mounted = true)), 0.0)
        assertEquals(37.5, score(b.copy(outsideFriendlyLands = 3, ownOutsideFriendlyLands = 2)), 1e-14)
        assertEquals(53.25, score(b.copy(outsideFriendlyLands = 3, ownOutsideFriendlyLands = 2, plotOwnerAtWar = true)), 1e-14)
        assertEquals(6.0, score(b.copy(ownOpenAttack = 9, ownOpenRangedAttack = 9, ownOpenDefense = 9,
            ownRoughAttack = 9, ownRoughRangedAttack = 9, ownRoughDefense = 9, ownOutsideFriendlyLands = 9)), 0.0)
        // 0.3 is a C++ double, not 0.3f widened to double.
        assertEquals(3.0, score(PromotionValueVpInput(offense = 2, defense = 3, mobile = 5, openAttack = 1)), 0.0)
        assertEquals(0.8999999999999999, score(PromotionValueVpInput(mobile = -10, openAttack = 1)), 0.0)
        assertEquals(6.6, score(PromotionValueVpInput(mobile = 99, openAttack = 1)), 0.0)
    }

    @Test
    fun `all three slices accumulate before local modifiers`() {
        // A = 1297. B is the ordered sequence in the preceding mixed test.
        // C ranged, unmounted, peace: 15 + 17.5 + 10.5 + 12 + 14 + 10.5 + 31.5.
        // Mounted war: 30 + 35 + 10.5 + 6 + 14 + 5.25 + 47.25.
        // Melee omits both ranged terrain terms; other C terms retain their ordering.
        val b = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, ranged = 7, mobile = 5,
            instantHeal = true, damage = 50, maxHitPoints = 100, combatPercent = 10,
            combatPerAlliance = 2, allies = 7, allianceCap = 5, combatPerLevel = 3, level = 4, vsUnhappy = 5,
            attackMod = 3, ownAttackModifier = 2, rangedAttackModifier = 3, defenseMod = 3,
            changeDamageValue = 3, damageTakenMod = 3, influenceFromCombatXpTimes100 = 3,
            maxHitPointsChange = 3, rangedDefenseMod = 3, canAttackRanged = true, baseMoves = 2, range = 3,
            openAttack = 3, ownOpenAttack = 2, openRangedAttack = 3, ownOpenRangedAttack = 2,
            openDefense = 3, ownOpenDefense = 2, roughAttack = 3, ownRoughAttack = 2,
            roughRangedAttack = 3, ownRoughRangedAttack = 2, roughDefense = 3, ownRoughDefense = 2,
            outsideFriendlyLands = 3, ownOutsideFriendlyLands = 2)
        assertEquals(1318.9499990165234, score(b), 0.0)
        assertEquals(1355.9499990165234, score(b.copy(mounted = true, plotOwnerAtWar = true)), 0.0)
        assertEquals(1295.7999996960164, score(b.copy(canAttackRanged = false)), 0.0)
        assertEquals(1315.2999996960164, score(b.copy(canAttackRanged = false, mounted = true, plotOwnerAtWar = true)), 0.0)
    }

    @Test
    fun `mixed score retains source integer order`() {
        // O,D,C,R = 1,20,3,7 after clamping; F=24. 1000+240+240+288+45/6 = 1775.
        val input = PromotionValueVpInput(offense = 0, defense = 25, cityDefense = 3, ranged = 7,
            maxHitPoints = 100, damage = 50, instantHeal = true, combatPercent = 10,
            combatPerAlliance = 2, allies = 7, allianceCap = 5, combatPerLevel = 3, level = 4, vsUnhappy = 5)
        assertEquals(1775.0, score(input), 0.0)
        assertEquals(775.0, score(input.copy(damage = 49)), 0.0)
        assertEquals(-7.0, score(input.copy(instantHeal = false, combatPercent = 0,
            combatPerAlliance = 0, combatPerLevel = 0, vsUnhappy = -5)), 0.0)
    }
}
