package com.unciv.logic.battle

import com.unciv.logic.automation.P6Counters

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.VpPlague
import com.unciv.logic.map.tile.Tile
import com.unciv.models.Counter
import com.unciv.models.ruleset.GlobalUniques
import com.unciv.models.ruleset.unique.Conditionals
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueTarget
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.translations.TranslationCache
import com.unciv.models.translations.tr
import com.unciv.ui.components.extensions.toPercent
import yairm210.purity.annotations.Cache
import yairm210.purity.annotations.LocalState
import yairm210.purity.annotations.Pure
import yairm210.purity.annotations.Readonly
import yairm210.purity.annotations.ReturnsNewInstance
import java.util.Collections
import java.util.WeakHashMap
import kotlin.collections.set
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

object BattleDamage {

    /**
     *  The text of the modifiers of the same unique is the same in one language, and every strength modifier of every battle estimate
     *  (the AI makes thousands a turn) asks for it: it is translated once per unique and language.
     */
    @Cache
    private val modifierStrings: MutableMap<Unique, String> = Collections.synchronizedMap(WeakHashMap())
    @Volatile
    private var modifierStringsLanguage = ""

    @Readonly @Suppress("purity") // fills the cache
    private fun getModifierStringFromUnique(unique: Unique): String {
        val language = TranslationCache.language
        if (language != modifierStringsLanguage) {
            modifierStrings.clear()
            modifierStringsLanguage = language
        }
        return modifierStrings.getOrPut(unique) { modifierStringOf(unique) }
    }

    @Readonly
    private fun modifierStringOf(unique: Unique): String {
        val source = when (unique.sourceObjectType) {
            UniqueTarget.Unit -> "Unit ability"
            UniqueTarget.Nation -> "National ability"
            UniqueTarget.Global -> GlobalUniques.getUniqueSourceDescription(unique)
            else -> "[${unique.sourceObjectName}] ([${unique.getSourceNameForUser()}])"
        }.tr()
        if (unique.modifiers.isEmpty()) return source

        val conditionalsText = unique.modifiers.joinToString { it.text.tr() }
        return "$source - $conditionalsText"
    }

    /**
     *  CvUnit::GetStrategicResourceCombatPenalty: for each resource the unit needs that the civilization has used more of than it has
     *  (available below 0), floor(missing / used x STRATEGIC_RESOURCE_EXHAUSTED_PENALTY) percent, summed and at most -50. None for barbarians.
     */
    @Readonly
    private fun getMissingResourcePenalty(combatant: MapUnitCombatant, civInfo: Civilization): Int {
        if (civInfo.isBarbarian) return 0
        if (civInfo.gameInfo.ruleset.modOptions.constants.resourceShortageLikeVp) return 0 // "Units cannot heal anymore, but strength is unaffected": ResourceShortage.cannotHeal
        val supply = civInfo.detailedCivResources // per origin: what is supplied (positive), what units and buildings use (negative)
        val civResources = civInfo.getCivResourcesByName()
        var penalty = 0
        for (resource in combatant.unit.getResourceRequirementsPerTurn().keys) {
            if (civResources[resource]!! >= 0) continue
            val total = supply.filter { it.resource.name == resource && it.amount > 0 }.sumOf { it.amount }
            val used = supply.filter { it.resource.name == resource && it.amount < 0 }.sumOf { -it.amount }
            val missing = used - total
            if (used <= 0 || missing <= 0) continue
            penalty += floor(missing.toDouble() / used * BattleConstants.MISSING_RESOURCES_MALUS).toInt()
        }
        return max(penalty, BattleConstants.MISSING_RESOURCES_MALUS)
    }

    @Readonly @ReturnsNewInstance
    private fun getGeneralModifiers(combatant: ICombatant, enemy: ICombatant, combatAction: CombatAction, tileToAttackFrom: Tile,
                                    adjacencyBonuses: Boolean = true): Counter<String> {
        val modifiers = Counter<String>()

        val conditionalState = getGameContext(combatAction, combatant, enemy)
        val civInfo = combatant.getCivInfo()

        if (combatant is MapUnitCombatant) {

            val unitUniqueModifiers = getUnitUniqueModifiers(combatant, enemy, conditionalState, tileToAttackFrom)
            modifiers.add(unitUniqueModifiers)
            if (civInfo.gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp)
                modifiers.add(getVpPromotionStrengthModifiers(combatant, conditionalState, tileToAttackFrom, adjacencyBonuses))

            val missingResourcePenalty = getMissingResourcePenalty(combatant, civInfo)
            if (missingResourcePenalty != 0) modifiers["Missing resource"] = missingResourcePenalty

            val (greatGeneralName, greatGeneralBonus) = GreatGeneralImplementation.getGreatGeneralBonus(combatant, enemy, combatAction)
            if (greatGeneralBonus != 0)
                modifiers[greatGeneralName] = greatGeneralBonus

            // CvUnit::GetMaxAttackStrength, GetMaxDefenseStrength: with Vox Populi's needs the units of an unhappy empire fight worse (CvPlayer::GetUnhappinessCombatStrengthPenalty)
            if (civInfo.gameInfo.ruleset.modOptions.constants.cityNeedsLikeVp) {
                val unhappinessPenalty = civInfo.stats.needs.combatPenalty
                if (unhappinessPenalty != 0) modifiers["Unhappiness"] = unhappinessPenalty
            }

            // CvUnit::GetGenericMeleeStrengthModifier, GetMaxRangedCombatStrength: the religious combat bonuses of the state religion, on the defender's tile
            if (enemy is MapUnitCombatant && civInfo.gameInfo.ruleset.modOptions.constants.religiousCombatLikeVp) {
                val battleTile = if (combatAction == CombatAction.Attack) enemy.getTile() else combatant.getTile()
                val religious = ReligiousCombat.getStrengthModifier(combatant.unit, enemy.getCivInfo(), battleTile, conditionalState)
                if (religious != 0) modifiers["State religion"] = religious
            }

        } else if (combatant is CityCombatant) {
            combatant.city.forEachMatchingUnique(UniqueType.StrengthForCities, conditionalState) { unique ->
                modifiers.add(getModifierStringFromUnique(unique), unique.params[0].toInt())
            }
        }

        if (enemy.getCivInfo().isBarbarian) {
            modifiers["Difficulty"] =
                (civInfo.gameInfo.getDifficulty().barbarianBonus * 100).toInt()
        }

        return modifiers
    }

    @Readonly
    private fun getGameContext(
        combatAction: CombatAction,
        combatant: ICombatant,
        enemy: ICombatant,
    ): GameContext {
        val attackedTile =
            if (combatAction == CombatAction.Attack) enemy.getTile()
            else combatant.getTile()

        val conditionalState = GameContext(
            combatant.getCivInfo(),
            city = (combatant as? CityCombatant)?.city,
            ourCombatant = combatant,
            theirCombatant = enemy,
            attackedTile = attackedTile,
            combatAction = combatAction
        )
        return conditionalState
    }

