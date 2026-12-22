package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.Ruleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.models.ruleset.unique.UniqueType

/**
 * Compares live movement costs with the VP 5.4.8 Terrains.Movement column in ID order.
 * A different live cost is not evidence that VP's movement valuation applies to the live terrain.
 * CvUnit::AI_promotionValue reads this metadata before scoring ignore-cost effects
 * (V:CvUnit.cpp:33117-33208). Hill and mountain are plot types, however: movement uses the
 * underlying terrain or feature plus HILLS_EXTRA_MOVEMENT (V:CvUnitMovement.cpp:294-314),
 * not the graphical terrain row. A single live terrain cost cannot establish equivalence.
 */
object PromotionTerrainMovementCost : PromotionFieldProjector<List<Int>> {
    private val vpMovementCosts = listOf(1, 1, 2, 1, 2, 1, 1, 3, 1)

    fun read(ruleset: Ruleset): List<PromotionProjection<Int>> =
        PromotionTerrainCrosswalk.slots.mapIndexed { index, slot ->
            val expected = vpMovementCosts[index]
            val missing = slot.historiaNames.firstOrNull { it !in ruleset.terrains }
            val different = slot.historiaNames.firstOrNull { ruleset.terrains[it]?.movementCost != expected }
            when {
                missing != null -> PromotionProjection.Unprojectable("No Historia terrain $missing for ${slot.vpType}")
                slot.vpType == "TERRAIN_HILL" || slot.vpType == "TERRAIN_MOUNTAIN" -> PromotionProjection.Unprojectable(
                    "VP ${slot.vpType} is a plot type: its cost depends on underlying terrain or feature, not the graphical terrain row"
                )
                different != null -> PromotionProjection.Unprojectable("Movement cost of $different differs from ${slot.vpType}")
                else -> PromotionProjection.Value(expected)
            }
        }

    override fun candidate(unit: MapUnit, promotion: Promotion) = own(unit)
    override fun own(unit: MapUnit): PromotionProjection<List<Int>> {
        val costs = read(unit.civ.gameInfo.ruleset)
        val missing = costs.filterIsInstance<PromotionProjection.Unprojectable>().firstOrNull()
        if (missing != null) return missing
        return PromotionProjection.Value(costs.map { (it as PromotionProjection.Value).value })
    }
    override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
        PromotionProjection.Unprojectable("Terrain movement metadata requires a ruleset")
}

/**
 * Dark VP-indexed terrain fields from live effect metadata, not current conditional truth.
 * CvPromotionEntry::CacheResults loads Terrains and TerrainModifiers separately
 * (V:CvPromotionClasses.cpp:737-835); CvUnit::AI_promotionValue scores their candidate sums but
 * only the Terrains counters as owned attack/defense (V:CvUnit.cpp:33117-33138).
 * In the pinned VP 5.4.8 database `SELECT COUNT(*) FROM UnitPromotions_Terrains WHERE Attack != 0
 * OR Defense != 0` is zero; all nine nonzero terrain-strength rows are in TerrainModifiers. We map
 * only the exact symmetric live Strength shape to those modifier fields, not directional or extra
 * conditionals. This pinned-data inference does not establish provenance for arbitrary mod data.
 * VP ranged modifier attack uses the attacker's terrain (V:CvUnit.cpp:17243-17246); Historia's
 * `when fighting in` checks the attacked tile. That engine fidelity gap is not repaired here.
 * Ruleset-only coverage remains unavailable: filters and Coast/Lakes must be resolved on a ruleset.
 */
data class PromotionTerrainRecord(
    val terrain: PromotionTerrainIdentity,
    val fields: Map<String, PromotionProjection<*>>,
)

/** VP loads origin flags from the two promotion tables (V:CvPromotionClasses.cpp:780-781, V:CvPromotionClasses.cpp:880-881).
 * Neither table has a nonzero IgnoreTerrainCostFrom in pinned VP 5.4.8; Historia has no origin-cost promotion effect. */
internal class PromotionAbsentOriginFlags(private val size: Int) : PromotionFieldProjector<List<Boolean>> {
    override fun candidate(unit: MapUnit, promotion: Promotion) = own(unit)
    override fun own(unit: MapUnit): PromotionProjection<List<Boolean>> = PromotionProjection.Value(List(size) { false })
    override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = PromotionProjection.Value(Unit)
}

