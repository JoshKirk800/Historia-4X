package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.Ruleset
import com.unciv.models.ruleset.unit.Promotion
import java.lang.reflect.Modifier

/** Families are the ownership boundary for the later context and effect projectors. */
enum class PromotionProjectionFamily { CONTEXT, COMBAT, CITY_HEALING, MOVEMENT_AIR, TERRAIN, MATCHUP, TAIL }

data class PromotionFieldCoverage(val field: String, val family: PromotionProjectionFamily, val result: PromotionProjection<Unit>)
data class PromotionObjectCoverage(val identity: PromotionSourceIdentity, val fields: List<PromotionFieldCoverage>) {
    val admitted get() = fields.all { it.result is PromotionProjection.Value }
    val heldPromotionOrigin: PromotionProjection<Nothing> = PromotionProjection.Unprojectable(
        "The saved promotion set does not retain whether each promotion was free or acquired"
    )
}

/** Scorer-field discovery includes nested records, so newly added fields cannot disappear from reports. */
object PromotionProjectionCoverage {
    private fun fields(type: Class<*>): List<String> = type.declaredFields.asSequence()
        .filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) }
        .map { it.name }.sorted().toList()

    private val terrainFields = fields(PromotionValueVpTerrainEntry::class.java)
    private val classFields = fields(PromotionValueVpClassEntry::class.java)
    private val domainFields = fields(PromotionValueVpDomainEntry::class.java)
    private val playerFields = fields(PromotionValueVpPlayerUnit::class.java)

    private val families: Map<String, PromotionProjectionFamily> = buildMap {
        fun add(family: PromotionProjectionFamily, names: String) {
            for (name in names.split(' ', '\n').filter { it.isNotBlank() })
                require(put(name, family) == null) { "Duplicate projection field $name" }
        }
        add(PromotionProjectionFamily.CONTEXT, """
            offense defense cityDefense ranged mobile recon naval navalRecon air antiAir damage maxHitPoints allies allianceCap level
            canAttackRanged baseMoves range mounted plotOwnerAtWar playerUnits otherDomain seaDomain airDomain needAir numAttacks
            everFortifiable baseCombatStrength goodyHutsEnabled canMoveAfterAttacking gainsXpFromScouting ignoreTerrainCost
            canAirPatrol ownInterceptChance ownInterceptionCombatModifier ownNumInterceptions airInterceptRange ownExtraAirInterceptRange
            ownAirSweepCombatModifier canAirSweep visibilityRange
        """)
        add(PromotionProjectionFamily.COMBAT, """
            instantHeal combatPercent combatPerAlliance combatPerLevel vsUnhappy attackMod ownAttackModifier rangedAttackModifier defenseMod
            changeDamageValue damageTakenMod influenceFromCombatXpTimes100 maxHitPointsChange rangedDefenseMod openAttack ownOpenAttack
            openRangedAttack ownOpenRangedAttack openDefense ownOpenDefense roughAttack ownRoughAttack roughRangedAttack ownRoughRangedAttack
            roughDefense ownRoughDefense outsideFriendlyLands ownOutsideFriendlyLands attackAboveHealth ownAttackAboveHealth attackBelowHealth
            ownAttackBelowHealth ownHpHealedIfDefeatEnemy attackWounded ownAttackWounded adjacent noAdjacentUnit adjacentCityDefense
            ownAdjacentCityDefense flankAttack ownFlankAttack extraFlankPower rangedFlankAttack ownRangedFlankAttack attackFortified
            ownAttackFortified hpHealedIfDefeatEnemy aoeDamageOnKill extraWithdrawal ownDefenseModifier plagueApplyChances blockedPromotionCount
            adjacentEnemySapMovement combatChange splashDamage ownSplashDamage tileDamageIfNotMoved fortifiedModifier ignoreZoc ownIgnoreZoc
        """)
        add(PromotionProjectionFamily.CITY_HEALING, """
            cityAttack ownCityAttack cityAttackPlunder ownCityAttackPlunder damageReductionCityAssault ownDamageReductionCityAssault
            extraAttacks rangeChange rangeAttackIgnoreLos ownRangeAttackIgnoreLos candidateMoveAfterAttacking sameTileHealChange ownSameTileHeal
            adjacentTileHealChange ownAdjacentTileHeal enemyHealChange ownEnemyHeal neutralHealChange ownNeutralHeal ownFriendlyHeal alwaysHeal
            ownAlwaysHeal flatHealRate ownFlatHealRate healOutsideFriendly ownHealOutsideFriendly freePillageMoves ownFreePillageMoves
            healOnPillage ownHealOnPillage
        """)
        add(PromotionProjectionFamily.MOVEMENT_AIR, """
            movesChange amphib ownAmphibious river ownRiverCrossingNoPenalty visibilityChange cargoChange landAirDefenseValue
            interceptionCombatModifier interceptChanceChange airInterceptRangeChange airSweepCombatModifier evasionChange numInterceptionChange
            interceptionDefenseDamageModifier
        """)
        add(PromotionProjectionFamily.TERRAIN, "terrains features")
        add(PromotionProjectionFamily.MATCHUP, "unitCombatClasses domains")
        add(PromotionProjectionFamily.TAIL, """
            openFromPercent ownOpenFromPercent roughFromPercent ownRoughFromPercent reconChange goldenAgeValueFromKills attackFullyHealedMod
            ownAttackFullyHealedMod maxHitPointsModifier noSupply ownNoSupply friendlyLandsModifier ownFriendlyLandsModifier
            capitalDefenseModifier ownCapitalDefenseModifier friendlyLandsAttackModifier ownFriendlyLandsAttackModifier gainsXpFromSpotting
            ownGainsXpFromSpotting xpFromPillaging extraXpOnKill goodyHutYieldBonus captureDefeatedEnemyChance friendlyHealChange
            cityDefensePercent ownCityDefensePercent hillsAttackPercent ownHillsAttackPercent hillsDefensePercent ownHillsDefensePercent
            nearbyEnemyCombatMod nearbyEnemyCombatRange isConditionalPromotion minEffectiveHealth requiresLeadership
        """)
    }

    private fun family(field: String): PromotionProjectionFamily = families[field]
        ?: error("No projection family registered for $field")

    val fieldFamilies: Map<String, PromotionProjectionFamily> = buildMap {
        for (field in fields(PromotionValueVpInput::class.java)) put(field, family(field))
        for (field in terrainFields) {
            put("terrains.$field", PromotionProjectionFamily.TERRAIN)
            put("features.$field", PromotionProjectionFamily.TERRAIN)
        }
        for (field in classFields) put("unitCombatClasses.$field", PromotionProjectionFamily.MATCHUP)
        for (field in domainFields) put("domains.$field", PromotionProjectionFamily.MATCHUP)
        for (field in playerFields) put("playerUnits.$field", PromotionProjectionFamily.CONTEXT)
    }.toSortedMap()

    /** Field implementations are registered here as their mappings are verified. */
    val projectors: Map<String, PromotionFieldProjector<*>> =
        mapOf("combatPercent" to PromotionCombatPercentProjector, "terrains.movementCost" to PromotionTerrainMovementCost,
            "features.movementCost" to PromotionFeatureMovementCost) +
            PromotionContextProjector.projectors +
            PromotionCombatProjectors.projectors + PromotionCombatClassification.projectors + PromotionHealingProjectors.projectors +
            PromotionMovementProjectors.projectors + PromotionTerrainEffects.projectors + PromotionFeatureEffects.projectors + PromotionMatchupEffects.projectors +
            PromotionTailProjectors.projectors

    /** Context availability depends on the live unit, not the candidate promotion. */
    fun reportContext(unit: MapUnit): List<PromotionFieldCoverage> = fieldFamilies.mapNotNull { (field, family) ->
        if (family != PromotionProjectionFamily.CONTEXT) return@mapNotNull null
        val result = projectors[field]?.own(unit)?.let {
            when (it) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> it
            }
        } ?: PromotionContextProjector.unavailable(field)
        PromotionFieldCoverage(field, family, result)
    }

    private fun unavailable(field: String, family: PromotionProjectionFamily): PromotionProjection.Unprojectable =
        PromotionProjection.Unprojectable(when (field) {
            "healOnPillage", "ownHealOnPillage" -> "Historia has no effect for VP's full heal on pillage (CvUnit::getPillageHealAmount, V:CvUnit.cpp:10388)"
            // VP's pinned database gives each of these a value on a promotion that Historia has no effect to carry.
            "roughFromPercent", "ownRoughFromPercent" ->
                "Historia has no effect for VP's RoughFromMod (PROMOTION_WOODSMAN, 10; CvUnit::setPromotionActive, V:CvUnit.cpp:28222)"
            "reconChange" -> "Historia has no effect for VP's air recon range change (PROMOTION_AIR_RECON_RANGE_1 and 2; V:CvUnit.cpp:28171)"
            "extraXpOnKill" -> "Historia has no effect for VP's extra XP on kill (PROMOTION_EPIC, 5; CvPlayer::DoYieldsFromKill, V:CvPlayer.cpp:18412-18414)"
            "goodyHutYieldBonus" ->
                "Historia has no effect for VP's goody hut yield bonus (PROMOTION_LOST_CODEX, 25; CvPlayer::receiveGoody, V:CvPlayer.cpp:12474)"
            // L9a: combat columns with VP data (pinned DB) and no Historia effect; each is a missing effect (L9 engine work), never a guess.
            "attackFortified", "ownAttackFortified" ->
                "Historia has no effect for VP's AttackFortifiedMod (PROMOTION_VOLLEY 50, COVERING_FIRE_1 -50, COVERING_FIRE_2 -25, PROMOTION_MINENWERFER 50; " +
                    "the attacked unit is fortified, CvUnit::GetMaxAttackStrength, V:CvUnit.cpp:16765; CvUnit::GetMaxRangedCombatStrength, V:CvUnit.cpp:17455); Historia has no fortified unit filter"
            "rangedFlankAttack", "ownRangedFlankAttack" ->
                "Historia has no effect for VP's ranged flank attack (PROMOTION_ENVELOPMENT; CvUnit::GetMaxRangedCombatStrength, V:CvUnit.cpp:17208)"
            "noAdjacentUnit" ->
                "Historia has no effect for VP's NoAdjacentUnitMod (PROMOTION_INFILTRATORS, 10; CvUnit::GetGenericMeleeStrengthModifier, V:CvUnit.cpp:16361; CvUnit::GetMaxRangedCombatStrength, V:CvUnit.cpp:17109)"
            "combatChange" ->
                "Historia has no effect for VP's CombatChange of the base strength (PROMOTION_INVINCIBLE, 6; CvUnit::setPromotionActive, V:CvUnit.cpp:28025)"
            "tileDamageIfNotMoved" ->
                "Historia has no effect for VP's TileDamageIfNotMoved (PROMOTION_CROUCHING_TIGER, 15; CvUnit::GetTileDamageIfNotMoved, V:CvUnit.cpp:18431-18435; " +
                    "TacticalAIHelpers::GetSimulatedDamageFromAttackOnUnit, V:CvTacticalAI.cpp:6435)"
            "fortifiedModifier" ->
                "Historia has no effect for VP's FortifiedModifier (PROMOTION_BIG_HORSE_DANCE, 20; CvUnit::fortifyModifier, V:CvUnit.cpp:18009)"
            "changeDamageValue" ->
                "Historia has no effect for VP's ChangeDamageValue (PROMOTION_INVULNERABIILITY -2, PROMOTION_DAUNTLESS -5, PROMOTION_HARDENED -3; " +
                    "flat damage per combat, CvUnit::GetRangeCombatDamage, V:CvUnit.cpp:17792, CvUnit::GetAirStrikeDefenseDamage, 17868); `[N]% damage taken` is a different column"
            "influenceFromCombatXpTimes100" ->
                "Historia has no effect for VP's InfluenceFromCombatXpTimes100 (PROMOTION_KOWTOW, 100; CvUnit::changeExperienceTimes100, V:CvUnit.cpp:21996-22029)"
            "combatPerAlliance" ->
                "Historia has no effect for VP's CombatModPerCSAlliance (PROMOTION_PHILHELLENISM, 5; V:CvUnit.cpp:16321-16323, 17172-17174)"
            "rangedDefenseMod" ->
                "VP's RangedDefenseMod applies when the attack is a ranged attack (CvUnit::GetMaxDefenseStrength, V:CvUnit.cpp:16829-16830) and when " +
                    "a unit defends in GetMaxRangedCombatStrength (V:CvUnit.cpp:17603); Historia has only `vs [Ranged] units <when defending>`, " +
                    "which tests the opponent's unit type, not the kind of attack"
            "minEffectiveHealth", "requiresLeadership", "isConditionalPromotion" ->
                "Historia has no conditional promotion: VP's minimum effective health (PROMOTION_INVINCIBLE, PROMOTION_AGINCOURT, 100) " +
                    "and leadership requirement (PROMOTION_LEGATUS_LEGIONIS, PROMOTION_PRAEFECTUS_CASTRORUM) deactivate the promotion " +
                    "(CvUnit::arePromotionConditionsFulfilled, V:CvUnit.cpp:27795-27817)"
            else -> "No verified $family projector for $field"
        })

    /** Partial scorer-shaped values; nested records remain unavailable as complete records. */
    fun project(unit: MapUnit, promotion: Promotion): Map<String, PromotionProjection<*>> =
        fieldFamilies.mapValues { (field, family) ->
            projectors[field]?.candidate(unit, promotion)
                ?: if (family == PromotionProjectionFamily.CONTEXT) PromotionContextProjector.unavailable(field)
                else unavailable(field, family)
        }

    /** Each uncovered field is explicit; no synthetic input default is treated as a projection. */
    fun report(ruleset: Ruleset): List<PromotionObjectCoverage> = ruleset.unitPromotions.values.map { promotion ->
        val fields = fieldFamilies.map { (field, family) ->
            val result = projectors[field]?.candidateCoverage(promotion)
                ?: unavailable(field, family)
            PromotionFieldCoverage(field, family, result)
        }
        PromotionObjectCoverage(PromotionSourceIdentity(promotion.name), fields)
    }
}

/** The generic strength subtotal: conditional strength is summed by the field that reads its condition (see [PromotionStrengthClassifier]). */
object PromotionCombatPercentProjector : PromotionFieldProjector<Int> {
    override fun candidate(unit: MapUnit, promotion: Promotion): PromotionProjection<Int> =
        total(PromotionEffectProvenance.candidate(promotion))

    override fun own(unit: MapUnit): PromotionProjection<Int> = total(PromotionEffectProvenance.own(unit))

    override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
        when (val result = total(PromotionEffectProvenance.candidate(promotion))) {
            is PromotionProjection.Value -> PromotionProjection.Value(Unit)
            is PromotionProjection.Unprojectable -> result
        }

    fun total(effects: List<PromotionEffect>): PromotionProjection<Int> =
        PromotionStrengthClassifier.total(effects, "combatPercent")
}
