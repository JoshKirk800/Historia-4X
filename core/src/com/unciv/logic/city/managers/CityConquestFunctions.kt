package com.unciv.logic.city.managers

import com.unciv.logic.automation.P6Counters

import com.unciv.Constants
import com.unciv.GUI
import com.unciv.logic.automation.diplomacy.DiplomacyEvents
import com.unciv.logic.battle.Battle
import com.unciv.logic.city.City
import com.unciv.logic.city.City.Companion.NO_ID
import com.unciv.logic.city.City.Companion.pseudoRandomId
import com.unciv.logic.city.CityFlags
import com.unciv.logic.city.CityFocus
import com.unciv.logic.city.PurchaseCooldowns
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.InstantYields
import com.unciv.logic.civilization.NotificationCategory
import com.unciv.logic.civilization.NotificationIcon
import com.unciv.logic.civilization.TileAcquisition
import com.unciv.logic.civilization.diplomacy.CityStateInfluence
import com.unciv.logic.civilization.diplomacy.DiplomacyFlags
import com.unciv.logic.civilization.diplomacy.DiplomacyManager
import com.unciv.logic.civilization.diplomacy.DiplomaticStatus
import com.unciv.logic.civilization.managers.InfluenceLevel
import com.unciv.logic.map.mapunit.UnitPromotions
import com.unciv.logic.trade.TradeLogic
import com.unciv.logic.trade.TradeOffer
import com.unciv.logic.trade.TradeOfferType
import com.unciv.models.ModConstants
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.UniqueTriggerActivation
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.ui.components.extensions.toPercent
import com.unciv.utils.withItem
import com.unciv.utils.withoutItem
import yairm210.purity.annotations.Readonly
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Helper class for containing 200 lines of "how to move cities between civs" */
class CityConquestFunctions(val city: City) {
    companion object {
        const val MINOR_FRIENDSHIP_AT_WAR = -60f
        const val MINOR_LIBERATION_FRIENDSHIP = 105f

        /**
         *  The citizens a conquered city has left with `conquestLikeVp` (CvPlayer::acquireCity, "Slaughtering time!"): the share of [population] kept is
         *  [ModConstants.ConquestConstants.capturePopulationPercent] (at most 100) plus the part of what is lost that [influenceReduction] gives back
         *  (`reduction * (100 - kept) / 100`, integer division), the result is `population * kept / 100` rounded down and at least 1.
         */
        @Readonly
        fun retainedPopulationLikeVp(population: Int, influenceReduction: Int, constants: ModConstants.ConquestConstants): Int {
            var percentRetained = min(constants.capturePopulationPercent, 100)
            percentRetained += influenceReduction * (100 - percentRetained) / 100
            return max(1, population * percentRetained / 100)
        }

        /**
         *  CvPlayerCulture::GetInfluenceCityConquestReduction: the value of the influence [level] of the conqueror over a major old owner (`null`: the old owner is no major
         *  civilization or not met, Unknown: 0) plus `BALANCE_CONQUEST_REDUCTION_BOOST`, limited to 0 until 100.
         */
        @Readonly
        fun influenceReductionLikeVp(level: InfluenceLevel?, constants: ModConstants.ConquestConstants): Int {
            val byLevel = when (level) {
                InfluenceLevel.Exotic -> constants.influenceReductionExotic
                InfluenceLevel.Familiar -> constants.influenceReductionFamiliar
                InfluenceLevel.Popular -> constants.influenceReductionPopular
                InfluenceLevel.Influential -> constants.influenceReductionInfluential
                InfluenceLevel.Dominant -> constants.influenceReductionDominant
                InfluenceLevel.Unknown, null -> 0
            }
            return (byLevel + constants.conquestReductionBoost).coerceIn(0, 100)
        }

        /**
         *  The health a conquered city has with `conquestLikeVp` (CvPlayer::acquireCity, `setDamage(iBattleDamage)` after the buildings are in): the damage it had
         *  ([damageBeforeCapture]) is kept up to [ModConstants.ConquestConstants.cityCaptureDamagePercent] of [maxHealth] (the new maximum, rounded down) and always
         *  leaves 1 hit point.
         */
        @Readonly
        fun capturedCityHealthLikeVp(maxHealth: Int, damageBeforeCapture: Int, constants: ModConstants.ConquestConstants): Int {
            var maximumDamage = maxHealth * constants.cityCaptureDamagePercent / 100
            if (maximumDamage >= maxHealth) maximumDamage = max(0, maxHealth - 1)
            return maxHealth - min(damageBeforeCapture, maximumDamage)
        }
    }

