package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.ai.PromotionAiDef
import com.unciv.models.ruleset.ai.PromotionTerrainAiDef
import com.unciv.models.ruleset.unit.Promotion

/**
 *  The terms of CvUnit::AI_promotionValue (Release-5.4.8, V:CvUnit.cpp:32133-33635) that [PromotionAi]'s own hand-written terms do not read, for the effects a live
 *  promotion carries, scored by [PromotionValueVp.partialValue] (the port of the whole function) from what [PromotionProjectionCoverage.projectors] read of the
 *  promotion and the unit: flank attack (V:CvUnit.cpp:32503-32515), strength, ranged and defense modifiers (32180-32275), open ground, wounded targets, the
 *  withdrawal chance, kill healing, city attack and assault damage, extra attacks, range, the heal rates, moves, sight, cargo, interception, the tail's
 *  supply, friendly land, capital defense and nearby-enemy terms, and the per-terrain, per-feature, per-class and per-domain records.
 *
 *  Four rules keep it from counting an effect twice:
 *  - a column is left out where the promotion's `promotionAi` row ([def]) describes the same column (non-zero): the row is the Brave New World formula for it;
 *    for the terrain, feature, class and domain records the row's entry for that very terrain, feature, class or domain stands for that entry;
 *  - the columns [PromotionAi.vpUniqueValue] scores by hand (hit points, strength above and below half health, fully healed, rough-from, extra flank power,
 *    air defense, evasion, pillage XP, scouting XP, plagues, splash and AOE damage on kill) are not read here, and neither are the movement flags of the terrain and feature
 *    records, which its terrain-movement block scores;
 *  - an effect the projector cannot classify (it answers [PromotionProjection.Unprojectable]) or that Historia does not carry (the projector's switch is off) is zero, as
 *    the unit would not get it either;
 *  - `instantHeal` stays with the row, the original's final conditional modifier has no carrier in the ruleset.
 */
internal object PromotionAiVpTerms {

    /** The sum of the terms for [promotion] that [unit] would take, as the original's double accumulator; the caller truncates once. */
    fun value(unit: MapUnit, promotion: Promotion, def: PromotionAiDef?): Double {
        if (promotion.uniqueObjects.isEmpty()) return 0.0
        return PromotionValueVp.partialValue(input(Fields(unit, promotion), def))
    }

    private class Fields(val unit: MapUnit, val promotion: Promotion) {
        fun raw(field: String): Any? =
            (PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, promotion) as? PromotionProjection.Value<*>)?.value

        /** [row] is the same column of the promotion's row: when it describes the column, the candidate's side is left to the row */
        fun int(field: String, default: Int = 0, row: Int = 0): Int = if (row != 0) 0 else raw(field) as? Int ?: default
        fun flag(field: String, row: Boolean = false): Boolean = !row && raw(field) as? Boolean ?: false
        fun context(field: String, default: Int) = raw(field) as? Int ?: default
        fun context(field: String) = raw(field) as? Boolean ?: false

