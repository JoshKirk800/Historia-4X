package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.models.ruleset.unique.UniqueType

/** A VP UnitCombatInfos.ID slot. A missing live filter is an unresolved identity, not an empty class. */
data class PromotionCombatClassIdentity(val vpType: String, val historiaFilter: String?)

/** Pinned VP 5.4.8 ID order; filters follow the generator's UNIT_TYPES and COMBAT_CLASS_TYPES crosswalk in tools/rulegen/units.py. */
object PromotionMatchupCrosswalk {
    val classes = listOf(
        PromotionCombatClassIdentity("UNITCOMBAT_RECON", "Scout"),
        PromotionCombatClassIdentity("UNITCOMBAT_ARCHER", "Archery"),
        PromotionCombatClassIdentity("UNITCOMBAT_MOUNTED", "Mounted"),
        PromotionCombatClassIdentity("UNITCOMBAT_MELEE", "Sword"),
        PromotionCombatClassIdentity("UNITCOMBAT_SIEGE", "Siege"),
        PromotionCombatClassIdentity("UNITCOMBAT_GUN", "Gunpowder"),
        PromotionCombatClassIdentity("UNITCOMBAT_ARMOR", "Armored"),
        PromotionCombatClassIdentity("UNITCOMBAT_HELICOPTER", "Helicopter"),
        PromotionCombatClassIdentity("UNITCOMBAT_NAVALRANGED", "Ranged Water"),
        PromotionCombatClassIdentity("UNITCOMBAT_FIGHTER", "Fighter"),
        PromotionCombatClassIdentity("UNITCOMBAT_BOMBER", "Bomber"),
        PromotionCombatClassIdentity("UNITCOMBAT_NAVALMELEE", "Melee Water"),
        PromotionCombatClassIdentity("UNITCOMBAT_SUBMARINE", "Submarine"),
        PromotionCombatClassIdentity("UNITCOMBAT_CARRIER", "Aircraft Carrier"),
        PromotionCombatClassIdentity("UNITCOMBAT_MISSILE", null),
        PromotionCombatClassIdentity("UNITCOMBAT_NUKE", null),
        PromotionCombatClassIdentity("UNITCOMBAT_SETTLER", null),
        PromotionCombatClassIdentity("UNITCOMBAT_WORKER", null),
        PromotionCombatClassIdentity("UNITCOMBAT_WORKBOAT", null),
        PromotionCombatClassIdentity("UNITCOMBAT_CARAVAN", null),
        PromotionCombatClassIdentity("UNITCOMBAT_CARGO", null),
        PromotionCombatClassIdentity("UNITCOMBAT_MISSIONARY", null),
        PromotionCombatClassIdentity("UNITCOMBAT_INQUISITOR", null),
        PromotionCombatClassIdentity("UNITCOMBAT_DIPLOMACY", null),
        PromotionCombatClassIdentity("UNITCOMBAT_ARCHAEOLOGIST", null),
        PromotionCombatClassIdentity("UNITCOMBAT_SPECIAL_PEOPLE", null),
        PromotionCombatClassIdentity("UNITCOMBAT_SPACESHIP", null),
    )
    val domains = listOf(
        PromotionValueVpDomain.SEA, PromotionValueVpDomain.AIR, PromotionValueVpDomain.LAND,
        PromotionValueVpDomain.IMMOBILE, PromotionValueVpDomain.HOVER,
    )
    val domainFilters = mapOf("Water" to PromotionValueVpDomain.SEA, "Air" to PromotionValueVpDomain.AIR,
        "Land" to PromotionValueVpDomain.LAND)
}

data class PromotionCombatClassRecord(val combatClass: PromotionCombatClassIdentity, val fields: Map<String, PromotionProjection<*>>)
data class PromotionDomainRecord(val domain: PromotionValueVpDomain, val fields: Map<String, PromotionProjection<*>>)

/**
 * Dark candidate matchup records; no unit-context or picker activation. CvPromotionEntry::CacheResults
 * loads separate adjacent, domain and unit-combat arrays (V:CvPromotionClasses.cpp:1110-1144,
 * V:CvPromotionClasses.cpp:1175-1214, V:CvPromotionClasses.cpp:1216-1255). CvUnit::AI_promotionValue
 * scores them independently (V:CvUnit.cpp:33311-33394).
 *
 * Only exact `Strength <vs [filter] units>` shapes with at most one attack/defense condition are
 * classified. VP's adjacent arrays count particular adjacent unit classes, not a target-class bonus;
 * a conditional mentioning adjacency is therefore unresolved rather than misclassified. Mapping a
 * live type name to a VP class identifies the slot, not proof that every unit belongs to the same
 * class in both rulesets. Unmapped filters and missing live types remain unresolved.
 */
object PromotionMatchupEffects {
    private enum class Part { GENERIC, ATTACK, DEFENSE, ADJACENT_GENERIC, ADJACENT_ATTACK, ADJACENT_DEFENSE }
    private val vs = Regex("^vs \\[([^\\]]+)] units$")
    private val classNames = listOf("unitCombatModifierPercent", "unitCombatModifierPercentAttack", "unitCombatModifierPercentDefense",
        "combatModPerAdjacentUnitCombatModifierPercent", "combatModPerAdjacentUnitCombatAttackModifier",
        "combatModPerAdjacentUnitCombatDefenseModifier")
    private val domainNames = listOf("domainModifierPercent", "domainAttackPercent", "domainDefensePercent")

