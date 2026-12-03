package com.unciv.models.ruleset.unit

import com.unciv.logic.automation.P6Counters
import com.unciv.logic.automation.diplomacy.WarDamageAi
import com.unciv.logic.city.City
import com.unciv.logic.city.PurchaseRules
import com.unciv.logic.city.ResourceProductionModifiers
import com.unciv.logic.civilization.Civilization
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.stats.Stat
import com.unciv.ui.components.extensions.toPercent
import yairm210.purity.annotations.Readonly

class BaseUnitCost(val baseUnit: BaseUnit) {

    @Readonly
    fun getProductionCost(civInfo: Civilization, city: City?): Int {
        var productionCost = baseUnit.cost.toFloat()

        val stateForConditionals = city?.state ?: civInfo.state
        // GetGenericUnitProductionCost (V:CvGameCoreUtils.cpp:1296-1304, V: is ref/vp-5.4.8/CvGameCoreDLL_Expansion2/): the owner's era number in the original's count less one, when above 0
        val erasAfterSecond = civInfo.getAiEraNumber() - 1
        if (erasAfterSecond > 0)
            for (unique in baseUnit.getMatchingUniques(UniqueType.CostIncreasesPerEraAfterSecond, stateForConditionals))
                productionCost += erasAfterSecond * unique.params[0].toInt()

        for (unique in baseUnit.getMatchingUniques(UniqueType.CostIncreasesPerCity, stateForConditionals))
            productionCost += civInfo.cities.size * unique.params[0].toInt()

        for (unique in baseUnit.getMatchingUniques(UniqueType.CostIncreasesWhenBuilt, stateForConditionals))
            productionCost += civInfo.civConstructions.builtItemsWithIncreasingCost[baseUnit.name] * unique.params[0].toInt()

        for (unique in baseUnit.getMatchingUniques(UniqueType.CostPercentageChange, stateForConditionals))
            productionCost *= unique.params[0].toPercent()

        // CvPlayer::getProductionNeeded: no handicap for a human (the handicap's unit cost percentage is for the gold maintenance of units)
        // A city state also has the AI percentage and era factor of the difficulty, the barbarians do not (CvPlayer::getProductionNeeded)
        if (civInfo.isCityState)
            productionCost *= 1.5f
        if (civInfo.receivesAiHandicap())
            productionCost *= civInfo.gameInfo.getDifficulty().aiUnitCostModifier * civInfo.getAiPerEraFactor()

        productionCost *= civInfo.gameInfo.speed.productionCostModifier
        // Spaceship parts are projects in the original game, which have their own percentage
        val startingEra = civInfo.gameInfo.getStartingEra()
        productionCost *= (if (baseUnit.hasUnique(UniqueType.AddInCapital)) startingEra.createPercent else startingEra.trainPercent) / 100f
        // What the city has (Ivory against siege units) comes last (CvCity::getProductionNeeded(UnitTypes), V:CvCity.cpp:11422-11452)
        return if (city == null) productionCost.toInt() else ResourceProductionModifiers.unitCost(city, baseUnit, productionCost.toInt())
    }


    /** Contains only unit-specific uniques that allow purchasing with stat */
    @Readonly
    fun canBePurchasedWithStat(city: City, stat: Stat): Boolean {
        val conditionalState = city.state

        if (city.getMatchingUniques(UniqueType.BuyUnitsIncreasingCost, conditionalState)
                    .any {
                        it.params[2] == stat.name
                                && baseUnit.matchesFilter(it.params[0], conditionalState)
                                && city.matchesFilter(it.params[3])
                    }
        ) return true

        if (city.getMatchingUniques(UniqueType.BuyUnitsByProductionCost, conditionalState)
                    .any { it.params[1] == stat.name && baseUnit.matchesFilter(it.params[0], conditionalState) }
        )
            return true

        if (city.getMatchingUniques(UniqueType.BuyUnitsWithStat, conditionalState)
                    .any {
                        it.params[1] == stat.name
                                && baseUnit.matchesFilter(it.params[0], conditionalState)
                                && city.matchesFilter(it.params[2])
                    }
        )
            return true

        if (city.getMatchingUniques(UniqueType.BuyUnitsForAmountStat, conditionalState)
                    .any {
                        it.params[2] == stat.name
                                && baseUnit.matchesFilter(it.params[0], conditionalState)
                                && city.matchesFilter(it.params[3])
                    }
        )
            return true

        return false
    }

