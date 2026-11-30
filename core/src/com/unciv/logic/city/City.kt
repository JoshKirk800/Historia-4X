package com.unciv.logic.city

import com.unciv.Constants
import com.unciv.UncivGame
import com.unciv.logic.IsPartOfGameInfoSerialization
import com.unciv.logic.MultiFilter
import com.unciv.logic.automation.Timers.Companion.timeThis
import com.unciv.logic.automation.strategy.CityAi
import com.unciv.logic.city.managers.CityConquestFunctions
import com.unciv.logic.city.managers.CityEspionageManager
import com.unciv.logic.city.managers.CityExpansionManager
import com.unciv.logic.city.managers.CityPopulationManager
import com.unciv.logic.city.managers.CityReligionManager
import com.unciv.logic.city.managers.SpyFleeReason
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.InstantYields
import com.unciv.logic.civilization.transients.CapitalConnectionsFinder.CapitalConnectionMedium
import com.unciv.logic.map.HexCoord
import com.unciv.logic.map.pathingmap.PathingMap
import com.unciv.logic.map.TileMap
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.mapunit.UnitPromotions
import com.unciv.logic.map.tile.NAVAL_PLOT_BLOCKADE_RANGE
import com.unciv.logic.map.tile.RoadStatus
import com.unciv.logic.map.tile.Tile
import com.unciv.models.Counter
import com.unciv.models.ruleset.ArtifactClasses
import com.unciv.models.ruleset.Building
import com.unciv.models.ruleset.tile.TileResource
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.TemporaryUnique
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unique.getMatchingTagUniques
import com.unciv.models.ruleset.unit.BaseUnit
import com.unciv.models.stats.GameResource
import com.unciv.models.stats.INamed
import com.unciv.models.stats.Stat
import com.unciv.models.stats.SubStat
import com.unciv.utils.pseudoRandomUuid
import com.unciv.utils.withItem
import com.unciv.utils.withoutItem
import yairm210.purity.annotations.Cache
import yairm210.purity.annotations.LocalState
import yairm210.purity.annotations.Readonly
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

enum class CityFlags {
    WeLoveTheKing,
    ResourceDemand,
    Resistance
}


class City : IsPartOfGameInfoSerialization, INamed {
    @Transient
    lateinit var civ: Civilization

    @Transient
    private lateinit var centerTile: Tile  // cached for better performance

    @Transient
    lateinit var tileMap: TileMap

    @Transient
    lateinit var tilesInRange: HashSet<Tile>
    
    @Transient var state = GameContext.EmptyState

    @Transient
    // This is so that military units can enter the city, even before we decide what to do with it
    var hasJustBeenConquered = false

    var location = HexCoord()
    var id: String = NO_ID
    override var name: String = ""
    /** Serialization field for [foundingCivObject]. Is equivalent to `foundingCivObject.civName` */
    private var foundingCiv = ""
    // This is so that cities in resistance that are recaptured aren't in resistance anymore
    var previousOwner = ""
    /** Historical owners, including the founder, for first-conquest effects. Persisted across trades and recaptures. */
    var everOwnedBy = HashSet<String>()
    /**
     *  CvCity::m_aiNumTimesOwned (Vox Populi) by civID: how many times a civilization has come to own this city, the founding included.
     *  Absent entries count 1 for a civilization in [everOwnedBy] (founders, and owners before this was kept), else 0; read [getNumTimesOwned].
     */
    private var numTimesOwned = HashMap<String, Int>()
    /** CvCity::m_abEverLiberated: the civilizations that have given this city back to its founder once; the bonuses of liberating count only the first time */
    var everLiberatedBy = HashSet<String>()
    var turnAcquired = 0
    var health = 200
    /** VP CvCity::GetDefenseProcessTurns: consecutive turns running a growing defense process. */
    var defenseProcessTurns = 0
    /** CvCity::m_iDamageTakenThisTurn (Vox Populi): combat damage taken since the owner's turn began (CityCombatant.takeDamage) */
    var damageTakenThisTurn = 0
    /** CvCity::m_iDamageTakenLastTurn: 80% of the last turn's damage and 20% of the one before, smoothed at each turn's start */
    var damageTakenLastTurn = 0
    /** CvCity::m_iExtraBuildingMaintenance: percent the buildings of the whole civilization cost more, from the copies of short resources this city's buildings were refunded at the turn's
     *  start ([com.unciv.logic.civilization.managers.ResourceShortage.refundBuildings], with `resourceShortageLikeVp`) */
    var extraBuildingMaintenance = 0


    var population = CityPopulationManager()
    /** CvCity::m_iHighestPopulation: the most citizens this city ever had; only growth above it pays the instant yields of `upon population growth` (see
     *  [CityPopulationManager.addPopulation]). 0 in a saved game from before it was kept: [setTransients] then takes the population */
    var highestPopulation = 0
    /** The turns until this city may buy a unit with gold or faith again, only with [com.unciv.models.ModConstants.purchaseCooldownEnabled] (see [PurchaseRules]) */
    var purchaseCooldowns = PurchaseCooldowns()
    var cityConstructions = CityConstructions()
    var expansion = CityExpansionManager()
    var religion = CityReligionManager()
    var greatWorks = CityGreatWorks()
    /** Strategic AI state: city strategies, specialization, city flavors - see [CityAi] */
    var ai = CityAi()

    @Transient // Class carries no persisted fields: what it keeps of a mission is in the two fields below
    var espionage = CityEspionageManager()
    /** The effects of the spy missions done against this city that last for some turns (Poison the Water Supply, Assassinate the City Governor, ...), as uniques of the city that end by themselves
     *  ([CityEspionageManager.forEachFocusUnique] reads them beside the focus); empty without [com.unciv.models.ModConstants.espionageLikeVp] */
    var missionEffects = ArrayList<TemporaryUnique>()
    /** The missions whose effect is still running here, with the turns they have left (CvCity::GetEventChoiceDuration > 0): such a mission, and any of its mutual exclusion group, cannot be done here again */
    var activeMissions = HashMap<String, Int>()

    /** Effect: moved to disabled section in construction list, and not built during automation */
    var disabledConstructions = HashSet<String>()
        private set
    fun resetDisabledConstructions() {
        disabledConstructions.clear()
        if (civ.isHuman())
            disabledConstructions.addAll(civ.disabledCityConstructions)
    }