    /**
     *  CvPlayerCulture::GetInfluenceCityConquestReduction with `conquestLikeVp`: the percent by which tourism over [conqueredCiv] gives back citizens and takes off resistance.
     *  The level's value of [ModConstants.ConquestConstants] if [conqueredCiv] is a major civilization and [conqueringCiv] has met it (Unknown and not met: 0), plus
     *  `conquestReductionBoost`, within 0 to 100. Reads the authoritative [com.unciv.logic.civilization.managers.CultureManager.getInfluenceLevel].
     */
    @Readonly
    private fun getInfluenceReductionLikeVp(conqueringCiv: Civilization, conqueredCiv: Civilization): Int {
        val constants = city.civ.gameInfo.ruleset.modOptions.constants.conquestConstants
        val level = if (conqueredCiv.isMajorCiv) conqueringCiv.culture.getInfluenceLevel(conqueredCiv) else null
        return influenceReductionLikeVp(level, constants)
    }

    private val tileBasedRandom = Random(city.getCenterTile().position.hashCode())

    @Readonly
    private fun getGoldForCapturingCity(conqueringCiv: Civilization): Int {
        val baseGold = 20 + 10 * city.population.population + tileBasedRandom.nextInt(40)
        val turnModifier = max(0, min(50, city.civ.gameInfo.turns - city.turnAcquired)) / 50f

        var cityModifier = 1f
        city.forEachMatchingUnique(UniqueType.GoldFromCapturingCity, city.state) { unique ->
            cityModifier *= unique.params[0].toPercent()
        }

        var conqueringCivModifier = 1f
        conqueringCiv.forEachMatchingUnique(UniqueType.GoldFromEncampmentsAndCities, conqueringCiv.state) { unique ->
            conqueringCivModifier *= unique.params[0].toPercent()
        }

        val goldPlundered = baseGold * turnModifier * cityModifier * conqueringCivModifier
        return goldPlundered.toInt()
    }

    /** VP resolves the recipient's class equivalent before checking eligibility and survival (V:CvPlayer.cpp:4162-4188, 4627-4649).
     * NeverCapture and the conquest event veto have no corresponding engine data. Explicit capture uniques remain mod rules. */
    private fun destroyBuildingsOnCaptureLikeVp(recipient: Civilization) {
        val constants = city.civ.gameInfo.ruleset.modOptions.constants.conquestConstants
        val keep = recipient.hasUnique(UniqueType.KeepConqueredBuildings)
        for (building in city.cityConstructions.getBuiltBuildings()) {
            if (P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_INSPECTED)
            if (building.hasUnique(UniqueType.IndicatesCapital, city.state) ||
                building.hasUnique(UniqueType.MovesToNewCapital, city.state)) {
                if (P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_RETAINED)
                continue
            }
            val equivalent = recipient.getEquivalentBuilding(building)
            val maxed = equivalent.getMatchingUniques(UniqueType.MaxNumberBuildable, GameContext.EmptyState).any { unique ->
                recipient.cities.count {
                    it.cityConstructions.containsBuildingOrEquivalent(equivalent.name) ||
                        it.cityConstructions.isBeingConstructedOrEnqueued(equivalent.name)
                } >= unique.params[0].toInt()
            }
            if (equivalent.isNationalWonder || maxed || building.hasUnique(UniqueType.DestroyedWhenCityCaptured) ||
                equivalent.hasUnique(UniqueType.DestroyedWhenCityCaptured)) {
                if (P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_REMOVED)
                city.cityConstructions.removeBuilding(building)
                continue
            }
            if (equivalent.isWonder || building.hasUnique(UniqueType.NotDestroyedWhenCityCaptured) ||
                equivalent.hasUnique(UniqueType.NotDestroyedWhenCityCaptured) || keep) {
                if (P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_RETAINED)
                continue
            }
            val survival = equivalent.getMatchingUniques(UniqueType.SurvivesCityCaptureChance, GameContext.IgnoreConditionals)
                .firstOrNull()?.let { it.params[0].toInt() } ?: constants.buildingSurvivalPercent
            if (tileBasedRandom.nextInt(100) >= survival) {
                if (P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_REMOVED)
                city.cityConstructions.removeBuilding(building)
            } else if (P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_RETAINED)
        }
    }

