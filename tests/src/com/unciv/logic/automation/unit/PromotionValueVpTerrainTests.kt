package com.unciv.logic.automation.unit

import org.junit.Assert.assertEquals
import org.junit.Test

class PromotionValueVpTerrainTests {
    private fun score(input: PromotionValueVpInput) = PromotionValueVp.partialValue(input)
    private val base = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, mobile = 5, recon = 7)

    @Test
    fun `mixed ranged and mounted totals retain every previous family`() {
        val e = PromotionValueVpTerrainEntry(movementCost = 2, attack = 3, modifierAttack = 2, ownAttack = 4,
            defense = -4, modifierDefense = 1, ownDefense = -2, doubleHeal = 1, ignoreIn = true,
            ignoreFrom = true, ownIgnoreFrom = true, doubleMove = true, halfMove = true, extraMove = true)
        val b = PromotionValueVpInput(
            offense = 7, defense = 5, cityDefense = 3, ranged = 9, mobile = 4, naval = 6, recon = 8,
            damage = 53, maxHitPoints = 101, instantHeal = true, combatPercent = 13,
            combatPerAlliance = 2, allies = 7, allianceCap = 5, combatPerLevel = 3, level = 4, vsUnhappy = -5,
            attackMod = 11, ownAttackModifier = 7, rangedAttackModifier = -9, defenseMod = 13,
            changeDamageValue = -3, damageTakenMod = -7, influenceFromCombatXpTimes100 = 17,
            maxHitPointsChange = 9, rangedDefenseMod = 23, baseMoves = -4, range = 2,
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
            terrains = listOf(null, e, PromotionValueVpTerrainEntry()),
            features = listOf(PromotionValueVpTerrainEntry(), e, null),
        )
        // With baseMoves=-4, both integer flank factors are -1 and the G movement quotient is 2.
        // The independent oracle adds all A-G terms and the H loops in source order.
        assertEquals(30120.34566043923, score(b.copy(canAttackRanged = true)), 1e-9)
        assertEquals(24703.223958074177, score(b.copy(mounted = true, plotOwnerAtWar = false,
            seaDomain = false, damage = 0, needAir = false)), 1e-9)
    }

    @Test
    fun `iteration and heal multiplication preserve binary order`() {
        // Each candidate is converted to double before multiplying by 9 and .2.
        val entries = listOf(1831882064, 342331444, -1626600574).map { PromotionValueVpTerrainEntry(attack = it) }
        assertEquals(985703281.2000003, score(base.copy(terrains = entries)), 0.0)
        assertEquals(985703281.2, score(base.copy(terrains = listOf(entries[0], entries[2], entries[1]))), 0.0)
        // -1281324716*15*.2 = -3843974148.0; applying .2 before 15 gives -3843974148.0000005.
        assertEquals(-3843974148.0, score(PromotionValueVpInput(offense = 7, defense = 5, cityDefense = 3,
            terrains = listOf(PromotionValueVpTerrainEntry(attack = -1281324716)))), 0.0)
        assertEquals(-3843974148.0, score(PromotionValueVpInput(offense = 7, defense = 1,
            features = listOf(PromotionValueVpTerrainEntry(defense = -1281324716)))), 0.0)
        // ((11*17)*.5)*(.5+.5/101) differs from multiplying the health factor first.
        assertEquals(47.21287128712871, score(PromotionValueVpInput(offense = 7, defense = 5,
            ownSameTileHeal = 1, damage = 1, maxHitPoints = 101,
            terrains = listOf(PromotionValueVpTerrainEntry(doubleHeal = 1)))), 0.0)
    }

    @Test
    fun `terrain flavor weights clamp at both bounds`() {
        val e = PromotionValueVpTerrainEntry(attack = 1, defense = 1, doubleHeal = 1, doubleMove = true)
        for (flavor in listOf(-1, 1, 20, 21)) {
            val clamped = flavor.coerceIn(1, 20)
            val b = PromotionValueVpInput(terrains = listOf(e))
            assertEquals(score(b.copy(offense = clamped)), score(b.copy(offense = flavor)), 0.0)
            assertEquals(score(b.copy(defense = clamped)), score(b.copy(defense = flavor)), 0.0)
            assertEquals(score(b.copy(cityDefense = clamped)), score(b.copy(cityDefense = flavor)), 0.0)
            assertEquals(score(b.copy(mobile = clamped)), score(b.copy(mobile = flavor)), 0.0)
            assertEquals(score(b.copy(recon = clamped)), score(b.copy(recon = flavor)), 0.0)
        }
    }

    @Test
    fun `lower clamps and boundary guards have absolute expected values`() {
        val attack = PromotionValueVpTerrainEntry(attack = 1)
        // Each clamped flavor is 1: (1+1+1)*.2 = .6.
        assertEquals(0.6, score(PromotionValueVpInput(terrains = listOf(attack))), 1e-12)
        val move = PromotionValueVpTerrainEntry(doubleMove = true)
        assertEquals(24.0, score(PromotionValueVpInput(terrains = listOf(move))), 0.0)
        val heal = PromotionValueVpTerrainEntry(doubleHeal = 1)
        // 10*3*.5*(.5+.5*1/max(1,0)) = 15.
        assertEquals(15.0, score(PromotionValueVpInput(damage = 1, maxHitPoints = 0,
            terrains = listOf(heal))), 0.0)
        val ignore = PromotionValueVpTerrainEntry(movementCost = 0, ignoreIn = true)
        assertEquals(0.0, score(PromotionValueVpInput(terrains = listOf(ignore))), 0.0)
        val penalties = PromotionValueVpTerrainEntry(halfMove = true, extraMove = true)
        // (3*-5*1) twice; attacks is clamped to 1 even at zero.
        assertEquals(-30.0, score(PromotionValueVpInput(numAttacks = 0, features = listOf(penalties))), 0.0)
        // Forward gives 2058914903.4; reverse gives 2058914903.4000003.
        val entries = listOf(1748741852, -296299678, -308600561).map { PromotionValueVpTerrainEntry(attack = it) }
        assertEquals(2058914903.4, score(base.copy(features = entries)), 0.0)
    }

    @Test
    fun `attack and defense use candidate sums and own totals`() {
        // Terrain: (3+2+4)*9*.2 + (-4+1-2)*7*.2 = 16.2-7.
        val e = PromotionValueVpTerrainEntry(attack = 3, modifierAttack = 2, ownAttack = 4,
            defense = -4, modifierDefense = 1, ownDefense = -2)
        assertEquals(9.2, score(base.copy(terrains = listOf(null, e, PromotionValueVpTerrainEntry()))), 1e-12)
        // Features do not use the terrain modifier table.
        assertEquals(12.6 - 8.4, score(base.copy(features = listOf(e))), 1e-12)
        assertEquals(0.0, score(base.copy(terrains = listOf(e.copy(attack = -2, defense = -1)))), 0.0)
    }

    @Test
    fun `double heal uses integer average damage and existing always heal`() {
        val e = PromotionValueVpTerrainEntry(doubleHeal = -9)
        // (10+2+trunc((-5+1+0)/3)) * 8 * .5 * (.5+.5*50/100) * 5 = 165.
        val b = base.copy(ownSameTileHeal = 2, ownFriendlyHeal = -5, ownNeutralHeal = 1,
            damage = 50, ownAlwaysHeal = true)
        assertEquals(165.0, score(b.copy(terrains = listOf(e))), 0.0)
        assertEquals(165.0, score(b.copy(features = listOf(e.copy(doubleHeal = 1)))), 0.0)
        assertEquals(0.0, score(b.copy(terrains = listOf(e.copy(doubleHeal = 0)))), 0.0)
    }

    @Test
    fun `ignore costs and double move respect guards and local multipliers`() {
        val e = PromotionValueVpTerrainEntry(movementCost = 2, ignoreIn = true, ignoreFrom = true,
            ownIgnoreFrom = true, doubleMove = true)
        // Weight 17: 17*8*3*.5 + 17*4*3 + 17*8*3 = 816.
        val b = base.copy(gainsXpFromScouting = true)
        assertEquals(816.0, score(b.copy(terrains = listOf(e))), 0.0)
        assertEquals(816.0, score(b.copy(features = listOf(e))), 0.0)
        assertEquals(408.0, score(b.copy(terrains = listOf(e.copy(movementCost = 1)))), 0.0)
        assertEquals(408.0, score(b.copy(terrains = listOf(e.copy(ownIgnoreIn = true)))), 0.0)
        assertEquals(204.0, score(b.copy(ignoreTerrainCost = true, terrains = listOf(e))), 0.0)
        assertEquals(408.0, score(b.copy(terrains = listOf(e.copy(ownDoubleMove = true)))), 0.0)
    }

    @Test
    fun `ignore in and from are independent and multipliers never rescale prior score`() {
        val b = base.copy(combatPercent = 1)
        val e = PromotionValueVpTerrainEntry(movementCost = 2)
        // Prior 9 is untouched. Movement weight is 2*5+7=17.
        assertEquals(145.0, score(b.copy(terrains = listOf(e.copy(ignoreIn = true)))), 0.0)
        assertEquals(77.0, score(b.copy(terrains = listOf(e.copy(ignoreFrom = true)))), 0.0)
        assertEquals(77.0, score(b.copy(terrains = listOf(e.copy(ignoreIn = true, ownIgnoreFrom = true)))), 0.0)
        assertEquals(9.0, score(b.copy(terrains = listOf(e.copy(ignoreIn = true, ownIgnoreIn = true)))), 0.0)
        assertEquals(9.0, score(b.copy(features = listOf(e.copy(ignoreFrom = true, ownIgnoreIn = true)))), 0.0)
        assertEquals(77.0, score(b.copy(ignoreTerrainCost = true, terrains = listOf(e.copy(doubleMove = true)))), 0.0)
        assertEquals(9.0, score(b.copy(terrains = listOf(e.copy(doubleMove = true, ownDoubleMove = true)))), 0.0)
        assertEquals(9.0, score(b.copy(features = listOf(e.copy(halfMove = true, ownHalfMove = true)))), 0.0)
        assertEquals(9.0, score(b.copy(features = listOf(e.copy(extraMove = true, ownExtraMove = true)))), 0.0)
    }

    @Test
    fun `terrain and feature penalties differ and existing flags suppress them`() {
        val e = PromotionValueVpTerrainEntry(halfMove = true, extraMove = true)
        val b = base.copy(gainsXpFromScouting = true, numAttacks = 2)
        // Terrain: 15*-8*2 + 15*-5*1.8 = -375.
        assertEquals(-375.0, score(b.copy(terrains = listOf(e))), 0.0)
        // Feature: 17*-5*2*2 + 17*-5*2*1.8 = -646.
        assertEquals(-646.0, score(b.copy(features = listOf(e))), 0.0)
        assertEquals(-135.0, score(b.copy(terrains = listOf(e.copy(ownHalfMove = true)))), 0.0)
        assertEquals(-240.0, score(b.copy(terrains = listOf(e.copy(ownExtraMove = true)))), 0.0)
    }
}
