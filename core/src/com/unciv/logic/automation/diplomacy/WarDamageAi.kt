package com.unciv.logic.automation.diplomacy

import com.unciv.logic.automation.P6Counters
import com.unciv.logic.automation.strategy.StrengthLevel
import com.unciv.logic.automation.strategy.WarStateAi
import com.unciv.logic.city.City
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.tile.Tile
import com.unciv.models.ruleset.ai.AiDefine
import com.unciv.models.ruleset.ai.AiRuleset
import com.unciv.models.ruleset.tile.ResourceType
import com.unciv.models.ruleset.tile.TileImprovement
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.BaseUnit
import yairm210.purity.annotations.LocalState
import yairm210.purity.annotations.Readonly
import kotlin.math.roundToInt

/**
 *  Vox Populi's war damage bookkeeping (CvPlayer.cpp, Release-5.4.8; D7): what each player lost to each other player
 *  ([MajorCivMemory.warValueLost], kept by majors and city-states), its decay, the share of an empire it amounts to
 *  ([warDamageValue]), the war score built from both sides' shares ([warScore]) and the combat-skill military rating
 *  ([militaryRating]). VP has no war damage levels; ours ([DiplomacyTurn]) remain for their BNW readers until those are ported.
 *  War weariness and the vassal terms of VP have no counterpart (BNW has no war weariness; no vassals, D3).
 */
object WarDamageAi {

    /**
     *  CvPlayer::ApplyWarDamage: [winner] did [amount] of war damage to [loser]. Between majors: the military rating moves by the amount
     *  (unless [noRating]) and every other met major at war with the loser, and not with the winner, likes the winner for it (common foe,
     *  unless [noCommonFoe]) by the amount scaled by its view of the loser's strength. The loser's record of what it lost grows by the
     *  amount (VP's war score modifiers are VP policies and traits, none in BNW).
     */
    fun applyWarDamage(winner: Civilization, loser: Civilization, amount: Int, noRating: Boolean = false, noCommonFoe: Boolean = false) {
        if (winner.isBarbarian || loser.isBarbarian || winner == loser) return
        if (winner.isMajorCiv && loser.isMajorCiv) {
            if (!noRating) {
                changeMilitaryRating(winner, amount)
                changeMilitaryRating(loser, -amount)
            }
            if (!noCommonFoe) for (third in winner.gameInfo.civilizations) {
                if (third == winner || third == loser || !third.isMajorCiv || !third.isAlive()) continue
                if (!winner.knows(third) || !loser.knows(third) || third.isAtWarWith(winner) || !loser.isAtWarWith(third)) continue
                val percent = when (WarStateAi.militaryStrengthComparedToUs(third, loser)) {
                    StrengthLevel.Immense -> 300
                    StrengthLevel.Powerful -> 200
                    StrengthLevel.Strong -> 150
                    StrengthLevel.Average -> 100
                    StrengthLevel.Poor -> 75
                    StrengthLevel.Weak -> 50
                    else -> 25
                }
                third.ai.diplomacy.changeCommonFoeValue(winner, amount * percent / 100)
            }
            // V:CvPlayer.cpp:36688-36690, with or without the rating and the common foe: the winner is weary by half the damage, the loser by all of it
            if (winner.gameInfo.ruleset.modOptions.constants.warWearinessLikeVp) {
                if (P6Counters.enabled) P6Counters.hit(P6Counters.WAR_DAMAGE_UPDATES)
                changeWarWeariness(winner, loser, amount / 2)
                changeWarWeariness(loser, winner, amount * (100 + enemyWarWearinessModifier(winner)) / 100)
            }
        }
        if (loser.isMajorCiv || loser.isCityState) loser.ai.diplomacy.memoryOf(winner).warValueLost += amount
    }