    @Transient  // CityStats has no serializable fields
    var cityStats = CityStats(this)

    var resourceStockpiles = Counter<String>()

    /** Points toward each Great Person (unit name) this city has gathered since its last one of that kind (CvCityCitizens), see [GreatPersonManager] */
    var greatPersonProgress = Counter<String>()

    /** All tiles that this city controls */
    var tiles = HashSet<HexCoord>()

    /** Tiles that have population assigned to them */
    var workedTiles = HashSet<HexCoord>()

    /** Tiles that the population in them won't be reassigned */
    var lockedTiles = HashSet<HexCoord>()

    var manualSpecialists = false
    fun resetSpecialistsControl() {
        // if we skip a player's turn in multiplayer, let's not apply our settings
        val isOfflineOrOurTurn = !civ.gameInfo.gameParameters.isOnlineMultiplayer
            || civ.playerId == UncivGame.Current.settings.multiplayer.getUserId()
        manualSpecialists =
            if (civ.isHuman() && isOfflineOrOurTurn) !UncivGame.Current.settings.autoAssignSpecialistsInNewCities
            else false // default
    }
    
    var isBeingRazed = false
    var attackedThisTurn = false
    var hasSoldBuildingThisTurn = false
    var isPuppet = false
    var shouldReassignPopulation = false  // flag so that on startTurn() we reassign population
    
    var unitShouldUseSavedPromotion = HashMap<String, Boolean>()
    
    var unitToPromotions = HashMap<String, UnitPromotions>()

    /** Neighboring explored cities, within [maxDistance] tiles */
    @Readonly fun getNeighboringCities(maxDistance: Int = 12): List<City> =
        civ.gameInfo.getCities().filter { it != this
                && it.getCenterTile().aerialDistanceTo(getCenterTile()) <= maxDistance
                && it.getCenterTile().isExplored(civ)
        }.toList()

    private var cityAIFocus: String = CityFocus.NoFocus.name
    @Readonly fun getCityFocus() = CityFocus.entries.firstOrNull { it.name == cityAIFocus } ?: CityFocus.NoFocus
    fun setCityFocus(cityFocus: CityFocus) { cityAIFocus = cityFocus.name }

    /**
     * Civ object for the original founder of this city
     * 
     * Setting this also sets its backing serialization string ``foundingCiv``
     * */
    @Transient
    @get:Readonly
    var foundingCivObject: Civilization? = null
        get() {
            if (field == null && foundingCiv.isNotEmpty()) field = civ.gameInfo.getCivilization(foundingCiv)
            return field
        }
        set(value) {
            field = value
            foundingCiv = value?.civID ?: ""
        }



    var avoidGrowth: Boolean = false

    /** The very first found city is the _original_ capital,
     * while the _current_ capital can be any other city after the original one is captured.
     * It is important to distinguish them since the original cannot be razed and defines the Domination Victory. */
    var isOriginalCapital = false

    /** For We Love the King Day */
    var demandedResource = ""

    internal var flagsCountdown = HashMap<String, Int>()

    @Transient @Cache private val landAttackPathing = ConcurrentHashMap<Civilization, PathingMap>()
    @Transient @Cache private val amphibiousAttackPathing = ConcurrentHashMap<Civilization, PathingMap>()
    

    /** Persisted connected-to-capital (by any medium) to allow "disconnected" notifications after loading */
    var connectedToCapitalStatus = false

    @Readonly fun hasDiplomaticMarriage(): Boolean = foundingCivObject == null

    //region pure functions
    fun clone(): City {
        val toReturn = City()
        toReturn.location = location
        toReturn.id = if (id != NO_ID) id else pseudoRandomId(civ)
        toReturn.name = name
        toReturn.health = health
        toReturn.defenseProcessTurns = defenseProcessTurns
        toReturn.damageTakenThisTurn = damageTakenThisTurn
        toReturn.damageTakenLastTurn = damageTakenLastTurn
        toReturn.extraBuildingMaintenance = extraBuildingMaintenance
        toReturn.population = population.clone()
        toReturn.highestPopulation = highestPopulation
        missionEffects.mapTo(toReturn.missionEffects) { it.clone() }
        toReturn.activeMissions.putAll(activeMissions)
        toReturn.purchaseCooldowns = purchaseCooldowns.clone()
        toReturn.cityConstructions = cityConstructions.clone()
        toReturn.expansion = expansion.clone()
        toReturn.religion = religion.clone()
        toReturn.greatWorks = greatWorks.clone()
        toReturn.ai = ai.clone()
        toReturn.disabledConstructions.addAll(disabledConstructions)
        toReturn.tiles = tiles
        toReturn.workedTiles = workedTiles
        toReturn.lockedTiles = lockedTiles
        toReturn.resourceStockpiles = resourceStockpiles.clone()
        toReturn.greatPersonProgress = greatPersonProgress.clone()
        toReturn.isBeingRazed = isBeingRazed
        toReturn.attackedThisTurn = attackedThisTurn
        toReturn.hasSoldBuildingThisTurn = hasSoldBuildingThisTurn
        toReturn.foundingCiv = foundingCiv
        toReturn.previousOwner = previousOwner
        toReturn.everOwnedBy.addAll(everOwnedBy)
        toReturn.numTimesOwned.putAll(numTimesOwned)
        toReturn.everLiberatedBy.addAll(everLiberatedBy)
        toReturn.turnAcquired = turnAcquired
        toReturn.isPuppet = isPuppet
        toReturn.isOriginalCapital = isOriginalCapital
        toReturn.flagsCountdown.putAll(flagsCountdown)
        toReturn.demandedResource = demandedResource
        toReturn.shouldReassignPopulation = shouldReassignPopulation
        toReturn.cityAIFocus = cityAIFocus
        toReturn.avoidGrowth = avoidGrowth
        toReturn.manualSpecialists = manualSpecialists
        toReturn.connectedToCapitalStatus = connectedToCapitalStatus
        toReturn.unitShouldUseSavedPromotion = unitShouldUseSavedPromotion
        toReturn.unitToPromotions = unitToPromotions
        return toReturn
    }

    /** CvCity::GetNumTimesOwned: how many times [civID] has come to own this city (the current ownership included) */
    @Readonly fun getNumTimesOwned(civID: String): Int = numTimesOwned[civID] ?: if (civID in everOwnedBy) 1 else 0

