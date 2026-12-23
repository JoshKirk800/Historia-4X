package com.unciv.logic.map.mapunit

import com.unciv.view.GameView
import com.unciv.Constants
import com.unciv.UncivGame
import com.unciv.logic.IsPartOfGameInfoSerialization
import com.unciv.logic.MultiFilter
import com.unciv.logic.automation.P6Counters
import com.unciv.logic.automation.unit.GreatPeopleDirective
import com.unciv.logic.automation.unit.UnitAutomation
import com.unciv.logic.battle.BattleUnitCapture
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.logic.city.City
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.NotificationCategory
import com.unciv.logic.civilization.managers.ResourceShortage
import com.unciv.logic.civilization.NotificationIcon
import com.unciv.logic.map.HexCoord
import com.unciv.logic.map.mapunit.movement.UnitMovement
import com.unciv.logic.map.tile.Tile
import com.unciv.models.Counter
import com.unciv.models.UnitActionType
import com.unciv.models.ruleset.ArtifactClasses
import com.unciv.models.ruleset.Ruleset
import com.unciv.models.ruleset.tile.TileImprovement
import com.unciv.models.ruleset.unique.*
import com.unciv.models.ruleset.unit.BaseUnit
import com.unciv.models.ruleset.unit.UnitType
import com.unciv.ui.components.UnitMovementMemoryType
import com.unciv.ui.components.extensions.toPercent
import yairm210.purity.annotations.Cache
import yairm210.purity.annotations.LocalState
import yairm210.purity.annotations.Readonly
import kotlin.math.pow
import kotlin.math.ulp
import com.unciv.logic.automation.Timers.Companion.timeThis
import com.unciv.logic.civilization.MapUnitAction
import com.unciv.logic.map.CarrierSlotMatcher
import org.jetbrains.annotations.VisibleForTesting


/**
 * The immutable properties and mutable game state of an individual unit present on the map
 */
class MapUnit : IsPartOfGameInfoSerialization {

    //region Persisted fields

    /** civName owning the unit */
    lateinit var owner: String

    /** civName of original owner - relevant for returning captured workers from barbarians 
     * 
     * Serialization field for [originalOwningCiv]*/
    var originalOwner: String? = null

    /**
     * Name key of the unit, used for serialization
     */
    lateinit var name: String

    /**
     *  Name of this individual unit, usually resulting from promotion
     */
    var instanceName: String? = null

    /** Should not be changed directly - instead use [useMovementPoints] */
    var currentMovement: Float = 0f
    var health: Int = 100
    var id: Int = Constants.NO_ID

    // work, automation, fortifying, ...
    // Connect roads implies automated is true. It is specified by the action type.
    var action: String? = null
    var automated: Boolean = false

    // We can infer who we are escorting based on our tile
    @Cache private var escorting: Boolean = false

    var automatedRoadConnectionDestination: HexCoord? = null

    var attacksThisTurn = 0

    /** VP 5.4.8 CvUnit::ChangeNumTimesAttackedThisTurn; keyed by the attacking civilization. */
    var timesAttackedBy = HashMap<String, Int>()

    @Readonly fun getTimesAttackedBy(civName: String): Int = timesAttackedBy[civName] ?: 0

    /** Damage taken since this unit's turn started and during the turn before (CvUnit::m_iDamageTakenThisTurn / m_iDamageTakenLastTurn), see [isProjectedToDieNextTurn] */
    var damageTakenThisTurn = 0
    var damageTakenLastTurn = 0
    var promotions = UnitPromotions()

    /** Indicates if unit should be located with 'next unit' action */
    var due: Boolean = true

    var isTransported: Boolean = false

    /** The civID of the major that gave this unit to the city-state that owns it now (CvUnit::m_eGiftedByPlayer): it gets influence each turn for it with [com.unciv.models.ruleset.unique.UniqueType.CityStateInfluencePerGiftedUnit] */
    var giftedBy: String? = null
    var turnsFortified = 0
    /** VP's end-turn fortified flag; null in saves made before it was tracked. */
    var vpFortified: Boolean? = null

    // New - track only *how many have been used*, derive max from uniques, left = max - used
    var abilityToTimesUsed: HashMap<String, Int> = hashMapOf()

    var religion: String? = null
    var religiousStrengthLost = 0

    /** The game turn this unit was created (CvUnit::getGameTurnCreated); 0 for units of saves made before it was kept */
    var turnCreated = 0

    /** [City.id] of CvUnit::m_iOriginCity: the city of its civilization in whose territory the unit came into being (the one that built or bought it), "" for none or
     *  in a save from before it was kept; an upgraded unit keeps it. The city of the instant yields a unit earns ([getOriginCity]) */
    var originCityId = ""

    /** AI: where this Great Person's trade mission or concert tour goes once started (the target plot of the original's
     *  MERCHANT_DELEGATION / CONCERT_TOUR operation), null if none */
    var greatPersonTarget: HexCoord? = null

    /** AI: this Great Person's directive of its last move (CvUnit::GetGreatPeopleDirective), read by the economic strategy tests */
    @Transient
    var greatPeopleDirective: GreatPeopleDirective? = null

    /** FIFO list of this unit's past positions. Should never exceed two items in length. New item added once at end of turn and once at start, to allow rare between-turn movements like melee withdrawal to be distinguished. Used in movement arrow overlay. */
    var movementMemories = ArrayList<UnitMovementMemory>()

    /** The most recent type of position change this unit has experienced. Used in movement arrow overlay.*/
    var mostRecentMoveType = UnitMovementMemoryType.UnitMoved

    /** Array list of all the tiles that this unit has attacked since the start of its most recent turn. Used in movement arrow overlay. */
    var attacksSinceTurnStart = ArrayList<HexCoord>()

    class UnitStatus(
        val name: String,
        /** Decreases at *start on next turn* so defensive statuses persist on enemy turns */
        var turnsLeft: Int
    ) : IsPartOfGameInfoSerialization {
        @Suppress("unused") // for deserialization
        constructor() : this("", 1)

        @Transient
        lateinit var uniques: List<Unique>

        fun setTransients(unit: MapUnit) {
            uniques = unit.civ.gameInfo.ruleset.unitPromotions[name]?.uniqueObjects ?: emptyList()
        }

        @Readonly
        fun clone() = UnitStatus(name, turnsLeft)
    }

    var statusMap = HashMap<String, UnitStatus>()

    //endregion
    //region Transient fields

    @Transient
    lateinit var civ: Civilization

    @Transient
    lateinit var baseUnit: BaseUnit

    @Transient
    lateinit var currentTile: Tile

    @Readonly fun hasTile() = ::currentTile.isInitialized

    @Transient
    private var tempUniquesMap = UniqueMap()

    @Transient
    /** Temp map excluding unit uniques*/
    private var nonUnitUniquesMap = UniqueMap()

    @Transient
    val movement = UnitMovement(this)

    @Transient
    val upgrade = UnitUpgradeManager(this)

    @Transient
    var isDestroyed = false

    @Transient
    var cache = MapUnitCache(this)

    /** civ of original owner - relevant for returning captured workers from barbarians 
     * 
     * Transient field for [originalOwner]*/
    @delegate:Transient
    val originalOwningCiv by lazy { originalOwner?.let { civ.gameInfo.getCivilization(it) } }

    // This is saved per each unit because if we need to recalculate viewable tiles every time a unit moves,
    //  and we need to go over ALL the units, that's a lot of time spent on updating information we should already know!
    // About 10% of total NextTurn performance time, at the time of this change!
    @Transient
    var viewableTiles = HashSet<Tile>()

    //endregion

    /**
     * Container class to represent a single instant in a [MapUnit]'s recent movement history.
     *
     * @property position Position on the map at this instant, cloned on instantiation.
     * @property type Category of the last change in position that brought the unit to this position.
     * @see [movementMemories]
     * */
    class UnitMovementMemory(val position: HexCoord, val type: UnitMovementMemoryType) : IsPartOfGameInfoSerialization {
        @Suppress("unused") // needed because this is part of a save and gets deserialized
        constructor() : this(HexCoord.Zero, UnitMovementMemoryType.UnitMoved)

        @Readonly fun clone() = UnitMovementMemory(position, type)
        override fun toString() = "${this::class.simpleName}($position, $type)"
    }

    //region pure functions

    // debug helper (please update comment if you see some "$unit" using this - MapUnit.label in WorkerAutomation is console log only as well)
    override fun toString() = "$name - $owner"

    /** Not the identity hash: the game iterates hash sets and maps of these, and the order must not depend on the run
     *  (see `tools/determinism_check.py`). Equality stays identity. */
    @Readonly override fun hashCode(): Int = id
    @Readonly override fun equals(other: Any?): Boolean = this === other

    /**
     * Name which should be displayed in UI
     *
     * Note this is translated after being returned from this function, so let's pay
     * attention to combined names (renamed units, religion).
     */
    @Readonly
    fun displayName(): String {
        val baseName =
                if (instanceName == null) "[$name]"
                else "$instanceName ([$name])"

        return if (religion == null) baseName
        else "$baseName ([${getReligionDisplayName()}])"
    }

    fun shortDisplayName(): String {
        return if (instanceName != null) "[$instanceName]"
        else "[$name]"
    }

