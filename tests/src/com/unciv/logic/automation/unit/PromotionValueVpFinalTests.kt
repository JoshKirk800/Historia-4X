package com.unciv.logic.automation.unit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PromotionValueVpFinalTests {
    private val base = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, ranged = 5, recon = 6, naval = 7)
    private fun score(input: PromotionValueVpInput) = PromotionValueVp.partialValue(input)

    @Test
    fun `goody huts add candidate and recon not the discarded intermediate`() {
        val input = base.copy(goodyHutYieldBonus = 4, baseMoves = 3)
        // VP adds 4+6, not 4*(3*6)*3*.5 = 108.
        assertEquals(10.0, score(input), 0.0)
        assertNotEquals(108.0, score(input), 0.0)
        assertEquals(0.0, score(input.copy(goodyHutsEnabled = false)), 0.0)
        assertEquals(2.0, score(input.copy(goodyHutYieldBonus = -4)), 0.0)
    }

    @Test
    fun `individual terms and negative candidates`() {
        // 4*7*.5; (4+2+3)*15*.5; (4+2)*12*.2;
        // (4+2)*7*.2; (4+2)*10*.2; 4*9*2; 4*12*20.
        assertEquals(14.0, score(base.copy(captureDefeatedEnemyChance = 4)), 0.0)
        assertEquals(67.5, score(base.copy(friendlyHealChange = 4, ownFriendlyHeal = 2, ownSameTileHeal = 3)), 0.0)
        assertEquals(14.4, score(base.copy(cityDefensePercent = 4, ownCityDefensePercent = 2)), 0.0)
        assertEquals(8.4, score(base.copy(hillsAttackPercent = 4, ownHillsAttackPercent = 2)), 0.0)
        assertEquals(12.0, score(base.copy(hillsDefensePercent = 4, ownHillsDefensePercent = 2)), 0.0)
        assertEquals(72.0, score(base.copy(nearbyEnemyCombatMod = 4)), 0.0)
        assertEquals(960.0, score(base.copy(nearbyEnemyCombatRange = 4)), 0.0)
        assertEquals(-14.0, score(base.copy(captureDefeatedEnemyChance = -4)), 0.0)
        assertEquals(-30.0, score(base.copy(friendlyHealChange = -4)), 0.0)
        assertEquals(-9.600000000000001, score(base.copy(cityDefensePercent = -4)), 0.0)
        assertEquals(-5.6000000000000005, score(base.copy(hillsAttackPercent = -4)), 0.0)
        assertEquals(-8.0, score(base.copy(hillsDefensePercent = -4)), 0.0)
        assertEquals(-72.0, score(base.copy(nearbyEnemyCombatMod = -4)), 0.0)
        assertEquals(-960.0, score(base.copy(nearbyEnemyCombatRange = -4)), 0.0)
    }

    @Test
    fun `nearby modifier accepts both unit signs`() {
        // Â±1 * (2+3+4) * 2 = Â±18; neither sign is excluded by the nonzero guard.
        assertEquals(18.0, score(base.copy(nearbyEnemyCombatMod = 1)), 0.0)
        assertEquals(-18.0, score(base.copy(nearbyEnemyCombatMod = -1)), 0.0)
    }

    @Test
    fun `mixed prior families and final terms accumulate in source order`() {
        val e = PromotionValueVpTerrainEntry(movementCost = 2, attack = 3, modifierAttack = 2, ownAttack = 4,
            defense = -4, modifierDefense = 1, ownDefense = -2, doubleHeal = 1, ignoreIn = true,
            ignoreFrom = true, ownIgnoreFrom = true, doubleMove = true, halfMove = true, extraMove = true)
        val classes = listOf(null, PromotionValueVpClassEntry(1, 2, 5, 3, 4, 6),
            PromotionValueVpClassEntry(-7, 9, 12, 3, 1, -2), PromotionValueVpClassEntry(0, -1, -1))
        val domains = PromotionValueVpDomain.values().map { PromotionValueVpDomainEntry(it, 1, 2, 3) }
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
            features = listOf(PromotionValueVpTerrainEntry(), e, null), unitCombatClasses = classes, domains = domains,
            openFromPercent = 4, ownOpenFromPercent = 2, roughFromPercent = 5, ownRoughFromPercent = 3,
            reconChange = 2, goldenAgeValueFromKills = 3, attackFullyHealedMod = 4, ownAttackFullyHealedMod = 2,
            maxHitPointsModifier = 5, noSupply = true, friendlyLandsModifier = 6, ownFriendlyLandsModifier = 2,
            capitalDefenseModifier = 4, ownCapitalDefenseModifier = 2, friendlyLandsAttackModifier = 3,
            ownFriendlyLandsAttackModifier = 1, gainsXpFromSpotting = true, visibilityRange = 3,
            xpFromPillaging = 2, ownFreePillageMoves = true, extraXpOnKill = 3,
        )
        // Oracle: A-J1 totals 30685.433660439234 and 23630.737198074177.
        // J2 adds 12, -28.5, 64.03960396039604, 10.8, 22.8, 15.6, 60, 1000 in ranged order.
        val tail = b.copy(goodyHutYieldBonus = 4, captureDefeatedEnemyChance = -3,
            friendlyHealChange = 5, cityDefensePercent = 4, ownCityDefensePercent = 2,
            hillsAttackPercent = 4, ownHillsAttackPercent = 2, hillsDefensePercent = 4,
            ownHillsDefensePercent = 2, nearbyEnemyCombatMod = 4, nearbyEnemyCombatRange = 4)
        assertEquals(31842.173264399626, score(tail.copy(canAttackRanged = true, ownFreePillageMoves = false)), 1e-9)
        assertEquals(25855.437198074174, score(tail.copy(mounted = true, plotOwnerAtWar = false,
            seaDomain = false, damage = 0, needAir = false, airInterceptRange = 0, goodyHutsEnabled = false)), 1e-9)
    }

    @Test
    fun `all final flavors clamp at both bounds`() {
        assertEquals(2.5, score(base.copy(offense = -5, captureDefeatedEnemyChance = 1)), 0.0)
        assertEquals(21.5, score(base.copy(offense = 30, captureDefeatedEnemyChance = 1)), 0.0)
        assertEquals(2.5, score(base.copy(defense = -5, captureDefeatedEnemyChance = 1)), 0.0)
        assertEquals(12.0, score(base.copy(defense = 30, captureDefeatedEnemyChance = 1)), 0.0)
        assertEquals(0.6000000000000001, score(base.copy(cityDefense = -5, cityDefensePercent = 1)), 0.0)
        assertEquals(12.0, score(base.copy(cityDefense = 30, cityDefensePercent = 1)), 0.0)
        assertEquals(2.0, score(base.copy(recon = -5, goodyHutYieldBonus = 1)), 0.0)
        assertEquals(21.0, score(base.copy(recon = 30, goodyHutYieldBonus = 1)), 0.0)
        assertEquals(4.5, score(base.copy(naval = -5, friendlyHealChange = 1)), 0.0)
        assertEquals(14.0, score(base.copy(naval = 30, friendlyHealChange = 1)), 0.0)
        assertEquals(80.0, score(base.copy(ranged = -5, nearbyEnemyCombatRange = 1)), 0.0)
        assertEquals(840.0, score(base.copy(ranged = 30, nearbyEnemyCombatRange = 1)), 0.0)
        // Owned bonuses do not contribute unless their candidate is nonzero.
        assertEquals(0.0, score(base.copy(ownCityDefensePercent = 9, ownHillsAttackPercent = 8,
            ownHillsDefensePercent = 7, ownFriendlyHeal = 6, ownSameTileHeal = 5)), 0.0)
    }

    @Test
    fun `hills multiplication order retains binary64 rounding`() {
        // Oracle search: (-205527342.0 * 41) * .2 = -1685324204.4;
        // (-205527342.0 * .2) * 41 = -1685324204.4000003.
        assertEquals(-1685324204.4, score(base.copy(offense = 20, defense = 1,
            hillsAttackPercent = -205527342)), 0.0)
    }

    @Test
    fun `heal weight precedes health factor`() {
        // (22960728.0*28)*(.5+.5*82/101) = 582429555.8019803;
        // applying the health factor before the weight gives 582429555.8019801.
        assertEquals(582429555.8019803, score(base.copy(naval = 20, friendlyHealChange = 22960728,
            damage = 82, maxHitPoints = 101)), 0.0)
    }

    @Test
    fun `health always heal war and ranged branches`() {
        val heal = base.copy(friendlyHealChange = 4)
        assertEquals(30.0, score(heal), 0.0)
        assertEquals(45.0, score(heal.copy(damage = 50)), 0.0)
        assertEquals(60.0, score(heal.copy(damage = 100)), 0.0)
        assertEquals(60.0, score(heal.copy(damage = 1, maxHitPoints = 0)), 0.0)
        assertEquals(120.0, score(heal.copy(ownAlwaysHeal = true)), 0.0)
        assertEquals(15.0, score(heal.copy(plotOwnerAtWar = true)), 0.0)
        assertEquals(60.0, score(heal.copy(ownAlwaysHeal = true, plotOwnerAtWar = true)), 0.0)
        assertEquals(36.0, score(base.copy(nearbyEnemyCombatMod = 4, canAttackRanged = true)), 0.0)
        assertEquals(480.0, score(base.copy(nearbyEnemyCombatRange = 4, canAttackRanged = true)), 0.0)
    }
}
