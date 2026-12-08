package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion

/** A missing value is never interchangeable with a zero or false. */
sealed class PromotionProjection<out T> {
    data class Value<T>(val value: T) : PromotionProjection<T>()
    data class Unprojectable(val reason: String) : PromotionProjection<Nothing>()
}

/** Identity is not inferred from a translated name or an unrelated legacy AI row. */
data class PromotionSourceIdentity(val historiaName: String, val vpType: String? = null)

enum class PromotionEffectSource { CANDIDATE, HELD_PROMOTION, UNIT, UNIT_TYPE, GLOBAL_UNIT, STATUS, CIVILIZATION }

/** Snapshot of the original text and all modifiers, before any current-state conditional is applied. */
data class PromotionEffect(
    val source: PromotionEffectSource,
    val identity: PromotionSourceIdentity,
    val index: Int,
    val text: String,
    val template: UniqueType?,
    val parameters: List<String>,
    val modifiers: List<String>,
)

/** A null classification means unrelated; unprojectable is propagated, never converted to zero. */
data class PromotionEffectTotals(val bySource: Map<PromotionEffectSource, Int>, val total: Int)

fun sumPromotionEffects(
    effects: List<PromotionEffect>,
    classify: (PromotionEffect) -> PromotionProjection<Int?>,
): PromotionProjection<PromotionEffectTotals> {
    val totals = linkedMapOf<PromotionEffectSource, Int>()
    for (effect in effects) {
        val amount = when (val result = classify(effect)) {
            is PromotionProjection.Unprojectable -> return result
            is PromotionProjection.Value -> result.value ?: continue
        }
        totals[effect.source] = (totals[effect.source] ?: 0) + amount
    }
    return PromotionProjection.Value(PromotionEffectTotals(totals.toMap(), totals.values.sum()))
}

/** Structural subtotal, not a VP scorer field: conditional strength is retained separately. */
fun unconditionalStrengthTotals(effects: List<PromotionEffect>): PromotionProjection<PromotionEffectTotals> =
    sumPromotionEffects(effects) { effect ->
        if (effect.template != UniqueType.Strength || effect.modifiers.isNotEmpty()) PromotionProjection.Value(null)
        else {
            val amount = effect.parameters.singleOrNull()?.toIntOrNull()
            if (amount == null) PromotionProjection.Unprojectable("Invalid strength amount in ${effect.identity.historiaName}: ${effect.text}")
            else PromotionProjection.Value(amount)
        }
    }

/** Later field readers implement this contract without consulting legacy PromotionAiDef weights. */
interface PromotionFieldProjector<T> {
    fun candidate(unit: MapUnit, promotion: Promotion): PromotionProjection<T>
    fun own(unit: MapUnit): PromotionProjection<T>
    /** Ruleset-only coverage cannot assume a particular unit or civilization. */
    fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit>
}

/**
 * Dark source snapshots for the promotion-value projection. The promotion set stores no per-entry
 * acquisition origin: HELD_PROMOTION deliberately combines acquired and free promotions. A legacy
 * AI row is not another effect source. Unit type and global unit uniques occupy the same ordered
 * positions used when BaseUnit.setRuleset constructs its effective unique list.
 *
 * Candidate and held promotion order is ruleset order, not VP database order. For civilization
 * effects the engine exposes matching uniques by type; the snapshot orders types by enum order and
 * keeps the engine's order within each type. Conditionals and countable multipliers are not evaluated.
 */
object PromotionEffectProvenance {
    private fun effect(source: PromotionEffectSource, name: String, index: Int, unique: Unique) = PromotionEffect(
        source, PromotionSourceIdentity(name), index, unique.text, unique.type, unique.params.toList(), unique.modifiers.map { it.text }
    )

    fun candidate(promotion: Promotion): List<PromotionEffect> =
        promotion.uniqueObjects.mapIndexed { index, unique -> effect(PromotionEffectSource.CANDIDATE, promotion.name, index, unique) }

    @Suppress("DEPRECATION")
    fun own(unit: MapUnit): List<PromotionEffect> {
        val result = ArrayList<PromotionEffect>()
        val base = unit.baseUnit
        val unitCount = base.uniques.size
        val globalCount = unit.civ.gameInfo.ruleset.globalUniques.unitUniques.size
        for ((index, unique) in base.rulesetUniqueObjects.withIndex()) {
            val source = when {
                index < unitCount -> PromotionEffectSource.UNIT
                index < unitCount + globalCount -> PromotionEffectSource.GLOBAL_UNIT
                else -> PromotionEffectSource.UNIT_TYPE
            }
            val name = when (source) {
                PromotionEffectSource.UNIT_TYPE -> base.unitType
                PromotionEffectSource.GLOBAL_UNIT -> "GlobalUniques"
                else -> base.name
            }
            result.add(effect(source, name, index, unique))
        }
        for (promotion in unit.promotions.getPromotions(sorted = true))
            promotion.uniqueObjects.forEachIndexed { index, unique ->
                result.add(effect(PromotionEffectSource.HELD_PROMOTION, promotion.name, index, unique))
            }
        for ((name, status) in unit.statusMap.toSortedMap())
            status.uniques.forEachIndexed { index, unique -> result.add(effect(PromotionEffectSource.STATUS, name, index, unique)) }
        for (type in UniqueType.entries) {
            unit.civ.getMatchingUniques(type, GameContext.IgnoreMultiplicationForCaching).forEachIndexed { index, unique ->
                result.add(effect(PromotionEffectSource.CIVILIZATION, unique.sourceObjectName ?: unit.civ.civName, index, unique))
            }
        }
        return result.toList()
    }
}