    @Readonly
    fun clone(): MapUnit {
        @LocalState val toReturn = MapUnit()
        toReturn.baseUnit = baseUnit
        toReturn.name = name
        toReturn.civ = civ
        toReturn.id = id
        toReturn.owner = owner
        toReturn.originalOwner = originalOwner
        toReturn.instanceName = instanceName
        toReturn.currentMovement = currentMovement
        toReturn.health = health
        toReturn.action = action
        toReturn.automated = automated
        toReturn.escorting = escorting
        toReturn.automatedRoadConnectionDestination = automatedRoadConnectionDestination
        toReturn.attacksThisTurn = attacksThisTurn
        toReturn.timesAttackedBy = HashMap(timesAttackedBy)
        toReturn.damageTakenThisTurn = damageTakenThisTurn
        toReturn.damageTakenLastTurn = damageTakenLastTurn
        toReturn.turnsFortified = turnsFortified
        toReturn.vpFortified = vpFortified
        toReturn.promotions = promotions.clone(toReturn)
        toReturn.isTransported = isTransported
        toReturn.giftedBy = giftedBy
        toReturn.abilityToTimesUsed = HashMap(abilityToTimesUsed)
        toReturn.religion = religion
        toReturn.religiousStrengthLost = religiousStrengthLost
        toReturn.turnCreated = turnCreated
        toReturn.originCityId = originCityId
        toReturn.greatPersonTarget = greatPersonTarget
        toReturn.movementMemories = movementMemories.copy()
        val newStatusMap = HashMap<String, UnitStatus>((statusMap.size * 4 + 2) / 3)
        for ((name, status) in statusMap) {
            val newStatus = status.clone()
            newStatusMap[name] = newStatus
        }
        toReturn.statusMap = newStatusMap
        toReturn.mostRecentMoveType = mostRecentMoveType
        toReturn.attacksSinceTurnStart = ArrayList(attacksSinceTurnStart)
        return toReturn
    }

    val type: UnitType
        get() = baseUnit.type

    @Readonly fun getMovementString(): String {
        // DecimalFormat("0.#") would use _system_ Locale, and a subsequent tr() might misread the thousands separator.
        // Therefore, settings-dependent Locale->NumberFormat, and avoid double translation.
        // This clone is cheap enough for UI, caching not worthwhile - and remember these are not thread-safe.
        @Suppress("purity") // Someone tell me how to properly tell purity this does not endanger anything outside this function
        val format = UncivGame.Current.settings.getAndModifyCurrentNumberFormat {
            minimumFractionDigits = 0
            maximumFractionDigits = 1
            isGroupingUsed = false
        }
        // Note: This passes boxed numbers since only Double and Long exist directly. Negligible.
        return format.format(currentMovement) + "/" + format.format(getMaxMovement())
    }


    /** CvUnit::getOriginCity: the city that made this unit if its civilization still has it, else null */
    @Readonly fun getOriginCity(): City? = if (originCityId.isEmpty()) null else civ.cities.firstOrNull { it.id == originCityId }

    @Readonly fun getTile(): Tile = currentTile

    @Readonly
    fun getClosestCity(): City? = civ.cities.minByOrNull {
        it.getCenterTile().aerialDistanceTo(currentTile)
    }

    @Readonly fun isMilitary() = baseUnit.isMilitary
    @Readonly fun isCivilian() = baseUnit.isCivilian()
    /**
     *  Whether this unit counts in [com.unciv.logic.civilization.managers.UnitManager.getNumUnitsToSupply]: the unit type uses supply and, with
     *  [com.unciv.models.ModConstants.unitSupplyLikeVp], the unit is not [isNoSupply]. VP keeps such a unit in the supply-free count
     *  (CvUnit::init, CvPlayer::GetNumUnitsToSupply), which comes to the same.
     */
    @Readonly
    fun usesUnitSupply(): Boolean =
        baseUnit.usesUnitSupply && !(civ.gameInfo.ruleset.modOptions.constants.unitSupplyLikeVp && isNoSupply())

    /**
     *  CvUnit::isNoSupply: the unit type or any promotion of the unit has [UniqueType.NoUnitSupply] (the original's counter `m_iNoSupply` of
     *  UnitPromotions.NoSupply plus CvUnitEntry::IsNoSupply). Read off the promotions, so [UnitPromotions.addPromotion] and
     *  [UnitPromotions.removePromotion] reset the count of [com.unciv.logic.civilization.managers.UnitManager.getNumUnitsToSupply].
     */
    @Readonly
    fun isNoSupply(): Boolean = baseUnit.hasNoUnitSupply ||
        promotions.getPromotions().any { it.hasUnique(UniqueType.NoUnitSupply, GameContext.IgnoreConditionals) }

    @Readonly fun isActionUntilHealed() = action?.endsWith("until healed") == true

    @Readonly fun isFortified() = action?.startsWith(UnitActionType.Fortify.value) == true
    @Readonly fun isGuarding() = action?.equals(UnitActionType.Guard.value) == true
    @Readonly fun isFortifyingUntilHealed() = isFortified() && isActionUntilHealed()
    @Readonly
    fun getFortificationTurns(): Int {
        if (!(isFortified() || isGuarding())) return 0
        return turnsFortified
    }

    @Readonly fun isSleeping() = action?.startsWith(UnitActionType.Sleep.value) == true
    @Readonly fun isSleepingUntilHealed() = isSleeping() && isActionUntilHealed()

    @Readonly fun isMoving() = action?.startsWith("moveTo") == true
    @Readonly
    fun getMovementDestination(): Tile {
        val destination = action!!.replace("moveTo ", "").split(",").dropLastWhile { it.isEmpty() }
        val destinationVector = HexCoord(destination[0].toFloat().toInt(), destination[1].toFloat().toInt())
        return currentTile.tileMap[destinationVector]
    }

    @Readonly fun isAutomated() = automated

    @Readonly fun isAutomatingRoadConnection() = action == Constants.connectRoadAction
    @Readonly fun isExploring() = action == UnitActionType.Explore.value
    @Readonly fun isPreparingParadrop() = action == UnitActionType.Paradrop.value
    @Readonly fun isPreparingAirlift() = action == UnitActionType.Airlift.value
    @Readonly fun isPreparingAirSweep() = action == UnitActionType.AirSweep.value
    @Readonly fun isSetUpForSiege() = action == UnitActionType.SetUp.value

    /**
     * @param includeOtherEscortUnit determines whether this method will also check if it's other escort unit is idle if it has one
     * Leave it as default unless you know what [isIdle] does.
     */
    @Readonly
    fun isIdle(includeOtherEscortUnit: Boolean = true): Boolean {
        if (!hasMovement()) return false
        val tile = getTile()
        if (tile.improvementInProgress != null &&
                canBuildImprovement(tile.getTileImprovementInProgress()!!) &&
                !tile.isMarkedForCreatesOneImprovement()
        ) return false
        if (includeOtherEscortUnit && isEscorting() && !getOtherEscortUnit()!!.isIdle(false)) return false
        return !(isFortified() || isExploring() || isSleeping() || isAutomated() || isMoving() || isGuarding())
    }

    @Readonly fun getUniques(): Sequence<Unique> = tempUniquesMap.getAllUniques()

    @Readonly
    @Deprecated(message = "forEachMatchingUnique is faster. If not viable, then this can still be used",
        replaceWith = ReplaceWith("forEachMatchingUnique"))
    fun getMatchingUniques(
        uniqueType: UniqueType,
        gameContext: GameContext = cache.state,
        checkCivInfoUniques: Boolean = false
    ) = sequence {
        yieldAll(
                tempUniquesMap.getMatchingUniques(uniqueType, gameContext)
        )
        if (checkCivInfoUniques)
            yieldAll(civ.getMatchingUniques(uniqueType, gameContext))
    }

    @Readonly
    fun forEachMatchingUnique(uniqueType: UniqueType, gameContext: GameContext = cache.state, op: (Unique)->Unit)
        = forEachMatchingUnique(uniqueType, gameContext, checkCivInfoUniques = false, op)
    @Readonly
    fun forEachMatchingUnique(
        uniqueType: UniqueType,
        gameContext: GameContext = cache.state,
        checkCivInfoUniques: Boolean,
        op: (Unique)->Unit,
    ) {
        tempUniquesMap.forEachMatchingUnique(uniqueType, gameContext, op)
        if (checkCivInfoUniques)
            civ.forEachMatchingUnique(uniqueType, gameContext, op)
    }

    @Readonly
    fun hasUnique(
        uniqueType: UniqueType,
        gameContext: GameContext = cache.state,
        checkCivInfoUniques: Boolean = false
    ): Boolean {
        if (tempUniquesMap.hasMatchingUnique(uniqueType, gameContext)) return true
        if (checkCivInfoUniques)
            return civ.getMatchingUniques(uniqueType, gameContext).any()    
        return false
    }

    @Readonly
    fun getTriggeredUniques(
        trigger: UniqueType,
        gameContext: GameContext = cache.state,
        triggerFilter: (Unique) -> Boolean = { true }
    ): Sequence<Unique> {
        return tempUniquesMap.getTriggeredUniques(trigger, gameContext, triggerFilter)
    }


    /** Gets *per turn* resource requirements - does not include immediate costs for stockpiled resources.
     * StateForConditionals is assumed to regarding this mapUnit*/
    @Readonly
    fun getResourceRequirementsPerTurn(): Counter<String> {
        val resourceRequirements = Counter<String>()
        if (baseUnit.requiredResource != null) resourceRequirements[baseUnit.requiredResource!!] = 1
        forEachMatchingUnique(UniqueType.ConsumesResources, cache.state) { unique ->
            resourceRequirements.add(unique.params[1], unique.params[0].toInt())
        }
        return resourceRequirements
    }