    @Readonly
    fun getStatBuyCost(city: City, stat: Stat): Int? {
        var cost = baseUnit.getBaseBuyCost(city, stat)?.toDouble() ?: return null
        val conditionalState = city.state

        city.forEachMatchingUnique(UniqueType.BuyUnitsDiscount) { unique ->
            if (stat.name == unique.params[0] && baseUnit.matchesFilter(unique.params[1], conditionalState))
                cost *= unique.params[2].toPercent()
        }
        city.forEachMatchingUnique(UniqueType.BuyItemsDiscount) { unique ->
            if (stat.name == unique.params[0])
                cost *= unique.params[1].toPercent()
        }

        // CvCity::GetPurchaseCost, CvCity::GetFaithPurchaseCost: with Vox Populi's needs unhappiness makes a settler dearer by what it takes off its production
        if ((stat == Stat.Gold || stat == Stat.Faith) && city.civ.gameInfo.ruleset.modOptions.constants.cityNeedsLikeVp) {
            val surcharge = city.cityStats.needs.settlerPurchaseSurcharge(baseUnit)
            if (surcharge != 0) cost *= (100 + surcharge) / 100.0
        }

        // CvCity::GetPurchaseCost (V:CvCity.cpp:11874-11883), GetFaithPurchaseCost (12175-12184): a combat unit costs more by the war weariness (the combat test is CvCity's bCombat)
        val beforeWeariness = cost
        if ((stat == Stat.Gold || stat == Stat.Faith) && baseUnit.isCombatForVp()) {
            val increase = WarDamageAi.unitCostIncreasePercent(city.civ)
            // multiply first: 200 x 1.15 is 229.99999999999997 as a double and would be cut to 229, the source's 200 x 115 / 100 is 230
            if (increase > 0) cost = cost * (100 + increase) / 100.0
        }

        // GOLD_PURCHASE_VISIBLE_DIVISOR
        val divisor = PurchaseRules.visibleDivisor(city.civ.gameInfo.ruleset.modOptions.constants)
        val price = (cost / divisor).toInt() * divisor
        if (P6Counters.enabled && cost != beforeWeariness && price != (beforeWeariness / divisor).toInt() * divisor)
            P6Counters.hit(P6Counters.UNIT_COST_PRICE_CHANGED)
        return price
    }


    @Readonly
    fun getBaseBuyCosts(city: City, stat: Stat): Sequence<Float> {
        val conditionalState = city.state
        return sequence {
            yieldAll(city.getMatchingUniques(UniqueType.BuyUnitsIncreasingCost, conditionalState)
                .filter {
                    it.params[2] == stat.name
                            && baseUnit.matchesFilter(it.params[0], conditionalState)
                            && city.matchesFilter(it.params[3])
                }.map {
                    baseUnit.getCostForConstructionsIncreasingInPrice(
                        it.params[1].toInt(),
                        it.params[4].toInt(),
                        city.civ.civConstructions.boughtItemsWithIncreasingPrice[baseUnit.name]
                    ) * city.civ.gameInfo.speed.statCostModifiers[stat]!!
                }
            )
            yieldAll(city.getMatchingUniques(UniqueType.BuyUnitsByProductionCost, conditionalState)
                .filter { it.params[1] == stat.name && baseUnit.matchesFilter(it.params[0], conditionalState) }
                .map { (getProductionCost(city.civ, city) * it.params[2].toInt()).toFloat() }
            )

            if (city.getMatchingUniques(UniqueType.BuyUnitsWithStat, conditionalState)
                        .any {
                            it.params[1] == stat.name
                                    && baseUnit.matchesFilter(it.params[0], conditionalState)
                                    && city.matchesFilter(it.params[2])
                        }
            ) yield(city.civ.getEra().baseUnitBuyCost * city.civ.gameInfo.speed.statCostModifiers[stat]!!)

            yieldAll(city.getMatchingUniques(UniqueType.BuyUnitsForAmountStat, conditionalState)
                .filter {
                    it.params[2] == stat.name
                            && baseUnit.matchesFilter(it.params[0], conditionalState)
                            && city.matchesFilter(it.params[3])
                }.map { it.params[1].toInt() * city.civ.gameInfo.speed.statCostModifiers[stat]!! }
            )
        }
    }
}
