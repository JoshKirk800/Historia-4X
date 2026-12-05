package com.unciv.logic.automation.unit

/** Synthetic inputs for the first, currently uncalled, part of VP's promotion value. */
internal data class PromotionValueVpInput(
    val offense: Int = 1,
    val defense: Int = 1,
    val cityDefense: Int = 1,
    val ranged: Int = 1,
    val damage: Int = 0,
    val maxHitPoints: Int = 100,
    val instantHeal: Boolean = false,
    val combatPercent: Int = 0,
    val combatPerAlliance: Int = 0,
    val allies: Int = 0,
    val allianceCap: Int = 5,
    val combatPerLevel: Int = 0,
    val level: Int = 1,
    val vsUnhappy: Int = 0,
)

/**
 * Uncalled partial raw score, not a complete scorer. CvUnit::AI_promotionValue clamps the four
 * flavors used here and accumulates these terms in order (V:CvUnit.cpp:32133-32213).
 * All terms after V:CvUnit.cpp:32213, the final modifier and cast, and production input mapping
 * and dispatch are omitted. Integer expressions are evaluated before conversion to Double.
 */
internal object PromotionValueVp {
    fun partialValue(input: PromotionValueVpInput): Double {
        val offense = input.offense.coerceIn(1, 20)
        val defense = input.defense.coerceIn(1, 20)
        val cityDefense = input.cityDefense.coerceIn(1, 20)
        val ranged = input.ranged.coerceIn(1, 20)
        val combatFlavors = offense + defense + cityDefense
        var value = 0.0
        if (input.instantHeal && input.damage >= input.maxHitPoints / 2) value += 1000
        value += (input.combatPercent * combatFlavors).toDouble()
        value += (input.combatPerAlliance * minOf(input.allies, input.allianceCap) * combatFlavors).toDouble()
        value += (input.combatPerLevel * input.level * combatFlavors).toDouble()
        value += (input.vsUnhappy * (2 * offense + ranged) / 6).toDouble()
        return value
    }
}