        @Suppress("UNCHECKED_CAST")
        fun <T> list(field: String): List<T> = raw(field) as? List<T> ?: emptyList()
    }

    private fun input(f: Fields, def: PromotionAiDef?): PromotionValueVpInput {
        val row = def ?: PromotionAiDef()
        return PromotionValueVpInput(
            offense = f.context("offense", 1), defense = f.context("defense", 1), cityDefense = f.context("cityDefense", 1),
            ranged = f.context("ranged", 1), mobile = f.context("mobile", 1), recon = f.context("recon", 1),
            naval = f.context("naval", 1), navalRecon = f.context("navalRecon", 1), air = f.context("air", 1), antiAir = f.context("antiAir", 1),
            damage = f.context("damage", 0), maxHitPoints = f.context("maxHitPoints", 100),
            canAttackRanged = f.context("canAttackRanged"), baseMoves = f.context("baseMoves", 0), range = f.context("range", 0),
            mounted = f.context("mounted"), plotOwnerAtWar = f.context("plotOwnerAtWar"),
            numAttacks = f.context("numAttacks", 1), canMoveAfterAttacking = f.context("canMoveAfterAttacking"),
            gainsXpFromScouting = f.context("gainsXpFromScouting"), ignoreTerrainCost = f.context("ignoreTerrainCost"),
            seaDomain = f.context("seaDomain"), airDomain = f.context("airDomain"),
            canAirPatrol = f.context("canAirPatrol"), canAirSweep = f.context("canAirSweep"), airInterceptRange = f.context("airInterceptRange", 0),
            ownInterceptChance = f.context("ownInterceptChance", 0), ownInterceptionCombatModifier = f.context("ownInterceptionCombatModifier", 0),
            ownNumInterceptions = f.context("ownNumInterceptions", 0), ownExtraAirInterceptRange = f.context("ownExtraAirInterceptRange", 0),
            ownAirSweepCombatModifier = f.context("ownAirSweepCombatModifier", 0),

            combatPercent = f.int("combatPercent"),
            attackMod = f.int("attackMod"), ownAttackModifier = f.int("ownAttackModifier"),
            rangedAttackModifier = f.int("rangedAttackModifier"),
            defenseMod = f.int("defenseMod", row = row.defenseMod), ownDefenseModifier = f.int("ownDefenseModifier"),
            damageTakenMod = f.int("damageTakenMod"),
            rangedDefenseMod = f.int("rangedDefenseMod", row = row.rangedDefenseMod),
            openAttack = f.int("openAttack", row = row.openAttack), ownOpenAttack = f.int("ownOpenAttack"),
            openRangedAttack = f.int("openRangedAttack", row = row.openRangedAttackMod), ownOpenRangedAttack = f.int("ownOpenRangedAttack"),
            openDefense = f.int("openDefense", row = row.openDefense), ownOpenDefense = f.int("ownOpenDefense"),
            roughAttack = f.int("roughAttack", row = row.roughAttack), ownRoughAttack = f.int("ownRoughAttack"),
            roughRangedAttack = f.int("roughRangedAttack", row = row.roughRangedAttackMod), ownRoughRangedAttack = f.int("ownRoughRangedAttack"),
            roughDefense = f.int("roughDefense", row = row.roughDefense), ownRoughDefense = f.int("ownRoughDefense"),
            outsideFriendlyLands = f.int("outsideFriendlyLands"), ownOutsideFriendlyLands = f.int("ownOutsideFriendlyLands"),
            attackWounded = f.int("attackWounded", row = row.attackWoundedMod), ownAttackWounded = f.int("ownAttackWounded"),
            flankAttack = f.int("flankAttack", row = row.flankAttackModifier), ownFlankAttack = f.int("ownFlankAttack"),
            attackFortified = f.int("attackFortified", row = row.attackFortifiedMod), ownAttackFortified = f.int("ownAttackFortified"),
            hpHealedIfDefeatEnemy = f.int("hpHealedIfDefeatEnemy"), ownAttackBelowHealth = f.int("ownAttackBelowHealth"),
            extraWithdrawal = f.int("extraWithdrawal"),

            cityAttack = f.int("cityAttack", row = row.cityAttack), ownCityAttack = f.int("ownCityAttack"),
            cityAttackPlunder = f.int("cityAttackPlunder"), ownCityAttackPlunder = f.int("ownCityAttackPlunder"),
            damageReductionCityAssault = f.int("damageReductionCityAssault"), ownDamageReductionCityAssault = f.int("ownDamageReductionCityAssault"),
            extraAttacks = f.int("extraAttacks", row = row.extraAttacks),
            rangeChange = f.int("rangeChange", row = row.rangeChange),
            rangeAttackIgnoreLos = f.flag("rangeAttackIgnoreLos", row = row.rangeAttackIgnoreLOS), ownRangeAttackIgnoreLos = f.context("ownRangeAttackIgnoreLos"),
            candidateMoveAfterAttacking = f.flag("candidateMoveAfterAttacking", row = row.canMoveAfterAttacking),

            sameTileHealChange = f.int("sameTileHealChange"), ownSameTileHeal = f.int("ownSameTileHeal"),
            adjacentTileHealChange = f.int("adjacentTileHealChange", row = row.adjacentTileHealChange), ownAdjacentTileHeal = f.int("ownAdjacentTileHeal"),
            enemyHealChange = f.int("enemyHealChange", row = row.enemyHealChange), ownEnemyHeal = f.int("ownEnemyHeal"),
            neutralHealChange = f.int("neutralHealChange", row = row.neutralHealChange), ownNeutralHeal = f.int("ownNeutralHeal"),
            friendlyHealChange = f.int("friendlyHealChange", row = row.friendlyHealChange), ownFriendlyHeal = f.int("ownFriendlyHeal"),
            alwaysHeal = f.flag("alwaysHeal", row = row.alwaysHeal), ownAlwaysHeal = f.context("ownAlwaysHeal"),
            flatHealRate = f.int("flatHealRate"), ownFlatHealRate = f.int("ownFlatHealRate"),
            healOutsideFriendly = f.flag("healOutsideFriendly", row = row.healOutsideFriendly), ownHealOutsideFriendly = f.context("ownHealOutsideFriendly"),
            freePillageMoves = f.flag("freePillageMoves"), ownFreePillageMoves = f.context("ownFreePillageMoves"),
            healOnPillage = f.flag("healOnPillage"), ownHealOnPillage = f.context("ownHealOnPillage"),

            movesChange = f.int("movesChange", row = row.movesChange),
            amphib = f.flag("amphib", row = row.amphib), ownAmphibious = f.context("ownAmphibious"),
            river = f.flag("river", row = row.river), ownRiverCrossingNoPenalty = f.context("ownRiverCrossingNoPenalty"),
            visibilityChange = f.int("visibilityChange", row = row.visibilityChange),
            cargoChange = f.int("cargoChange"),
            interceptionCombatModifier = f.int("interceptionCombatModifier", row = row.interceptionCombatModifier),
            interceptChanceChange = f.int("interceptChanceChange"),
            airSweepCombatModifier = f.int("airSweepCombatModifier", row = row.airSweepCombatModifier),
            numInterceptionChange = f.int("numInterceptionChange", row = row.numInterceptionChange),
            interceptionDefenseDamageModifier = f.int("interceptionDefenseDamageModifier", row = row.interceptionDefenseDamageModifier),

            noSupply = f.flag("noSupply"), ownNoSupply = f.context("ownNoSupply"),
            friendlyLandsModifier = f.int("friendlyLandsModifier"), ownFriendlyLandsModifier = f.int("ownFriendlyLandsModifier"),
            capitalDefenseModifier = f.int("capitalDefenseModifier"), ownCapitalDefenseModifier = f.int("ownCapitalDefenseModifier"),
            nearbyEnemyCombatMod = f.int("nearbyEnemyCombatMod"), nearbyEnemyCombatRange = f.int("nearbyEnemyCombatRange"),

            terrains = terrains(f.list("terrains"), PromotionTerrainCrosswalk.slots.map { it.vpType }, row.terrains),
            features = terrains(f.list("features"), PromotionFeatureCrosswalk.slots.map { it.vpType }, row.features),
            unitCombatClasses = classes(f.list("unitCombatClasses"), row),
            domains = domains(f.list("domains"), row),
        )
    }

    /**
     *  The records of the terrains or features, in the original's database order: the entry [PromotionAi.vpUniqueValue] and the row already score are cleared (the movement
     *  flags that block scores, the row's strength columns and double movement for the very same terrain or feature).
     */
    private fun terrains(
        entries: List<PromotionValueVpTerrainEntry?>,
        types: List<String>,
        rows: Map<String, PromotionTerrainAiDef>,
    ): List<PromotionValueVpTerrainEntry?> = entries.mapIndexed { index, entry ->
        if (entry == null) return@mapIndexed null
        val covered = rows[types.getOrNull(index)]
        entry.copy(
            ignoreIn = false, halfMove = false, extraMove = false,
            attack = if (covered != null && covered.attack != 0) 0 else entry.attack,
            modifierAttack = if (covered != null && covered.attack != 0) 0 else entry.modifierAttack,
            defense = if (covered != null && covered.defense != 0) 0 else entry.defense,
            modifierDefense = if (covered != null && covered.defense != 0) 0 else entry.modifierDefense,
            doubleMove = entry.doubleMove && covered?.doubleMove != true,
        )
    }

    private fun classes(entries: List<PromotionValueVpClassEntry?>, row: PromotionAiDef): List<PromotionValueVpClassEntry?> =
        entries.mapIndexed { index, entry ->
            if (entry != null && (row.unitCombatModifiers[PromotionMatchupCrosswalk.classes.getOrNull(index)?.vpType] ?: 0) != 0) PromotionValueVpClassEntry() else entry
        }

    private val domainTypes = mapOf(
        PromotionValueVpDomain.SEA to "DOMAIN_SEA", PromotionValueVpDomain.AIR to "DOMAIN_AIR", PromotionValueVpDomain.LAND to "DOMAIN_LAND",
    )

    private fun domains(entries: List<PromotionValueVpDomainEntry>, row: PromotionAiDef): List<PromotionValueVpDomainEntry> =
        entries.map { entry ->
            if ((row.domainModifiers[domainTypes[entry.domain]] ?: 0) != 0) PromotionValueVpDomainEntry(entry.domain) else entry
        }
}
