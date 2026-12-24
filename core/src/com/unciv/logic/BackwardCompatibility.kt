package com.unciv.logic

import com.unciv.Constants
import com.unciv.logic.city.CityConstructions
import com.unciv.logic.civilization.diplomacy.DiplomacyFlags
import com.unciv.logic.civilization.diplomacy.DiplomacyManager
import com.unciv.logic.civilization.managers.TechManager
import com.unciv.models.ruleset.ModOptions
import com.unciv.models.ruleset.PerpetualConstruction
import com.unciv.models.ruleset.Ruleset
import com.unciv.models.ruleset.unique.UniqueType
import yairm210.purity.annotations.Readonly

/**
 * Container for all temporarily used code managing transitions from deprecated elements to their replacements.
 *
 * Please place ***all*** such code here and call  it _only_ from [GameInfo.setTransients].
 * Functions are allowed to remain once no longer used if you think they might serve as template for
 * similar usecases in the future. Please comment sufficiently :)
 */
@Suppress("unused")  // as mentioned above
object BackwardCompatibility {

    /**
     * Mods can change, leading to things on the map that are no longer defined in the mod.
     * This function removes them so the game doesn't crash when it tries to access them.
     */
    fun GameInfo.removeMissingModReferences() {
        migrateBroadcastTowerQueues()
        migrateRenamedResourcesAndImprovements() // before anything is removed for not being in the ruleset
        renameCompletedPromotions() // old promotion names must survive missing-reference cleanup
        renameVpDuplicatePromotions()
        tileMap.removeMissingTerrainModReferences(ruleset)

        removeUnitsAndPromotions()
        removeMissingGreatPersonPoints()

        // Mod decided you can't repair things anymore - get rid of old pillaged improvements
        removeOldPillagedImprovements()
        removeMissingLastSeenImprovements()

        handleMissingReferencesForEachCity()

        removeTechAndPolicies()
        updateMissingStartingEra()
        removeMissingLeagueReferences()
        migrateCivID()
    }

    /** Preserve a tower already queued under the former Museum prerequisite; new queue entries still need an Opera House. */
    fun GameInfo.migrateBroadcastTowerQueues() {
        if (broadcastTowerQueueMigrated) return
        broadcastTowerQueueMigrated = true
        if (gameParameters.baseRuleset != com.unciv.models.metadata.BaseRuleset.Civ_V_BNW.fullName ||
            ruleset.buildings["Broadcast Tower"]?.requiredBuilding != "Opera House") return
        for (civ in civilizations) for (city in civ.cities) {
            val constructions = city.cityConstructions
            if ("Broadcast Tower" in constructions.constructionQueue &&
                "Museum" in constructions.builtBuildings && "Opera House" !in constructions.builtBuildings)
                constructions.legacyQueuedBuildingPrerequisites.add("Broadcast Tower")
        }
    }

    /** Slice T1 of `phaseE/vp-trade-plan.md` took the names of Vox Populi for these objects of Brave New World's ruleset (old name to new name) */
    private val renamedResources = mapOf("Spices" to "Cinnamon", "Gold Ore" to "Gold")
    private val renamedImprovements = mapOf("Terrace farm" to "Pata-Pata", "Trading post" to "Village", "Customs house" to "Town")

    /**
     * A save from before the renames of [renamedResources] and [renamedImprovements] names the old ones, and what a ruleset no longer has the game would remove from
     * the map. The renamed objects are those of the tiles, the improvements being built, the last improvements seen, the resource of a City-State and the offers
     * of deals and of trade requests. A ruleset that has the old name (the other base rulesets and mods do) or lacks the new one is not touched.
     */
    private fun GameInfo.migrateRenamedResourcesAndImprovements() {
        val resources = renamedResources.filter { (old, new) -> old !in ruleset.tileResources && new in ruleset.tileResources }
        val improvements = renamedImprovements.filter { (old, new) -> old !in ruleset.tileImprovements && new in ruleset.tileImprovements }
        if (resources.isEmpty() && improvements.isEmpty()) return

        for (tile in tileMap.values) tile.migrateRenamedObjects(resources, improvements)
        for (civ in civilizations) {
            for ((position, improvement) in civ.lastSeenImprovement.toList())
                improvements[improvement]?.let { civ.lastSeenImprovement[position] = it }
            civ.cityStateResource?.let { resources[it] }?.let { civ.cityStateResource = it }
            val trades = civ.diplomacy.values.flatMap { it.trades } + civ.tradeRequests.map { it.trade }
            for (trade in trades) for (offers in listOf(trade.ourOffers, trade.theirOffers))
                offers.replaceAll { offer -> resources[offer.name]?.let { offer.copy(name = it) } ?: offer }
        }
    }

