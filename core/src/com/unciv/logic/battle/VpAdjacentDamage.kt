package com.unciv.logic.battle

import com.unciv.logic.automation.diplomacy.DiplomacyEvents
import com.unciv.logic.civilization.LocationAction
import com.unciv.logic.civilization.NotificationCategory
import com.unciv.logic.civilization.NotificationIcon
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.tile.Tile
import com.unciv.models.ruleset.unique.UniqueType

/** VP promotion values are unit effects, not civilization effects. */
fun vpSplashAmount(unit: MapUnit): Int =
    unit.getMatchingUniques(UniqueType.SplashDamageVpPromotion).sumOf { it.params[0].toInt() }

/** CvUnit::getAOEDamageOnKill (V:CvUnit.cpp:22592-22596): a unit effect like [vpSplashAmount], the civilization is not a source. */
fun vpAoeOnKillAmount(unit: MapUnit): Int =
    unit.getMatchingUniques(UniqueType.AoeDamageOnKillVpPromotion).sumOf { it.params[0].toInt() }

/**
 * Snapshot the victims of CvUnit::DoAdjacentPlotDamage (V:CvUnit.cpp:22273-22322).
 * Neighbours are ordered by map coordinate, then by Tile.getUnits' stable slot order;
 * the order affects kill-yield notifications, not which units are selected.
 *
 * Historia has no VP teams, same-landmass ranged restriction, facing or exact native-domain
 * predicate. Its war relationship substitutes for isEnemy(team), and its viewable-tile
 * geometry substitutes for canEverRangeStrikeAt (V:CvUnit.cpp:29195-29244).
 * Set [requireRangeStrike] false for an on-kill effect after advancing to the centre.
 */
fun vpAdjacentVictims(attacker: MapUnit, targetTile: Tile, requireRangeStrike: Boolean = true): List<MapUnit> {
    val source = attacker.currentTile
    val checkRange = requireRangeStrike && source != targetTile
    val range = if (checkRange) attacker.getRange() else 0
    val ignoresLineOfSight = checkRange &&
        (attacker.baseUnit.isAirUnit() || attacker.hasUnique(UniqueType.IndirectFire, checkCivInfoUniques = true))
    val directSight = if (checkRange && !ignoresLineOfSight)
        source.tileMap.getViewableTiles(source.position, range, true).toHashSet() else emptySet()
    val visibleFromSource = if (checkRange)
        source.tileMap.getViewableTiles(source.position, attacker.getVisibilityRange()).toHashSet() else emptySet()
    val result = ArrayList<MapUnit>()
    for (tile in targetTile.neighbors.sortedWith(compareBy({ it.position.x }, { it.position.y }))) {
        if (checkRange) {
            if (source.aerialDistanceTo(tile) > range) continue
            if (!tile.isVisible(attacker.civ) && tile !in visibleFromSource) continue
            if (!ignoresLineOfSight && tile !in directSight) continue
            if (attacker.isEmbarked()) continue
        }
        if (tile.isCityCenter()) continue
        for (victim in tile.getUnits().toList()) {
            if (!attacker.civ.isAtWarWith(victim.civ)) continue
            if (victim.civ.tradeRoutes.isTradeUnit(victim.baseUnit)) continue
            val owner = tile.getOwner()
            if ((owner == null || owner == victim.civ) && tile.isFortificationLikeVp()) continue
            result.add(victim)
        }
    }
    return result
}

/**
 * Apply VP adjacent damage without another combat or regular attack XP. VP's extra-XP-on-kill
 * and pillage-fortifications-on-kill effects (V:CvPlayer.cpp:18409-18427) have no live
 * Historia implementation and are not applied here. Only combat units yield victory rewards.
 */
fun dealVpAdjacentDamage(attacker: MapUnit, targetTile: Tile, amount: Int, requireRangeStrike: Boolean = true) {
    if (amount < 1) return
    val attackerCombatant = MapUnitCombatant(attacker)
    for (victim in vpAdjacentVictims(attacker, targetTile, requireRangeStrike)) {
        val defender = MapUnitCombatant(victim)
        val lethal = amount >= victim.health
        if (lethal && victim.isMilitary()) {
            Battle.awardVictoryInstantYields(attackerCombatant, defender)
            DiplomacyEvents.onUnitKilled(victim.civ, attacker.civ, victim.baseUnit)
        }
        val position = victim.currentTile.position
        defender.takeDamage(amount)
        victim.civ.addNotification(
            "An enemy [${attacker.name}] damaged our [${victim.name}] with splash damage",
            LocationAction(position, attacker.currentTile.position), NotificationCategory.War,
            attacker.name, if (lethal) NotificationIcon.Death else NotificationIcon.War, victim.name
        )
    }
}
