package com.unciv.logic.automation.unit

/** Synthetic inputs for the first, currently uncalled, part of VP's promotion value. */
data class PromotionValueVpInput(
    val offense: Int = 1,
    val defense: Int = 1,
    val cityDefense: Int = 1,
    val ranged: Int = 1,
    val mobile: Int = 1,
    val damage: Int = 0,
    val maxHitPoints: Int = 100,
    val instantHeal: Boolean = false,
    val combatPercent: Int = 0,
    val combatPerAlliance: Int = 0,
    val allies: Int = 0,
    val allianceCap: Int = 5,
    val combatPerLevel: Int = 0,
    val level: Int = 1,
    val vsUnhappy: Int = 0,
    val attackMod: Int = 0,
    /** Existing unit total from getAttackModifier(). */
    val ownAttackModifier: Int = 0,
    val rangedAttackModifier: Int = 0,
    val defenseMod: Int = 0,
    val changeDamageValue: Int = 0,
    val damageTakenMod: Int = 0,
    val influenceFromCombatXpTimes100: Int = 0,
    val maxHitPointsChange: Int = 0,
    val rangedDefenseMod: Int = 0,
    /** Unit IsCanAttackRanged(), not merely whether its range is positive. */
    val canAttackRanged: Boolean = false,
    /** Unit baseMoves(false). */
    val baseMoves: Int = 0,
    /** Unit GetRange(). */
    val range: Int = 0,
    val openAttack: Int = 0,
    val ownOpenAttack: Int = 0,
    val openRangedAttack: Int = 0,
    val ownOpenRangedAttack: Int = 0,
    val openDefense: Int = 0,
    val ownOpenDefense: Int = 0,
    val roughAttack: Int = 0,
    val ownRoughAttack: Int = 0,
    val roughRangedAttack: Int = 0,
    val ownRoughRangedAttack: Int = 0,
    val roughDefense: Int = 0,
    val ownRoughDefense: Int = 0,
    val outsideFriendlyLands: Int = 0,
    val ownOutsideFriendlyLands: Int = 0,
    val recon: Int = 1,
    val attackAboveHealth: Int = 0,
    val ownAttackAboveHealth: Int = 0,
    val attackBelowHealth: Int = 0,
    val ownAttackBelowHealth: Int = 0,
    val ownHpHealedIfDefeatEnemy: Int = 0,
    val attackWounded: Int = 0,
    val ownAttackWounded: Int = 0,
    val adjacent: Int = 0,
    val noAdjacentUnit: Int = 0,
    val adjacentCityDefense: Int = 0,
    val ownAdjacentCityDefense: Int = 0,
    val flankAttack: Int = 0,
    val ownFlankAttack: Int = 0,
    val extraFlankPower: Int = 0,
    val rangedFlankAttack: Boolean = false,
    val ownRangedFlankAttack: Boolean = false,
    val canMoveAfterAttacking: Boolean = false,
    val attackFortified: Int = 0,
    val ownAttackFortified: Int = 0,
    /** Candidate GetHPHealedIfDefeatEnemy (HPHealedIfDestroyEnemy). */
    val hpHealedIfDefeatEnemy: Int = 0,
    /** Candidate GetAOEDamageOnKill. */
    val aoeDamageOnKill: Int = 0,
    /** Candidate GetExtraWithdrawal; own unit getDefenseModifier. */
    val extraWithdrawal: Int = 0,
    val ownDefenseModifier: Int = 0,
    /** Candidate GetPlagues, UnitPromotions_Plagues iApplyChance values in source order. */
    val plagueApplyChances: List<Int> = emptyList(),
    /** Candidate GetBlockedPromotions().size(). */
    val blockedPromotionCount: Int = 0,
    /** Candidate GetAdjacentEnemySapMovement. */
    val adjacentEnemySapMovement: Int = 0,
    /** Candidate GetCombatChange and unit GetBaseCombatStrength. */
    val combatChange: Int = 0,
    val baseCombatStrength: Int = 0,
    val cityAttack: Int = 0,
    val ownCityAttack: Int = 0,
    val cityAttackPlunder: Int = 0,
    val ownCityAttackPlunder: Int = 0,
    val damageReductionCityAssault: Int = 0,
    val ownDamageReductionCityAssault: Int = 0,
    val numAttacks: Int = 1,
    val extraAttacks: Int = 0,
    val rangeChange: Int = 0,
    val rangeAttackIgnoreLos: Boolean = false,
    val ownRangeAttackIgnoreLos: Boolean = false,
    val splashDamage: Int = 0,
    val ownSplashDamage: Int = 0,
    val tileDamageIfNotMoved: Int = 0,
    val fortifiedModifier: Int = 0,
    val everFortifiable: Boolean = false,
    val ignoreZoc: Boolean = false,
    val ownIgnoreZoc: Boolean = false,
    val candidateMoveAfterAttacking: Boolean = false,
    val naval: Int = 1,
    val sameTileHealChange: Int = 0,
    val ownSameTileHeal: Int = 0,
    val adjacentTileHealChange: Int = 0,
    val ownAdjacentTileHeal: Int = 0,
    val enemyHealChange: Int = 0,
    val ownEnemyHeal: Int = 0,
    val neutralHealChange: Int = 0,
    val ownNeutralHeal: Int = 0,
    val ownFriendlyHeal: Int = 0,
    val alwaysHeal: Boolean = false,
    val ownAlwaysHeal: Boolean = false,
    val flatHealRate: Int = 0,
    val ownFlatHealRate: Int = 0,
    val healOutsideFriendly: Boolean = false,
    val ownHealOutsideFriendly: Boolean = false,
    val seaDomain: Boolean = false,
    val freePillageMoves: Boolean = false,
    val ownFreePillageMoves: Boolean = false,
    val healOnPillage: Boolean = false,
    val ownHealOnPillage: Boolean = false,
    val navalRecon: Int = 1,
    val movesChange: Int = 0,
    val gainsXpFromScouting: Boolean = false,
    val amphib: Boolean = false,
    val ownAmphibious: Boolean = false,
    val river: Boolean = false,
    val ownRiverCrossingNoPenalty: Boolean = false,
    val ignoreTerrainCost: Boolean = false,
    val visibilityChange: Int = 0,
    val air: Int = 1,
    val antiAir: Int = 1,
    val cargoChange: Int = 0,
    val landAirDefenseValue: Int = 0,
    val needAir: Boolean = false,
    val interceptionCombatModifier: Int = 0,
    val canAirPatrol: Boolean = false,
    val ownInterceptChance: Int = 0,
    val ownInterceptionCombatModifier: Int = 0,
    val ownNumInterceptions: Int = 0,
    val interceptChanceChange: Int = 0,
    val airInterceptRange: Int = 0,
    val airInterceptRangeChange: Int = 0,
    val ownExtraAirInterceptRange: Int = 0,
    val airSweepCombatModifier: Int = 0,
    val ownAirSweepCombatModifier: Int = 0,
    val canAirSweep: Boolean = false,
    val evasionChange: Int = 0,
    val numInterceptionChange: Int = 0,
    val interceptionDefenseDamageModifier: Int = 0,
    val airDomain: Boolean = false,
    /** Database-index order; null entries represent missing terrain or feature metadata. */
    val terrains: List<PromotionValueVpTerrainEntry?> = emptyList(),
    val features: List<PromotionValueVpTerrainEntry?> = emptyList(),
    /** Promotion values in source index order; null denotes missing combat-class metadata. */
    val unitCombatClasses: List<PromotionValueVpClassEntry?> = emptyList(),
    /** Promotion domain values in source index order, including unscored domain identities. */
    val domains: List<PromotionValueVpDomainEntry> = emptyList(),
    val openFromPercent: Int = 0,
    val ownOpenFromPercent: Int = 0,
    val roughFromPercent: Int = 0,
    val ownRoughFromPercent: Int = 0,
    val reconChange: Int = 0,
    val goldenAgeValueFromKills: Int = 0,
    val attackFullyHealedMod: Int = 0,
    val ownAttackFullyHealedMod: Int = 0,
    val maxHitPointsModifier: Int = 0,
    val noSupply: Boolean = false,
    val ownNoSupply: Boolean = false,
    val friendlyLandsModifier: Int = 0,
    val ownFriendlyLandsModifier: Int = 0,
    val capitalDefenseModifier: Int = 0,
    val ownCapitalDefenseModifier: Int = 0,
    val friendlyLandsAttackModifier: Int = 0,
    val ownFriendlyLandsAttackModifier: Int = 0,
    val gainsXpFromSpotting: Boolean = false,
    val ownGainsXpFromSpotting: Boolean = false,
    val visibilityRange: Int = 0,
    val xpFromPillaging: Int = 0,
    val extraXpOnKill: Int = 0,
    /** True unless GAMEOPTION_NO_GOODY_HUTS is set. */
    val goodyHutsEnabled: Boolean = true,
    val goodyHutYieldBonus: Int = 0,
    val captureDefeatedEnemyChance: Int = 0,
    val friendlyHealChange: Int = 0,
    val cityDefensePercent: Int = 0,
    val ownCityDefensePercent: Int = 0,
    val hillsAttackPercent: Int = 0,
    val ownHillsAttackPercent: Int = 0,
    val hillsDefensePercent: Int = 0,
    val ownHillsDefensePercent: Int = 0,
    val nearbyEnemyCombatMod: Int = 0,
    val nearbyEnemyCombatRange: Int = 0,
    val isConditionalPromotion: Boolean = false,
    val minEffectiveHealth: Int = 0,
    val requiresLeadership: Boolean = false,
    /** Domain for units that are neither sea nor air; seaDomain and airDomain take precedence. */
    val otherDomain: PromotionValueVpDomain = PromotionValueVpDomain.LAND,
    /** Owner's units; includes the scored unit when it is present in the owner's list. */
    val playerUnits: List<PromotionValueVpPlayerUnit> = emptyList(),
    /** Unit type IsMounted(). */
    val mounted: Boolean = false,
    /** The plot has an owner and that owner is at war with the unit owner (V:CvUnit.cpp:32152). */
    val plotOwnerAtWar: Boolean = false,
)