    /** A mod that no longer has a resolution: the World Congress forgets it being proposed or in effect (and is gone if no resolution is left) */
    private fun GameInfo.removeMissingLeagueReferences() {
        val league = league ?: return
        if (ruleset.resolutions.isEmpty()) {
            this.league = null
            return
        }
        league.activeResolutions.removeAll { it.resolution !in ruleset.resolutions }
        league.proposals.removeAll { it.resolution !in ruleset.resolutions }
        league.lastResults.removeAll { it.resolution !in ruleset.resolutions }
    }

    fun GameInfo.migrateCivID() {
        for (civ in civilizations) {
            if (civ.civID == "") civ.civID = civ.civName
        }
    }
    fun GameInfoPreview.migrateCivID() {
        for (civ in civilizations) {
            if (civ.civID == "") civ.civID = civ.civName
        }
    }

    private fun GameInfo.updateMissingStartingEra() {
        if (gameParameters.startingEra in ruleset.eras) return
        gameParameters.startingEra = ruleset.eras.keys.first()
    }

    fun GameInfo.migrateGreatGeneralPools() {
        for (civ in civilizations) civ.greatPeople.run {
            if (pointsForNextGreatGeneral >= pointsForNextGreatGeneralCounter["Great General"]) {
                pointsForNextGreatGeneralCounter["Great General"] = pointsForNextGreatGeneral
            } else pointsForNextGreatGeneral = pointsForNextGreatGeneralCounter["Great General"]
        }
    }

    private fun GameInfo.removeUnitsAndPromotions() {
        for (tile in tileMap.values) {
            for (unit in tile.getUnits().toList()) {
                if (!ruleset.units.containsKey(unit.name)) tile.removeUnit(unit)

                for (promotion in unit.promotions.promotions.toList())
                    if (!ruleset.unitPromotions.containsKey(promotion))
                        unit.promotions.promotions.remove(promotion)
            }
        }
    }

    private fun GameInfo.removeMissingGreatPersonPoints() {
        for (civ in civilizations) {
            // Don't remove the 'points to next' counters, since pools do not necessarily correspond to unit names
            for (key in civ.greatPeople.greatGeneralPointsCounter.keys.toList())
                if (!ruleset.units.containsKey(key))
                    civ.greatPeople.greatGeneralPointsCounter.remove(key)
            for (key in civ.greatPeople.greatPersonPointsCounter.keys.toList())
                if (!ruleset.units.containsKey(key))
                    civ.greatPeople.greatPersonPointsCounter.remove(key)
            for (city in civ.cities)
                for (key in city.greatPersonProgress.keys.toList())
                    if (!ruleset.units.containsKey(key))
                        city.greatPersonProgress.remove(key)
        }
    }

    /**
     * Games saved before Great Person points were kept per city had the points of the whole civilization and, per group, a threshold that
     * started at 100 and doubled with each Great Person. The number of doublings is the number gained; the points go to the capital.
     */
    fun GameInfo.migrateGreatPersonPointsToCities() {
        for (civ in civilizations) civ.greatPeople.run {
            for ((pool, threshold) in pointsForNextGreatPersonCounter) {
                var gained = 0
                var base = threshold
                while (base > 100) { base /= 2; gained++ }
                if (gained > greatPeopleCreated[pool]) greatPeopleCreated[pool] = gained
            }
            pointsForNextGreatPersonCounter.clear()
            val city = civ.getCapital() ?: civ.cities.firstOrNull()
            if (city != null) city.greatPersonProgress.add(greatPersonPointsCounter)
            greatPersonPointsCounter.clear()
        }
    }

