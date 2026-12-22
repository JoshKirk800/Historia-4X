package com.unciv.models.ruleset

import com.unciv.logic.GameInfo
import com.unciv.logic.MultiFilter
import com.unciv.logic.automation.Timers.Companion.timeThis
import com.unciv.logic.city.City
import com.unciv.logic.city.CityConstructions
import com.unciv.logic.city.PurchaseRules
import com.unciv.logic.civilization.Civilization
import com.unciv.models.Counter
import com.unciv.models.ruleset.tile.ResourceType
import com.unciv.models.ruleset.tile.TileImprovement
import com.unciv.models.ruleset.unique.*
import com.unciv.models.stats.Stat
import com.unciv.models.stats.Stats
import com.unciv.ui.components.extensions.getNeedMoreAmountString
import com.unciv.ui.components.extensions.toPercent
import com.unciv.ui.objectdescriptions.BuildingDescriptions
import com.unciv.ui.objectdescriptions.BuildingDescriptions.getBuildingCivilopediaTextLines
import yairm210.purity.annotations.Cache
import yairm210.purity.annotations.LocalState
import yairm210.purity.annotations.Readonly
import kotlin.math.max


class Building : RulesetStatsObject(), INonPerpetualConstruction {

    override var requiredTech: String? = null
    override var cost: Int = -1

    var maintenance = 0
    private var percentStatBonus: Stats? = null
    var specialistSlots: Counter<String> = Counter()
    @Readonly fun newSpecialists(): Counter<String>  = specialistSlots

    var greatPersonPoints = Counter<String>()

    /** The ways the Great Works in this building can fit together for a bonus, the first that holds is used (see [GreatWorkSlots][UniqueType.GreatWorkSlots]) */
    var themingBonuses = ArrayList<ThemingBonus>()

    /** The type of each Great Work slot of this building, in order, from its [GreatWorkSlots][UniqueType.GreatWorkSlots] uniques */
    @delegate:Transient
    val greatWorkSlotTypes: List<GreatWorkSlotType> by lazy(::greatWorkSlotTypesProvider)

    @Readonly
    private fun greatWorkSlotTypesProvider(): List<GreatWorkSlotType> = getMatchingUniques(UniqueType.GreatWorkSlots, GameContext.IgnoreConditionals)
        .flatMap { unique ->
            val type = GreatWorkSlotType.fromLabel(unique.params[1]) ?: return@flatMap emptyList()
            (1..unique.params[0].toInt()).map { type }
        }.toList()

    /** Extra cost percentage when purchasing */
    override var hurryCostModifier = 0

    /** Turns off the purchase cooldown of the military units, and of the civilian units, that the city buys with gold, for each of these buildings in the city
     *  (`Buildings.PurchaseCooldownReduction` and `..._Civilian`, CvCity::processBuilding; Vox Populi has it on the Piazza San Marco only) */
    var purchaseCooldownReduction = 0
    var purchaseCooldownReductionCivilian = 0
    var isWonder = false
    var isNationalWonder = false
    @Readonly fun isAnyWonder() = isWonder || isNationalWonder
    var requiredBuilding: String? = null

    /** VP Buildings.NationalPopRequired and NumCityCostMod (CvPlayer::GetScalingNationalPopulationRequired). */
    var nationalPopulationRequired = 0
    var nationalPopulationPerCityPercent = 0

    @Readonly
    fun nationalPopulationThreshold(civ: Civilization): Int {
        val scaled = nationalPopulationRequired * (100 + civ.cities.size * nationalPopulationPerCityPercent) / 100
        val modifier = if (civ.gameInfo.gameParameters.oneCityChallenge) 50 else 100
        return max(0, scaled * modifier / 100)
    }

    /** A strategic resource that will be consumed by this building */
    var requiredResource: String? = null

    /** This Building can only be built if one of these resources is nearby - it must be improved! */
    var requiredNearbyImprovedResources: List<String>? = null

    /** This Building can only be built if the civilization has a global monopoly of at least one of these resources (the original's `Building_ResourceMonopolyOrs`,
     *  CvCity::IsBuildingResourceMonopolyValid, read by [com.unciv.logic.civilization.managers.MonopolyManager.meetsRequirements]). Empty: no requirement */
    var requiredMonopolyAnyOf: List<String> = emptyList()
    /** ... and of all of these (`Building_ResourceMonopolyAnds`; no data in Vox Populi 5.4.8). Empty: no requirement */
    var requiredMonopolies: List<String> = emptyList()
    var cityStrength = 0.0
    var cityHealth = 0
    var replaces: String? = null
    var uniqueTo: String? = null
    var quote: String = ""
    var replacementTextForUniques = ""