    /** CvCity::ChangeNumTimesOwned(civ, 1), as the city changes hands (before [everOwnedBy] takes the new owner) */
    fun addTimeOwnedBy(civID: String) { numTimesOwned[civID] = getNumTimesOwned(civID) + 1 }

    @Readonly fun canBombard() = getBombardRange() > 0 && !attackedThisTurn && !isInResistance()
    @Readonly fun getCenterTile(): Tile = centerTile
    @Readonly fun getCenterTileOrNull(): Tile? = if (::centerTile.isInitialized) centerTile else null
    @Readonly fun getTiles(): Sequence<Tile> = tiles.asSequence().map { tileMap[it] }
    @Readonly fun getWorkableTiles() = tilesInRange.asSequence().filter { it.getOwner() == civ }
    @Readonly fun getWorkedTiles(): Sequence<Tile> = workedTiles.asSequence().map { tileMap[it] }
    @Readonly fun isWorked(tile: Tile) = workedTiles.contains(tile.position)

    @Readonly fun isCapital(): Boolean = cityConstructions.builtBuildingUniqueMap.hasUnique(UniqueType.IndicatesCapital, state)
    /** CvCity::CanAirlift: a building of the city allows airlifts */
    @Readonly fun canAirlift(): Boolean = cityConstructions.builtBuildingUniqueMap.hasUnique(UniqueType.AllowsAirlift, state)
    @Readonly fun isCoastal(): Boolean = centerTile.isAdjacentToCoast()
    @Readonly fun isNaval(): Boolean = centerTile.isWater || isCoastal()

    @Readonly fun getBombardRange(): Int = civ.gameInfo.ruleset.modOptions.constants.baseCityBombardRange
    @Readonly fun getWorkRange(): Int = civ.gameInfo.ruleset.modOptions.constants.cityWorkRange
    @Readonly fun getExpandRange(): Int = civ.gameInfo.ruleset.modOptions.constants.cityExpandRange

    @Readonly
    fun isConnectedToCapital() = this in civ.cache.citiesConnectedToCapitalToMediums
    @Readonly
    fun isConnectedToCapital(
        @Readonly connectionTypePredicate: (EnumSet<CapitalConnectionMedium>) -> Boolean
    ): Boolean {
        val mediumTypes = civ.cache.citiesConnectedToCapitalToMediums[this] ?: return false
        return connectionTypePredicate(mediumTypes)
    }

    @Readonly
    fun getLandAttackPath(destination: City, maxTurns: Int = PathingMap.MAX_VALID_TURNS): List<Tile>? {
        @LocalState val pathingCache = landAttackPathing.getOrPut(destination.civ, {PathingMap.createLandAttackPathingMap(civ, centerTile, destination.civ)})
        return pathingCache.getShortestPath(destination.getCenterTile(), maxTurns)

    }
    @Readonly
    fun getAmphibiousAttackPath(destination: City, maxTurns: Int = PathingMap.MAX_VALID_TURNS): List<Tile>? {
        @LocalState val pathingCache = amphibiousAttackPathing.getOrPut(destination.civ, { PathingMap.createAmphibiousAttackPathingMap(civ, centerTile, destination.civ) })
        return pathingCache.getShortestPath(destination.getCenterTile(), maxTurns)
    }

    @Readonly fun isGarrisoned() = getGarrison() != null
    @Readonly
    fun getGarrison(): MapUnit? =
            getCenterTile().militaryUnit?.takeIf {
                it.civ == this.civ && it.canGarrison()
            }

    @Readonly fun hasFlag(flag: CityFlags) = flagsCountdown.containsKey(flag.name)
    @Readonly fun getFlag(flag: CityFlags) = flagsCountdown[flag.name]!!

    @Readonly fun isWeLoveTheKingDayActive() = hasFlag(CityFlags.WeLoveTheKing)
    @Readonly fun isInResistance() = hasFlag(CityFlags.Resistance)
    @Readonly
    fun isBlockaded(): Boolean {
        // CvCity::IsBlockaded: only a city with a building that allows water routes (a harbor) can be, and then an enemy defender
        // visible to us on a water tile within 2 tiles is enough
        if (!containsBuildingUnique(UniqueType.ConnectTradeRoutes)) return false
        return getCenterTile().getTilesInDistance(NAVAL_PLOT_BLOCKADE_RANGE).any { tile ->
            tile.isWater && tile.isVisible(civ) && tile.militaryUnit
                ?.let { it.civ.isAtWarWith(civ) && !it.isEmbarked() } == true
        }
    }

    /** VP CvCity::IsBlockaded (V:CvCity.cpp:21934-21958): sapping or every passable adjacent plot blockaded. */
    @Readonly
    fun isVpBlockaded(): Boolean {
        if (getRuleset().modOptions.constants.espionageLikeVp && missionEffects.getMatchingTagUniques(UniqueType.CitySapped, state).any()) return true
        return getCenterTile().neighbors.none { !it.isImpassible() && !isVpPlotBlockaded(it) }
    }

    /** VP CvPlot::isBlockaded(eForPlayer): occupancy first, then native-domain enemy blockade halos. */
    @Readonly internal fun isVpPlotBlockaded(tile: Tile): Boolean {
        if (tile.isCityCenter()) return false
        tile.militaryUnit?.let { return it.civ.isAtWarWith(civ) }
        val values = civ.gameInfo.ruleset.modOptions.constants.cityCombat
        val range = if (tile.isWater) values.navalBlockadeRange else values.landBlockadeRange
        return tile.getTilesInDistance(range).any { neighbor ->
            if (neighbor == tile || neighbor.isWater != tile.isWater || neighbor.getContinent() != tile.getContinent()) false
            else neighbor.militaryUnit?.let { unit ->
                unit.civ.isAtWarWith(civ) && !unit.isEmbarked() && unit.baseUnit.isWaterUnit == tile.isWater &&
                    unit.movement.canMoveTo(tile)
            } == true
        }
    }

    @Readonly fun getRuleset() = civ.gameInfo.ruleset

    @Readonly fun getResourcesGeneratedByCity() = CityResources.getResourcesGeneratedByCity(this)
    @Readonly fun getAvailableResourceAmount(resourceName: String) = CityResources.getAvailableResourceAmount(this, resourceName)
    @Readonly fun getAvailableResourceAmount(resource: TileResource) = CityResources.getAvailableResourceAmount(this, resource)

