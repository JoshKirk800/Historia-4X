package com.unciv.logic.battle

import com.unciv.logic.MultiFilter
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.tile.Tile
import com.unciv.models.UncivSound
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.UnitType
import yairm210.purity.annotations.Readonly

/** The unit type of VP's `UNITCOMBAT_MOUNTED` combat class (see [MapUnitCombatant.matchesOpponentFilter]). */
private const val MOUNTED_UNIT_TYPE = "Mounted"

open class MapUnitCombatant(val unit: MapUnit) : ICombatant {
    override fun getHealth(): Int = unit.health
    override fun getMaxHealth() = unit.getMaxHealth()
    override fun getCivInfo(): Civilization = unit.civ
    override fun getTile(): Tile = unit.getTile()
    override fun getName(): String = unit.name
    override fun isDefeated(): Boolean = unit.health <= 0
    @Readonly open fun isVpFortified(): Boolean = VpPromotionColumns.isFortified(unit)
    override fun canAttack(): Boolean = unit.canAttack()
    override fun matchesFilter(filter: String, multiFilter: Boolean) = unit.matchesFilter(filter, multiFilter)

    /**
     *  [matchesFilter] as the opponent of a `<vs [filter]>` strength conditional. VP 5.4.8 CvUnit::unitCombatModifier, GetMaxAttackStrength,
     *  GetMaxDefenseStrength, GetRangeCombatDamage...: "hack: mounted units can have secondary combat class" - a unit entry with `IsMounted`
     *  also takes the modifiers against the Mounted combat class (the unit type named [MOUNTED_UNIT_TYPE]) when its own class is another.
     *  With [com.unciv.models.ModConstants.mountedUnitFlagLikeVp] only; [com.unciv.models.ModConstants.mountedClassMatchupLikeVp] also takes
     *  the class from the unit's verified VP combat class.
     */
    @Readonly
    fun matchesOpponentFilter(filter: String): Boolean {
        val constants = unit.civ.gameInfo.ruleset.modOptions.constants
        val flagged = constants.mountedUnitFlagLikeVp && unit.baseUnit.hasUnique(UniqueType.IsMountedUnit)
        // With mountedClassMatchupLikeVp the Mounted class is the unit's verified VP class (UNITCOMBAT_MOUNTED), not Historia's unit type.
        val vpClass = unit.baseUnit.vpCombatClass.takeIf { constants.mountedClassMatchupLikeVp && it != null && it != "NO_VP_COUNTERPART" }
        if (!flagged && vpClass == null) return unit.matchesFilter(filter)
        return MultiFilter.multiFilter(filter, {
            if (it != MOUNTED_UNIT_TYPE) unit.matchesFilter(it, false)
            else flagged || (if (vpClass == null) unit.matchesFilter(it, false) else vpClass == "UNITCOMBAT_MOUNTED")
        })
    }
    override fun getAttackSound() = unit.baseUnit.attackSound.let {
        if (it == null) UncivSound.Click else UncivSound(it)
    }
    override fun isVisibleTo(to: Civilization): Boolean = unit.isVisibleTo(to)

    override fun getNotificationDisplay(leadingText: String): String {
        val isUnitUnnamed = unit.instanceName.isNullOrEmpty()
        return if (isUnitUnnamed)
            leadingText + "[" + unit.name + "]"
        else
            "[" + unit.instanceName + "]"
    }


    override fun takeDamage(damage: Int) {
        // CvUnitCombat: the attacker's and the defender's damage count for CvUnit::isProjectedToDieNextTurn
        unit.addDamageReceivedThisTurn(damage)
        unit.takeDamage(damage)
    }

    override fun getAttackingStrength(defender: ICombatant?): Int {
        val state = GameContext(this, defender, this.getTile(), CombatAction.Attack)
        var extraStrength = 0
        unit.forEachMatchingUnique(UniqueType.StrengthAmount, state) { extraStrength += it.params[0].toInt() }
        // CvUnit::GetMaxAttackStrength: the melee strength is CvUnit::GetBaseCombatStrength, the stored base strength plus the CombatChange of the promotions (V:CvUnit.cpp:16800, 28025)
        return if (isRanged()) unit.baseUnit.rangedStrength + extraStrength
        else unit.baseUnit.strength + extraStrength + VpPromotionColumns.combatChange(unit)
    }

    override fun getDefendingStrength(attacker: ICombatant?): Int {
        val attackedByRanged = attacker?.isRanged() == true
        val state = GameContext(this, attacker, this.getTile(), CombatAction.Defend)
        var extraStrength = 0
        unit.forEachMatchingUnique(UniqueType.StrengthAmount, state) { extraStrength += it.params[0].toInt() }
        return if (unit.isEmbarked() && !isCivilian())
            unit.civ.getEra().embarkDefense
        // CvUnit::GetRangeCombatDamage: a ranged unit uses its ranged strength against a ranged attack "UNLESS it's a boat"
        // VP 5.4.8 CvUnit::GetRangeCombatDamage also uses ranged strength for naval ranged defenders.
        else if (isRanged() && attackedByRanged && (!unit.baseUnit.isWaterUnit ||
                unit.civ.gameInfo.ruleset.modOptions.constants.combatHealthStrengthLikeVp))
            unit.baseUnit.rangedStrength + extraStrength
        // CvUnit::GetMaxDefenseStrength: GetBaseCombatStrength, with the CombatChange of the promotions (V:CvUnit.cpp:16816, 28025)
        else unit.baseUnit.strength + extraStrength + VpPromotionColumns.combatChange(unit)
    }

    override fun getUnitType(): UnitType {
        return unit.type
    }

    override fun toString(): String {
        return unit.name + " of " + unit.civ.civID
    }

    @Readonly 
    fun getMatchingUniques(uniqueType: UniqueType, gameContext: GameContext, checkCivUniques: Boolean): Sequence<Unique> =
        unit.getMatchingUniques(uniqueType, gameContext, checkCivUniques)

    @Readonly
    override fun getTriggeredUniques(
        trigger: UniqueType,
        gameContext: GameContext,
        triggerFilter: (Unique) -> Boolean
    ): Sequence<Unique> {
        return unit.getTriggeredUniques(trigger, gameContext, triggerFilter)
    }

    @Readonly
    fun hasUnique(uniqueType: UniqueType, conditionalState: GameContext? = null): Boolean =
        if (conditionalState == null) unit.hasUnique(uniqueType)
        else unit.hasUnique(uniqueType, conditionalState)
    
    @Readonly
    override fun hashCode() = unit.hashCode()
    @Readonly
    override fun equals(other: Any?) = other is MapUnitCombatant && other.unit == unit


}
