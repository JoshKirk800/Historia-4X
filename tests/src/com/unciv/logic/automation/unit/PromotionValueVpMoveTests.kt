package com.unciv.logic.automation.unit

import org.junit.Assert.assertEquals
import org.junit.Test

class PromotionValueVpMoveTests {
    private fun score(input: PromotionValueVpInput) = PromotionValueVp.partialValue(input)

    @Test
    fun `movement division is integer and scouting multiplies only extra`() {
        val b = PromotionValueVpInput(mobile = 2, navalRecon = 3, movesChange = 1, numAttacks = 2,
            gainsXpFromScouting = true, combatPercent = 1)
        // Prior is 3; 4 / max(1,6+m) is 4,4,2,1,1,0,0,0,0 for m=-6..2.
        for ((moves, factor) in listOf(-6 to 4, -5 to 4, -4 to 2, -3 to 1, -2 to 1,
            -1 to 0, 0 to 0, 1 to 0, 2 to 0, 3 to 0, 4 to 0)) {
            assertEquals(3.0 + 7 * 45.0 * factor * 2 * 3, score(b.copy(baseMoves = moves)), 0.0)
        }
        assertEquals(3.0, score(b.copy(movesChange = -1, baseMoves = -6)), 0.0)
        assertEquals(3783.0, score(b.copy(numAttacks = 0, baseMoves = -6)), 0.0)
    }

    @Test
    fun `amphib river and visibility guards`() {
        val b = PromotionValueVpInput(offense = 2, mobile = 3, naval = 4, recon = 5, navalRecon = 6)
        // Amphib 10*6=60; river 8*15=120; sight -2*16*5*5=-800.
        assertEquals(60.0, score(b.copy(amphib = true)), 0.0)
        assertEquals(0.0, score(b.copy(amphib = true, ownAmphibious = true)), 0.0)
        assertEquals(120.0, score(b.copy(river = true)), 0.0)
        assertEquals(0.0, score(b.copy(river = true, ownRiverCrossingNoPenalty = true)), 0.0)
        assertEquals(0.0, score(b.copy(river = true, ignoreTerrainCost = true)), 0.0)
        assertEquals(-800.0, score(b.copy(visibilityChange = -2, gainsXpFromScouting = true)), 0.0)
        assertEquals(-160.0, score(b.copy(visibilityChange = -2)), 0.0)
    }

