package com.unciv.logic.automation.unit

import com.unciv.logic.battle.VpPromotionColumns
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.ruleset.unique.UniqueType

/**
 * The unit scalars of CvUnit::AI_promotionValue (V:CvUnit.cpp:32133-33635) that Historia carries exactly. Each is VP's stored value on the
 * unit; a sum or flag that VP stores comes from the unit's held promotions (CvUnit::setPromotionActive, V:CvUnit.cpp:27994-28252), so
 * civilization effects, which grant no promotion, are left out. A conditional effect has no VP form and is unprojectable.
 *
 * - range: VP's GetRange is the entry Range plus the promotions' RangeChange (V:CvUnit.cpp:15762, 22839, 28178). The pinned database has a
 *   Range only on the units that have RangedCombat and on the two nuclear missiles (24 and 6), and the generator writes a Range of 0 or 2 as
 *   Historia's default of 2. So a unit without ranged strength that has the default has VP Range 0; Historia's `getRange` says 1 for melee
 *   and adds civilization uniques, which is not VP's number.
 * - canAttackRanged: Range above 0 and a base ranged strength above 0 (V:CvUnit.cpp:31374). The base ranged strength is only written when the
 *   unit is created (V:CvUnit.cpp:17029), so it is the entry's RangedCombat, which the generator writes as `rangedStrength`.
 * - baseCombatStrength: VP starts at the entry's Combat and changes it by pillage, stack and cargo bonuses and by CombatChange promotions
 *   (V:CvUnit.cpp:1571, 10737, 20618, 28025, 34201). The pinned database has one pillage bonus (PROMOTION_MINGGHAN), no stack or cargo
 *   combat and no era rows, and Historia has no effect for any of them but CombatChange (`[amount] base combat strength`, read with
 *   `promotionStrengthColumnsLikeVp`, which adds the unit's held sum), so a Historia unit has the entry's strength plus that sum.
 *   Historia's strength readers other than combat (garrison and defender choice, the Impi's half strength, `baseUnit.strength` readers) do not add
 *   it: not built. An air unit takes its ranged strength when its Combat is 0, which hides the entry's Combat: unprojectable.
 * - numAttacks: one attack for a unit with a base combat or ranged strength, none otherwise (V:CvUnit.cpp:1574), plus the promotions' ExtraAttacks
 *   (V:CvUnit.cpp:23657, 28223). The aura term of getNumAttacks (V:CvUnit.cpp:23641-23648) is read only with MOD_API_AREA_EFFECT_PROMOTIONS,
 *   which the pinned CustomModOptions row sets to 0 (Community Patch NewCustomModOptions.xml:722); VP's loader table has no other writer.
 * - ownNumInterceptions: every unit starts with one (V:CvUnit.cpp:1532) and the promotions' NumInterceptionChange adds (V:CvUnit.cpp:28224).
 * - canMoveAfterAttacking: the promotion flag (V:CvUnit.cpp:19169-19179, 28080) or blitz, whose column has no row in the pinned database.
 * - ignoreTerrainCost, everFortifiable's NoDefensiveBonus: promotion flags (V:CvUnit.cpp:18093, 27997, 17997-18000, 28072).
 * - mounted: the unit entry's flag (V:CvUnit.cpp:32336; CvUnitEntry::IsMounted); Historia reads the unique only with mountedUnitFlagLikeVp.
 * - canAirSweep: V:CvUnit.cpp:29425-29455 - capable, not embarked, Range and base ranged strength above 0 and not out of attacks. VP's
 *   isOutOfAttacks is no moves left, or (no blitz, none in the pinned database) attacks made at least the number of attacks (V:CvUnit.cpp:25400-25409).
 * - allies: the player's alive allied City-States (CvPlayer::RefreshCSAlliesFriends, V:CvPlayer.cpp:31521-31543), refreshed when an alliance
 *   changes and at the start of each turn of a major civilization (V:CvMinorCivAI.cpp:11027-11032, V:CvPlayer.cpp:10192); a City-State that dies
 *   in the middle of a turn is still counted by VP until the next refresh, which Historia does not model. A City-State or barbarian owner has 0.
 * - allianceCap: VP's BALANCE_MAX_CS_ALLY_STRENGTH define, 5 (V:CvGlobals.cpp:1627; the pinned Defines row), which is the ModConstants
 *   `cityStateAllyStrengthCap` that the Historia effect of VP's CombatModPerCSAlliance (`[relativeAmount]% Strength per allied City-State`) reads.
 */
object PromotionUnitScalarProjectors {
    /** BaseUnit.range when the ruleset gives none; also what the generator writes for a VP Range of 0 or 2. */
    private const val HISTORIA_DEFAULT_RANGE = 2

    private fun held(unit: MapUnit) =
        PromotionEffectProvenance.own(unit).filter { it.source != PromotionEffectSource.CIVILIZATION }

    private fun sum(unit: MapUnit, type: UniqueType) = PromotionTailProjectors.amounts(type)(held(unit))

    private fun flag(unit: MapUnit, type: UniqueType) = PromotionTailProjectors.flag(type)(held(unit))

    private fun <T, R> PromotionProjection<T>.map(transform: (T) -> R): PromotionProjection<R> = when (this) {
        is PromotionProjection.Value -> PromotionProjection.Value(transform(value))
        is PromotionProjection.Unprojectable -> this
    }