/**
 * Uncalled partial raw score, not a complete scorer. CvUnit::AI_promotionValue clamps the ten
 * flavors used here and accumulates these terms in order (V:CvUnit.cpp:32133-33609).
 * Blitz adds zero. [partialValue] preserves the raw accumulator; [finalValue] applies the
 * conditional modifier and cast. Production input mapping and dispatch are omitted.
 * Integer expressions are evaluated before conversion to Double, except existing modifiers assigned
 * to VP's double accumulator first. Float literals are widened. CombatChange's unguarded integer
 * denominator is a named risk: VP has undefined behavior at zero; Kotlin throws ArithmeticException.
 * Only nonzero base combat strength is a valid source state when combatChange is nonzero.
 */
object PromotionValueVp {
    fun finalValue(input: PromotionValueVpInput): Int = promotionValueVpConditional(input, partialValue(input))

    fun partialValue(input: PromotionValueVpInput): Double {
        val offense = input.offense.coerceIn(1, 20)
        val defense = input.defense.coerceIn(1, 20)
        val cityDefense = input.cityDefense.coerceIn(1, 20)
        val ranged = input.ranged.coerceIn(1, 20)
        val mobile = input.mobile.coerceIn(1, 20)
        val combatFlavors = offense + defense + cityDefense
        var value = 0.0
        if (input.instantHeal && input.damage >= input.maxHitPoints / 2) value += 1000
        value += (input.combatPercent * combatFlavors).toDouble()
        value += (input.combatPerAlliance * minOf(input.allies, input.allianceCap) * combatFlavors).toDouble()
        value += (input.combatPerLevel * input.level * combatFlavors).toDouble()
        value += (input.vsUnhappy * (2 * offense + ranged) / 6).toDouble()
        val defenseFlavors = 2 * offense + defense
        if (input.attackMod != 0) {
            var extra = (input.ownAttackModifier.toDouble() + input.attackMod) * combatFlavors
            extra *= if (input.canAttackRanged) 0.7f.toDouble() else 0.4f.toDouble()
            value += extra
        }
        if (input.rangedAttackModifier != 0) {
            var extra = (input.rangedAttackModifier * combatFlavors).toDouble()
            extra *= 0.7f.toDouble()
            value += extra
        }
        if (input.defenseMod != 0) {
            var extra = (input.defenseMod * defenseFlavors).toDouble()
            extra *= if (input.canAttackRanged) 0.35f.toDouble() else 0.7f.toDouble()
            value += extra
        }
        if (input.changeDamageValue != 0) value += (input.changeDamageValue * defenseFlavors).toDouble() * -6
        if (input.damageTakenMod != 0) value += (input.damageTakenMod * defenseFlavors).toDouble() * -2
        if (input.influenceFromCombatXpTimes100 != 0)
            value += (input.influenceFromCombatXpTimes100 * defenseFlavors).toDouble() / 5
        if (input.maxHitPointsChange != 0) {
            var extra = if (input.canAttackRanged) (input.maxHitPointsChange * combatFlavors).toDouble()
                else (input.maxHitPointsChange * defenseFlavors).toDouble()
            extra *= if (input.canAttackRanged) 0.5 else 1.0
            value += extra
        }
        if (input.rangedDefenseMod != 0) {
            var extra = (input.rangedDefenseMod * defenseFlavors).toDouble()
            extra /= maxOf(1, input.baseMoves)
            if (input.canAttackRanged) extra /= maxOf(1, input.range)
            value += extra
        }
        if (input.openAttack != 0) {
            var extra = (input.openAttack + input.ownOpenAttack.toDouble()) * (offense + defense + mobile)
            extra *= 0.3
            if (input.mounted) extra *= 2
            value += extra
        }
        if (input.openRangedAttack != 0 && input.canAttackRanged) {
            var extra = (input.openRangedAttack + input.ownOpenRangedAttack.toDouble()) * (offense + defense + mobile)
            extra *= 0.35
            if (input.mounted) extra *= 2
            value += extra
        }
        if (input.openDefense != 0) {
            var extra = (input.openDefense + input.ownOpenDefense.toDouble()) * defenseFlavors
            extra *= 0.3
            value += extra
        }
        if (input.roughAttack != 0) {
            var extra = (input.roughAttack + input.ownRoughAttack.toDouble()) * (offense + 2 * defense)
            extra *= 0.3
            if (input.mounted) extra *= 0.5
            value += extra
        }
        if (input.roughRangedAttack != 0 && input.canAttackRanged) {
            var extra = (input.roughRangedAttack + input.ownRoughRangedAttack.toDouble()) * (offense + 2 * defense)
            extra *= 0.35
            value += extra
        }
        if (input.roughDefense != 0) {
            var extra = (input.roughDefense + input.ownRoughDefense.toDouble()) * defenseFlavors
            extra *= 0.3
            if (input.mounted) extra *= 0.5
            value += extra
        }
        if (input.outsideFriendlyLands != 0) {
            var extra = (input.outsideFriendlyLands + input.ownOutsideFriendlyLands.toDouble()) * (mobile + 2 * offense)
            extra *= 0.7
            if (input.plotOwnerAtWar) extra *= 1.5
            value += extra
        }
        return healthAndFlankValue(input, value)
    }

