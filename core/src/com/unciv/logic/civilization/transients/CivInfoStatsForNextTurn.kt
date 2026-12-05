package com.unciv.logic.civilization.transients

import com.unciv.Constants
import com.unciv.logic.automation.P6Counters
import com.unciv.logic.automation.Timers.Companion.timeThis
import com.unciv.logic.automation.diplomacy.WarDamageAi
import com.unciv.logic.city.City
import com.unciv.logic.civilization.CivNeeds
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.diplomacy.RelationshipLevel
import com.unciv.logic.map.tile.RoadStatus
import com.unciv.models.ModConstants
import com.unciv.models.SpyAction
import com.unciv.models.ruleset.Policy
import com.unciv.models.ruleset.tile.ResourceType
import com.unciv.models.ruleset.tile.TileImprovement
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueTarget
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.stats.Stat
import com.unciv.models.stats.StatMap
import com.unciv.models.stats.Stats
import com.unciv.ui.components.extensions.toPercent
import yairm210.purity.annotations.LocalState
import yairm210.purity.annotations.Readonly
import java.util.PriorityQueue
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** CivInfo class was getting too crowded */
class CivInfoStatsForNextTurn(val civInfo: Civilization) {

    @Transient
    /** Happiness for next turn */
    var happiness = 0

    @Transient
    var statsForNextTurn = Stats()

    /** The empire's side of Vox Populi's happiness system, only filled with [com.unciv.models.ModConstants.cityNeedsLikeVp] */
    val needs = CivNeeds(civInfo)

    /** The maintenance-free units: the ruleset's base plus the [UniqueType.FreeUnits] uniques */
    @Readonly
    fun unitMaintenanceFreeUnits(): Int {
        var freeUnits = civInfo.gameInfo.ruleset.modOptions.constants.unitMaintenanceFreeUnits
        civInfo.forEachMatchingUnique(UniqueType.FreeUnits, civInfo.state) { unique ->
            freeUnits += unique.params[0].toInt()
        }
        return freeUnits
    }

    @Readonly
    internal fun getUnitMaintenance(): Int {
        val freeUnits = unitMaintenanceFreeUnits()
        var unitsToPayFor = civInfo.units.getCivUnits()
        if (civInfo.hasUnique(UniqueType.UnitsInCitiesNoMaintenance))
            unitsToPayFor = unitsToPayFor.filterNot {
                it.getTile().isCityCenter() && it.canGarrison()
            }

        // Each unit starts with 1f aka 100% of cost, and then the discount is added.
        // Note all discounts are in the form of -X%, such as -25 for 25% reduction

        // Keep a running total and a small min-heap of the `freeUnits` most expensive costs - those are free
        var totalCost = 0f
        val freeCosts = PriorityQueue<Float>()

        // We IGNORE the conditionals when we get them civ-wide, so we won't need to do the same thing for EVERY unit in the civ.
        // This leads to massive memory and CPU time savings when calculating the maintenance!
        val civwideDiscountUniques = civInfo.getMatchingUniques(UniqueType.UnitMaintenanceDiscount, GameContext.IgnoreConditionals)
            .toList().asSequence()

        for (unit in unitsToPayFor) {
            val stateForConditionals = unit.cache.state
            var unitMaintenance = 1f
            val uniquesThatApply = unit.getMatchingUniques(
                UniqueType.UnitMaintenanceDiscount,
                stateForConditionals
            ) + civwideDiscountUniques.filter { it.conditionalsApply(stateForConditionals) }
            for (unique in uniquesThatApply) {
                unitMaintenance *= unique.params[0].toPercent()
            }
            totalCost += unitMaintenance
            freeCosts.add(unitMaintenance)
            if (freeCosts.size > freeUnits) freeCosts.poll()
        }

        // If more free than units, everything is free
        return unitCost(max(0f, totalCost - freeCosts.sum()))
    }

    /**
     *  CvTreasury::CalculateUnitCost: the gold [numberOfUnitsToPayFor] paid units cost this turn. As the game progresses the cost rises:
     *  (1 + multiplier x progress) inside, 1 + progress / divisor as the exponent; then the unit maintenance percentages and the handicap.
     */
    @Readonly
    fun unitCost(numberOfUnitsToPayFor: Float): Int {
        val constants = civInfo.gameInfo.ruleset.modOptions.constants
        val turnLimit = civInfo.gameInfo.speed.numTotalTurns().toFloat()
        val gameProgress = min(civInfo.gameInfo.turns / turnLimit, 1f)

        var cost = 0.5f * numberOfUnitsToPayFor * (1 + constants.unitMaintenanceGameMultiplier * gameProgress)
        cost = cost.pow(1 + gameProgress / constants.unitMaintenanceExponentDivisor)

        // CvTreasury.cpp:576-581: Standing Army Tax and the like are added up and applied to the total, after the exponent and before the handicap
        val unitMaintenancePercent = civInfo.getMatchingUniques(UniqueType.UnitGoldMaintenancePercent, civInfo.state).sumOf { it.params[0].toInt() }
        if (unitMaintenancePercent != 0) cost = cost * (100 + unitMaintenancePercent) / 100

        // CvTreasury::CalculateUnitCost: a human pays the unit cost percentage of the handicap, the others the AI one of the chosen difficulty
        cost *= if (civInfo.isHuman()) civInfo.getDifficulty().unitCostModifier
            else civInfo.gameInfo.getDifficulty().aiUnitMaintenanceModifier

        return cost.toInt()
    }

