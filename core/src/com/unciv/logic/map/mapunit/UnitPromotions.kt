package com.unciv.logic.map.mapunit

import com.unciv.logic.IsPartOfGameInfoSerialization
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.UniqueTriggerActivation
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.ui.components.extensions.toPercent
import yairm210.purity.annotations.LocalState
import yairm210.purity.annotations.Readonly

/** A promotion that may appear in a promotion tree for a unit.
 *  @property isAdopted The unit already has this promotion
 *  @property isBlockedByUniques The promotion's own uniques currently disallow picking it (`Unavailable`, or unmet `OnlyAvailable` conditionals) */
class AvailablePromotion(val promotion: Promotion, val isAdopted: Boolean, val isBlockedByUniques: Boolean)

class UnitPromotions : IsPartOfGameInfoSerialization {
    // Having this as mandatory constructor parameter would be safer, but this class is part of a
    // saved game and as usual the json deserializer needs a default constructor.
    // Initialization occurs in setTransients() - called as part of MapUnit.setTransients,
    // or copied in clone() as part of the UnitAction `Upgrade`.
    @Transient
    private lateinit var unit: MapUnit

    /** Experience this unit has accumulated on top of the last promotion */
    @Suppress("PropertyName")
    var XP = 0

    /** StageForms2: the hundredths of an experience point on top of [XP] (CvUnit::m_iExperienceTimes100 less 100 x XP), 0 to 99. Only [gainExperienceTimes100] makes any. */
    var xpHundredths = 0

    /**
     *  CvUnit::changeExperienceTimes100 for experience that does not come from combat (scouting, pillaging): barbarians get none, the amount is scaled by the game speed's
     *  experience percent, and what does not make a whole point is kept in [xpHundredths].
     */
    fun gainExperienceTimes100(amountTimes100: Int) {
        if (unit.civ.isBarbarian && amountTimes100 > 0) return
        val scaled = amountTimes100 * unit.civ.gameInfo.speed.experiencePercent / 100
        val total = xpHundredths + scaled
        XP += Math.floorDiv(total, 100)
        xpHundredths = Math.floorMod(total, 100)
    }

    /** The _names_ of the promotions this unit has acquired - see [getPromotions] for object access */
    var promotions = HashSet<String>()
        private set

    /**
     *  The game turn each held timed promotion of this name was gained on, as VP keeps it per unit and promotion (CvUnit::SetTurnPromotionGained, V:CvUnit.cpp:6967-6976, erases a value of 0 or less).
     *  Nothing writes or reads it until `plagueLikeVp` applies VP plagues. A held timed promotion with no entry here has no known start: a later reader should start its timer at load
     *  rather than expire it, so a save made before the entries existed loses nothing.
     */
    var plagueGainedTurns = HashMap<String, Int>()

    /**
     *  the blocked promotion set of CvUnit::IsPromotionBlocked (V:CvUnit.cpp:27724-27728) and CvUnit::SetPromotionBlocked (V:CvUnit.cpp:27730-27741): the names of promotions this unit cannot gain, as a SET that `plagueLikeVp` fills when a promotion with
     *  [UniqueType.BlocksVpPromotion] is gained and empties of that name when it is lost. Not reference counted: of two blockers of one promotion, losing either unblocks it.
     *  Only [VpPlague] writes it.
     */
    var vpBlockedPromotions = HashSet<String>()

    // some promotions don't come from being promoted but from other things,
    // like from being constructed in a specific city etc.
    /** The number of times this unit has been promoted using experience, not counting free promotions */
    var numberOfPromotions = 0

    /**
     *  Dark scorer state: the level counts earned promotions on top of VP's initial one (V:CvUnit.cpp:1310). It is saved as its excess over that one
     *  ([vpExtraLevels], written only when above zero) and as an unknown flag ([vpLevelUnknown], written only when set), so a fresh unit and one holding
     *  only free promotions save exactly as they did before the level existed.
     */
    var vpExtraLevels = 0

    /** The level of this unit is not known: it was promoted before the level was tracked ([setTransients] infers that on load), or someone set it to null. */
    var vpLevelUnknown = false

    /** null when unknown (the history of a save from before level tracking cannot be recovered), else VP's level of the unit. */
    var vpProjectionLevel: Int?
        get() = if (vpLevelUnknown) null else 1 + vpExtraLevels
        set(value) {
            vpLevelUnknown = value == null
            vpExtraLevels = if (value == null) 0 else (value - 1).coerceAtLeast(0)
        }