    private fun destroyBuildingsOnCapture() {
        val conquest = city.civ.gameInfo.ruleset.modOptions.constants.takeIf { it.conquestLikeVp }?.conquestConstants
        // Possibly remove other buildings
        for (building in city.cityConstructions.getBuiltBuildings()) {
            when {
                building.hasUnique(UniqueType.NotDestroyedWhenCityCaptured) || building.isWonder -> continue
                building.hasUnique(UniqueType.IndicatesCapital, city.state) -> continue // Palace needs to stay a just a bit longer so moveToCiv isn't confused
                building.hasUnique(UniqueType.MovesToNewCapital, city.state) -> continue // Will move to the civ's new capital
                building.hasUnique(UniqueType.DestroyedWhenCityCaptured) ->
                    city.cityConstructions.removeBuilding(building)
                // CvPlayer::IsValidBuildingForPlayer: a roll of 1-100 up to the building's ConquestProb keeps it
                conquest != null -> {
                    val survival = building.getMatchingUniques(UniqueType.SurvivesCityCaptureChance, GameContext.IgnoreConditionals)
                        .firstOrNull()?.let { it.params[0].toInt() } ?: conquest.buildingSurvivalPercent
                    if (tileBasedRandom.nextInt(100) >= survival) city.cityConstructions.removeBuilding(building)
                }
                // Regular buildings have a 34% chance of removal
                tileBasedRandom.nextInt(100) < 34 -> city.cityConstructions.removeBuilding(building)
            }
        }
    }

    private fun removeAutoPromotion() {
        city.unitShouldUseSavedPromotion = HashMap<String, Boolean>()
        city.unitToPromotions = HashMap<String, UnitPromotions>()
    }

    private fun removeBuildingsOnMoveToCiv(oldFreeBuildings: Set<String>?) {
        // The compatibility path retains its historical recipient-based cleanup.
        for (building in oldFreeBuildings ?: city.civ.civConstructions.getFreeBuildingNames(city)) {
            city.cityConstructions.removeBuilding(building)
        }
        city.cityConstructions.freeBuildingsProvidedFromThisCity.clear()

        for (building in city.cityConstructions.getBuiltBuildings()) {
            // Remove national wonders
            if (building.isNationalWonder && !building.hasUnique(UniqueType.NotDestroyedWhenCityCaptured))
                city.cityConstructions.removeBuilding(building)

            // Check if we exceed MaxNumberBuildable for any buildings
            building.forEachMatchingUnique(UniqueType.MaxNumberBuildable, GameContext.EmptyState) { unique ->
                if (city.civ.cities
                        .count {
                            it.cityConstructions.containsBuildingOrEquivalent(building.name)
                                || it.cityConstructions.isBeingConstructedOrEnqueued(building.name)
                        } >= unique.params[0].toInt()
                ) {
                    // For now, just destroy in new city. Even if constructing in own cities
                    city.cityConstructions.removeBuilding(building)
                }
            }
        }
    }