    private fun entryRange(unit: MapUnit): Int {
        val base = unit.baseUnit
        return if (base.rangedStrength == 0 && base.range == HISTORIA_DEFAULT_RANGE) 0 else base.range
    }

    private fun range(unit: MapUnit): PromotionProjection<Int> = sum(unit, UniqueType.Range).map { entryRange(unit) + it }

    private fun canAttackRanged(unit: MapUnit): PromotionProjection<Boolean> =
        if (unit.baseUnit.rangedStrength <= 0) PromotionProjection.Value(false) else range(unit).map { it > 0 }

    private fun baseCombatStrength(unit: MapUnit): PromotionProjection<Int> = when (val domain = PromotionContextProjector.domain(unit)) {
        is PromotionProjection.Unprojectable -> domain
        is PromotionProjection.Value -> {
            val base = if (domain.value == PromotionValueVpDomain.AIR) unit.baseUnit.vpBaseCombat else unit.baseUnit.strength
            if (base == null) PromotionProjection.Unprojectable("Historia air strength does not show whether the VP unit entry has Combat")
            else sum(unit, UniqueType.BaseCombatChange).map {
                base + if (unit.civ.gameInfo.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp) it else 0
            }
        }
    }

    private fun numAttacks(unit: MapUnit): PromotionProjection<Int> {
        val base = unit.baseUnit
        val first = when (val domain = PromotionContextProjector.domain(unit)) {
            is PromotionProjection.Unprojectable -> return domain
            is PromotionProjection.Value -> when {
                base.rangedStrength > 0 -> 1
                domain.value != PromotionValueVpDomain.AIR -> if (base.strength > 0) 1 else 0
                base.vpBaseCombat != null -> if (base.vpBaseCombat!! > 0) 1 else 0
                base.strength > 0 -> return PromotionProjection.Unprojectable("Historia air strength does not show whether the VP unit entry has Combat")
                else -> 0
            }
        }
        return sum(unit, UniqueType.AdditionalAttacks).map { first + it }
    }

    private fun everFortifiable(unit: MapUnit): PromotionProjection<Boolean> {
        when (val domain = PromotionContextProjector.domain(unit)) {
            is PromotionProjection.Unprojectable -> return domain
            is PromotionProjection.Value -> if (domain.value != PromotionValueVpDomain.LAND) return PromotionProjection.Value(false)
        }
        return when (val combat = PromotionContextProjector.isCombatUnit(unit)) {
            is PromotionProjection.Unprojectable -> combat
            is PromotionProjection.Value ->
                if (!combat.value) PromotionProjection.Value(false) else flag(unit, UniqueType.NoDefensiveTerrainBonus).map { !it }
        }
    }

    private fun canAirSweep(unit: MapUnit): PromotionProjection<Boolean> {
        when (val capable = flag(unit, UniqueType.CanAirsweep)) {
            is PromotionProjection.Unprojectable -> return capable
            is PromotionProjection.Value -> if (!capable.value) return capable
        }
        if (unit.isEmbarked() || unit.baseUnit.rangedStrength <= 0 || !unit.hasMovement()) return PromotionProjection.Value(false)
        val inRange = range(unit).orFail { return it }
        if (inRange <= 0) return PromotionProjection.Value(false)
        return numAttacks(unit).map { unit.attacksThisTurn < it }
    }

    private inline fun <T> PromotionProjection<T>.orFail(fail: (PromotionProjection.Unprojectable) -> Nothing): T = when (this) {
        is PromotionProjection.Value -> value
        is PromotionProjection.Unprojectable -> fail(this)
    }

    private fun mounted(unit: MapUnit): PromotionProjection<Boolean> =
        if (!unit.civ.gameInfo.ruleset.modOptions.constants.mountedUnitFlagLikeVp) PromotionProjection.Value(false)
        else flag(unit, UniqueType.IsMountedUnit)

    val projectors: Map<String, PromotionFieldProjector<*>> = mapOf(
        "mounted" to PromotionUnitContextField { mounted(it) },
        "range" to PromotionUnitContextField { range(it) },
        "canAttackRanged" to PromotionUnitContextField { canAttackRanged(it) },
        "baseCombatStrength" to PromotionUnitContextField { baseCombatStrength(it) },
        "numAttacks" to PromotionUnitContextField { numAttacks(it) },
        "ownNumInterceptions" to PromotionUnitContextField { unit -> sum(unit, UniqueType.ExtraInterceptionsPerTurn).map { 1 + it } },
        "canMoveAfterAttacking" to PromotionUnitContextField { flag(it, UniqueType.CanMoveAfterAttacking) },
        "ignoreTerrainCost" to PromotionUnitContextField { flag(it, UniqueType.IgnoresTerrainCost) },
        "everFortifiable" to PromotionUnitContextField { everFortifiable(it) },
        "canAirSweep" to PromotionUnitContextField { canAirSweep(it) },
        "allies" to PromotionUnitContextField { PromotionProjection.Value(VpPromotionColumns.cityStateAllies(it.civ)) },
        "allianceCap" to PromotionUnitContextField {
            PromotionProjection.Value(it.civ.gameInfo.ruleset.modOptions.constants.cityStateAllyStrengthCap)
        },
    )
}