    @Readonly
    fun requiresResource(resource: String): Boolean {
        if (getResourceRequirementsPerTurn().contains(resource)) return true
        for (unique in getMatchingUniques(UniqueType.CostsResources, cache.state)) {
            if (unique.params[1] == resource) return true
        }
        return false
    }

    @Readonly fun hasMovement() = currentMovement > 0

    @Readonly
    fun getMaxMovement(ignoreOtherUnit: Boolean = false): Int = getMaxMovementWhenEmbarked(isEmbarked(), ignoreOtherUnit)

    /** [getMaxMovement] as it would be if the unit were embarked ([embarked] true) or not: a path search with `embarkAwarePathingLikeVp`
     *  asks for the budget of the state the unit is in where a turn starts (CvAStar `UnitPathCacheData::baseMoves(bEmbarked)`, CvUnit::baseMoves). */
    @Readonly
    fun getMaxMovementWhenEmbarked(embarked: Boolean, ignoreOtherUnit: Boolean = false): Int {
        var movement =
                if (embarked) civ.gameInfo.ruleset.modOptions.constants.embarkedUnitMovement
                else baseUnit.movement

        movement += getMatchingUniques(UniqueType.Movement, checkCivInfoUniques = true)
                .sumOf { it.params[0].toInt() }

        if (movement < 1) movement = 1

        // Hakkapeliitta movement boost
        // For every double-stacked tile, check if our cohabitant can boost our speed
        // (a test `count() > 1` is no optimization - two iterations of a sequence instead of one)
        if (!ignoreOtherUnit) { // if both units can boost the other, we avoid an endless loop
            for (boostingUnit in currentTile.getUnits()) {
                if (boostingUnit == this) continue
                if (boostingUnit.getMatchingUniques(UniqueType.TransferMovement)
                        .none { matchesFilter(it.params[0]) }
                ) continue
                movement = movement.coerceAtLeast(boostingUnit.getMaxMovement(true))
            }
        }

        return movement
    }

    @Readonly
    fun hasUnitMovedThisTurn(): Boolean {
        val max = getMaxMovement().toFloat()
        return currentMovement < max - max.ulp
    }

    /**
     * Determines this (land or sea) unit's current maximum vision range from unit properties, civ uniques and terrain.
     * @return Maximum distance of tiles this unit may possibly see
     */
    @Readonly
    fun getVisibilityRange(): Int {
        var visibilityRange = 2

        val conditionalState = cache.state

        val relevantUniques = getMatchingUniques(UniqueType.Sight, conditionalState, checkCivInfoUniques = true) +
                getTile().getMatchingUniques(UniqueType.Sight, conditionalState)
        visibilityRange += relevantUniques.sumOf { it.params[0].toInt() }

        val minimum = civ.gameInfo.ruleset.modOptions.constants.minimumSightRange
        if (visibilityRange < minimum) visibilityRange = minimum

        return visibilityRange
    }

    @Readonly
    fun maxAttacksPerTurn(): Int {
        return 1 + getMatchingUniques(UniqueType.AdditionalAttacks, checkCivInfoUniques = true)
                .sumOf { it.params[0].toInt() }
    }

    @Readonly
    fun canAttack(): Boolean {
        if (!hasMovement()) return false
        if (isCivilian()) return false
        return attacksThisTurn < maxAttacksPerTurn()
    }

    @Readonly
    fun getRange(): Int {
        if (baseUnit.isMelee()) return 1
        var range = baseUnit.range
        range += getMatchingUniques(UniqueType.Range, checkCivInfoUniques = true)
                .sumOf { it.params[0].toInt() }
        return range
    }


    /** How many tiles away this air unit can relocate to or reach in one move. With `airBasingLikeVp` the rebase range of the original
     *  (CvUnit::getRebaseRange: the range times AIR_UNIT_REBASE_RANGE_MULTIPLIER percent, rounded down) - not the attack range, which stays [getRange]. */
    @Readonly fun getAirUnitMovementRange(): Int {
        val constants = civ.gameInfo.ruleset.modOptions.constants
        return if (constants.airBasingLikeVp) getRange() * constants.airBasing.rebaseRangeMultiplier / 100 else getRange() * 2
    }

    /** CvPlot::countNumAirUnits adds CvUnitEntry::GetAirUnitCap of each air unit in a city that is not cargo: the slots this air unit takes up with `airBasingLikeVp`
     *  (the sum of its `Counts [amount] against the air unit capacity`, 1 without one; 0 for a unit that is not an air unit); without the switch every air unit takes one. */
    @Readonly fun airUnitCapacityCost(): Int {
        if (!baseUnit.isAirUnit()) return 0
        if (!civ.gameInfo.ruleset.modOptions.constants.airBasingLikeVp) return 1
        var cost = 0
        var found = false
        forEachMatchingUnique(UniqueType.CountsAgainstAirUnitCapacity) {
            cost += it.params[0].toInt()
            found = true
        }
        return if (found) cost.coerceAtLeast(0) else 1
    }

    @Readonly
    fun isEmbarked(): Boolean = isEmbarkedAt(currentTile)

    /** Whether this unit is (would be) embarked on [tile]: a land unit that cannot move on water, on a water tile */
    @Readonly
    fun isEmbarkedAt(tile: Tile): Boolean {
        if (!baseUnit.isLandUnit) return false
        if (cache.canMoveOnWater) return false
        return tile.isWater
    }

    /** Whether this unit currently has an invisibility unique that hides it from [to] (ignores fog of war,
     * own-civ exemption, and detection). Callers checking whether a unit can actually be seen should use [isVisibleTo] instead. */
    @Readonly
    fun hasActiveInvisibilityUnique(to: Civilization): Boolean {
        if (hasUnique(UniqueType.Invisible) && !to.isSpectator)
            return true
        if (hasUnique(UniqueType.InvisibleToNonAdjacent) && !to.isSpectator)
            return getTile().getTilesInDistance(1).none {
                it.getUnits().any { unit -> unit.civ == to }
            }
        return false
    }

    /** @return Whether [civ] can currently see this unit on the map, accounting for fog of war and invisibility. */
    @Readonly
    fun isVisibleTo(civ: Civilization): Boolean {
        if (civ == this.civ) return true
        if (!getTile().isVisible(civ)) return false
        if (!hasActiveInvisibilityUnique(civ)) return true
        // viewableInvisibleUnitsTiles records which unit filters *could* be detected on each tile,
        // independent of what's actually there - so it never goes stale when units move.
        return civ.viewableInvisibleUnitsTiles[getTile()]?.any { matchesFilter(it) } == true
    }

    @Readonly
    fun canFortify(ignoreAlreadyFortified: Boolean = false) = when {
        baseUnit.isWaterUnit -> false
        isCivilian() -> false
        baseUnit.isAirUnit() -> false
        isEmbarked() -> false
        hasUnique(UniqueType.NoDefensiveTerrainBonus, checkCivInfoUniques = true) -> false
        ignoreAlreadyFortified -> true
        isFortified() -> false
        else -> true
    }

    /**
     *  CvUnit::GetMaxHitPoints: 100 (MAX_HIT_POINTS, the same in every unit of Vox Populi) plus the promotions' [UniqueType.MaxHitPointsChange]
     *  with `unitMaxHitPointsLikeVp`, else always 100. Departure: never below 1 (the original does not guard a negative sum, no data has one).
     *  VP's MaxHitPointsModifier column has no non-zero row, so there is no percentage term.
     */
    @Readonly
    fun getMaxHealth(): Int =
        if (civ.gameInfo.ruleset.modOptions.constants.unitMaxHitPointsLikeVp) (BASE_MAX_HEALTH + cache.maxHealthChange).coerceAtLeast(1)
        else BASE_MAX_HEALTH

    /**
     *  CvUnit::changeMaxHitPointsChange changes the maximum and leaves the damage as it is, so the hit points move with the maximum
     *  ([oldMaximum] is the one before the change; never lets a promotion kill the unit, which the original's IsDead would on a negative change).
     *  Nothing with `unitMaxHitPointsLikeVp` off.
     */
    internal fun keepDamageAfterMaxHealthChange(oldMaximum: Int) {
        if (!civ.gameInfo.ruleset.modOptions.constants.unitMaxHitPointsLikeVp) return
        val newMaximum = getMaxHealth()
        if (newMaximum != oldMaximum) health = (health + newMaximum - oldMaximum).coerceIn(1, newMaximum)
    }

    @Readonly
    private fun adjacentHealingBonus(): Int {
        return getMatchingUniques(UniqueType.HealAdjacentUnits).sumOf { it.params[0].toInt() }
    }

    @Readonly
    fun getHealAmountForCurrentTile() = when {
        isEmbarked() -> 0 // embarked units can't heal
        health >= getMaxHealth() -> 0 // No need to heal if at max health
        // CvUnit::ActualHealRate without movement: mountains, blockaded cities, ships away from friendly water and barbarians heal nothing
        civ.gameInfo.ruleset.modOptions.constants.flatHealingLikeVp -> actualVpHealRate(getTile(), moved = false)
        hasUnique(UniqueType.HealOnlyByPillaging, checkCivInfoUniques = true) -> 0
        ResourceShortage.cannotHeal(this) -> 0 // CvUnit::canHeal: short of a resource the unit needs (resourceShortageLikeVp)
        else -> healingAmountForTile(getTile(), noTerrainDamage = true)
    }

