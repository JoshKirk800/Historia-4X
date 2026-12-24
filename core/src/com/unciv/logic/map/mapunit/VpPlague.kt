package com.unciv.logic.map.mapunit

import com.unciv.logic.automation.unit.VpSeeder
import com.unciv.logic.automation.unit.randRangeInclusive
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.NotificationCategory
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion
import yairm210.purity.annotations.Readonly
import kotlin.math.roundToInt

/**
 *  VP plague promotions (slice P2): which plagues a unit inflicts, the transfer to an opposing unit, the rules a plague or a blocked promotion follows when a unit gains or loses it
 *  and the Prisoners of War promotion of a captured civilian. No state: everything is read from and written to the units.
 *
 *  The helper itself does not look at `plagueLikeVp`. The callers do: [UnitPromotions.addPromotion] and [UnitPromotions.removePromotion] call [mayGain], [onGained] and [onLost]
 *  only with the switch on. [com.unciv.logic.battle.BattleUnitCapture] calls [applyPrisonersOfWar] at each capture and that one looks at the switch itself.
 *  [doPlagueTransfer] is called by [com.unciv.logic.battle.BattlePlague] from [com.unciv.logic.battle.Battle.takeDamage], which is where a plague changes hands; the helper does not look at the switch.
 *
 *  Data: plague promotions carry [UniqueType.PlagueMetadataVp], inflictors [UniqueType.PlagueTransferVp] (only their own promotions count: VP keeps plague rows on promotion entries
 *  and nowhere else, so a unique of the unit type, a policy or a building gives none), blockers [UniqueType.BlocksVpPromotion].
 */
object VpPlague {
    /** Apply the newly added blocks of Boarding Party II once to units saved before the ruleset carried them. */
    fun migrateBoardingBlockers(game: com.unciv.logic.GameInfo) {
        if (!game.ruleset.modOptions.constants.plagueLikeVp || game.boardingBlockersMigrated) return
        game.boardingBlockersMigrated = true
        val promotion = game.ruleset.unitPromotions["Boarding Party II"] ?: return
        val blocks = promotion.getMatchingUniques(UniqueType.BlocksVpPromotion, GameContext.IgnoreConditionals)
            .map { it.params[0] }.filter { it == "Boarded I" || it == "Boarded II" }.toList()
        for (civ in game.civilizations)
            for (unit in civ.units.getCivUnits()) {
                if (promotion.name !in unit.promotions.promotions) continue
                for (blocked in blocks) {
                    unit.promotions.vpBlockedPromotions.add(blocked)
                    if (blocked in unit.promotions.promotions && blocked in game.ruleset.unitPromotions)
                        unit.promotions.removePromotion(blocked)
                }
            }
    }

    /** CvPromotionEntry plague columns: PlagueID, PlaguePriority, PromotionDuration. [id] -1 is VP's "not a plague". */
    class Metadata(val id: Int, val priority: Int, val duration: Int)

    /** One PlagueInfo (V:CvPromotionClasses.h:15-27): the plague, the domain of the recipient, which side applies it and the chance in percent. [domain] is a `[unitType]` filter, `Land` or `Water` for VP's. */
    class Row(val plague: String, val domain: String, val onAttack: Boolean, val onDefense: Boolean, val chance: Int)

    /** VP's CvUnit::DoPlagueTransfer seeds with this constant (V:CvUnit.cpp:31686). */
    private const val ROLL_SEED = 0x09527e40u

    /** The plague data of [promotion], `null` when it is not a plague. */
    @Readonly
    fun metadata(promotion: Promotion): Metadata? {
        val unique = promotion.getMatchingUniques(UniqueType.PlagueMetadataVp, GameContext.IgnoreConditionals).firstOrNull() ?: return null
        return Metadata(unique.params[0].toInt(), unique.params[1].toInt(), unique.params[2].toInt())
    }