    /** Function for stuff that should happen on any capture, be it puppet, annex or liberate.
     * Stuff that should happen any time a city is moved between civs, so also when trading,
     * should go in `this.moveToCiv()`, which is called by `this.conquerCity()`.
     */
    private fun conquerCity(conqueringCiv: Civilization, conqueredCiv: Civilization, receivingCiv: Civilization) {
        city.espionage.removeAllPresentSpies(SpyFleeReason.CityCaptured)

        // Gain gold for plundering city
        val goldPlundered = getGoldForCapturingCity(conqueringCiv)
        conqueringCiv.addGold(goldPlundered)
        conqueringCiv.addNotification("Received [$goldPlundered] Gold for capturing [${city.name}]",
            city.getCenterTile().position, NotificationCategory.General, NotificationIcon.Gold)

        val reconqueredCityWhileStillInResistance = city.previousOwner == receivingCiv.civID && city.isInResistance()
        // Tourism makes a conquest gentler, as it makes the people of the city see the conqueror as one of their own (CvPlayer::acquireCity)
        val constants = city.civ.gameInfo.ruleset.modOptions.constants
        val conquestVp = constants.conquestLikeVp
        val influenceReduction =
            if (conquestVp) getInfluenceReductionLikeVp(conqueringCiv, conqueredCiv)
            else conqueringCiv.culture.getConquestReductionPercent(conqueredCiv)
        // CvPlayer::acquireCity: the slaughter has exceptions, judged on the city as it is taken: the conqueror founded it, it was a barbarian city, it was in resistance
        val slaughter = !city.isInResistance() && !conqueredCiv.isBarbarian && city.foundingCivObject != conqueringCiv
        val populationBeforeCapture = city.population.population
        // CvPlayer::acquireCity keeps the damage the city had (CvCity::getDamage), CvCity::setDamage is called after the buildings are in
        val damageBeforeCapture = (city.getMaxHealth() - city.health).coerceAtLeast(0)
        // CvPlayer::acquireCity checks whether the conqueror has ever owned this city before
        // transferring it; trades and earlier conquests count as ownership too.
        if (conqueringCiv.hasUnique(UniqueType.TechnologyFromConqueringCity) &&
            conqueringCiv.civID !in city.everOwnedBy &&
            city.foundingCivObject != conqueringCiv &&
            city.previousOwner != conqueringCiv.civID &&
            conqueredCiv != conqueringCiv
        ) {
            var cheapestCost = Int.MAX_VALUE
            val cheapest = ArrayList<String>()
            for (tech in conqueringCiv.gameInfo.ruleset.technologies.values) {
                if (tech.cost > cheapestCost || !conqueredCiv.tech.isResearched(tech.name) ||
                    !conqueringCiv.tech.canBeResearched(tech.name)) continue
                if (tech.cost < cheapestCost) {
                    cheapestCost = tech.cost
                    cheapest.clear()
                }
                cheapest.add(tech.name)
            }
            if (cheapest.isNotEmpty()) {
                val rng = conqueringCiv.state.stateBasedRandom("CityConquestFunctions.technologyFromConquest", city.location.hashCode())
                val techName = cheapest.random(rng)
                conqueringCiv.tech.noTradeTechnologies.add(techName)
                conqueringCiv.tech.addTechnology(techName)
            }
        }


        if (constants.keepConqueredBuildingsLikeVp) {
            if (P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_ENTRIES)
            destroyBuildingsOnCaptureLikeVp(receivingCiv)
        } else destroyBuildingsOnCapture()

        city.moveToCiv(receivingCiv)
        // CvPlayer::acquireCity: the old owner is "killed" when this was its last city, whatever becomes of its units
        if (conqueredCiv.cities.isEmpty()) DiplomacyEvents.onLastCityTaken(receivingCiv, conqueredCiv)

        Battle.destroyIfDefeated(conqueredCiv, conqueringCiv, city.location.toHexCoord())

        if (!conquestVp) city.health = city.getMaxHealth() / 2 // I think that cities recover to half health when conquered?
        city.avoidGrowth = false // reset settings
        city.setCityFocus(CityFocus.NoFocus) // reset settings
        if (conquestVp) {
            val retained = if (slaughter) retainedPopulationLikeVp(populationBeforeCapture, influenceReduction, constants.conquestConstants) else populationBeforeCapture
            if (retained < city.population.population) city.population.addPopulation(retained - city.population.population)
            city.health = capturedCityHealthLikeVp(city.getMaxHealth(), damageBeforeCapture, constants.conquestConstants)
        } else if (city.population.population > 1)
            city.population.addPopulation(-(1 + city.population.population / 4) * (100 - influenceReduction) / 100) // so from 2-4 population, remove 1, from 5-8, remove 2, etc.
        city.reassignAllPopulation()

        // CvPlayer::acquireCity: the reduction by tourism counts for resistance only between two major civilizations
        val resistanceReduction = if (conquestVp && !(conqueringCiv.isMajorCiv && conqueredCiv.isMajorCiv)) 0 else influenceReduction
        val resistanceTurns = if (conquestVp) max(getResistanceTurns(resistanceReduction), 1) else getResistanceTurns(influenceReduction)
        if (!reconqueredCityWhileStillInResistance && city.foundingCivObject != receivingCiv && resistanceTurns > 0) {
            // add resistance
            // I checked, and even if you puppet there's resistance for conquering
            city.setFlag(CityFlags.Resistance, resistanceTurns)
        } else {
            // reconquering or liberating city in resistance so eliminate it
            city.removeFlag(CityFlags.Resistance)
        }

        conqueredCiv.forEachTriggeredUnique(UniqueType.TriggerUponLosingCity, GameContext(civInfo = conqueredCiv), ignoreCities = false) { unique ->
            UniqueTriggerActivation.triggerUnique(unique, civInfo = conqueredCiv)
        }
    }