    /** CvPlot::seeThroughLevel and CvPlot::updateImpassable (V:CvPlot.cpp:1586-1613, 14756-14765).
     * Null means this ruleset's terrain cannot be represented as a single known VP terrain and feature. */
    @Readonly
    private fun vpRoughGround(tile: Tile): Boolean? {
        val base = tile.getBaseTerrain()
        var level = base.vpSeeThrough?.value ?: return null
        var featurePresent = false
        for (terrain in tile.allTerrains) {
            if (terrain === base || terrain.isHill) continue
            if (featurePresent) return null
            level += terrain.vpSeeThrough?.value ?: return null
            featurePresent = true
        }
        level += when {
            base.isMountain && !featurePresent -> 3
            tile.isHill() -> 1
            tile.isWater -> 1
            else -> 0
        }
        if (!tile.isWater) level++
        return level > 2
    }

    @Readonly
    private fun getUnitUniqueModifiers(combatant: MapUnitCombatant, enemy: ICombatant, conditionalState: GameContext,
                                       tileToAttackFrom: Tile): Counter<String> {
        val civInfo = combatant.getCivInfo()
        val modifiers = Counter<String>()

        val constants = civInfo.gameInfo.ruleset.modOptions.constants
        val groundVp = constants.promotionTerrainCombatLikeVp
        val landsVp = constants.promotionTerritoryCombatLikeVp
        val roughFromVp = constants.promotionRoughFromLikeVp
        fun overridden(unique: Unique): Boolean {
            if (unique.modifiers.any { it.type == UniqueType.ConditionalFromRoughGround }) return roughFromVp
            // Some VP free-promotion columns are represented as innate unit abilities (e.g. Cataphract and Foreign Legion).
            if (unique.sourceObjectType != UniqueTarget.Promotion && unique.sourceObjectType != UniqueTarget.Unit || unique.modifiers.size !in 1..2) return false
            val fighting = unique.modifiers.singleOrNull { it.type == UniqueType.ConditionalFightingInTiles } ?: return false
            if (unique.modifiers.any { it !== fighting && it.type != UniqueType.ConditionalAttacking &&
                    it.type != UniqueType.ConditionalDefending && it.type != UniqueType.ConditionalMeleeAttack })
                return false
            return when (fighting.params.singleOrNull()) {
                "Open terrain", "Rough terrain" -> groundVp
                "Friendly Land", "Foreign Land" -> landsVp
                else -> false
            }
        }
        fun addStrength(unique: Unique) {
            // VP's AttackWoundedMod is attack-only: CvUnit::GetMaxAttackStrength (V:CvUnit.cpp:16764-16771) and
            // CvUnit::GetMaxRangedCombatStrength (V:CvUnit.cpp:17455-17461). CityAttack is also attack-only
            // in CvUnit::GetMaxAttackStrength (V:CvUnit.cpp:16643-16649) and CvUnit::GetMaxRangedCombatStrength (V:CvUnit.cpp:17547-17556).
            val condition = unique.modifiers.singleOrNull()
            val attackOnlyPromotion = unique.sourceObjectType == UniqueTarget.Promotion &&
                (condition?.type == UniqueType.ConditionalVsCity ||
                    condition?.type == UniqueType.ConditionalVsUnits && condition.params.singleOrNull() == "Wounded")
            if (!(civInfo.gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp &&
                    conditionalState.combatAction == CombatAction.Defend && attackOnlyPromotion))
                modifiers.add(getModifierStringFromUnique(unique), unique.params[0].toInt())
        }
        combatant.unit.forEachMatchingUnique(UniqueType.Strength, conditionalState, checkCivInfoUniques = true) { unique ->
            if (!overridden(unique)) addStrength(unique)
        }
        if (groundVp || landsVp || roughFromVp) combatant.unit.forEachMatchingUnique(
            UniqueType.Strength, GameContext.IgnoreConditionals, checkCivInfoUniques = true
        ) { unique ->
            if (!overridden(unique)) return@forEachMatchingUnique
            val attackOnly = unique.modifiers.any { it.type == UniqueType.ConditionalAttacking }
            for (condition in unique.modifiers) {
                val filter = condition.params.singleOrNull()
                val matches = when {
                    condition.type == UniqueType.ConditionalFromRoughGround -> {
                        // V:CvUnit.cpp:16403-16405 (melee battle plot) and V:CvUnit.cpp:17526-17528 (a ranged unit's own plot).
                        val plot = if (combatant.isRanged() && conditionalState.combatAction == CombatAction.Attack) tileToAttackFrom
                            else conditionalState.attackedTile!!
                        vpRoughGround(plot) == true
                    }
                    condition.type == UniqueType.ConditionalFightingInTiles && (filter == "Open terrain" || filter == "Rough terrain") -> {
                        if (conditionalState.combatAction == CombatAction.Attack && enemy.isCity()) false
                        else vpRoughGround(conditionalState.attackedTile!!)?.let { it == (filter == "Rough terrain") }
                            ?: Conditionals.conditionalApplies(unique, condition, conditionalState)
                    }
                    condition.type == UniqueType.ConditionalFightingInTiles && (filter == "Friendly Land" || filter == "Foreign Land") -> {
                        // Melee general bonuses use the battle plot; ranged and friendly attack-only bonuses use the source plot.
                        // CvUnit::GetGenericMeleeStrengthModifier, GetMaxAttackStrength, GetMaxRangedCombatStrength:
                        // V:CvUnit.cpp:16414-16417, 16729-16730, 17287-17292, 17311-17314.
                        val source = combatant.isRanged() || filter == "Friendly Land" && attackOnly
                        val plot = if (source && conditionalState.combatAction == CombatAction.Attack) tileToAttackFrom
                            else conditionalState.attackedTile!!
                        ReligiousCombat.isFriendlyTerritory(plot, civInfo) == (filter == "Friendly Land")
                    }
                    else -> Conditionals.conditionalApplies(unique, condition, conditionalState)
                }
                if (!matches) return@forEachMatchingUnique
            }
            addStrength(unique)
        }

        // e.g., Mehal Sefari https://civilization.fandom.com/wiki/Mehal_Sefari_(Civ5)
        for (unique in combatant.getMatchingUniques(
            UniqueType.StrengthNearCapital, conditionalState, true
        )) {
            if (civInfo.cities.isEmpty() || civInfo.getCapital() == null) break
            val distance =
                combatant.getTile().aerialDistanceTo(civInfo.getCapital()!!.getCenterTile())
            // https://steamcommunity.com/sharedfiles/filedetails/?id=326411722#464287
            val effect = unique.params[0].toInt() - 3 * distance
            if (effect > 0)
                modifiers.add(getModifierStringFromUnique(unique), effect)
        }

        //https://www.carlsguides.com/strategy/civilization5/war/combatbonuses.php
        var adjacentUnits = combatant.getTile().neighbors.flatMap { it.getUnits() }
        if (enemy.getTile() !in combatant.getTile().neighbors && tileToAttackFrom in combatant.getTile().neighbors
            && enemy is MapUnitCombatant
        )
            adjacentUnits += sequenceOf(enemy.unit)

        // e.g., Maori Warrior - https://civilization.fandom.com/wiki/Maori_Warrior_(Civ5)
        val strengthMalus = adjacentUnits.filter { it.civ.isAtWarWith(combatant.getCivInfo()) }
            .flatMap { it.getMatchingUniques(UniqueType.StrengthForAdjacentEnemies) }
            .filter { combatant.matchesFilter(it.params[1]) && combatant.getTile().matchesFilter(it.params[2]) }
            .maxByOrNull { it.params[0] }
        if (strengthMalus != null) {
            modifiers.add("Adjacent enemy units", strengthMalus.params[0].toInt())
        }
        if (civInfo.gameInfo.ruleset.modOptions.constants.enemyCombatAurasLikeVp &&
            (combatant.unit.type.isLandUnit() || combatant.unit.type.isWaterUnit())) {
            val position = if (conditionalState.combatAction == CombatAction.Attack) tileToAttackFrom else combatant.getTile()
            var worst = 0
            for (tile in position.getTilesInDistance(8)) for (source in tile.getUnits()) {
                if (!source.civ.isAtWarWith(civInfo) || source.isEmbarked() ||
                    source.type.getMovementType() != combatant.unit.type.getMovementType()) continue
                var amount = 0
                var range = 0
                for (unique in source.getMatchingUniques(UniqueType.EnemyStrengthAura, checkCivInfoUniques = true)) {
                    if (!combatant.matchesFilter(unique.params[1])) continue
                    amount += unique.params[0].toInt()
                    range += unique.params[2].toInt()
                }
                if (position.aerialDistanceTo(tile) <= range) worst = minOf(worst, amount)
            }
            if (worst != 0) modifiers.add("Nearby enemy units", worst)
        }
        return modifiers
    }

