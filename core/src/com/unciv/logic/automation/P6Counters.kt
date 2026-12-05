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

    const val AIR_INTERCEPT_ATTACKER = 29
    const val AIR_MUTUAL_ATTACKER = 30
    const val AIR_GARRISON = 31
    const val AIR_SWEEP_GROUND = 32
    const val AIR_SWEEP_ENTRY = 33
    const val AIR_SWEEP_ATTACKER = 34
    const val AIR_SWEEP_INTERCEPTOR = 35
    const val CAPTURE_EARLY_XP = 36
    const val CAPTURE_GARRISON = 37
    const val BLOCKADE_EVALUATIONS = 38
    const val BLOCKADE_POSITIVE = 39
    const val BLOCKADE_BONUS_SUM = 40
    const val CITY_DAMAGE_RECORDS = 41
    const val CITY_DAMAGE_DELTA = 42
    const val CITY_DAMAGE_EXCLUDED = 43
    const val NUKE_EXCLUDED = 44
    const val NUKE_HITS = 45
    const val NUKE_POPULATION_LOST = 46
    const val NUKE_RESULTING_HP = 47
    const val CONQUEST_ENTRIES = 48
    const val CONQUEST_INSPECTED = 49
    const val CONQUEST_REMOVED = 50
    const val CONQUEST_RETAINED = 51
    const val CONQUEST_EQUIVALENTS = 52
    const val CONQUEST_FREE_SNAPSHOTS = 53

    const val AIR_INTERCEPT_ENTRY = 54
    const val AIR_MUTUAL_ENTRY = 55
    const val AIR_GARRISON_ENTRY = 56
    const val AIR_SWEEP_GROUND_ENTRY = 57

    const val SWAP_EVALUATIONS = 58
    const val SWAP_CHANGED = 59
    const val GARRISON_EVALUATIONS = 60
    const val GARRISON_NONZERO = 61
    const val TACTICAL_BLOCKADE_EVALUATIONS = 62
    const val TACTICAL_BLOCKADE_CHANGED = 63
    const val HEAL_TURN_ENTRIES = 64
    const val HEAL_TURN_HP = 65
    const val HEAL_MOVED_ELIGIBLE = 66
    const val HEAL_PROJECTIONS = 67
    const val HEAL_FLAT_ADDITIONS = 68
    const val HEAL_FLAT_SUM = 69
    const val BARBARIAN_UPDATES = 70
    const val BARBARIAN_THRESHOLD_CHANGED = 71
    const val BARBARIAN_WITHHELD = 72
    const val HEAL_CHANGED_ELIGIBILITY = 73

    const val EMERGENCY_EVALUATIONS = 74
    const val EMERGENCY_WATER = 75
    const val EMERGENCY_NO_OWN_CITY = 76
    const val EMERGENCY_FALLING = 77
    const val EMERGENCY_SAFE = 78
    const val EMERGENCY_BUILDING_ATTEMPTS = 79
    const val EMERGENCY_RANGED_ATTEMPTS = 80
    const val EMERGENCY_DEFENSE_ATTEMPTS = 81

    const val UPGRADE_SUPPLY_EVALUATIONS = 82
    const val UPGRADE_SUPPLY_BLOCKED = 83
    const val UPGRADE_SUPPLY_USING = 84
    const val UPGRADE_SUPPLY_UNDER = 85

    private val counts = AtomicLongArray(86)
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
        fun metric(id: Int, name: String) { out.appendLine("  - $name: ${values[id]}") }
        fun group(name: String) { out.appendLine("- $name:") }
        out.appendLine("- ignoreZocPromotionMappingLikeVp: zero by construction in shipped BNW")
        group("airCasualtyEventsLikeVp")
        metric(AIR_INTERCEPT_ENTRY, "intercepted attack gate entries")
        metric(AIR_MUTUAL_ENTRY, "mutual combat gate entries")
        metric(AIR_GARRISON_ENTRY, "air strike garrison gate entries")
        metric(AIR_SWEEP_GROUND_ENTRY, "ground sweep gate entries")
        metric(AIR_INTERCEPT_ATTACKER, "intercepted attack attacker kills")
        metric(AIR_MUTUAL_ATTACKER, "mutual combat attacker kills")
        metric(AIR_GARRISON, "air strike garrison kills")
        metric(AIR_SWEEP_GROUND, "ground sweep attacker kills")
        metric(AIR_SWEEP_ENTRY, "air sweep combat entries")
        metric(AIR_SWEEP_ATTACKER, "air sweep attacker kills")
        metric(AIR_SWEEP_INTERCEPTOR, "air sweep interceptor kills")
        group("flatHealingLikeVp")
        metric(HEAL_TURN_ENTRIES, "actual turn-healing entries")
        metric(HEAL_TURN_HP, "actual HP granted sum")
        metric(HEAL_MOVED_ELIGIBLE, "moved units receiving healing")
        metric(HEAL_CHANGED_ELIGIBILITY, "moved flat-healing eligibility evaluations including projections")
        metric(HEAL_PROJECTIONS, "AI healing projections")
        metric(HEAL_FLAT_ADDITIONS, "nonzero flat-unique additions including projections")
        metric(HEAL_FLAT_SUM, "flat-unique addition sum including projections")
        group("keepConqueredBuildingsLikeVp")
        metric(CONQUEST_ENTRIES, "capture branch entries")
        metric(CONQUEST_INSPECTED, "buildings inspected")
        metric(CONQUEST_REMOVED, "buildings removed")
        metric(CONQUEST_RETAINED, "buildings retained")
        metric(CONQUEST_EQUIVALENTS, "equivalent substitutions")
        metric(CONQUEST_FREE_SNAPSHOTS, "free-building snapshot entries")
        group("captureOrderingLikeVp")
        metric(CAPTURE_EARLY_XP, "early XP calls")
        metric(CAPTURE_GARRISON, "captured garrison kill calls")
        group("emergencyPurchasesLikeVp")
        metric(EMERGENCY_EVALUATIONS, "zone evaluations")
        metric(EMERGENCY_WATER, "water returns")
        metric(EMERGENCY_NO_OWN_CITY, "absent or foreign city returns")
        metric(EMERGENCY_FALLING, "falling city returns")
        metric(EMERGENCY_SAFE, "friendly non-sieged returns")
        metric(EMERGENCY_BUILDING_ATTEMPTS, "building purchase attempts")
        metric(EMERGENCY_RANGED_ATTEMPTS, "ranged unit purchase attempts")
        metric(EMERGENCY_DEFENSE_ATTEMPTS, "defense unit purchase attempts")
        group("tacticalUpgradeSupplyLikeVp")
        metric(UPGRADE_SUPPLY_EVALUATIONS, "eligible tactical upgrade guard evaluations")
        metric(UPGRADE_SUPPLY_BLOCKED, "upgrades blocked at or above limit")
        metric(UPGRADE_SUPPLY_USING, "upgrades allowed for supply-using units at or above limit")
        metric(UPGRADE_SUPPLY_UNDER, "upgrades allowed below limit")
        group("tacticalSwapReadinessLikeVp")
        metric(SWAP_EVALUATIONS, "eligible swap search evaluations")
        metric(SWAP_CHANGED, "readiness decisions differing from legacy")
        group("tacticalGarrisonScoringLikeVp")
        metric(GARRISON_EVALUATIONS, "garrisoned-city attack evaluations")
        metric(GARRISON_NONZERO, "nonzero garrison damage contributions")
        group("tacticalBlockadeScoringLikeVp")
        metric(TACTICAL_BLOCKADE_EVALUATIONS, "city attack evaluations")
        metric(TACTICAL_BLOCKADE_CHANGED, "VP blockade beyond adjacency")
        group("cityBlockadeStrengthLikeVp")
        metric(BLOCKADE_EVALUATIONS, "blockaded attack modifier evaluations including projections")
        metric(BLOCKADE_POSITIVE, "positive bonuses")
        metric(BLOCKADE_BONUS_SUM, "bonus percentage points sum")
        group("cityDamageTrackingLikeVp")
        metric(CITY_DAMAGE_RECORDS, "combat damage records")
        metric(CITY_DAMAGE_DELTA, "capped minus raw combat damage sum")
        metric(CITY_DAMAGE_EXCLUDED, "direct city damage exclusions")
        metric(NUKE_EXCLUDED, "nuclear damage exclusions")
        group("nukePopulationLossLikeVp")
        metric(NUKE_HITS, "surviving city hits")
        metric(NUKE_POPULATION_LOST, "population lost sum")
        metric(NUKE_RESULTING_HP, "resulting city HP sum")
        out.appendLine("- unitSupplyOverviewLikeVp: UI-only, not observable in the headless sim")
        group("unitSupplyDeadPlayerLikeVp")
        metric(SUPPLY_DEAD, "defeated supply getter evaluations")
        group("barbarianTechLikeVp")
        metric(BARBARIAN_UPDATES, "technology updates")
        metric(BARBARIAN_THRESHOLD_CHANGED, "updates with different threshold")
        metric(BARBARIAN_WITHHELD, "unresearched technologies between thresholds")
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