    /**
     *  CvUnit::pillage: [pillager] pillaged [improvement] on [tile] of a player it is at war with. The war value is
     *  PILLAGED_TILE_BASE_WAR_VALUE raised by a resource the owner can see (strategic +100%, luxury +50%, bonus +20%), the
     *  improvement's defensive bonus, and +100% for a great improvement. VP's +20% for improvements without follow-up has no
     *  counterpart in Unciv's improvements.
     */
    fun onPillage(pillager: Civilization, tile: Tile, improvement: TileImprovement) {
        val owner = tile.getOwner() ?: return
        if (pillager.isBarbarian || owner.isBarbarian || !pillager.isAtWarWith(owner)) return
        var multiplier = 0
        val resource = tile.tileResource.takeIf { tile.resource != null && owner.canSeeResource(it) }
        multiplier += when (resource?.resourceType) {
            ResourceType.Strategic -> 100
            ResourceType.Luxury -> 50
            ResourceType.Bonus -> 20
            null -> 0
        }
        multiplier += improvement.getMatchingUniques(UniqueType.DefensiveBonus).sumOf { it.params[0].toInt() }
        if (improvement.isGreatImprovement()) multiplier += 100
        val base = owner.gameInfo.ruleset.ai.define(AiDefine.PILLAGED_TILE_BASE_WAR_VALUE)
        applyWarDamage(pillager, owner, base * (100 + multiplier) / 100)
        // A high-value tile: a strategic or luxury resource, or a great improvement (VP's chokepoints have no counterpart)
        val highValue = resource?.resourceType == ResourceType.Strategic || resource?.resourceType == ResourceType.Luxury ||
            improvement.isGreatImprovement()
        WarProgressAi.onPillage(pillager, owner, highValue)
    }

    /**
     *  CvCity's razing turn: the owner razing [city] applies war damage to the major it took the city from (not to a city-state or a
     *  dead player): WAR_DAMAGE_LEVEL_CITY_WEIGHT + population x WAR_DAMAGE_LEVEL_INVOLVED_CITY_POP_MULTIPLIER + world wonders x
     *  WAR_DAMAGE_LEVEL_WORLD_WONDER_MULTIPLIER, over half the razing turns left (population over [removedPopulation] a turn), with no
     *  rating change and no common foe; and, between majors, the former owner's diplomacy holds the razing against the owner
     *  (CvDiplomacyAI::ChangeCivilianKillerValue: 500 x its era, at least 1, x the game speed's OpinionDurationPercent / 100, capped at
     *  CIVILIAN_KILLER_VALUE_PER_OPINION_WEIGHT x OPINION_WEIGHT_CIVILIAN_KILLER_MAX x that percent / 100). Call before the population
     *  goes down.
     */
    fun onRazingTurn(city: City, removedPopulation: Int) {
        val former = city.civ.gameInfo.getCivilizationOrNull(city.previousOwner) ?: return
        if (former == city.civ || former.isBarbarian || !former.isMajorCiv || !former.isAlive()) return
        val rules = city.civ.gameInfo.ruleset.ai
        val value = rules.define(AiDefine.WAR_DAMAGE_LEVEL_CITY_WEIGHT) +
            city.population.population * rules.define(AiDefine.WAR_DAMAGE_LEVEL_INVOLVED_CITY_POP_MULTIPLIER) +
            city.cityConstructions.getBuiltBuildings().count { it.isWonder } * rules.define(AiDefine.WAR_DAMAGE_LEVEL_WORLD_WONDER_MULTIPLIER)
        val turnsLeft = (city.population.population + removedPopulation - 1) / maxOf(1, removedPopulation)
        applyWarDamage(city.civ, former, value / maxOf(1, turnsLeft / 2), noRating = true, noCommonFoe = true)
        if (city.civ.isMajorCiv) {
            val memory = former.ai.diplomacy.memoryOf(city.civ)
            val percent = DiplomacyTurn.opinionDurationPercent(former)
            memory.civilianKillerValue = minOf(memory.civilianKillerValue + 500 * maxOf(1, former.getEraNumber()) * percent / 100,
                OpinionAi.maxCivilianKillerValue(former))
        }
    }