    /**
     *  CvUnit::GetPlaguesToInflict (V:CvUnit.cpp:27764-27768) and CvUnit::ModifyPlaguesToInflict (V:CvUnit.cpp:27770-27790): a row per [UniqueType.PlagueTransferVp] of each promotion [unit] holds, STABLY sorted by descending priority of the
     *  plague it inflicts (`PlagueInfo::operator<`, V:CvPromotionClasses.cpp:30). Without a conditional a row applies attacking and defending; `<when attacking>` or `<when defending>` only on that side.
     *  VP appends rows in the order the promotions were gained; Historia keeps no such order, so rows of equal priority follow the ruleset order of their promotion, then the order of the uniques.
     *  A row whose plague is no promotion of the ruleset is left out.
     */
    fun plaguesToInflict(unit: MapUnit): List<Row> {
        val ruleset = unit.civ.gameInfo.ruleset
        val rows = ArrayList<Row>()
        for (promotion in unit.promotions.getPromotions(sorted = true))
            for (unique in promotion.getMatchingUniques(UniqueType.PlagueTransferVp, GameContext.IgnoreConditionals)) {
                if (unique.params[0] !in ruleset.unitPromotions) continue
                val attacking = unique.hasModifier(UniqueType.ConditionalAttacking)
                val defending = unique.hasModifier(UniqueType.ConditionalDefending)
                rows += Row(unique.params[0], unique.params[1], attacking || !defending, defending || !attacking, unique.params[2].toInt())
            }
        return rows.sortedByDescending { priorityOf(ruleset.unitPromotions[it.plague]!!) }
    }

    private fun priorityOf(promotion: Promotion) = metadata(promotion)?.priority ?: 0

    /** CvUnit::IsPromotionBlocked (V:CvUnit.cpp:27724-27728): membership in the set [UnitPromotions.vpBlockedPromotions]. */
    fun isPromotionBlocked(unit: MapUnit, promotionName: String) = promotionName in unit.promotions.vpBlockedPromotions

    /**
     *  CvUnit::HasPlague (V:CvUnit.cpp:22897-22921): [unit] holds a plague of ID [plagueId] with at least [minimumPriority]. [plagueId] -1 asks for any plague whatever its priority.
     */
    fun hasPlague(unit: MapUnit, plagueId: Int, minimumPriority: Int = -1): Boolean {
        for (promotion in unit.promotions.getPromotions()) {
            val metadata = metadata(promotion) ?: continue
            if (plagueId == -1 || (plagueId == metadata.id && metadata.priority >= minimumPriority)) return true
        }
        return false
    }

    /** CvUnit::RemovePlague (V:CvUnit.cpp:22926-22948): removes the plagues of ID [plagueId] with a priority below [higherPriority] (all priorities with -1; [plagueId] -1 removes every plague). */
    fun removePlague(unit: MapUnit, plagueId: Int, higherPriority: Int = -1) {
        val removable = unit.promotions.getPromotions().filter {
            val metadata = metadata(it) ?: return@filter false
            plagueId == -1 || (plagueId == metadata.id && (higherPriority == -1 || metadata.priority < higherPriority))
        }.map { it.name }.toList() // a removal may change the held set
        for (name in removable) unit.promotions.removePromotion(name)
    }

    /**
     *  The checks of CvUnit::setHasPromotion before a promotion is gained (V:CvUnit.cpp:27846-27862) that [UnitPromotions.addPromotion] runs: `false` stops the gain.
     *  A blocked promotion is refused. A plague is refused when [unit] holds a stronger one of its ID, or when it slows work and [unit] cannot work. Otherwise a plague removes the weaker ones of its ID.
     *  Work rate: VP refuses a negative work-rate modifier if the current `workRate(true) <= 1` (V:CvUnit.cpp:15838-15900). Instant-only units have no
     *  ordinary build action and are refused. Ordinary builders use Historia's unit-wide work-rate modifiers and handicap, without an improvement-specific rate.
     */
    fun mayGain(unit: MapUnit, promotion: Promotion): Boolean {
        if (!canGain(unit, promotion)) return false
        val metadata = metadata(promotion)
        if (metadata != null) removePlague(unit, metadata.id, metadata.priority)
        return true
    }

    /** Read-only gain guards from CvUnit::setHasPromotion (V:CvUnit.cpp:27846-27862); unlike [mayGain], never removes weaker plagues. */
    fun canGain(unit: MapUnit, promotion: Promotion): Boolean {
        if (isPromotionBlocked(unit, promotion.name)) return false
        val metadata = metadata(promotion) ?: return true
        if (hasPlague(unit, metadata.id, metadata.priority + 1)) return false
        if (slowsWork(promotion) && wholeUnitWorkRate(unit) <= 1) return false
        return true
    }