    /** Gets this unit's promotions as objects.
     *  @param sorted if `true` return the promotions in json order (`false` gives hashset order) for display.
     *  @return a Sequence of this unit's promotions
     */
    @Readonly
    fun getPromotions(sorted: Boolean = false): Sequence<Promotion> = sequence {
        if (promotions.isEmpty()) return@sequence
        val unitPromotions = unit.civ.gameInfo.ruleset.unitPromotions
        if (sorted && promotions.size > 1) {
            for (promotion in unitPromotions.values)
                if (promotion.name in promotions) yield(promotion)
        } else {
            for (name in promotions)
                yield(unitPromotions[name] ?: continue)
        }
    }

    fun setTransients(unit: MapUnit) {
        this.unit = unit
        // A level of one is not saved, and neither is a unit that was never promoted: a save from before level tracking and one holding a first level look alike
        // unless the unit shows an earned promotion. `addPromotion` raises the extra levels with every earned promotion and the count with every one that is not
        // free, so a count with no extra levels, or a held promotion that is free by its own unique, can only come from the old saves: their level is unknown.
        if (vpExtraLevels == 0 && !vpLevelUnknown && (numberOfPromotions > 0 || holdsFreeByUniquePromotion())) vpLevelUnknown = true
    }

    @Readonly
    private fun holdsFreeByUniquePromotion(): Boolean {
        if (promotions.isEmpty()) return false
        val unitPromotions = unit.civ.gameInfo.ruleset.unitPromotions
        return promotions.any { unitPromotions[it]?.hasUnique(UniqueType.FreePromotion) == true }
    }

    /** @return the XP points needed to "buy" the next promotion. 10, 30, 60, 100, 150,... */
    @Readonly fun xpForNextPromotion(): Int = xpCostForPromotionNumber(numberOfPromotions + 1)

    /** @return the XP points needed to "buy" the next [count] promotions. */
    @Readonly
    fun xpForNextNPromotions(count: Int) = (1..count).sumOf {
        xpCostForPromotionNumber(numberOfPromotions + it)
    }

    /** @return the final XP cost for a specific promotion number, including modifiers and rounding */
    @Readonly
    private fun xpCostForPromotionNumber(promotionNumber: Int): Int {
        val baseXpForPromotion = promotionNumber * 10
        return (baseXpForPromotion * promotionCostModifier()).toInt()
    }

    @Readonly
    private fun promotionCostModifier(): Float {
        var totalPromotionCostModifier = 1f
        unit.civ.forEachMatchingUnique(UniqueType.XPForPromotionModifier) { unique ->
            totalPromotionCostModifier *= unique.params[0].toPercent()
        }
        // base case if you don't have any the unique that reduce or higher the promotion cost
        return totalPromotionCostModifier
    }
    
    /** @return Total XP including that already "spent" on promotions */
    @Readonly fun totalXpProduced() = XP + (numberOfPromotions * (numberOfPromotions + 1)) * 5

    /**
     * @return Combined value of all promotions and XP = Number of promotions if all xp is spent + number of free promotions + progress to next promotion
     */
    @Readonly
    fun valueOfPromotionsAndXp(): Float {
        /*
        Consider a unit with:
        - 2 chosen promotions
        - 1 free promotion
        - 50 unspent XP (next promotion costs 30 XP)
        
        Assume the unit spends all its XP on promotions:
        - 3 chosen promotions
        - 1 free promotion
        - 20 unspent XP (next promotion costs 40 XP)
        
        It now has 4 promotions + 50% of the way to the next promotion = a score of 4.50
         */
        var effectiveNumberOfPromotions = numberOfPromotions
        var remainingFreeXp = XP
        while (true) {
            val nextPromotionCost = xpCostForPromotionNumber(effectiveNumberOfPromotions + 1)
            if (remainingFreeXp < nextPromotionCost)
                break
            effectiveNumberOfPromotions++
            remainingFreeXp -= nextPromotionCost
        }
        val progressToNextPromotion = remainingFreeXp.toFloat() / xpCostForPromotionNumber(effectiveNumberOfPromotions + 1)
        val numberOfFreePromotions = promotions.size - numberOfPromotions
        return effectiveNumberOfPromotions + numberOfFreePromotions + progressToNextPromotion
    }
    
    @Readonly
    fun canBePromoted(): Boolean {
        if (getAvailablePromotions().none()) return false
        if (XP >= xpForNextPromotion()) return true
        return getAvailablePromotions().any { it.hasUnique(UniqueType.FreePromotion) }
    }