    /**
     *  The turns of resistance a conquered city has (CvPlayer::acquireCity, V:CvPlayer.cpp:4463-4470): its population, which tourism influence over the
     *  old owner reduces by [influenceReduction] percent. With [com.unciv.models.ModConstants.cityNeedsLikeVp] only population x 2 / 3 of it
     *  (the numerator and denominator are [com.unciv.models.ModConstants.NeedsConstants.resistanceTurnsPopulationNumerator] and
     *  `...Denominator`), reduced the same way, and at least 1 whatever the reduction.
     */
    @Readonly
    private fun getResistanceTurns(influenceReduction: Int): Int {
        val constants = city.civ.gameInfo.ruleset.modOptions.constants
        if (!constants.cityNeedsLikeVp)
            return city.population.population * (100 - influenceReduction) / 100
        val needs = constants.needs
        val turns = city.population.population * needs.resistanceTurnsPopulationNumerator / needs.resistanceTurnsPopulationDenominator
        return max(turns * (100 - influenceReduction) / 100, 1)
    }

    /** This happens when we either puppet OR annex, basically whenever we conquer a city and don't liberate it */
    fun puppetCity(conqueringCiv: Civilization) {
        val oldCiv = city.civ

        // must be before moving the city to the conquering civ,
        // so the repercussions are properly checked
        diplomaticRepercussionsForConqueringCity(oldCiv, conqueringCiv)

        conquerCity(conqueringCiv, oldCiv, conqueringCiv)
        makePuppet()
        city.cityStats.update()

        // CvPlayer::acquireCity: INSTANT_YIELD_TYPE_F_CONQUEST pays Vox Populi's traits for each tile of the conquered city by its terrain
        // (CountAllOwnedTerrain), in the capital's pass; that is the city it is credited to
        if (InstantYields.hasHandlers(conqueringCiv, UniqueType.TriggerUponAcquiringTile)) {
            val creditedCity = conqueringCiv.getCapital() ?: city
            for (cityTile in city.getTiles().toList()) InstantYields.tileAcquired(creditedCity, cityTile, TileAcquisition.Conquest)
        }
    }

    private fun makePuppet(){
        city.isPuppet = true
        // The city could be producing something that puppets shouldn't, like units
        city.cityConstructions.removeAll()
    }

    /**
     *  CvCity::DoAnnex: with [com.unciv.models.ModConstants.cityNeedsLikeVp] a city in resistance has half of the turns it has left taken off,
     *  rounded down (V:CvCity.cpp:19604-19609), so one turn is still one turn.
     */
    fun annexCity() {
        val constants = city.civ.gameInfo.ruleset.modOptions.constants
        if (constants.cityNeedsLikeVp && constants.needs.annexHalvesResistance && city.isInResistance()) {
            val turnsLeft = city.getFlag(CityFlags.Resistance)
            city.setFlag(CityFlags.Resistance, turnsLeft - turnsLeft / 2)
        }
        city.isPuppet = false
        if (!city.isInResistance()) city.shouldReassignPopulation = true
        city.avoidGrowth = false
        city.setCityFocus(CityFocus.NoFocus)
        city.cityStats.update()
        GUI.setUpdateWorldOnNextRender()
    }

    private fun diplomaticRepercussionsForConqueringCity(oldCiv: Civilization, conqueringCiv: Civilization) {
        // How can you conquer a city but not know the civ you conquered it from?!
        // I don't know either, but some of our players have managed this, and crashed their game!
        if (!conqueringCiv.knows(oldCiv))
            conqueringCiv.diplomacyFunctions.makeCivilizationsMeet(oldCiv)

        // What the diplomacy AIs make of it (CvPlayer::acquireCity: war damage, warmonger penalties)
        DiplomacyEvents.onCityConquered(conqueringCiv, oldCiv, city)
    }