    override lateinit var ruleset: Ruleset

    override fun getUniqueTarget() = if (isAnyWonder()) UniqueTarget.Wonder else UniqueTarget.Building

    override fun makeLink() = if (isAnyWonder()) "Wonder/$name" else "Building/$name"

    fun getShortDescription(multiline: Boolean = false, uniqueInclusionFilter: ((Unique) -> Boolean)? = null) = BuildingDescriptions.getShortDescription(this, multiline, uniqueInclusionFilter)
    @Readonly fun getDescription(city: City, showAdditionalInfo: Boolean) = BuildingDescriptions.getDescription(this, city, showAdditionalInfo)
    override fun getCivilopediaTextLines(ruleset: Ruleset) = getBuildingCivilopediaTextLines(ruleset)

    override fun getSortGroup(ruleset: Ruleset): Int = ruleset.technologies[requiredTech]?.era(ruleset)?.eraNumber ?: 100
    override fun getSubCategory(ruleset: Ruleset): String? = ruleset.technologies[requiredTech]?.era(ruleset)?.name ?: "Other"

    override fun isUnavailableBySettings(gameInfo: GameInfo): Boolean {
        if (super<INonPerpetualConstruction>.isUnavailableBySettings(gameInfo)) return true
        if (!gameInfo.gameParameters.nuclearWeaponsEnabled && hasUnique(UniqueType.EnablesNuclearWeapons)) return true
        return isHiddenByStartingEra(gameInfo)
    }
    
    @Readonly
    private fun isHiddenByStartingEra(gameInfo: GameInfo): Boolean {
        if (!isWonder) return false
        // do not rely on this.ruleset or unit tests break
        val startingEra = gameInfo.ruleset.eras[gameInfo.gameParameters.startingEra] ?: return false
        return name in startingEra.startingObsoleteWonders
    }

    @Readonly
    fun getStats(city: City): Stats = timeThis("Building.getStats") {
        // Calls the clone function of the NamedStats this class is derived from, not a clone function of this class
        @LocalState val stats = cloneStats()
        
        val conditionalState = city.state

        city.forEachMatchingUnique(UniqueType.StatsFromObject) { unique->
            if (!matchesFilter(unique.params[1], conditionalState)) return@forEachMatchingUnique
            stats.add(unique.stats)
        }

        forEachMatchingUnique(UniqueType.Stats, conditionalState) { unique ->
            stats.add(unique.stats)
        }

        if (!isWonder)
            city.forEachMatchingUnique(UniqueType.StatsFromBuildings, city.state, ) { unique: Unique ->
                if (matchesFilter(unique.params[1], conditionalState))
                    stats.add(unique.stats)
            }
        return stats
    }

    @Readonly
    fun getStatPercentageBonuses(city: City?): Stats {
        @LocalState val stats = percentStatBonus?.clone() ?: Stats()
        if (city == null) return stats  // initial stats

        val conditionalState = city.state

        city.forEachMatchingUnique(UniqueType.StatPercentFromObject, conditionalState) { unique: Unique ->
            if (matchesFilter(unique.params[2], conditionalState))
                stats.add(Stat.valueOf(unique.params[1]), unique.params[0].toFloat())
        }

        city.forEachMatchingUnique(UniqueType.AllStatsPercentFromObject, conditionalState) { unique: Unique ->
            if (!matchesFilter(unique.params[1], conditionalState)) return@forEachMatchingUnique
            for (stat in Stat.entries) {
                stats.add(stat, unique.params[0].toFloat())
            }
        }

        return stats
    }

    /**
     *  CvCity::getProductionNeeded(BuildingTypes): the cost of CvPlayer::getProductionNeeded less what an investment in the building took off
     *  ([ModConstants.buildingInvestments][com.unciv.models.ModConstants.buildingInvestments], V:CvCity.cpp:11507-11510), at least 1
     */
    @Readonly
    override fun getProductionCost(civInfo: Civilization, city: City?): Int {
        val productionCost = getProductionCostBeforeInvestment(civInfo, city)
        val reduction = city?.cityConstructions?.getInvestmentReduction(this) ?: 0
        return if (reduction == 0) productionCost else max(1, productionCost - reduction)
    }