    fun addPromotion(promotionName: String, isFree: Boolean = false) {
        if (promotions.contains(promotionName)) return
        val ruleset = unit.civ.gameInfo.ruleset
        val promotion = ruleset.unitPromotions[promotionName] ?: return
        val plagueLikeVp = ruleset.modOptions.constants.plagueLikeVp
        if (plagueLikeVp && !VpPlague.mayGain(unit, promotion)) return // CvUnit::setHasPromotion: blocked, stronger plague, work rate

        if (!isFree) {
            // VP increments on promote, including instant healing, but not free grants (V:CvUnit.cpp:13790-13796).
            // No pinned VP promotion has the leader flag. Unknown old-save history stays unknown.
            vpProjectionLevel = vpProjectionLevel?.plus(1)
            if (!promotion.hasUnique(UniqueType.FreePromotion)) {
                XP -= xpForNextPromotion()
                numberOfPromotions++
            }

            for (unique in unit.getTriggeredUniques(UniqueType.TriggerUponPromotion))
                UniqueTriggerActivation.triggerUnique(unique, unit)
        }

        for (unique in unit.getTriggeredUniques(UniqueType.TriggerUponPromotionGain){ it.params[0] == promotionName })
            UniqueTriggerActivation.triggerUnique(unique, unit)

        val maximumBefore = unit.getMaxHealth()
        if (!promotion.hasUnique(UniqueType.SkipPromotion)) {
            promotions.add(promotionName)
            if (plagueLikeVp) VpPlague.onGained(unit, promotion)
        }

        // If we upgrade this unit to its new version, we already need to have this promotion added,
        // so this has to go after the `promotions.add(promotionname)` line.
        doDirectPromotionEffects(promotion)

        unit.updateUniques()
        if (plagueLikeVp && unit.hasTile() && promotionName in promotions && VpPlague.metadata(promotion) != null)
            unit.currentMovement = minOf(unit.currentMovement, unit.getMaxMovement().toFloat())
        unit.keepDamageAfterMaxHealthChange(maximumBefore)
        unit.civ.units.resetNumUnitsToSupply() // CvUnit::changeNoSupply: the promotion may take the unit out of the supply count

        // Since some units get promotions upon construction, they will get the addPromotion from the unit.postBuildEvent
        // upon creation, BEFORE they are assigned to a tile, so the updateVisibleTiles() would crash.
        // So, if the addPromotion was triggered from there, simply don't update
        unit.updateVisibleTiles()  // some promotions/uniques give the unit bonus sight
    }

    fun removePromotion(promotionName: String) {
        val ruleset = unit.civ.gameInfo.ruleset
        val promotion = ruleset.unitPromotions[promotionName]!!

        if (getPromotions().contains(promotion)) {
            val maximumBefore = unit.getMaxHealth()
            promotions.remove(promotionName)
            if (ruleset.modOptions.constants.plagueLikeVp) VpPlague.onLost(unit, promotion)
            unit.updateUniques()
            unit.keepDamageAfterMaxHealthChange(maximumBefore)
            unit.civ.units.resetNumUnitsToSupply()
            unit.updateVisibleTiles()
            
            for (unique in unit.getTriggeredUniques(UniqueType.TriggerUponPromotionLoss){ it.params[0] == promotionName })
                UniqueTriggerActivation.triggerUnique(unique, unit)
        }
    }

    private fun doDirectPromotionEffects(promotion: Promotion) {
        for (unique in promotion.uniqueObjects) {
            if (!unique.conditionalsApply(unit.cache.state) || unique.hasTriggerConditional()) continue
            repeat(unique.getUniqueMultiplier(unit.cache.state)) {
                UniqueTriggerActivation.triggerUnique(unique, unit, triggerNotificationText = "due to our [${unit.name}] being promoted")
            }
        }
    }

    /** Gets all promotions this unit could currently "buy" with enough [XP]
     *  Checks unit type, already acquired promotions, prerequisites and incompatibility uniques.
     */
    @Readonly
    fun getAvailablePromotions(): Sequence<Promotion> {
        return unit.civ.gameInfo.ruleset.unitPromotions.values.asSequence().filter { isAvailable(it) }
    }