    fun liberateCity(conqueringCiv: Civilization) {
        if (city.foundingCivObject == null) { // this should never happen but just in case...
            this.puppetCity(conqueringCiv)
            this.annexCity()
            return
        }

        val foundingCiv = city.foundingCivObject!!
        val oldCiv = city.civ

        diplomaticRepercussionsForLiberatingCity(conqueringCiv, oldCiv)

        conquerCity(conqueringCiv, oldCiv, foundingCiv)

        if (foundingCiv.cities.size == 1) {
            // Resurrection!
            val capitalCityIndicator = conqueringCiv.capitalCityIndicator(city)
            if (capitalCityIndicator != null) city.cityConstructions.addBuilding(capitalCityIndicator)
            for (civ in city.civ.gameInfo.civilizations) {
                if (civ == foundingCiv || civ == conqueringCiv) continue // don't need to notify these civs
                when {
                    civ.knows(conqueringCiv) && civ.knows(foundingCiv) ->
                        civ.addNotification("[$conqueringCiv] has liberated [$foundingCiv]", NotificationCategory.Diplomacy, foundingCiv.civName, NotificationIcon.Diplomacy, conqueringCiv.civName)
                    civ.knows(conqueringCiv) && !civ.knows(foundingCiv) ->
                        civ.addNotification("[$conqueringCiv] has liberated [an unknown civilization]", NotificationCategory.Diplomacy, NotificationIcon.Diplomacy, conqueringCiv.civName)
                    !civ.knows(conqueringCiv) && civ.knows(foundingCiv) ->
                        civ.addNotification("[An unknown civilization] has liberated [$foundingCiv]", NotificationCategory.Diplomacy, NotificationIcon.Diplomacy, foundingCiv.civName)
                    else -> continue
                }
            }
        }
        city.isPuppet = false
        city.cityStats.update()

        // Move units out of the city when liberated
        for (unit in city.getCenterTile().getUnits().toList())
            unit.movement.teleportToClosestMoveableTile()
        for (unit in city.getTiles().flatMap { it.getUnits() }.toList())
            if (!unit.movement.canPassThrough(unit.currentTile))
                unit.movement.teleportToClosestMoveableTile()

    }


    private fun diplomaticRepercussionsForLiberatingCity(conqueringCiv: Civilization, conqueredCiv: Civilization) {
        val foundingCiv = city.foundingCivObject!!
        // What the diplomacy AIs make of it (CvPlayer::DoLiberatePlayer: liberated cities, resurrection, warmonger negated)
        DiplomacyEvents.onCityLiberated(conqueringCiv, foundingCiv, city, receiverWasAlive = !foundingCiv.isDefeated())

        if (foundingCiv.isMajorCiv) {
            if (foundingCiv.isDefeated()) { // resurrected civ
                for (diploManager in foundingCiv.diplomacy.values) {
                    if (diploManager.diplomaticStatus == DiplomaticStatus.War)
                        diploManager.makePeace()

                    // Clear all diplomatic flags and modifiers to prevent asymmetry after resurrection
                    // The defeated civ's flags were frozen while other civs' flags continued to expire
                    // Perhaps some of this needs more dedicated treatment but it's a pretty rare case anyway
                    //   so I think starting from scratch is a good way to go 
                    diploManager.flagsCountdown.clear()
                    diploManager.otherCivDiplomacy().flagsCountdown.clear()
                    diploManager.diplomaticModifiers.clear()
                    diploManager.otherCivDiplomacy().diplomaticModifiers.clear()
                }
            }

            // In order to get "plus points" in Diplomacy, you have to establish diplomatic relations if you haven't yet
            foundingCiv.getDiplomacyManagerOrMeet(conqueringCiv)
            val openBordersTrade = TradeLogic(foundingCiv, conqueringCiv)
            openBordersTrade.currentTrade.ourOffers.add(TradeOffer(Constants.openBorders, TradeOfferType.Agreement, speed = conqueringCiv.gameInfo.speed))
            openBordersTrade.acceptTrade()
        } else {
            // Liberating a city state gives a large amount of influence, and peace
            // as per discussion in #15226 
            val diplomacy = foundingCiv.getDiplomacyManagerOrMeet(conqueringCiv)
            val modConstants = conqueringCiv.gameInfo.ruleset.modOptions.constants
            if (modConstants.cityStateInfluenceLikeVp) {
                liberateCityStateLikeVp(conqueringCiv, conqueredCiv, foundingCiv, diplomacy)
            } else {
                val maxOtherInfluence = foundingCiv.diplomacy.values
                    .filter { it.otherCiv != conqueringCiv && it.otherCiv.isMajorCiv && it.otherCiv.isAlive() }
                    .fold(MINOR_FRIENDSHIP_AT_WAR) { a, b -> a.coerceAtLeast(b.getInfluence()) }
                val liberatorOldInfluence = diplomacy.getInfluence()
                val liberatorNewInfluence = maxOtherInfluence.coerceAtLeast(liberatorOldInfluence)
                    .plus(MINOR_LIBERATION_FRIENDSHIP)
                    .coerceAtLeast(60f)  // TODO that should be a const val, hardcoded in several places
                diplomacy.setInfluence(liberatorNewInfluence)
            }
            // Peace with anyone else the city state is stuck at war with
            // Note that currently, a liberated city state does NOT automatically declare war against other civs 
            //   the liberator may be at war with - if it just returned to life it's weird to have it immediately 
            //   be at war, IMO, even if it will autojoin any wars declared from here on as per regular ally rules
            val civsToMakePeaceWith = foundingCiv.diplomacy.values
                .filter { it.diplomaticStatus == DiplomaticStatus.War && it.otherCiv.isAlive() }
                .map { it.otherCiv }
            for (civ in civsToMakePeaceWith) {
                val tradeLogic = TradeLogic(foundingCiv, civ)
                tradeLogic.currentTrade.ourOffers.add(TradeOffer(Constants.peaceTreaty, TradeOfferType.Treaty, speed = conqueringCiv.gameInfo.speed))
                tradeLogic.currentTrade.theirOffers.add(TradeOffer(Constants.peaceTreaty, TradeOfferType.Treaty, speed = conqueringCiv.gameInfo.speed))
                tradeLogic.acceptTrade()
            }
        }
    }