    @Readonly fun isGrowing() = foodForNextTurn() > 0
    @Readonly fun isStarving() = foodForNextTurn() < 0

    @Readonly fun foodForNextTurn() = cityStats.currentCityStats.food.roundToInt()

    @Readonly
    fun containsBuildingUnique(uniqueType: UniqueType, state: GameContext = this.state) =
        cityConstructions.builtBuildingUniqueMap.getMatchingUniques(uniqueType, state).any()

    /**
     *  CvCity::IsOccupied: a city the civilization took (it was not founded by it) and has not made a puppet; an annexed one. Conquest sets it in the original
     *  (CvPlayer::acquireCity) and the city keeps it, so a puppet that is annexed later is occupied; what a puppet pays is told by [isPuppet].
     *  Whether the occupation costs unhappiness is [CityStats.hasExtraAnnexUnhappiness] (a Courthouse makes it cost nothing, CvCity::IsNoOccupiedUnhappiness).
     */
    @Readonly fun isOccupied() = !isPuppet && foundingCivObject.let { it != null && it != civ }

    /**
     *  The points of the city toward each great person this turn. With [com.unciv.models.ModConstants.cityNeedsLikeVp] a puppet makes none
     *  (CvPlayer::doInstantGreatPersonProgress's great person points skip `MOD_BALANCE_PUPPET_CHANGES && IsPuppet()`, V:CvPlayer.cpp:28505-28509).
     */
    @Readonly
    fun getGreatPersonPoints(): Counter<String> =
        if (isPuppet && getRuleset().modOptions.constants.cityNeedsLikeVp) Counter()
        else GreatPersonPointsBreakdown(this).sum()

    fun gainStockpiledResource(resource: TileResource, amount: Int) =
        if (resource.isCityWide) resourceStockpiles.add(resource.name, amount)
        else civ.resourceStockpiles.add(resource.name, amount)

    fun addStat(stat: Stat, amount: Int) = when (stat) {
        Stat.Production -> cityConstructions.addProductionPoints(amount)
        Stat.Food -> population.foodStored += amount
        else -> civ.addStat(stat, amount)
    }
    
    @Readonly
    fun getGameResource(gameResource: GameResource): Int = when (gameResource){
        is TileResource -> getAvailableResourceAmount(gameResource)
        is Stat -> getStatReserve(gameResource)
        SubStat.StoredFood -> population.foodStored
        else -> civ.getGameResource(gameResource) // assume it's a global substat - as of now only golden age points
    }

    fun addGameResource(stat: GameResource, amount: Int) {
        if (stat is TileResource) {
            if (!stat.isStockpiled) return
            gainStockpiledResource(stat, amount)
            return
        }
        when (stat) {
            Stat.Production -> cityConstructions.addProductionPoints(amount)
            Stat.Food, SubStat.StoredFood -> population.foodStored += amount
            else -> civ.addGameResource(stat, amount)
        }
    }
    
    @Readonly
    fun getStatReserve(stat: Stat): Int = when (stat) {
        Stat.Production -> cityConstructions.getWorkDone(cityConstructions.getCurrentConstruction().name)
        Stat.Food -> population.foodStored
        else -> civ.getStatReserve(stat)
    }

    @Readonly
    fun hasStatToBuy(stat: Stat, price: Int): Boolean = when {
        civ.gameInfo.gameParameters.godMode -> true
        price == 0 -> true
        else -> getStatReserve(stat) >= price
    }

    /** VP CvCity::GetMaxHitPoints: population and building HP are added to the configured base. */
    @Readonly internal fun getMaxHealth(): Int {
        val constants = civ.gameInfo.ruleset.modOptions.constants
        val base = if (constants.cityCombatLikeVp)
            constants.cityCombat.baseHealth + population.population * constants.cityCombat.healthPerPopulation
        else 200
        return base + cityConstructions.getBuiltBuildings().sumOf { it.cityHealth }
    }

    /** VP CvCity::updateStrengthValue: production times the current defense-process value, in hundredths. */
    @Readonly internal fun getDefenseProcessStrength(): Int {
        val constants = civ.gameInfo.ruleset.modOptions.constants
        if (!constants.cityCombatLikeVp) return 0
        val process = constants.cityCombat.defenseProcesses[cityConstructions.getCurrentConstruction().name] ?: return 0
        var value = process.defense + defenseProcessTurns * process.defensePerTurn
        if (process.defenseCap > 0) value = value.coerceAtMost(process.defenseCap)
        return ((cityStats.currentCityStats.production * 100).toInt() * value) / 100
    }

    @Readonly fun getStrength() = cityConstructions.getBuiltBuildings().sumOf { it.cityStrength }.toFloat()

    /** Gets max air units that can remain in the city untransported */
    @Readonly fun getMaxAirUnits(): Int {
        val constants = civ.gameInfo.ruleset.modOptions.constants
        // CvCity::GetMaxAirUnits: BASE_CITY_AIR_STACKING (m_iMaxAirUnits starts from it) plus the buildings' and the player's changes
        val base = if (constants.airBasingLikeVp) constants.airBasing.cityAirUnitCapacity else constants.cityAirUnitCapacity
        return base + getMatchingUniques(UniqueType.CarryExtraAirUnits)
            .filter { it.params[1] == "Air" }
            .sumOf { it.params[0].toInt() }
    }

    /** The slots of [getMaxAirUnits] in use: without `airBasingLikeVp` the air units in the city that are not transported, whoever owns them; with it
     *  CvPlot::countNumAirUnits(team of the city): those of the city's civilization, each by its [MapUnit.airUnitCapacityCost]. */
    @Readonly fun getAirUnitSlotsUsed(): Int {
        val airUnits = getCenterTile().airUnits
        return if (civ.gameInfo.ruleset.modOptions.constants.airBasingLikeVp)
            airUnits.sumOf { if (!it.isTransported && it.civ == civ) it.airUnitCapacityCost() else 0 }
        else airUnits.count { !it.isTransported }
    }

    override fun toString() = name // for debug

    /** Not the identity hash: the game iterates hash sets and maps of these, and the order must not depend on the run
     *  (see `tools/determinism_check.py`). Equality stays identity. */
    @Readonly override fun hashCode(): Int = id.hashCode()
    @Readonly override fun equals(other: Any?): Boolean = this === other