    private fun healthAndFlankValue(input: PromotionValueVpInput, prior: Double): Double {
        val offense = input.offense.coerceIn(1, 20)
        val defense = input.defense.coerceIn(1, 20)
        val cityDefense = input.cityDefense.coerceIn(1, 20)
        val ranged = input.ranged.coerceIn(1, 20)
        val mobile = input.mobile.coerceIn(1, 20)
        val recon = input.recon.coerceIn(1, 20)
        var value = prior
        if (input.attackAboveHealth != 0) {
            var extra = (input.attackAboveHealth + input.ownAttackAboveHealth.toDouble()) * (defense + 2 * cityDefense)
            extra *= if (input.canAttackRanged) 0.45 else 0.2
            value += extra
        }
        if (input.attackBelowHealth != 0) {
            var extra = (input.attackBelowHealth + (input.ownAttackBelowHealth + input.ownHpHealedIfDefeatEnemy).toDouble()) *
                (defense + 2 * offense)
            extra *= if (input.canAttackRanged) 0.25 else 0.4
            if (input.mounted) extra *= 1.5
            value += extra
        }
        if (input.attackWounded != 0) {
            var extra = (input.attackWounded + input.ownAttackWounded.toDouble()) * (offense + defense + mobile)
            if (input.canAttackRanged) extra *= 0.5 else {
                extra *= 0.4
                if (input.mounted) extra *= 1.6
            }
            value += extra
        }
        if (input.adjacent != 0) {
            var extra = (input.adjacent * (offense + defense + cityDefense)).toDouble()
            extra *= 1.6
            extra /= maxOf(1, input.baseMoves)
            value += extra
        }
        if (input.noAdjacentUnit != 0) {
            var extra = (input.noAdjacentUnit * (mobile + 2 * offense)).toDouble()
            extra /= 1.6
            extra *= maxOf(1, input.baseMoves)
            value += extra
        }
        if (input.adjacentCityDefense != 0) {
            var extra = (input.adjacentCityDefense * (defense + 4 * cityDefense)).toDouble()
            extra *= 100 + input.ownAdjacentCityDefense
            extra /= 100
            extra *= 0.5
            value += extra
        }
        if (input.flankAttack > 0) {
            var extra = (input.flankAttack * (defense + offense + mobile)).toDouble()
            extra *= 100 + input.ownFlankAttack
            extra /= 100
            extra *= 0.5
            extra *= (2 + input.baseMoves) / 2
            value += extra
        }
        if (input.extraFlankPower > 0) {
            var extra = (input.extraFlankPower * (offense + mobile + recon)).toDouble()
            extra *= 100 + input.ownFlankAttack
            extra /= 100
            extra *= (2 + input.baseMoves) / 2
            value += extra
        }
        if (input.rangedFlankAttack && !input.ownRangedFlankAttack && input.canAttackRanged) {
            var extra = (offense + mobile).toDouble()
            extra *= 2
            extra *= maxOf(1, input.baseMoves)
            if (input.canMoveAfterAttacking || input.range > 1) extra *= 5
            value += extra
        }
        if (input.attackFortified != 0) {
            var extra = input.attackFortified + input.ownAttackFortified.toDouble()
            extra *= if (input.canAttackRanged) 2 * ranged + offense else 3 * offense
            extra *= if (input.canAttackRanged) 0.3 else 0.15
            value += extra
        }
        return killAndPlagueValue(input, value)
    }

