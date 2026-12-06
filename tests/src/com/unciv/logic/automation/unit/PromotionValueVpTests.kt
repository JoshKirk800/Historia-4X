package com.unciv.logic.automation.unit

import com.unciv.models.ModConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PromotionValueVpTests {
    private fun score(input: PromotionValueVpInput) = PromotionValueVp.partialValue(input)

    @Test
    fun `health and flank terms retain local factors`() {
        val base = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, ranged = 5, mobile = 6, recon = 7)
        // (2+3)*11*.45 and *.2; (2+3+4)*7*.25 or *.4, mounted *1.5.
        assertEquals(24.75, score(base.copy(attackAboveHealth = 2, ownAttackAboveHealth = 3, canAttackRanged = true)), 0.0)
        assertEquals(11.0, score(base.copy(attackAboveHealth = 2, ownAttackAboveHealth = 3)), 0.0)
        assertEquals(15.75, score(base.copy(attackBelowHealth = 2, ownAttackBelowHealth = 3, ownHpHealedIfDefeatEnemy = 4, canAttackRanged = true)), 0.0)
        assertEquals(37.8, score(base.copy(attackBelowHealth = 2, ownAttackBelowHealth = 3, ownHpHealedIfDefeatEnemy = 4, mounted = true)), 1e-12)
        // (2+3)*11*.5 or *.4; mounted affects only the melee contribution.
        assertEquals(27.5, score(base.copy(attackWounded = 2, ownAttackWounded = 3, canAttackRanged = true, mounted = true)), 0.0)
        assertEquals(35.2, score(base.copy(attackWounded = 2, ownAttackWounded = 3, mounted = true)), 1e-12)
        assertEquals(22.0, score(base.copy(attackWounded = 2, ownAttackWounded = 3)), 0.0)
        // 2*9*1.6/2; 2*10/1.6*2; 2*19*125/100*.5.
        assertEquals(14.4, score(base.copy(adjacent = 2, baseMoves = 2)), 1e-12)
        assertEquals(25.0, score(base.copy(noAdjacentUnit = 2, baseMoves = 2)), 0.0)
        assertEquals(23.75, score(base.copy(adjacentCityDefense = 2, ownAdjacentCityDefense = 25)), 0.0)
        // 1*11*125/100*.5*floor((2+3)/2); 1*15*125/100*2.
        assertEquals(13.75, score(base.copy(flankAttack = 1, ownFlankAttack = 25, baseMoves = 3)), 0.0)
        assertEquals(37.5, score(base.copy(extraFlankPower = 1, ownFlankAttack = 25, baseMoves = 3)), 0.0)
        assertEquals(0.0, score(base.copy(flankAttack = -1, extraFlankPower = -1)), 0.0)
        // (2+6)*2*2*5; (2+3)*12*.3 or *6*.15.
        assertEquals(160.0, score(base.copy(rangedFlankAttack = true, canAttackRanged = true, baseMoves = 2, range = 2)), 0.0)
        assertEquals(0.0, score(base.copy(rangedFlankAttack = true, ownRangedFlankAttack = true, canAttackRanged = true)), 0.0)
        assertEquals(18.0, score(base.copy(attackFortified = 2, ownAttackFortified = 3, canAttackRanged = true)), 0.0)
        assertEquals(4.5, score(base.copy(attackFortified = 2, ownAttackFortified = 3)), 0.0)
    }

    @Test
    fun `movement guards recon clamp and per term multiplier scope`() {
        val base = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, mobile = 6)
        // 9*1.6 / max(1,m), and 10/1.6*max(1,m).
        for (moves in 0..2) {
            val divisor = if (moves == 2) 2 else 1
            assertEquals(14.4 / divisor, score(base.copy(adjacent = 1, baseMoves = moves)), 1e-12)
            assertEquals(6.25 * divisor, score(base.copy(noAdjacentUnit = 1, baseMoves = moves)), 0.0)
        }
        // Recon clamps to 1 and 20; odd movement truncates before multiplication.
        assertEquals(18.0, score(base.copy(extraFlankPower = 1, recon = -5, baseMoves = 3)), 0.0)
        assertEquals(84.0, score(base.copy(extraFlankPower = 1, recon = 100, baseMoves = 4)), 0.0)
        assertEquals(0.0, score(base.copy(flankAttack = 0, extraFlankPower = 0, ownFlankAttack = 50)), 0.0)
        assertEquals(0.0, score(base.copy(rangedFlankAttack = true)), 0.0)
        assertEquals(16.0, score(base.copy(rangedFlankAttack = true, canAttackRanged = true)), 0.0)
        assertEquals(16.0, score(base.copy(rangedFlankAttack = true, canAttackRanged = true, baseMoves = 1)), 0.0)
        assertEquals(32.0, score(base.copy(rangedFlankAttack = true, canAttackRanged = true, baseMoves = 2)), 0.0)
        assertEquals(80.0, score(base.copy(rangedFlankAttack = true, canAttackRanged = true, canMoveAfterAttacking = true)), 0.0)
        // Prior 9 remains untouched; mounted multiplies just 22 by 1.6.
        assertEquals(44.2, score(base.copy(combatPercent = 1, attackWounded = 2, ownAttackWounded = 3, mounted = true)), 1e-12)
    }

    @Test
    fun `all terms accumulate in source order for ranged and mounted`() {
        // Independent oracle: ABC 1074.5166663030784 / 1071.033333249887;
        // D1 adds 347.905 / 107.435, with binary64 operations in source order.
        val input = PromotionValueVpInput(
            offense = 2, defense = 3, cityDefense = 4, ranged = 5, mobile = 6, recon = 7,
            instantHeal = true, damage = 50, combatPercent = 1, combatPerAlliance = 1, allies = 2,
            combatPerLevel = 1, level = 3, vsUnhappy = 1,
            attackMod = 1, ownAttackModifier = 1, rangedAttackModifier = 1, defenseMod = 1,
            changeDamageValue = 1, damageTakenMod = 1, influenceFromCombatXpTimes100 = 1,
            maxHitPointsChange = 1, rangedDefenseMod = 1, baseMoves = 3, range = 2,
            openAttack = 1, ownOpenAttack = 1, openRangedAttack = 1, ownOpenRangedAttack = 1,
            openDefense = 1, ownOpenDefense = 1, roughAttack = 1, ownRoughAttack = 1,
            roughRangedAttack = 1, ownRoughRangedAttack = 1, roughDefense = 1, ownRoughDefense = 1,
            outsideFriendlyLands = 1, ownOutsideFriendlyLands = 1,
            attackAboveHealth = 1, ownAttackAboveHealth = 1, attackBelowHealth = 1, ownAttackBelowHealth = 1,
            ownHpHealedIfDefeatEnemy = 1, attackWounded = 1, ownAttackWounded = 1,
            adjacent = 1, noAdjacentUnit = 1, adjacentCityDefense = 1, ownAdjacentCityDefense = 1,
            flankAttack = 1, extraFlankPower = 1, ownFlankAttack = 1, rangedFlankAttack = true,
            attackFortified = 1, ownAttackFortified = 1,
        )
        assertEquals(1422.4216663030784, score(input.copy(canAttackRanged = true)), 0.0)
        assertEquals(1178.4683332498867, score(input.copy(mounted = true, plotOwnerAtWar = true)), 0.0)
    }

    @Test
    fun `negative candidates preserve source arithmetic and guards`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, ranged = 5, mobile = 6, baseMoves = 2)
        // p=-3, own=-2: -5*11*.45; (-3-2-1)*7*.4*1.5; -5*11*.4*1.6.
        assertEquals(-24.75, score(b.copy(attackAboveHealth = -3, ownAttackAboveHealth = -2, canAttackRanged = true)), 0.0)
        assertEquals(-25.200000000000003, score(b.copy(attackBelowHealth = -3, ownAttackBelowHealth = -2,
            ownHpHealedIfDefeatEnemy = -1, mounted = true)), 0.0)
        assertEquals(-35.2, score(b.copy(attackWounded = -3, ownAttackWounded = -2, mounted = true)), 0.0)
        // -27*1.6/2; -30/1.6*2; -57*98/100*.5; -5*12*.3.
        assertEquals(-21.6, score(b.copy(adjacent = -3)), 1e-14)
        assertEquals(-37.5, score(b.copy(noAdjacentUnit = -3)), 0.0)
        assertEquals(-27.93, score(b.copy(adjacentCityDefense = -3, ownAdjacentCityDefense = -2)), 1e-14)
        assertEquals(-18.0, score(b.copy(attackFortified = -3, ownAttackFortified = -2, canAttackRanged = true)), 0.0)
        assertEquals(0.0, score(b.copy(flankAttack = -1, extraFlankPower = -1, ownFlankAttack = -2)), 0.0)
        // A nonzero own value must not defeat a zero candidate guard.
        assertEquals(0.0, score(b.copy(ownAttackAboveHealth = -2, ownAttackBelowHealth = -2,
            ownHpHealedIfDefeatEnemy = -1, ownAttackWounded = -2, ownAttackFortified = -2,
            ownAdjacentCityDefense = -2, ownFlankAttack = -2)), 0.0)
    }

    @Test
    fun `mounted ranged below health and wounded apply different scopes`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, mobile = 6, canAttackRanged = true)
        // (2+3+4)*7*.25*1.5; (2+3)*11*.5, no mounted factor on wounded.
        assertEquals(23.625, score(b.copy(attackBelowHealth = 2, ownAttackBelowHealth = 3,
            ownHpHealedIfDefeatEnemy = 4, mounted = true)), 0.0)
        assertEquals(27.5, score(b.copy(attackWounded = 2, ownAttackWounded = 3, mounted = true)), 0.0)
        // Range exactly one does not receive the *5; range two does.
        assertEquals(16.0, score(b.copy(rangedFlankAttack = true, range = 1)), 0.0)
        assertEquals(80.0, score(b.copy(rangedFlankAttack = true, range = 2)), 0.0)
    }

    @Test
    fun `kill plague withdrawal and combat change terms`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, mobile = 6)
        // (2+3)*8*1.5*(.5+.5*50/100) = 45; damage is not remaining HP.
        assertEquals(45.0, score(b.copy(hpHealedIfDefeatEnemy = 2, ownAttackBelowHealth = 3, damage = 50)), 0.0)
        assertEquals(-30.0, score(b.copy(hpHealedIfDefeatEnemy = -3, ownAttackBelowHealth = -2)), 0.0)
        // (2+3)*10=50; (-3-2)*10=-50.
        assertEquals(50.0, score(b.copy(aoeDamageOnKill = 2, ownAttackBelowHealth = 3)), 0.0)
        assertEquals(-50.0, score(b.copy(aoeDamageOnKill = -3, ownAttackBelowHealth = -2)), 0.0)
        // (3-2*2)*15*.2=-3, ranged doubles this term only.
        assertEquals(-3.0, score(b.copy(extraWithdrawal = 3, ownDefenseModifier = 2)), 1e-14)
        assertEquals(-6.0, score(b.copy(extraWithdrawal = 3, ownDefenseModifier = 2, canAttackRanged = true)), 1e-14)
        assertEquals(3.0, score(b.copy(extraWithdrawal = -3, ownDefenseModifier = -2)), 1e-14)
        // (2+3-1)*9*.08=2.88; two blocked promotions: 7*2*4=56.
        assertEquals(2.88, score(b.copy(plagueApplyChances = listOf(2, 3, -1))), 1e-14)
        assertEquals(0.0, score(b.copy(plagueApplyChances = emptyList())), 0.0)
        assertEquals(56.0, score(b.copy(blockedPromotionCount = 2)), 0.0)
        // int(100*1/30)=3; negative truncates toward zero, not floor.
        assertEquals(7.5, score(b.copy(combatChange = 1, baseCombatStrength = 30)), 0.0)
        assertEquals(-7.5, score(b.copy(combatChange = -1, baseCombatStrength = 30)), 0.0)
        // 100/101 truncates to zero; replacing 100 by 101 would score 2.5.
        assertEquals(0.0, score(b.copy(combatChange = 1, baseCombatStrength = 101)), 0.0)
        // Nonzero own effects must not bypass candidate guards.
        assertEquals(0.0, score(b.copy(ownAttackBelowHealth = -2, ownDefenseModifier = -2)), 0.0)
    }

    @Test
    fun `sap and heal division guards and local multiplier scope`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, mobile = 6)
        for (r in 0..2) {
            // 2*9*.1/max(1,r), including 0 and 1.
            assertEquals(1.8 / maxOf(1, r), score(b.copy(adjacentEnemySapMovement = 2, canAttackRanged = true, range = r)), 1e-14)
        }
        assertEquals(-1.8, score(b.copy(adjacentEnemySapMovement = -2, range = 2)), 1e-14)
        // Prior combat score 9 remains unchanged by ranged withdrawal multiplier.
        assertEquals(3.0, score(b.copy(combatPercent = 1, extraWithdrawal = 3, ownDefenseModifier = 2, canAttackRanged = true)), 1e-14)
        // denominator max(1,0); 8*1.5*(.5+.5*1)=12.
        assertEquals(12.0, score(b.copy(hpHealedIfDefeatEnemy = 1, damage = 1, maxHitPoints = 0)), 0.0)
    }

    @Test
    fun `all five slices accumulate for ranged and mounted units`() {
        // Independently recomputed ABC, D1 and D2: D2 adds 98.83 / 102.28.
        val input = PromotionValueVpInput(
            offense = 2, defense = 3, cityDefense = 4, ranged = 5, mobile = 6, recon = 7,
            instantHeal = true, damage = 50, combatPercent = 1, combatPerAlliance = 1, allies = 2,
            combatPerLevel = 1, level = 3, vsUnhappy = 1,
            attackMod = 1, ownAttackModifier = 1, rangedAttackModifier = 1, defenseMod = 1,
            changeDamageValue = 1, damageTakenMod = 1, influenceFromCombatXpTimes100 = 1,
            maxHitPointsChange = 1, rangedDefenseMod = 1, baseMoves = 3, range = 2,
            openAttack = 1, ownOpenAttack = 1, openRangedAttack = 1, ownOpenRangedAttack = 1,
            openDefense = 1, ownOpenDefense = 1, roughAttack = 1, ownRoughAttack = 1,
            roughRangedAttack = 1, ownRoughRangedAttack = 1, roughDefense = 1, ownRoughDefense = 1,
            outsideFriendlyLands = 1, ownOutsideFriendlyLands = 1,
            attackAboveHealth = 1, ownAttackAboveHealth = 1, attackBelowHealth = 1, ownAttackBelowHealth = 1,
            ownHpHealedIfDefeatEnemy = 1, attackWounded = 1, ownAttackWounded = 1,
            adjacent = 1, noAdjacentUnit = 1, adjacentCityDefense = 1, ownAdjacentCityDefense = 1,
            flankAttack = 1, extraFlankPower = 1, ownFlankAttack = 1, rangedFlankAttack = true,
            attackFortified = 1, ownAttackFortified = 1,
            hpHealedIfDefeatEnemy = 1, aoeDamageOnKill = 1, extraWithdrawal = 1, ownDefenseModifier = 1,
            plagueApplyChances = listOf(2, 3, -1), blockedPromotionCount = 2,
            adjacentEnemySapMovement = 1, combatChange = 1, baseCombatStrength = 30,
        )
        assertEquals(1521.2516663030785, score(input.copy(canAttackRanged = true)), 0.0)
        assertEquals(1280.7483332498869, score(input.copy(mounted = true, plotOwnerAtWar = true)), 0.0)
    }

    @Test
    fun `all six slices accumulate for ranged and mounted units`() {
        val input = PromotionValueVpInput(
            offense = 2, defense = 3, cityDefense = 4, ranged = 5, mobile = 6, recon = 7,
            instantHeal = true, damage = 50, combatPercent = 1, combatPerAlliance = 1, allies = 2,
            combatPerLevel = 1, level = 3, vsUnhappy = 1,
            attackMod = 1, ownAttackModifier = 1, rangedAttackModifier = 1, defenseMod = 1,
            changeDamageValue = 1, damageTakenMod = 1, influenceFromCombatXpTimes100 = 1,
            maxHitPointsChange = 1, rangedDefenseMod = 1, baseMoves = 3, range = 2,
            openAttack = 1, ownOpenAttack = 1, openRangedAttack = 1, ownOpenRangedAttack = 1,
            openDefense = 1, ownOpenDefense = 1, roughAttack = 1, ownRoughAttack = 1,
            roughRangedAttack = 1, ownRoughRangedAttack = 1, roughDefense = 1, ownRoughDefense = 1,
            outsideFriendlyLands = 1, ownOutsideFriendlyLands = 1,
            attackAboveHealth = 1, ownAttackAboveHealth = 1, attackBelowHealth = 1, ownAttackBelowHealth = 1,
            ownHpHealedIfDefeatEnemy = 1, attackWounded = 1, ownAttackWounded = 1,
            adjacent = 1, noAdjacentUnit = 1, adjacentCityDefense = 1, ownAdjacentCityDefense = 1,
            flankAttack = 1, extraFlankPower = 1, ownFlankAttack = 1, rangedFlankAttack = true,
            attackFortified = 1, ownAttackFortified = 1,
            hpHealedIfDefeatEnemy = 1, aoeDamageOnKill = 1, extraWithdrawal = 1, ownDefenseModifier = 1,
            plagueApplyChances = listOf(2, 3, -1), blockedPromotionCount = 2,
            adjacentEnemySapMovement = 1, combatChange = 1, baseCombatStrength = 30,
            cityAttack = 1, ownCityAttack = 1, cityAttackPlunder = 1, ownCityAttackPlunder = 3,
            damageReductionCityAssault = 1, ownDamageReductionCityAssault = 2, numAttacks = 2,
            extraAttacks = 1, rangeChange = 1, rangeAttackIgnoreLos = true,
            splashDamage = 1, ownSplashDamage = 1, tileDamageIfNotMoved = 1,
            fortifiedModifier = 1, everFortifiable = true, ignoreZoc = true, candidateMoveAfterAttacking = true,
        )
        // Independent oracle starts at 1521.2516663030785 / 1280.7483332498869;
        // city, attacks, range, splash and movement terms are added individually in source order.
        assertEquals(3867.3132207030785, score(input.copy(canAttackRanged = true)), 0.0)
        assertEquals(2038.8714420498868, score(input.copy(mounted = true, plotOwnerAtWar = true)), 0.0)
    }

    @Test
    fun `city terms preserve ordered percentages and wartime scope`() {
        val input = PromotionValueVpInput(offense = 5, cityAttack = 10, ownCityAttack = 20,
            ownDamageReductionCityAssault = 30, ownCityAttackPlunder = 40, numAttacks = 2)
        // 150 * 1.2 * 1.3 * 1.4 * 2 * 0.2 = 131.04.
        assertEquals(131.04, score(input), 1e-10)
        assertEquals(262.08, score(input.copy(plotOwnerAtWar = true)), 1e-10)
        // 150 * 1.2 * 2 * 0.08 = 28.8; reduction: 150 * 1.2 * 1.3 * 0.25 = 58.5.
        assertEquals(28.8, score(input.copy(cityAttack = 0, cityAttackPlunder = 10)), 1e-10)
        assertEquals(58.5, score(input.copy(cityAttack = 0, damageReductionCityAssault = 10)), 1e-10)
        assertEquals(-131.04, score(input.copy(cityAttack = -10)), 1e-10)
        assertEquals(65.52, score(input.copy(numAttacks = 0)), 1e-10)
        // Prior combat contributes 7, not doubled by the city wartime multiplier.
        assertEquals(269.08, score(input.copy(combatPercent = 1, plotOwnerAtWar = true)), 1e-10)
        // Sequential 20%, 215%, 291% yields 67.5702, not the reversed-order 67.57020000000001.
        assertEquals(67.5702, score(input.copy(cityAttack = 9, ownCityAttack = -80,
            ownDamageReductionCityAssault = 115, ownCityAttackPlunder = 191)), 0.0)
        assertEquals(-131.04, score(input.copy(ownCityAttack = -220)), 1e-10)
    }

    @Test
    fun `attack and range helpers preserve ranged guards`() {
        val input = PromotionValueVpInput(offense = 3, defense = 4, cityDefense = 5, ranged = 7,
            baseMoves = 2, range = 2, extraAttacks = 1)
        assertEquals(200.0, score(input), 0.0) // (2*3+4)*10*2
        assertEquals(480.0, score(input.copy(canAttackRanged = true)), 0.0) // (3+4+5)*20*2
        val range = input.copy(extraAttacks = 0, rangeChange = -1, canAttackRanged = true)
        assertEquals(-1050.0, score(range), 0.0)
        assertEquals(-2100.0, score(range.copy(range = 0)), 0.0)
        assertEquals(-2100.0, score(range.copy(range = 1)), 0.0)
        assertEquals(0.0, score(range.copy(canAttackRanged = false)), 0.0)
        // iExtra is double before division: +/-2100/7 are exact, /8 retain halves.
        assertEquals(-262.5, score(range.copy(range = 8)), 0.0)
        assertEquals(262.5, score(range.copy(range = 8, rangeChange = 1)), 0.0)
        val los = input.copy(extraAttacks = 0, rangeAttackIgnoreLos = true, canAttackRanged = true)
        assertEquals(680.0, score(los), 0.0) // (2*7+3)*20*2
        assertEquals(0.0, score(los.copy(ownRangeAttackIgnoreLos = true)), 0.0)
    }

    @Test
    fun `splash fortification and mobility guards`() {
        val input = PromotionValueVpInput(offense = 3, defense = 4, cityDefense = 5, mobile = 6,
            baseMoves = 2, range = 2)
        // (2+3)*(2*3+4)*1.5 = 75; ranged (2+3)*12*1.5*2 = 180.
        assertEquals(75.0, score(input.copy(splashDamage = 2, ownSplashDamage = 3)), 0.0)
        assertEquals(180.0, score(input.copy(splashDamage = 2, ownSplashDamage = 3,
            canAttackRanged = true)), 0.0)
        assertEquals(-75.0, score(input.copy(splashDamage = -2, ownSplashDamage = -3)), 0.0)
        assertEquals(36.0, score(input.copy(tileDamageIfNotMoved = 2)), 0.0)
        assertEquals(36.0, score(input.copy(fortifiedModifier = 2, everFortifiable = true)), 0.0)
        assertEquals(0.0, score(input.copy(fortifiedModifier = 2)), 0.0)
        assertEquals(300.0, score(input.copy(ignoreZoc = true, numAttacks = 2)), 0.0)
        assertEquals(0.0, score(input.copy(ignoreZoc = true, ownIgnoreZoc = true)), 0.0)
        assertEquals(150.0, score(input.copy(candidateMoveAfterAttacking = true)), 0.0)
        assertEquals(0.0, score(input.copy(candidateMoveAfterAttacking = true, canMoveAfterAttacking = true)), 0.0)
    }


    @Test
    fun `slice E negative candidates and factor order`() {
        val c = PromotionValueVpInput(offense = 5, ownCityAttack = 20,
            ownDamageReductionCityAssault = 30, ownCityAttackPlunder = 40, numAttacks = 2)
        assertEquals(14.4, score(c.copy(cityAttackPlunder = 10, numAttacks = 0)), 1e-10)
        assertEquals(-28.8, score(c.copy(cityAttackPlunder = -10)), 1e-10)
        assertEquals(-58.5, score(c.copy(damageReductionCityAssault = -10)), 1e-10)
        assertEquals(57.6, score(c.copy(cityAttackPlunder = 10, plotOwnerAtWar = true)), 1e-10)
        assertEquals(117.0, score(c.copy(damageReductionCityAssault = 10, plotOwnerAtWar = true)), 1e-10)
        // Sequential percentage multiplication, each division performed in double.
        assertEquals(1594.2255840000005, score(c.copy(cityAttack = 42, ownCityAttack = -13,
            ownDamageReductionCityAssault = 112, ownCityAttackPlunder = 243)), 0.0)
        assertEquals(32.515728, score(c.copy(cityAttack = 7, ownCityAttack = -53,
            ownDamageReductionCityAssault = 184, ownCityAttackPlunder = -42)), 0.0)
        assertEquals(1308.1543680000004, score(c.copy(cityAttack = 16, ownCityAttack = 24,
            ownDamageReductionCityAssault = 232, ownCityAttackPlunder = 231)), 0.0)
        val b = PromotionValueVpInput(offense = 3, defense = 4, cityDefense = 5, mobile = 6,
            baseMoves = 2, range = 2)
        assertEquals(-200.0, score(b.copy(extraAttacks = -1)), 0.0)
        assertEquals(-480.0, score(b.copy(extraAttacks = -1, canAttackRanged = true)), 0.0)
        assertEquals(-36.0, score(b.copy(tileDamageIfNotMoved = -2)), 0.0)
        assertEquals(-36.0, score(b.copy(fortifiedModifier = -2, everFortifiable = true)), 0.0)
        assertEquals(150.0, score(b.copy(ignoreZoc = true, numAttacks = 0)), 0.0)
        assertEquals(150.0, score(b.copy(ignoreZoc = true, numAttacks = 1)), 0.0)
        assertEquals(0.0, score(b.copy(ownSplashDamage = 5)), 0.0)
    }

    @Test
    fun `healing additive terms use owned values and local multipliers`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, mobile = 6, naval = 4, damage = 50)
        // h=0.85; same (2+3)*9*.85=38.25, war and always multiply this term by 9.
        assertEquals(38.25, score(b.copy(sameTileHealChange = 2, ownSameTileHeal = 3)), 1e-12)
        assertEquals(344.25, score(b.copy(sameTileHealChange = 2, ownSameTileHeal = 3,
            ownAlwaysHeal = true, plotOwnerAtWar = true)), 1e-12)
        // adjacent (2+3*3)*9*1.8=178.2; war multiplies it by 1.5.
        assertEquals(178.2, score(b.copy(adjacentTileHealChange = 2, ownAdjacentTileHeal = 3)), 1e-12)
        assertEquals(267.3, score(b.copy(adjacentTileHealChange = 2, ownAdjacentTileHeal = 3,
            plotOwnerAtWar = true)), 1e-12)
        // enemy (2+3+4)*8*.5*.85=30.6, always*6 and war*2.
        assertEquals(30.6, score(b.copy(enemyHealChange = 2, ownEnemyHeal = 3, ownSameTileHeal = 4)), 1e-12)
        assertEquals(367.2, score(b.copy(enemyHealChange = 2, ownEnemyHeal = 3, ownSameTileHeal = 4,
            ownAlwaysHeal = true, plotOwnerAtWar = true)), 1e-12)
        // neutral (2+3+4)*9*.5*.85=34.425, always*6, war irrelevant.
        assertEquals(34.425, score(b.copy(neutralHealChange = 2, ownNeutralHeal = 3, ownSameTileHeal = 4)), 1e-12)
        assertEquals(206.55, score(b.copy(neutralHealChange = 2, ownNeutralHeal = 3, ownSameTileHeal = 4,
            ownAlwaysHeal = true, plotOwnerAtWar = true)), 1e-12)
        // Negative candidates are not positive-only and owned values do not bypass the guard.
        assertEquals(-10.2, score(b.copy(enemyHealChange = -2, ownEnemyHeal = -1)), 1e-12)
        assertEquals(-15.3, score(b.copy(sameTileHealChange = -2)), 1e-12)
        assertEquals(-32.4, score(b.copy(adjacentTileHealChange = -2)), 1e-12)
        assertEquals(-7.65, score(b.copy(neutralHealChange = -2)), 1e-12)
        assertEquals(0.0, score(b.copy(ownSameTileHeal = 4, ownAdjacentTileHeal = 2,
            ownEnemyHeal = 3, ownNeutralHeal = 3)), 0.0)
    }

    @Test
    fun `new healing abilities and integer averages`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, mobile = 6, naval = 4, damage = 50)
        // (10+2+int(5/3))*14*4*.85=618.8; -5/3 truncates to -1.
        assertEquals(618.8, score(b.copy(alwaysHeal = true, ownSameTileHeal = 2,
            ownFriendlyHeal = 5)), 1e-12)
        assertEquals(523.6, score(b.copy(alwaysHeal = true, ownSameTileHeal = 2,
            ownFriendlyHeal = -5)), 1e-12)
        assertEquals(0.0, score(b.copy(alwaysHeal = true, ownAlwaysHeal = true)), 0.0)
        // (2*2+10)*11*5*.85=654.5, sea and owned outside-heal both required.
        assertEquals(654.5, score(b.copy(flatHealRate = 2, seaDomain = true, ownHealOutsideFriendly = true)), 1e-12)
        assertEquals(187.0, score(b.copy(flatHealRate = 2, seaDomain = true)), 1e-12)
        assertEquals(0.0, score(b.copy(flatHealRate = -2, seaDomain = true, ownHealOutsideFriendly = true)), 0.0)
        // (10+2+3+int(5/3))*10*.5*.85=68; war*2, always*5.
        val outside = b.copy(healOutsideFriendly = true, seaDomain = true, ownSameTileHeal = 2,
            ownFlatHealRate = 3, ownFriendlyHeal = 5)
        assertEquals(68.0, score(outside), 1e-12)
        assertEquals(680.0, score(outside.copy(ownAlwaysHeal = true, plotOwnerAtWar = true)), 1e-12)
        assertEquals(59.5, score(outside.copy(ownFriendlyHeal = -5)), 1e-12)
        assertEquals(0.0, score(outside.copy(seaDomain = false)), 0.0)
        assertEquals(0.0, score(outside.copy(ownHealOutsideFriendly = true)), 0.0)
        // Pillage: 14*.85*8=95.2 and 10*.6*25=150; war doubles each.
        assertEquals(95.2, score(b.copy(freePillageMoves = true)), 1e-12)
        assertEquals(190.4, score(b.copy(freePillageMoves = true, plotOwnerAtWar = true)), 1e-12)
        assertEquals(150.0, score(b.copy(healOnPillage = true)), 1e-12)
        assertEquals(300.0, score(b.copy(healOnPillage = true, plotOwnerAtWar = true)), 1e-12)
        assertEquals(0.0, score(b.copy(freePillageMoves = true, ownFreePillageMoves = true,
            healOnPillage = true, ownHealOnPillage = true)), 0.0)
    }

    @Test
    fun `healing damage boundaries and multiplication order`() {
        val b = PromotionValueVpInput(sameTileHealChange = 1)
        assertEquals(2.0999999999999996, score(b), 0.0)
        assertEquals(2.55, score(b.copy(damage = 50)), 1e-15)
        assertEquals(3.0, score(b.copy(damage = 100)), 0.0)
        // (3*6)*1.5*(.7+.3*1/100)=18.980999999999998, not 18.981 if reordered.
        assertEquals(18.980999999999998, score(b.copy(damage = 1, ownAlwaysHeal = true,
            plotOwnerAtWar = true)), 0.0)
        // Existing prior 3 is not multiplied by the same-tile bonuses.
        assertEquals(21.980999999999998, score(b.copy(damage = 1, ownAlwaysHeal = true,
            plotOwnerAtWar = true, combatPercent = 1)), 0.0)
        assertEquals(score(b.copy(naval = 1)), score(b.copy(naval = -9)), 0.0)
        assertEquals(score(b.copy(naval = 20)), score(b.copy(naval = 90)), 0.0)
    }

    @Test
    fun `full VP A through F independent oracle fixtures`() {
        // Each term is independently recomputed in logs/promotion-value-f-oracle.py.
        val common = PromotionValueVpInput(
            offense = 7, defense = 5, cityDefense = 3, ranged = 9, mobile = 4, naval = 6, recon = 8,
            damage = 53, maxHitPoints = 101, instantHeal = true, combatPercent = 13,
            combatPerAlliance = 2, allies = 7, allianceCap = 5, combatPerLevel = 3, level = 4, vsUnhappy = -5,
            attackMod = 11, ownAttackModifier = 7, rangedAttackModifier = -9, defenseMod = 13,
            changeDamageValue = -3, damageTakenMod = -7, influenceFromCombatXpTimes100 = 17,
            maxHitPointsChange = 9, rangedDefenseMod = 23, baseMoves = 3, range = 2,
            openAttack = 11, ownOpenAttack = 4, openRangedAttack = 13, ownOpenRangedAttack = 3,
            openDefense = 9, ownOpenDefense = 2, roughAttack = 7, ownRoughAttack = 5,
            roughRangedAttack = 9, ownRoughRangedAttack = 4, roughDefense = 12, ownRoughDefense = 3,
            outsideFriendlyLands = 14, ownOutsideFriendlyLands = 5,
            attackAboveHealth = 7, ownAttackAboveHealth = 3, attackBelowHealth = 9, ownAttackBelowHealth = 4,
            ownHpHealedIfDefeatEnemy = 2, attackWounded = 13, ownAttackWounded = 3,
            adjacent = 7, noAdjacentUnit = 11, adjacentCityDefense = 9, ownAdjacentCityDefense = 13,
            flankAttack = 5, ownFlankAttack = 17, extraFlankPower = 3, rangedFlankAttack = true,
            attackFortified = 11, ownAttackFortified = 3, hpHealedIfDefeatEnemy = 7, aoeDamageOnKill = 5,
            extraWithdrawal = 23, ownDefenseModifier = 4, plagueApplyChances = listOf(37, 28),
            blockedPromotionCount = 2, adjacentEnemySapMovement = 13, combatChange = 7, baseCombatStrength = 33,
            cityAttack = 17, ownCityAttack = 13, cityAttackPlunder = 11, ownCityAttackPlunder = 7,
            damageReductionCityAssault = 9, ownDamageReductionCityAssault = 11, numAttacks = 2,
            extraAttacks = 1, rangeChange = 1, rangeAttackIgnoreLos = true, splashDamage = 7,
            ownSplashDamage = 3, tileDamageIfNotMoved = 5, fortifiedModifier = 9, everFortifiable = true,
            ignoreZoc = true, candidateMoveAfterAttacking = true, sameTileHealChange = 7,
            ownSameTileHeal = 3, adjacentTileHealChange = 5, ownAdjacentTileHeal = 2, enemyHealChange = 9,
            ownEnemyHeal = 4, neutralHealChange = 11, ownNeutralHeal = 5, ownFriendlyHeal = 6,
            alwaysHeal = true, flatHealRate = 7, ownFlatHealRate = 4, healOutsideFriendly = true,
            seaDomain = true, freePillageMoves = true, healOnPillage = true, plotOwnerAtWar = true,
        )
        assertEquals(14872.165405059694, score(common.copy(canAttackRanged = true)), 1e-9)
        assertEquals(14392.610523926987, score(common.copy(mounted = true, ownAlwaysHeal = true,
            ownHealOutsideFriendly = true)), 1e-9)
        // Full health, land and peace exercise the opposite context branches.
        assertEquals(8475.264164740847, score(common.copy(mounted = true, plotOwnerAtWar = false,
            seaDomain = false, damage = 0)), 1e-9)
    }

    @Test
    fun `healing noncommuting orders preserve double rounding`() {
        // 714*1.8*1.5 = 1927.8000000000002, reversed = 1927.8.
        assertEquals(1927.8000000000002, score(PromotionValueVpInput(
            offense = 8, defense = 9, naval = 17, adjacentTileHealChange = 21, plotOwnerAtWar = true)), 0.0)
        // Each next expression differs by an ulp if its health factor is reordered.
        assertEquals(2737.7205882352937, score(PromotionValueVpInput(
            offense = 12, defense = 4, naval = 6, enemyHealChange = 21, ownAlwaysHeal = true,
            plotOwnerAtWar = true, damage = 11, maxHitPoints = 136)), 0.0)
        assertEquals(924.345, score(PromotionValueVpInput(
            offense = 18, defense = 12, naval = 11, neutralHealChange = 9, ownAlwaysHeal = true,
            damage = 45, maxHitPoints = 100)), 0.0)
        assertEquals(2937.093023255814, score(PromotionValueVpInput(
            offense = 10, defense = 1, mobile = 18, flatHealRate = 13, damage = 34, maxHitPoints = 129)), 0.0)
        assertEquals(205.1748251748252, score(PromotionValueVpInput(
            offense = 5, mobile = 8, healOnPillage = true, plotOwnerAtWar = true, damage = 5, maxHitPoints = 143)), 0.0)
    }

    @Test
    fun `healing denominator floor sea branch and summed division`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, mobile = 5, naval = 7)
        // max(1, 0)=1: both damage-dependent factors equal 1 at damage=1.
        assertEquals(12.0, score(b.copy(sameTileHealChange = 1, damage = 1, maxHitPoints = 0)), 0.0)
        assertEquals(225.0, score(b.copy(healOnPillage = true, damage = 1, maxHitPoints = 0)), 0.0)
        // (1*2)*10*5*.7 = 70, not 420: the owned outside bonus requires sea.
        assertEquals(70.0, score(b.copy(flatHealRate = 1, seaDomain = false, ownHealOutsideFriendly = true)), 0.0)
        assertEquals(0.0, score(b.copy(flatHealRate = 0, seaDomain = true, ownHealOutsideFriendly = true)), 0.0)
        // Sum first: (1+1+1)/3 = 1, instead of separately truncating to zero.
        assertEquals(369.59999999999997, score(b.copy(alwaysHeal = true,
            ownFriendlyHeal = 1, ownNeutralHeal = 1, ownEnemyHeal = 1)), 0.0)
        assertEquals(61.599999999999994, score(b.copy(seaDomain = true, healOutsideFriendly = true,
            ownFriendlyHeal = 1, ownNeutralHeal = 1, ownEnemyHeal = 1)), 0.0)
    }

    @Test
    fun `source clamps affect every partial scoring helper`() {
        // At these extremes each source flavor clamps independently to 1 or 20.
        val low = PromotionValueVpInput(offense = 0, defense = 0, cityDefense = 0,
            ranged = 0, mobile = 0, recon = 0, naval = 0, damage = 100, maxHitPoints = 100)
        val high = low.copy(offense = 21, defense = 21, cityDefense = 21,
            ranged = 21, mobile = 21, recon = 21, naval = 21)
        // partial: 6*(2*offense+ranged)/6.
        assertEquals(3.0, score(low.copy(vsUnhappy = 6)), 1e-12)
        assertEquals(60.0, score(high.copy(vsUnhappy = 6)), 1e-12)
        // Flank: .45*3 + .25*3 + .5*3 + .3*3 + 3 = 7.5.
        val flankLow = low.copy(canAttackRanged = true, baseMoves = 1, attackAboveHealth = 1,
            attackBelowHealth = 1, attackWounded = 1, attackFortified = 1, extraFlankPower = 1)
        val flankHigh = high.copy(canAttackRanged = true, baseMoves = 1, attackAboveHealth = 1,
            attackBelowHealth = 1, attackWounded = 1, attackFortified = 1, extraFlankPower = 1)
        assertEquals(7.5, score(flankLow), 1e-12)
        assertEquals(150.0, score(flankHigh), 1e-12)
        // Kill/plague: 3 + 100*.08*3 + .2*3 = 27.6.
        assertEquals(27.6, score(low.copy(aoeDamageOnKill = 1,
            plagueApplyChances = listOf(100), extraWithdrawal = 1)), 1e-12)
        assertEquals(552.0, score(high.copy(aoeDamageOnKill = 1,
            plagueApplyChances = listOf(100), extraWithdrawal = 1)), 1e-12)
        // City: 20*3 + 300 = 360; splash: 1.5*3 + 10*3 = 34.5.
        assertEquals(360.0, score(low.copy(extraAttacks = 1, rangeChange = 1,
            canAttackRanged = true, range = 1, baseMoves = 1)), 1e-12)
        assertEquals(7200.0, score(high.copy(extraAttacks = 1, rangeChange = 1,
            canAttackRanged = true, range = 1, baseMoves = 1)), 1e-12)
        assertEquals(34.5, score(low.copy(tileDamageIfNotMoved = 1, ignoreZoc = true)), 1e-12)
        assertEquals(690.0, score(high.copy(tileDamageIfNotMoved = 1, ignoreZoc = true)), 1e-12)
        // Healing: 3 + 8*3 = 27.
        assertEquals(27.0, score(low.copy(sameTileHealChange = 1, freePillageMoves = true)), 1e-12)
        assertEquals(540.0, score(high.copy(sameTileHealChange = 1, freePillageMoves = true)), 1e-12)
    }

    @Test
    fun `candidate owned sums preserve source integer grouping`() {
        val b = PromotionValueVpInput(damage = 100, maxHitPoints = 100)
        // Source own sum is 1, added to candidate as Double: (2147483647+1)*3*.5.
        // A swapped mutant instead overflows its own intermediate integer sum.
        assertEquals(3221225472.0, score(b.copy(enemyHealChange = Int.MAX_VALUE, ownSameTileHeal = 1)), 0.0)
        assertEquals(3221225472.0, score(b.copy(enemyHealChange = Int.MAX_VALUE, ownEnemyHeal = 1)), 0.0)
        assertEquals(3221225472.0, score(b.copy(neutralHealChange = Int.MAX_VALUE, ownNeutralHeal = 1)), 0.0)
    }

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