    /** Historia represents ordinary builders at 100 work per action, instant-only builders at 1 and other units at 0.
     * Improvement-specific modifiers do not define a unit-wide rate. The handicap follows the existing worker calculation. */
    private fun wholeUnitWorkRate(unit: MapUnit): Int {
        if (!unit.cache.hasUniqueToBuildImprovements) return if (unit.hasUnique(UniqueType.ConstructImprovementInstantly)) 1 else 0
        val context = GameContext(unit.civ, unit = unit)
        val modifier = unit.getMatchingUniques(UniqueType.ImprovementTimeIncrease, context, checkCivInfoUniques = true)
            .filter { it.params[0].equals("All", ignoreCase = true) }.sumOf { it.params[1].toInt() }
        var rate = 100f + modifier
        if (unit.civ.receivesAiHandicap()) rate *= 1f + unit.civ.gameInfo.getDifficulty().aiWorkRateModifier
        return rate.roundToInt().coerceAtLeast(0)
    }

    /** `GetWorkRateMod() < 0`: an [UniqueType.ImprovementTimeIncrease] with a negative rate. */
    private fun slowsWork(promotion: Promotion) =
        promotion.getMatchingUniques(UniqueType.ImprovementTimeIncrease, GameContext.IgnoreConditionals).any { it.params[1].toInt() < 0 }

    /**
     *  After [unit] has stored [promotion] (CvUnit::setHasPromotion, V:CvUnit.cpp:27889-27906; CvUnit::setPromotionActive, V:CvUnit.cpp:28123-28132): every promotion it blocks (other than itself: VP loops forever on that row,
     *  V:CvUnit.cpp:27896-27897) joins the blocked set and is removed when held; a plague's gained turn becomes the current game turn.
     */
    fun onGained(unit: MapUnit, promotion: Promotion) {
        val promotions = unit.promotions
        val ruleset = unit.civ.gameInfo.ruleset
        for (unique in promotion.getMatchingUniques(UniqueType.BlocksVpPromotion, GameContext.IgnoreConditionals)) {
            val blocked = unique.params[0]
            if (blocked == promotion.name) continue
            promotions.vpBlockedPromotions.add(blocked)
            if (blocked in promotions.promotions && blocked in ruleset.unitPromotions) promotions.removePromotion(blocked)
        }
        if (metadata(promotion) != null) setTurnPromotionGained(unit, promotion.name, unit.civ.gameInfo.turns)
    }

    /**
     *  After [unit] has dropped [promotion] (V:CvUnit.cpp:27889-27906 with a false value): what it blocked leaves the set, even if another held promotion blocks it too.
     *  The gained turn goes as well; VP leaves a stale turn behind that nothing reads once the duration is reset (V:CvUnit.cpp:28134-28137).
     */
    fun onLost(unit: MapUnit, promotion: Promotion) {
        for (unique in promotion.getMatchingUniques(UniqueType.BlocksVpPromotion, GameContext.IgnoreConditionals))
            if (unique.params[0] != promotion.name) unit.promotions.vpBlockedPromotions.remove(unique.params[0])
        unit.promotions.plagueGainedTurns.remove(promotion.name)
    }

    /** CvUnit::SetTurnPromotionGained (V:CvUnit.cpp:6967-6976): a turn of 0 or less erases the entry. */
    fun setTurnPromotionGained(unit: MapUnit, promotionName: String, turn: Int) {
        if (turn > 0) unit.promotions.plagueGainedTurns[promotionName] = turn
        else unit.promotions.plagueGainedTurns.remove(promotionName)
    }

    /** The d100 of [doPlagueTransfer]: VP's formula (V:CvUnit.cpp:31686) with Historia's unit IDs, game turn and the low 32 bits of the map seed. [count] is VP's iCount. */
    fun rollPercent(source: MapUnit, recipient: MapUnit, count: Int): Int {
        val gameInfo = source.civ.gameInfo
        val extra = VpSeeder.fromRaw(ROLL_SEED).mix(source.id).mix(recipient.id).mix(count)
        return randRangeInclusive(gameInfo.tileMap.mapParameters.seed.toUInt(), gameInfo.turns, 1, 100, extra)
    }