    @Readonly
    private fun getTransportationUpkeep(): Stats {
        // NOTE: When this logic changes, you might need to update the UI-only ImprovementPickerScreen.getMaintenance function too.

        val transportationUpkeep = Stats()
        // we no longer use .flatMap, because there are a lot of tiles and keeping them all in a list
        // just to go over them once is a waste of memory - there are low-end phones who don't have much ram

        val ignoredTileTypes =
            civInfo.getMatchingUniques(UniqueType.NoImprovementMaintenanceInSpecificTiles)
                .map { it.params[0] }.toHashSet() // needs to be .toHashSet()ed,
        // Because we go over every tile in every city and check if it's in this list, which can get real heavy.

        fun addMaintenanceUniques(road: TileImprovement, type: UniqueType, state: GameContext) {
            road.forEachMatchingUnique(type, state) { unique ->
                transportationUpkeep.add(Stat.valueOf(unique.params[1]), unique.params[0].toFloat())
            }
        }

        for (city in civInfo.cities) {
            for (tile in city.getTiles()) {
                if (tile.isCityCenter()) continue
                if (tile.getUnpillagedRoad() == RoadStatus.None) continue // Cheap checks before pricey checks
                if (ignoredTileTypes.any { tile.matchesFilter(it, civInfo) }) continue
                val road = tile.getUnpillagedRoadImprovement()!!  // covered by RoadStatus.None test
                val gameContext = GameContext(civInfo, tile = tile)
                addMaintenanceUniques(road, UniqueType.ImprovementMaintenance, gameContext)
                addMaintenanceUniques(road, UniqueType.ImprovementAllMaintenance, gameContext)
            }
        }

        // tabulate neutral roads
        for (position in civInfo.neutralRoads) {
            val tile = civInfo.gameInfo.tileMap[position]
            if (tile.getUnpillagedRoad() == RoadStatus.None) continue // Cheap checks before pricey checks
            val road = tile.getUnpillagedRoadImprovement()!!  // covered by RoadStatus.None test
            val gameContext = GameContext(civInfo, tile = tile)
            addMaintenanceUniques(road, UniqueType.ImprovementAllMaintenance, gameContext)
        }

        civInfo.forEachMatchingUnique(UniqueType.RoadMaintenance) { unique ->
            transportationUpkeep.timesInPlace(unique.params[0].toPercent())
        }
        // CvTreasury::GetImprovementGoldMaintenance: after the policies, the player's own handicap
        transportationUpkeep.timesInPlace(civInfo.getDifficulty().routeCostModifier)

        return transportationUpkeep
    }

    /** An AI major civilization takes its unit supply from the AI columns of the difficulty the game is played at */
    @Readonly
    private fun isAiMajor() = civInfo.isMajorCiv && civInfo.isAI()

    /**
     *  CvPlayer::GetUnitSupplyBreakdown (Community Patch): (the supply of the difficulty, of the cities and of the population) x
     *  (100 + the difficulty's bonus percent) / 100. For an AI major the four values are the chosen difficulty's AIUnitSupply columns
     *  ([com.unciv.models.ruleset.nation.Difficulty.aiUnitSupplyBase] and its siblings), for a city-state its CityStateUnitSupply
     *  columns, for everyone else the player settings of their own difficulty with the bonus 0.
     */
    @Readonly
    fun getUnitSupply(): Int {
        if (civInfo.gameInfo.ruleset.modOptions.constants.unitSupplyLikeVp) return getUnitSupplyBreakdown(includeGross = false).total
        val supply = getBaseUnitSupply() + getUnitSupplyFromCities() + getUnitSupplyFromPop()
        val chosen = civInfo.gameInfo.getDifficulty()
        val bonusPercent = when {
            civInfo.isCityState -> chosen.cityStateUnitSupplyBonusPercent
            isAiMajor() -> chosen.aiUnitSupplyBonusPercent
            else -> 0
        }
        return supply * (100 + bonusPercent) / 100
    }

    /** CvPlayer::GetNumUnitsSuppliedByHandicap: the difficulty's base supply, with the [UniqueType.BaseUnitSupply] uniques */
    @Readonly
    fun getBaseUnitSupply(): Int {
        val chosen = civInfo.gameInfo.getDifficulty()
        val fromDifficulty = when {
            civInfo.isCityState -> chosen.cityStateUnitSupplyBase
            isAiMajor() -> chosen.aiUnitSupplyBase
            else -> civInfo.getDifficulty().unitSupplyBase
        }
        return fromDifficulty + civInfo.getMatchingUniques(UniqueType.BaseUnitSupply).sumOf { it.params[0].toInt() }
    }