    private fun GameInfo.removeOldPillagedImprovements() {
        if (!ruleset.tileImprovements.containsKey(Constants.repair))
            for (tile in tileMap.values) {
                if (tile.roadIsPillaged) {
                    tile.removeRoad()
                }
                if (tile.improvementIsPillaged) {
                    tile.improvement = null
                    tile.improvementIsPillaged = false
                }
            }
    }

    private fun GameInfo.removeMissingLastSeenImprovements() {
        for (civ in civilizations)
            for ((vector,improvementName) in civ.lastSeenImprovement.toList())
                if (!ruleset.tileImprovements.containsKey(improvementName))
                    civ.lastSeenImprovement.remove(vector)
    }

    private fun GameInfo.handleMissingReferencesForEachCity() {
        for (city in civilizations.asSequence().flatMap { it.cities.asSequence() }) {

            for (building in city.cityConstructions.builtBuildings.toList()) {
                if (!ruleset.buildings.containsKey(building))
                    city.cityConstructions.builtBuildings.remove(building)
            }

            @Readonly
            fun isInvalidConstruction(construction: String) =
                !ruleset.buildings.containsKey(construction)
                    && !ruleset.units.containsKey(construction)
                    && !PerpetualConstruction.perpetualConstructionsMap.containsKey(construction)

            // Remove invalid buildings or units from the queue - don't just check buildings and units because it might be a special construction as well
            city.cityConstructions.editQueue { removeAll { isInvalidConstruction(it) } }
            // And from being in progress
            for (construction in city.cityConstructions.inProgressConstructions.keys.toList())
                if (isInvalidConstruction(construction))
                    city.cityConstructions.inProgressConstructions.remove(construction)
        }
    }

    private fun GameInfo.removeTechAndPolicies() {
        for (civInfo in civilizations) {
            for (tech in civInfo.tech.techsResearched.toList())
                if (!ruleset.technologies.containsKey(tech))
                    civInfo.tech.techsResearched.remove(tech)
            
            for (tech in civInfo.tech.techsToResearch.toList())
                if (!ruleset.technologies.containsKey(tech))
                    civInfo.tech.techsToResearch.remove(tech)
            
            for (policy in civInfo.policies.adoptedPolicies.toList())
                if (!ruleset.policies.containsKey(policy))
                    civInfo.policies.adoptedPolicies.remove(policy)
        }
    }

    /**
     * Replaces all occurrences of [oldBuildingName] in [cityConstructions] with [newBuildingName]
     * if the former is not contained in the ruleset.
     */
    private fun changeBuildingNameIfNotInRuleset(
        ruleSet: Ruleset,
        cityConstructions: CityConstructions,
        oldBuildingName: String,
        newBuildingName: String
    ) {
        if (ruleSet.buildings.containsKey(oldBuildingName))
            return
        // Replace in built buildings
        if (cityConstructions.isBuilt(oldBuildingName)) {
            cityConstructions.removeBuilding(oldBuildingName)
            cityConstructions.addBuilding(newBuildingName)
        }
        // Replace in construction queue
        if (!cityConstructions.isBuilt(newBuildingName) && !cityConstructions.constructionQueue.contains(newBuildingName))
            cityConstructions.editQueue { replaceAll { if (it == oldBuildingName) newBuildingName else it } }
        else
            cityConstructions.editQueue { removeAll { it == oldBuildingName } }
        // Replace in in-progress constructions
        if (cityConstructions.inProgressConstructions.containsKey(oldBuildingName)) {
            if (!cityConstructions.isBuilt(newBuildingName) && !cityConstructions.inProgressConstructions.containsKey(newBuildingName))
                cityConstructions.inProgressConstructions[newBuildingName] = cityConstructions.inProgressConstructions[oldBuildingName]!!
            cityConstructions.inProgressConstructions.remove(oldBuildingName)
        }
    }

    /** Replace a changed tech name */
    private fun TechManager.replaceUpdatedTechName(oldTechName: String, newTechName: String) {
        if (oldTechName in techsResearched) {
            techsResearched.remove(oldTechName)
            techsResearched.add(newTechName)
        }
        val index = techsToResearch.indexOf(oldTechName)
        if (index >= 0) {
            techsToResearch[index] = newTechName
        }
        if (oldTechName in techsInProgress) {
            techsInProgress[newTechName] = researchOfTech(oldTechName)
            techsInProgress.remove(oldTechName)
        }
    }