    @Readonly fun isHolyCity(): Boolean = religion.religionThisIsTheHolyCityOf != null && !religion.isBlockedHolyCity
    @Readonly fun isHolyCityOf(religionName: String?) = isHolyCity() && religion.religionThisIsTheHolyCityOf == religionName

    @Readonly
    fun canBeDestroyed(justCaptured: Boolean = false): Boolean {
        if (civ.gameInfo.gameParameters.noCityRazing) return false

        val allowRazeCapital = civ.gameInfo.ruleset.modOptions.hasUnique(UniqueType.AllowRazeCapital)
        val allowRazeHolyCity = civ.gameInfo.ruleset.modOptions.hasUnique(UniqueType.AllowRazeHolyCity)

        if (isOriginalCapital && !allowRazeCapital) return false
        if (isHolyCity() && !allowRazeHolyCity) return false
        // A unique luxury beneath the city survives capture and prevents razing for any owner.
        if (getCenterTile().tileResource?.hasUnique(
                UniqueType.UniqueLuxuryForCivilization, GameContext.IgnoreConditionals) == true) return false
        if (isCapital() && !justCaptured && !allowRazeCapital) return false

        return true
    }

    //endregion

    //region state-changing functions
    fun lockTile(tile: Tile): Boolean {
        require(isWorked(tile)) { "Cannot lock tile ${tile.position} — not worked by $name" }
        return lockedTiles.add(tile.position)
    }
    fun unlockTile(tile: Tile): Boolean = lockedTiles.remove(tile.position)

    fun workTile(tile: Tile): Boolean {
        require(getWorkableTiles().contains(tile)) { "Tile ${tile.position} is not workable by $name" }
        if (isWorked(tile)) return false
        workedTiles = workedTiles.withItem(tile.position)
        return true
    }
    fun stopWorkingTile(tile: Tile): Boolean {
        if (!isWorked(tile)) return false
        unlockTile(tile)
        workedTiles = workedTiles.withoutItem(tile.position)
        return true
    }
    fun clearWorkedTiles() {
        workedTiles = hashSetOf()
        lockedTiles.clear()
    }

    fun setTransients(civInfo: Civilization) {
        this.civ = civInfo
        this.id = if (id != NO_ID) id else pseudoRandomId(civ)
        tileMap = civInfo.gameInfo.tileMap
        centerTile = tileMap[location]
        state = GameContext(this)
        tilesInRange = getCenterTile().getTilesInDistance(getWorkRange()).toHashSet()
        population.city = this
        if (highestPopulation < population.population) highestPopulation = population.population // saved game from before it was kept
        expansion.city = this
        expansion.setTransients()
        cityConstructions.city = this
        religion.setTransients(this)
        greatWorks.setTransients(this)
        cityConstructions.setTransients()
        espionage.setTransients(this)
        ai.setTransients(this)
    }

    fun setFlag(flag: CityFlags, amount: Int, adjustWithGameSpeed: Boolean = false) {
        flagsCountdown[flag.name] = 
            if (adjustWithGameSpeed) (amount * civ.gameInfo.speed.modifier).roundToInt()
            else amount
    }

    fun removeFlag(flag: CityFlags) {
        flagsCountdown.remove(flag.name)
    }

    /** [turns] more of We Love The King Day, which starts if there is none (CvCity::ChangeWeLoveTheKingDayCounter, V:CvCity.cpp:22001-22014): any of it
     *  fires `upon We Love The King Day starting` */
    fun extendWeLoveTheKingDay(turns: Int) {
        val current = if (hasFlag(CityFlags.WeLoveTheKing)) getFlag(CityFlags.WeLoveTheKing) else 0
        setFlag(CityFlags.WeLoveTheKing, current + turns)
        InstantYields.fire(UniqueType.TriggerUponWltkdStart, civ, this, 0, GameContext(this), "due to [$name] celebrating We Love The King Day")
    }

    fun resetWLTKD() {
        // Removes the flags for we love the king & resource demand
        // The resource demand flag will automatically be readded with 15 turns remaining, see startTurn()
        removeFlag(CityFlags.WeLoveTheKing)
        removeFlag(CityFlags.ResourceDemand)
        demandedResource = ""
    }

    // Reassign all Specialists and Unlock all tiles
    // Mainly for automated cities, Puppets, just captured
    fun reassignAllPopulation() {
        manualSpecialists = false
        reassignPopulation(resetLocked = true)
    }

    /** Apply worked tiles optimization (aka CityFocus) - Expensive!
     *
     *  If the next City.startTurn is soon enough, then use [reassignPopulationDeferred] instead.
     */
    fun reassignPopulation(resetLocked: Boolean = false): Unit = timeThis("reassignPopulation") {
        if (resetLocked) {
            workedTiles = hashSetOf()
            lockedTiles = hashSetOf()
        } else if (cityAIFocus != CityFocus.Manual.name){
            workedTiles = lockedTiles
        }
        // An AI city never has hand-placed specialists: its manualSpecialists only stops automatic assignment (CvCityCitizens::DoReallocateCitizens)
        if (!manualSpecialists || !civ.isHuman())
            population.specialistAllocations.clear()
        shouldReassignPopulation = false
        population.autoAssignPopulation()
    }

    /** Apply worked tiles optimization (aka CityFocus) -
     *  immediately for a human player whoes turn it is (interactive),
     *  or deferred to the next startTurn while nextTurn is running (for AI)
     *  @see shouldReassignPopulation
     */
    fun reassignPopulationDeferred() {
        if (civ.isCurrentPlayer() && civ.isHuman()) reassignPopulation() 
        else shouldReassignPopulation = true
    }