    /** CvPlayer::GetNumUnitsSuppliedByCities: the supply of each city, with the [UniqueType.UnitSupplyPerCity] uniques */
    @Readonly
    fun getUnitSupplyFromCities(): Int = civInfo.cities.size * getUnitSupplyPerCity()

    /** What each city gives: the difficulty's supply per city and the [UniqueType.UnitSupplyPerCity] uniques */
    @Readonly
    private fun getUnitSupplyPerCity(): Int {
        val chosen = civInfo.gameInfo.getDifficulty()
        val perCity = when {
            civInfo.isCityState -> chosen.cityStateUnitSupplyPerCity
            isAiMajor() -> chosen.aiUnitSupplyPerCity
            else -> civInfo.getDifficulty().unitSupplyPerCity
        }
        return perCity + civInfo.getMatchingUniques(UniqueType.UnitSupplyPerCity).sumOf { it.params[0].toInt() }
    }

    /**
     *  CvPlayer::GetNumUnitsSuppliedByPopulation: the share of the citizens of every city, with the [UniqueType.UnitSupplyPerPop] uniques.
     *  The share is the difficulty's population percent for an AI major or a city-state, [com.unciv.models.ModConstants.unitSupplyPerPopulation]
     *  (Civ V's 50%) for the others.
     */
    @Readonly
    fun getUnitSupplyFromPop(): Int {
        val chosen = civInfo.gameInfo.getDifficulty()
        val citizens = civInfo.cities.sumOf { it.population.population }
        var totalSupply = when {
            civInfo.isCityState -> citizens * chosen.cityStateUnitSupplyPopulationPercent / 100.0
            isAiMajor() -> citizens * chosen.aiUnitSupplyPopulationPercent / 100.0
            else -> citizens * civInfo.gameInfo.ruleset.modOptions.constants.unitSupplyPerPopulation
        }

        civInfo.forEachMatchingUnique(UniqueType.UnitSupplyPerPop) { unique ->
            val applicablePopulation = civInfo.cities
                .filter { it.matchesFilter(unique.params[2]) }
                .sumOf { it.population.population / unique.params[1].toInt() }
            totalSupply += unique.params[0].toDouble() * applicablePopulation
        }
        return totalSupply.toInt()
    }

    /**
     *  CvPlayer::GetNumUnitsOutOfSupply: the units that use supply ([com.unciv.logic.civilization.managers.UnitManager.getNumUnitsToSupply]:
     *  combat units, ships, the Caravan, the Cargo Ship and the Work Boat, not workers, settlers, Great People or religious units)
     *  less the [getUnitSupply], at least 0.
     */
    @Readonly fun getUnitSupplyDeficit(): Int = max(0, civInfo.units.getNumUnitsToSupply() - getUnitSupply())

    /**
     *  CvPlayer::calculateUnitProductionMaintenanceMod (Community Patch): per unit out of supply a player gets -10% production,
     *  at most -70%.
     */
    @Readonly
    fun getUnitSupplyProductionPenalty(): Float {
        // The numbers are the original's (10 and 70, the defaults of the data class) unless unitSupplyLikeVp reads the ruleset's
        val constants = civInfo.gameInfo.ruleset.modOptions.constants
        val penalties = if (constants.unitSupplyLikeVp) constants.unitSupplyConstants else ModConstants.UnitSupplyConstants()
        return -min(getUnitSupplyDeficit() * max(penalties.productionPenaltyPerUnit, 0).toFloat(), max(penalties.maxProductionPenalty, 0).toFloat())
    }

    /**
     *  CvPlayer::calculateUnitGrowthMaintenanceMod (Vox Populi, read by CvCity::getGrowthMods): per unit out of supply a city loses
     *  [ModConstants.UnitSupplyConstants.growthPenaltyPerUnit] percent of its growth, at most [ModConstants.UnitSupplyConstants.maxGrowthPenalty].
     *  Negative percent; 0 without `unitSupplyLikeVp` (the original has no such penalty) or without units out of supply.
     */
    @Readonly
    fun getUnitSupplyGrowthPenalty(): Int {
        val constants = civInfo.gameInfo.ruleset.modOptions.constants
        if (!constants.unitSupplyLikeVp) return 0
        val deficit = getUnitSupplyDeficit()
        if (deficit <= 0) return 0
        val penalties = constants.unitSupplyConstants
        return -min(max(penalties.maxGrowthPenalty, 0), deficit * max(penalties.growthPenaltyPerUnit, 0))
    }

    // region Vox Populi's breakdown (unitSupplyLikeVp)

    /** The share of all technologies this civilization knows, 0-100 (CvPlayer::GetUnitSupplyTechProgress) */
    @Readonly
    private fun getUnitSupplyTechProgress(): Int {
        val techs = civInfo.gameInfo.ruleset.technologies.size
        if (techs == 0) return 0
        return (civInfo.tech.techsResearched.size * 100 / techs).coerceIn(0, 100)
    }

    /** What the supply of the cities and of the citizens is divided by as technologies pile up, in percent (CvPlayer::GetUnitSupplyTechDivisorPct) */
    @Readonly
    private fun getUnitSupplyTechDivisorPercent(multiplierPercent: Int): Int =
        max(100 + getUnitSupplyTechProgress() * multiplierPercent / 100, 1)

