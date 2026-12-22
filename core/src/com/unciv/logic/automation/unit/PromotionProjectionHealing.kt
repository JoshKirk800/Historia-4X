package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion

/**
 * Promotion values are stored by CvUnit::setPromotionActive (V:CvUnit.cpp:27994-28189).
 * The candidate and own values are the unmultiplied promotion counters, not healing received:
 * CvUnit::GetFlatHealRate (V:CvUnit.cpp:22488-22492), CvUnit::getSameTileHeal (V:CvUnit.cpp:23037-23041)
 * and CvUnit::getAdjacentTileHeal (V:CvUnit.cpp:23053-23057) return stored values; isAlwaysHeal is a flag.
 * Historia's HealingEffectsDoubled acts on the recipient's healing, not these values. It therefore neither
 * doubles them nor makes them unprojectable, whether supplied by a promotion or civilization. A candidate
 * containing only that unique contributes zero/false to these fields. VP applies its terrain/feature doubles
 * later in CvUnit::healRate (V:CvUnit.cpp:8086-8103), not in the promotion counters.
 */
object PromotionHealingProjectors {
    private class Amount(
        private val type: UniqueType,
        private val enabled: (MapUnit) -> Boolean = { true },
    ) : PromotionFieldProjector<Int> {
        private fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template != type) continue
                if (effect.modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Unmapped $type modifiers in ${effect.identity.historiaName}")
                val amount = effect.parameters.singleOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid $type amount in ${effect.identity.historiaName}")
                total += amount
            }
            return PromotionProjection.Value(total)
        }

        private fun gated(unit: MapUnit, effects: List<PromotionEffect>): PromotionProjection<Int> =
            when (val result = total(effects)) {
                is PromotionProjection.Unprojectable -> result
                is PromotionProjection.Value -> if (enabled(unit)) result else PromotionProjection.Value(0)
            }

        override fun candidate(unit: MapUnit, promotion: Promotion) = gated(unit, PromotionEffectProvenance.candidate(promotion))
        // VP's stored counters do not include policy effects that do not grant promotions.
        override fun own(unit: MapUnit) = gated(unit,
            PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = total(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    private class Flag(private val type: UniqueType) : PromotionFieldProjector<Boolean> {
        private fun read(effects: List<PromotionEffect>): PromotionProjection<Boolean> {
            var found = false
            for (effect in effects) {
                if (effect.template != type) continue
                if (effect.modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Unmapped $type modifiers in ${effect.identity.historiaName}")
                found = true
            }
            return PromotionProjection.Value(found)
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = read(PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit) = read(
            PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = read(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    private enum class Territory { FRIENDLY, NEUTRAL, ENEMY }

    /**
     * Where a `[N] HP when healing` effect applies, in VP's three stored counters (CvUnit::getExtraFriendlyHeal/NeutralHeal/EnemyHeal,
     * set by V:CvUnit.cpp:28185-28187 and added by territory in CvUnit::healRate, V:CvUnit.cpp:8014-8061). The generator writes one unique
     * for all three equal columns, the Friendly Land form for the friendly one, and the Foreign Land form when neutral and enemy are equal
     * (`tools/rulegen/units.py`; unequal neutral and enemy is a generator problem), so only these three shapes are a counter. A
     * different condition, such as Enemy Land alone, is not a VP column and is not summed into a neighbour.
     * VP adds the neutral extra on any city of another team, allied or not, while Historia's Foreign Land excludes an allied city; this
     * is a live healing difference for a later fix, not part of the stored counter.
     */
    private fun territories(modifiers: List<String>): Set<Territory>? = when (modifiers) {
        emptyList<String>() -> Territory.values().toSet()
        listOf("in [Foreign Land] tiles") -> setOf(Territory.NEUTRAL, Territory.ENEMY)
        listOf("in [Friendly Land] tiles") -> setOf(Territory.FRIENDLY)
        else -> null
    }

    private fun amountOf(effect: PromotionEffect): Int? = effect.parameters.singleOrNull()?.toIntOrNull()

    private class TerritoryHeal(private val territory: Territory) : PromotionFieldProjector<Int> {
        private fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template != UniqueType.Heal) continue
                val covered = territories(effect.modifiers)
                    ?: return PromotionProjection.Unprojectable("Heal condition of ${effect.identity.historiaName} is not a VP territory heal column")
                val amount = amountOf(effect)
                    ?: return PromotionProjection.Unprojectable("Invalid Heal amount in ${effect.identity.historiaName}")
                if (territory in covered) total += amount
            }
            return PromotionProjection.Value(total)
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = total(PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit) = total(
            PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = total(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    /**
     * VP's CityAttackPlunderModifier is the percentage of the damage a unit does to a city that it takes as gold
     * (CvUnitCombat::ApplyPostCityCombatEffects, V:CvUnitCombat.cpp:4357-4374), summed by CvUnit::setPromotionActive (V:CvUnit.cpp:28163). The generator
     * writes it as exactly `Earn [N]% of the damage done to [City] units as [Gold]`. Historia adds the percentages first and truncates once
     * (Battle.plunderFromDamage), like VP's counter. A plunder of any other filter or stockpile can also match a city or pay another
     * stockpile, so it is not this counter and stays unprojectable.
     */
    private class CityPlunder : PromotionFieldProjector<Int> {
        private fun total(effects: List<PromotionEffect>): PromotionProjection<Int> {
            var total = 0
            for (effect in effects) {
                if (effect.template != UniqueType.DamageUnitsPlunder) continue
                if (effect.modifiers.isNotEmpty() || effect.parameters.getOrNull(1) != "City" || effect.parameters.getOrNull(2) != "Gold")
                    return PromotionProjection.Unprojectable("Plunder of ${effect.identity.historiaName} is not VP city plunder")
                total += effect.parameters.firstOrNull()?.toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid plunder amount in ${effect.identity.historiaName}")
            }
            return PromotionProjection.Value(total)
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = total(PromotionEffectProvenance.candidate(promotion))
        override fun own(unit: MapUnit) = total(
            PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = total(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    private val friendlyHeal = TerritoryHeal(Territory.FRIENDLY)
    private val neutralHeal = TerritoryHeal(Territory.NEUTRAL)
    private val enemyHeal = TerritoryHeal(Territory.ENEMY)
    private val plunder = CityPlunder()
    private val ignoreLos = Flag(UniqueType.IndirectFire)

    private val city = Amount(UniqueType.CityAssaultDamageReduction) {
        it.civ.gameInfo.ruleset.modOptions.constants.combatHealthStrengthLikeVp
    }
    private val same = Amount(UniqueType.HealSameTileUnits) { it.civ.gameInfo.ruleset.modOptions.constants.unitHealingLikeVp }
    private val adjacent = Amount(UniqueType.HealAdjacentUnits)
    private val flat = Amount(UniqueType.FlatHealingVpPromotion) { it.civ.gameInfo.ruleset.modOptions.constants.flatHealingLikeVp }
    private val always = Flag(UniqueType.HealsEvenAfterAction)
    private val outside = Flag(UniqueType.HealsOutsideFriendlyTerritory)
    private val pillage = Flag(UniqueType.NoMovementToPillage)
    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "damageReductionCityAssault" to city,
        "ownDamageReductionCityAssault" to PromotionUnitContextField { city.own(it) },
        "extraAttacks" to Amount(UniqueType.AdditionalAttacks),
        "rangeChange" to Amount(UniqueType.Range),
        "sameTileHealChange" to same,
        "ownSameTileHeal" to PromotionUnitContextField { same.own(it) },
        "adjacentTileHealChange" to adjacent,
        "ownAdjacentTileHeal" to PromotionUnitContextField { adjacent.own(it) },
        "alwaysHeal" to always,
        "ownAlwaysHeal" to PromotionUnitContextField { always.own(it) },
        "flatHealRate" to flat,
        "ownFlatHealRate" to PromotionUnitContextField { flat.own(it) },
        "healOutsideFriendly" to outside,
        "ownHealOutsideFriendly" to PromotionUnitContextField { outside.own(it) },
        "freePillageMoves" to pillage,
        "ownFreePillageMoves" to PromotionUnitContextField { pillage.own(it) },
        "friendlyHealChange" to friendlyHeal,
        "ownFriendlyHeal" to PromotionUnitContextField { friendlyHeal.own(it) },
        "neutralHealChange" to neutralHeal,
        "ownNeutralHeal" to PromotionUnitContextField { neutralHeal.own(it) },
        "enemyHealChange" to enemyHeal,
        "ownEnemyHeal" to PromotionUnitContextField { enemyHeal.own(it) },
        "cityAttackPlunder" to plunder,
        "ownCityAttackPlunder" to PromotionUnitContextField { plunder.own(it) },
        "rangeAttackIgnoreLos" to ignoreLos,
        "ownRangeAttackIgnoreLos" to PromotionUnitContextField { ignoreLos.own(it) },
        "candidateMoveAfterAttacking" to Flag(UniqueType.CanMoveAfterAttacking),
    )
}
