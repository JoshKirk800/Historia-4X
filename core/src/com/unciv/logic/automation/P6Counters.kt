package com.unciv.logic.automation

import java.util.concurrent.atomic.AtomicLongArray
import yairm210.purity.annotations.Pure

/** Process-local, opt-in simulation telemetry. Never serialized with a game. */
object P6Counters {
    @JvmField @Volatile var enabled = false

    const val SUPPLY_DEAD = 0
    const val SUPPLY_EVALUATIONS = 1
    const val SUPPLY_NONZERO = 2
    const val SUPPLY_LOWER = 3
    const val SUPPLY_SLOTS_REMOVED = 4
    const val NEEDS_EVALUATIONS = 5
    const val NEEDS_NONZERO = 6
    const val NEEDS_UNHAPPINESS = 7
    const val WAR_DAMAGE_UPDATES = 8
    const val WAR_TURN_UPDATES = 9
    const val WAR_READS = 10
    const val WAR_CHANGES = 11
    const val WAR_CHANGE_SUM = 12
    const val UNIT_COST_QUOTES = 13
    const val UNIT_COST_NONZERO = 14
    const val UNIT_COST_PRICE_CHANGED = 15
    const val WAR_STATE_EVALUATIONS = 16
    const val WAR_STATE_CHANGED = 17
    const val APPROACH_EVALUATIONS = 18
    const val APPROACH_PENALTIES = 19
    const val WEIGHTS_CALLS = 20
    const val WEIGHTS_NONZERO = 21
    const val WEIGHTS_DELTA_SUM = 22
    const val PEACE_WILLINGNESS_EVALUATIONS = 23
    const val PEACE_WILLINGNESS_NONZERO = 24
    const val PEACE_OFFERS_EVALUATIONS = 25
    const val PEACE_OFFERS_NONZERO = 26
    const val PEACE_OFFERS_SCORE_CHANGED = 27
    const val WAR_TEAM_READS = 28

    private val counts = AtomicLongArray(29)
    @Pure @Suppress("purity") // Like logging, telemetry is external to game state.
    fun hit(id: Int) { if (enabled) counts.incrementAndGet(id) }
    @Pure @Suppress("purity") // The counter cannot affect the result observed by game code.
    fun add(id: Int, delta: Long) { if (enabled) counts.addAndGet(id, delta) }
    fun reset() { for (id in 0 until counts.length()) counts.set(id, 0) }
    fun snapshot(): LongArray = LongArray(counts.length()) { counts.get(it) }

    /** Fixed schema; getter evaluation counts include calls by diagnostic reporting. */
    fun report(): String {
        val values = snapshot()
        val out = StringBuilder("## P6 switch counters\n")
        fun pending(name: String) { out.appendLine("- $name: not instrumented yet") }
        fun metric(id: Int, name: String) { out.appendLine("  - $name: ${values[id]}") }
        fun group(name: String) { out.appendLine("- $name:") }
        out.appendLine("- ignoreZocPromotionMappingLikeVp: zero by construction in shipped BNW")
        pending("airCasualtyEventsLikeVp")
        pending("flatHealingLikeVp")
        pending("keepConqueredBuildingsLikeVp")
        pending("captureOrderingLikeVp")
        pending("tacticalSwapReadinessLikeVp")
        pending("tacticalGarrisonScoringLikeVp")
        pending("tacticalBlockadeScoringLikeVp")
        pending("cityBlockadeStrengthLikeVp")
        pending("cityDamageTrackingLikeVp")
        pending("nukePopulationLossLikeVp")
        out.appendLine("- unitSupplyOverviewLikeVp: UI-only, not observable in the headless sim")
        group("unitSupplyDeadPlayerLikeVp")
        metric(SUPPLY_DEAD, "defeated supply getter evaluations")
        pending("barbarianTechLikeVp")
        group("warWearinessLikeVp")
        metric(WAR_DAMAGE_UPDATES, "damage-update entries")
        metric(WAR_TURN_UPDATES, "turn-update entries")
        metric(WAR_READS, "highest-player getter evaluations")
        metric(WAR_TEAM_READS, "individual percent getter evaluations")
        metric(WAR_CHANGES, "nonzero stored changes")
        metric(WAR_CHANGE_SUM, "signed stored change sum")
        group("unitSupplyWarWearinessLikeVp")
        metric(SUPPLY_EVALUATIONS, "supply getter evaluations")
        metric(SUPPLY_NONZERO, "nonzero percent evaluations")
        metric(SUPPLY_LOWER, "lower integer total evaluations")
        metric(SUPPLY_SLOTS_REMOVED, "supply-cap slots removed sum")
        group("unitCostWarWearinessLikeVp")
        metric(UNIT_COST_QUOTES, "surcharge evaluations")
        metric(UNIT_COST_NONZERO, "nonzero surcharge evaluations")
        metric(UNIT_COST_PRICE_CHANGED, "rounded final price quotes changed")
        group("needsWarWearinessLikeVp")
        metric(NEEDS_EVALUATIONS, "needs getter evaluations")
        metric(NEEDS_NONZERO, "nonzero unhappiness evaluations")
        metric(NEEDS_UNHAPPINESS, "unhappiness evaluation sum")
        group("warStateWarWearinessLikeVp")
        metric(WAR_STATE_EVALUATIONS, "score evaluations")
        metric(WAR_STATE_CHANGED, "scores changed")
        group("approachWarWearinessLikeVp")
        metric(APPROACH_EVALUATIONS, "penalty evaluations")
        metric(APPROACH_PENALTIES, "true penalty results")
        group("approachWeightsWarWearinessLikeVp")
        metric(WEIGHTS_CALLS, "eligible calls")
        metric(WEIGHTS_NONZERO, "calls with nonzero applied delta")
        metric(WEIGHTS_DELTA_SUM, "signed applied delta sum")
        group("peaceWillingnessWarWearinessLikeVp")
        metric(PEACE_WILLINGNESS_EVALUATIONS, "willingness evaluations")
        metric(PEACE_WILLINGNESS_NONZERO, "nonzero weariness inputs")
        group("peaceOffersWarWearinessLikeVp")
        metric(PEACE_OFFERS_EVALUATIONS, "offer evaluations")
        metric(PEACE_OFFERS_NONZERO, "nonzero weariness inputs")
        metric(PEACE_OFFERS_SCORE_CHANGED, "offer or acceptance scores changed")
        return out.toString()
    }
}
