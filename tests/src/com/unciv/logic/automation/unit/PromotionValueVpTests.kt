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