    /**
     *  CvCity::GetWarValue: WAR_DAMAGE_LEVEL_CITY_WEIGHT + population x WAR_DAMAGE_LEVEL_INVOLVED_CITY_POP_MULTIPLIER + world wonders x
     *  WAR_DAMAGE_LEVEL_WORLD_WONDER_MULTIPLIER, times WAR_PROGRESS_CAPITAL_MULTIPLIER % for the owner's original capital, else
     *  WAR_PROGRESS_HOLY_CITY_MULTIPLIER % for the holy city of the religion the owner founded, else 150% for another major's original
     *  capital, else 115% for a city-state's.
     */
    @Readonly
    fun cityWarValue(city: City): Int {
        val rules = city.civ.gameInfo.ruleset.ai
        var value = rules.define(AiDefine.WAR_DAMAGE_LEVEL_CITY_WEIGHT) +
            city.population.population * rules.define(AiDefine.WAR_DAMAGE_LEVEL_INVOLVED_CITY_POP_MULTIPLIER) +
            city.cityConstructions.getBuiltBuildings().count { it.isWonder } * rules.define(AiDefine.WAR_DAMAGE_LEVEL_WORLD_WONDER_MULTIPLIER)
        val owner = city.civ
        val ownReligion = owner.religionManager.religion?.takeIf { it.foundingCivName == owner.civName }
        val founder = city.foundingCivObject
        value = when {
            city.isOriginalCapital && founder == owner -> value * rules.define(AiDefine.WAR_PROGRESS_CAPITAL_MULTIPLIER) / 100
            owner.isMajorCiv && ownReligion != null && city.isHolyCityOf(ownReligion.name) ->
                value * rules.define(AiDefine.WAR_PROGRESS_HOLY_CITY_MULTIPLIER) / 100
            city.isOriginalCapital && founder?.isMajorCiv == true -> value * 150 / 100
            city.isOriginalCapital && founder?.isCityState == true -> value * 115 / 100
            else -> value
        }
        return value
    }

    /** CvUnit::kill's unit value: its power against the strongest unit of its domain its owner can build (100 = that unit) */
    @Readonly
    fun unitWarValue(unit: BaseUnit, owner: Civilization): Int =
        warValueAgainst(unit, powerOfStrongestBuildableUnit(owner, unit), owner.gameInfo.ruleset.ai)

    @Readonly
    private fun warValueAgainst(unit: BaseUnit, typical: Int, rules: AiRuleset): Int =
        if (typical > 0) unit.getAiPower() * 100 / typical else rules.define(AiDefine.DEFAULT_WAR_VALUE_FOR_UNIT)

    /** CvMilitaryAI::GetPowerOfStrongestBuildableUnit for the domain of [like] (land, sea or air) */
    @Readonly
    fun powerOfStrongestBuildableUnit(civ: Civilization, like: BaseUnit): Int {
        var best = 0
        for (unit in civ.gameInfo.ruleset.units.values) {
            if (!unit.isMilitary || !sameDomain(unit, like)) continue
            val power = unit.getAiPower()
            if (power > best && unit.isBuildable(civ)) best = power
        }
        return best
    }

    @Readonly
    private fun sameDomain(a: BaseUnit, b: BaseUnit): Boolean =
        if (b.isAirUnit()) a.isAirUnit() else if (b.isWaterUnit) a.isWaterUnit else a.isLandUnit