    /** The percent of the supply of a city and of its citizens that a city gives: 100, a puppet's share (`PUPPET_YIELD_AND_SUPPLY_MODIFIER_MULTIPLICATIVE`) */
    @Readonly
    private fun getCitySupplyPercent(city: City): Int =
        if (city.isPuppet) civInfo.gameInfo.ruleset.modOptions.constants.needs.puppetYieldMultiplier else 100

    /** CvPlayer::GetNumUnitsSuppliedByHandicap: the base supply less [ModConstants.UnitSupplyConstants.baseTechReductionPerEra] hundredths per era, at least 0 */
    @Readonly
    private fun getVpUnitSupplyFromDifficulty(ignoreReduction: Boolean): Int {
        var supply = getBaseUnitSupply()
        if (!ignoreReduction)
            supply -= civInfo.getEraNumber() * civInfo.gameInfo.ruleset.modOptions.constants.unitSupplyConstants.baseTechReductionPerEra / 100
        return max(supply, 0)
    }

    /** CvCity::getCitySupplyFlat: the sum of the [UniqueType.UnitSupplyInCity] uniques of the city's buildings; 0 without `unitSupplyBuildingsLikeVp` */
    @Readonly
    internal fun getCitySupplyFlat(city: City): Int {
        if (!civInfo.gameInfo.ruleset.modOptions.constants.unitSupplyBuildingsLikeVp) return 0
        var flat = 0
        city.cityConstructions.builtBuildingUniqueMap.forEachMatchingUnique(UniqueType.UnitSupplyInCity, city.state) { flat += it.params[0].toInt() }
        return flat
    }

    /** CvCity::getCitySupplyModifier: the sum of the [UniqueType.UnitSupplyPercentFromCitizens] uniques of the city's buildings; 0 without `unitSupplyBuildingsLikeVp` */
    @Readonly
    internal fun getCitySupplyModifier(city: City): Int {
        if (!civInfo.gameInfo.ruleset.modOptions.constants.unitSupplyBuildingsLikeVp) return 0
        var percent = 0
        city.cityConstructions.builtBuildingUniqueMap.forEachMatchingUnique(UniqueType.UnitSupplyPercentFromCitizens, city.state) { percent += it.params[0].toInt() }
        return percent
    }

    /**
     *  CvPlayer::GetNumUnitsSuppliedByCities: each city gives its supply per city and the flat supply of its buildings ([getCitySupplyFlat]), both times its share
     *  (puppets their share of it), the sum is divided by 100, then by the technology divisor of
     *  [ModConstants.UnitSupplyConstants.citiesTechReductionMultiplier]. At least 0.
     */
    @Readonly
    private fun getVpUnitSupplyFromCities(ignoreReduction: Boolean): Int {
        val perCity = getUnitSupplyPerCity()
        var supply = civInfo.cities.sumOf { (perCity + getCitySupplyFlat(it)) * getCitySupplyPercent(it) } / 100
        if (!ignoreReduction)
            supply = supply * 100 / getUnitSupplyTechDivisorPercent(civInfo.gameInfo.ruleset.modOptions.constants.unitSupplyConstants.citiesTechReductionMultiplier)
        return max(supply, 0)
    }

    /**
     *  CvPlayer::GetNumUnitsSuppliedByPopulation: the population percent (the difficulty's for an AI major and a city-state,
     *  [ModConstants.unitSupplyPerPopulation] for a human) of each city's citizens, a puppet's share of them, the sum divided by the technology
     *  divisor of [ModConstants.UnitSupplyConstants.populationTechReductionMultiplier]. The [UniqueType.UnitSupplyPerPop] uniques are
     *  added per city before the share and the divisor (the original has them as a percent: CvPlayer::GetExtraSupplyPerPopulation).
     */
    @Readonly
    private fun getVpUnitSupplyFromPopulation(ignoreReduction: Boolean): Int {
        val constants = civInfo.gameInfo.ruleset.modOptions.constants
        val chosen = civInfo.gameInfo.getDifficulty()
        val percent = when {
            civInfo.isCityState -> chosen.cityStateUnitSupplyPopulationPercent
            isAiMajor() -> chosen.aiUnitSupplyPopulationPercent
            else -> (constants.unitSupplyPerPopulation * 100).roundToInt()
        }
        // CvPlayer::GetExtraSupplyPerPopulation: the player-wide percent of the buildings (CitySupplyModifierGlobal), with the building switch
        val playerPercent = percent + if (constants.unitSupplyBuildingsLikeVp) civInfo.getMatchingUniques(UniqueType.UnitSupplyPercentFromAllCitizens).sumOf { it.params[0].toInt() } else 0
        // hundredths of a unit; each city's percent is the civilization's plus that of its buildings (CvCity::getCitySupplyModifier)
        var supply = civInfo.cities.sumOf { it.population.population * getCitySupplyPercent(it) * (playerPercent + getCitySupplyModifier(it)) / 100 }
        civInfo.forEachMatchingUnique(UniqueType.UnitSupplyPerPop) { unique ->
            val amount = unique.params[0].toInt()
            val perPopulation = unique.params[1].toInt()
            for (city in civInfo.cities)
                if (city.matchesFilter(unique.params[2]))
                    supply += amount * (city.population.population / perPopulation) * getCitySupplyPercent(city)
        }
        if (!ignoreReduction)
            supply = supply * 100 / getUnitSupplyTechDivisorPercent(constants.unitSupplyConstants.populationTechReductionMultiplier)
        return max(supply / 100, 0)
    }