    /** Replace a deprecated DiplomacyFlags instance */
    fun GameInfo.replaceDiplomacyFlag(old: DiplomacyFlags, new: DiplomacyFlags) {
        fun DiplomacyManager.replaceFlag() {
            if (hasFlag(old)) {
                val value = getFlag(old)
                removeFlag(old)
                setFlag(new, value)
            }
        }
        civilizations.flatMap { civ -> civ.diplomacy.values }.forEach { it.replaceFlag() }
    }

    /** Move max XP from barbarians to new home */
    @Suppress("DEPRECATION", "EmptyFunctionBlock")
    fun ModOptions.updateDeprecations() { }

    /** Convert from Fortify X to Fortify and save off X */
    fun GameInfo.convertFortify() {
        val reg = Regex("""^Fortify\s+(\d+)([\w\s]*)""")
        for (civInfo in civilizations) {
            for (unit in civInfo.units.getCivUnits()) {
                if (unit.action != null && reg.matches(unit.action!!)) {
                    val (turns, heal) = reg.find(unit.action!!)!!.destructured
                    unit.turnsFortified = turns.toInt()
                    unit.action = "Fortify$heal"
                }
            }
        }
    }

    /** The free promotions the Brave New World ruleset moved from the unique lists of its units to their `promotions` (Vox Populi `Unit_FreePromotions`). */
    private val movedFreePromotions = setOf(
        "Armor Plating I", "Amphibious", "Air Supremacy I", "Interceptor I", "Interceptor II", "Interceptor III",
        "Cover I", "Formation I", "Bombardment I", "Charge I", "Splash I", "Splash II",
    )

    /**
     *  A unit gets the free promotions of its base unit when it is made (TileMap.placeUnitNearTile), so a unit made while the ruleset wrote the effects of a
     *  Vox Populi free promotion as uniques of the base unit (Cover I of the Catapult, Armor Plating I of the Tank, ...) has no such promotion in its set,
     *  and loses the effect when the ruleset lists the promotion instead. Once per game, gives such a unit the promotions of [movedFreePromotions] that its
     *  base unit lists and it lacks.
     *
     *  Only [movedFreePromotions] and only once ([GameInfo.freePromotionsMigrated], set for new games too), so a free promotion a unit lost later is not given
     *  again and other rulesets and mods are left alone. A promotion that consumes the opportunity to choose one ([UniqueType.SkipPromotion]) is not stored, as
     *  [com.unciv.logic.map.mapunit.UnitPromotions.addPromotion] does not; a promotion that is used up in a fight ([UniqueType.PostCombatRandomPromotion]) is not given again.
     *  [promotionNames] is only another set in tests. The promotion is neither paid for with XP nor counted as chosen, as for any free promotion.
     */
    fun GameInfo.addMissingFreePromotions(promotionNames: Set<String> = movedFreePromotions) {
        if (freePromotionsMigrated) return
        freePromotionsMigrated = true
        grantListedFreePromotions(promotionNames)
    }

    /** The free promotions the splash and AOE-on-kill content lists on its units: Splash I (Camel Archer), Overrun (Sipahi, Conquistador) and Grenadier (Carolean). */
    private val splashAoeCarrierPromotions = setOf("Splash I", "Overrun", "Grenadier")

    /**
     *  Units made before Overrun, Grenadier and Splash I were listed as free promotions of their base units get them once, as [addMissingFreePromotions] does for
     *  its set, under a flag of its own ([GameInfo.splashAoeCarriersMigrated]) so that a save that was migrated for the earlier set is migrated for this one too and
     *  a promotion lost after the earlier migration is not given back. Only adds; [promotionNames] is only another set in tests.
     */
    fun GameInfo.addMissingSplashAoePromotions(promotionNames: Set<String> = splashAoeCarrierPromotions) {
        if (splashAoeCarriersMigrated) return
        splashAoeCarriersMigrated = true
        grantListedFreePromotions(promotionNames)
    }