/** Assemble only after every nested field is known; unresolved members retain their exact reason. */
internal fun assemblePromotionPlotRecords(records: List<Map<String, PromotionProjection<*>>>, prefix: String): PromotionProjection<List<PromotionValueVpTerrainEntry>> {
    for (record in records) for (result in record.values) if (result is PromotionProjection.Unprojectable) return result
    @Suppress("UNCHECKED_CAST")
    fun <T> Map<String, PromotionProjection<*>>.value(name: String): T =
        (getValue("$prefix.$name") as PromotionProjection.Value<*>).value as T
    return PromotionProjection.Value(records.map { r -> PromotionValueVpTerrainEntry(
        movementCost = r.value("movementCost"), attack = r.value("attack"), defense = r.value("defense"),
        modifierAttack = r.value("modifierAttack"), modifierDefense = r.value("modifierDefense"),
        ownAttack = r.value("ownAttack"), ownDefense = r.value("ownDefense"), doubleHeal = r.value("doubleHeal"),
        ignoreIn = r.value("ignoreIn"), ignoreFrom = r.value("ignoreFrom"), ownIgnoreIn = r.value("ownIgnoreIn"),
        ownIgnoreFrom = r.value("ownIgnoreFrom"), doubleMove = r.value("doubleMove"), ownDoubleMove = r.value("ownDoubleMove"),
        halfMove = r.value("halfMove"), ownHalfMove = r.value("ownHalfMove"), extraMove = r.value("extraMove"),
        ownExtraMove = r.value("ownExtraMove"),
    ) })
}

object PromotionTerrainEffects {
    private enum class Field { ATTACK, DEFENSE, MODIFIER, OWN_ATTACK, OWN_DEFENSE, HEAL, IGNORE_IN, DOUBLE, HALF, EXTRA }

    private fun fieldType(field: Field) = when (field) {
        Field.ATTACK, Field.DEFENSE, Field.MODIFIER, Field.OWN_ATTACK, Field.OWN_DEFENSE -> UniqueType.Strength
        Field.HEAL -> UniqueType.DoubleHealingVpTerrain
        Field.IGNORE_IN -> UniqueType.IgnoresTerrainCostIn
        Field.DOUBLE -> UniqueType.DoubleMovementOnTerrain
        Field.HALF -> UniqueType.HalfMovementIn
        Field.EXTRA -> UniqueType.ExtraMovementCostIn
    }

    private fun isUnrepresentedAttack(field: Field) =
        field == Field.ATTACK || field == Field.DEFENSE || field == Field.OWN_ATTACK || field == Field.OWN_DEFENSE

    private fun enabled(unit: MapUnit, field: Field): Boolean = when (field) {
        Field.HEAL -> unit.civ.gameInfo.ruleset.modOptions.constants.flatHealingLikeVp
        Field.IGNORE_IN, Field.HALF, Field.EXTRA -> unit.civ.gameInfo.ruleset.modOptions.constants.terrainMovementPromotionsLikeVp
        else -> true
    }

    private val fightTerrain = Regex("^when fighting in \\[([^\\]]+)] tiles$")