    /**
     *  The current value of [civ]'s empire as DoUpdateWarDamageAndWeariness counts it: its cities' war values and its units' values. The
     *  strongest buildable unit of a domain is looked for once per domain, not once per unit.
     */
    @Readonly
    fun empireWarValue(civ: Civilization): Int {
        @LocalState val typicalByDomain = IntArray(3) { -1 }
        val rules = civ.gameInfo.ruleset.ai
        return civ.cities.sumOf { cityWarValue(it) } + civ.units.getCivUnits().sumOf { unit ->
            val base = unit.baseUnit
            if (base.getAiPower() <= 0) return@sumOf 0
            val domain = if (base.isAirUnit()) 2 else if (base.isWaterUnit) 1 else 0
            if (typicalByDomain[domain] < 0) typicalByDomain[domain] = powerOfStrongestBuildableUnit(civ, base)
            warValueAgainst(base, typicalByDomain[domain], rules)
        }
    }

    /**
     *  CvPlayer::GetWarDamageValue (set by DoUpdateWarDamageAndWeariness): what [civ] lost to [other], twice over its empire's current
     *  value in % (VP doubles it so that the war score can be odd). Computed when asked rather than once at the start of the turn.
     */
    @Readonly
    fun warDamageValue(civ: Civilization, other: Civilization): Int {
        if (civ.isBarbarian || !other.isAlive()) return 0
        val lost = civ.ai.diplomacy.memories[other.civID]?.warValueLost ?: return 0
        if (lost <= 0) return 0
        val current = empireWarValue(civ)
        return if (current > 0) lost * 200 / current else lost * 2
    }

    /** CvPlayer::GetWarWeariness: how weary [civ] is of its wars with [other]; 0 for anyone but a major, and for a civilization that is not another major */
    @Readonly
    fun warWeariness(civ: Civilization, other: Civilization): Int {
        if (!civ.isMajorCiv || !other.isMajorCiv) return 0
        return civ.ai.diplomacy.memories[other.civID]?.warWeariness ?: 0
    }

    /** CvPlayer::SetWarWeariness: not below 0, and not between two civilizations of the same team (the engine has no teams) */
    private fun setWarWeariness(civ: Civilization, other: Civilization, value: Int) {
        if (!civ.isMajorCiv || !other.isMajorCiv || civ == other) return
        val memory = civ.ai.diplomacy.memoryOf(other)
        val next = maxOf(value, 0)
        if (P6Counters.enabled && civ.gameInfo.ruleset.modOptions.constants.warWearinessLikeVp) {
            val delta = next.toLong() - memory.warWeariness
            if (delta != 0L) {
                P6Counters.hit(P6Counters.WAR_CHANGES)
                P6Counters.add(P6Counters.WAR_CHANGE_SUM, delta)
            }
        }
        memory.warWeariness = next
    }

    private fun changeWarWeariness(civ: Civilization, other: Civilization, change: Int) =
        setWarWeariness(civ, other, warWeariness(civ, other) + change)

    /** CvTraits::GetEnemyWarWearinessModifier: the percent more war weariness that [civ]'s damage causes its enemy (Vox Populi's Raze and Horses: 100) */
    @Readonly
    private fun enemyWarWearinessModifier(civ: Civilization): Int =
        civ.getMatchingUniques(UniqueType.EnemyWarWearinessModifier, GameContext.IgnoreConditionals).sumOf { it.params[0].toInt() }

    /** CvPlayer::GetWarWearinessModifier + CvTraits::GetWarWearinessModifier: the percent less weariness that [civ]'s policies and trait give (not capped here) */
    @Readonly
    private fun warWearinessModifier(civ: Civilization): Int =
        civ.getMatchingUniques(UniqueType.WarWearinessModifier, GameContext.IgnoreConditionals).sumOf { it.params[0].toInt() }

    /** CvTeam::GetNumTurnsAtWar: the game turn less the turn the war began; a huge number when there is no war (the original's INT_MAX) */
    @Readonly
    fun numTurnsAtWar(civ: Civilization, other: Civilization): Int {
        val started = civ.ai.diplomacy.memories[other.civID]?.turnWarStarted ?: -1
        return if (started == -1) Int.MAX_VALUE else civ.gameInfo.turns - started
    }