    /**
     *  CvMinorCivAI::DoLiberationByMajor (V:CvMinorCivAI.cpp:11878-11965) and CvPlayer::DoLiberatePlayer (V:CvPlayer.cpp:8968): the city-state forgives [liberator], the civilization that
     *  held the city ([conqueror]) is at war value with it, from the barbarians all the others start again from 0; the liberator's influence is worked out by
     *  [CityStateInfluence.liberationInfluenceTimes100], its resting point rises by a hundred and the turn is kept (it lowers a tribute's score for a while)
     */
    private fun liberateCityStateLikeVp(liberator: Civilization, conqueror: Civilization, cityState: Civilization, diplomacy: DiplomacyManager) {
        val constants = liberator.gameInfo.ruleset.modOptions.constants.cityStateInfluence
        diplomacy.removeFlag(DiplomacyFlags.WaryOf)
        diplomacy.removeFlag(DiplomacyFlags.JerkTurns)
        val fromBarbarians = conqueror.isBarbarian
        var highestOther = (MINOR_FRIENDSHIP_AT_WAR * 100).toInt()
        for (other in cityState.diplomacy.values.filter { it.otherCiv != liberator && it.otherCiv.isMajorCiv }) {
            if (other.otherCiv == conqueror) other.setInfluence(MINOR_FRIENDSHIP_AT_WAR)
            else if (fromBarbarians) other.setInfluence(0f)
            highestOther = maxOf(highestOther, (other.influence * 100).toInt())
        }
        val new = CityStateInfluence.liberationInfluenceTimes100(constants, highestOther, (diplomacy.influence * 100).toInt(), liberator.getEraNumber(), fromBarbarians)
        diplomacy.setInfluence(new / 100f)
        diplomacy.restingPointChange += constants.liberationRestingPoint
        cityState.turnLiberated = liberator.gameInfo.turns
    }