    /** VP CvUnit::ActualHealRate: movement excludes normal healing but not the accumulated promotion flat rate. */
    @Readonly
    fun actualVpHealRate(tile: Tile, moved: Boolean): Int {
        if (isDestroyed || (civ.isBarbarian && civ.gameInfo.ruleset.modOptions.constants.barbarianHealLikeVp) || (isEmbarkedAt(tile) && !(isTransported && tile == getTile())) ||
            ResourceShortage.cannotHeal(this) || (tile.getBaseTerrain().isMountain && !tile.isCityCenter()) ||
            (baseUnit.isWaterUnit && !tile.isFriendlyTerritory(civ) &&
                !hasUnique(UniqueType.HealsOutsideFriendlyTerritory, checkCivInfoUniques = true)) ||
            hasUnique(UniqueType.HealOnlyByPillaging, checkCivInfoUniques = true) ||
            (tile.isCityCenter() && tile.getCity()?.isVpBlockaded() == true)) return 0
        if (moved && !hasUnique(UniqueType.HealsEvenAfterAction)) {
            val flat = getMatchingUniques(UniqueType.FlatHealingVpPromotion).sumOf { it.params[0].toInt() }.coerceAtLeast(0)
            if (P6Counters.enabled && flat > 0) P6Counters.hit(P6Counters.HEAL_CHANGED_ELIGIBILITY)
            return flat
        }
        val normal = healingAmountForTile(tile, noTerrainDamage = true)
        if (normal <= 0) return 0
        var result = normal * if (hasUnique(UniqueType.HealingEffectsDoubled, checkCivInfoUniques = true)) 2 else 1
        var terrainDoubled = false
        var featureDoubled = false
        val feature = tile.terrainFeatures.lastOrNull()
        for (unique in getMatchingUniques(UniqueType.DoubleHealingVpTerrain)) {
            if (unique.params[0] == tile.baseTerrain) terrainDoubled = true
            if (unique.params[0] == feature) featureDoubled = true
        }
        if (terrainDoubled) result *= 2
        if (featureDoubled) result *= 2
        return result
    }

    @Readonly fun canHealInCurrentTile() = getHealAmountForCurrentTile() > 0

    /** Returns the health points [MapUnit] will receive if healing on [tile] */
    @Readonly
    fun healingAmountForTile(tile: Tile, noTerrainDamage: Boolean = false): Int {
        val constants = civ.gameInfo.ruleset.modOptions.constants
        if (constants.unitHealingLikeVp && ResourceShortage.cannotHeal(this)) return 0
        val isFriendlyTerritory = tile.isFriendlyTerritory(civ)
        var healing = if (constants.unitHealingLikeVp) {
            val city = tile.getCity()
            when {
                tile.isCityCenter() -> if (city != null && city.isInResistance() && !city.isBeingRazed)
                    constants.enemyUnitHeal else constants.cityUnitHeal
                // CvUnit::canHeal permits ships with HealOutsideFriendly in foreign water; healRate then uses its normal territory base.
                tile.isWater && !(isFriendlyTerritory && (baseUnit.isWaterUnit || isTransported || cache.canMoveOnWater)) &&
                    !(constants.flatHealingLikeVp && (cache.canMoveOnWater || (isTransported && tile == getTile()) ||
                        (baseUnit.isWaterUnit && hasUnique(UniqueType.HealsOutsideFriendlyTerritory, checkCivInfoUniques = true)))) -> 0
                isFriendlyTerritory && city?.isBeingRazed == true -> constants.cityUnitHeal
                isFriendlyTerritory && city?.isInResistance() == true -> constants.enemyUnitHeal
                isFriendlyTerritory -> constants.friendlyUnitHeal
                tile.getOwner()?.isAtWarWith(civ) == true -> constants.enemyUnitHeal
                else -> constants.neutralUnitHeal
            }
        } else when {
            tile.isCityCenter() -> 25
            tile.isWater && isFriendlyTerritory && (baseUnit.isWaterUnit || isTransported) -> 20 // Water unit on friendly water
            tile.isWater && isFriendlyTerritory && cache.canMoveOnWater -> 20 // Treated as a water unit on friendly water
            tile.isWater -> 0 // All other water cases
            isFriendlyTerritory -> 20 // Allied territory
            tile.getOwner() == null -> 10 // Neutral territory
            else -> 10 // Enemy territory
        }

        @Suppress("KotlinConstantConditions") // Wrong warning. isWater **is** dynamic, set in Tile.setTerrainTransients
        val mayHeal = healing > 0 || (tile.isWater && hasUnique(UniqueType.HealsOutsideFriendlyTerritory, checkCivInfoUniques = true))
        @Suppress("KotlinConstantConditions") // Warning is right, but `return healing` reads nicer than `return 0`
        if (!mayHeal) return healing

        healing += getMatchingUniques(UniqueType.Heal, GameContext(civInfo = civ, unit = this, tile = tile),
            checkCivInfoUniques = true).sumOf { it.params[0].toInt() }
        if (constants.flatHealingLikeVp) {
            val flat = getMatchingUniques(UniqueType.FlatHealingVpPromotion).sumOf { it.params[0].toInt() }
            healing += flat
            if (P6Counters.enabled && flat != 0) {
                P6Counters.hit(P6Counters.HEAL_FLAT_ADDITIONS)
                P6Counters.add(P6Counters.HEAL_FLAT_SUM, flat.toLong())
            }
        }

        // CvUnit::healRate: a city in resistance (occupied, not being razed) gives the unit on its tile only the enemy base rate
        // and the territory extras, not the city's own heal rate
        val occupiedCityTile = constants.unitHealingLikeVp && tile.isCityCenter() &&
            tile.getCity()?.let { it.isInResistance() && !it.isBeingRazed } == true
        // With stateReligionHealingLikeVp, belief healing comes from the state religion below, not from the religion of a nearby city
        val beliefsFromState = constants.unitHealingLikeVp && constants.stateReligionHealingLikeVp
        val healingCity = if (occupiedCityTile) null else tile.getTilesInDistance(1).firstOrNull {
            it.isCityCenter() && it.getCity()!!.getMatchingUniques(UniqueType.CityHealingUnits).any()
        }?.getCity()
        if (healingCity != null) {
            healingCity.forEachMatchingUnique(UniqueType.CityHealingUnits) { unique ->
                val fromBelief = unique.sourceObjectType == UniqueTarget.FollowerBelief || unique.sourceObjectType == UniqueTarget.FounderBelief
                if (!(beliefsFromState && fromBelief) && matchesFilter(unique.params[0]) && isAlly(healingCity.civ)) // only heal our units or allied units
                    healing += unique.params[1].toInt()
            }
        }

        if (constants.unitHealingLikeVp) {
            var best = getMatchingUniques(UniqueType.HealSameTileUnits).sumOf { it.params[0].toInt() }
            for (other in tile.getUnits()) {
                if (other == this || other.civ != civ) continue
                best = maxOf(best, other.getMatchingUniques(UniqueType.HealSameTileUnits).sumOf { it.params[0].toInt() })
            }
            for (neighbor in tile.neighbors) for (other in neighbor.getUnits()) {
                if (other == this || other.civ != civ || other.type.getMovementType() != type.getMovementType()) continue
                best = maxOf(best, other.adjacentHealingBonus())
            }
            healing += best
            // CvUnit::healRate adds the extra heal of the territory kind (friendly, neutral or enemy) of the tile; a city tile counts as
            // friendly if it is ours, otherwise as neutral. Each kind has its own aura (Get*TerritoryHealFromNearbyUnit)
            val auraType = when {
                tile.isCityCenter() -> if (tile.getOwner() == civ) UniqueType.HealTerritoryAura else UniqueType.HealNeutralTerritoryAura
                isFriendlyTerritory -> UniqueType.HealTerritoryAura
                tile.getOwner()?.isAtWarWith(civ) == true -> UniqueType.HealEnemyTerritoryAura
                else -> UniqueType.HealNeutralTerritoryAura
            }
            var territoryAura = 0
            for (other in civ.units.getCivUnits()) {
                if (other == this || !other.hasTile() || other.type.getMovementType() != type.getMovementType()) continue
                val distance = tile.aerialDistanceTo(other.getTile())
                if (distance > 4) continue
                for (unique in other.getMatchingUniques(auraType)) {
                    if (distance <= unique.params[3].toInt() && matchesFilter(unique.params[1]) && tile.matchesFilter(unique.params[2]))
                        territoryAura = unique.params[0].toInt()
                }
            }
            healing += territoryAura
            // MOD_BALANCE_VP: beliefs heal on our own tiles as long as we have a capital; they work through the friendly extra heal
            if (constants.stateReligionHealingLikeVp && civ.getCapital(firstCityIfNoCapital = false) != null && tile.getOwner() == civ)
                healing += civ.religionManager.getBeliefHealingFor(this)
        } else {
            val maxAdjacentHealingBonus = currentTile.neighbors
                .flatMap { it.getUnits() }.filter { it.civ == civ }
                .maxOfOrNull { it.adjacentHealingBonus() }
            if (maxAdjacentHealingBonus != null) healing += maxAdjacentHealingBonus
        }

        if (noTerrainDamage) return healing
        healing -= getDamageFromTerrain(tile)

        return healing
    }

    // Only military land units can truly "garrison"
    @Readonly fun canGarrison() = isMilitary() && baseUnit.isLandUnit

