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
    return value
}