    /**
     *  CvPlayer::getProductionNeeded(BuildingTypes) (V:CvPlayer.cpp:15320-15496): the later-era discount ([PurchaseRules.laterEraCostPercent]) comes after the
     *  starting era's percentage, the world wonder increase ([PurchaseRules.worldWonderCostPercent]) is the last factor
     */
    @Readonly
    fun getProductionCostBeforeInvestment(civInfo: Civilization, city: City?): Int {
        var productionCost = cost.toFloat()
        val stateForConditionals = city?.state ?: civInfo.state

        forEachMatchingUnique(UniqueType.CostIncreasesWhenBuilt, stateForConditionals) { unique ->
            productionCost += civInfo.civConstructions.builtItemsWithIncreasingCost[name] * unique.params[0].toInt()
        }

        forEachMatchingUnique(UniqueType.CostIncreasesPerCity, stateForConditionals) { unique ->
            productionCost += civInfo.cities.size * unique.params[0].toInt()
        }

        forEachMatchingUnique(UniqueType.CostPercentageChange, stateForConditionals) { unique ->
            productionCost *= unique.params[0].toPercent()
        }

        // CvPlayer::getProductionNeeded: no handicap for a human (the handicap's building cost percentage is for the gold maintenance of buildings)
        // A city state also has the AI percentage and era factor of the difficulty, the barbarians do not
        if (civInfo.isCityState)
            productionCost *= 1.5f
        if (civInfo.receivesAiHandicap()) {
            val difficulty = civInfo.gameInfo.getDifficulty()
            productionCost *= (if (isWonder) difficulty.aiWonderCostModifier else difficulty.aiBuildingCostModifier) *
                civInfo.getAiPerEraFactor()
        }

        productionCost *= civInfo.gameInfo.speed.productionCostModifier
        productionCost *= civInfo.gameInfo.getStartingEra().constructPercent / 100f

        val laterEraPercent = PurchaseRules.laterEraCostPercent(civInfo, this)
        if (laterEraPercent != 0) productionCost = productionCost * (100 + laterEraPercent) / 100f
        val wonderPercent = PurchaseRules.worldWonderCostPercent(civInfo, this)
        if (wonderPercent != 0) productionCost = productionCost * (100 + wonderPercent) / 100f

        return productionCost.toInt()
    }


    override fun canBePurchasedWithStat(city: City?, stat: Stat): Boolean {
        val purchaseReason = canBePurchasedWithStatReasons(null, stat)
        if (purchaseReason != PurchaseReason.UniqueAllowed && stat == Stat.Gold && isAnyWonder()) return false
        if (city == null) return purchaseReason.purchasable

        val conditionalState = city.state
        return (
            city.getMatchingUniques(UniqueType.BuyBuildingsIncreasingCost, conditionalState)
                .any {
                    it.params[2] == stat.name
                    && matchesFilter(it.params[0], conditionalState)
                    && city.matchesFilter(it.params[3])
                }
            || city.getMatchingUniques(UniqueType.BuyBuildingsByProductionCost, conditionalState)
                .any { it.params[1] == stat.name && matchesFilter(it.params[0], conditionalState) }
            || city.getMatchingUniques(UniqueType.BuyBuildingsWithStat, conditionalState)
                .any {
                    it.params[1] == stat.name
                    && matchesFilter(it.params[0], conditionalState)
                    && city.matchesFilter(it.params[2])
                }
            || city.getMatchingUniques(UniqueType.BuyBuildingsForAmountStat, conditionalState)
                .any {
                    it.params[2] == stat.name
                    && matchesFilter(it.params[0], conditionalState)
                    && city.matchesFilter(it.params[3])
                }
            || super.canBePurchasedWithStat(city, stat)
        )
    }

