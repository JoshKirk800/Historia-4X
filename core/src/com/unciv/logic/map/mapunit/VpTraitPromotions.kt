package com.unciv.logic.map.mapunit

import com.unciv.models.ruleset.unique.UniqueType

/** VP CvUnit::init grants trait promotions by the new unit's combat class (V:CvUnit.cpp:832-845). */
object VpTraitPromotions {
    fun forEach(unit: MapUnit, action: (String) -> Unit) {
        if (!unit.civ.gameInfo.ruleset.modOptions.constants.traitCombatClassPromotionsLikeVp) return
        val combatClass = unit.baseUnit.vpCombatClass ?: return
        unit.civ.forEachMatchingUnique(UniqueType.VpCombatClassesGainPromotion) { unique ->
            if (unique.params[0].split(',').any { it.trim() == combatClass }) action(unique.params[1])
        }
    }
}