    /**
     *  The strength columns of VP's promotions that apply to attack and defence alike (the ModConstants switch `promotionStrengthColumnsLikeVp`):
     *  CombatModPerCSAlliance, per allied City-State up to BALANCE_MAX_CS_ALLY_STRENGTH, only when positive and none for a City-State's own units, which have no allies (V:CvUnit.cpp:16321-16323, 17172-17174), and
     *  NoAdjacentUnitMod, while no military unit of the civilization is next to the tile the unit fights from (V:CvUnit.cpp:16358-16362, 17106-17110: the tile it attacks from,
     *  or its own when it defends). VP leaves out the second one when the strength is asked without unit adjacency (bIgnoreUnitAdjacency, bQuickAndDirty) - [adjacencyBonuses] false.
     *  CapitalDefenseFalloff and CapitalDefenseLimit, from the distance of the battle to the capital.
     */
    @Readonly @ReturnsNewInstance
    private fun getVpPromotionStrengthModifiers(combatant: MapUnitCombatant, conditionalState: GameContext, tileToAttackFrom: Tile,
                                                adjacencyBonuses: Boolean): Counter<String> {
        val modifiers = Counter<String>()
        val unit = combatant.unit
        val civInfo = combatant.getCivInfo()

        val perAlly = VpPromotionColumns.combatPerAlliance(unit)
        if (perAlly > 0) {
            val allies = minOf(VpPromotionColumns.cityStateAllies(civInfo), civInfo.gameInfo.ruleset.modOptions.constants.cityStateAllyStrengthCap)
            if (allies > 0) modifiers["City-State allies"] = perAlly * allies
        }

        val noAdjacent = VpPromotionColumns.noAdjacentUnit(unit)
        if (noAdjacent != 0 && adjacencyBonuses) {
            val position = if (conditionalState.combatAction == CombatAction.Attack) tileToAttackFrom else combatant.getTile()
            if (!VpPromotionColumns.friendlyMilitaryUnitAdjacent(civInfo, position)) modifiers["No adjacent friendly unit"] = noAdjacent
        }

        // CvUnit::GetGenericMeleeStrengthModifier (the attacked tile of a melee attack, the defended tile) and GetMaxRangedCombatStrength (the unit's own tile)
        val meleeAttack = conditionalState.combatAction == CombatAction.Attack && !combatant.isRanged()
        val battleTile = if (meleeAttack) conditionalState.attackedTile!! else combatant.getTile()
        val nearCapital = VpPromotionColumns.capitalDistanceModifier(unit, battleTile)
        if (nearCapital != 0) modifiers["Distance from the capital"] = nearCapital
        return modifiers
    }

    /** CvUnit::IsNearSapper: a friendly unit of the same domain with the Sapper ability, adjacent to the attacked city and within its radius of the attacker
     *  (but not on the attacker's tile), gives the attacker a bonus against that city. The best one counts. */
    @Readonly
    private fun getSapperBonus(attacker: MapUnitCombatant, city: CityCombatant): Int {
        val unit = attacker.unit
        val attackerTile = unit.getTile()
        val cityTile = city.getTile()
        var best = 0
        for (sapper in unit.civ.units.getCivUnits()) {
            if (!sapper.cache.hasSappingBonusUnique) continue
            val sapperTile = sapper.getTile()
            if (sapperTile == attackerTile || cityTile !in sapperTile.neighbors) continue
            if (sapper.baseUnit.isLandUnit != unit.baseUnit.isLandUnit || sapper.baseUnit.isWaterUnit != unit.baseUnit.isWaterUnit) continue
            val distance = sapperTile.aerialDistanceTo(attackerTile)
            for (unique in sapper.getMatchingUniques(UniqueType.SappingBonusInRadius,
                    GameContext(unit.civ, ourCombatant = attacker, theirCombatant = city, combatAction = CombatAction.Attack))) {
                if (distance <= unique.params[2].toInt() && unit.matchesFilter(unique.params[1], state = sapper.cache.state))
                    best = max(best, unique.params[0].toInt())
            }
        }
        return best
    }