    @Readonly
    private fun getSpecificBuyCost(city: City, stat: Stat): Float? {
        val conditionalState = city.state
        return sequence {
            yieldAll(city.getMatchingUniques(UniqueType.BuyBuildingsIncreasingCost, conditionalState)
                .filter {
                    it.params[2] == stat.name
                    && matchesFilter(it.params[0], conditionalState)
                    && city.matchesFilter(it.params[3])
                }.map {
                    getCostForConstructionsIncreasingInPrice(
                        it.params[1].toInt(),
                        it.params[4].toInt(),
                        city.civ.civConstructions.boughtItemsWithIncreasingPrice[name]
                    ) * city.civ.gameInfo.speed.statCostModifiers[stat]!!
                }
            )
            yieldAll(city.getMatchingUniques(UniqueType.BuyBuildingsByProductionCost, conditionalState)
                .filter { it.params[1] == stat.name && matchesFilter(it.params[0], conditionalState) }
                .map { (getProductionCost(city.civ, city) * it.params[2].toInt()).toFloat() }
            )
            if (city.getMatchingUniques(UniqueType.BuyBuildingsWithStat, conditionalState)
                .any {
                    it.params[1] == stat.name
                    && matchesFilter(it.params[0], conditionalState)
                    && city.matchesFilter(it.params[2])
                }
            ) {
                yield(city.civ.getEra().baseUnitBuyCost * city.civ.gameInfo.speed.statCostModifiers[stat]!!)
            }
            yieldAll(city.getMatchingUniques(UniqueType.BuyBuildingsForAmountStat, conditionalState)
                .filter {
                    it.params[2] == stat.name
                    && matchesFilter(it.params[0], conditionalState)
                    && city.matchesFilter(it.params[3])
                }.map { it.params[1].toInt() * city.civ.gameInfo.speed.statCostModifiers[stat]!! }
            )
        }.minOrNull()
    }

    override fun getBaseBuyCost(city: City, stat: Stat): Float? {
        // Specific 
        val specificCost = getSpecificBuyCost(city, stat)
        if (specificCost != null) return specificCost
        return super.getBaseBuyCost(city, stat)
    }

    override fun getStatBuyCost(city: City, stat: Stat): Int? {
        var cost = getBaseBuyCost(city, stat)?.toDouble() ?: return null
        val conditionalState = city.state

        city.forEachMatchingUnique(UniqueType.BuyItemsDiscount) { unique ->
            if (stat.name == unique.params[0])
                cost *= unique.params[1].toPercent()
        }

        city.forEachMatchingUnique(UniqueType.BuyBuildingsDiscount) { unique ->
            if (stat.name == unique.params[0] && matchesFilter(unique.params[1], conditionalState))
                cost *= unique.params[2].toPercent()
        }

        // CvCity::GetPurchaseCost(BuildingTypes) (V:CvCity.cpp:12261-12273): with investments the price is a share of the formula's, and the price is
        // rounded down to the divisor and at least the divisor (Vox Populi's; Brave New World's formula never comes below it, and what costs nothing stays free).
        // Prices that a unique sets are only rounded
        val constants = city.civ.gameInfo.ruleset.modOptions.constants
        val formulaPrice = stat == Stat.Gold && usesGoldPriceFormula(city)
        if (formulaPrice && constants.buildingInvestments) cost = cost * constants.goldBuildingCostPercent / 100.0
        val divisor = PurchaseRules.visibleDivisor(constants)
        val price = (cost / divisor).toInt() * divisor
        return if (formulaPrice && cost > 0.0) max(price, divisor) else price
    }

    /** Whether the gold price of the building in [city] is the formula of [getBaseGoldCost], not a price that a unique sets */
    @Readonly
    private fun usesGoldPriceFormula(city: City): Boolean {
        val conditionalState = city.state
        return getSpecificBuyCost(city, Stat.Gold) == null &&
            getMatchingUniques(UniqueType.CanBePurchasedForAmountStat, conditionalState)
                .none { it.params[1] == Stat.Gold.name && city.matchesFilter(it.params[2]) }
    }

    override fun shouldBeDisplayed(cityConstructions: CityConstructions, queue: List<String>): Boolean {
        if (name in queue)
            return false
        for (unique in getMatchingUniques(UniqueType.MaxNumberBuildable)) {
            if (cityConstructions.city.civ.civConstructions.countConstructedObjects(this, cityConstructions.city, queue) >= unique.params[0].toInt())
                return false
        }

        val rejectionReasons = getRejectionReasons(cityConstructions, queue)

        if (hasUnique(UniqueType.ShowsWhenUnbuilable, cityConstructions.city.state) &&
            rejectionReasons.none { it.isNeverVisible() })
            return true

        if (rejectionReasons.any { it.type == RejectionReasonType.RequiresBuildingInSomeCities }
                && cityConstructions.city.civ.gameInfo.gameParameters.oneCityChallenge)
            return false // You will never be able to get more cities, this building is effectively disabled

        if (rejectionReasons.none { !it.shouldShow }) return true
        return canBePurchasedWithAnyStat(cityConstructions.city)
                && rejectionReasons.all { it.type == RejectionReasonType.Unbuildable }
    }

