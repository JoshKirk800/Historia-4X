package com.unciv.models.ruleset.unit

/**
 *  Inert generator metadata (`python -m rulegen vpidentity`): one Vox Populi promotion type that a promotion, a unit or a civilization's trait stands for,
 *  with the UnitPromotions columns that Historia has no effect for and that are not 0. Only the promotion value projection reads it.
 *
 *  A column that is missing here is 0 in Vox Populi's row of [type] (V:CvPromotionClasses.cpp:431,609-617 loads them; the pinned database gives each a value
 *  on the few types that have one). The booleans HealOnPillage and RequiresLeadership are 1 when set.
 */
class VpPromotionIdentity {
    /** The `UnitPromotions.Type` of Vox Populi's database, e.g. PROMOTION_WOODSMAN */
    var type = ""
    var roughFromPercent = 0
    var reconChange = 0
    var extraXpOnKill = 0
    var goodyHutYieldBonus = 0
    var healOnPillage = 0
    var minEffectiveHealth = 0
    var requiresLeadership = 0
    var rangedDefenseMod = 0

    /** Trait grants only (Trait_FreePromotionUnitCombats): the Vox Populi combat classes whose units get the promotion; empty means every unit. */
    var unitCombats = ArrayList<String>()
}
