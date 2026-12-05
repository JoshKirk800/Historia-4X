package com.unciv.logic.automation.unit.tactical

import com.unciv.logic.automation.P6Counters
import com.unciv.logic.automation.civilization.UseGoldAutomation
import com.unciv.logic.automation.strategy.CityDangerAi
import com.unciv.logic.automation.strategy.UnitAiType
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.Building

/**
 *  The switched-on path is a subset of CvTacticalAI::PlotEmergencyPurchases (V:CvTacticalAI.cpp:1746-1790), NOT VP-equivalent:
 *  purchased-unit damage and the default COUNTER roll are not implemented. The legacy path below is unchanged when the switch is off.
 *
 *  The VP path uses zone dominance ordering (NoUnitsVisible is better than Friendly), [CityDangerAi.isUnderSiege] (whose blockade rule
 *  differs from VP), and [CityDangerAi.isInDangerOfFalling] with extraCareful=false (including recently acquired city plot danger).
 *  Building investments use ModConstants.buildingInvestments. Unit investments do not exist (UseGoldAutomation:128 and
 *  UnitProductionAi:43-45), so are treated as disabled, matching VP's BALANCE_UNIT_INVESTMENTS=0 in ref/db/vp.sqlite CustomModOptions.
 *  Departure: VP's BALANCE_PURCHASED_UNIT_DAMAGE=1 default enables the damage guard; Historia has no purchased-unit damage mechanic,
 *  so the guard is skipped (unreachable by construction, not tested). Departure: VP's AI_UNIT_PRODUCTION=0 default chooses COUNTER
 *  on 2 of 5 seeded rolls; the alternative production setting is not modeled (UnitProductionAi:43-45), so garrisoned cities always ask
 *  for DEFENSE (COUNTER roll unreachable by construction, not tested). Defaults are from ref/db/vp.sqlite CustomModOptions.
 *
 *  Legacy: in the zone around one of our cities, on our own land, where enemy units are and we do not
 *  dominate, buy defenses with gold (or faith). Not for city-states. Unless it is our capital, a city the enemy can take next turn is
 *  given up: the money is saved for elsewhere (a high priority target - [TacticalTargets] - in the zone, or within 2 tiles of the city).
 *
 *  Then the city's defensive buildings ([UseGoldAutomation.buyEmergencyBuilding]), and, with fewer than two defenders there, a city bombard
 *  (else ranged) unit if it has no defender or a ship for one, a ship (assault) if it is coastal and has none at sea, and an
 *  attack air unit (else defense air) always.
 */
object EmergencyPurchases {

    /** What one call bought */
    class Result(val buildings: List<Building>, val units: List<MapUnit>)

    /**
     *  @param highPriorityUnits the enemy units that threaten our cities ([TacticalTargetType.HighPriorityUnit] targets), asked for only if needed
     */
    fun plot(civ: Civilization, zone: DominanceZone, map: TacticalMap, highPriorityUnits: () -> Set<MapUnit>): Result? {
        if (civ.gameInfo.ruleset.modOptions.constants.emergencyPurchasesLikeVp) return plotVp(civ, zone)
        if (civ.isCityState) return null
        val city = zone.closestCity ?: return null
        if (city.civ != civ || zone.territory != TacticalTerritory.Friendly || zone.totalEnemyUnitCount <= 0) return null

        // Make sure the city isn't about to fall: abandon hope for it and save the money
        if (!city.isCapital()) {
            val cityTile = city.getCenterTile()
            for (unit in highPriorityUnits()) {
                val tile = unit.getTile()
                if (map.zoneOf(tile)?.id == zone.id || tile.aerialDistanceTo(cityTile) <= TARGETS_NEAR_CITY) return null
            }
        }

        val buildings = UseGoldAutomation.buyEmergencyBuilding(civ, city)
        val units = ArrayList<MapUnit>()
        val tile = city.getCenterTile()
        // Two defenders: assume the city has land and sea ones; one military unit per tile in Unciv, so this is always the case below
        val defender = tile.militaryUnit?.takeIf { it.civ == civ }
        var buyNaval = false
        var buyLand = false
        if (defender == null) {
            buyLand = true
            buyNaval = city.isCoastal()
        } else if (defender.baseUnit.isLandUnit) buyNaval = city.isCoastal()
        else buyLand = true

        if (buyLand) {
            val unit = UseGoldAutomation.buyEmergencyUnit(civ, UnitAiType.CITY_BOMBARD, city)
                ?: UseGoldAutomation.buyEmergencyUnit(civ, UnitAiType.RANGED, city)
            if (unit != null) units.add(unit)
        }
        if (buyNaval) UseGoldAutomation.buyEmergencyUnit(civ, UnitAiType.ASSAULT_SEA, city)?.let { units.add(it) }
        // Always can try to buy air units
        val air = UseGoldAutomation.buyEmergencyUnit(civ, UnitAiType.ATTACK_AIR, city)
            ?: UseGoldAutomation.buyEmergencyUnit(civ, UnitAiType.DEFENSE_AIR, city)
        if (air != null) units.add(air)
        return Result(buildings, units)
    }

    private fun plotVp(civ: Civilization, zone: DominanceZone): Result? {
        P6Counters.hit(P6Counters.EMERGENCY_EVALUATIONS)
        if (zone.isWater) {
            P6Counters.hit(P6Counters.EMERGENCY_WATER)
            return null
        }
        val city = zone.closestCity
        if (city == null || city.civ != civ) {
            P6Counters.hit(P6Counters.EMERGENCY_NO_OWN_CITY)
            return null
        }
        if (CityDangerAi.isInDangerOfFalling(city, extraCareful = false)) {
            P6Counters.hit(P6Counters.EMERGENCY_FALLING)
            return null
        }
        if (zone.dominance <= TacticalDominance.Friendly && !CityDangerAi.isUnderSiege(city)) {
            P6Counters.hit(P6Counters.EMERGENCY_SAFE)
            return null
        }
        val buildings = if (!civ.gameInfo.ruleset.modOptions.constants.buildingInvestments) {
            P6Counters.hit(P6Counters.EMERGENCY_BUILDING_ATTEMPTS)
            UseGoldAutomation.buyEmergencyBuilding(civ, city)
        } else emptyList()
        val garrison = city.getCenterTile().militaryUnit?.civ == civ
        val role = if (garrison) UnitAiType.DEFENSE else UnitAiType.RANGED
        P6Counters.hit(if (role == UnitAiType.DEFENSE) P6Counters.EMERGENCY_DEFENSE_ATTEMPTS else P6Counters.EMERGENCY_RANGED_ATTEMPTS)
        val unit = UseGoldAutomation.buyEmergencyUnit(civ, role, city)
        return Result(buildings, if (unit == null) emptyList() else listOf(unit))
    }

    /** ExtractTargetsForZone: targets not in the zone count if they are within 2 of the zone's city */
    private const val TARGETS_NEAR_CITY = 2
}