    /**
     *  The promotions the audit of the free promotions (tools/rulegen/freepromotions.py) added to units' lists: Vox Populi's Unit_FreePromotions rows of the Spearman and its line
     *  (Formation I, which replaced the +50% against Mounted the ruleset wrote as a unique of the unit), the Rifleman, the Mehal Sefari, the Hwach'a, the Panzer and others.
     *  The audit also took promotions off lists (the Privateer's Hull I and Prize Ships, the Sea Beggar's Hull I and II, ...): a unit made earlier keeps what it holds.
     */
    private val auditedFreePromotions = setOf(
        "Formation I", "Formation II", "Cover I", "Field Works I", "Armor Plating I", "Barrage I", "Survivalism I", "Homeland Guardian", "Coup de Grace",
        "Quick Study", "Splash I", "Air Supremacy I", "Interceptor I", "Dogfighting I", "Mobility", "Vanguard",
    )

    /**
     *  Units made before the audit get the promotions of [auditedFreePromotions] that their base unit lists now and they lack, once, as [addMissingFreePromotions] does for
     *  its set, under a flag of its own ([GameInfo.freePromotionsAuditMigrated]) so that a save migrated for the earlier sets is migrated for this one too and a promotion lost
     *  after it is not given back. Only adds; [promotionNames] is only another set in tests.
     */
    fun GameInfo.addMissingAuditedFreePromotions(promotionNames: Set<String> = auditedFreePromotions) {
        if (freePromotionsAuditMigrated) return
        freePromotionsAuditMigrated = true
        grantListedFreePromotions(promotionNames)
    }

    private fun GameInfo.grantListedFreePromotions(promotionNames: Set<String>) {
        for (civInfo in civilizations) {
            for (unit in civInfo.units.getCivUnits()) {
                val maximumBefore = unit.getMaxHealth()
                var added = false
                for (name in unit.baseUnit.promotions) {
                    if (name !in promotionNames || name in unit.promotions.promotions) continue
                    val promotion = ruleset.unitPromotions[name] ?: continue
                    if (promotion.hasUnique(UniqueType.SkipPromotion) || promotion.hasUnique(UniqueType.PostCombatRandomPromotion)) continue
                    unit.promotions.promotions.add(name)
                    added = true
                }
                if (!added) continue
                unit.updateUniques()
                unit.keepDamageAfterMaxHealthChange(maximumBefore)
            }
        }
    }

    /**
     *  VP has one promotion per `UnitPromotions.Type`; the Brave New World ruleset also had a promotion of its own beside several of them (VP's Hull I is
     *  PROMOTION_COASTAL_RAIDER_1, its Torpedo I is PROMOTION_WOLFPACK_1, its Ace Pilot I-IV are PROMOTION_INTERCEPTION_1-3 and PROMOTION_SORTIE, ...).
     *  The ruleset keeps VP's, and a unit that holds the removed one holds VP's instead; a unit that holds both holds VP's once.
     */
    private val vpDuplicatePromotions = mapOf(
        "Charge" to "Charge I", "Landing Party" to "Amphibious",
        "Coastal Raider I" to "Hull I", "Coastal Raider II" to "Hull II", "Coastal Raider III" to "Hull III",
        "Wolfpack I" to "Torpedo I", "Wolfpack II" to "Torpedo II", "Wolfpack III" to "Torpedo III",
        "Interception I" to "Ace Pilot I", "Interception II" to "Ace Pilot II", "Interception III" to "Ace Pilot III", "Sortie" to "Ace Pilot IV",
        "[Zero] ability" to "Eagle Hunter", "[Privateer] ability" to "Prize Ships",
    )

    /** Run before missing-reference cleanup, before the units have transients. Only for a ruleset that has the kept promotion and not the removed one. */
    private fun GameInfo.renameVpDuplicatePromotions() {
        val renames = vpDuplicatePromotions.filter { (old, kept) -> old !in ruleset.unitPromotions && kept in ruleset.unitPromotions }
        if (renames.isEmpty()) return
        for (tile in tileMap.values) for (unit in tile.getUnits()) {
            val names = unit.promotions.promotions
            for ((old, kept) in renames) if (names.remove(old)) names.add(kept)
        }
    }

