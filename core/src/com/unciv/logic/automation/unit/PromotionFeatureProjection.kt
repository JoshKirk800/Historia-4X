package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.Ruleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.models.ruleset.unique.UniqueType

/** A VP Features.ID slot and its corresponding Historia feature or natural wonder. */
data class PromotionFeatureIdentity(val vpType: String, val historiaName: String, val movementCost: Int)

/** VP 5.4.8 Features.ID order; identity alone does not establish equivalent movement. */
object PromotionFeatureCrosswalk {
    val slots = listOf(
        PromotionFeatureIdentity("FEATURE_ICE", "Ice", 1),
        PromotionFeatureIdentity("FEATURE_JUNGLE", "Jungle", 2),
        PromotionFeatureIdentity("FEATURE_MARSH", "Marsh", 3),
        PromotionFeatureIdentity("FEATURE_OASIS", "Oasis", 1),
        PromotionFeatureIdentity("FEATURE_FLOOD_PLAINS", "Flood plains", 1),
        PromotionFeatureIdentity("FEATURE_FOREST", "Forest", 2),
        PromotionFeatureIdentity("FEATURE_FALLOUT", "Fallout", 2),
        PromotionFeatureIdentity("FEATURE_CRATER", "Barringer Crater", 2),
        PromotionFeatureIdentity("FEATURE_FUJI", "Mount Fuji", 1),
        PromotionFeatureIdentity("FEATURE_MESA", "Grand Mesa", 2),
        PromotionFeatureIdentity("FEATURE_REEF", "Great Barrier Reef", 2),
        PromotionFeatureIdentity("FEATURE_VOLCANO", "Krakatoa", 1),
        PromotionFeatureIdentity("FEATURE_GIBRALTAR", "Rock of Gibraltar", 1),
        PromotionFeatureIdentity("FEATURE_GEYSER", "Old Faithful", 2),
        PromotionFeatureIdentity("FEATURE_FOUNTAIN_YOUTH", "Fountain of Youth", 2),
        PromotionFeatureIdentity("FEATURE_POTOSI", "Cerro de Potosi", 1),
        PromotionFeatureIdentity("FEATURE_EL_DORADO", "El Dorado", 2),
        PromotionFeatureIdentity("FEATURE_ATOLL", "Atoll", 4),
        PromotionFeatureIdentity("FEATURE_SRI_PADA", "Sri Pada", 1),
        PromotionFeatureIdentity("FEATURE_MT_SINAI", "Mount Sinai", 1),
        PromotionFeatureIdentity("FEATURE_MT_KAILASH", "Mount Kailash", 1),
        PromotionFeatureIdentity("FEATURE_ULURU", "Uluru", 2),
        PromotionFeatureIdentity("FEATURE_LAKE_VICTORIA", "Lake Victoria", 1),
        PromotionFeatureIdentity("FEATURE_KILIMANJARO", "Mount Kilimanjaro", 1),
        PromotionFeatureIdentity("FEATURE_SOLOMONS_MINES", "King Solomon's Mines", 2),
    )
}

/**
 * CvUnit::AI_promotionValue uses Features.Movement in ID order (V:CvUnit.cpp:33210-33306).
 * VP also checks the feature's Impassable flag when entering plots (V:CvPlot.cpp:14807-14816),
 * so equal movement numbers alone cannot establish a usable feature mapping.
 */
object PromotionFeatureMovementCost : PromotionFieldProjector<List<Int>> {
    private val vpImpassable = setOf("FEATURE_ICE", "FEATURE_FUJI", "FEATURE_VOLCANO", "FEATURE_GIBRALTAR",
        "FEATURE_POTOSI", "FEATURE_SRI_PADA", "FEATURE_MT_SINAI", "FEATURE_MT_KAILASH", "FEATURE_LAKE_VICTORIA",
        "FEATURE_KILIMANJARO")

    fun read(ruleset: Ruleset): List<PromotionProjection<Int>> = PromotionFeatureCrosswalk.slots.map { slot ->
        val feature = ruleset.terrains[slot.historiaName]
        when {
            feature == null -> PromotionProjection.Unprojectable("No Historia feature ${slot.historiaName} for ${slot.vpType}")
            feature.impassable != (slot.vpType in vpImpassable) ->
                PromotionProjection.Unprojectable("Passability of ${slot.historiaName} differs from ${slot.vpType}")
            feature.movementCost != slot.movementCost -> PromotionProjection.Unprojectable("Movement cost of ${slot.historiaName} differs from ${slot.vpType}")
            else -> PromotionProjection.Value(slot.movementCost)
        }
    }
    override fun candidate(unit: MapUnit, promotion: Promotion) = own(unit)
    override fun own(unit: MapUnit): PromotionProjection<List<Int>> {
        val costs = read(unit.civ.gameInfo.ruleset)
        val missing = costs.filterIsInstance<PromotionProjection.Unprojectable>().firstOrNull()
        return missing ?: PromotionProjection.Value(costs.map { (it as PromotionProjection.Value).value })
    }
    override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
        PromotionProjection.Unprojectable("Feature movement metadata requires a ruleset")
}