    fun destroyCity(overrideSafeties: Boolean = false) {
        // Original capitals and holy cities cannot be destroyed,
        // unless, of course, they are captured by a one-city-challenger.
        if (!canBeDestroyed() && !overrideSafeties) return

        // Destroy planes stationed in city
        for (airUnit in getCenterTile().airUnits.toList()) airUnit.destroy()

        // What was a city is what archaeologists will find, as the work of its founder and whoever razed it
        getCenterTile().addArchaeologyRecord(ArtifactClasses.RazedCity, foundingCivObject ?: civ, civ)

        // Evacuate spies BEFORE relinquishing tile ownership, because spy lookup uses tile.owningCity
        // to find which city a spy is stationed in (after save/load when the transient city field is null).
        // If we relinquish ownership first, owningCity becomes null and spies are not found/evacuated.
        espionage.removeAllPresentSpies(SpyFleeReason.CityDestroyed)
        civ.tradeRoutes.clearRoutesOfCity(this)

        // The relinquish ownership MUST come before removing the city,
        // because it updates the city stats which assumes there is a capital, so if you remove the capital it crashes
        for (tile in getTiles()) {
            expansion.relinquishOwnership(tile)
        }

        // Move the capital if destroyed (by a nuke or by razing)
        // Must be before removing existing capital because we may be annexing a puppet which means city stats update - see #8337
        if (isCapital()) civ.moveCapitalToNextLargest(null)

        civ.cities = civ.cities.withoutItem(this)

        if (getRuleset().tileImprovements.containsKey("City ruins"))
            getCenterTile().setImprovement("City ruins")

        // Edge case! What if a water unit is in a city, and you raze the city?
        // Well, the water unit has to return to the water!
        for (unit in getCenterTile().getUnits().toList()) {
            if (!unit.movement.canPassThrough(getCenterTile()))
                unit.movement.teleportToClosestMoveableTile()
        }

        // Update proximity rankings for all civs
        for (otherCiv in civ.gameInfo.getAliveMajorCivs()) {
            civ.updateProximity(otherCiv,
                otherCiv.updateProximity(civ))
        }
        for (otherCiv in civ.gameInfo.getAliveCityStates()) {
            civ.updateProximity(otherCiv,
                otherCiv.updateProximity(civ))
        }
    }

    fun annexCity() = CityConquestFunctions(this).annexCity()

    /** This happens when we either puppet OR annex, basically whenever we conquer a city and don't liberate it */
    fun puppetCity(conqueringCiv: Civilization) =
        CityConquestFunctions(this).puppetCity(conqueringCiv)

    /* Liberating is returning a city to its founder - makes you LOSE warmongering points **/
    fun liberateCity(conqueringCiv: Civilization) =
        CityConquestFunctions(this).liberateCity(conqueringCiv)

    fun moveToCiv(newCivInfo: Civilization) =
        CityConquestFunctions(this).moveToCiv(newCivInfo)

    internal fun tryUpdateRoadStatus() {
        val requiredRoad = when{
            getRuleset().railroadImprovement?.let { it.techRequired == null || it.techRequired in civ.tech.techsResearched } == true -> RoadStatus.Railroad
            getRuleset().roadImprovement?.let { it.techRequired == null || it.techRequired in civ.tech.techsResearched } == true -> RoadStatus.Road
            else -> RoadStatus.None
        }
        getCenterTile().setRoadStatus(requiredRoad, civ)
    }

    @Readonly
    fun getGoldForSellingBuilding(buildingName: String): Int {
        val building = getRuleset().buildings[buildingName]!!
        val divisor = getRuleset().modOptions.constants.buildingSaleDivisor
        // CvCityBuildings::GetSellBuildingRefund: CvPlayer::getProductionNeeded(building) / BUILDING_SALE_DIVISOR.
        // The default divisor keeps the raw cost of Unciv, the production cost is used where the divisor is set
        return if (divisor == 10) building.cost / 10 else building.getProductionCost(civ, this) / divisor
    }

    fun sellBuilding(buildingName: String) {
        sellBuilding(getRuleset().buildings[buildingName]!!)
    }

    fun sellBuilding(building: Building) {
        cityConstructions.removeBuilding(building)
        civ.addGold(getGoldForSellingBuilding(building.name))
        hasSoldBuildingThisTurn = true

        population.unassignExtraPopulation() // If the building provided specialists, release them to other work
        population.autoAssignPopulation() // also updates city stats
        civ.cache.updateCivResources() // this building could be a resource-requiring one
    }
    
    @Readonly
    fun canPlaceNewUnit(construction: BaseUnit): Boolean {
        val tile = getCenterTile()
        return when {
            construction.isCivilian() -> tile.civilianUnit == null
            construction.isAirUnit() -> true // Dealt with in MapUnit.getRejectionReasons
            else -> tile.militaryUnit == null
        }
    }

    /** Implements [UniqueParameterType.CityFilter][com.unciv.models.ruleset.unique.UniqueParameterType.CityFilter] */
    @Readonly
    fun matchesFilter(filter: String, viewingCiv: Civilization? = civ, multiFilter: Boolean = true): Boolean {
        return if (multiFilter)
            MultiFilter.multiFilter(filter, { matchesSingleFilter(it, viewingCiv) })
        else matchesSingleFilter(filter, viewingCiv)
    }