    @Readonly fun isGreatPerson() = baseUnit.isGreatPerson
    @Readonly fun isGreatPersonOfType(type: String) = baseUnit.isGreatPersonOfType(type)

    @Readonly
    fun canIntercept(attackedTile: Tile): Boolean {
        if (!canIntercept()) return false
        if (currentTile.aerialDistanceTo(attackedTile) > getInterceptionRange()) return false
        return true
    }

    @Readonly
    fun getInterceptionRange(): Int {
        val rangeFromUniques = getMatchingUniques(UniqueType.AirInterceptionRange, checkCivInfoUniques = true)
                .sumOf { it.params[0].toInt() }
        return baseUnit.interceptRange + rangeFromUniques
    }

    @Readonly
    fun canIntercept(): Boolean {
        if (interceptChance() == 0) return false
        // Air Units can only Intercept if they didn't move this turn
        if (baseUnit.isAirUnit() && !hasMovement()) return false
        val maxAttacksPerTurn = 1 +
                getMatchingUniques(UniqueType.ExtraInterceptionsPerTurn)
                        .sumOf { it.params[0].toInt() }
        return attacksThisTurn < maxAttacksPerTurn
    }

    @Readonly
    fun interceptChance(): Int {
        return getMatchingUniques(UniqueType.ChanceInterceptAirAttacks).sumOf { it.params[0].toInt() }
    }

    /**
     *  CvUnit::currInterceptionProbability: [interceptChance], and for an air unit, if the ruleset says so (airInterceptionChanceScalesWithHealth),
     *  scaled by its health (integer arithmetic, rounded down). Used to pick the best interceptor and to roll the interception.
     */
    @Readonly
    fun currentInterceptChance(): Int {
        val chance = interceptChance().coerceAtLeast(0)
        if (!baseUnit.isAirUnit() || !civ.gameInfo.ruleset.modOptions.constants.airInterceptionChanceScalesWithHealth) return chance
        return chance * health / getMaxHealth()
    }

    @Readonly
    fun interceptDamagePercentBonus(): Int {
        return getMatchingUniques(UniqueType.DamageWhenIntercepting)
                .sumOf { it.params[0].toInt() }
    }

    @Readonly
    fun receivedInterceptDamageFactor(): Float {
        var damageFactor = 1f
        forEachMatchingUnique(UniqueType.DamageFromInterceptionReduced) { unique ->
            damageFactor *= 1f - unique.params[0].toFloat() / 100f
        }
        return damageFactor.coerceAtLeast(0f)
    }

    // StageAir: the numbers of VP's air interception and air strike defence, read with airInterceptionLikeVp / airDefenseLikeVp (see AirInterception, BattleDamage)

    /** CvUnit::GetInterceptionDefenseDamageModifier: the sum of `Damage taken from interception reduced by`, negated (negative when it helps; UnitPromotions.InterceptionDefenseDamageModifier) */
    @Readonly
    fun interceptionDefenseDamageModifier(): Int =
        -getMatchingUniques(UniqueType.DamageFromInterceptionReduced).sumOf { it.params[0].toInt() }

    /** CvUnit::evasionProbability: the chance not to be intercepted at all, the sum of `[amount]% chance to evade interception`, at least 0 */
    @Readonly
    fun evasionProbability(): Int =
        getMatchingUniques(UniqueType.EvadeInterception).sumOf { it.params[0].toInt() }.coerceAtLeast(0)

    /** CvUnit::interceptionProbability: the chance to intercept times health / max health, for any unit (rounded down) */
    @Readonly
    fun interceptionProbability(): Int = interceptChance().coerceAtLeast(0) * health / getMaxHealth()

    @Readonly
    fun getDamageFromTerrain(tile: Tile = currentTile): Int {
        return tile.allTerrains.sumOf { it.damagePerTurn }
    }

    @Readonly
    fun isTransportTypeOf(mapUnit: MapUnit): Boolean {
        // Currently, only missiles and airplanes can be carried
        if (!mapUnit.baseUnit.isAirUnit()) return false
        return getMatchingUniques(UniqueType.CarryAirUnits).any { mapUnit.matchesFilter(it.params[1]) }
    }

    @Readonly
    @VisibleForTesting
    /**
     *  Returns the free capacity of [this] carrier for [unit] or units matching the same Unique filters.
     *
     *  - Uses an optimizing algorithm that ensures complex overlapping filters are used to the max.
     *  - [carriedUnits] defaults to transported aircraft on the current tile. Movement passes the
     *    destination's prospective transported occupants instead, so a whole payload can be checked
     *    before any unit changes tile.
     *  - See issue [#15087](https://github.com/yairm210/Unciv/issues/15087)
     */
    fun checkCarryCapacity(
        unit: MapUnit,
        carriedUnits: Sequence<MapUnit> = currentTile.airUnits.asSequence().filter { it.isTransported }
    ): Int {
        // Fetch ALL "slots", not only those the new unit could occupy - otherwise we couldn't count optimally
        @LocalState
        val slots = mutableListOf<CarrierSlotMatcher.SlotRule>()
        fun getSlotsFor(type: UniqueType) {
            forEachMatchingUnique(type) { unique ->
                slots += CarrierSlotMatcher.SlotRule(unique.params[1], unique.params[0].toInt())
            }
        }
        getSlotsFor(UniqueType.CarryAirUnits)
        getSlotsFor(UniqueType.CarryExtraAirUnits)
        if (slots.isEmpty()) return 0

        return CarrierSlotMatcher.availableCapacity(
            slotRules = slots,
            carriedUnits = carriedUnits,
            newUnit = unit
        )
    }

    @Readonly
    private fun cannotCarry(unit: MapUnit) =
        unit.getMatchingUniques(UniqueType.CannotBeCarriedBy).any { matchesFilter(it.params[0]) }

    @Readonly
    fun canTransport(unit: MapUnit): Boolean {
        if (owner != unit.owner) return false
        if (!isTransportTypeOf(unit)) return false
        if (cannotCarry(unit)) return false
        if (checkCarryCapacity(unit) <= 0) return false
        return true
    }

    /** Gets a Nuke's blast radius from the BlastRadius unique, defaulting to 2. No check whether the unit actually is a Nuke. */
    @Readonly
    fun getNukeBlastRadius() = getMatchingUniques(UniqueType.BlastRadius)
            // Don't check conditionals as these are not supported
            .firstOrNull()?.params?.get(0)?.toInt() ?: 2

    @Readonly
    private fun isAlly(otherCiv: Civilization): Boolean {
        return otherCiv == civ
                || (otherCiv.isCityState && otherCiv.allyCiv == civ)
                || (civ.isCityState && civ.allyCiv == otherCiv)
    }

    /** Implements [UniqueParameterType.MapUnitFilter][com.unciv.models.ruleset.unique.UniqueParameterType.MapUnitFilter]
     *
     *  @param state Passed explicitly when the unit applying the filter isn't this unit, so it describes that other unit
     *  (this unit has its own state, [MapUnitCache.state]). It is what `other` compares against, and what the filters relative to a
     *  civilization (`Friendly`, `Hostile`, `Known`, `Open Borders`) are relative to, so `Hostile` means "at war with the civilization applying the filter".
     *  Without a civilization in it, those filters are relative to this unit's own civilization. */
    @Readonly
    fun matchesFilter(filter: String, multiFilter: Boolean = true, state: GameContext = GameContext.EmptyState): Boolean =
        if (multiFilter) MultiFilter.multiFilter(filter, { matchesSingleFilter(it, state) })
        else matchesSingleFilter(filter, state)

    @Readonly
    private fun matchesSingleFilter(filter: String, state: GameContext = GameContext.EmptyState): Boolean {
        return when (filter) {
            "other" -> state.unit != this
            Constants.wounded, "wounded units" -> health < getMaxHealth()
            Constants.barbarians, "Barbarian" -> civ.isBarbarian
            "City-State" -> civ.isCityState
            Constants.embarked -> isEmbarked()
            "Non-City" -> true
            else -> {
                if (baseUnit.matchesFilter(filter, cache.state, false)) return true
                if (civ.matchesFilter(filter, if (state.civInfo != null) state else cache.state, false)) return true
                if (nonUnitUniquesMap.hasUnique(filter, cache.state)) return true
                if (promotions.promotions.contains(filter)) return true
                if (hasStatus(filter)) return true
                return false
            }
        }
    }

    @Readonly
    fun canBuildImprovement(improvement: TileImprovement, tile: Tile = currentTile): Boolean {
        if (civ.isBarbarian) return false

        // Workers (and similar) should never be able to (instantly) construct things, only build them
        // HOWEVER, they should be able to repair such things if they are pillaged
        if (improvement.turnsToBuild == -1
                && improvement.name != Constants.cancelImprovementOrder
                && tile.improvementInProgress != improvement.name
        ) return false
        val buildImprovementUniques = getMatchingUniques(UniqueType.BuildImprovements)
        if (tile.improvementInProgress == Constants.repair) {
            if (tile.isEnemyTerritory(civ)) return false
            return buildImprovementUniques.any()
        }

        // Validate that the improvement is available for the unit
        if (improvement.getMatchingUniques(UniqueType.OnlyAvailable, GameContext.IgnoreConditionals)
                .any { unique -> !unique.conditionalsApply(cache.state) } ||
            improvement.getMatchingUniques(UniqueType.Unavailable, GameContext.IgnoreConditionals)
                .any { unique -> unique.conditionalsApply(cache.state) }) {
            return false
        }

        return buildImprovementUniques.any { unique ->
            // Engage the MultiFilter on the entire filter, prior to checking the individual filters
            MultiFilter.multiFilter(unique.params[0], {
                improvement.matchesFilter(it, cache.state) || tile.matchesTerrainFilter(it, civ)
            })
        }
    }