    private fun killAndPlagueValue(input: PromotionValueVpInput, prior: Double): Double {
        val offense = input.offense.coerceIn(1, 20)
        val defense = input.defense.coerceIn(1, 20)
        val cityDefense = input.cityDefense.coerceIn(1, 20)
        val mobile = input.mobile.coerceIn(1, 20)
        var value = prior
        if (input.hpHealedIfDefeatEnemy != 0) {
            var extra = (input.hpHealedIfDefeatEnemy + input.ownAttackBelowHealth.toDouble()) * (offense + 2 * defense)
            extra *= 1.5
            extra *= 0.5 + 0.5 * input.damage / maxOf(1, input.maxHitPoints)
            value += extra
        }
        if (input.aoeDamageOnKill != 0) {
            val extra = (input.aoeDamageOnKill + input.ownAttackBelowHealth.toDouble()) * (2 * offense + mobile)
            value += extra
        }
        if (input.extraWithdrawal != 0) {
            var extra = (input.extraWithdrawal + (-2 * input.ownDefenseModifier).toDouble()) * (2 * mobile + defense)
            extra *= 0.2
            if (input.canAttackRanged) extra *= 2
            value += extra
        }
        if (input.plagueApplyChances.isNotEmpty()) {
            var extra = (input.plagueApplyChances.sum() * (offense + defense + cityDefense)).toDouble()
            extra *= 0.08
            value += extra
        }
        if (input.blockedPromotionCount != 0) {
            var extra = (2 * offense + defense).toDouble()
            extra *= input.blockedPromotionCount
            extra *= 4
            value += extra
        }
        if (input.adjacentEnemySapMovement != 0) {
            var extra = (input.adjacentEnemySapMovement * (offense + defense + cityDefense)).toDouble()
            extra *= 0.1
            if (input.canAttackRanged) extra /= maxOf(1, input.range)
            value += extra
        }
        if (input.combatChange != 0) {
            var extra = (100 * input.combatChange / input.baseCombatStrength * (offense + defense)).toDouble()
            extra *= 0.5
            value += extra
        }
        return cityAndAttackValue(input, value)
    }