    @Readonly
    private fun matchesSingleFilter(filter: String, viewingCiv: Civilization? = civ): Boolean {
        return when (filter) {
            "in this city" -> true // Filtered by the way uniques are found
            "in all cities" -> true
            // more performant than "in Constants.all" - see https://medium.com/@yairm210/kotlin-when-string-optimization-e15c6eea2734
            Constants.lowercaseAll -> true
            Constants.uppercaseAll -> true
            "in your cities", "Your" -> viewingCiv == civ
            "in all coastal cities", "Coastal" -> isCoastal()
            "in capital", "Capital" -> isCapital()
            "in all non-occupied cities", "Non-occupied" -> !cityStats.hasExtraAnnexUnhappiness() || isPuppet
            "in all cities with a world wonder" -> cityConstructions.getBuiltBuildings()
                .any { it.isWonder }
            "in all cities connected to capital" -> isConnectedToCapital()
            "in all cities with a garrison", "Garrisoned" -> isGarrisoned()
            "in all cities in which the majority religion is a major religion" ->
                religion.getMajorityReligionName() != null
                && religion.getMajorityReligion()!!.isMajorReligion()
            "in all cities in which the majority religion is an enhanced religion" ->
                religion.getMajorityReligionName() != null
                && religion.getMajorityReligion()!!.isEnhancedReligion()
            "in non-enemy foreign cities" ->
                viewingCiv != null && viewingCiv != civ
                && !civ.isAtWarWith(viewingCiv)
            "in enemy cities", "Enemy" -> civ.isAtWarWith(viewingCiv ?: civ)
            "in foreign cities", "Foreign" -> viewingCiv != null && viewingCiv != civ
            "in annexed cities", "Annexed" -> foundingCivObject != civ && !isPuppet
            "in puppeted cities", "Puppeted" -> isPuppet
            "in resisting cities", "Resisting" -> isInResistance()
            "in cities being razed", "Razing" -> isBeingRazed
            "in holy cities", "Holy" -> isHolyCity()
            // CvReligionBeliefs::IsBeliefValid with bHolyCityOnly (V:CvBeliefClasses.cpp:2199-2216) asked by CvCity::UpdateSpecialReligionYields for the majority religion
            "in the holy city of our religion" -> civ.religionManager.isFollowingHolyCityOfOurReligion(this)
            "in the holy city of our religion following any religion" -> civ.religionManager.isHolyCityOfOurReligionWithAnyMajority(this)
            "in City-State cities" -> civ.isCityState
            // This is only used in communication to the user indicating that only in cities with this
            // religion a unique is active. However, since religion uniques only come from the city itself,
            // this will always be true when checked.
            "in cities following this religion" -> true
            // CvUnit::GetGenericMaxStrengthModifier: the religion must be the one the civilization has the founder benefits of
            "in cities following our religion" -> viewingCiv?.religionManager?.getFounderBenefitsReligion().let { it != null && it == religion.getMajorityReligion() }
            // CvCity::getBaseYieldRateTimes100 (V:CvCity.cpp:23480-23481): the majority is a major religion and the owner's state religion
            "in cities following our state religion" -> religion.getMajorityReligion().let { it != null && it.isMajorReligion() && it == civ.religionManager.getStateReligionCached() }
            // CvCity::GetBaseYieldRateFromReligionTimes100 (V:CvCity.cpp:25440-25451): see ReligionManager.isOwnPantheonOrReligion
            "in cities following our own pantheon or religion" -> civ.religionManager.isOwnPantheonOrReligion(religion.getMajorityReligion())
            else -> civ.matchesFilter(filter, state, false)
        }
    }

    // So everywhere in the codebase there were continuous calls to either
    // `cityConstructions.builtBuildingUniqueMap.getUniques()` or `cityConstructions.builtBuildingMap.getAllUniques()`,
    // which was fine as long as those were the only uniques that cities could provide.
    // However, with the introduction of religion, cities might also get uniques from the religion the city follows.
    // Adding both calls to `builtBuildingsUniqueMap` and `Religion` every time is not really modular and also ugly, so something had to be done.
    // Looking at all the use cases, the following functions were written to handle all findMatchingUniques() problems.
    // Sadly, due to the large disparity between use cases, there needed to be lots of functions.

    // Finds matching uniques provided from both local and non-local sources.
    @Readonly
    @Deprecated(message = "forEachMatchingUnique is faster. If not viable, then this can still be used",
        replaceWith = ReplaceWith("forEachMatchingUnique"))
    fun getMatchingUniques(
        uniqueType: UniqueType,
        gameContext: GameContext = state,
        includeCivUniques: Boolean = true
    ): Sequence<Unique> {
        return if (includeCivUniques)
            civ.getMatchingUniques(uniqueType, gameContext) +
                getLocalMatchingUniques(uniqueType, gameContext)
        else (
            cityConstructions.builtBuildingUniqueMap.getUniques(uniqueType)
                + religion.getUniques(uniqueType)
                + espionage.getFocusUniques(uniqueType)
            ).filter {
                !it.isTimedTriggerable && it.conditionalsApply(gameContext)
            }.flatMap { it.getMultiplied(gameContext) }
    }

    @Readonly
    fun forEachMatchingUnique(uniqueType: UniqueType, op: (unique: Unique)->Unit)
        = forEachMatchingUnique(uniqueType, state, true, op)
    @Readonly
    fun forEachMatchingUnique(uniqueType: UniqueType, gameContext: GameContext, op: (unique: Unique)->Unit)
        = forEachMatchingUnique(uniqueType, gameContext, true, op)
    @Readonly
    fun forEachMatchingUnique(
        uniqueType: UniqueType,
        gameContext: GameContext = state,
        includeCivUniques: Boolean,
        op: (unique: Unique)->Unit,
    ) {
        if (includeCivUniques) {
            civ.forEachMatchingUnique(uniqueType, gameContext, op)
            forEachLocalMatchingUnique(uniqueType, gameContext, op)
        } else {
            cityConstructions.builtBuildingUniqueMap.forEachMatchingUnique(uniqueType, state, isTimedUniqueFilter, op)
            religion.forEachMatchingUnique(uniqueType, state, isTimedUniqueFilter, op)
            espionage.forEachFocusUnique(uniqueType, state, op)
        }
    }

    // Uniques special to this city
    @Readonly
    @Deprecated(message = "forEachLocalMatchingUnique is faster. If not viable, then this can still be used",
        replaceWith = ReplaceWith("forEachLocalMatchingUnique"))
    fun getLocalMatchingUniques(uniqueType: UniqueType, gameContext: GameContext = state): Sequence<Unique> {
        val uniques = cityConstructions.builtBuildingUniqueMap.getUniques(uniqueType).filter { it.isLocalEffect } +
            religion.getUniques(uniqueType) +
            espionage.getFocusUniques(uniqueType) +
            getLocalResources().flatMap { it.uniqueMap.getUniques(uniqueType) }.filter { it.isLocalEffect }
        return uniques.filter { !it.isTimedTriggerable && it.conditionalsApply(gameContext) }
                .flatMap { it.getMultiplied(gameContext) }
    }

    // Uniques special to this city
    @Readonly
    fun forEachLocalMatchingUnique(uniqueType: UniqueType, gameContext: GameContext = state, op: (unique: Unique)->Unit) {
        cityConstructions.builtBuildingUniqueMap.forEachMatchingUnique(uniqueType, gameContext, isLocalUniqueFilter, op)
        religion.forEachMatchingUnique(uniqueType, gameContext, op)
        espionage.forEachFocusUnique(uniqueType, gameContext, op)
        for (resource in getLocalResources())
            resource.forEachMatchingUnique(uniqueType, gameContext, isLocalUniqueFilter, op)
    }

    // Local effects depend on owned, extractable deposits, even when all copies are exported.
    // Don't use getResourcesGeneratedByCity here: resource generation itself queries city uniques.
    @Readonly
    private fun getLocalResources(): Sequence<TileResource> = getTiles()
        .filter { it.providesResources(civ) }
        .map { it.tileResource!! }
        .distinct()