    override fun getRejectionReasons(cityConstructions: CityConstructions, ownQueue: List<String>): Sequence<RejectionReason> = sequence {
        val city = cityConstructions.city
        val cityCenter = city.getCenterTile()
        val civ = city.civ
        val stateForConditionals = city.state

        if (cityConstructions.isBuilt(name))
            yield(RejectionReasonType.AlreadyBuilt.toInstance())

        if (civ.gameInfo.isUnavailableBySettingsCached(this@Building)) {
            // Repeat the starting era test isHiddenBySettings already did to change the RejectionReasonType
            if (isHiddenByStartingEra(civ.gameInfo))
                yield(RejectionReasonType.WonderDisabledEra.toInstance())
            else
                yield(RejectionReasonType.DisabledBySetting.toInstance())
        }

        for (unique in uniqueObjects) {
            // skip uniques that don't have conditionals apply
            // EXCEPT for [UniqueType.OnlyAvailable] and [UniqueType.CanOnlyBeBuiltInCertainCities]
            // since they trigger (reject) only if conditionals ARE NOT met
            if (unique.type != UniqueType.OnlyAvailable && unique.type != UniqueType.CanOnlyBeBuiltWhen &&
                !unique.conditionalsApply(stateForConditionals)) continue

            when (unique.type) {
                // for buildings that are created as side effects of other things, and not directly built,
                // or for buildings that can only be bought
                UniqueType.Unbuildable ->
                    yield(RejectionReasonType.Unbuildable.toInstance())

                UniqueType.OnlyAvailable ->
                    yieldAll(notMetRejections(unique, cityConstructions))

                UniqueType.CanOnlyBeBuiltWhen ->
                    yieldAll(notMetRejections(unique, cityConstructions, true))

                UniqueType.Unavailable ->
                    yield(RejectionReasonType.ShouldNotBeDisplayed.toInstance())

                UniqueType.RequiresPopulation ->
                    if (unique.params[0].toInt() > city.population.population)
                        yield(RejectionReasonType.PopulationRequirement.toInstance(unique.text))

                UniqueType.MustBeOn ->
                    if (!cityCenter.matchesTerrainFilter(unique.params[0], civ))
                        yield(RejectionReasonType.MustBeOnTile.toInstance(unique.text))

                UniqueType.MustNotBeOn ->
                    if (cityCenter.matchesTerrainFilter(unique.params[0], civ))
                        yield(RejectionReasonType.MustNotBeOnTile.toInstance(unique.text))

                UniqueType.MustBeNextTo ->
                    if (!cityCenter.isAdjacentTo(unique.params[0], civ) && !cityCenter.matchesFilter(unique.params[0], civ))
                        yield(RejectionReasonType.MustBeNextToTile.toInstance(unique.text))

                UniqueType.MustNotBeNextTo ->
                    if (cityCenter.getTilesInDistance(1).any { it.matchesFilter(unique.params[0], civ) })
                        yield(RejectionReasonType.MustNotBeNextToTile.toInstance(unique.text))

                UniqueType.MustHaveOwnedWithinTiles ->
                    if (cityCenter.getTilesInDistance(unique.params[1].toInt())
                        .none { it.matchesFilter(unique.params[0], civ) && it.getOwner() == civ }
                    )
                        yield(RejectionReasonType.MustOwnTile.toInstance(unique.text))

                UniqueType.ObsoleteWith ->
                    if (civ.tech.isResearched(unique.params[0]))
                        yield(RejectionReasonType.Obsoleted.toInstance(unique.text))

                UniqueType.MaxNumberBuildable ->
                    if (civ.civConstructions.countConstructedObjects(this@Building, cityConstructions.city, ownQueue) >= unique.params[0].toInt())
                        yield(RejectionReasonType.MaxNumberBuildable.toInstance())

                // To be replaced with `Only available <after [Apollo Project] has been build>`
                UniqueType.SpaceshipPart -> {
                    if (!civ.hasUnique(UniqueType.EnablesConstructionOfSpaceshipParts))
                        yield(RejectionReasonType.RequiresBuildingInSomeCity.toInstance("Apollo project not built!"))
                }
                
                UniqueType.CreatesOneImprovement -> {
                    val improvement = ruleset.tileImprovements[unique.params[0]]
                    if (improvement == null) {
                        yield(RejectionReasonType.NoSuchImprovement.toInstance("Unknown improvement: ${unique.params[0]}"))
                    } else if (city.getTiles().none { !it.improvementFunctions.canBuildImprovement(improvement, city.state) }) {
                        yield(RejectionReasonType.NoTileCanContainImprovement.toInstance())
                    }
                }

                else -> {}
            }
        }

        if (uniqueTo != null && !civ.matchesFilter(uniqueTo!!, stateForConditionals))
            yield(RejectionReasonType.UniqueToOtherNation.toInstance("Unique to $uniqueTo"))

        if (civ.cache.uniqueBuildings.any { it.replaces == name })
            yield(RejectionReasonType.ReplacedByOurUnique.toInstance())

        for (requiredTech: String in requiredTechs())
            if (!civ.tech.isResearched(requiredTech))
                yield(RejectionReasonType.RequiresTech.toInstance("$requiredTech not researched!"))

        // All Wonders
        if(isAnyWonder()) {
            if (civ.cities.any { it != cityConstructions.city && it.cityConstructions.isBeingConstructedOrEnqueued(name) })
                yield(RejectionReasonType.WonderBeingBuiltElsewhere.toInstance())

            if (civ.isCityState)
                yield(RejectionReasonType.CityStateWonder.toInstance())

            if (cityConstructions.city.isPuppet)
                yield(RejectionReasonType.PuppetWonder.toInstance())
        }

        // World Wonders
        if (isWonder) {
            if (civ.gameInfo.getCities().any { it.cityConstructions.isBuilt(name) })
                yield(RejectionReasonType.WonderAlreadyBuilt.toInstance())
        }

        // National Wonders
        if (isNationalWonder) {
            if (civ.cities.any { it.cityConstructions.isBuilt(name) })
                yield(RejectionReasonType.NationalWonderAlreadyBuilt.toInstance())
        }

        // VP CvPlayer::canConstruct and GetScalingNationalPopulationRequired (V:CvPlayer.cpp:14653-14665,36223-36248).
        if (nationalPopulationRequired > 0) {
            val required = nationalPopulationThreshold(civ)
            if (civ.cities.sumOf { it.population.population } < required)
                yield(RejectionReasonType.PopulationRequirement.toInstance("Requires [$required] total population"))
        }

        if (requiredBuilding != null && !cityConstructions.containsBuildingOrEquivalent(requiredBuilding!!)) {
            yield(RejectionReasonType.RequiresBuildingInThisCity.toInstance("Requires a [${civ.getEquivalentBuilding(requiredBuilding!!)}] in this city"))
        }

        for ((resourceName, requiredAmount) in getResourceRequirementsPerTurn(stateForConditionals)) {
            val availableAmount = cityConstructions.city.getAvailableResourceAmount(resourceName)
            if (availableAmount < requiredAmount) {
                yield(RejectionReasonType.ConsumesResources.toInstance(resourceName.getNeedMoreAmountString(requiredAmount - availableAmount)))
            }
        }
        
        // If we've already paid the unit costs, we don't need to pay it again
        if (cityConstructions.getWorkDone(name) == 0)
            for ((resourceName, amount) in getStockpiledResourceRequirements(stateForConditionals)) {
                val availableResources = cityConstructions.city.getAvailableResourceAmount(resourceName)
                if (availableResources < amount)
                    yield(RejectionReasonType.ConsumesResources.toInstance(resourceName.getNeedMoreAmountString(amount - availableResources)))
            }

        if (requiredNearbyImprovedResources != null) {
            val containsResourceWithImprovement = cityConstructions.city.getWorkableTiles()
                .any {
                    val tileResource = it.tileResource ?: return@any false
                    val improvement = it.getUnpillagedTileImprovement() ?: return@any false
                    requiredNearbyImprovedResources!!.contains(tileResource.name) &&
                        it.getOwner() == civ &&
                        (tileResource.isImprovedBy(improvement) ||
                            it.isCityCenter() ||
                            (improvement.isGreatImprovement() && tileResource.resourceType == ResourceType.Strategic))
                }
            if (!containsResourceWithImprovement)
                yield(RejectionReasonType.RequiresNearbyResource.toInstance("Nearby $requiredNearbyImprovedResources required"))
        }

        if ((requiredMonopolyAnyOf.isNotEmpty() || requiredMonopolies.isNotEmpty()) && !civ.monopolies.meetsRequirements(this@Building))
            yield(RejectionReasonType.RequiresMonopoly.toInstance("Needs a global monopoly of ${(requiredMonopolies + requiredMonopolyAnyOf).joinToString(", ")}"))

        // CvPlayer::canConstruct (V:CvPlayer.cpp:14578-14650): the policies owned, but the finishers and the branches themselves
        if (!civ.isCityState && !civ.isBarbarian) {
            val required = getMatchingUniques(UniqueType.RequiresAdoptedPolicies, stateForConditionals).maxOfOrNull { it.params[0].toInt() } ?: 0
            if (required > 0) {
                var needed = required
                val alliesPerReduction = civ.getMatchingUniques(UniqueType.PoliciesNeededForWondersFewer, stateForConditionals).sumOf { it.params[0].toInt() }
                if (alliesPerReduction > 0) needed -= civ.gameInfo.getAliveCityStates().count { it.allyCiv == civ } / alliesPerReduction
                // CvReligionBeliefs::GetIgnorePolicyRequirementsAmount answers true, not the amount (V:CvBeliefClasses.cpp:4903-4916)
                if (requiredTech != null && civ.hasUnique(UniqueType.PoliciesNeededForTechWondersOneFewer, stateForConditionals)) needed -= 1
                if (civ.policies.getNumberOfPoliciesForRequirements() < needed)
                    yield(RejectionReasonType.RequiresPolicyCount.toInstance("Requires [$needed] adopted Policies"))
            }
        }

        // the civilization's, and the city's own: a spy mission can stop what a city builds for some turns (CvCity::canConstruct, V:CvCity.cpp:9133)
        for (unique in city.getMatchingUniques(UniqueType.CannotBuildBuildings, stateForConditionals))
            if (this@Building.matchesFilter(unique.params[0], stateForConditionals)) {
                yield(RejectionReasonType.CannotBeBuilt.toInstance())
            }
    }

