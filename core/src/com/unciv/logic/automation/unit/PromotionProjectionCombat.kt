package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion

/** Candidate metadata, not current conditional truth (CvUnit::AI_promotionValue, V:CvUnit.cpp:32167-32309,32519-32529). */
object PromotionCombatProjectors {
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

        override fun candidate(unit: MapUnit, promotion: Promotion): PromotionProjection<Int> =
            gated(unit, PromotionEffectProvenance.candidate(promotion))

        // CvUnit::setPromotionActive adds promotion values to the stored modifiers (V:CvUnit.cpp:28198-28199).
        override fun own(unit: MapUnit): PromotionProjection<Int> = gated(unit,
            PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION })

        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = total(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    private object InstantHeal : PromotionFieldProjector<Boolean> {
        private fun read(promotion: Promotion): PromotionProjection<Boolean> {
            val candidate = PromotionEffectProvenance.candidate(promotion)
            val effects = candidate.filter { it.template == UniqueType.OneTimeUnitHeal }
            if (effects.isNotEmpty()) {
                val skip = candidate.filter { it.template == UniqueType.SkipPromotion }
                if (effects.size != 1 || skip.size != 1 || skip.single().modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Instant heal must not retain its promotion")
            }
            for (effect in effects) {
                if (effect.modifiers.isNotEmpty() || effect.parameters != listOf("This Unit", "50"))
                    return PromotionProjection.Unprojectable("Instant heal must target this unit for exactly 50 HP without modifiers")
            }
            return PromotionProjection.Value(effects.isNotEmpty())
        }
        override fun candidate(unit: MapUnit, promotion: Promotion) = read(promotion)
        override fun own(unit: MapUnit): PromotionProjection<Boolean> =
            PromotionProjection.Unprojectable("Instant heal is a candidate action, not an owned effect")
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> = when (val result = read(promotion)) {
            is PromotionProjection.Value -> PromotionProjection.Value(Unit)
            is PromotionProjection.Unprojectable -> result
        }
    }

    /** Candidate-only VP promotion metadata; it is not an owned unit counter. */
    private abstract class PlagueCandidate<T>(private val type: UniqueType, private val disabled: T) : PromotionFieldProjector<T> {
        protected abstract fun read(effects: List<PromotionEffect>): PromotionProjection<T>
        override fun candidate(unit: MapUnit, promotion: Promotion): PromotionProjection<T> {
            val effects = PromotionEffectProvenance.candidate(promotion)
            val result = read(effects)
            if (result is PromotionProjection.Unprojectable) return result
            val targets = unit.civ.gameInfo.ruleset.unitPromotions
            for (effect in effects) {
                if (effect.template == type && effect.parameters[0] !in targets)
                    return PromotionProjection.Unprojectable("Unknown promotion ${effect.parameters[0]} in ${effect.identity.historiaName}")
            }
            return if (unit.civ.gameInfo.ruleset.modOptions.constants.plagueLikeVp) result else PromotionProjection.Value(disabled)
        }
        override fun own(unit: MapUnit): PromotionProjection<T> =
            PromotionProjection.Unprojectable("VP plague metadata belongs to the candidate promotion")
        override fun candidateCoverage(promotion: Promotion): PromotionProjection<Unit> =
            when (val result = read(PromotionEffectProvenance.candidate(promotion))) {
                is PromotionProjection.Value -> PromotionProjection.Value(Unit)
                is PromotionProjection.Unprojectable -> result
            }
    }

    // GetPlagues preserves each source row, including rows differing only in domain (V:CvUnit.cpp:32600-32613).
    // This is promotion valuation, not the separate tactical plague estimate (V:CvUnit.cpp:17825-17853).
    private object PlagueChances : PlagueCandidate<List<Int>>(UniqueType.PlagueTransferVp, emptyList()) {
        override fun read(effects: List<PromotionEffect>): PromotionProjection<List<Int>> {
            val chances = ArrayList<Int>()
            for (effect in effects) {
                if (effect.template != UniqueType.PlagueTransferVp) continue
                if (effect.modifiers.any { it != "when attacking" && it != "when defending" } ||
                    effect.modifiers.size > 2 || (effect.modifiers.size == 2 && effect.modifiers[0] == effect.modifiers[1]))
                    return PromotionProjection.Unprojectable("Unmapped plague modifiers in ${effect.identity.historiaName}")
                if (effect.parameters.size != 3 || effect.parameters[0].isBlank())
                    return PromotionProjection.Unprojectable("Invalid plague row in ${effect.identity.historiaName}")
                if (effect.parameters[1] != "Land" && effect.parameters[1] != "Water" && effect.parameters[1] != "Air")
                    return PromotionProjection.Unprojectable("Unmapped plague domain in ${effect.identity.historiaName}")
                val chance = effect.parameters[2].toIntOrNull()
                    ?: return PromotionProjection.Unprojectable("Invalid plague chance in ${effect.identity.historiaName}")
                chances.add(chance)
            }
            return PromotionProjection.Value(chances)
        }
    }

    // VP loads valid target IDs into a set, including self (V:CvPromotionClasses.cpp:1312-1337; V:CvUnit.cpp:32615-32621).
    private object BlockedPromotions : PlagueCandidate<Int>(UniqueType.BlocksVpPromotion, 0) {
        override fun read(effects: List<PromotionEffect>): PromotionProjection<Int> {
            val targets = HashSet<String>()
            for (effect in effects) {
                if (effect.template != UniqueType.BlocksVpPromotion) continue
                if (effect.modifiers.isNotEmpty())
                    return PromotionProjection.Unprojectable("Unmapped blocker modifiers in ${effect.identity.historiaName}")
                val target = effect.parameters.singleOrNull()?.takeIf { it.isNotBlank() }
                    ?: return PromotionProjection.Unprojectable("Invalid blocked promotion in ${effect.identity.historiaName}")
                targets.add(target)
            }
            return PromotionProjection.Value(targets.size)
        }
    }

    private val attack = PromotionCombatClassification.strength("attackMod")
    private val defense = PromotionCombatClassification.strength("defenseMod")
    private val splash = Amount(UniqueType.SplashDamageVpPromotion, enabled = {
        it.civ.gameInfo.ruleset.modOptions.constants.splashDamageLikeVp
    })
    private val strengthColumns: (MapUnit) -> Boolean = { it.civ.gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp }
    private val resultColumns: (MapUnit) -> Boolean = { it.civ.gameInfo.ruleset.modOptions.constants.promotionCombatResultColumnsLikeVp }
    private val attackFortified = Amount(UniqueType.AttackFortifiedStrength, enabled = strengthColumns)

    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        // Strength columns with a Historia effect behind promotionStrengthColumnsLikeVp: without the switch the unique does nothing, so the column is 0.
        "attackFortified" to attackFortified,
        "ownAttackFortified" to PromotionUnitContextField { attackFortified.own(it) },
        "noAdjacentUnit" to Amount(UniqueType.NoAdjacentUnitStrength, enabled = strengthColumns),
        "combatChange" to Amount(UniqueType.BaseCombatChange, enabled = strengthColumns),
        "fortifiedModifier" to Amount(UniqueType.FortificationBonus, enabled = strengthColumns),
        "combatPerAlliance" to Amount(UniqueType.StrengthPerCityStateAlly, enabled = strengthColumns),
        // The combat result columns (promotionCombatResultColumnsLikeVp): the unit's held sum of the unique, 0 without the switch.
        "changeDamageValue" to Amount(UniqueType.ChangeDamageValue, enabled = resultColumns),
        "tileDamageIfNotMoved" to Amount(UniqueType.TileDamageIfNotMoved, enabled = resultColumns),
        "influenceFromCombatXpTimes100" to Amount(UniqueType.InfluenceFromCombatXp, enabled = resultColumns),
        "plagueApplyChances" to PlagueChances,
        "blockedPromotionCount" to BlockedPromotions,
        "splashDamage" to splash,
        "ownSplashDamage" to PromotionUnitContextField { splash.own(it) },
        "aoeDamageOnKill" to Amount(UniqueType.AoeDamageOnKillVpPromotion, enabled = {
            it.civ.gameInfo.ruleset.modOptions.constants.aoeDamageOnKillLikeVp
        }),
        "instantHeal" to InstantHeal,
        "attackMod" to attack,
        "ownAttackModifier" to PromotionUnitContextField { unit -> attack.own(unit) },
        "rangedAttackModifier" to PromotionCombatClassification.strength("rangedAttackModifier"),
        "defenseMod" to defense,
        // The scorer reads getDefenseModifier() (V:CvUnit.cpp:32591), which adds GetGiveDefenseModToUnit only with MOD_API_AREA_EFFECT_PROMOTIONS
        // (V:CvUnit.cpp:19723-19730); the pinned CustomModOptions row API_AREA_EFFECT_PROMOTIONS is 0 (Community Patch NewCustomModOptions.xml:722), and
        // no pinned promotion has GiveDefenseMod. What is left is the stored sum of the promotions' DefenseMod (V:CvUnit.cpp:28199).
        "ownDefenseModifier" to PromotionUnitContextField { unit -> defense.own(unit) },
        "damageTakenMod" to Amount(UniqueType.DamageTakenModifier, enabled = {
            it.civ.gameInfo.ruleset.modOptions.constants.combatHealthStrengthLikeVp
        }),
        "maxHitPointsChange" to Amount(UniqueType.MaxHitPointsChange, enabled = {
            it.civ.gameInfo.ruleset.modOptions.constants.unitMaxHitPointsLikeVp
        }),
        "extraFlankPower" to Amount(UniqueType.ExtraFlankPower, enabled = {
            it.civ.gameInfo.ruleset.modOptions.constants.flankPowerLikeVp
        }),
    )
}