    private fun values(unit: MapUnit, effects: List<PromotionEffect>, field: Field): PromotionProjection<List<Int>> {
        val ruleset = unit.civ.gameInfo.ruleset
        val resolved = PromotionTerrainCrosswalk.resolve(ruleset.terrains.keys)
        if (resolved is PromotionProjection.Unprojectable) return resolved
        val amounts = HashMap<String, Int>()
        for (effect in effects) {
            if (effect.source == PromotionEffectSource.CIVILIZATION) continue
            if (effect.template == null && (effect.text.contains("terrain", ignoreCase = true) ||
                    PromotionTerrainCrosswalk.slots.any { slot -> slot.historiaNames.any { effect.text.contains("[$it]") } }))
                return PromotionProjection.Unprojectable("Unrecognized terrain effect in ${effect.text}")
            if (effect.template != fieldType(field)) continue
            val terrain: String
            val amount: Int
            if (fieldType(field) == UniqueType.Strength) {
                if (PromotionStrengthClassifier.classify(effect.modifiers) is PromotionStrengthClassifier.Slot.Unrepresented) continue
                val terrainModifiers = effect.modifiers.filter { fightTerrain.matches(it) }
                if (terrainModifiers.isEmpty()) {
                    val mentionsTerrain = effect.modifiers.any { modifier ->
                        modifier.contains("terrain", ignoreCase = true) || PromotionTerrainCrosswalk.slots.any { slot ->
                            slot.historiaNames.any { modifier.contains("[$it]") }
                        }
                    }
                    if (mentionsTerrain) return PromotionProjection.Unprojectable("Unmapped terrain strength in ${effect.text}")
                    continue
                }
                val modifier = terrainModifiers.singleOrNull()
                    ?: return PromotionProjection.Unprojectable("Multiple terrain conditions in ${effect.text}")
                terrain = fightTerrain.matchEntire(modifier)!!.groupValues[1]
                if (effect.modifiers.size != 1)
                    return PromotionProjection.Unprojectable("Additional terrain strength conditions in ${effect.text}")
                amount = effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid terrain strength amount in ${effect.text}")
            } else {
                if (effect.modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Conditional terrain effect in ${effect.text}")
                val filterIndex = if (field == Field.EXTRA) 1 else 0
                terrain = effect.parameters.getOrNull(filterIndex)
                    ?: return PromotionProjection.Unprojectable("Missing terrain filter in ${effect.text}")
                if (effect.parameters.size != filterIndex + 1)
                    return PromotionProjection.Unprojectable("Invalid terrain effect in ${effect.text}")
                amount = if (field == Field.EXTRA) effect.parameters[0].toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid extra movement cost in ${effect.text}") else 1
                if (field == Field.EXTRA && amount != 1)
                    return PromotionProjection.Unprojectable("VP extra terrain movement is a one-point flag: ${effect.text}")
            }
            val slot = PromotionTerrainCrosswalk.slots.firstOrNull { terrain in it.historiaNames }
            if (slot == null) {
                val other = ruleset.terrains[terrain]
                if (other != null && !other.type.isBaseTerrain) continue
                return PromotionProjection.Unprojectable("Unmapped terrain filter $terrain in ${effect.text}")
            }
            val previous = amounts[terrain] ?: 0
            if (field == Field.EXTRA && effect.source == PromotionEffectSource.CANDIDATE && previous != 0)
                return PromotionProjection.Unprojectable("Repeated candidate extra terrain movement in ${effect.text}")
            amounts[terrain] = if (field == Field.MODIFIER) previous + amount else 1
        }
        val values = ArrayList<Int>(PromotionTerrainCrosswalk.slots.size)
        for (slot in PromotionTerrainCrosswalk.slots) {
            val distinct = slot.historiaNames.map { amounts[it] ?: 0 }.distinct()
            if (distinct.size != 1)
                return PromotionProjection.Unprojectable("Different live effects for ${slot.historiaNames} in ${slot.vpType}")
            val amount = distinct.single()
            values.add(if (!enabled(unit, field) || isUnrepresentedAttack(field)) 0 else amount)
        }
        return PromotionProjection.Value(values)
    }

    private class Amount(private val field: Field) : PromotionFieldProjector<List<Int>> {
        override fun candidate(unit: MapUnit, promotion: Promotion) = values(unit, PromotionEffectProvenance.candidate(promotion), field)
        override fun own(unit: MapUnit) = values(unit, PromotionEffectProvenance.own(unit), field)
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            PromotionProjection.Unprojectable("Terrain effects require a live ruleset")
    }

    private class Flag(private val field: Field) : PromotionFieldProjector<List<Boolean>> {
        private fun convert(value: PromotionProjection<List<Int>>): PromotionProjection<List<Boolean>> = when (value) {
            is PromotionProjection.Unprojectable -> value
            is PromotionProjection.Value -> PromotionProjection.Value(value.value.map { it != 0 })
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = convert(values(unit, PromotionEffectProvenance.candidate(promotion), field))
        override fun own(unit: MapUnit) = convert(values(unit, PromotionEffectProvenance.own(unit), field))
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            PromotionProjection.Unprojectable("Terrain effects require a live ruleset")
    }

    private val attack = Amount(Field.ATTACK)
    private val defense = Amount(Field.DEFENSE)
    private val modifier = Amount(Field.MODIFIER)
    private val ownAttack = Amount(Field.OWN_ATTACK)
    private val ownDefense = Amount(Field.OWN_DEFENSE)
    private val heal = Amount(Field.HEAL)
    private val ignore = Flag(Field.IGNORE_IN)
    private val double = Flag(Field.DOUBLE)
    private val half = Flag(Field.HALF)
    private val extra = Flag(Field.EXTRA)
    private val absentOrigin = PromotionAbsentOriginFlags(PromotionTerrainCrosswalk.slots.size)
    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "terrains.attack" to attack, "terrains.defense" to defense,
        "terrains.modifierAttack" to modifier, "terrains.modifierDefense" to modifier,
        "terrains.ownAttack" to PromotionUnitContextField { ownAttack.own(it) },
        "terrains.ownDefense" to PromotionUnitContextField { ownDefense.own(it) },
        "terrains.doubleHeal" to heal,
        "terrains.ignoreIn" to ignore, "terrains.ownIgnoreIn" to PromotionUnitContextField { ignore.own(it) },
        "terrains.ignoreFrom" to absentOrigin, "terrains.ownIgnoreFrom" to absentOrigin,
        "terrains.doubleMove" to double, "terrains.ownDoubleMove" to PromotionUnitContextField { double.own(it) },
        "terrains.halfMove" to half, "terrains.ownHalfMove" to PromotionUnitContextField { half.own(it) },
        "terrains.extraMove" to extra, "terrains.ownExtraMove" to PromotionUnitContextField { extra.own(it) },
    )

    /** Each record retains unresolved fields; it is not yet a complete scorer input. */
    fun records(unit: MapUnit, promotion: Promotion): List<PromotionTerrainRecord> {
        val fields = projectors.mapValues { (_, projector) -> projector.candidate(unit, promotion) }
        val costs = PromotionTerrainMovementCost.read(unit.civ.gameInfo.ruleset)
        return PromotionTerrainCrosswalk.slots.mapIndexed { index, terrain ->
            val record = fields.mapValues { (_, result) ->
                when (result) {
                    is PromotionProjection.Unprojectable -> result
                    is PromotionProjection.Value -> PromotionProjection.Value((result.value as List<*>)[index])
                }
            }.toMutableMap()
            record["terrains.movementCost"] = costs[index]
            PromotionTerrainRecord(terrain, record)
        }
    }
}
