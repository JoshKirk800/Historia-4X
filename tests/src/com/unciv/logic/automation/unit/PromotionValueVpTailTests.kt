package com.unciv.logic.automation.unit

import org.junit.Assert.assertEquals
import org.junit.Test

class PromotionValueVpTailTests {
    private val base = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, mobile = 5, recon = 6, naval = 7)
    private fun score(input: PromotionValueVpInput) = PromotionValueVp.partialValue(input)

    @Test
    fun `individual terms follow source weights`() {
        // In source order: 4*10*.3, 4*8*.3, 4*18*5, 4*7*.2,
        // 4*11*.15, 4*7, (7+4)*5, 4*11*.3, 4*12*.2, 4*11*.15,
        // (2+3)*18*5, 4*12*3, 4*8*.5.
        assertEquals(12.0, score(base.copy(openFromPercent = 4)), 0.0)
        assertEquals(9.6, score(base.copy(roughFromPercent = 4)), 0.0)
        assertEquals(360.0, score(base.copy(reconChange = 4)), 0.0)
        assertEquals(5.6000000000000005, score(base.copy(goldenAgeValueFromKills = 4)), 0.0)
        assertEquals(6.6, score(base.copy(attackFullyHealedMod = 4)), 0.0)
        assertEquals(28.0, score(base.copy(maxHitPointsModifier = 4)), 0.0)
        assertEquals(55.0, score(base.copy(noSupply = true)), 0.0)
        assertEquals(13.2, score(base.copy(friendlyLandsModifier = 4)), 0.0)
        assertEquals(9.600000000000001, score(base.copy(capitalDefenseModifier = 4)), 0.0)
        assertEquals(6.6, score(base.copy(friendlyLandsAttackModifier = 4)), 0.0)
        assertEquals(450.0, score(base.copy(gainsXpFromSpotting = true, visibilityRange = 2, baseMoves = 3)), 0.0)
        assertEquals(144.0, score(base.copy(xpFromPillaging = 4, baseMoves = 3)), 0.0)
        assertEquals(16.0, score(base.copy(extraXpOnKill = 4)), 0.0)
    }

    @Test
    fun `unit flags and source oddity select their branches`() {
        assertEquals(24.0, score(base.copy(openFromPercent = 4, mounted = true)), 0.0)
        assertEquals(4.8, score(base.copy(roughFromPercent = 4, ownOpenFromPercent = 1)), 0.0)
        assertEquals(12.0, score(base.copy(roughFromPercent = 4, ownRoughFromPercent = 1)), 0.0)
        assertEquals(13.2, score(base.copy(attackFullyHealedMod = 4, canAttackRanged = true)), 0.0)
        assertEquals(18.0, score(base.copy(maxHitPointsModifier = 4, canAttackRanged = true)), 0.0)
        assertEquals(0.0, score(base.copy(noSupply = true, ownNoSupply = true)), 0.0)
        assertEquals(0.0, score(base.copy(ownNoSupply = true)), 0.0)
        val spotting = base.copy(visibilityRange = 2, baseMoves = 3)
        assertEquals(450.0, score(spotting.copy(gainsXpFromSpotting = true)), 0.0)
        assertEquals(0.0, score(spotting.copy(gainsXpFromSpotting = true, ownGainsXpFromSpotting = true)), 0.0)
        assertEquals(0.0, score(spotting), 0.0)
        assertEquals(0.0, score(spotting.copy(ownGainsXpFromSpotting = true)), 0.0)
        assertEquals(288.0, score(base.copy(xpFromPillaging = 4, baseMoves = 3, ownFreePillageMoves = true)), 0.0)
    }

    @Test
    fun `signed candidates retain own addends`() {
        // Each own total is 5, each candidate is -1; the resulting weight is positive.
        assertEquals(12.0, score(base.copy(openFromPercent = -1, ownOpenFromPercent = 5)), 0.0)
        assertEquals(9.6, score(base.copy(roughFromPercent = -1, ownRoughFromPercent = 5)), 0.0)
        assertEquals(-90.0, score(base.copy(reconChange = -1)), 0.0)
        assertEquals(-1.4000000000000001, score(base.copy(goldenAgeValueFromKills = -1)), 0.0)
        assertEquals(6.6, score(base.copy(attackFullyHealedMod = -1, ownAttackFullyHealedMod = 5)), 0.0)
        assertEquals(-7.0, score(base.copy(maxHitPointsModifier = -1)), 0.0)
        assertEquals(13.2, score(base.copy(friendlyLandsModifier = -1, ownFriendlyLandsModifier = 5)), 0.0)
        assertEquals(9.600000000000001, score(base.copy(capitalDefenseModifier = -1, ownCapitalDefenseModifier = 5)), 0.0)
        assertEquals(6.6, score(base.copy(friendlyLandsAttackModifier = -1, ownFriendlyLandsAttackModifier = 5)), 0.0)
    }

    @Test
    fun `tail flavors clamp independently at both bounds`() {
        for ((raw, clamped) in listOf(-4 to 1, 30 to 20)) {
            assertEquals((clamped + 8) * 0.3, score(base.copy(offense = raw, openFromPercent = 1)), 0.0)
            assertEquals((2 + 2 * clamped) * 0.3, score(base.copy(defense = raw, roughFromPercent = 1)), 0.0)
            assertEquals((3 * clamped) * 0.2, score(base.copy(cityDefense = raw, capitalDefenseModifier = 1)), 0.0)
            assertEquals((5 + clamped) * 0.3, score(base.copy(mobile = raw, openFromPercent = 1)), 0.0)
            assertEquals((3 * clamped * 5).toDouble(), score(base.copy(recon = raw, reconChange = 1)), 0.0)
            assertEquals(((clamped + 4) * 5).toDouble(), score(base.copy(naval = raw, noSupply = true)), 0.0)
        }
    }

    @Test
    fun `candidate boundaries and multiplication order remain exact`() {
        assertEquals(3.0, score(base.copy(openFromPercent = 1)), 0.0)
        assertEquals(2.4, score(base.copy(roughFromPercent = 1)), 0.0)
        assertEquals(90.0, score(base.copy(reconChange = 1)), 0.0)
        assertEquals(1.4000000000000001, score(base.copy(goldenAgeValueFromKills = 1)), 0.0)
        assertEquals(1.65, score(base.copy(attackFullyHealedMod = 1)), 0.0)
        assertEquals(7.0, score(base.copy(maxHitPointsModifier = 1)), 0.0)
        assertEquals(3.3, score(base.copy(friendlyLandsModifier = 1)), 0.0)
        assertEquals(2.4000000000000004, score(base.copy(capitalDefenseModifier = 1)), 0.0)
        assertEquals(1.65, score(base.copy(friendlyLandsAttackModifier = 1)), 0.0)
        assertEquals(4.8, score(base.copy(roughFromPercent = 4, ownOpenFromPercent = -1)), 0.0)
        // Independent search: integer weight first and fraction first differ in the last binary64 bit.
        assertEquals(8367470961.299999, score(base.copy(offense = 3, defense = 15, roughFromPercent = 845199087)), 0.0)
        assertEquals(-15164953536.6, score(base.copy(defense = 19, cityDefense = 4, friendlyLandsModifier = -1872216486)), 0.0)
        assertEquals(2851132508.4, score(base.copy(cityDefense = 11, capitalDefenseModifier = 431989774)), 0.0)
        assertEquals(-5611449916.8, score(base.copy(defense = 20, cityDefense = 11, friendlyLandsAttackModifier = -890706336)), 0.0)
        assertEquals(22758243.200000003, score(base.copy(offense = 5, defense = 18, goldenAgeValueFromKills = 4063972)), 0.0)
    }

    @Test
    fun `multipliers retain source order`() {
        // (-1886028877 + 410529190) * 15 * .3 = -6639748591.5;
        // multiplying by .3 before 15 gives -6639748591.499999 instead.
        assertEquals(-6639748591.5, score(PromotionValueVpInput(offense = 5, defense = 5, mobile = 5,
            openFromPercent = -1886028877, ownOpenFromPercent = 410529190)), 0.0)
    }

    @Test
    fun `mixed prior families and tail accumulate in source order`() {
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
        // The ranged fixture permits F's new free-pillage term; melee exercises J1's owned doubling.
        // Independent A-I subtotals are 30398.233660439233 and 23387.137198074175.
        assertEquals(30685.433660439234, score(b.copy(canAttackRanged = true, ownFreePillageMoves = false)), 1e-9)
        assertEquals(23630.737198074177, score(b.copy(mounted = true, plotOwnerAtWar = false,
            seaDomain = false, damage = 0, needAir = false, airInterceptRange = 0)), 1e-9)
    }

    @Test
    fun `experience terms require positive candidate values`() {
        for (n in listOf(-1, 0)) {
            assertEquals(0.0, score(base.copy(xpFromPillaging = n, extraXpOnKill = n, baseMoves = 3)), 0.0)
        }
        assertEquals(40.0, score(base.copy(xpFromPillaging = 1, extraXpOnKill = 1, baseMoves = 3)), 0.0)
    }
}