    /**
     *  CvPlayer::GetUnitSupplyBreakdown: the supply of the difficulty, the cities and the population, divided by the empire size divisor
     *  (100 + [ModConstants.UnitSupplyConstants.empireSizePenaltyPerCity] per city but the puppets), times (100 + the bonus percent of the difficulty) / 100.
     *  Barbarians have no limit. Gross values are those before the technology reductions ([includeGross] false leaves them 0).
     *
     *  A city's own supply flat and percent from its buildings (CvCity::getCitySupplyFlat, getCitySupplyModifier) are in with `unitSupplyBuildingsLikeVp`.
     *  The supply of expended Great People (CvPlayer::GetUnitSupplyFromExpendedGreatPeople, [Civilization.unitSupplyFromExpendedGreatPeople]) is in with
     *  `unitSupplyExpendedGreatPeopleLikeVp`, before the empire size divisor. A major's war weariness reduction (CvPlayer::GetSupplyReductionFromWarWeariness,
     *  [getSupplyReductionFromWarWeariness]) takes its percent off the total with `unitSupplyWarWearinessLikeVp`.
     *  Global building flat supply per city and population percent are also read with `unitSupplyBuildingsLikeVp`.
     *  Not in it: project supply, the player and trait supply and puppet-share changes,
     *  the era columns of the difficulty and the start era's base supply, the city-state trait and personality modifiers (all 0 in Vox Populi) and the cities not yet
     *  decided on (CvCity::IsIgnoreCityForHappiness).
     */
    @Readonly
    fun getUnitSupplyBreakdown(includeGross: Boolean = true): UnitSupplyBreakdown {
        if (civInfo.isBarbarian) return UnitSupplyBreakdown(total = Int.MAX_VALUE)
        val constants = civInfo.gameInfo.ruleset.modOptions.constants
        if (constants.unitSupplyLikeVp && constants.unitSupplyDeadPlayerLikeVp && civInfo.isDefeated()) {
            if (P6Counters.enabled) P6Counters.hit(P6Counters.SUPPLY_DEAD)
            return UnitSupplyBreakdown(citiesTechDivisorPercent = 0, populationTechDivisorPercent = 0, empireSizeDivisorPercent = 0, difficultyModifierPercent = 0)
        }
        val difficultyNet = getVpUnitSupplyFromDifficulty(false)
        val citiesNet = getVpUnitSupplyFromCities(false)
        val populationNet = getVpUnitSupplyFromPopulation(false)
        val greatPeople = if (constants.unitSupplyExpendedGreatPeopleLikeVp) civInfo.unitSupplyFromExpendedGreatPeople else 0
        val subtotal = difficultyNet + citiesNet + populationNet + greatPeople

        val effectiveCities = if (civInfo.cities.isEmpty()) 0 else max(1, civInfo.cities.count { !it.isPuppet })
        val empireSizeDivisor = 100 + max(effectiveCities * constants.unitSupplyConstants.empireSizePenaltyPerCity, 0)
        val afterEmpireSize = subtotal * 100 / empireSizeDivisor

        val bonusPercent = when {
            civInfo.isCityState -> civInfo.gameInfo.getDifficulty().cityStateUnitSupplyBonusPercent
            isAiMajor() -> civInfo.gameInfo.getDifficulty().aiUnitSupplyBonusPercent
            else -> 0
        }
        val modifier = 100 + bonusPercent
        // CvPlayer::GetUnitSupplyBreakdown (V:CvPlayer.cpp:17089-17099): the supply before the weariness, then a major's reduction, each step cut
        val beforeWarWeariness = max(0, afterEmpireSize * modifier / 100)
        val warWearinessPercent = if (constants.unitSupplyWarWearinessLikeVp && civInfo.isMajorCiv) getSupplyReductionFromWarWeariness() else 0
        val total = max(0, beforeWarWeariness * (100 - warWearinessPercent) / 100)
        if (P6Counters.enabled && constants.unitSupplyWarWearinessLikeVp && civInfo.isMajorCiv) {
            P6Counters.hit(P6Counters.SUPPLY_EVALUATIONS)
            if (warWearinessPercent != 0) P6Counters.hit(P6Counters.SUPPLY_NONZERO)
            if (total < beforeWarWeariness) P6Counters.hit(P6Counters.SUPPLY_LOWER)
            P6Counters.add(P6Counters.SUPPLY_SLOTS_REMOVED, (beforeWarWeariness - total).toLong())
        }
        return UnitSupplyBreakdown(
            techProgressPercent = getUnitSupplyTechProgress(),
            citiesTechDivisorPercent = getUnitSupplyTechDivisorPercent(constants.unitSupplyConstants.citiesTechReductionMultiplier),
            populationTechDivisorPercent = getUnitSupplyTechDivisorPercent(constants.unitSupplyConstants.populationTechReductionMultiplier),
            difficultyGross = if (includeGross) getVpUnitSupplyFromDifficulty(true) else 0,
            difficultyNet = difficultyNet,
            citiesGross = if (includeGross) getVpUnitSupplyFromCities(true) else 0,
            citiesNet = citiesNet,
            populationGross = if (includeGross) getVpUnitSupplyFromPopulation(true) else 0,
            populationNet = populationNet,
            greatPeople = greatPeople,
            subtotal = subtotal,
            effectiveCities = effectiveCities,
            empireSizeDivisorPercent = empireSizeDivisor,
            afterEmpireSize = afterEmpireSize,
            difficultyModifierPercent = modifier,
            beforeWarWeariness = beforeWarWeariness,
            warWearinessPercent = warWearinessPercent,
            total = total
        )
    }

