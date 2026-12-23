package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unit.Promotion

/** One scorer field's two evidence sides for a (unit, promotion) pair. */
data class PromotionPairFieldEvidence(
    val field: String,
    val family: PromotionProjectionFamily,
    /** The promotion alone: [PromotionProjectionCoverage.report]'s answer, absent for fields only a live ruleset or unit can supply. */
    val candidate: PromotionProjection<Unit>?,
    /** The scorer input for this exact unit, civilization, map and held promotions. */
    val live: PromotionProjection<Any?>,
)

/**
 * Whether one promotion may be scored for one unit by the dark VP scorer. Candidate evidence (the promotion's own effects are fully
 * classified) and live evidence (every unit, context, owned and nested-record input resolves for this unit) must both be complete
 * for every scorer field: a candidate-only report cannot prove the unit side and a live read cannot prove the promotion side.
 */
data class PromotionPairAdmission(val identity: PromotionSourceIdentity, val fields: List<PromotionPairFieldEvidence>) {
    val candidateGaps get() = fields.filter { it.candidate is PromotionProjection.Unprojectable }
    val liveGaps get() = fields.filter { it.live is PromotionProjection.Unprojectable }
    val admitted get() = candidateGaps.isEmpty() && liveGaps.isEmpty()

    /** The complete scorer-shaped values, only for an admitted pair. */
    val values: Map<String, Any?>? get() = if (!admitted) null
        else fields.associate { it.field to (it.live as PromotionProjection.Value<*>).value }

    companion object {
        /** Terrain and matchup records read the live ruleset and context fields read the live unit, so only a pair can resolve them. */
        private val liveOnlyFamilies = setOf(PromotionProjectionFamily.CONTEXT, PromotionProjectionFamily.TERRAIN, PromotionProjectionFamily.MATCHUP)

        fun evaluate(
            unit: MapUnit,
            promotion: Promotion,
            projectors: Map<String, PromotionFieldProjector<*>> = PromotionProjectionCoverage.projectors,
            families: Map<String, PromotionProjectionFamily> = PromotionProjectionCoverage.fieldFamilies,
        ): PromotionPairAdmission = PromotionPairAdmission(PromotionSourceIdentity(promotion.name), families.map { (field, family) ->
            val projector = projectors[field]
            val missing = PromotionProjection.Unprojectable("No verified $family projector for $field")
            val coverage = projector?.candidateCoverage(promotion) ?: missing
            val liveOnly = family in liveOnlyFamilies || projector is PromotionUnitContextField<*>
            val candidate = if (liveOnly && coverage is PromotionProjection.Unprojectable && projector != null) null else coverage
            val live: PromotionProjection<Any?> = projector?.candidate(unit, promotion) ?: missing
            PromotionPairFieldEvidence(field, family, candidate, live)
        })
    }
}