data class PromotionFeatureRecord(val feature: PromotionFeatureIdentity, val fields: Map<String, PromotionProjection<*>>)

/**
 * Dark live-feature records. CvPromotionEntry::CacheResults loads the feature rows
 * (V:CvPromotionClasses.cpp:839-901); CvUnit::setPromotionActive accumulates their owned values
 * (V:CvUnit.cpp:28280-28291). The pinned VP data has four nonzero strength rows, all symmetric
 * Forest/Jungle rows for Mohawk and Jaguar. Only that exact live conditional Strength shape has
 * verified row provenance; other feature-strength shapes remain unresolved. Feature modifier-table
 * fields are not read by CvUnit::AI_promotionValue (V:CvUnit.cpp:33210-33306).
 */
object PromotionFeatureEffects {
    private enum class Field { STRENGTH, HEAL, IGNORE_IN, DOUBLE, HALF, EXTRA }
    private fun fieldType(field: Field) = when (field) {
        Field.STRENGTH -> UniqueType.Strength
        Field.HEAL -> UniqueType.DoubleHealingVpTerrain
        Field.IGNORE_IN -> UniqueType.IgnoresTerrainCostIn
        Field.DOUBLE -> UniqueType.DoubleMovementOnTerrain
        Field.HALF -> UniqueType.HalfMovementIn
        Field.EXTRA -> UniqueType.ExtraMovementCostIn
    }
    private val fight = Regex("^when fighting in \\[([^\\]]+)] tiles$")

