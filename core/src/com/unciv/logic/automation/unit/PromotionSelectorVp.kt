package com.unciv.logic.automation.unit

import com.unciv.models.ruleset.unit.Promotion

/**
 * Selection from Historia scores, not VP's scorer. V:CvUnit.cpp:32006-32129 CvUnit::AI_promote discounts
 * roots, adds half the best raw successor, and draws only for positive values. Historia's flattened prerequisite
 * list approximates VP's OR slots; its ordering is ruleset order. Long arithmetic and saturation avoid overflow.
 */
object PromotionSelectorVp {
    fun select(
        candidates: Iterable<Promotion>, all: Collection<Promotion>, level: Int,
        rawScore: (Promotion) -> Int, draw: (Promotion, Int) -> Int
    ): Promotion? {
        val scores = HashMap<Promotion, Int>()
        fun raw(promotion: Promotion) = scores.getOrPut(promotion) { rawScore(promotion) }
        var best: Promotion? = null
        var bestValue = 0L
        for (candidate in candidates) {
            var value = raw(candidate).toLong()
            if (candidate.prerequisites.isEmpty() && level >= 2)
                value = value * (level.toLong() - 1) / (level.toLong() + 1)
            var bestNext = 0
            for (successor in all) {
                if (candidate.name in successor.prerequisites) bestNext = maxOf(bestNext, raw(successor))
            }
            value += bestNext.toLong() / 2
            val bound = value.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            if (bound <= 0) continue
            val total = bound.toLong() + draw(candidate, bound).toLong()
            if (total > bestValue) {
                best = candidate
                bestValue = total
            }
        }
        return best
    }
}

/** FNV-1a of the untranslated UTF-8 ruleset name. Distinct names may collide and then share a draw. */
fun promotionNameNumber(name: String): Int {
    var hash = 2166136261u
    for (byte in name.encodeToByteArray()) hash = (hash xor (byte.toInt() and 255).toUInt()) * 16777619u
    return hash.toInt()
}
