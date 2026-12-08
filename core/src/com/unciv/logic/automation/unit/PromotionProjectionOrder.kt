package com.unciv.logic.automation.unit

/** CvUnit::AI_promotionValue uses separate database-index loops (V:CvUnit.cpp:33117-33394). */
enum class PromotionIndexFamily { TERRAIN, FEATURE, COMBAT_CLASS, DOMAIN }

/** A null slot is an absent VP metadata entry and must not be removed before scoring. */
data class PromotionIndexOrder(
    val family: PromotionIndexFamily,
    val slots: List<PromotionSourceIdentity?>,
)

/**
 * Resolves only an explicitly supplied VP-indexed crosswalk. Historia linked-map order and
 * alphabetical order do not establish VP order. Each live identity must occur exactly once and
 * every non-null source slot must have a VP type; null slots are preserved verbatim.
 */
fun resolvePromotionIndexOrder(
    family: PromotionIndexFamily,
    liveNames: Collection<String>,
    slots: List<PromotionSourceIdentity?>?,
): PromotionProjection<PromotionIndexOrder> {
    if (slots == null) return PromotionProjection.Unprojectable("No VP index crosswalk for $family")
    val identities = slots.filterNotNull()
    if (identities.any { it.vpType.isNullOrEmpty() })
        return PromotionProjection.Unprojectable("A $family source slot has no VP type")
    if (identities.map { it.vpType }.distinct().size != identities.size ||
        identities.map { it.historiaName }.distinct().size != identities.size ||
        liveNames.size != liveNames.toSet().size || identities.map { it.historiaName }.toSet() != liveNames.toSet())
        return PromotionProjection.Unprojectable("The $family index crosswalk is not one-to-one and complete")
    return PromotionProjection.Value(PromotionIndexOrder(family, slots.toList()))
}