    // Uniques coming from this city, but that should be provided globally
    @Readonly
    @Deprecated(message = "forEachMatchingUniqueWithNonLocalEffects is faster. If not viable, then this can still be used",
        replaceWith = ReplaceWith("forEachMatchingUniqueWithNonLocalEffects"))
    fun getMatchingUniquesWithNonLocalEffects(uniqueType: UniqueType, gameContext: GameContext = state): Sequence<Unique> {
        val uniques = cityConstructions.builtBuildingUniqueMap.getUniques(uniqueType)
        // Memory performance showed that this function was very memory intensive, thus we only create the filter if needed
        return if (uniques.any()) uniques.filter { !it.isLocalEffect && !it.isTimedTriggerable
            && it.conditionalsApply(gameContext) }.flatMap { it.getMultiplied(gameContext) }
        else uniques
    }

    // Uniques coming from this city, but that should be provided globally
    @Readonly
    fun forEachMatchingUniqueWithNonLocalEffects(uniqueType: UniqueType, gameContext: GameContext, op: (unique: Unique)->Unit)
        = cityConstructions.builtBuildingUniqueMap.forEachMatchingUnique(uniqueType, gameContext, nonLocalUniqueFilter, op)

    // All uniques affecting this city: both local uniques and civ uniques.
    // This replaces LocalUniqueCache#forCityGetMatchingUniques
    @Readonly
    fun forEachAffectingMatchingUnique(uniqueType: UniqueType, gameContext: GameContext = state, op: (unique: Unique)->Unit) {
        forEachLocalMatchingUnique(uniqueType, gameContext, op)
        civ.forEachMatchingUnique(uniqueType, gameContext, op)
    }
    
    fun clearCaches() {
        landAttackPathing.clear()
        amphibiousAttackPathing.clear()
    }

    @Readonly
    @Deprecated(message = "forEachTriggeredUnique is faster. If not viable, then this can still be used",
        replaceWith = ReplaceWith("forEachTriggeredUnique"))
    fun getTriggeredUniques(
        trigger: UniqueType,
        gameContext: GameContext = state,
        triggerFilter: (Unique) -> Boolean = { true },
        includeCivUniques: Boolean = true): Sequence<Unique> {
        if (includeCivUniques) {
            return civ.getTriggeredUniques(trigger, gameContext, triggerFilter).asSequence() +
                getLocalTriggeredUniques(trigger, gameContext, triggerFilter)
        }
        else {
            val uniques =
                cityConstructions.builtBuildingUniqueMap.getAllUniques() + religion.getAllUniques()
            return uniques.filter {
                it.getModifiers(trigger).any(triggerFilter) && it.conditionalsApply(gameContext)
            }.flatMap { it.getMultiplied(gameContext) }
        }
    }

    @Readonly
    fun forEachTriggeredUnique(
        trigger: UniqueType,
        gameContext: GameContext = state,
        triggerFilter: (Unique) -> Boolean = { true },
        includeCivUniques: Boolean = true,
        op: (Unique) -> Unit) {
        if (includeCivUniques) {
            civ.forEachTriggeredUnique(trigger, gameContext, triggerFilter, op)
            forEachLocalTriggeredUnique(trigger, gameContext, triggerFilter, op)
        }
        else {
            fun filter(unique: Unique): Boolean  =
                unique.getModifiers(trigger).any(triggerFilter) && unique.conditionalsApply(gameContext)
            fun multipliedOp(unique: Unique) = unique.forEachMultiplied(gameContext, op)
            cityConstructions.builtBuildingUniqueMap.forEachUnique(::filter, ::multipliedOp)
            religion.forEachUnique(::filter, ::multipliedOp)
        }
    }

    @Readonly
    fun getLocalTriggeredUniques(trigger: UniqueType, gameContext: GameContext = state,
        triggerFilter: (Unique) -> Boolean = { true }): Sequence<Unique> {
        val uniques =
            cityConstructions.builtBuildingUniqueMap.getAllUniques().filter { it.isLocalEffect } + religion.getAllUniques()
        return uniques.filter {
            it.getModifiers(trigger).any(triggerFilter) && it.conditionalsApply(gameContext)
        }.flatMap { it.getMultiplied(gameContext) }
    }

    @Readonly
    fun forEachLocalTriggeredUnique(trigger: UniqueType, gameContext: GameContext = state, op: (Unique)->Unit)
        = forEachLocalTriggeredUnique(trigger, gameContext, {true}, op)
    @Readonly
    // UniqueMap lacks a way to iterate over all Uniques without allocations, so this is not *dramatically* faster than getLocalTriggeredUniques
    fun forEachLocalTriggeredUnique(trigger: UniqueType, gameContext: GameContext = state,
                                 triggerFilter: (Unique) -> Boolean, op: (Unique)->Unit) {
        fun uniqueFilter(unique: Unique): Boolean
            = unique.getModifiers(trigger).any(triggerFilter) && unique.conditionalsApply(gameContext)
        fun buildingFilter(unique: Unique): Boolean
            = unique.isLocalEffect && uniqueFilter(unique)
        fun multipliedOp(unique: Unique) = unique.forEachMultiplied(gameContext, op)
        cityConstructions.builtBuildingUniqueMap.forEachUnique(::buildingFilter, ::multipliedOp)
        religion.forEachUnique(::uniqueFilter, ::multipliedOp)
        espionage.forEachFocusTriggeredUnique(trigger, gameContext, triggerFilter, op)   // the counterspy focus's yields for the spies it catches (V:CvEspionageClasses.cpp:1586-1613)
    }

    //endregion
    
    companion object {
        const val NO_ID = "00000000-0000-0000-0000-000000000000"
        fun pseudoRandomId(civ: Civilization) = pseudoRandomUuid(GameContext(civ).stateBasedRandom("City.Id", civ.cities.size)).toString()

        val isLocalUniqueFilter: (unique: Unique)->Boolean = {unique -> unique.isLocalEffect && !unique.isTimedTriggerable }
        val nonLocalUniqueFilter: (unique: Unique)->Boolean = {unique -> !unique.isLocalEffect }
        val isTimedUniqueFilter: (unique: Unique)->Boolean = {unique -> !unique.isTimedTriggerable }
    }
}