    @Readonly
    fun getReligionDisplayName(): String? {
        if (religion == null) return null
        return civ.gameInfo.religions[religion]!!.getReligionDisplayName()
    }

    @Readonly
    fun getForceEvaluation(): Int {
        val promotionBonus = (promotions.numberOfPromotions + 1).toFloat().pow(0.3f)
        var power = (baseUnit.getForceEvaluation() * promotionBonus).toInt()
        power *= health
        power /= getMaxHealth()
        return power
    }

    /**
     *  CvUnit::GetPower: the unit type's power ([BaseUnit.getAiPower]) x (1000 + 125 x level) / 1000, x health / maximum health.
     *  The level is 1 + the promotions gained (CvUnit::getLevel starts at 1); Unciv's health is out of 100, or of [getMaxHealth].
     */
    @Readonly
    fun getAiPower(): Int {
        val power = baseUnit.getAiPower() * (1000 + (1 + promotions.numberOfPromotions) * 125) / 1000
        return power * health / getMaxHealth()
    }

    @Readonly
    fun getOtherEscortUnit(): MapUnit? {
        if (!::currentTile.isInitialized) return null // In some cases we might not have the unit placed on the map yet
        if (isCivilian()) return getTile().militaryUnit
        if (isMilitary()) return getTile().civilianUnit
        return null
    }

    @Readonly
    fun isEscorting(): Boolean {
        if (escorting) {
            if (getOtherEscortUnit() != null) return true
            escorting = false
        }
        return false
    }

    @Readonly
    fun threatensCiv(civInfo: Civilization): Boolean {
        if (getTile().getOwner() == civInfo)
            return true
        return getTile().neighbors.any { it.getOwner() == civInfo }
    }

    /** Deep clone an ArrayList of [UnitMovementMemory]s. */
    @Readonly private fun ArrayList<UnitMovementMemory>.copy() = ArrayList(this.map { it.clone() })

    //endregion
    //region state-changing functions

    fun setTransients(ruleset: Ruleset) {
        promotions.setTransients(this)
        baseUnit = ruleset.units[name]
                ?: throw java.lang.Exception("Unit $name is not found!")

        for (status in statusMap.values) status.setTransients(this)
        updateUniques()
        if (action == UnitActionType.Automate.value){
            automated = true
            action = null
        }
    }

    fun updateUniques() {
        val otherUniqueSources = promotions.getPromotions(sorted = true).flatMap { it.uniqueObjects } +
            statusMap.values.flatMap { it.uniques }
        val uniqueSources = baseUnit.rulesetUniqueObjects.asSequence() + otherUniqueSources

        tempUniquesMap = UniqueMap(uniqueSources)
        nonUnitUniquesMap = UniqueMap(otherUniqueSources)
        cache.updateUniques()
    }

    fun copyStatisticsTo(newUnit: MapUnit, isUpgrade: Boolean = false) {
        // CvUnit::convert (V:CvUnit.cpp:1937-1993) sets every promotion of the new unit anew: the old unit's one is kept (unless it is lost on upgrade),
        // one the destination type lists for free or a policy grants is given, and nothing else stays. A promotion that only CvUnit::init's trait grant
        // gave the new unit is therefore not kept unless the old unit has it: a Japanese unit whose Bushido became a virtue does not get Bushido again.
        val upgradeLoss = isUpgrade && civ.gameInfo.ruleset.modOptions.constants.promotionLostOnUpgradeLikeVp
        val traitOnly = HashSet<String>()
        if (isUpgrade) VpTraitPromotions.forEach(newUnit) { if (it !in newUnit.baseUnit.promotions) traitOnly.add(it) }
        val grantedAtCreation = if (!upgradeLoss) emptySet() else HashSet(newUnit.promotions.promotions).also { it.removeAll(traitOnly) }
        newUnit.originCityId = originCityId // CvUnit::convert
        newUnit.health = health
        val damage = getMaxHealth() - health
        newUnit.instanceName = instanceName
        newUnit.currentMovement = currentMovement
        newUnit.attacksThisTurn = attacksThisTurn
        newUnit.timesAttackedBy = HashMap(timesAttackedBy)
        newUnit.isTransported = isTransported
        for (promotion in newUnit.promotions.promotions)
            if (promotion !in promotions.promotions && promotion !in traitOnly)
                promotions.addPromotion(promotion, isFree = true)

        newUnit.promotions = promotions.clone(newUnit)
        if (upgradeLoss) {
            for (promotion in newUnit.promotions.getPromotions().filter {
                it.hasUnique(UniqueType.LostWhenUpgraded) && it.name !in grantedAtCreation
            }.toList()) newUnit.promotions.removePromotion(promotion.name)
        }
        newUnit.automated = automated
        newUnit.action = action // Needed too for Unit Overview action column

        newUnit.updateUniques()
        // CvUnit::convert: setDamage(min(old damage, new maximum - 1)), the unit keeps the damage, not the hit points, and is not killed by a smaller maximum
        if (civ.gameInfo.ruleset.modOptions.constants.unitMaxHitPointsLikeVp)
            newUnit.health = newUnit.getMaxHealth() - damage.coerceIn(0, newUnit.getMaxHealth() - 1)
        newUnit.updateVisibleTiles()
    }

    /**
     * Update this unit's cache of viewable tiles and its civ's as well.
     */
    fun updateVisibleTiles(updateCivViewableTiles: Boolean = true, explorerPosition: HexCoord? = null):Unit = timeThis("MapUnit.updateVisibleTiles") {
        val oldViewableTiles = viewableTiles

        viewableTiles = when {
            hasUnique(UniqueType.NoSight) -> hashSetOf(getTile()) // 0 sight distance still means we can see the Tile we're in
            hasUnique(UniqueType.CanSeeOverObstacles) ->
                getTile().getTilesInDistance(getVisibilityRange()).toHashSet() // it's that simple
            else -> getTile().getViewableTilesList(getVisibilityRange()).toHashSet()
        }

        // Set equality automatically determines if anything changed - https://kotlinlang.org/api/latest/jvm/stdlib/kotlin.collections/-abstract-set/equals.html

        val shouldUpdateTiles = updateCivViewableTiles && oldViewableTiles != viewableTiles
                // Don't bother updating if all previous and current viewable tiles are within our borders
                && (oldViewableTiles.any { it !in civ.cache.ourTilesAndNeighboringTiles }
                || viewableTiles.any { it !in civ.cache.ourTilesAndNeighboringTiles })

        if (!shouldUpdateTiles) return

        val unfilteredTriggeredUniques = getTriggeredUniques(UniqueType.TriggerUponDiscoveringTile, GameContext.IgnoreConditionals).toList()
        if (unfilteredTriggeredUniques.isNotEmpty()) {
            val newlyExploredTiles = viewableTiles.filter { !it.isExplored(civ) }
            for (tile in newlyExploredTiles) {
                val state = cache.state
                for (unique in unfilteredTriggeredUniques) {
                    if (unique.getModifiers(UniqueType.TriggerUponDiscoveringTile)
                            .any { tile.matchesFilter(it.params[0], civ) }
                        && unique.conditionalsApply(state)
                    )
                        UniqueTriggerActivation.triggerUnique(unique, this)
                }
            }
        }

        if (cache.gainsXpFromScouting) gainScoutingXp()

        civ.cache.updateViewableTiles(explorerPosition)
    }

    /**
     *  StageForms2, CvPlot::setRevealed and CvUnit::setXY (scoutingXpLikeVp, the unique `Gains XP from scouting`): the tiles this unit sees that its civilization has not explored yet
     *  count 1 each, a natural wonder BALANCE_SCOUT_XP_RANDOM_VALUE, ancient ruins a third of it and a resource the civilization can see a fourth; BALANCE_SCOUT_XP_DENOMINATOR of them
     *  are one experience point. City-states and barbarians gain nothing. Called before the civilization explores the tiles, so that they are still new. The original awards the
     *  experience when the unit has moved, this when the unit's sight has changed (it moved, or its sight range did).
     */
    private fun gainScoutingXp() {
        if (civ.isBarbarian || civ.isCityState) return
        val constants = civ.gameInfo.ruleset.modOptions.constants
        var points = 0
        for (tile in viewableTiles) {
            if (tile.isExplored(civ)) continue
            points += when {
                tile.isNaturalWonder() -> constants.scoutXpRandomValue
                tile.tileImprovement?.isAncientRuinsEquivalent(cache.state) == true -> constants.scoutXpRandomValue / 3
                tile.tileResource != null && civ.canSeeResource(tile.tileResource) -> constants.scoutXpRandomValue / 4
                else -> 1
            }
        }
        if (points > 0) promotions.gainExperienceTimes100(points * 100 / constants.scoutXpDenominator)
    }

    /** Can accept a negative number to gain movement points */
    fun useMovementPoints(amount: Float) {
        if (amount > 0 && vpFortified != null) vpFortified = false
        turnsFortified = 0
        currentMovement -= amount
        if (currentMovement < 0) currentMovement = 0f
        if (amount < 0) {
            val maxMovement = getMaxMovement().toFloat()
            if (currentMovement > maxMovement) currentMovement = maxMovement
        }
    }