    /**
     *  CvPlayer::GetSupplyReductionFromWarWeariness (V:CvPlayer.cpp:37101-37104): the highest war weariness percent of the civilization
     *  ([WarDamageAi.highestWarWearinessPercent]) times [ModConstants.WarWearinessConstants.supplyReductionPercent] (0 to 100) / 100.
     */
    @Readonly
    private fun getSupplyReductionFromWarWeariness(): Int =
        WarDamageAi.highestWarWearinessPercent(civInfo) *
            civInfo.gameInfo.ruleset.modOptions.constants.warWeariness.supplyReductionPercent.coerceIn(0, 100) / 100

    // endregion

    @Readonly
    fun getStatMapForNextTurn(): StatMap = timeThis("getStatMapForNextTurn") {
        val statMap = StatMap()
        for (city in civInfo.cities) {
            for (entry in city.cityStats.finalStatList)
                statMap.add(entry.key, entry.value)
        }

        //City-States bonuses
        for (otherCiv in civInfo.getKnownCivs()) {
            if (!otherCiv.isCityState) continue
            if (otherCiv.getDiplomacyManager(civInfo)!!.relationshipIgnoreAfraid() != RelationshipLevel.Ally)
                continue
            civInfo.forEachMatchingUnique(UniqueType.CityStateStatPercent) { unique ->
                val stats = Stats()
                stats.add(
                    Stat.valueOf(unique.params[0]),
                    otherCiv.stats.statsForNextTurn[Stat.valueOf(unique.params[0])] * unique.params[1].toFloat() / 100f
                )
                statMap.add(
                    Constants.cityStates,
                    stats
                )
            }
        }

        statMap["Transportation upkeep"] = getTransportationUpkeep() * -1
        statMap["Unit upkeep"] = Stats(gold = -getUnitMaintenance().toFloat())


        if (civInfo.getHappiness() > 0) {
            val excessHappinessConversion = Stats()
            civInfo.forEachMatchingUnique(UniqueType.ExcessHappinessToGlobalStat) { unique ->
                excessHappinessConversion.add(Stat.valueOf(unique.params[1]), (unique.params[0].toFloat() / 100f * civInfo.getHappiness()))
            }
            statMap.add("Policies", excessHappinessConversion)
        }

        // negative gold hurts science
        // if we have - or 0, then the techs will never be complete and the tech button
        // will show a negative number of turns and int.max, respectively
        if (statMap.values.map { it.gold }.sum() < 0 && civInfo.gold < 0) {
            val scienceDeficit = max(statMap.values.map { it.gold }.sum(),
                1 - statMap.values.map { it.science }.sum()
            )// Leave at least 1
            statMap["Treasury deficit"] = Stats(science = scienceDeficit)
        }
        val goldDifferenceFromTrade = civInfo.diplomacy.values.sumOf { it.goldPerTurn() }
        if (goldDifferenceFromTrade != 0)
            statMap["Trade"] = Stats(gold = goldDifferenceFromTrade.toFloat())
        civInfo.tradeRoutes.getResourceTradeStats(civInfo).let { if (!it.isEmpty()) statMap["Resource trade"] = it }

        for ((key, value) in getGlobalStatsFromUniques())
            statMap.add(key,value)

        // the passive bonuses of the spies (CvPlayer::GetSciencePerTurnFromPassiveSpyBonusesTimes100)
        val spyScience = if (civInfo.gameInfo.ruleset.modOptions.constants.espionageLikeVp) civInfo.espionageManager.getPassiveScienceTimes100() else 0
        if (spyScience != 0) statMap["Spies"] = Stats(science = spyScience / 100f)

        return statMap
    }