    /**
     * Handles inverted conditional rejections and cumulative conditional reporting
     * See also [com.unciv.models.ruleset.unit.BaseUnit.notMetRejections]
     */
    @Readonly
    private fun notMetRejections(unique: Unique, cityConstructions: CityConstructions, built: Boolean=false): Sequence<RejectionReason> = sequence {
        val civ = cityConstructions.city.civ
        for (conditional in unique.modifiers) {
            // We yield a rejection only when conditionals are NOT met
            if (Conditionals.conditionalApplies(unique, conditional, cityConstructions.city.state))
                continue
            when (conditional.type) {
                UniqueType.ConditionalBuildingBuiltAmount -> {
                    val building = civ.getEquivalentBuilding(conditional.params[0]).name
                    val amount = conditional.params[1].toInt()
                    val cityFilter = conditional.params[2]
                    val numberOfCities = civ.cities.count {
                        it.cityConstructions.containsBuildingOrEquivalent(building) && it.matchesFilter(cityFilter)
                    }
                    if (numberOfCities < amount)
                    {
                        yield(RejectionReasonType.RequiresBuildingInSomeCities.toInstance(
                            "Requires a [$building] in at least [$amount] of [${cityFilter}] cities" +
                                " ($numberOfCities/$numberOfCities)"))
                    }
                }
                UniqueType.ConditionalBuildingBuiltAll -> {
                    val building = civ.getEquivalentBuilding(conditional.params[0]).name
                    val cityFilter = conditional.params[1]
                    val missingCities = civ.cities.filter {
                        it.matchesFilter(cityFilter)
                        && !it.isPuppet
                        && !it.cityConstructions.containsBuildingOrEquivalent(building)
                    }
                    if (missingCities.isNotEmpty()) {
                        yield(RejectionReasonType.RequiresBuildingInAllCities.toInstance(
                            "Requires a [${building}] in all [${cityFilter}] cities",
                            extraData = RejectionReason.RequiresBuildingInAllCitiesExtraData(building, missingCities)
                        ))
                    }
                }
                UniqueType.ConditionalInfluentialWithAll, UniqueType.ConditionalContentIdeology,
                UniqueType.ConditionalTierThreeTenets -> {
                    if (built)
                        yield(RejectionReasonType.CanOnlyBeBuiltInSpecificCities.toInstance(unique.text, shouldShow = true))
                    else
                        yield(RejectionReasonType.ShouldNotBeDisplayed.toInstance())
                }
                else -> {
                    if (built)
                        yield(RejectionReasonType.CanOnlyBeBuiltInSpecificCities.toInstance(unique.text))
                    else
                        yield(RejectionReasonType.ShouldNotBeDisplayed.toInstance())
                }
            }
        }
    }

