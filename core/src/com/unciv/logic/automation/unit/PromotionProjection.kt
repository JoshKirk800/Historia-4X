package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.ai.Flavor
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.models.ruleset.unit.UnitMovementType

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

/** Unit context has no promotion-only coverage: the candidate cannot supply its values. */
class PromotionUnitContextField<T>(private val read: (MapUnit) -> PromotionProjection<T>) : PromotionFieldProjector<T> {
    override fun candidate(unit: MapUnit, promotion: Promotion): PromotionProjection<T> = own(unit)
    override fun own(unit: MapUnit): PromotionProjection<T> = read(unit)
    override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
        PromotionProjection.Unprojectable("Context requires a live unit")
}

/** Partial record for an owner unit actually present in Historia's unit list. */
data class PromotionOwnerUnitRecord(
    val domain: PromotionProjection<PromotionValueVpDomain>,
    val isProjectedToDieNextTurn: Boolean,
)

/**
 * Raw values only: AI_promotionValue clamps personality flavors itself (V:CvUnit.cpp:32133-33635).
 * VP stores level independently and conversion may reduce it (V:CvUnit.cpp:2060,
 * V:CvUnit.cpp:22051-22086); purchased-promotion count does not reconstruct it.
 */
object PromotionContextProjector {
    private fun <T> direct(read: (MapUnit) -> T) = PromotionUnitContextField { unit -> PromotionProjection.Value(read(unit)) }
    private fun flavor(flavor: Flavor) = direct { it.civ.ai.personality(flavor) }

    /** VP uses the unit entry's domain (V:CvUnit.cpp:14652-14656), not the current tile or embarked state. */
    private fun domain(unit: MapUnit): PromotionProjection<PromotionValueVpDomain> = when (unit.baseUnit.type.getMovementType()) {
        UnitMovementType.Land -> PromotionProjection.Value(PromotionValueVpDomain.LAND)
        UnitMovementType.Water -> PromotionProjection.Value(PromotionValueVpDomain.SEA)
        UnitMovementType.Air -> PromotionProjection.Value(PromotionValueVpDomain.AIR)
        null -> PromotionProjection.Unprojectable("Unit type has no mapped movement domain")
    }

    private fun domainFlag(test: (PromotionValueVpDomain) -> Boolean) = PromotionUnitContextField { unit ->
        when (val result = domain(unit)) {
            is PromotionProjection.Value -> PromotionProjection.Value(test(result.value))
            is PromotionProjection.Unprojectable -> result
        }
    }

    /** Present owner units only; VP's list can also contain delayed deaths. The death estimate is
     *  last turn's damage strictly greater than current health (V:CvUnit.cpp:6344-6347).
     *  Leader roles, combat status and delayed-death status are not yet represented. */
    fun ownerRecords(unit: MapUnit): List<PromotionOwnerUnitRecord> =
        unit.civ.units.getCivUnits().map { PromotionOwnerUnitRecord(domain(it), it.isProjectedToDieNextTurn()) }.toList()

    private fun domainExclusion(unit: MapUnit, field: String): PromotionProjection<Boolean> = when (val result = domain(unit)) {
        is PromotionProjection.Unprojectable -> result
        is PromotionProjection.Value -> when (field) {
            "everFortifiable" -> if (result.value != PromotionValueVpDomain.LAND) PromotionProjection.Value(false) else unavailable(field)
            "canAirPatrol" -> if (result.value != PromotionValueVpDomain.AIR) PromotionProjection.Value(false) else unavailable(field)
            else -> unavailable(field)
        }
    }

    private fun ownAmount(unit: MapUnit, type: UniqueType, includeCivilization: Boolean): PromotionProjection<Int> {
        val effects = PromotionEffectProvenance.own(unit).filter {
            it.template == type && (includeCivilization || it.source != PromotionEffectSource.CIVILIZATION)
        }
        if (effects.any { it.modifiers.isNotEmpty() })
            return PromotionProjection.Unprojectable("Conditional $type requires a verified VP mapping")
        var total = 0
        for (effect in effects) {
            val amount = effect.parameters.singleOrNull()?.toIntOrNull()
                ?: return PromotionProjection.Unprojectable("Invalid $type amount in ${effect.identity.historiaName}")
            total += amount
        }
        return PromotionProjection.Value(total)
    }