    /** @param ignoreFlanking leave out the flanking bonus (CvUnit::GetMaxAttackStrength's bIgnoreUnitAdjacency): the tactical simulation adds the flanking of the units it has not moved yet itself */
    @Readonly
    fun getAttackModifiers(
        attacker: ICombatant,
        defender: ICombatant, tileToAttackFrom: Tile,
        ignoreFlanking: Boolean = false,
        quickAndDirty: Boolean = false,
    ): Counter<String> {
        val modifiers = getGeneralModifiers(attacker, defender, CombatAction.Attack, tileToAttackFrom, adjacencyBonuses = !(ignoreFlanking || quickAndDirty))

        if (attacker is MapUnitCombatant) {
            val strengthColumns = attacker.getCivInfo().gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp
            // CvUnit::GetMaxAttackStrength, GetMaxRangedCombatStrength: AttackFortifiedMod against a fortified unit (V:CvUnit.cpp:16763-16765, 17453-17455)
            if (strengthColumns && defender is MapUnitCombatant && defender.isVpFortified()) {
                val fortified = VpPromotionColumns.attackFortified(attacker.unit)
                if (fortified != 0) modifiers["Attacking fortified unit"] = fortified
            }

            val terrainAttackModifiers = getTerrainAttackModifiers(attacker, defender, tileToAttackFrom)
            modifiers.add(terrainAttackModifiers)

            // Air unit attacking with Air Sweep
            if (attacker.unit.isPreparingAirSweep())
                modifiers.add(getAirSweepAttackModifiers(attacker))

            if (defender is CityCombatant) {
                val constants = attacker.getCivInfo().gameInfo.ruleset.modOptions.constants
                if (constants.cityCombatLikeVp && constants.cityBlockadeStrengthLikeVp &&
                    (!quickAndDirty || attacker.isRanged()) && defender.city.isVpBlockaded()) {
                    val bonus = constants.cityCombat.blockadedCityAttackModifier.coerceAtLeast(0)
                    if (P6Counters.enabled) {
                        P6Counters.hit(P6Counters.BLOCKADE_EVALUATIONS)
                        if (bonus > 0) {
                            P6Counters.hit(P6Counters.BLOCKADE_POSITIVE)
                            P6Counters.add(P6Counters.BLOCKADE_BONUS_SUM, bonus.toLong())
                        }
                    }
                    if (bonus > 0) modifiers["Blockaded city"] = bonus
                }
                val sapperBonus = getSapperBonus(attacker, defender)
                if (sapperBonus != 0) modifiers["Sapper"] = sapperBonus
            }

            // CvUnit::GetMaxRangedCombatStrength: a ranged attack with RangedFlankAttack gets the flanking bonus too (V:CvUnit.cpp:17208)
            val rangedFlank = strengthColumns && !quickAndDirty && attacker.isRanged() && VpPromotionColumns.rangedFlankAttack(attacker.unit)
            if ((attacker.isMelee() || rangedFlank) && defender is MapUnitCombatant && !ignoreFlanking) {
                val flanking = getFlankingBonus(attacker, defender, CombatAction.Attack, unitTile = tileToAttackFrom)
                if (flanking != 0) modifiers["Flanking"] = flanking
            }

        }

        return modifiers
    }

    @Readonly
    private fun getTerrainAttackModifiers(attacker: MapUnitCombatant, defender: ICombatant, tileToAttackFrom: Tile): Counter<String> {
        val modifiers = Counter<String>()
        if (attacker.unit.isEmbarked() && defender.getTile().isLand
            && !attacker.unit.hasUnique(UniqueType.AttackAcrossCoast)
        )
            modifiers["Landing"] = BattleConstants.LANDING_MALUS

        // Land Melee Unit attacking to Water
        if (attacker.unit.type.isLandUnit() && !attacker.getTile().isWater && attacker.isMelee() && defender.getTile().isWater
            && !attacker.unit.hasUnique(UniqueType.AttackAcrossCoast)
        )
            modifiers["Boarding"] = BattleConstants.BOARDING_MALUS

        // Melee Unit on water attacking to Land (not City) unit
        if (!attacker.unit.type.isAirUnit() && attacker.isMelee() && attacker.getTile().isWater && !defender.getTile().isWater
            && !attacker.unit.hasUnique(UniqueType.AttackAcrossCoast) && !defender.isCity()
        )
            modifiers["Landing"] = BattleConstants.LANDING_MALUS

        if (isMeleeAttackingAcrossRiverWithNoBridge(attacker, tileToAttackFrom, defender))
            modifiers["Across river"] = BattleConstants.ATTACKING_ACROSS_RIVER_MALUS
        return modifiers
    }

    @Readonly
    private fun isMeleeAttackingAcrossRiverWithNoBridge(attacker: MapUnitCombatant, tileToAttackFrom: Tile, defender: ICombatant) = (
        attacker.isMelee()
            &&
            (tileToAttackFrom.aerialDistanceTo(defender.getTile()) == 1
                && tileToAttackFrom.isConnectedByRiver(defender.getTile())
                && !attacker.unit.hasUnique(UniqueType.AttackAcrossRiver))
            &&
            (!tileToAttackFrom.hasConnection(attacker.getCivInfo()) // meaning, the tiles are not road-connected for this civ
                || !defender.getTile().hasConnection(attacker.getCivInfo())
                || !attacker.getCivInfo().tech.roadsConnectAcrossRivers)
        )

    @Readonly
    fun getAirSweepAttackModifiers(
        attacker: ICombatant
    ): Counter<String> {
        val modifiers = Counter<String>()

        if (attacker is MapUnitCombatant) {
            attacker.unit.forEachMatchingUnique(UniqueType.StrengthWhenAirsweep) { unique ->
                modifiers.add(getModifierStringFromUnique(unique), unique.params[0].toInt())
            }
        }

        return modifiers
    }

    @Readonly
    fun getDefenceModifiers(attacker: ICombatant, defender: ICombatant, tileToAttackFrom: Tile, ignoreFlanking: Boolean = false): Counter<String> {
        val modifiers = getGeneralModifiers(defender, attacker, CombatAction.Defend, tileToAttackFrom)
        val tile = defender.getTile()

        // Ranged attacks ignore flanking (GetMaxDefenseStrength passes bIgnoreUnitAdjacency = bFromRangedAttack)
        if (defender is MapUnitCombatant && attacker is MapUnitCombatant && !attacker.isRanged() && !ignoreFlanking) {
            val flanking = getFlankingBonus(defender, attacker, CombatAction.Defend, tileToAttackFrom)
            if (flanking != 0) modifiers["Flanking"] = flanking
        }

        if (defender is MapUnitCombatant && !defender.unit.isEmbarked()) { // Embarked units get no terrain defensive bonuses

            val tileDefenceBonus = tile.getDefensiveBonus(unit = defender.unit)
            if (!defender.unit.hasUnique(UniqueType.NoDefensiveTerrainBonus, checkCivInfoUniques = true) && tileDefenceBonus > 0
                || !defender.unit.hasUnique(UniqueType.NoDefensiveTerrainPenalty, checkCivInfoUniques = true) && tileDefenceBonus < 0
            )
                modifiers["Tile"] = (tileDefenceBonus * 100).toInt()


            // CvUnit::fortifyModifier: a unit with ranged support fire (the Impi) gets no bonus for being fortified
            val vpFortification = defender.unit.civ.gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp
            val fortified = if (vpFortification) defender.isVpFortified()
                else defender.unit.isFortified() || defender.unit.isGuarding()
            if (fortified && !(defender.unit.civ.gameInfo.ruleset.modOptions.constants.rangedSupportFireUnitsGetNoFortification
                    && defender.unit.hasUnique(UniqueType.ExtraRangedAttack))) {
                // CvUnit::fortifyModifier: VP uses one fixed 20% bonus, not an accumulating per-turn bonus.
                val fortification = if (vpFortification)
                    max(0, BattleConstants.FORTIFICATION_BONUS + VpPromotionColumns.fortifiedModifier(defender.unit))
                else BattleConstants.FORTIFICATION_BONUS * defender.unit.getFortificationTurns()
                modifiers["Fortification"] = fortification
            }
        }

        return modifiers
    }