    override fun isBuildable(cityConstructions: CityConstructions): Boolean =
            getRejectionReasons(cityConstructions).none()

    fun construct(cityConstructions: CityConstructions) {
        val civInfo = cityConstructions.city.civ

        if (civInfo.gameInfo.spaceResources.contains(name)) {
            civInfo.victoryManager.currentsSpaceshipParts.add(name, 1)
        }

        cityConstructions.addBuilding(this)
    }


    @Cache private val cachedMatchesFilterResult = HashMap<String, Boolean>()

    /** Implements [UniqueParameterType.BuildingFilter] */
    @Readonly
    fun matchesFilter(filter: String, state: GameContext? = null): Boolean =
        MultiFilter.multiFilter(filter, {
            cachedMatchesFilterResult.getOrPut(it) { matchesSingleFilter(it) } ||
                state != null && hasTagUnique(it, state) ||
                state == null && hasTagUnique(it)
        })

    @Readonly
    private fun matchesSingleFilter(filter: String): Boolean {
        // all cases are constants for performance
        return when (filter) {
            "all", "All" -> true
            "Building", "Buildings" -> !isAnyWonder()
            "Wonder", "Wonders" -> isAnyWonder()
            "National Wonder", "National" -> isNationalWonder
            "World Wonder", "World" -> isWonder
            else -> {
                if (filter == name) return true
                if (filter == replaces) return true
                if (::ruleset.isInitialized) // False when loading ruleset and checking buildingsToRemove
                    for (requiredTech: String in requiredTechs())
                        if (ruleset.technologies[requiredTech]?.matchesFilter(filter, multiFilter = false) == true) return true
                val stat = Stat.safeValueOf(filter)
                return (stat != null && isStatRelated(stat))
            }
        }
    }