    /**
     *  What the civilization's happiness is made of. With [com.unciv.models.ModConstants.cityNeedsLikeVp] this is the pool of the empire (CvPlayer::DoUpdateTotalHappiness)
     *  that [CivNeeds] hands out to the cities: the base happiness of the difficulty (and, for an AI player, its own addition), that of the game speed, the luxuries
     *  at [com.unciv.models.ModConstants.NeedsConstants.happinessPerLuxury] each, and the uniques of the civilization. Not the happiness
     *  and unhappiness of the cities, nor public opinion, which are the cities' (CvCity::GetLocalHappiness, CvCity::GetUnhappinessFromEmpire).
     */
    @Readonly
    fun getHappinessBreakdown(): HashMap<String, Float> {
        val statMap = HashMap<String, Float>()
        val constants = civInfo.gameInfo.ruleset.modOptions.constants
        val needsModel = constants.cityNeedsLikeVp

        statMap["Base happiness"] = civInfo.getDifficulty().baseHappiness.toFloat()
        if (needsModel) {
            // CvPlayer::DoUpdateTotalHappiness: the game speed's starting happiness, and the game's AI happiness for an AI
            if (civInfo.gameInfo.speed.startingHappiness != 0) statMap["Game speed"] = civInfo.gameInfo.speed.startingHappiness.toFloat()
            if (!civInfo.isHuman()) statMap["Base happiness"] = statMap["Base happiness"]!! + civInfo.gameInfo.getDifficulty().aiBaseHappiness
        }

        var happinessPerUniqueLuxury = (if (needsModel) constants.needs.happinessPerLuxury.toFloat() else 4f) + civInfo.getDifficulty().extraHappinessPerLuxury
        civInfo.forEachMatchingUnique(UniqueType.BonusHappinessFromLuxury) { unique ->
            happinessPerUniqueLuxury += unique.params[0].toInt()
        }

        // World Congress Ban Luxury (LR 4.3.3): a banned luxury gives no happiness, however it is obtained
        val league = civInfo.gameInfo.league
        val ownedLuxuries = civInfo.getCivResourceSupply().map { it.resource }
            .filter { it.resourceType == ResourceType.Luxury && league?.isLuxuryBanned(it.name) != true }

        val relevantLuxuries = ownedLuxuries.count { resource ->
            resource.getMatchingUniques(UniqueType.ObsoleteWith).none { unique -> civInfo.tech.isResearched(unique.params[0]) } }
        statMap["Luxury resources"] = relevantLuxuries * happinessPerUniqueLuxury
        // A global monopoly of an owned luxury adds its MonopolyHappiness and the flat modifier to that luxury's happiness (V:CvPlayer.cpp:22030-22039)
        val monopolyHappiness = civInfo.monopolies.luxuryHappiness(ownedLuxuries)
        if (monopolyHappiness != 0f) statMap["Resource monopolies"] = monopolyHappiness

        val happinessBonusForCityStateProvidedLuxuries =
            civInfo.getMatchingUniques(UniqueType.CityStateLuxuryHappiness).sumOf { it.params[0].toInt() } / 100f

        val luxuriesProvidedByCityStates = civInfo.getKnownCivs().asSequence()
            .filter { it.isCityState && it.allyCiv == civInfo }
            .flatMap { it.getCivResourceSupply().map { res -> res.resource } }
            .distinct()
            .count { it.resourceType === ResourceType.Luxury && ownedLuxuries.contains(it) }

        statMap["City-State Luxuries"] =
            happinessPerUniqueLuxury * luxuriesProvidedByCityStates * happinessBonusForCityStateProvidedLuxuries

        val luxuriesAllOfWhichAreTradedAway = civInfo.detailedCivResources
            .filter {
                it.amount < 0 && it.resource.resourceType == ResourceType.Luxury
                        && (it.origin == "Trade" || it.origin == "Trade request")
            }
            .map { it.resource }
            .filter { !ownedLuxuries.contains(it) && league?.isLuxuryBanned(it.name) != true }

        statMap["Traded Luxuries"] =
            luxuriesAllOfWhichAreTradedAway.size * happinessPerUniqueLuxury *
                    civInfo.getMatchingUniques(UniqueType.RetainHappinessFromLuxury)
                        .sumOf { it.params[0].toInt() } / 100f

        // With the needs model the happiness of the cities is not part of the pool, and public opinion is unhappiness the empire shares among its cities
        if (!needsModel) for (city in civInfo.cities) {
            // There appears to be a concurrency problem? In concurrent thread in ConstructionsTable.getConstructionButtonDTOs
            // Literally no idea how, since happinessList is ONLY replaced, NEVER altered.
            // Oh well, toList() should solve the problem, wherever it may come from.
            for ((key, value) in city.cityStats.happinessList.toList())
                statMap[key] = value + (statMap[key] ?: 0f)
        }

        // Not in a city but in the total of the civilization: the other ideologies are what the people of all cities suffer under
        val publicOpinionUnhappiness = civInfo.culture.publicOpinion.unhappiness
        if (!needsModel && publicOpinionUnhappiness > 0) {
            var unhappiness = publicOpinionUnhappiness.toFloat()
            if (!civInfo.isHuman()) unhappiness *= civInfo.gameInfo.getDifficulty().aiUnhappinessModifier // as for the other unhappiness, see CityStats
            statMap["Public Opinion"] = -unhappiness
        }

        val transportUpkeep = getTransportationUpkeep()
        if (transportUpkeep.happiness != 0f)
            statMap["Transportation Upkeep"] = -transportUpkeep.happiness

        for ((key, value) in getGlobalStatsFromUniques())
            statMap[key] = value.happiness + (statMap[key] ?: 0f)

        return statMap
    }