    /**
     *  CvTeam::canChangeWarPeace: neither side is locked into the war. The original also says no for game options, a vassal and permanent war or
     *  peace; the engine has none of them.
     */
    @Readonly
    fun canChangeWarPeace(civ: Civilization, other: Civilization): Boolean =
        (civ.ai.diplomacy.memories[other.civID]?.turnsLockedIntoWar ?: 0) <= 0 &&
            (other.ai.diplomacy.memories[civ.civID]?.turnsLockedIntoWar ?: 0) <= 0

    /** The majors [civ] knows that are not [civ] (CvPlayer's loops over MAX_MAJOR_CIVS with `isHasMet`), alive or not */
    @Readonly
    private fun metMajors(civ: Civilization): List<Civilization> =
        civ.gameInfo.civilizations.filter { it != civ && it.isMajorCiv && civ.knows(it) }

    /**
     *  CvPlayer::GetHighestWarWearinessPercent: the greatest war weariness against a met major (not one at war with whom peace cannot be made),
     *  in percent of [civ]'s cached war value, less the percent of its modifiers, at most 100. 0 without `warWearinessLikeVp` and for a non-major.
     *  Integer order of the original: 100 x weariness / max(value, 1), then x (100 - modifier) / 100.
     */
    @Readonly
    fun highestWarWearinessPercent(civ: Civilization): Int {
        val player = highestWarWearinessPlayer(civ) ?: return 0
        return scaledWarWearinessPercent(civ, warWeariness(civ, player))
    }

    /** CvPlayer::GetWarWearinessPercent: the same for the war weariness against [other] alone (0 when it is not a met major) */
    @Readonly
    fun warWearinessPercent(civ: Civilization, other: Civilization): Int {
        if (!civ.gameInfo.ruleset.modOptions.constants.warWearinessLikeVp || !civ.isMajorCiv) return 0
        if (other == civ || !other.isMajorCiv || !civ.knows(other)) return 0
        if (P6Counters.enabled) P6Counters.hit(P6Counters.WAR_TEAM_READS)
        val weariness = warWeariness(civ, other)
        return if (weariness == 0) 0 else scaledWarWearinessPercent(civ, weariness)
    }

    /**
     *  CvPlayer::GetHighestWarWearinessPlayer (V:CvPlayer.cpp:37064-37099) for a happiness check (the AI's four callers all pass true): the met major
     *  that [civ] is wearier of than of any other, in raw weariness and not in percent, not one at war with whom peace cannot be made; null for none
     *  (a weariness of 0 is ignored), and without `warWearinessLikeVp` or for a non-major. The engine has no teams, so a team is one civilization.
     *  Not built: the happiness that a war gives ([CvPlayer::getHappinessPerMajorWar], the building column GlobalHappinessPerMajorWar, which the engine does
     *  not have) is taken off the weariness in the original; here it is 0.
     */
    @Readonly
    fun highestWarWearinessPlayer(civ: Civilization): Civilization? {
        if (!civ.gameInfo.ruleset.modOptions.constants.warWearinessLikeVp || !civ.isMajorCiv) return null
        if (P6Counters.enabled) P6Counters.hit(P6Counters.WAR_READS)
        var player: Civilization? = null
        var highest = 0
        for (other in metMajors(civ)) {
            val weariness = warWeariness(civ, other)
            if (weariness <= highest) continue
            if (civ.isAtWarWith(other) && !canChangeWarPeace(civ, other)) continue
            highest = weariness
            player = other
        }
        return player
    }