    private val completedPromotionRenames = mapOf("Medic" to "Medic I", "[Chu-Ko-Nu] ability" to "Logistics")

    private fun GameInfo.renameCompletedPromotions(names: MutableSet<String>): Boolean {
        var changed = false
        for ((old, replacement) in completedPromotionRenames) {
            if (old in ruleset.unitPromotions || replacement !in ruleset.unitPromotions || !names.remove(old)) continue
            names.add(replacement)
            changed = true
        }
        return changed
    }

    /** Run before missing-reference cleanup, before the units have transients. */
    private fun GameInfo.renameCompletedPromotions() {
        if (completedPromotionsMigrated) return
        for (tile in tileMap.values) for (unit in tile.getUnits())
            renameCompletedPromotions(unit.promotions.promotions)
    }

    /** Migrate the old promotion names and former flat unit effects once. */
    fun GameInfo.migrateCompletedPromotions() {
        if (completedPromotionsMigrated) return
        completedPromotionsMigrated = true
        val moved = setOf("Indirect Fire", "Medic I")
        val addedToUnits = mapOf("Battering Ram" to "Besiege")
        for (civ in civilizations) for (unit in civ.units.getCivUnits()) {
            var changed = renameCompletedPromotions(unit.promotions.promotions)
            for (name in unit.baseUnit.promotions) {
                if (name !in moved || name !in ruleset.unitPromotions) continue
                changed = unit.promotions.promotions.add(name) || changed
            }
            val added = addedToUnits[unit.baseUnit.name]
            if (added != null && added in unit.baseUnit.promotions && added in ruleset.unitPromotions)
                changed = unit.promotions.promotions.add(added) || changed
            if (changed) unit.updateUniques()
        }
    }

    /** Replace the former flat healing effects on existing Siege Towers and Khans once. */
    fun GameInfo.migrateMedicCarriers() {
        if (medicCarriersMigrated) return
        medicCarriersMigrated = true
        for (civ in civilizations) for (unit in civ.units.getCivUnits()) {
            if (unit.baseUnit.name != "Siege Tower" && unit.baseUnit.name != "Khan") continue
            var changed = false
            for (name in unit.baseUnit.promotions) {
                if ((name != "Medic I" && name != "Medic II") || name !in ruleset.unitPromotions) continue
                changed = unit.promotions.promotions.add(name) || changed
            }
            if (changed) unit.updateUniques()
        }
    }

    /** Give existing Janissaries their newly listed free March once, without restoring other lost promotions. */
    fun GameInfo.migrateJanissaryMarch() {
        if (janissaryMarchMigrated) return
        janissaryMarchMigrated = true
        if ("March" !in ruleset.unitPromotions) return
        for (civ in civilizations) for (unit in civ.units.getCivUnits()) {
            if (unit.baseUnit.name == "Janissary" && "March" in unit.baseUnit.promotions && unit.promotions.promotions.add("March"))
                unit.updateUniques()
        }
    }

    /** Buffalo Chest gained 25 maximum HP. VP keeps damage when maximum HP changes (V:CvUnit.cpp:24941, 28243). */
    fun GameInfo.migrateBuffaloChestHealth() {
        if (buffaloChestHealthMigrated || !ruleset.modOptions.constants.unitMaxHitPointsLikeVp) return
        buffaloChestHealthMigrated = true
        val chest = ruleset.unitPromotions["Buffalo Chest"] ?: return
        if ("[+25] maximum hit points" !in chest.uniques) return
        for (civ in civilizations) for (unit in civ.units.getCivUnits()) {
            if ("Buffalo Chest" in unit.promotions.promotions)
                unit.keepDamageAfterMaxHealthChange(unit.getMaxHealth() - 25)
        }
    }

    /** Existing Mohawks get their newly listed free Woodsman once, like newly created units. */
    fun GameInfo.migrateMohawkWoodsman() {
        if (mohawkWoodsmanMigrated) return
        mohawkWoodsmanMigrated = true
        if ("Woodsman" !in ruleset.unitPromotions) return
        for (civ in civilizations) for (unit in civ.units.getCivUnits()) {
            if (unit.baseUnit.name == "Mohawk Warrior" && "Woodsman" in unit.baseUnit.promotions &&
                unit.promotions.promotions.add("Woodsman")) unit.updateUniques()
        }
    }

