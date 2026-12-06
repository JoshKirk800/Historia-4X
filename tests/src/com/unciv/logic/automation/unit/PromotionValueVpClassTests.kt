package com.unciv.logic.automation.unit

import org.junit.Assert.assertEquals
import org.junit.Test

class PromotionValueVpClassTests {
    private val base = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4, naval = 5, antiAir = 6)
    private fun score(input: PromotionValueVpInput) = PromotionValueVp.partialValue(input)

    @Test
    fun `class blocks count shared promotion getters independently`() {
        // Attack: (1+2+3+4)*7*.15=10.5; defense: (1+5+3+6)*8*.15=18.
        val entry = PromotionValueVpClassEntry(1, 2, 5, 3, 4, 6)
        assertEquals(28.5, score(base.copy(unitCombatClasses = listOf(null, entry))), 0.0)
    }

    @Test
    fun `strictly positive sums score attack and defense independently`() {
        val a = PromotionValueVpClassEntry(unitCombatModifierPercentAttack = 1, unitCombatModifierPercentDefense = -1)
        val b = PromotionValueVpClassEntry(unitCombatModifierPercentAttack = -1, unitCombatModifierPercentDefense = 1)
        assertEquals(1.05, score(base.copy(unitCombatClasses = listOf(a))), 1e-12)
        assertEquals(1.2, score(base.copy(unitCombatClasses = listOf(b))), 1e-12)
        assertEquals(0.0, score(base.copy(unitCombatClasses = listOf(PromotionValueVpClassEntry()))), 0.0)
    }

    @Test
    fun `all ranged sea and intercept combinations multiply only the extra`() {
        val entry = PromotionValueVpClassEntry(unitCombatModifierPercentAttack = 10)
        for (ranged in listOf(false, true)) for (sea in listOf(false, true)) for (air in listOf(false, true)) {
            var extra = 70.0
            extra *= 0.15
            if (ranged) extra *= 0.6
            if (sea) extra *= 0.8
            if (air) extra *= 1.5
            assertEquals(9.0 + extra, score(base.copy(combatPercent = 1, canAttackRanged = ranged,
                seaDomain = sea, airInterceptRange = if (air) 1 else 0, unitCombatClasses = listOf(entry))), 0.0)
        }
    }

    @Test
    fun `each class getter contributes to its blocks`() {
        val entries = listOf(
            PromotionValueVpClassEntry(unitCombatModifierPercent = 1) to 2.25,
            PromotionValueVpClassEntry(unitCombatModifierPercentAttack = 1) to 1.05,
            PromotionValueVpClassEntry(unitCombatModifierPercentDefense = 1) to 1.2,
            PromotionValueVpClassEntry(combatModPerAdjacentUnitCombatModifierPercent = 1) to 2.25,
            PromotionValueVpClassEntry(combatModPerAdjacentUnitCombatAttackModifier = 1) to 1.05,
            PromotionValueVpClassEntry(combatModPerAdjacentUnitCombatDefenseModifier = 1) to 1.2,
        )
        for ((entry, expected) in entries)
            assertEquals(expected, score(base.copy(unitCombatClasses = listOf(entry))), 1e-12)
    }

    @Test
    fun `class and domain flavors clamp both bounds`() {
        val classes = listOf(PromotionValueVpClassEntry(unitCombatModifierPercent = 2))
        val domains = listOf(PromotionValueVpDomainEntry(PromotionValueVpDomain.SEA, domainAttackPercent = 2),
            PromotionValueVpDomainEntry(PromotionValueVpDomain.LAND, domainAttackPercent = 2),
            PromotionValueVpDomainEntry(PromotionValueVpDomain.AIR, domainAttackPercent = 2))
        val i = base.copy(unitCombatClasses = classes, domains = domains)
        // Class 2*(3*O+3*D)*.15; domains D+2N, D+O+C and 3AA.
        assertEquals(10.8, score(i.copy(offense = -3, defense = -2, cityDefense = -1, naval = -5, antiAir = 0)), 1e-12)
        assertEquals(216.0, score(i.copy(offense = 30, defense = 31, cityDefense = 32, naval = 33, antiAir = 34)), 1e-12)
    }

    @Test
    fun `binary multiplication and iteration order are source order`() {
        // 13*7*.15*.6*.8*1.5 = 9.828; swapping .6 and .8 gives 9.828000000000001.
        val input = base.copy(canAttackRanged = true, seaDomain = true, airInterceptRange = 1,
            unitCombatClasses = listOf(PromotionValueVpClassEntry(unitCombatModifierPercentAttack = 13)))
        assertEquals(9.828, score(input), 0.0)
        // [4,1,2]*7*.15 in index order is 7.35; reverse is 7.3500000000000005.
        val ordered = listOf(4, 1, 2).map { PromotionValueVpClassEntry(unitCombatModifierPercentAttack = it) }
        assertEquals(7.35, score(base.copy(unitCombatClasses = ordered)), 0.0)
    }

    @Test
    fun `domain iteration preserves rounding order`() {
        // Prior: (200000000*5)*2000000100/100*.5 = 10000000500000000.0.
        // Add 1.5, 3, 3: 10000000500000008.0; reverse yields 10000000500000010.0.
        val domains = listOf(
            PromotionValueVpDomainEntry(PromotionValueVpDomain.SEA, domainAttackPercent = 1),
            PromotionValueVpDomainEntry(PromotionValueVpDomain.AIR, domainAttackPercent = 2),
            PromotionValueVpDomainEntry(PromotionValueVpDomain.LAND, domainAttackPercent = 2),
        )
        assertEquals(10000000500000008.0, score(PromotionValueVpInput(domains = domains,
            adjacentCityDefense = 200000000, ownAdjacentCityDefense = 2000000000)), 0.0)
    }

    @Test
    fun `domain boundaries and individual getter weights`() {
        for (domain in listOf(PromotionValueVpDomain.SEA, PromotionValueVpDomain.LAND, PromotionValueVpDomain.AIR)) {
            val weight = when (domain) {
                PromotionValueVpDomain.SEA -> 13.0
                PromotionValueVpDomain.LAND -> 9.0
                else -> 18.0
            }
            fun value(modifier: Int, attack: Int, defense: Int) = score(base.copy(domains = listOf(
                PromotionValueVpDomainEntry(domain, modifier, attack, defense))))
            assertEquals(0.0, value(0, 0, 0), 0.0)
            assertEquals(0.0, value(0, -1, 0), 0.0)
            assertEquals(weight / 2, value(0, 1, 0), 0.0)
            assertEquals(weight / 2, value(0, 0, 1), 0.0)
            assertEquals(weight, value(1, 0, 0), 0.0)
        }
    }

    @Test
    fun `mixed totals retain all source families`() {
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
        val classes = listOf(null, PromotionValueVpClassEntry(1, 2, 5, 3, 4, 6),
            PromotionValueVpClassEntry(-7, 9, 12, 3, 1, -2), PromotionValueVpClassEntry(0, -1, -1))
        val domains = PromotionValueVpDomain.values().map { PromotionValueVpDomainEntry(it, 1, 2, 3) }
        // The independent A-I oracle sums the two loops after both terrain loops.
        assertEquals(30398.233660439233, score(b.copy(canAttackRanged = true,
            unitCombatClasses = classes, domains = domains)), 1e-9)
        assertEquals(23471.137198074175, score(b.copy(mounted = true, plotOwnerAtWar = false,
            seaDomain = false, damage = 0, needAir = false, airInterceptRange = 0,
            unitCombatClasses = classes, domains = domains)), 1e-9)
    }

    @Test
    fun `domain weights and positive guard preserve skipped identities`() {
        // 2*1+2+3=7: sea 7*13/2, land 7*9/2, air 7*18/2.
        val domains = PromotionValueVpDomain.values().map { PromotionValueVpDomainEntry(it, 1, 2, 3) }
        assertEquals(140.0, score(base.copy(domains = domains)), 0.0)
        assertEquals(0.0, score(base.copy(domains = listOf(
            PromotionValueVpDomainEntry(PromotionValueVpDomain.SEA, 1, -2),
            PromotionValueVpDomainEntry(PromotionValueVpDomain.LAND, -1, 1),
            PromotionValueVpDomainEntry(PromotionValueVpDomain.HOVER, 4)))), 0.0)
    }
}