    @Readonly
    fun isStatRelated(stat: Stat, city: City? = null): Boolean {
        if (city != null) {
            if (getStats(city)[stat] > 0) return true
            if (getStatPercentageBonuses(city)[stat] > 0) return true
        }
        else {
            if (get(stat) > 0) return true
            if (getMatchingUniques(UniqueType.Stats).any { it.stats[stat] > 0 }) return true
            if (getStatPercentageBonuses(null)[stat] > 0) return true
        }
        if (getMatchingUniques(UniqueType.StatsFromTiles).any { it.stats[stat] > 0 }) return true
        if (getMatchingUniques(UniqueType.StatsPerPopulation).any { it.stats[stat] > 0 }) return true
        if (stat == Stat.Happiness && hasUnique(UniqueType.RemovesAnnexUnhappiness)) return true
        return false
    }

    // This can be 'by lazy' across all rulesets because it only checks building uniques
    private val improvementToCreate: String? by lazy { 
        val unique = getMatchingUniques(UniqueType.CreatesOneImprovement).firstOrNull()
        if (unique == null) null
        else unique.params[0]
    }
    
    @Readonly fun hasCreateOneImprovementUnique() = improvementToCreate != null

    @Readonly
    // Only the name can be cached across rulesets.
    // The improvement itself CANNOT be cached because it's ruleset-dependent.
    private fun getImprovementToCreate(ruleset: Ruleset): TileImprovement? {
        if (improvementToCreate == null) return null
        return ruleset.tileImprovements[improvementToCreate]
    }
    
    @Readonly
    fun getImprovementToCreate(ruleset: Ruleset, civInfo: Civilization): TileImprovement? {
        val improvement = getImprovementToCreate(ruleset) ?: return null
        return civInfo.getEquivalentTileImprovement(improvement)
    }

    @Readonly fun isSellable() = !isAnyWonder() && !hasUnique(UniqueType.Unsellable)

    @Readonly
    override fun getResourceRequirementsPerTurn(state: GameContext?): Counter<String> {
        val uniques = getMatchingUniques(UniqueType.ConsumesResources,
            state ?: GameContext.EmptyState)
        if (uniques.none() && requiredResource == null) return Counter.ZERO
        
        val resourceRequirements = Counter<String>()
        if (requiredResource != null) resourceRequirements[requiredResource!!] = 1
        for (unique in uniques)
            resourceRequirements.add(unique.params[1], unique.params[0].toInt())
        return resourceRequirements
    }
}
