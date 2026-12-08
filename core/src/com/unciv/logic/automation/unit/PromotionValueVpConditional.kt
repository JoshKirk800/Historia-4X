package com.unciv.logic.automation.unit

/** An owner unit as observed by the leadership loop. */
data class PromotionValueVpPlayerUnit(
    val domain: PromotionValueVpDomain,
    val isGreatGeneral: Boolean = false,
    val isGreatAdmiral: Boolean = false,
    val isDelayedDeath: Boolean = false,
    val isProjectedToDieNextTurn: Boolean = false,
    val isCombatUnit: Boolean = false,
)

/**
 * CvUnit::AI_promotionValue epilogue (V:CvUnit.cpp:33611-33635).
 * Leadership requires at least one owner combat unit in the scored unit's domain: VP divides
 * by zero otherwise (V:CvUnit.cpp:33631); this synthetic interface rejects that invalid state.
 * The cast precedes Int multiplication and division. Kotlin Int overflow wraps like x86, while
 * C++ signed overflow is undefined. Double.toInt saturates out-of-range values and maps NaN to
 * zero; C++ casts there are undefined and x86 may instead produce Int.MIN_VALUE.
 */
internal fun promotionValueVpConditional(input: PromotionValueVpInput, prior: Double): Int {
    var modifier = 100
    val domain = scoredDomain(input)
    if (input.isConditionalPromotion) {
        if (input.minEffectiveHealth > 0)
            modifier *= (100 - input.minEffectiveHealth / 2) / 100
        if (input.requiresLeadership) {
            var units = 0
            var leaders = 0
            for (unit in input.playerUnits) {
                if (((domain == PromotionValueVpDomain.LAND && unit.isGreatGeneral) ||
                        (domain == PromotionValueVpDomain.SEA && unit.isGreatAdmiral)) &&
                    !unit.isDelayedDeath && !unit.isProjectedToDieNextTurn
                ) leaders++
                if (unit.isCombatUnit && unit.domain == domain) units++
            }
            require(units != 0) { "Leadership requires a matching combat unit (V:CvUnit.cpp:33631)" }
            modifier *= 5 * leaders / units
        }
    }
    return prior.toInt() * modifier / 100
}

private fun scoredDomain(input: PromotionValueVpInput): PromotionValueVpDomain = when {
    input.seaDomain -> PromotionValueVpDomain.SEA
    input.airDomain -> PromotionValueVpDomain.AIR
    else -> input.otherDomain
}