    /**
     *  CvPlayer::GetUnhappinessFromWarWearinessWithTeam (V:CvPlayer.cpp:37117-37142) for a happiness check: how much unhappiness [civ]'s weariness of
     *  [other] would cause, the percent against [other] ([warWearinessPercent], which counts the recent captures) x the citizens of all [civ]'s cities x
     *  [ModConstants.WarWearinessConstants.populationPercentCap] (0 or more) / 10000, one product cut once, at least 0. 0 for a dead or non-major [other]
     *  (its weariness fades whether or not there is peace) and without `warWearinessLikeVp`. The happiness per major war is not built (see
     *  [highestWarWearinessPlayer]).
     */
    @Readonly
    fun unhappinessFromWarWearinessWithTeam(civ: Civilization, other: Civilization): Int {
        if (!other.isAlive() || !other.isMajorCiv) return 0
        val citizens = civ.cities.sumOf { it.population.population }
        val cap = maxOf(civ.gameInfo.ruleset.modOptions.constants.warWeariness.populationPercentCap, 0)
        return maxOf(warWearinessPercent(civ, other) * citizens * cap / 10000, 0)
    }

    /**
     *  The war score of [civ] against [other] as CvDiplomacyAI::DoUpdateWarStates weighs it (V:CvDiplomacyAI.cpp:10818-10832) for the war state, from the raw [warScore]: when
     *  [other] is the enemy [civ] is wearier of ([highestWarWearinessPlayer]), that weariness would cost it unhappiness ([unhappinessFromWarWearinessWithTeam]) and the empire
     *  is very unhappy, a negative score doubles and any other is cut to 75 percent (x 75 / 100, cut toward 0); else the raw score. The raw score still decides the
     *  "losing" and "winning" flags (+/- 75) in the original. 0 change without `warStateWarWearinessLikeVp`.
     */
    @Readonly
    fun warStateScore(civ: Civilization, other: Civilization, warScore: Int): Int {
        if (!civ.gameInfo.ruleset.modOptions.constants.warStateWarWearinessLikeVp) return warScore
        if (P6Counters.enabled) P6Counters.hit(P6Counters.WAR_STATE_EVALUATIONS)
        if (highestWarWearinessPlayer(civ) != other || unhappinessFromWarWearinessWithTeam(civ, other) <= 0 || !civ.isEmpireVeryUnhappy()) return warScore
        val result = if (warScore < 0) warScore * 2 else warScore * 75 / 100
        if (P6Counters.enabled && result != warScore) P6Counters.hit(P6Counters.WAR_STATE_CHANGED)
        return result
    }

    /**
     *  bWarWearinessPenalty of CvDiplomacyAI::SelectBestApproachTowardsMajorCiv (V:CvDiplomacyAI.cpp:18473): [other] is the enemy [civ] is wearier of ([highestWarWearinessPlayer]) and that
     *  weariness would cost it 10 unhappiness or more ([unhappinessFromWarWearinessWithTeam]). The approach then no longer ignores a war against [other] as one with an easy target,
     *  a player in terrible shape or a phony war. false without `approachWarWearinessLikeVp`.
     */
    @Readonly
    fun isWarWearinessPenalty(civ: Civilization, other: Civilization): Boolean {
        if (!civ.gameInfo.ruleset.modOptions.constants.approachWarWearinessLikeVp) return false
        val result = highestWarWearinessPlayer(civ) == other && unhappinessFromWarWearinessWithTeam(civ, other) >= 10
        if (P6Counters.enabled) {
            P6Counters.hit(P6Counters.APPROACH_EVALUATIONS)
            if (result) P6Counters.hit(P6Counters.APPROACH_PENALTIES)
        }
        return result
    }

    /**
     *  CvPlayer::GetUnitCostIncreaseFromWarWeariness (V:CvPlayer.cpp:37106-37109): the highest war weariness percent of [civ] times
     *  [ModConstants.WarWearinessConstants.unitCostPercent] (0 or more) / 100, cut. 0 without `unitCostWarWearinessLikeVp`.
     */
    @Readonly
    fun unitCostIncreasePercent(civ: Civilization): Int {
        val constants = civ.gameInfo.ruleset.modOptions.constants
        if (!constants.unitCostWarWearinessLikeVp) return 0
        val result = highestWarWearinessPercent(civ) * maxOf(constants.warWeariness.unitCostPercent, 0) / 100
        if (P6Counters.enabled) {
            P6Counters.hit(P6Counters.UNIT_COST_QUOTES)
            if (result != 0) P6Counters.hit(P6Counters.UNIT_COST_NONZERO)
        }
        return result
    }