    /**
     *  CvUnit::GetGenericMaxStrengthModifier, "Flanking": BONUS_PER_ADJACENT_FRIEND for each combat unit next to the [opponent] that is at war
     *  with it, is on the same domain, is not embarked and is not the [unit] itself (CvPlot::GetNumEnemyUnitsAdjacent) - ranged units and units
     *  of allies count too, and the defender gets the bonus as well. With promotionStrengthColumnsLikeVp, opposing flank power is subtracted
     *  for melee, and the unit's modifier is added to the bonus per unit (CvPlot::GetEffectiveFlankingBonus, V:CvPlot.cpp:3869-3884). Zero against a city.
     *  @param opponentTile where the opponent stands
     */
    @Readonly
    private fun getFlankingBonus(
        unit: MapUnitCombatant, opponent: MapUnitCombatant, action: CombatAction,
        opponentTile: Tile = opponent.getTile(), unitTile: Tile = unit.getTile(),
    ): Int {
        val constants = unit.unit.civ.gameInfo.ruleset.modOptions.constants
        // CvPlot::GetNumEnemyUnitsAdjacent counts each eligible unit's flank power (V:CvPlot.cpp:15862-15909).
        fun adjacent(center: Tile, target: MapUnitCombatant, excluded: MapUnitCombatant): Int =
            center.neighbors.sumOf { neighbor ->
                neighbor.getUnits().sumOf {
                    if (it != excluded.unit && it.isMilitary() && !it.isEmbarked() && it.civ.isAtWarWith(target.getCivInfo()) &&
                        it.type.getMovementType() == target.unit.type.getMovementType())
                        if (constants.flankPowerLikeVp) 1 + it.cache.extraFlankPower else 1
                    else 0
                }
            }
        val friends = adjacent(opponentTile, opponent, unit)
        if (friends <= 0) return 0
        val vp = constants.promotionStrengthColumnsLikeVp
        // CvPlot::GetEffectiveFlankingBonusAtRange does not subtract enemies around the ranged attacker (V:CvPlot.cpp:3886-3897).
        val netFriends = if (vp && !(action == CombatAction.Attack && unit.isRanged()))
            (friends - adjacent(unitTile, unit, opponent)).coerceAtLeast(0) else friends
        if (netFriends == 0) return 0
        var flankingBonus = BattleConstants.BASE_FLANKING_BONUS
        unit.unit.forEachMatchingUnique(UniqueType.FlankAttackBonus, checkCivInfoUniques = true,
                gameContext = getGameContext(action, unit, opponent)) { unique ->
            if (vp) flankingBonus += unique.params[0].toInt()
            else flankingBonus *= unique.params[0].toPercent()
        }
        return (flankingBonus * netFriends).toInt()
    }

    /** The sum of the modifiers as a factor; a unit never drops below 10% of its strength (CvUnit::GetMaxAttackStrength: "can't drop below 10%") */
    @Readonly
    private fun modifiersToFinalBonus(modifiers: Counter<String>): Float {
        var finalModifier = 1f
        for (modifierValue in modifiers.values) finalModifier += modifierValue / 100f
        return max(finalModifier, 0.1f)
    }

    /** The original truncates the damage to whole hit points and deals at least 1 (CvUnit::getCombatDamage and the ranged and air versions);
     *  a city's strike and its defense against a bombing mission deal at least MIN_CITY_STRIKE_DAMAGE (CvCity::rangeCombatDamage, GetAirStrikeDefenseDamage) */
    @Pure
    private fun damageToInt(damage: Float, minimum: Int = 1): Int = max(damage.toInt(), minimum)

    /** @param fullHealthScale damage is proportional to the health left, as in the original's air strikes (GetAirCombatDamage,
     *  GetAirStrikeDefenseDamage, GetInterceptionDamage - a city's too); otherwise each 3 points of health lost reduce it by 1%,
     *  and a city is not weakened at all (GetCombatDamage) */
    @Readonly
    private fun getHealthDependantDamageRatio(combatant: ICombatant, fullHealthScale: Boolean = false): Float {
        if (combatant.getCivInfo().gameInfo.ruleset.modOptions.constants.combatHealthStrengthLikeVp) return 1f
        if (fullHealthScale) return combatant.getHealth().toFloat() / combatant.getMaxHealth()
        return if (combatant !is MapUnitCombatant
            || combatant.unit.hasUnique(UniqueType.NoDamagePenaltyWoundedUnits, checkCivInfoUniques = true)
        ) 1f
        else {
            // The multiplier is WOUNDED_DAMAGE_MULTIPLIER plus the owner's WoundedUnitDamageMod, never below 0
            // (CvUnit.cpp:2796-2802, strength reduction 9851-9862, projected damage 10893-10899)
            var multiplier = BattleConstants.WOUNDED_DAMAGE_MULTIPLIER
            combatant.unit.forEachMatchingUnique(UniqueType.WoundedUnitDamagePenalty, checkCivInfoUniques = true) { multiplier += it.params[0].toInt() }
            // A third of the lost health, in whole numbers: WOUNDED_DAMAGE_MULTIPLIER is 33% (CvUnit::getCombatDamage); the lost health is
            // the damage of the unit, so with unitMaxHitPointsLikeVp it is counted from the unit's own maximum, not from 100
            (100 - (combatant.getMaxHealth() - combatant.getHealth()) * max(multiplier, 0) / 100) / 100f
        }
    }