    /** Existing Helicopter Gunships get their newly listed free Hovering Unit once: VP's helicopter Mobility and Anti-Armor need it (V:CvUnit.cpp:27415). */
    fun GameInfo.migrateHoveringUnit() {
        if (hoveringUnitMigrated) return
        hoveringUnitMigrated = true
        if ("Hovering Unit" !in ruleset.unitPromotions) return
        for (civ in civilizations) for (unit in civ.units.getCivUnits()) {
            if ("Hovering Unit" in unit.baseUnit.promotions && unit.promotions.promotions.add("Hovering Unit")) unit.updateUniques()
        }
    }

    /** Replace the former flat terrain and territory effects on these units, once per save. */
    fun GameInfo.migrateTerrainCarriers() {
        if (terrainCarriersMigrated) return
        terrainCarriersMigrated = true
        val moved = mapOf("Cataphract" to setOf("Open Terrain"), "Iron Chariot" to setOf("Shock Cavalry"),
            "Foreign Legion" to setOf("Foreign Lands", "Formation I", "Field Works I"))
        for (civ in civilizations) for (unit in civ.units.getCivUnits()) {
            val names = moved[unit.baseUnit.name] ?: continue
            val maximumBefore = unit.getMaxHealth()
            var changed = false
            for (name in names) {
                if (name in unit.baseUnit.promotions && name in ruleset.unitPromotions)
                    changed = unit.promotions.promotions.add(name) || changed
            }
            if (changed) {
                unit.updateUniques()
                unit.keepDamageAfterMaxHealthChange(maximumBefore)
            }
        }
    }

    /**
     *  Existing units receive the class-specific trait promotions ([UniqueType.VpCombatClassesGainPromotion]) of their civilization once, not on every load.
     *  The flag is the one of the latest set of grants (Woodsman, Eight Virtues of Bushido, Gå-På, Mobility of the Swedish siege units and Native Tongue, then Viking (Land), Sun Never Sets, Sewn Canoes and Par le Sang Versé, then the Statue of Zeus promotion of every civilization that has built the wonder, then the grants by unit filter of America, England, Mongolia and the Inca),
     *  so a save that was migrated for an earlier set is migrated again: a unit that has the promotion keeps it, a unit that lacks it gets it.
     */
    fun GameInfo.migrateTraitPromotionGrants() {
        if (unitClassPromotionGrantsMigrated || !ruleset.modOptions.constants.traitCombatClassPromotionsLikeVp) return
        unitClassPromotionGrantsMigrated = true
        for (civ in civilizations) for (unit in civ.units.getCivUnits()) {
            var changed = false
            com.unciv.logic.map.mapunit.VpTraitPromotions.forEach(unit) { name ->
                if (name in ruleset.unitPromotions) changed = unit.promotions.promotions.add(name) || changed
            }
            if (changed) unit.updateUniques()
        }
        // The grants by unit filter ([UniqueType.UnitsGainPromotion], Mongolia's Logistics and Great Generals I, England's Archaeologist) are given to a unit when it is made,
        // as TileMap.placeUnitNearTile does, so the units that existed before them get them here.
        for (civ in civilizations) civ.forEachMatchingUnique(UniqueType.UnitsGainPromotion) { unique ->
            val name = unique.params[1]
            if (name !in ruleset.unitPromotions) return@forEachMatchingUnique
            for (unit in civ.units.getCivUnits()) {
                if (name in unit.promotions.promotions || !unit.matchesFilter(unique.params[0])) continue
                unit.promotions.promotions.add(name)
                unit.updateUniques()
            }
        }
    }

    fun GameInfo.migrateToTileHistory() {
        if (historyStartTurn >= 0) return
        for (tile in getCities().flatMap { it.getTiles() }) {
            tile.history.recordTakeOwnership(tile)
        }
        historyStartTurn = turns
    }

    fun GameInfo.ensureUnitIds() {
        ensureLastUnitId()
        for (unit in tileMap.values.flatMap { it.getUnits() }) {
            if (unit.id == Constants.NO_ID) unit.id = getNextUnitId()
        }
    }
}
