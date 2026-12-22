package com.unciv.logic.battle

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.tile.Tile
import com.unciv.models.ruleset.unique.UniqueType
import yairm210.purity.annotations.Readonly

/**
 * The strength columns of Vox Populi's UnitPromotions, each a stored sum or flag on the unit that VP's strength functions read
 * (CvUnit::setPromotionActive, V:CvUnit.cpp:28025-28027, 28197, 28216). Every function is zero or false without the ModConstants switch
 * `promotionStrengthColumnsLikeVp`, and without a unique that carries the column. A promotion value is a unit effect, not a civilization
 * effect: only the unit's own uniques (promotions and unit type) are read.
 */
object VpPromotionColumns {
    @Readonly
    private fun enabled(civ: Civilization) = civ.gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp

    @Readonly
    private fun sum(unit: MapUnit, type: UniqueType): Int {
        if (!enabled(unit.civ)) return 0
        var total = 0
        unit.forEachMatchingUnique(type) { total += it.params[0].toInt() }
        return total
    }

    /** CvUnit::GetBaseCombatStrength's share of CombatChange (V:CvUnit.cpp:28025). */
    @Readonly
    fun combatChange(unit: MapUnit): Int = sum(unit, UniqueType.BaseCombatChange)

    /** CvUnit::attackFortifiedModifier. */
    @Readonly
    fun attackFortified(unit: MapUnit): Int = sum(unit, UniqueType.AttackFortifiedStrength)

    /** CvUnit::GetFortifiedModifier. */
    @Readonly
    fun fortifiedModifier(unit: MapUnit): Int = sum(unit, UniqueType.FortificationBonus)

    /** CvUnit::GetNoAdjacentUnitModifier. */
    @Readonly
    fun noAdjacentUnit(unit: MapUnit): Int = sum(unit, UniqueType.NoAdjacentUnitStrength)

    /** CvUnit::GetCombatModPerCSAlliance. */
    @Readonly
    fun combatPerAlliance(unit: MapUnit): Int = sum(unit, UniqueType.StrengthPerCityStateAlly)

    /** CvUnit::IsRangedFlankAttack. */
    @Readonly
    fun rangedFlankAttack(unit: MapUnit): Boolean = enabled(unit.civ) && unit.hasUnique(UniqueType.RangedFlankAttack)

    /**
     * CvUnit::IsFortified as Historia has it: the unit has fortified or guards and has built up fortification, which is when its Fortification
     * bonus is above zero. Historia counts fortification turns where VP has a flag, so a unit that has just begun to fortify is not fortified here.
     */
    @Readonly
    fun isFortified(unit: MapUnit): Boolean = unit.getFortificationTurns() > 0

    /** CvPlot::IsFriendlyUnitAdjacent with bCombatUnit (V:CvPlot.cpp:15989-16017): a military unit of the civilization on a tile next to [tile]. */
    @Readonly
    fun friendlyMilitaryUnitAdjacent(civ: Civilization, tile: Tile): Boolean =
        tile.neighbors.any { neighbor -> neighbor.getUnits().any { it.civ == civ && it.isMilitary() } }

    /** CvPlayer::GetNumCSAllies: the alive City-States the civilization is the ally of; none for a City-State or a minor civilization. */
    @Readonly
    fun cityStateAllies(civ: Civilization): Int =
        if (!civ.isMajorCiv) 0 else civ.gameInfo.getAliveCityStates().count { it.allyCiv == civ }
}