    private fun cityAndAttackValue(input: PromotionValueVpInput, prior: Double): Double {
        val offense = input.offense.coerceIn(1, 20)
        val defense = input.defense.coerceIn(1, 20)
        val cityDefense = input.cityDefense.coerceIn(1, 20)
        val ranged = input.ranged.coerceIn(1, 20)
        var value = prior
        if (input.cityAttack != 0) {
            var extra = (input.cityAttack * (3 * offense)).toDouble()
            extra *= 100 + input.ownCityAttack
            extra /= 100
            extra *= 100 + input.ownDamageReductionCityAssault
            extra /= 100
            extra *= 100 + input.ownCityAttackPlunder
            extra /= 100
            extra *= maxOf(1, input.numAttacks)
            extra *= 0.2
            if (input.plotOwnerAtWar) extra *= 2
            value += extra
        }
        if (input.cityAttackPlunder != 0) {
            var extra = (input.cityAttackPlunder * (3 * offense)).toDouble()
            extra *= 100 + input.ownCityAttack
            extra /= 100
            extra *= maxOf(1, input.numAttacks)
            extra *= 0.08
            if (input.plotOwnerAtWar) extra *= 2
            value += extra
        }
        if (input.damageReductionCityAssault != 0) {
            var extra = (input.damageReductionCityAssault * (3 * offense)).toDouble()
            extra *= 100 + input.ownCityAttack
            extra /= 100
            extra *= 100 + input.ownDamageReductionCityAssault
            extra /= 100
            extra *= 0.25
            if (input.plotOwnerAtWar) extra *= 2
            value += extra
        }
        if (input.extraAttacks != 0) {
            var extra = if (input.canAttackRanged)
                (input.extraAttacks * (offense + defense + cityDefense)).toDouble()
            else (input.extraAttacks * (2 * offense + defense)).toDouble()
            extra *= if (input.canAttackRanged) 20 else 10
            extra *= input.baseMoves
            value += extra
        }
        if (input.rangeChange != 0 && input.canAttackRanged) {
            var extra = (input.rangeChange * (3 * ranged)).toDouble()
            extra *= 100
            extra /= maxOf(1, input.range)
            value += extra
        }
        if (input.rangeAttackIgnoreLos && input.canAttackRanged && !input.ownRangeAttackIgnoreLos) {
            var extra = (ranged * 2 + offense).toDouble()
            extra *= 20
            extra *= input.range
            value += extra
        }
        return splashAndMovementValue(input, value)
    }

