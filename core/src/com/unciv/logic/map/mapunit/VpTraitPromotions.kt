package com.unciv.logic.map.mapunit

import com.unciv.logic.civilization.Civilization
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueType

/**
 *  VP CvUnit::init grants trait promotions by the new unit's combat class (V:CvUnit.cpp:832-845) and, for a promotion a wonder gives the whole civilization (Buildings.FreePromotion:
 *  CvPlayer::processBuilding, V:CvPlayer.cpp:16130-16133), CvPlayer::ChangeFreePromotionCount (V:CvPlayer.cpp:40185-40216) gives it to the units that exist when the wonder is built.
 */
object VpTraitPromotions {
    private fun matches(unit: MapUnit, unique: Unique): Boolean {
        val combatClass = unit.baseUnit.vpCombatClass ?: return false
        return unique.params[0].split(',').any { it.trim() == combatClass }
    }

    /** The units of [civ] that exist now and get the promotion of [unique] ([UniqueType.VpCombatClassesGainPromotion] triggered by a building): those of its classes that lack it. */
    fun existingUnitsToPromote(civ: Civilization, unique: Unique): List<MapUnit> {
        if (!civ.gameInfo.ruleset.modOptions.constants.traitCombatClassPromotionsLikeVp || unique.params[1] !in civ.gameInfo.ruleset.unitPromotions) return emptyList()
        return civ.units.getCivUnits().filter { matches(it, unique) && unique.params[1] !in it.promotions.promotions }.toList()
    }

    fun forEach(unit: MapUnit, action: (String) -> Unit) {
        if (!unit.civ.gameInfo.ruleset.modOptions.constants.traitCombatClassPromotionsLikeVp) return
        if (unit.baseUnit.vpCombatClass == null) return
        unit.civ.forEachMatchingUnique(UniqueType.VpCombatClassesGainPromotion) { unique ->
            if (matches(unit, unique)) action(unique.params[1])
        }
    }
}