    @Test
    fun `cargo and air defense are local and signed`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, mobile = 3, antiAir = 5,
            combatPercent = 1)
        // Prior 9; cargo -2*8*20; defense -2*15*.4, doubled only on NEED_AIR.
        assertEquals(-311.0, score(b.copy(cargoChange = -2)), 0.0)
        assertEquals(-3.0, score(b.copy(landAirDefenseValue = -2)), 0.0)
        assertEquals(-15.0, score(b.copy(landAirDefenseValue = -2, needAir = true)), 0.0)
    }

    @Test
    fun `interception uses both OR alternatives and existing values`() {
        val b = PromotionValueVpInput(defense = 2, antiAir = 4, ownInterceptChance = 50,
            ownInterceptionCombatModifier = 20, ownNumInterceptions = 2, airInterceptRange = 3)
        // 5*10*150/100*120/100*2*.5 = 90; chance term adds *0.2*3 instead of *0.5.
        assertEquals(90.0, score(b.copy(interceptionCombatModifier = 5)), 0.0)
        assertEquals(108.0, score(b.copy(interceptChanceChange = 5)), 0.0)
        assertEquals(0.0, score(b.copy(ownInterceptChance = 0, interceptionCombatModifier = 5)), 0.0)
        assertEquals(60.0, score(b.copy(ownInterceptChance = 0, interceptionCombatModifier = 5, canAirPatrol = true)), 0.0)
        assertEquals(0.0, score(b.copy(ownInterceptChance = 0, airInterceptRange = 0, interceptChanceChange = 5)), 0.0)
        assertEquals(72.0, score(b.copy(ownInterceptChance = 0, interceptChanceChange = 5)), 0.0)
        assertEquals(0.0, score(b.copy(interceptionCombatModifier = 0, interceptChanceChange = 0)), 0.0)
        assertEquals(-90.0, score(b.copy(interceptionCombatModifier = -5)), 0.0)
        assertEquals(-108.0, score(b.copy(interceptChanceChange = 5, airInterceptRange = -3)), 0.0)
        assertEquals(-108.0, score(b.copy(interceptChanceChange = -5)), 0.0)
        assertEquals(0.0, score(b.copy(interceptionCombatModifier = 5, ownInterceptChance = -50)), 0.0)
        assertEquals(0.0, score(b.copy(interceptChanceChange = 5, airInterceptRange = -3, ownInterceptChance = -50)), 0.0)
        assertEquals(0.0, score(b.copy(interceptChanceChange = 5, airInterceptRange = -3, ownInterceptChance = 0)), 0.0)
        assertEquals(45.0, score(b.copy(interceptionCombatModifier = 5, ownNumInterceptions = 0)), 0.0)
        assertEquals(54.0, score(b.copy(interceptChanceChange = 5, ownNumInterceptions = 0)), 0.0)
    }

    @Test
    fun `interception multiplication order preserves last bit`() {
        // -2288 * 135 / 100 * 36 / 100 * 2 * .5 = -1111.968.
        // Swapping the two percentage steps instead gives -1111.9679999999998.
        val input = PromotionValueVpInput(defense = 20, antiAir = 12, interceptionCombatModifier = -52,
            ownInterceptChance = 35, ownInterceptionCombatModifier = -64, ownNumInterceptions = 2)
        assertEquals(-1111.968, score(input), 0.0)
        // Each fixture independently distinguishes an adjacent multiply/divide swap.
        assertEquals(-15419471.720400002, score(PromotionValueVpInput(defense = 2, antiAir = 5,
            interceptionCombatModifier = -320874, ownInterceptChance = 709, ownInterceptionCombatModifier = -1)), 0.0)
        assertEquals(-3133101009692.0435, score(PromotionValueVpInput(defense = 7, antiAir = 20,
            interceptChanceChange = -586522, ownInterceptChance = 651, ownInterceptionCombatModifier = 497,
            ownNumInterceptions = 13, airInterceptRange = 975)), 0.0)
        assertEquals(-6167788.688160001, score(PromotionValueVpInput(defense = 2, antiAir = 5,
            interceptChanceChange = -320874, ownInterceptChance = 709, ownInterceptionCombatModifier = -1,
            airInterceptRange = 1)), 0.0)
        assertEquals(-1010827985.0659201, score(PromotionValueVpInput(defense = 2, antiAir = 3,
            interceptChanceChange = -921366, ownInterceptChance = 789, ownInterceptionCombatModifier = 757,
            ownNumInterceptions = 9, airInterceptRange = 1)), 0.0)
        assertEquals(-1.219411813797408E19, score(PromotionValueVpInput(defense = 9, antiAir = 20,
            numInterceptionChange = 1, ownInterceptChance = -1599989978, airInterceptRange = 777690977)), 0.0)
    }

    @Test
    fun `range sweep evasion interception count and air defense damage`() {
        val b = PromotionValueVpInput(offense = 2, defense = 3, air = 4, antiAir = 5,
            ownInterceptChance = 20, ownInterceptionCombatModifier = 10, airInterceptRange = 3)
        // Range 2+5*3+4; sweep (3+2)*10*.2; evasion -2*10*.5.
        assertEquals(21.0, score(b.copy(airInterceptRangeChange = 2, ownExtraAirInterceptRange = 3)), 0.0)
        assertEquals(17.0, score(b.copy(airInterceptRangeChange = -2, ownExtraAirInterceptRange = 3)), 0.0)
        assertEquals(10.0, score(b.copy(airSweepCombatModifier = 3, ownAirSweepCombatModifier = 2, canAirSweep = true)), 0.0)
        assertEquals(-2.0, score(b.copy(airSweepCombatModifier = -3, ownAirSweepCombatModifier = 2, canAirSweep = true)), 0.0)
        assertEquals(0.0, score(b.copy(airSweepCombatModifier = 3, canAirSweep = false)), 0.0)
        assertEquals(0.0, score(b.copy(ownAirSweepCombatModifier = 2, canAirSweep = true)), 0.0)
        assertEquals(-10.0, score(b.copy(evasionChange = -2)), 0.0)
        // Candidate magnitude ignored: (20+10)*13*3*.2 = 234.
        assertEquals(234.0, score(b.copy(numInterceptionChange = -7)), 0.0)
        assertEquals(234.0, score(b.copy(numInterceptionChange = 1)), 0.0)
        assertEquals(-10.0, score(b.copy(interceptionDefenseDamageModifier = -2, airDomain = true)), 0.0)
        assertEquals(0.0, score(b.copy(interceptionDefenseDamageModifier = -2)), 0.0)
    }

    @Test
    fun `all slices match independent ranged and mounted mixed totals`() {
        // Hand G1: 8100+114+225-1725=6714. G2 with NEED_AIR:
        // 600+151.2+487.4597+764.93676+30+73.6-80.5+772.8-57.5=2741.99646.
        // Without NEED_AIR G2 is 2666.39646. The oracle recomputes A-F and adds in order.
        val b = PromotionValueVpInput(
            offense = 7, defense = 5, cityDefense = 3, ranged = 9, mobile = 4, naval = 6, recon = 8,
            damage = 53, maxHitPoints = 101, instantHeal = true, combatPercent = 13,
            combatPerAlliance = 2, allies = 7, allianceCap = 5, combatPerLevel = 3, level = 4, vsUnhappy = -5,
            attackMod = 11, ownAttackModifier = 7, rangedAttackModifier = -9, defenseMod = 13,
            changeDamageValue = -3, damageTakenMod = -7, influenceFromCombatXpTimes100 = 17,
            maxHitPointsChange = 9, rangedDefenseMod = 23, baseMoves = -3, range = 2,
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
            navalRecon = 7, air = 8, antiAir = 9, movesChange = 2, gainsXpFromScouting = true,
            amphib = true, river = true, visibilityChange = -3, cargoChange = 2, landAirDefenseValue = 7,
            needAir = true, interceptionCombatModifier = 13, canAirPatrol = true, ownInterceptChance = 37,
            ownInterceptionCombatModifier = 19, ownNumInterceptions = 2, interceptChanceChange = 17,
            airInterceptRange = 3, airInterceptRangeChange = 2, ownExtraAirInterceptRange = 4,
            airSweepCombatModifier = 11, ownAirSweepCombatModifier = 5, canAirSweep = true,
            evasionChange = -7, numInterceptionChange = 2, interceptionDefenseDamageModifier = -5, airDomain = true,
        )
        assertEquals(21641.34853172636, score(b.copy(canAttackRanged = true)), 1e-9)
        assertEquals(22111.860317260318, score(b.copy(mounted = true, ownAlwaysHeal = true,
            ownHealOutsideFriendly = true, needAir = false)), 1e-9)
        assertEquals(16194.513958074182, score(b.copy(mounted = true, plotOwnerAtWar = false,
            seaDomain = false, damage = 0, needAir = false)), 1e-9)
    }

    @Test
    fun `naval recon flavor clamps at both boundaries`() {
        for (flavor in listOf(-1, 1, 20, 21)) {
            val clamped = flavor.coerceIn(1, 20)
            assertEquals((2 + clamped).toDouble() * 5, score(PromotionValueVpInput(navalRecon = flavor, visibilityChange = 1)), 0.0)
        }
    }

    @Test
    fun `air flavor clamps at both boundaries`() {
        for (flavor in listOf(-1, 1, 20, 21)) {
            val clamped = flavor.coerceIn(1, 20)
            assertEquals((1 + 2 * clamped).toDouble() * 0.5, score(PromotionValueVpInput(air = flavor, evasionChange = 1)), 0.0)
        }
    }

    @Test
    fun `anti air flavor clamps at both boundaries`() {
        for (flavor in listOf(-1, 1, 20, 21)) {
            val clamped = flavor.coerceIn(1, 20)
            assertEquals((3 * clamped).toDouble() * 0.4, score(PromotionValueVpInput(antiAir = flavor, landAirDefenseValue = 1)), 0.0)
        }
    }

    @Test
    fun `earlier flavors clamp independently in each new helper`() {
        for (flavor in listOf(-1, 1, 20, 21)) {
            val c = flavor.coerceIn(1, 20)
            assertEquals((2 + c).toDouble() * 6, score(PromotionValueVpInput(offense = flavor, amphib = true)), 0.0)
            assertEquals((2 * c + 1).toDouble() * 15, score(PromotionValueVpInput(mobile = flavor, river = true)), 0.0)
            assertEquals((2 * c + 1).toDouble() * 5, score(PromotionValueVpInput(recon = flavor, visibilityChange = 1)), 0.0)
            assertEquals((2 * c + 1).toDouble() * 6, score(PromotionValueVpInput(naval = flavor, amphib = true)), 0.0)
            assertEquals((2 * c + 1).toDouble() * 20, score(PromotionValueVpInput(mobile = flavor, cargoChange = 1)), 0.0)
            assertEquals((c + 2).toDouble() * 0.5, score(PromotionValueVpInput(offense = flavor, evasionChange = 1)), 0.0)
            assertEquals((c + 2).toDouble() * 0.5, score(PromotionValueVpInput(defense = flavor,
                interceptionCombatModifier = 1, canAirPatrol = true)), 0.0)
            assertEquals((c + 2).toDouble(), score(PromotionValueVpInput(cityDefense = flavor, combatPercent = 1)), 0.0)
        }
    }
}