    private fun amount(type: UniqueType, includeCivilization: Boolean = false) =
        PromotionUnitContextField { unit -> ownAmount(unit, type, includeCivilization) }

    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "offense" to flavor(Flavor.Offense), "defense" to flavor(Flavor.Defense),
        "cityDefense" to flavor(Flavor.CityDefense), "ranged" to flavor(Flavor.Ranged),
        "mobile" to flavor(Flavor.Mobile), "recon" to flavor(Flavor.Recon),
        "naval" to flavor(Flavor.Naval), "navalRecon" to flavor(Flavor.NavalRecon),
        "air" to flavor(Flavor.Air), "antiAir" to flavor(Flavor.Antiair),
        "damage" to direct { it.getMaxHealth() - it.health },
        "maxHitPoints" to direct { it.getMaxHealth() },
        "otherDomain" to PromotionUnitContextField { domain(it) },
        "seaDomain" to domainFlag { it == PromotionValueVpDomain.SEA },
        "airDomain" to domainFlag { it == PromotionValueVpDomain.AIR },
        // VP can never fortify at sea or in the air, nor air patrol outside the air domain
        // (V:CvUnit.cpp:17997-18000, V:CvUnit.cpp:6696-6710). Other cases need more evidence.
        "everFortifiable" to PromotionUnitContextField { domainExclusion(it, "everFortifiable") },
        "canAirPatrol" to PromotionUnitContextField { domainExclusion(it, "canAirPatrol") },
        "plotOwnerAtWar" to direct { it.currentTile.getOwner()?.isAtWarWith(it.civ) == true },
        "needAir" to direct { it.civ.ai.isMilitaryStrategyActive("MILITARYAISTRATEGY_NEED_AIR") },
        "goodyHutsEnabled" to direct { !it.civ.gameInfo.tileMap.mapParameters.noRuins },
        "gainsXpFromScouting" to PromotionUnitContextField { unit ->
            val effects = PromotionEffectProvenance.own(unit).filter {
                it.template == UniqueType.GainsXpFromScouting && it.source != PromotionEffectSource.CIVILIZATION
            }
            if (effects.any { it.modifiers.isNotEmpty() })
                PromotionProjection.Unprojectable("Conditional scouting XP requires a verified VP mapping")
            else PromotionProjection.Value(effects.isNotEmpty())
        },
        "ownInterceptChance" to amount(UniqueType.ChanceInterceptAirAttacks),
        "ownInterceptionCombatModifier" to amount(UniqueType.DamageWhenIntercepting),
        "ownExtraAirInterceptRange" to amount(UniqueType.AirInterceptionRange, includeCivilization = true),
        "ownAirSweepCombatModifier" to amount(UniqueType.StrengthWhenAirsweep),
        "airInterceptRange" to PromotionUnitContextField { unit ->
            when (val extra = ownAmount(unit, UniqueType.AirInterceptionRange, includeCivilization = true)) {
                is PromotionProjection.Value -> PromotionProjection.Value(unit.baseUnit.interceptRange + extra.value)
                is PromotionProjection.Unprojectable -> extra
            }
        },
    )

    fun project(unit: MapUnit): Map<String, PromotionProjection<*>> =
        PromotionProjectionCoverage.fieldFamilies.filterValues { it == PromotionProjectionFamily.CONTEXT }.keys.associateWith { field ->
            projectors[field]?.own(unit) ?: unavailable(field)
        }

    fun unavailable(field: String): PromotionProjection.Unprojectable = PromotionProjection.Unprojectable(
        when (field) {
            "level" -> "VP stores level separately; promotion count cannot reconstruct conversion or leader promotion history"
            "baseMoves" -> "VP baseMoves(false) includes team, trait and monopoly modifiers not represented by getMaxMovement"
            "canAttackRanged" -> "VP ranged attack capability is not established by range or ranged strength"
            "mounted" -> "The VP unit type mounted flag is not established by a Historia unit filter"
            "everFortifiable" -> "Current fortify eligibility is not VP ever-fortifiable"
            "baseCombatStrength", "playerUnits.isCombatUnit" -> "VP runtime base combat strength is not established by unit type strength"
            "allies", "allianceCap" -> "VP city-state alliance count and strength cap lack a verified mapping"
            "playerUnits", "playerUnits.domain", "otherDomain", "seaDomain", "airDomain" ->
                "VP domain and owner unit record mapping is incomplete"
            "playerUnits.isGreatGeneral", "playerUnits.isGreatAdmiral" -> "VP leader role mapping is not established for all unit types"
            "playerUnits.isDelayedDeath" -> "Pending delayed death is not the same as the destroyed state"
            "playerUnits.isProjectedToDieNextTurn" -> "Owner records are unavailable until every member can be projected together"
            "range" -> "Historia range has not been proven equivalent to VP GetRange"
            "numAttacks" -> "VP total attacks include an unresolved friendly promotion aura"
            "canMoveAfterAttacking" -> "Owned effects and VP move-after-attack semantics need a verified mapping"
            "ignoreTerrainCost" -> "Conditional and scoped terrain-cost effects need a verified VP mapping"
            "canAirPatrol" -> "VP air patrol eligibility is not current interception action eligibility"
            "ownNumInterceptions" -> "VP base interception count and unit eligibility need a verified mapping"
            "canAirSweep" -> "VP air sweep eligibility is not established by Historia action eligibility"
            "visibilityRange" -> "VP visibility range and Historia current tile sight are not proven equivalent"
            else -> "No verified context mapping for $field"
        }
    )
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
