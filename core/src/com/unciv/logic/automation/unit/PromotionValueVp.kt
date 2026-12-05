package com.unciv.logic.automation.unit

/** Synthetic inputs for the first, currently uncalled, part of VP's promotion value. */
data class PromotionValueVpInput(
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
    val attackMod: Int = 0,
    /** Existing unit total from getAttackModifier(). */
    val ownAttackModifier: Int = 0,
    val rangedAttackModifier: Int = 0,
    val defenseMod: Int = 0,
    val changeDamageValue: Int = 0,
    val damageTakenMod: Int = 0,
    val influenceFromCombatXpTimes100: Int = 0,
    val maxHitPointsChange: Int = 0,
    val rangedDefenseMod: Int = 0,
    /** Unit IsCanAttackRanged(), not merely whether its range is positive. */
    val canAttackRanged: Boolean = false,
    /** Unit baseMoves(false). */
    val baseMoves: Int = 0,
    /** Unit GetRange(). */
    val range: Int = 0,
)

/**
 * Uncalled partial raw score, not a complete scorer. CvUnit::AI_promotionValue clamps the four
 * flavors used here and accumulates these terms in order (V:CvUnit.cpp:32133-32322).
 * All terms after V:CvUnit.cpp:32322, the final modifier and cast, and production input mapping
 * and dispatch are omitted. Integer expressions are evaluated before conversion to Double, except
 * the existing attack modifier is converted before adding the candidate. Float literals are widened.
 */
object PromotionValueVp {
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
        val defenseFlavors = 2 * offense + defense
        if (input.attackMod != 0) {
            var extra = (input.ownAttackModifier.toDouble() + input.attackMod) * combatFlavors
            extra *= if (input.canAttackRanged) 0.7f.toDouble() else 0.4f.toDouble()
            value += extra
        }
        if (input.rangedAttackModifier != 0) {
            var extra = (input.rangedAttackModifier * combatFlavors).toDouble()
            extra *= 0.7f.toDouble()
            value += extra
        }
        if (input.defenseMod != 0) {
            var extra = (input.defenseMod * defenseFlavors).toDouble()
            extra *= if (input.canAttackRanged) 0.35f.toDouble() else 0.7f.toDouble()
            value += extra
        }
        if (input.changeDamageValue != 0) value += (input.changeDamageValue * defenseFlavors).toDouble() * -6
        if (input.damageTakenMod != 0) value += (input.damageTakenMod * defenseFlavors).toDouble() * -2
        if (input.influenceFromCombatXpTimes100 != 0)
            value += (input.influenceFromCombatXpTimes100 * defenseFlavors).toDouble() / 5
        if (input.maxHitPointsChange != 0) {
            var extra = if (input.canAttackRanged) (input.maxHitPointsChange * combatFlavors).toDouble()
                else (input.maxHitPointsChange * defenseFlavors).toDouble()
            extra *= if (input.canAttackRanged) 0.5 else 1.0
            value += extra
        }
        if (input.rangedDefenseMod != 0) {
            var extra = (input.rangedDefenseMod * defenseFlavors).toDouble()
            extra /= maxOf(1, input.baseMoves)
            if (input.canAttackRanged) extra /= maxOf(1, input.range)
            value += extra
        }
        return value
    }
}