    private fun amounts(unit: MapUnit, promotion: Promotion, domain: Boolean, part: Part): PromotionProjection<List<Int>> {
        val classes = PromotionMatchupCrosswalk.classes
        val filters = PromotionMatchupCrosswalk.domainFilters
        val totals = HashMap<String, Int>()
        val adjacentPart = part == Part.ADJACENT_GENERIC || part == Part.ADJACENT_ATTACK || part == Part.ADJACENT_DEFENSE
        for (effect in PromotionEffectProvenance.candidate(promotion)) {
            if (effect.template == null && (effect.text.contains("unit combat", true) || effect.text.contains("domain", true) ||
                    effect.text.contains("adjacent", true) || effect.text.contains("<vs ", true)))
                return PromotionProjection.Unprojectable("Unrecognized matchup effect in ${effect.text}")
            if (effect.template != UniqueType.Strength) continue
            if (effect.modifiers.any { it.contains("adjacent", true) }) {
                if (adjacentPart) return PromotionProjection.Unprojectable("Adjacent combat-class effect is not established: ${effect.text}")
                if (effect.modifiers.any { vs.matches(it) })
                    return PromotionProjection.Unprojectable("Additional matchup condition in ${effect.text}")
                continue
            }
            val matched = effect.modifiers.filter { vs.matches(it) }
            if (matched.isEmpty()) continue
            val match = matched.singleOrNull() ?: return PromotionProjection.Unprojectable("Multiple matchup filters in ${effect.text}")
            val filter = vs.matchEntire(match)!!.groupValues[1]
            val classSlot = classes.firstOrNull { it.historiaFilter == filter }
            val domainSlot = filters[filter]
            if (classSlot == null && domainSlot == null)
                return PromotionProjection.Unprojectable("Unmapped matchup filter $filter in ${effect.text}")
            if (domain && domainSlot == null || !domain && classSlot == null) continue
            if (effect.modifiers.any { it != match && it != "when attacking" && it != "when defending" } ||
                effect.modifiers.size !in 1..2 || effect.modifiers.contains("when attacking") && effect.modifiers.contains("when defending"))
                return PromotionProjection.Unprojectable("Additional matchup condition in ${effect.text}")
            val amount = effect.parameters.singleOrNull()?.toIntOrNull()
                ?: return PromotionProjection.Unprojectable("Invalid matchup amount in ${effect.text}")
            val actual = when {
                "when attacking" in effect.modifiers -> Part.ATTACK
                "when defending" in effect.modifiers -> Part.DEFENSE
                else -> Part.GENERIC
            }
            if (part == actual) totals[filter] = (totals[filter] ?: 0) + amount
        }
        if (domain) return PromotionProjection.Value(PromotionMatchupCrosswalk.domains.map { target ->
            val filter = filters.entries.firstOrNull { it.value == target }?.key
            totals[filter] ?: 0
        })
        val missing = classes.firstOrNull { it.historiaFilter != null && it.historiaFilter !in unit.civ.gameInfo.ruleset.unitTypes }
        if (missing != null) return PromotionProjection.Unprojectable("No Historia unit type ${missing.historiaFilter} for ${missing.vpType}")
        return PromotionProjection.Value(classes.map { totals[it.historiaFilter] ?: 0 })
    }

    private class Amount(private val domain: Boolean, private val part: Part) : PromotionFieldProjector<List<Int>> {
        override fun candidate(unit: MapUnit, promotion: Promotion): PromotionProjection<List<Int>> {
            if (!domain && PromotionMatchupCrosswalk.classes.any { it.historiaFilter == null })
                return PromotionProjection.Unprojectable("Not all VP combat class identities have verified live filters")
            if (domain) return PromotionProjection.Unprojectable("Immobile and hover domains have no verified live filters")
            return amounts(unit, promotion, domain, part)
        }
        override fun own(unit: MapUnit): PromotionProjection<List<Int>> = PromotionProjection.Unprojectable("Matchup fields describe the candidate promotion")
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = PromotionProjection.Unprojectable("Matchup effects require live ruleset identity")
    }
    val projectors: Map<String, PromotionFieldProjector<*>> = buildMap {
        for ((index, name) in classNames.withIndex()) put("unitCombatClasses.$name", Amount(false, Part.entries[index]))
        for ((index, name) in domainNames.withIndex()) put("domains.$name", Amount(true, Part.entries[index]))
    }

    fun classRecords(unit: MapUnit, promotion: Promotion): List<PromotionCombatClassRecord> {
        val values = Part.entries.map { amounts(unit, promotion, false, it) }
        return PromotionMatchupCrosswalk.classes.mapIndexed { index, identity ->
            val fields = classNames.mapIndexed { fieldIndex, name ->
                val result = values[fieldIndex]
                val value = if (identity.historiaFilter == null) PromotionProjection.Unprojectable("No verified live filter for ${identity.vpType}")
                else when (result) {
                    is PromotionProjection.Unprojectable -> result
                    is PromotionProjection.Value -> PromotionProjection.Value(result.value[index])
                }
                "unitCombatClasses.$name" to value
            }.toMap()
            PromotionCombatClassRecord(identity, fields)
        }
    }

    fun domainRecords(unit: MapUnit, promotion: Promotion): List<PromotionDomainRecord> {
        val values = Part.entries.take(3).map { amounts(unit, promotion, true, it) }
        return PromotionMatchupCrosswalk.domains.mapIndexed { index, domain ->
            PromotionDomainRecord(domain, domainNames.mapIndexed { fieldIndex, name ->
                val value = if (domain == PromotionValueVpDomain.IMMOBILE || domain == PromotionValueVpDomain.HOVER)
                    PromotionProjection.Unprojectable("No verified live filter for $domain")
                else when (val result = values[fieldIndex]) {
                    is PromotionProjection.Unprojectable -> result
                    is PromotionProjection.Value -> PromotionProjection.Value(result.value[index])
                }
                "domains.$name" to value
            }.toMap() + ("domains.domain" to PromotionProjection.Value(domain)))
        }
    }
}
