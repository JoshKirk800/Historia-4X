package com.unciv.logic.battle

import com.unciv.logic.automation.unit.tactical.Deployment
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType
import yairm210.purity.annotations.Readonly
import kotlin.math.max

/**
 * The combat result columns of Vox Populi's UnitPromotions, each a stored sum on the unit (CvUnit::setPromotionActive, V:CvUnit.cpp:28026, 28115, 28117):
 * ChangeDamageValue, TileDamageIfNotMoved and InfluenceFromCombatXpTimes100. Every function is zero without the ModConstants switch
 * `promotionCombatResultColumnsLikeVp` and without a unique that carries the column. A promotion value is a unit effect, not a civilization
 * effect: only the unit's own uniques (promotions and unit type) are read.
 */
object VpPromotionResultColumns {
    @Readonly
    private fun enabled(civ: Civilization) = civ.gameInfo.ruleset.modOptions.constants.promotionCombatResultColumnsLikeVp

    @Readonly
    private fun sum(unit: MapUnit, type: UniqueType): Int {
        if (!enabled(unit.civ)) return 0
        var total = 0
        unit.forEachMatchingUnique(type) { total += it.params[0].toInt() }
        return total
    }

    /** CvUnit::getChangeDamageValue. */
    @Readonly
    fun changeDamage(unit: MapUnit): Int = sum(unit, UniqueType.ChangeDamageValue)

    /** CvUnit::GetTileDamageIfNotMoved. */
    @Readonly
    fun tileDamageIfNotMoved(unit: MapUnit): Int = sum(unit, UniqueType.TileDamageIfNotMoved)

    /** CvUnit::GetInfluenceFromCombatXPTimes100. */
    @Readonly
    fun influenceFromCombatXp(unit: MapUnit): Int = sum(unit, UniqueType.InfluenceFromCombatXp)

    /**
     * A damage that [unit] takes with its ChangeDamageValue added and the result not below 0 (V:CvUnit.cpp:5299-5306, 5374-5381, 5401-5408, 17792, 17890, 17906;
     * V:CvCity.cpp:33322-33329). The `max(0, ...)` is applied only when the unit has a change, so a damage of 0 or more is not touched without one.
     */
    @Readonly
    fun withChangeDamage(damage: Int, unit: MapUnit): Int {
        val change = changeDamage(unit)
        return if (change == 0) damage else max(0, damage + change)
    }

    /**
     * CvUnit::hasMoved as read when the combat info is generated (CvUnitCombat::GenerateRangedCombatInfo, V:CvUnitCombat.cpp:600): the unit has lost movement this turn
     * ([Deployment.hasMoved], CvUnit::changeMoves, V:CvUnit.cpp:21687-21690) or has made an attack (CvUnit::setMadeAttack sets the flag, V:CvUnit.cpp:25421).
     * Historia spends the attack's movement after the fight, so [MapUnit.attacksThisTurn] counts the attacks made before this one.
     */
    fun hasMoved(unit: MapUnit): Boolean = unit.attacksThisTurn > 0 || Deployment.hasMoved(unit)

    /** The influence, in hundredths, for [experience] points of combat XP: GetInfluenceFromCombatXPTimes100() x iUnitExperienceTimes100 / 100 (V:CvUnit.cpp:22029). */
    @Readonly
    fun influenceTimes100(column: Int, experience: Int): Int = column * (experience * 100) / 100

    /**
     * The City-State that gets the influence (V:CvUnit.cpp:22000-22026): of the alive City-States the unit's civilization has met, that are not at war with it,
     * have no permanent ally and can have an ally, the one with the city nearest to the unit; the first one wins a tie. VP loops the minor
     * civilizations by player ID, Historia by the order of the game's civilizations.
     */
    @Readonly
    fun nearestCityState(unit: MapUnit): Civilization? {
        val civ = unit.civ
        val position = unit.getTile()
        var nearest: Civilization? = null
        var minDistance = Int.MAX_VALUE
        for (cityState in civ.gameInfo.getAliveCityStates()) {
            if (!civ.knows(cityState)) continue
            if (cityState.noAlly || cityState.permanentAllyCiv != null || cityState.isAtWarWith(civ)) continue
            for (city in cityState.cities) {
                val distance = position.aerialDistanceTo(city.getCenterTile())
                if (distance < minDistance) {
                    minDistance = distance
                    nearest = cityState
                }
            }
        }
        return nearest
    }

    /**
     * CvUnit::changeExperienceTimes100's influence block (V:CvUnit.cpp:21996-22030) for a unit with the [column] sum ([influenceFromCombatXp]) that gains [experience]
     * (after the unit's, the civilization's and the handicap's bonuses, before the experience cap) in a fight: only a major civilization's unit.
     * The caller has checked that the sum is positive.
     */
    fun giveInfluenceFromCombatXp(unit: MapUnit, column: Int, experience: Int) {
        if (!unit.civ.isMajorCiv) return
        val cityState = nearestCityState(unit) ?: return
        cityState.getDiplomacyManager(unit.civ)!!.addInfluence(influenceTimes100(column, experience) / 100f)
    }
}
