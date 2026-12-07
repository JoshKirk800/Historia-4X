package com.unciv.logic.automation.unit

/** Candidate promotion getters for one combat-class index. */
data class PromotionValueVpClassEntry(
    val unitCombatModifierPercent: Int = 0,
    val unitCombatModifierPercentAttack: Int = 0,
    val unitCombatModifierPercentDefense: Int = 0,
    val combatModPerAdjacentUnitCombatModifierPercent: Int = 0,
    val combatModPerAdjacentUnitCombatAttackModifier: Int = 0,
    val combatModPerAdjacentUnitCombatDefenseModifier: Int = 0,
)

/** Domain identity is explicit so that unscored domain indices are retained in order. */
enum class PromotionValueVpDomain { SEA, AIR, LAND, IMMOBILE, HOVER }

data class PromotionValueVpDomainEntry(
    val domain: PromotionValueVpDomain,
    val domainModifierPercent: Int = 0,
    val domainAttackPercent: Int = 0,
    val domainDefensePercent: Int = 0,
)

/**
 * CvUnit::AI_promotionValue (V:CvUnit.cpp:33311-33394). Both class blocks use the
 * generic and adjacent generic getters: their double counting is VP behaviour. Nonpositive
 * sums are discarded, including penalties. Multipliers affect each extra, not the prior score.
 * Domain entries retain the source's index order; immobile and hover add nothing.
 */
internal fun promotionValueVpClass(input: PromotionValueVpInput, prior: Double): Double {
    val offense = input.offense.coerceIn(1, 20)
    val defense = input.defense.coerceIn(1, 20)
    var value = prior
    for (entry in input.unitCombatClasses) {
        if (entry == null) continue
        val attack = entry.unitCombatModifierPercent + entry.unitCombatModifierPercentAttack +
            entry.combatModPerAdjacentUnitCombatModifierPercent + entry.combatModPerAdjacentUnitCombatAttackModifier
        if (attack > 0) value += classExtra(input, attack * (2 * offense + defense))
        val defend = entry.unitCombatModifierPercent + entry.unitCombatModifierPercentDefense +
            entry.combatModPerAdjacentUnitCombatModifierPercent + entry.combatModPerAdjacentUnitCombatDefenseModifier
        if (defend > 0) value += classExtra(input, defend * (offense + 2 * defense))
    }
    for (entry in input.domains) {
        val amount = entry.domainModifierPercent * 2 + entry.domainAttackPercent + entry.domainDefensePercent
        if (amount <= 0) continue
        val weight = when (entry.domain) {
            PromotionValueVpDomain.SEA -> defense + 2 * input.naval.coerceIn(1, 20)
            PromotionValueVpDomain.LAND -> defense + offense + input.cityDefense.coerceIn(1, 20)
            PromotionValueVpDomain.AIR -> 3 * input.antiAir.coerceIn(1, 20)
            PromotionValueVpDomain.IMMOBILE, PromotionValueVpDomain.HOVER -> continue
        }
        var extra = (amount * weight).toDouble()
        extra *= 0.5
        value += extra
    }
    return promotionValueVpTail(input, value)
}

private fun classExtra(input: PromotionValueVpInput, product: Int): Double {
    var extra = product.toDouble()
    extra *= 0.15
    if (input.canAttackRanged) extra *= 0.6
    if (input.seaDomain) extra *= 0.8
    if (input.airInterceptRange > 0) extra *= 1.5
    return extra
}