    fun fortify() {
        action = "Fortify"
    }

    fun fortifyUntilHealed() {
        action = "Fortify until healed"
    }

    fun fortifyIfCan() {
        if (canFortify()) fortify()
    }

    fun doAction() {
        if (action == null && !isAutomated()) return
        if (!hasMovement()) return  // We've already done stuff this turn, and can't do any more stuff
        if (isEscorting() && !getOtherEscortUnit()!!.hasMovement()) return

        val enemyUnitsInWalkingDistance = movement.getDistanceToTiles().keys
                .filter { it.militaryUnit != null && civ.isAtWarWith(it.militaryUnit!!.civ) }
        if (enemyUnitsInWalkingDistance.isNotEmpty()) {
            if (isMoving()) // stop on enemy in sight
                action = null
            if (!(isExploring() || isAutomated()))  // have fleeing code
                return  // Don't you dare move.
        }

        val currentTile = getTile()

        if (isMoving()) {
            val destinationTile = getMovementDestination()
            if (!movement.canReach(destinationTile)) { // That tile that we were moving towards is now unreachable -
                // for instance we headed towards an unknown tile and it's apparently unreachable
                action = null
                return
            }
            val gotTo = movement.headTowards(destinationTile)
            if (gotTo == currentTile) { // We didn't move at all
                // pathway blocked? Are we still at the same spot as start of turn?
                if (movementMemories.last().position == currentTile.position)
                    action = null
                return
            }
            if (gotTo.position == destinationTile.position) action = null
            if (hasMovement()) doAction()
            return
        }

        if (isAutomated()) UnitAutomation.automateUnitMoves(GameView(civ.gameInfo, civ).getMapUnitView(this))

        if (isExploring()) UnitAutomation.automatedExplore(GameView(civ.gameInfo, civ).getMapUnitView(this))
    }

    fun healBy(amount: Int, applyHealingMultiplier: Boolean = true) {
        health += amount *
                if (applyHealingMultiplier && hasUnique(UniqueType.HealingEffectsDoubled, checkCivInfoUniques = true)) 2
                else 1
        if (health > getMaxHealth()) health = getMaxHealth() // CvUnit::setDamage: range(damage, 0, GetMaxHitPoints())
        cache.updateUniques()
    }

    fun takeDamage(amount: Int) {
        health -= amount
        if (health > getMaxHealth()) health = getMaxHealth() // For cheating modders, e.g. negative tile damage
        if (health < 0) health = 0
        if (health == 0) destroy()
        else cache.updateUniques()
    }

    /** CvUnit::addDamageReceivedThisTurn: combat and citadel damage count, terrain and enemy-territory damage do not */
    fun addDamageReceivedThisTurn(amount: Int) {
        damageTakenThisTurn += amount
    }

    /** CvUnit::flipDamageReceivedPerTurn, at the start of the owner's turn */
    fun flipDamageReceivedPerTurn() {
        damageTakenLastTurn = damageTakenThisTurn
        damageTakenThisTurn = 0
    }

    /** CvUnit::isProjectedToDieNextTurn: last turn's damage would kill the unit now */
    @Readonly fun isProjectedToDieNextTurn() = damageTakenLastTurn > health

    fun destroy(destroyTransportedUnit: Boolean = true) {
        stopEscorting()
        currentMovement = 0f
        civ.units.removeUnit(this)
        if (::currentTile.isInitialized) {
            val currentPosition = getTile().position
            civ.attacksSinceTurnStart.addAll(attacksSinceTurnStart.asSequence().map { Civilization.HistoricalAttackMemory(this.name, currentPosition, it.toHexCoord()) })
            removeFromTile()
            civ.cache.updateViewableTiles()
            if (destroyTransportedUnit) {
                // all transported units should be destroyed as well
                currentTile.getUnits().filter { it.isTransported && isTransportTypeOf(it) }
                        .toList() // because we're changing the list
                        .forEach { unit -> unit.destroy() }
            }
        }

        isDestroyed = true
    }

    /** @param keepsPromotions `false` for a gift by the player (CvUnit::gift): the unit then loses its `Lost when the unit is gifted` promotions (giftPromotionLossLikeVp, see [losePromotionsOnGift]) */
    fun gift(recipient: Civilization, keepsPromotions: Boolean = true) {
        stopEscorting()
        civ.units.removeUnit(this)
        civ.cache.updateViewableTiles()
        // all transported units should be gift as well
        currentTile.getUnits().filter { it.isTransported && isTransportTypeOf(it) }
                .forEach { unit -> unit.gift(recipient, keepsPromotions) }
        val giver = civ
        assignOwner(recipient)
        if (recipient.isCityState && giver.isMajorCiv) giftedBy = giver.civID
        if (!keepsPromotions) losePromotionsOnGift()
        recipient.cache.updateViewableTiles()
    }

    /**
     *  StageForms2, CvUnit::convert with bIsGift (the new unit gets a promotion of the old one only if it is not LostOnGifting, else only the free promotions of its unit type):
     *  with ModConstants.giftPromotionLossLikeVp the promotions with the unique `Lost when the unit is gifted` that the unit's type does not give for free are removed.
     */
    private fun losePromotionsOnGift() {
        if (!civ.gameInfo.ruleset.modOptions.constants.giftPromotionLossLikeVp) return
        for (promotion in promotions.getPromotions().filter { it.hasUnique(UniqueType.LostWhenGifted) && it.name !in baseUnit.promotions }.toList())
            promotions.removePromotion(promotion.name)
    }

    /** Destroys the unit and gives stats if its a great person */
    fun consume() {
        grantSupplyWhenExpended()
        civ.forEachTriggeredUnique(UniqueType.TriggerUponExpendingUnit, triggerFilter = { matchesFilter(it.params[0]) }) { unique ->
            UniqueTriggerActivation.triggerUnique(unique, this,
                triggerNotificationText = "due to expending our [${this.name}]")
        }
        destroy()
    }

    /**
     *  CvPlayer::DoGreatPersonExpended (V:CvPlayer.cpp:28895-28899): the sum of the unit's [UniqueType.UnitSupplyWhenExpended] (VP: SupplyCapBoost + MilitaryCapChange) is added to
     *  the civilization's supply for good, if positive. Only with ModConstants `unitSupplyLikeVp` and `unitSupplyExpendedGreatPeopleLikeVp`.
     */
    private fun grantSupplyWhenExpended() {
        val constants = civ.gameInfo.ruleset.modOptions.constants
        if (!constants.unitSupplyLikeVp || !constants.unitSupplyExpendedGreatPeopleLikeVp) return
        val supply = baseUnit.supplyWhenExpended
        if (supply > 0) civ.unitSupplyFromExpendedGreatPeople += supply
    }

    fun removeFromTile() {
        currentTile.removeUnit(this)
        currentTile.promoteEmbarkedUnit() // an embarked unit that shared the tile with us takes our slot
    }


    /** Return null if military on tile, or no civilian */
    // Could be local to moveThroughTile, therefore left in the state-changing region
    private fun Tile.getUnguardedCivilian(attacker: MapUnit): MapUnit? {
        return when {
            militaryUnit != null && militaryUnit != attacker -> null
            civilianUnit != null -> civilianUnit!!
            else -> null
        }
    }

    fun moveThroughTile(tile: Tile) {
        if (vpFortified != null && hasTile() && currentTile != tile) vpFortified = false
        // addPromotion requires currentTile to be valid because it accesses ruleset through it.
        // getAncientRuinBonus, if it places a new unit, does too
        currentTile = tile
        // The state also needs to be valid for uniques to see the cached version
        cache.state = GameContext(this)
        // The improvement may get removed if it has ruins effects or is a barbarian camp, and will still be needed if removed
        val improvement = tile.tileImprovement


        // To allow triggering on barb camps and ruins, must happen before entering them
        val triggeredUniques = getTriggeredUniques(UniqueType.TriggerUponEnteringTile) { tile.matchesFilter(it.params[0]) }
        for (triggeredUnique in triggeredUniques)
            UniqueTriggerActivation.triggerUnique(triggeredUnique, this)

        // clearEncampment must run first, because removing the improvement will invalidate quests, and both functions do so.
        if (!civ.isBarbarian && tile.isBarbarianEncampment())
            clearEncampment(tile)
        if (civ.isMajorCiv && improvement?.isAncientRuinsEquivalent(cache.state) == true)
            getAncientRuinBonus(tile)

        // Check whether any civilians without military units are there.
        // Keep in mind that putInTile(), which calls this method,
        // might have already placed your military unit in this tile.
        val unguardedCivilian = tile.getUnguardedCivilian(this)
        // Capture Enemy Civilian Unit if you move on top of it
        if (isMilitary() && unguardedCivilian != null && civ.isAtWarWith(unguardedCivilian.civ)) {
            BattleUnitCapture.captureCivilianUnit(MapUnitCombatant(this), MapUnitCombatant(tile.civilianUnit!!))
        }

        val promotionUniques = tile.neighbors
                .flatMap { it.allTerrains }
                .flatMap { it.getMatchingUniques(UniqueType.TerrainGrantsPromotion) }
        for (unique in promotionUniques) {
            if (!this.matchesFilter(unique.params[2])) continue
            val promotion = unique.params[0]
            promotions.addPromotion(promotion, true)
        }

        updateVisibleTiles(true, currentTile.position)

        BarbarianConversion.convertAdjacentBarbarians(this)
    }