    private fun values(unit: MapUnit, effects: List<PromotionEffect>, field: Field): PromotionProjection<List<Int>> {
        val ruleset = unit.civ.gameInfo.ruleset
        val slots = PromotionFeatureCrosswalk.slots
        val missing = slots.firstOrNull { it.historiaName !in ruleset.terrains }
        if (missing != null) return PromotionProjection.Unprojectable("No Historia feature ${missing.historiaName} for ${missing.vpType}")
        val amounts = HashMap<String, Int>()
        for (effect in effects) {
            if (effect.source == PromotionEffectSource.CIVILIZATION) continue
            if (effect.template == null && (effect.text.contains("feature", ignoreCase = true) ||
                    effect.text.contains("terrain", ignoreCase = true) || slots.any { effect.text.contains("[${it.historiaName}]") }))
                return PromotionProjection.Unprojectable("Unrecognized feature effect in ${effect.text}")
            if (effect.template != fieldType(field)) continue
            val filter: String
            val amount: Int
            if (field == Field.STRENGTH) {
                if (PromotionStrengthClassifier.classify(effect.modifiers) is PromotionStrengthClassifier.Slot.Unrepresented) continue
                val matches = effect.modifiers.filter { fight.matches(it) }
                if (matches.isEmpty()) {
                    if (effect.modifiers.any { modifier -> slots.any { modifier.contains("[${it.historiaName}]") } })
                        return PromotionProjection.Unprojectable("Unmapped feature strength in ${effect.text}")
                    continue
                }
                val condition = matches.singleOrNull()
                    ?: return PromotionProjection.Unprojectable("Multiple feature conditions in ${effect.text}")
                filter = fight.matchEntire(condition)!!.groupValues[1]
                if (filter in PromotionTerrainCrosswalk.slots.flatMap { it.historiaNames }) continue
                if (effect.modifiers.size != 1 || filter !in listOf("Forest", "Jungle"))
                    return PromotionProjection.Unprojectable("Unmapped feature strength in ${effect.text}")
                amount = effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid feature strength in ${effect.text}")
            } else {
                if (effect.modifiers.isNotEmpty()) return PromotionProjection.Unprojectable("Conditional feature effect in ${effect.text}")
                val filterIndex = if (field == Field.EXTRA) 1 else 0
                filter = effect.parameters.getOrNull(filterIndex)
                    ?: return PromotionProjection.Unprojectable("Missing feature filter in ${effect.text}")
                if (effect.parameters.size != filterIndex + 1)
                    return PromotionProjection.Unprojectable("Invalid feature effect in ${effect.text}")
                amount = if (field == Field.EXTRA) effect.parameters[0].toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid feature movement in ${effect.text}") else 1
                if (field == Field.EXTRA && amount != 1)
                    return PromotionProjection.Unprojectable("VP extra feature movement is a one-point flag: ${effect.text}")
            }
            if (slots.none { it.historiaName == filter }) {
                if (PromotionTerrainCrosswalk.slots.any { filter in it.historiaNames }) continue
                return PromotionProjection.Unprojectable("Unmapped feature filter $filter in ${effect.text}")
            }
            val previous = amounts[filter] ?: 0
            if (field == Field.EXTRA && effect.source == PromotionEffectSource.CANDIDATE && previous != 0)
                return PromotionProjection.Unprojectable("Repeated candidate extra feature movement in ${effect.text}")
            amounts[filter] = if (field == Field.STRENGTH) previous + amount else 1
        }
        val enabled = when (field) {
            Field.HEAL -> ruleset.modOptions.constants.flatHealingLikeVp
            Field.IGNORE_IN, Field.HALF, Field.EXTRA -> ruleset.modOptions.constants.terrainMovementPromotionsLikeVp
            else -> true
        }
        return PromotionProjection.Value(slots.map { if (enabled) amounts[it.historiaName] ?: 0 else 0 })
    }
    private class Amount(private val field: Field) : PromotionFieldProjector<List<Int>> {
        override fun candidate(unit: MapUnit, promotion: Promotion) = values(unit, PromotionEffectProvenance.candidate(promotion), field)
        override fun own(unit: MapUnit) = values(unit, PromotionEffectProvenance.own(unit), field)
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = PromotionProjection.Unprojectable("Feature effects require a live ruleset")
    }
    private class Flag(private val field: Field) : PromotionFieldProjector<List<Boolean>> {
        private fun convert(value: PromotionProjection<List<Int>>): PromotionProjection<List<Boolean>> = when (value) {
            is PromotionProjection.Unprojectable -> value
            is PromotionProjection.Value -> PromotionProjection.Value(value.value.map { it != 0 })
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = convert(values(unit, PromotionEffectProvenance.candidate(promotion), field))
        override fun own(unit: MapUnit) = convert(values(unit, PromotionEffectProvenance.own(unit), field))
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = PromotionProjection.Unprojectable("Feature effects require a live ruleset")
    }
    // The scorer never reads terrain-modifier columns in its feature loop (V:CvUnit.cpp:33210-33306).
    private object UnusedModifier : PromotionFieldProjector<List<Int>> {
        override fun candidate(unit: MapUnit, promotion: Promotion) = own(unit)
        override fun own(unit: MapUnit): PromotionProjection<List<Int>> =
            PromotionProjection.Value(List(PromotionFeatureCrosswalk.slots.size) { 0 })
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = PromotionProjection.Value(Unit)
    }
    private val strength = Amount(Field.STRENGTH)
    private val heal = Amount(Field.HEAL)
    private val ignore = Flag(Field.IGNORE_IN)
    private val double = Flag(Field.DOUBLE)
    private val half = Flag(Field.HALF)
    private val extra = Flag(Field.EXTRA)
    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "features.modifierAttack" to UnusedModifier, "features.modifierDefense" to UnusedModifier,
        "features.attack" to strength, "features.defense" to strength,
        "features.ownAttack" to PromotionUnitContextField { strength.own(it) },
        "features.ownDefense" to PromotionUnitContextField { strength.own(it) },
        "features.doubleHeal" to heal,
        "features.ignoreIn" to ignore, "features.ownIgnoreIn" to PromotionUnitContextField { ignore.own(it) },
        "features.doubleMove" to double, "features.ownDoubleMove" to PromotionUnitContextField { double.own(it) },
        "features.halfMove" to half, "features.ownHalfMove" to PromotionUnitContextField { half.own(it) },
        "features.extraMove" to extra, "features.ownExtraMove" to PromotionUnitContextField { extra.own(it) },
    )
    /** Partial records preserve an explicit reason for every unresolved field. */
    fun records(unit: MapUnit, promotion: Promotion): List<PromotionFeatureRecord> {
        val fields = projectors.mapValues { (_, projector) -> projector.candidate(unit, promotion) }
        val costs = PromotionFeatureMovementCost.read(unit.civ.gameInfo.ruleset)
        return PromotionFeatureCrosswalk.slots.mapIndexed { index, feature ->
            val record = fields.mapValues { (_, result) ->
                when (result) {
                    is PromotionProjection.Unprojectable -> result
                    is PromotionProjection.Value -> PromotionProjection.Value((result.value as List<*>)[index])
                }
            } + mapOf(
                "features.movementCost" to costs[index],
                "features.ignoreFrom" to PromotionProjection.Unprojectable("No verified ignore-from feature effect"),
                "features.ownIgnoreFrom" to PromotionProjection.Unprojectable("No verified ignore-from feature effect"),
            )
            PromotionFeatureRecord(feature, record)
        }
    }
}