    private fun splashAndMovementValue(input: PromotionValueVpInput, prior: Double): Double {
        val offense = input.offense.coerceIn(1, 20)
        val defense = input.defense.coerceIn(1, 20)
        val cityDefense = input.cityDefense.coerceIn(1, 20)
        val mobile = input.mobile.coerceIn(1, 20)
        var value = prior
        if (input.splashDamage != 0) {
            var extra = (input.splashDamage + input.ownSplashDamage.toDouble()) *
                if (input.canAttackRanged) offense + defense + cityDefense else 2 * offense + defense
            extra *= 1.5
            if (input.canAttackRanged) extra *= input.range
            value += extra
        }
        if (input.tileDamageIfNotMoved != 0) {
            var extra = (input.tileDamageIfNotMoved * (offense + defense + cityDefense)).toDouble()
            extra *= 1.5
            value += extra
        }
        if (input.fortifiedModifier != 0 && input.everFortifiable) {
            var extra = (input.fortifiedModifier * (3 * defense)).toDouble()
            extra *= 1.5
            value += extra
        }
        if (input.ignoreZoc && !input.ownIgnoreZoc) {
            var extra = (2 * mobile + offense).toDouble()
            extra *= 10
            extra *= maxOf(1, input.numAttacks)
            value += extra
        }
        // Blitz adds zero: extra attacks already account for it.
        if (input.candidateMoveAfterAttacking && !input.canMoveAfterAttacking) {
            var extra = (2 * mobile + offense).toDouble()
            extra *= 5
            extra *= input.baseMoves
            value += extra
        }
        return promotionValueVpMove(input, healingValue(input, value))
    }

