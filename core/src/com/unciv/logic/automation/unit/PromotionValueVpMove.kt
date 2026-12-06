package com.unciv.logic.automation.unit

/** Continue CvUnit::AI_promotionValue in source order (V:CvUnit.cpp:32955-33002). */
internal fun promotionValueVpMove(input: PromotionValueVpInput, prior: Double): Double {
    val offense = input.offense.coerceIn(1, 20)
    val mobile = input.mobile.coerceIn(1, 20)
    val recon = input.recon.coerceIn(1, 20)
    val naval = input.naval.coerceIn(1, 20)
    val navalRecon = input.navalRecon.coerceIn(1, 20)
    var value = prior
    if (input.movesChange > 0) {
        var extra = (input.movesChange * (mobile * 2 + navalRecon)).toDouble()
        extra *= 45
        extra *= 4 / maxOf(1, 6 + input.baseMoves)
        extra *= maxOf(1, input.numAttacks)
        if (input.gainsXpFromScouting) extra *= 3
        value += extra
    }
    if (input.amphib && !input.ownAmphibious) value += (naval * 2 + offense).toDouble() * 6
    if (input.river && !(input.ownRiverCrossingNoPenalty || input.ignoreTerrainCost))
        value += (mobile * 2 + offense).toDouble() * 15
    if (input.visibilityChange != 0) {
        var extra = (input.visibilityChange * (2 * recon + navalRecon)).toDouble()
        extra *= 5
        if (input.gainsXpFromScouting) extra *= 5
        value += extra
    }
    return promotionValueVpAir(input, value)
}

/** Carrier and air terms of CvUnit::AI_promotionValue (V:CvUnit.cpp:33008-33113). */
private fun promotionValueVpAir(input: PromotionValueVpInput, prior: Double): Double {
    val offense = input.offense.coerceIn(1, 20)
    val defense = input.defense.coerceIn(1, 20)
    val mobile = input.mobile.coerceIn(1, 20)
    val air = input.air.coerceIn(1, 20)
    val antiAir = input.antiAir.coerceIn(1, 20)
    var value = prior
    if (input.cargoChange != 0) {
        var extra = (input.cargoChange * (2 * mobile + offense)).toDouble()
        extra *= 20
        value += extra
    }
    if (input.landAirDefenseValue != 0) {
        val amount = if (input.needAir) input.landAirDefenseValue * 2 else input.landAirDefenseValue
        var extra = (amount * (3 * antiAir)).toDouble()
        extra *= 0.4
        value += extra
    }
    if ((input.interceptionCombatModifier != 0 && input.canAirPatrol) || input.ownInterceptChance > 0) {
        var extra = (input.interceptionCombatModifier * (defense + 2 * antiAir)).toDouble()
        extra *= input.ownInterceptChance + 100
        extra /= 100
        extra *= input.ownInterceptionCombatModifier + 100
        extra /= 100
        extra *= maxOf(1, input.ownNumInterceptions)
        extra *= 0.5
        value += extra
    }
    if ((input.interceptChanceChange != 0 && input.airInterceptRange > 0) || input.ownInterceptChance > 0) {
        var extra = (input.interceptChanceChange * (2 * antiAir + defense)).toDouble()
        extra *= input.ownInterceptChance + 100
        extra /= 100
        extra *= input.ownInterceptionCombatModifier + 100
        extra /= 100
        extra *= maxOf(1, input.ownNumInterceptions)
        extra *= 0.2
        extra *= input.airInterceptRange
        value += extra
    }
    if (input.airInterceptRangeChange != 0) {
        val extra = (input.ownExtraAirInterceptRange * 5).toDouble()
        value += input.airInterceptRangeChange + extra + air
    }
    if (input.airSweepCombatModifier != 0 && input.canAirSweep) {
        var extra = (input.airSweepCombatModifier + input.ownAirSweepCombatModifier.toDouble()) * (offense + 2 * air)
        extra *= 0.2
        value += extra
    }
    if (input.evasionChange != 0) {
        var extra = (input.evasionChange * (offense + 2 * air)).toDouble()
        extra *= 0.5
        value += extra
    }
    if (input.numInterceptionChange != 0) {
        var extra = (input.ownInterceptChance + input.ownInterceptionCombatModifier).toDouble()
        extra *= 2 * antiAir + defense
        extra *= input.airInterceptRange
        extra *= 0.2
        value += extra
    }
    if (input.interceptionDefenseDamageModifier != 0 && input.airDomain) {
        var extra = (input.interceptionDefenseDamageModifier * (offense + 2 * air)).toDouble()
        extra *= 0.5
        value += extra
    }
    return promotionValueVpTerrain(input, value)
}