    fun moveToCiv(newCiv: Civilization) {
        val oldCiv = city.civ
        val oldFreeBuildings = if (oldCiv.gameInfo.ruleset.modOptions.constants.keepConqueredBuildingsLikeVp) {
            if (P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_FREE_SNAPSHOTS)
            oldCiv.civConstructions.getFreeBuildingNames(city)
        } else null

        // Routes from and to a city that changes hands end
        oldCiv.tradeRoutes.clearRoutesOfCity(city)

        // Remove/relocate palace for old Civ - need to do this BEFORE we move the cities between
        //  civs so the capitalCityIndicator recognizes the unique buildings of the conquered civ
        if (city.isCapital()) oldCiv.moveCapitalToNextLargest(city)

        oldCiv.cities = oldCiv.cities.withoutItem(city)
        newCiv.cities = newCiv.cities.withItem(city)
        city.addTimeOwnedBy(newCiv.civID)
        city.everOwnedBy.add(oldCiv.civID)
        city.everOwnedBy.add(newCiv.civID)
        city.civ = newCiv
        city.id = if (city.id != NO_ID) city.id else pseudoRandomId(newCiv)
        city.state = GameContext(city)
        city.hasJustBeenConquered = false
        city.turnAcquired = city.civ.gameInfo.turns
        city.previousOwner = oldCiv.civID
        // The new owner starts with no progress toward Great People: CvPlayer::acquireCity makes a new city and does not copy it
        city.greatPersonProgress.clear()
        // Likewise the new city's CvCityStrategyAI starts without strategies or specialization
        city.ai.reset()
        // ... and without the investments in its buildings (CvCity::m_abBuildingInvestment) and the cooldowns of its purchases
        city.cityConstructions.investedBuildings.clear()
        city.purchaseCooldowns = PurchaseCooldowns()

        // now that the tiles have changed, we need to reassign population
        for (tile in city.getWorkedTiles().filter { it.position !in city.tiles }.toList()) {
            city.stopWorkingTile(tile)
            city.population.autoAssignPopulation()
        }

        // Stop WLTKD if it's still going
        city.resetWLTKD()

        // Remove their free buildings from this city and remove free buildings provided by the city from their cities
        removeBuildingsOnMoveToCiv(oldFreeBuildings)

        // Remove auto promotion from city that is being moved
        removeAutoPromotion()

        // catch-all - should ideally not happen as we catch the individual cases with an appropriate notification
        city.espionage.removeAllPresentSpies(SpyFleeReason.Other)


        // Place palace for newCiv if this is the only city they have.
        if (newCiv.cities.size == 1) newCiv.moveCapitalTo(city, null)

        // Add our free buildings to this city and add free buildings provided by the city to other cities
        city.civ.civConstructions.tryAddFreeBuildings()

        city.isBeingRazed = false

        // Transfer unique buildings
        for (building in city.cityConstructions.getBuiltBuildings()) {
            val civEquivalentBuilding = newCiv.getEquivalentBuilding(building)
            if (building != civEquivalentBuilding) {
                if (oldFreeBuildings != null && P6Counters.enabled) P6Counters.hit(P6Counters.CONQUEST_EQUIVALENTS)
                city.cityConstructions.removeBuilding(building)
                city.cityConstructions.addBuilding(civEquivalentBuilding)
            }
        }

        // The new owner's units gain the free promotion of a building it acquires: CvPlayer::acquireCity re-adds each building through
        // SetNumRealBuildingTimed (V:CvPlayer.cpp:4186), which reaches CvPlayer::processBuilding and ChangeFreePromotionCount (V:CvPlayer.cpp:16130-16133, 40185-40216)
        for (building in city.cityConstructions.getBuiltBuildings()) {
            for (unique in building.getMatchingUniques(UniqueType.VpCombatClassesGainPromotion, city.state))
                UniqueTriggerActivation.triggerUnique(unique, newCiv, city, triggerNotificationText = "due to acquiring [${building.name}]")
        }

        if (city.civ.gameInfo.isReligionEnabled()) city.religion.removeUnknownPantheons()

        if (newCiv.hasUnique(UniqueType.MayNotAnnexCities)) makePuppet()

        // The works of buildings that did not survive go to the new owner
        city.greatWorks.rehome()

        city.tryUpdateRoadStatus()
        city.cityStats.update()

        // Update proximity rankings
        city.civ.updateProximity(oldCiv, oldCiv.updateProximity(city.civ))

        // Update history
        city.getTiles().forEach { tile ->
            tile.history.recordTakeOwnership(tile)
        }

        city.resetDisabledConstructions()
        city.resetSpecialistsControl()

        newCiv.cache.updateOurTiles()
        oldCiv.cache.updateOurTiles()
        if (oldCiv.isCityState || newCiv.isCityState)
            city.getTiles().filter {
                it.improvementBuilder.isNotEmpty() &&
                    it.tileImprovement?.hasUnique(UniqueType.SiphonsLuxuriesFromCityState) == true
            }.distinctBy { it.improvementBuilder }
                .forEach { it.updateFeitoriaBuilderResources(it.improvementBuilder) }

        // Policies such as Iron Curtain grant their free building on every acquisition, not only on conquest (CvPlayer.cpp:2340-2356, in acquireCity)
        newCiv.forEachTriggeredUnique(UniqueType.TriggerUponAcquiringCity, GameContext(civInfo = newCiv, city = city), ignoreCities = false) { unique ->
            UniqueTriggerActivation.triggerUnique(unique, newCiv, city, triggerNotificationText = "due to acquiring [${city.name}]")
        }
    }

}