    @Readonly
    private fun scaledWarWearinessPercent(civ: Civilization, weariness: Int): Int {
        var percent = 100 * weariness / maxOf(civ.ai.diplomacy.cachedWarValue, 1)
        percent *= 100 - minOf(warWearinessModifier(civ), 100)
        percent /= 100
        return minOf(percent, 100)
    }

    /**
     *  The war weariness part of CvPlayer::DoUpdateWarDamageAndWeariness (V:CvPlayer.cpp:36913-36994), once a turn, for a major: against each met
     *  civilization that is another major, a dead one halves it; one not at war halves it; one at war adds nothing before
     *  [ModConstants.WarWearinessConstants.minimumTurns] turns of war or while peace cannot be made, else adds a hundredth of the empire's
     *  current value (at least 1) raised by the enemy's modifier. Then the empire's value is cached for the percent.
     */
    private fun doWarWearinessTurn(civ: Civilization) {
        val constants = civ.gameInfo.ruleset.modOptions.constants
        if (!constants.warWearinessLikeVp || !civ.isMajorCiv) return
        if (P6Counters.enabled) P6Counters.hit(P6Counters.WAR_TURN_UPDATES)
        val currentValue = empireWarValue(civ)
        for (other in metMajors(civ)) {
            if (!other.isAlive()) {
                setWarWeariness(civ, other, warWeariness(civ, other) / 2)
                continue
            }
            if (!civ.isAtWarWith(other)) {
                setWarWeariness(civ, other, warWeariness(civ, other) / 2)
                continue
            }
            if (numTurnsAtWar(civ, other) < constants.warWeariness.minimumTurns) continue
            if (!canChangeWarPeace(civ, other)) continue
            var received = maxOf(currentValue / 100, 1)
            received *= 100 + enemyWarWearinessModifier(other)
            received /= 100
            changeWarWeariness(civ, other, received)
        }
        civ.ai.diplomacy.cachedWarValue = maxOf(currentValue, 0)
    }

    /** CvPlayer::GetWarScore: at war, the damage [civ] did to [other] less the damage it took from them, between -100 and 100 */
    @Readonly
    fun warScore(civ: Civilization, other: Civilization): Int {
        if (!civ.isAtWarWith(other)) return 0
        return (warDamageValue(other, civ) - warDamageValue(civ, other)).coerceIn(-100, 100)
    }

    /** CvGameSpeedInfo::getTrainPercent: the game speed's unit production cost in percent (Marathon 300, Epic 150, Standard 100, Quick 67) */
    @Readonly
    private fun trainPercent(civ: Civilization): Int = (civ.gameInfo.speed.productionCostModifier * 100).roundToInt()

    /**
     *  CvPlayer::GetMostRecentWarScore: [civ]'s war score against [other] when their last war ended (or 100 when it killed [other]; -100
     *  the other way round), which decays towards 0 by one a turn at Standard speed and slower on slower speeds. The value is kept scaled
     *  by the speed's train percent (above 100) so that the decay takes more turns, and read back unscaled and rounded.
     */
    @Readonly
    fun mostRecentWarScore(civ: Civilization, other: Civilization): Int {
        if (civ.isBarbarian) return 0
        val stored = civ.ai.diplomacy.memories[other.civID]?.mostRecentWarScore ?: return 0
        val train = trainPercent(civ)
        if (train <= 100) return stored
        return (stored * 100 + if (stored >= 0) train / 2 else -train / 2) / train
    }