    /**
     * Includes attack modifiers
     */
    @Readonly
    fun getAttackingStrength(
        attacker: ICombatant,
        defender: ICombatant,
        tileToAttackFrom: Tile,
        ignoreFlanking: Boolean = false,
        quickAndDirty: Boolean = false,
    ): Float {
        val modifiers = Counter<String>()
        modifiers.add(getAttackModifiers(attacker, defender, tileToAttackFrom, ignoreFlanking, quickAndDirty))
        val healthPenalty = vpHealthStrengthPenalty(attacker, false)
        if (healthPenalty != 0) modifiers.add("Wounded", healthPenalty)
        val attackModifier = modifiersToFinalBonus(modifiers)
        val strength = max(1f, attacker.getAttackingStrength(defender) * attackModifier)
        // CvUnitCombat::GenerateMeleeCombatInfo: Heavy Charge, 150% after all the modifiers, against a unit that cannot fall back
        return if (attacker is MapUnitCombatant && attacker.unit.cache.hasHeavyChargeUnique && MeleeFallBack.isHeavyChargeBoosted(attacker, defender)) strength * 1.5f else strength
    }


    /**
     * Includes defence modifiers
     */
    @Readonly
    fun getDefendingStrength(attacker: ICombatant, defender: ICombatant, tileToAttackFrom: Tile, ignoreFlanking: Boolean = false): Float {
        val modifiers = Counter<String>()
        modifiers.add(getDefenceModifiers(attacker, defender, tileToAttackFrom, ignoreFlanking))
        val healthPenalty = vpHealthStrengthPenalty(defender, attacker.isRanged())
        if (healthPenalty != 0) modifiers.add("Wounded", healthPenalty)
        val defenceModifier = modifiersToFinalBonus(modifiers)
        return max(1f, defender.getDefendingStrength(attacker) * defenceModifier)
    }

    /** VP 5.4.8 CvUnit::GetDamageCombatModifier; use the combatant's overlay HP, never the live unit HP. */
    @Readonly
    private fun vpHealthStrengthPenalty(combatant: ICombatant, rangedDefence: Boolean): Int {
        if (combatant !is MapUnitCombatant ||
            !combatant.getCivInfo().gameInfo.ruleset.modOptions.constants.combatHealthStrengthLikeVp) return 0
        val lostHealth = (combatant.getMaxHealth() - combatant.getHealth()).coerceAtLeast(0)
        if (lostHealth == 0) return 0
        // CvUnit::GetDamageCombatModifier: the player modifier is a flat bonus while wounded,
        // independent of the normal health-scaled penalty and of ranged-defence immunity.
        var modifier = 0
        combatant.unit.forEachMatchingUnique(UniqueType.WoundedUnitDamagePenalty, checkCivInfoUniques = true) {
            modifier -= it.params[0].toInt()
        }
        val woundAmount = lostHealth * BattleConstants.WOUNDED_DAMAGE_MULTIPLIER / 100
        if (combatant.unit.hasUnique(UniqueType.StrongerWhenDamaged, checkCivInfoUniques = true)) return modifier + woundAmount
        if (!rangedDefence && !combatant.unit.hasUnique(UniqueType.NoDamagePenaltyWoundedUnits, checkCivInfoUniques = true))
            modifier -= woundAmount
        return modifier
    }
    
    @Readonly
    fun getRandomness(combatant: ICombatant): Float = 
        Random(combatant.getCivInfo().gameInfo.turns
                * combatant.getTile().position.toVector2().hashCode().toLong()).nextFloat()

    /** A bombing mission: an air unit attacking something that is not an air unit. The original resolves it separately
     *  (CvUnitCombat::GenerateAirCombatInfo) and scales damage with the full health of the one dealing it. */
    @Readonly
    fun isAirStrike(attacker: ICombatant, defender: ICombatant) = attacker.isAirUnit() && !defender.isAirUnit()

    /**
     *  With `airDefenseLikeVp`: the damage a unit or a city does to an air unit that bombs it (CvUnitCombat::GenerateAirCombatInfo, the damage the attacker takes),
     *  as MOD_BALANCE_AIR_UNIT_CHANGES (on in VP) has CvUnit::GetAirStrikeDefenseDamage and CvCity::GetAirStrikeDefenseDamage compute it. A unit: its [UniqueType.AirDefense]
     *  (Units.BaseLandAirDefense plus the promotions' LandAirDefenseBonus), times 100 plus the attacker's interception damage modifier (negative when good, at least 0) over 100,
     *  plus 0-4 (randRangeExclusive(0, 5), from [randomnessFactor]), times 100 plus the attacker's damage taken modifier over 100. A city: the sum of its [UniqueType.AirDefense]
     *  (Buildings.CityAirStrikeDefense), changed by the attacker's modifier, plus 0-9. Neither depends on health or strength, and a city has no minimum damage here.
     *  A unit's damage also has the attacker's `getChangeDamageValue` added, not below 0 (V:CvUnit.cpp:17868, 17890, 17906), with `promotionCombatResultColumnsLikeVp`; a city's does not (V:CvCity.cpp:33333-33361).
     *  The original also ends the fight at `getForcedDamageValue`; Unciv has no such value.
     */
    @Readonly
    fun airStrikeDefenseDamage(attacker: MapUnitCombatant, defender: ICombatant, randomnessFactor: Float): Int {
        val modifier = attacker.unit.interceptionDefenseDamageModifier()
        if (defender is CityCombatant) {
            var damage = defender.city.getMatchingUniques(UniqueType.AirDefense).sumOf { it.params[0].toInt() }
            if (modifier != 0) damage = damage * (100 + modifier) / 100
            return max(0, damage + (10 * randomnessFactor).toInt().coerceIn(0, 9))
        }
        val unit = (defender as? MapUnitCombatant)?.unit ?: return 0
        var damage = unit.getMatchingUniques(UniqueType.AirDefense).sumOf { it.params[0].toInt() }
        damage = damage * max(0, 100 + modifier) / 100
        damage += (5 * randomnessFactor).toInt().coerceIn(0, 4)
        damage = damage * (100 + damageTakenModifier(attacker)) / 100
        return max(0, damage + VpPromotionResultColumns.changeDamage(attacker.unit))
    }

    /** The damage [attacker] takes in its own attack with its ChangeDamageValue added (V:CvUnit.cpp:5297 against a city, 5372 against a unit); not what an air strike on a city gives back (V:CvCity.cpp:33333-33361). */
    @Readonly
    private fun selfDamageWithChange(damage: Int, attacker: ICombatant, defender: ICombatant): Int =
        if (attacker !is MapUnitCombatant || (defender is CityCombatant && isAirStrike(attacker, defender))) damage
        else VpPromotionResultColumns.withChangeDamage(damage, attacker.unit)

    /** The damage [defender] takes with its ChangeDamageValue added when it is a unit (V:CvUnit.cpp:5399, 17792; V:CvCity.cpp:33329); a city has none. */
    @Readonly
    private fun damageWithChange(damage: Int, defender: ICombatant): Int =
        if (defender is MapUnitCombatant) VpPromotionResultColumns.withChangeDamage(damage, defender.unit) else damage