    private fun healingValue(input: PromotionValueVpInput, prior: Double): Double {
        val offense = input.offense.coerceIn(1, 20)
        val defense = input.defense.coerceIn(1, 20)
        val mobile = input.mobile.coerceIn(1, 20)
        val naval = input.naval.coerceIn(1, 20)
        val healthFactor = 0.7 + 0.3 * input.damage / maxOf(1, input.maxHitPoints)
        var value = prior
        if (input.sameTileHealChange != 0) {
            var extra = (input.sameTileHealChange + input.ownSameTileHeal.toDouble()) * (naval + offense + defense)
            if (input.ownAlwaysHeal) extra *= 6
            if (input.plotOwnerAtWar) extra *= 1.5
            extra *= healthFactor
            value += extra
        }
        if (input.adjacentTileHealChange != 0) {
            var extra = (input.adjacentTileHealChange + (3 * input.ownAdjacentTileHeal).toDouble()) *
                (naval + offense + defense)
            extra *= 1.8
            if (input.plotOwnerAtWar) extra *= 1.5
            value += extra
        }
        if (input.enemyHealChange != 0) {
            var extra = (input.enemyHealChange + (input.ownEnemyHeal + input.ownSameTileHeal).toDouble()) *
                (naval + 2 * offense)
            extra *= 0.5
            extra *= healthFactor
            if (input.ownAlwaysHeal) extra *= 6
            if (input.plotOwnerAtWar) extra *= 2
            value += extra
        }
        if (input.neutralHealChange != 0) {
            var extra = (input.neutralHealChange + (input.ownNeutralHeal + input.ownSameTileHeal).toDouble()) *
                (naval + offense + defense)
            extra *= 0.5
            extra *= healthFactor
            if (input.ownAlwaysHeal) extra *= 6
            value += extra
        }
        if (input.alwaysHeal && !input.ownAlwaysHeal) {
            var extra = (10 + input.ownSameTileHeal).toDouble()
            extra += (input.ownFriendlyHeal + input.ownNeutralHeal + input.ownEnemyHeal) / 3
            extra *= offense + 2 * mobile
            extra *= 4
            extra *= healthFactor
            value += extra
        }
        if (input.flatHealRate > 0) {
            var extra = (input.flatHealRate * 2).toDouble()
            if (input.seaDomain && input.ownHealOutsideFriendly) extra += 10
            extra *= offense + mobile + defense
            extra *= 5
            extra *= healthFactor
            value += extra
        }
        if (input.healOutsideFriendly && input.seaDomain && !input.ownHealOutsideFriendly) {
            var extra = (10 + input.ownSameTileHeal + input.ownFlatHealRate).toDouble()
            extra += (input.ownFriendlyHeal + input.ownNeutralHeal + input.ownEnemyHeal) / 3
            extra *= offense + 2 * naval
            extra *= 0.5
            extra *= healthFactor
            if (input.plotOwnerAtWar) extra *= 2
            if (input.ownAlwaysHeal) extra *= 5
            value += extra
        }
        if (input.freePillageMoves && !input.ownFreePillageMoves) {
            var extra = (offense + 2 * mobile).toDouble()
            extra *= healthFactor
            extra *= 8
            if (input.plotOwnerAtWar) extra *= 2
            value += extra
        }
        if (input.healOnPillage && !input.ownHealOnPillage) {
            var extra = (2 * offense + mobile).toDouble()
            extra *= 0.2 + 0.8 * input.damage / maxOf(1, input.maxHitPoints)
            extra *= 25
            if (input.plotOwnerAtWar) extra *= 2
            value += extra
        }
        return value
    }
}