    /**
     *  CvUnit::DoPlagueTransfer (V:CvUnit.cpp:31651-31701): [source] passes the plagues it inflicts to [recipient], [attacking] telling whether [source] attacks.
     *  Each row of [plaguesToInflict], in that order: the recipient's unit type must match the row's domain (VP compares the recipient's static domain, so an embarked land unit is still Land),
     *  the row must apply on this side, the plague must not be blocked for the recipient, a chance below 100 must be rolled (a chance of 100 or more draws nothing),
     *  and a stronger plague of the same ID refuses it. Then it is added as a free promotion, which applies the rules of [mayGain]; the recipient's movement is cut to its new maximum when above it, whether the add happened or not (as VP).
     *  A recipient that is already destroyed or without health (VP: delayed death) gets nothing. Notifications follow each attempted gain (see [notifyTransfer]).
     *  [roll] gives the d100 (1..100) of a row and receives the source, the recipient and VP's count; the default is [rollPercent].
     */
    fun doPlagueTransfer(source: MapUnit, recipient: MapUnit, attacking: Boolean, roll: (MapUnit, MapUnit, Int) -> Int = { s, r, count -> rollPercent(s, r, count) }) {
        if (recipient.isDestroyed || recipient.health <= 0) return
        val rows = plaguesToInflict(source)
        val ruleset = source.civ.gameInfo.ruleset
        var count = rows.size + 1
        for (row in rows) {
            if (!recipient.type.matchesFilter(row.domain)) continue
            if (attacking && !row.onAttack) continue
            if (!attacking && !row.onDefense) continue
            if (isPromotionBlocked(recipient, row.plague)) continue
            if (row.chance < 100) {
                val rolled = roll(source, recipient, count)
                count--
                if (rolled > row.chance) continue
            }
            val metadata = metadata(ruleset.unitPromotions[row.plague]!!)
            if (hasPlague(recipient, metadata?.id ?: -1, (metadata?.priority ?: 0) + 1)) continue
            recipient.promotions.addPromotion(row.plague, isFree = true)
            if (recipient.currentMovement > recipient.getMaxMovement()) recipient.currentMovement = recipient.getMaxMovement().toFloat()
            notifyTransfer(source, recipient, row)
        }
    }

    /**
     *  The notifications of CvUnit::DoPlagueTransfer without VP's JFD option, which is off (V:CvUnit.cpp:31736-31760; V:NewCustomModOptions.xml `BALANCE_CORE_JFD`): the recipient's owner is always told,
     *  the source's owner only when the chance was below 100. Both are located at the source and show its unit icon. VP words the source's message with a promotion it never fills in; here both name the promotion.
     *  VP sends these after attempting the gain, including when it was already held or the gain guard refused it.
     */
    private fun notifyTransfer(source: MapUnit, recipient: MapUnit, row: Row) {
        val position = source.getTile().position
        if (row.chance < 100)
            source.civ.addNotification("[${row.plague}] Status Effect inflicted by our [${source.name}] on an enemy [${recipient.name}] during combat!",
                position, NotificationCategory.War, source.name, recipient.name)
        recipient.civ.addNotification("[${row.plague}] Status Effect was inflicted on our [${recipient.name}] by an enemy [${source.name}] during combat!",
            position, NotificationCategory.War, source.name, recipient.name)
    }

    /**
     *  CvUnit::createCaptureUnit (V:CvUnit.cpp:2834-2847) for a civilian [unit] now owned by [capturer]: with the ModConstants `prisonersOfWarPromotion` set (empty or a name the ruleset lacks is NO_PROMOTION: [UnitPromotions.addPromotion] ignores it), a held one is removed,
     *  and it is added again only if the unit's [originalOwner] (a civ ID; `null` is none, so not [capturer]) is not [capturer]. Combat units are left alone.
     *  VP makes the captive with `initUnit` first (V:CvUnit.cpp:2823), which gives it the capturer's free promotions: a unit that Historia keeps gets them here, before the
     *  Prisoners of War promotion is looked at, so that the capturer's Statue of Zeus blocks it.
     */
    fun applyPrisonersOfWar(unit: MapUnit, capturer: Civilization, originalOwner: String?) {
        val ruleset = capturer.gameInfo.ruleset
        val constants = ruleset.modOptions.constants
        if (!constants.plagueLikeVp || !unit.isCivilian()) return
        VpTraitPromotions.forEach(unit) { if (it !in unit.promotions.promotions && it in ruleset.unitPromotions) unit.promotions.addPromotion(it, isFree = true) }
        val name = constants.prisonersOfWarPromotion
        if (name in unit.promotions.promotions) unit.promotions.removePromotion(name)
        if (originalOwner != capturer.civID) unit.promotions.addPromotion(name, isFree = true)
    }
}