    @Readonly
    fun calculateDamageToAttacker(
        attacker: ICombatant,
        defender: ICombatant,
        tileToAttackFrom: Tile = defender.getTile(),
        /** Between 0 and 1. */
        randomnessFactor: Float = getRandomness(attacker),
        fullHealthScale: Boolean = isAirStrike(attacker, defender),
        ignoreFlanking: Boolean = false,
        quickAndDirty: Boolean = false,
    ): Int {
        if (attacker.isRanged() && !attacker.isAirUnit()) return 0
        val constants = attacker.getCivInfo().gameInfo.ruleset.modOptions.constants
        if (constants.airDefenseLikeVp && attacker is MapUnitCombatant && isAirStrike(attacker, defender))
            return airStrikeDefenseDamage(attacker, defender, randomnessFactor)
        if (defender.isCivilian()) return 0
        val attackStrength = getAttackingStrength(attacker, defender, tileToAttackFrom, ignoreFlanking, quickAndDirty)
        val defenceStrength = getDefendingStrength(attacker, defender, tileToAttackFrom, ignoreFlanking)
        val minimum = if (defender is CityCombatant && isAirStrike(attacker, defender)) BattleConstants.MIN_CITY_STRIKE_DAMAGE else 1
        if (constants.combatHealthStrengthLikeVp) {
            val damage = constants.combatDamage
            var percent = if (defender is CityCombatant && attacker.isMelee()) damage.cityMeleeRetaliationPercent else 100
            percent += damageTakenModifier(attacker)
            if (defender is CityCombatant) percent -= cityAssaultReduction(attacker)
            return selfDamageWithChange(vpDamageMath((defenceStrength * 100).toInt(), (attackStrength * 100).toInt(),
                randomnessFactor, damage.meleeBase, damage.meleeRandom, percent), attacker, defender)
        }
        val damage = damageToInt(damageModifier(attackStrength / defenceStrength, true, randomnessFactor) * getHealthDependantDamageRatio(defender, fullHealthScale), minimum)
        return selfDamageWithChange(applyLegacyPlagueDamage(damage, attacker), attacker, defender)
    }

    @Readonly
    fun calculateDamageToDefender(
        attacker: ICombatant,
        defender: ICombatant,
        tileToAttackFrom: Tile = defender.getTile(),
        /** Between 0 and 1.  Defaults to turn and location-based random to avoid save scumming */
        randomnessFactor: Float = getRandomness(defender),
        /** Damage follows the full health of the attacker instead of a third of its health loss: bombing missions and interceptions */
        fullHealthScale: Boolean = isAirStrike(attacker, defender),
        ignoreFlanking: Boolean = false,
        /** With `promotionCombatResultColumnsLikeVp` a unit defender's ChangeDamageValue is added to the damage; an interception (CvUnit::GetInterceptionDamage) does not add it: false */
        damageChange: Boolean = true
    ): Int {
        var damage = rawDamageToDefender(attacker, defender, tileToAttackFrom, randomnessFactor, fullHealthScale, ignoreFlanking, damageChange = damageChange)
        if (defender is CityCombatant) damage = (damage - defender.getFlatDamageReduction()).coerceAtLeast(0)
        if (defender !is CityCombatant || !sharesGarrisonDamage(attacker, defender)) return damage
        val garrisonMaxHealth = defender.city.getGarrison()?.getMaxHealth() ?: 0 // CvUnit::GetRangeCombatDamage: iGarrisonMaxHP
        return damage - garrisonShare(damage, defender.getMaxHealth(), garrisonMaxHealth)
    }

    /** VP 5.4.8 CvUnit::getMeleeCombatDamageCity / GetRangeCombatDamage: split before capping to current HP.
     * [garrisonMaxHealth] is null for the live garrison, or its hypothetical maximum HP (zero when absent) in a simulation. */
    @Readonly
    fun calculateDamageToDefenderAndGarrison(
        attacker: ICombatant,
        defender: ICombatant,
        tileToAttackFrom: Tile = defender.getTile(),
        randomnessFactor: Float = getRandomness(defender),
        fullHealthScale: Boolean = isAirStrike(attacker, defender),
        ignoreFlanking: Boolean = false,
        garrisonMaxHealth: Int? = null,
        quickAndDirty: Boolean = false,
    ): Pair<Int, Int> {
        var damage = rawDamageToDefender(attacker, defender, tileToAttackFrom, randomnessFactor, fullHealthScale, ignoreFlanking, quickAndDirty)
        if (defender is CityCombatant) damage = (damage - defender.getFlatDamageReduction()).coerceAtLeast(0)
        if (defender !is CityCombatant || !sharesGarrisonDamage(attacker, defender)) return damage to 0
        val maxHealth = garrisonMaxHealth ?: defender.city.getGarrison()?.getMaxHealth() ?: 0
        val share = garrisonShare(damage, defender.getMaxHealth(), maxHealth)
        return damage - share to share
    }

    @Readonly
    private fun rawDamageToDefender(attacker: ICombatant, defender: ICombatant, tileToAttackFrom: Tile,
        randomnessFactor: Float, fullHealthScale: Boolean, ignoreFlanking: Boolean, quickAndDirty: Boolean = false, damageChange: Boolean = true): Int {
        val constants = attacker.getCivInfo().gameInfo.ruleset.modOptions.constants
        if (defender.isCivilian()) return if (constants.combatHealthStrengthLikeVp && attacker.isRanged())
            constants.combatDamage.rangedCivilianDamage else BattleConstants.DAMAGE_TO_CIVILIAN_UNIT
        val attackStrength = getAttackingStrength(attacker, defender, tileToAttackFrom, ignoreFlanking, quickAndDirty)
        val defenceStrength = getDefendingStrength(attacker, defender, tileToAttackFrom, ignoreFlanking)
        val minimum = if (attacker is CityCombatant) BattleConstants.MIN_CITY_STRIKE_DAMAGE else 1
        if (constants.combatHealthStrengthLikeVp) {
            val damage = constants.combatDamage
            val base = if (attacker.isRanged()) damage.rangedBase else damage.meleeBase
            val random = if (attacker.isRanged()) damage.rangedRandom else damage.meleeRandom
            var percent = if (defender is CityCombatant && attacker.isMelee()) damage.meleeCityDamagePercent else 100
            if (attacker is CityCombatant) percent -= cityAssaultReduction(defender)
            else if (attacker.isMelee()) percent += damageTakenModifier(defender)
            val result = vpDamageMath((attackStrength * 100).toInt(), (defenceStrength * 100).toInt(),
                randomnessFactor, base, random, percent)
            val taken = if (attacker.isRanged() && attacker !is CityCombatant && defender is MapUnitCombatant)
                (result * (100 + damageTakenModifier(defender)) / 100).coerceAtLeast(0) else result
            return if (damageChange) damageWithChange(taken, defender) else taken
        }
        val damage = damageToInt(damageModifier(attackStrength / defenceStrength, false, randomnessFactor) * getHealthDependantDamageRatio(attacker, fullHealthScale), minimum)
        val legacyTaken = applyLegacyPlagueDamage(damage, defender)
        return if (damageChange) damageWithChange(legacyTaken, defender) else legacyTaken
    }

