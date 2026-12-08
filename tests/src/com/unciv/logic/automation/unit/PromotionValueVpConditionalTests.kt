package com.unciv.logic.automation.unit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PromotionValueVpConditionalTests {
    private val land = PromotionValueVpDomain.LAND
    private val sea = PromotionValueVpDomain.SEA
    private val soldier = PromotionValueVpPlayerUnit(land, isCombatUnit = true)
    private val general = PromotionValueVpPlayerUnit(land, isGreatGeneral = true)
    private val admiral = PromotionValueVpPlayerUnit(sea, isGreatAdmiral = true)
    private val base = PromotionValueVpInput(isConditionalPromotion = true)
    private fun score(input: PromotionValueVpInput, prior: Double = 150.7): Int {
        val method = Class.forName("com.unciv.logic.automation.unit.PromotionValueVpConditionalKt")
            .getDeclaredMethod("promotionValueVpConditional", PromotionValueVpInput::class.java, Double::class.javaPrimitiveType)
        try {
            return method.invoke(null, input, prior) as Int
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.targetException
        }
    }

    @Test
    fun `health factor is integer divided before multiplication`() {
        for ((health, expected) in listOf(0 to 150, 1 to 150, 2 to 0, 50 to 0, 100 to 0, 202 to 0, 400 to -150))
            assertEquals(expected, score(base.copy(minEffectiveHealth = health)))
        assertEquals(150, score(base.copy(isConditionalPromotion = false, minEffectiveHealth = 100)))
    }

    @Test
    fun `leadership counts only matching active leaders and matching combat units`() {
        val units = listOf(soldier, soldier, soldier, general, admiral,
            general.copy(isDelayedDeath = true), general.copy(isProjectedToDieNextTurn = true),
            PromotionValueVpPlayerUnit(sea, isCombatUnit = true))
        assertEquals(150, score(base.copy(requiresLeadership = true, playerUnits = units)))
        assertEquals(0, score(base.copy(requiresLeadership = true, playerUnits = List(6) { soldier } + general)))
        assertEquals(450, score(base.copy(requiresLeadership = true, playerUnits = List(4) { soldier } + List(3) { general })))
        val naval = listOf(PromotionValueVpPlayerUnit(sea, isCombatUnit = true), admiral, general)
        assertEquals(750, score(base.copy(seaDomain = true, requiresLeadership = true, playerUnits = naval)))
    }

    @Test
    fun `each leader and unit predicate is independent`() {
        val navalSoldier = PromotionValueVpPlayerUnit(sea, isCombatUnit = true)
        for (maritime in listOf(false, true)) {
            val combat = if (maritime) navalSoldier else soldier
            val matchingLeader = if (maritime) admiral else general
            val otherLeader = if (maritime) general else admiral
            val input = base.copy(seaDomain = maritime, requiresLeadership = true)
            fun evaluate(vararg units: PromotionValueVpPlayerUnit) = score(input.copy(playerUnits = units.toList()))
            assertEquals(750, evaluate(combat, matchingLeader))
            assertEquals(0, evaluate(combat, otherLeader))
            assertEquals(0, evaluate(combat, matchingLeader.copy(isDelayedDeath = true)))
            assertEquals(0, evaluate(combat, matchingLeader.copy(isProjectedToDieNextTurn = true)))
            assertEquals(750, evaluate(combat, matchingLeader, combat.copy(isCombatUnit = false)))
            assertEquals(750, evaluate(combat, matchingLeader, combat.copy(domain = if (maritime) land else sea)))
            assertEquals(300, evaluate(combat, combat, matchingLeader))
            // Leader qualification uses the scored domain, not the leader's own domain.
            assertEquals(750, evaluate(combat, matchingLeader.copy(domain = if (maritime) land else sea)))
            // Death flags exclude leaders, not matching combat units.
            assertEquals(300, evaluate(combat, combat.copy(isDelayedDeath = true), matchingLeader))
            assertEquals(300, evaluate(combat, combat.copy(isProjectedToDieNextTurn = true), matchingLeader))
        }
    }

    @Test
    fun `leadership ratio and health interaction follow integer order`() {
        for (maritime in listOf(false, true)) {
            val fighter = PromotionValueVpPlayerUnit(if (maritime) sea else land, isCombatUnit = true)
            val leader = if (maritime) admiral else general
            for ((leaders, units, expected) in listOf(Triple(0, 3, 0), Triple(1, 3, 150),
                Triple(1, 4, 150), Triple(3, 3, 750), Triple(5, 2, 1800), Triple(3, 4, 450), Triple(1, 6, 0))) {
                val input = base.copy(seaDomain = maritime, requiresLeadership = true,
                    playerUnits = List(units) { fighter } + List(leaders) { leader })
                assertEquals(expected, score(input))
                assertEquals(0, score(input.copy(minEffectiveHealth = 2)))
                assertEquals(-expected, score(input.copy(minEffectiveHealth = 400)))
            }
        }
    }

    @Test
    fun `other domains count matching combat units but never generals or admirals`() {
        val hover = PromotionValueVpPlayerUnit(PromotionValueVpDomain.HOVER, isCombatUnit = true)
        assertEquals(0, score(base.copy(otherDomain = PromotionValueVpDomain.HOVER, requiresLeadership = true,
            playerUnits = listOf(hover, general, admiral))))
    }

    @Test
    fun `cast first differs from floating multiplication and wrapped division truncates toward zero`() {
        val input = base.copy(requiresLeadership = true, playerUnits = listOf(soldier, soldier, general))
        // Script: trunc(1.9)*200/100 = 2, trunc(1.9*200/100) = 3; symmetric for -1.9.
        assertEquals(2, score(input, 1.9))
        assertEquals(-2, score(input, -1.9))
        // 21474837*100 wraps to -2147483596, then /100 truncates toward zero.
        assertEquals(-21474835, score(base, 21474837.9))
        assertEquals(0, score(base, Double.NEGATIVE_INFINITY))
    }

    @Test
    fun `division guard is restricted to leadership and evaluated even with zero health factor`() {
        assertEquals(150, score(base))
        assertEquals(150, score(base.copy(isConditionalPromotion = false, requiresLeadership = true)))
        assertThrows(IllegalArgumentException::class.java) { score(base.copy(requiresLeadership = true)) }
        val error = assertThrows(IllegalArgumentException::class.java) {
            score(base.copy(requiresLeadership = true, minEffectiveHealth = 2))
        }
        assert(error.message!!.contains("33631"))
    }

    @Test
    fun `casts and overflow follow Kotlin int operations`() {
        assertEquals(-150, score(base, -150.7))
        assertEquals(-1, score(base, Double.POSITIVE_INFINITY))
        assertEquals(0, score(base, Double.NaN))
        assertEquals(0, score(base, 1073741824.0))
    }

    @Test
    fun `mixed complete scores retain conditional arithmetic`() {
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
        val ranged = tail.copy(canAttackRanged = true, ownFreePillageMoves = false)
        val mounted = tail.copy(mounted = true, plotOwnerAtWar = false, seaDomain = false, airDomain = false,
            damage = 0, needAir = false, airInterceptRange = 0, goodyHutsEnabled = false)
        // Independent A-K oracle: ranged 31842.173264399626; land 25912.937198074174.
        for ((fixture, raw) in listOf(ranged to 31842, mounted to 25912)) {
            val domain = if (fixture.seaDomain) PromotionValueVpDomain.SEA else PromotionValueVpDomain.LAND
            val fighter = PromotionValueVpPlayerUnit(domain, isCombatUnit = true)
            val leader = PromotionValueVpPlayerUnit(domain, isGreatGeneral = !fixture.seaDomain,
                isGreatAdmiral = fixture.seaDomain)
            assertEquals(raw, PromotionValueVp.finalValue(fixture))
            for (health in listOf(0, 1, 2, 50, 100, 202, 400)) {
                val factor = when (health) { 0, 1 -> 1; 400 -> -1; else -> 0 }
                assertEquals(raw * factor, PromotionValueVp.finalValue(fixture.copy(
                    isConditionalPromotion = true, minEffectiveHealth = health)))
            }
            for ((leaders, units, factor) in listOf(Triple(0, 3, 0), Triple(1, 3, 1), Triple(1, 4, 1),
                Triple(3, 3, 5), Triple(5, 2, 12))) {
                assertEquals(raw * factor, PromotionValueVp.finalValue(fixture.copy(isConditionalPromotion = true,
                    requiresLeadership = true, playerUnits = List(units) { fighter } + List(leaders) { leader })))
            }
        }
    }

    @Test
    fun `final entry applies modifier after partial accumulation`() {
        val input = base.copy(combatPercent = 50, minEffectiveHealth = 400)
        assertEquals(150.0, PromotionValueVp.partialValue(input), 0.0)
        assertEquals(-150, PromotionValueVp.finalValue(input))
    }
}