    @Readonly
    private fun getGlobalStatsFromUniques():StatMap {
        val statMap = StatMap()
        val religionManager = civInfo.religionManager
        val founderReligion = religionManager.getFounderBenefitsReligion()
        if (founderReligion != null) {
            // CvPlayer::GetHappinessFromReligion (V:CvPlayer.cpp:21844-21935) asks each belief with the holy city and bHolyCityOnly (21858-21892): with the switch a
            // Reformation belief counts only while the holy city follows the religion
            val validityLikeVp = civInfo.gameInfo.ruleset.modOptions.constants.religiousBeliefValidityLikeVp
            val holyCity = if (validityLikeVp) religionManager.getHolyCityOf(founderReligion) else null
            val forEachUnique = { type: UniqueType, op: (Unique) -> Unit ->
                if (validityLikeVp) religionManager.forEachValidFounderSideUnique(founderReligion, type, civInfo.state, holyCity, holyCityOnly = true, op)
                else founderReligion.founderBeliefUniqueMap.forEachMatchingUnique(type, civInfo.state, op)
            }
            forEachUnique(UniqueType.StatsFromGlobalCitiesFollowingReligion) { unique ->
                statMap.add("Religion", unique.stats * religionManager.numberOfCitiesFollowingThisReligion(founderReligion))
            }

            forEachUnique(UniqueType.StatsFromGlobalFollowers) { unique ->
                statMap.add(
                    "Religion",
                    unique.stats * religionManager.numberOfFollowersFollowingThisReligion(unique.params[2], founderReligion).toFloat() / unique.params[1].toFloat()
                )
            }

            // Whole multiples only: (int)(cities * 0.5) for Ceremonial Burial in CvPlayer::GetHappinessFromReligion (CvPlayer.cpp:10927)
            forEachUnique(UniqueType.StatsFromGlobalCitiesFollowingReligionPer) { unique ->
                val cities = religionManager.numberOfCitiesFollowingThisReligion(unique.params[2], founderReligion)
                statMap.add("Religion", unique.stats * (cities / unique.params[1].toInt()))
            }

            // V:CvPlayer.cpp:21891-21915: the spies that are neither dead (a dead spy is in the hideout) nor travelling, in a city
            forEachUnique(UniqueType.HappinessForEachSpyInACity) { unique ->
                val spies = civInfo.espionageManager.spyList.count { it.action != SpyAction.Moving && it.getCityOrNull() != null }
                statMap.add("Religion", Stats(happiness = unique.params[0].toFloat() * spies))
            }
        }

        civInfo.forEachMatchingUnique(UniqueType.StatsPerPolicies) { unique ->
            val amount = civInfo.policies.getAdoptedPolicies()
                .count { !Policy.isBranchCompleteByName(it) } / unique.params[1].toInt()
            statMap.add("Policies", unique.stats.times(amount))
        }

        civInfo.forEachMatchingUnique(UniqueType.Stats) { unique ->
            if (unique.sourceObjectType != UniqueTarget.Building && unique.sourceObjectType != UniqueTarget.Wonder)
                statMap.add(unique.getSourceNameForUser(), unique.stats)
        }

        civInfo.forEachMatchingUnique(UniqueType.StatsPerStat) { unique ->
            val amount = civInfo.getStatReserve(Stat.valueOf(unique.params[2])) / unique.params[1].toInt()
            statMap.add("Stats", unique.stats.times(amount))
        }

        val constants = civInfo.gameInfo.ruleset.modOptions.constants
        val statsPerNaturalWonder = Stats(happiness = if (constants.cityNeedsLikeVp) constants.needs.happinessPerNaturalWonder.toFloat() else 1f)

        civInfo.forEachMatchingUnique(UniqueType.StatsFromNaturalWonders) { unique ->
            statsPerNaturalWonder.add(unique.stats)
        }

        statMap.add("Natural Wonders", statsPerNaturalWonder.times(civInfo.naturalWonders.size))

        // Original game (CvPlayer::GetHappinessFromNaturalWonders): every owned tile counts, worked or not
        for (city in civInfo.cities)
            for (tile in city.getTiles()) {
                if (!tile.terrainHasUnique(UniqueType.StatsWhileInBorders)) continue
                for (unique in tile.getTerrainMatchingUniques(UniqueType.StatsWhileInBorders))
                    statMap.add(unique.sourceObjectName ?: "Terrain", unique.stats)
            }

        if (statMap.contains(Constants.cityStates)) {
            civInfo.forEachMatchingUnique(UniqueType.BonusStatsFromCityStates) { unique ->
                val bonusPercent = unique.params[0].toPercent()
                val bonusStat = Stat.valueOf(unique.params[1])
                @LocalState val cityStatesStats = statMap[Constants.cityStates]!! 
                cityStatesStats[bonusStat] *= bonusPercent
            }
        }

        return statMap
    }

}