    /** CvPlayer::SetMostRecentWarScore (not from the decay): [value] is scaled for the game speed as [mostRecentWarScore] expects */
    fun setMostRecentWarScore(civ: Civilization, other: Civilization, value: Int) {
        if (civ.isBarbarian || !civ.isMajorCiv) return
        val train = trainPercent(civ)
        civ.ai.diplomacy.memoryOf(other).mostRecentWarScore =
            if (train <= 100) value else (value * train + if (value >= 0) 50 else -50) / 100
    }

    /** CvPlayer::DoMostRecentWarScoreDecay: the stored (scaled) value moves one towards 0 */
    private fun mostRecentWarScoreDecay(civ: Civilization, other: Civilization) {
        val memory = civ.ai.diplomacy.memories[other.civID] ?: return
        if (memory.mostRecentWarScore > 0) memory.mostRecentWarScore--
        else if (memory.mostRecentWarScore < 0) memory.mostRecentWarScore++
    }

    /** CvGame::GetStartingMilitaryRating: MILITARY_RATING_STARTING_VALUE, plus MILITARY_RATING_PER_ADVANCED_START_ERA per later start era */
    @Readonly
    fun startingMilitaryRating(civ: Civilization): Int {
        val rules = civ.gameInfo.ruleset.ai
        val startEra = civ.gameInfo.ruleset.eras[civ.gameInfo.gameParameters.startingEra]?.eraNumber ?: 0
        return rules.define(AiDefine.MILITARY_RATING_STARTING_VALUE) + startEra * rules.define(AiDefine.MILITARY_RATING_PER_ADVANCED_START_ERA)
    }

    /** CvPlayer::GetMilitaryRating: the starting rating until war damage first moves it (and in games saved before it was kept) */
    @Readonly
    fun militaryRating(civ: Civilization): Int =
        civ.ai.diplomacy.militaryRating.takeIf { it >= 0 } ?: startingMilitaryRating(civ)

    private fun changeMilitaryRating(civ: Civilization, change: Int) {
        civ.ai.diplomacy.militaryRating = maxOf(0, militaryRating(civ) + change)
    }

    /**
     *  The war damage part of CvPlayer::doTurn, for majors and city-states: DoWarValueLostDecay (what we lost to each living player goes
     *  down by a 50th each turn at war with them, a 10th at peace, at least 1) and DoMilitaryRatingDecay (the rating moves towards the
     *  starting rating by MILITARY_RATING_DECAY_PERCENT tenths of a percent of the gap, at least 1; VP's per-speed value, 20 at Standard,
     *  is that define over the speed's modifier).
     */
    fun doTurn(civ: Civilization) {
        for ((id, memory) in civ.ai.diplomacy.memories) {
            if (memory.warValueLost <= 0) continue
            val other = civ.gameInfo.getCivilizationOrNull(id) ?: continue
            if (!other.isAlive()) continue
            memory.warValueLost -= maxOf(1, memory.warValueLost / if (civ.isAtWarWith(other)) 50 else 10)
        }
        doWarWearinessTurn(civ)   // CvPlayer::doTurn: DoWarValueLostDecay, then DoUpdateWarDamageAndWeariness (V:CvPlayer.cpp:10176-10177)
        if (!civ.isMajorCiv) return
        // CvPlayer::doTurn: the recent war scores against the living majors decay
        if (civ.isAlive()) for (other in civ.gameInfo.civilizations) if (other.isMajorCiv && other.isAlive()) mostRecentWarScoreDecay(civ, other)
        val starting = startingMilitaryRating(civ)
        val current = militaryRating(civ)
        if (current == starting) return
        val rate = (civ.gameInfo.ruleset.ai.define(AiDefine.MILITARY_RATING_DECAY_PERCENT) / civ.gameInfo.speed.modifier).toInt()
        val step = maxOf(1, kotlin.math.abs(starting - current) * rate / 1000)
        civ.ai.diplomacy.militaryRating = if (current < starting) minOf(starting, current + step) else maxOf(starting, current - step)
    }
}