    /** Plague damage modifiers apply even when the separate VP damage formula is disabled. */
    @Readonly
    private fun applyLegacyPlagueDamage(damage: Int, combatant: ICombatant): Int {
        if (combatant !is MapUnitCombatant || !combatant.unit.civ.gameInfo.ruleset.modOptions.constants.plagueLikeVp) return damage
        val unit = combatant.unit
        val modifier = unit.promotions.getPromotions().filter { VpPlague.metadata(it) != null }
            .sumOf { promotion -> promotion.getMatchingUniques(UniqueType.DamageTakenModifier, unit.cache.state).sumOf { it.params[0].toInt() } }
        return (damage * (100 + modifier) / 100).coerceAtLeast(0)
    }

    @Readonly
    private fun damageTakenModifier(combatant: ICombatant): Int = if (combatant is MapUnitCombatant)
        combatant.unit.getMatchingUniques(UniqueType.DamageTakenModifier, checkCivInfoUniques = true).sumOf { it.params[0].toInt() } else 0

    @Readonly
    private fun cityAssaultReduction(combatant: ICombatant): Int = if (combatant is MapUnitCombatant)
        combatant.unit.getMatchingUniques(UniqueType.CityAssaultDamageReduction, checkCivInfoUniques = true).sumOf { it.params[0].toInt() } else 0

    @Readonly
    private fun sharesGarrisonDamage(attacker: ICombatant, city: CityCombatant): Boolean =
        city.getCivInfo().gameInfo.ruleset.modOptions.constants.cityCombatLikeVp &&
            !(attacker.isRanged() && attacker is MapUnitCombatant && attacker.hasUnique(UniqueType.IgnoresGarrisonAbsorption))

    @Pure
    private fun garrisonShare(damage: Int, cityMaxHealth: Int, garrisonMaxHealth: Int): Int {
        if (garrisonMaxHealth <= 0) return 0
        return (damage.toLong() * 2 * garrisonMaxHealth / (cityMaxHealth.toLong() + 2L * garrisonMaxHealth)).toInt()
    }

    /** A melee attack on a unit rolls both damages up front and applies both (CvUnitCombat::GenerateMeleeCombatInfo). If that would kill
     *  both units, the one that has taken less damage in total - the damage it already had plus what it would take - survives with
     *  1 HP; on a tie the defender survives.
     *  @return the damage to the defender and the damage to the attacker after that correction */
    @Readonly
    fun resolveMeleeDeaths(attacker: ICombatant, defender: ICombatant, damageToDefender: Int, damageToAttacker: Int): Pair<Int, Int> {
        val attackerHealth = attacker.getHealth()
        val defenderHealth = defender.getHealth()
        if (damageToDefender < defenderHealth || damageToAttacker < attackerHealth) {
            // VP 5.4.8 CvUnit::getMeleeCombatDamage: the side killed cannot inflict its full retaliation.
            if (!attacker.isAirUnit() && attacker.getCivInfo().gameInfo.ruleset.modOptions.constants.combatHealthStrengthLikeVp) {
                if (damageToDefender >= defenderHealth && damageToDefender > 0)
                    return damageToDefender to damageToAttacker * defenderHealth / damageToDefender
                if (damageToAttacker >= attackerHealth && damageToAttacker > 0)
                    return damageToDefender * attackerHealth / damageToAttacker to damageToAttacker
            }
            return damageToDefender to damageToAttacker
        }
        val totalOnDefender = damageToDefender + defender.getMaxHealth() - defenderHealth
        val totalOnAttacker = damageToAttacker + attacker.getMaxHealth() - attackerHealth
        return if (totalOnDefender > totalOnAttacker) damageToDefender to attackerHealth - 1
        else defenderHealth - 1 to damageToAttacker
    }

    /** (max, min) bonus damage dealt to [defender] from an additional [UniqueType.ExtraRangedAttack] - `(0, 0)` if not applicable. */
    @Readonly
    fun getExtraRangedAttackBonusDamage(attacker: MapUnitCombatant, defender: ICombatant, tileToAttackFrom: Tile): Pair<Int, Int> {
        var maxExtra = 0
        var minExtra = 0
        for (fakeAttacker in Battle.getExtraRangedAttackFakeUnits(attacker)) {
            maxExtra += calculateDamageToDefender(fakeAttacker, defender, tileToAttackFrom, 1f)
            minExtra += calculateDamageToDefender(fakeAttacker, defender, tileToAttackFrom, 0f)
        }
        return maxExtra to minExtra
    }

    /** VP 5.4.8 CvUnitCombat::DoDamageMath, strengths and intermediate damage in hundredths. */
    @Pure
    fun vpDamageMath(attackerStrength: Int, defenderStrength: Int, randomnessFactor: Float,
        base: Int = 2400, random: Int = 1200, percent: Int = 100): Int {
        val stronger = max(attackerStrength, defenderStrength).toDouble()
        val weaker = max(1, minOf(attackerStrength, defenderStrength))
        val ratio = minOf(1000.0, (((stronger / weaker + 3.0) / 4.0).pow(4) + 1.0) / 2.0)
        val adjustedRatio = if (defenderStrength > attackerStrength) 1.0 / ratio else ratio
        val baseDamage = base + (random * randomnessFactor).toInt()
        return ((baseDamage * adjustedRatio).toInt().toLong() * percent / 100 / 100).toInt().coerceAtLeast(0)
    }

    @Pure
    private fun damageModifier(
        attackerToDefenderRatio: Float,
        damageToAttacker: Boolean,
        /** Between 0 and 1. */
        randomnessFactor: Float,
    ): Float {
        // https://forums.civfanatics.com/threads/getting-the-combat-damage-math.646582/#post-15468029
        val strongerToWeakerRatio =
            attackerToDefenderRatio.pow(if (attackerToDefenderRatio < 1) -1 else 1)
        var ratioModifier = (((strongerToWeakerRatio + 3) / 4).pow(4) + 1) / 2
        if (damageToAttacker && attackerToDefenderRatio > 1 || !damageToAttacker && attackerToDefenderRatio < 1) // damage ratio from the weaker party is inverted
            ratioModifier = ratioModifier.pow(-1)
        val randomCenteredAround30 = 24 + 12 * randomnessFactor
        return randomCenteredAround30 * ratioModifier
    }
}
enum class CombatAction {
    Attack,
    Defend,
    Intercept,
}