    /** VP 5.4.8 CvGameCoreUtils::IsPromotionValidForCivilianUnitType also matches the civilian's specific unit type. */
    @Readonly
    fun isApplicableToUnit(promotion: Promotion): Boolean {
        val civilianByName = unit.civ.gameInfo.ruleset.modOptions.constants.civilianPromotionApplicabilityLikeVp && unit.isCivilian()
            && unit.name in promotion.unitTypes
        val combats = promotion.vpUnitCombats
        val combatClass = unit.baseUnit.vpCombatClass
        // V:CvGameCoreUtils.cpp:847-863 IsPromotionValidForUnitCombatType: the unit's combat class, not its Historia unit type (an Archer and a Melee unit both are Gunpowder units).
        // A class VP has not been verified for (null, NO_VP_COUNTERPART) keeps the unit type; NO_VP_COMBAT_CLASS is a class no promotion lists.
        if (combats != null && combatClass != null && combatClass != "NO_VP_COUNTERPART") return combatClass in combats || civilianByName
        return unit.type.name in promotion.unitTypes || civilianByName
    }

    /** All promotions this unit could have in its promotion tree: those matching its unit type, plus those already adopted. */
    @Readonly
    fun getPromotionTreeCandidates(): List<AvailablePromotion> {
        val state = unit.cache.state
        return unit.civ.gameInfo.ruleset.unitPromotions.values
            .filter { isApplicableToUnit(it) || it.name in promotions }
            .map { promotion ->
                val blocked = !meetsExtraRequirements(promotion) || promotion.hasUnique(UniqueType.Unavailable, state)
                    || promotion.getMatchingUniques(UniqueType.OnlyAvailable, GameContext.IgnoreConditionals)
                        .any { !it.conditionalsApply(state) }
                AvailablePromotion(promotion, promotion.name in promotions, blocked)
            }
    }

    @Readonly fun canAffordPromotions(count: Int): Boolean = XP >= xpForNextNPromotions(count)

    @Readonly
    private fun isAvailable(promotion: Promotion): Boolean {
        if (promotion.name in promotions) return false
        if (!isApplicableToUnit(promotion)) return false
        if (promotion.prerequisites.isNotEmpty() && promotion.prerequisites.none { it in promotions }) return false

        val stateForConditionals = unit.cache.state
        if (!meetsExtraRequirements(promotion)) return false
        if (promotion.hasUnique(UniqueType.Unavailable, stateForConditionals)) return false
        if (promotion.getMatchingUniques(UniqueType.OnlyAvailable, GameContext.IgnoreConditionals)
            .any { !it.conditionalsApply(stateForConditionals) }) return false
        return true
    }

    /** VP 5.4.8 CvUnit::canAcquirePromotion checks the mandatory prerequisite and effective attack range. */
    @Readonly
    private fun meetsExtraRequirements(promotion: Promotion): Boolean {
        val state = unit.cache.state
        // VP 5.4.8 CvUnit::canAcquirePromotion: a MountedOnly promotion is refused to a unit whose unit entry is not IsMounted
        if (unit.civ.gameInfo.ruleset.modOptions.constants.mountedUnitFlagLikeVp
            && promotion.hasUnique(UniqueType.PromotionMountedOnly, state)
            && !unit.baseUnit.hasUnique(UniqueType.IsMountedUnit)) return false
        if (promotion.getMatchingUniques(UniqueType.PromotionRequiresPromotion, state).any { it.params[0] !in promotions }) return false
        if (promotion.getMatchingUniques(UniqueType.PromotionMinimumRange, state).any { unit.getRange() < it.params[0].toInt() }) return false
        if (unit.getRange() > 0 && promotion.getMatchingUniques(UniqueType.PromotionMaximumRange, state)
                .any { unit.getRange() > it.params[0].toInt() }) return false
        return true
    }

    @Readonly
    fun clone(): UnitPromotions {
        @LocalState val toReturn = UnitPromotions()
        toReturn.XP = XP
        toReturn.xpHundredths = xpHundredths
        toReturn.promotions = HashSet(promotions)
        toReturn.plagueGainedTurns = HashMap(plagueGainedTurns)
        toReturn.vpBlockedPromotions = HashSet(vpBlockedPromotions)
        toReturn.numberOfPromotions = numberOfPromotions
        toReturn.vpExtraLevels = vpExtraLevels
        toReturn.vpLevelUnknown = vpLevelUnknown
        return toReturn
    }

    @Readonly
    fun clone(unit: MapUnit): UnitPromotions {
        @LocalState val toReturn = clone()
        toReturn.unit = unit
        return toReturn
    }

    // For json serialization, to not serialize an empty object
    override fun equals(other: Any?): Boolean {
        if (other !is UnitPromotions) return false
        return XP == other.XP && promotions == other.promotions && numberOfPromotions == other.numberOfPromotions && plagueGainedTurns == other.plagueGainedTurns
            && vpBlockedPromotions == other.vpBlockedPromotions && vpExtraLevels == other.vpExtraLevels && vpLevelUnknown == other.vpLevelUnknown
    }
}