    fun putInTile(tile: Tile) {
        when {
            !movement.canMoveTo(tile) -> {
                val currentTile = if (hasTile()) currentTile else null
                throw IllegalStateException("Unit $name of ${civ.civID} at $currentTile can't be put in tile $tile, reason: ${movement.getCannotMoveToReason(tile)}")
            }
            baseUnit.isAirUnit() -> tile.airUnits.add(this)
            else -> tile.placeUnit(this)
        }
        // this check is here in order to not load the fresh built unit into carrier right after the build
        if (baseUnit.isAirUnit()){
            if (!tile.isCityCenter()) isTransported = true
            else {
                val city = tile.getCity()!!
                // Tile units includes us, we were just added. With airBasingLikeVp a unit enters while the slots in use without it are fewer than
                // the capacity (CvUnit::canRebaseAt), so the one that was already full is the overflow, whatever the unit's cost
                isTransported = if (civ.gameInfo.ruleset.modOptions.constants.airBasingLikeVp)
                    city.getAirUnitSlotsUsed() - airUnitCapacityCost() >= city.getMaxAirUnits()
                else tile.getUnits().count { it.type.isAirUnit() && !it.isTransported } > city.getMaxAirUnits()
            }
        }
        moveThroughTile(tile)
        cache.updateUniques()
    }

    fun startEscorting() {
        if (getOtherEscortUnit() != null) {
            escorting = true
            getOtherEscortUnit()!!.escorting = true
        } else {
            escorting = false
        }
        movement.clearPathfindingCache()
    }

    fun stopEscorting() {
        getOtherEscortUnit()?.escorting = false
        escorting = false
        if (::currentTile.isInitialized) // Can cause an error if the unit has not been placed on the map yet.
            movement.clearPathfindingCache()
    }

    /** @param withReward `false` if the unit did not conquer the camp but only took over the Barbarians in it: nothing is earned then (CvBeliefHelpers::ConvertBarbarianUnit) */
    internal fun clearEncampment(tile: Tile, withReward: Boolean = true) {
        // Notify City-States that this unit cleared a Barbarian Encampment, required for quests
        // Do this before removing the improvement, otherwise removeImprovement would obsolete the quest
        civ.gameInfo.getAliveCityStates()
            .forEach { it.questManager.barbarianCampCleared(civ, tile.position) }

        tile.addArchaeologyRecord(ArtifactClasses.BarbarianCamp, civ)
        tile.removeImprovement()
        if (!withReward) return

        var goldGained = civ.getDifficulty().clearBarbarianCampReward.toFloat()

        // German unique
        civ.forEachMatchingUnique(UniqueType.GainFromEncampment) { unique ->
            goldGained += unique.params[0].toInt()
            val recruitedUnit = civ.gameInfo.barbarians.spawnBarbarian(tile, civ)
                ?: return@forEachMatchingUnique
            recruitedUnit.health = recruitedUnit.getMaxHealth()
            recruitedUnit.currentMovement = 0f
            civ.addNotification(
                "An enemy [${recruitedUnit.name}] has joined us!",
                MapUnitAction(recruitedUnit),
                NotificationCategory.War,
                recruitedUnit.name
            )
        }
        
        goldGained *= civ.gameInfo.speed.goldCostModifier
        
        // Songhai unique
        civ.forEachMatchingUnique(UniqueType.GoldFromEncampmentsAndCities, cache.state) { unique ->
            goldGained *= unique.params[0].toPercent()
        }

        civ.addGold(goldGained.toInt())
        civ.addNotification(
                "We have captured a barbarian encampment and recovered [${goldGained.toInt()}] gold!",
                tile.position,
                NotificationCategory.War,
                NotificationIcon.Gold
        )
    }

    /** CvUnit::GetScrapGold: what disbanding this unit in its own territory gives, with the units it carries */
    @Readonly
    fun getScrapGold(): Int = baseUnit.getDisbandGold(civ, 100 * health / getMaxHealth()) +
        currentTile.getUnits().filter { it.isTransported && isTransportTypeOf(it) }.sumOf { it.getScrapGold() }

    fun disband() {
        // Safeguard against running on already destroyed instances
        if (isDestroyed) return

        // evacuation of transported units before disbanding, if possible. toListed because we're modifying the unit list.
        for (unit in currentTile.getUnits()
                .filter { it.isTransported && isTransportTypeOf(it) }
                .toList()
        ) {
            // if we disbanded a unit carrying other units in a city, the carried units can still stay in the city
            if (currentTile.isCityCenter() && unit.movement.canMoveTo(currentTile)) {
                unit.isTransported = false
                continue
            }
            // if no "fuel" to escape, should be disbanded as well
            if (unit.currentMovement < Constants.minimumMovementEpsilon)
                unit.disband()
            // let's find closest city or another carrier where it can be evacuated
            val tileCanMoveTo = unit.currentTile.getTilesInDistance(unit.getAirUnitMovementRange())
                    .filterNot { it == currentTile }.firstOrNull { unit.movement.canMoveTo(it) }

            if (tileCanMoveTo != null)
                unit.movement.moveToTile(tileCanMoveTo)
            else
                unit.disband()
        }

        val scrapGold = getScrapGold()
        destroy()
        if (currentTile.getOwner() == civ)
            civ.addGold(scrapGold)
        if (civ.isDefeated()) civ.destroy()
    }

    private fun getAncientRuinBonus(tile: Tile) {
        tile.addArchaeologyRecord(ArtifactClasses.AncientRuin, civ)
        tile.removeImprovement()
        // CvPlayer::doGoody presents valid rewards to a human picker, while ordinary explorers
        // continue to draw a weighted random reward. AI pickers use that ordinary draw too.
        if (hasUnique(UniqueType.ChooseAncientRuinsReward) && civ.isHuman() && !civ.isAIOrAutoPlaying())
            civ.ruinsManager.offerChoice(this)
        else
            civ.ruinsManager.selectNextRuinsReward(this)
    }

    /** Assigns ownership to [civInfo], updating its [unit manager][Civilization.units] and our [cache].
     *
     *  Used during game load to rebuild the transient `UnitManager.unitList` from Tile data.
     *  Cannot be used to reassign from one civ to another - doesn't remove from old owner.
     */
    fun assignOwner(civInfo: Civilization, updateCivInfo: Boolean = true) {
        owner = civInfo.civID
        this.civ = civInfo
        civInfo.units.addUnit(this, updateCivInfo)
        // commit named "Fixed game load": GameInfo.setTransients code flow and dependency requirements
        // may lead to this being called before our own setTransients
        if (::baseUnit.isInitialized)
            cache.updateUniques()
    }

    fun capturedBy(captor: Civilization) {
        civ.units.removeUnit(this)
        assignOwner(captor)
        currentMovement = 0f
        // It's possible that the unit can no longer stand on the tile it was captured on.
        // For example, because it's embarked and the capturing civ cannot embark units yet.
        if (!movement.canPassThrough(getTile())) {
            movement.teleportToClosestMoveableTile()
        }
    }

    /** Add the current position and the most recent movement type to [movementMemories]. Called once at end and once at start of turn, and at unit creation. */
    fun addMovementMemory() {
        movementMemories.add(UnitMovementMemory(getTile().position, mostRecentMoveType))
        while (movementMemories.size > 2) { // O(n) but n == 2.
            // Keep at most one arrow segment— A lot of the time even that won't be rendered because the two positions will be the same.
            // When in the unit's turn— I.E. For a player unit— The last two entries will be from .endTurn() followed by from .startTurn(), so the segment from .movementMemories will have zero length. Instead, what gets seen will be the segment from the end of .movementMemories to the unit's current position.
            // When not in the unit's turn— I.E. For a foreign unit— The segment from the end of .movementMemories to the unit's current position will have zero length, while the last two entries here will be from .startTurn() followed by .endTurn(), so the segment here will be what gets shown.
            // The exception is when a unit changes position when not in its turn, such as by melee withdrawal or foreign territory expulsion. Then the segment here and the segment from the end of here to the current position can both be shown.
            movementMemories.removeAt(0)
        }
    }

    @Readonly fun getStatus(name:String): UnitStatus? = statusMap[name]
    @Readonly fun hasStatus(name:String): Boolean = getStatus(name) != null

    fun setStatus(name:String, turns:Int){
        val existingStatus = getStatus(name)
        if (existingStatus != null){
            if (turns > existingStatus.turnsLeft) existingStatus.turnsLeft = turns
            return
        }

        val status = UnitStatus(name, turns)
        status.setTransients(this)
        statusMap[status.name] = status
        updateUniques()

        for (unique in getTriggeredUniques(UniqueType.TriggerUponStatusGain){ it.params[0] == name })
            UniqueTriggerActivation.triggerUnique(unique, this)
    }

    fun removeStatus(name:String){
        statusMap.remove(name) ?: return

        updateUniques()

        for (unique in getTriggeredUniques(UniqueType.TriggerUponStatusLoss){ it.params[0] == name })
            UniqueTriggerActivation.triggerUnique(unique, this)
    }


    @Readonly fun isNuclearWeapon() = hasUnique(UniqueType.NuclearWeapon)
    //endregion

    companion object {
        /** MAX_HIT_POINTS, and the `MaxHitPoints` of every unit of Vox Populi: the maximum of a unit before the promotions' `[amount] maximum hit points` */
        const val BASE_MAX_HEALTH = 100
    }
}
