package com.unciv.logic.civilization

import com.unciv.logic.automation.P6Counters
import com.unciv.logic.automation.unit.tactical.*
import com.unciv.logic.automation.civilization.AutomationCache
import com.unciv.logic.map.mapunit.UnitTurnManager
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.logic.battle.CityCombatant
import com.unciv.logic.battle.Battle
import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.AirInterception
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.logic.battle.Nuke
import com.unciv.logic.city.managers.CityConquestFunctions
import com.unciv.models.ruleset.unique.TemporaryUnique
import com.unciv.logic.automation.diplomacy.ApproachPart6Ai
import com.unciv.logic.automation.diplomacy.PeaceAi
import com.unciv.logic.automation.diplomacy.WarDamageAi
import com.unciv.logic.automation.strategy.WarState
import com.unciv.logic.map.HexCoord
import com.unciv.models.ModConstants
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.ai.MajorCivApproach
import com.unciv.models.stats.Stat
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class P6CountersTests {
    private lateinit var game: TestGame
    private lateinit var civ: Civilization
    private lateinit var enemy: Civilization

    @Before fun setup() {
        P6Counters.enabled = false
        P6Counters.reset()
        game = TestGame()
        game.makeHexagonalMap(8)
        civ = game.addCiv(isPlayer = true)
        enemy = game.addCiv()
        game.addCity(civ, game.getTile(HexCoord.Zero), initialPopulation = 30)
        game.addCity(enemy, game.getTile(HexCoord(6, 0)), initialPopulation = 30)
        civ.diplomacyFunctions.makeCivilizationsMeet(enemy)
        civ.getDiplomacyManager(enemy)!!.declareWar()
        civ.ai.diplomacy.cachedWarValue = 650
        civ.ai.diplomacy.memoryOf(enemy).warWeariness = 260
        game.ruleset.modOptions.constants.apply {
            warWearinessLikeVp = true
            unitSupplyLikeVp = true
            unitSupplyWarWearinessLikeVp = true
            needsWarWearinessLikeVp = true
            unitCostWarWearinessLikeVp = true
            purchase = ModConstants.PurchaseConstants(goldPerProduction = 4.0, exponent = 0.88, visibleDivisor = 1)
        }
    }

    @After fun cleanup() { P6Counters.enabled = false; P6Counters.reset() }

    @Test fun `disabled calls and lifecycle`() {
        P6Counters.hit(P6Counters.SUPPLY_DEAD)
        P6Counters.add(P6Counters.SUPPLY_SLOTS_REMOVED, 5)
        assertTrue(P6Counters.snapshot().all { it == 0L })
        P6Counters.enabled = true
        P6Counters.hit(P6Counters.SUPPLY_DEAD)
        P6Counters.add(P6Counters.SUPPLY_SLOTS_REMOVED, -5)
        assertEquals(1L, P6Counters.snapshot()[P6Counters.SUPPLY_DEAD])
        assertEquals(-5L, P6Counters.snapshot()[P6Counters.SUPPLY_SLOTS_REMOVED])
        P6Counters.reset()
        assertTrue(P6Counters.snapshot().all { it == 0L })
    }

    @Test fun `supply needs and quote observations leave results unchanged`() {
        val sword = game.createBaseUnit("Sword").apply { cost = 100; strength = 8; movement = 2 }
        val city = civ.cities.first()
        val supply = civ.stats.getUnitSupplyBreakdown(false)
        val needs = civ.stats.needs.warWeariness()
        val price = sword.getStatBuyCost(city, Stat.Gold)
        P6Counters.reset()
        P6Counters.enabled = true
        val observedSupply = civ.stats.getUnitSupplyBreakdown(false)
        assertEquals(supply, observedSupply)
        assertEquals(needs, civ.stats.needs.warWeariness())
        assertEquals(price, sword.getStatBuyCost(city, Stat.Gold))
        val counts = P6Counters.snapshot()
        assertEquals(1L, counts[P6Counters.SUPPLY_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.SUPPLY_NONZERO])
        assertEquals(1L, counts[P6Counters.SUPPLY_LOWER])
        assertEquals((supply.beforeWarWeariness - supply.total).toLong(), counts[P6Counters.SUPPLY_SLOTS_REMOVED])
        assertEquals(1L, counts[P6Counters.NEEDS_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.NEEDS_NONZERO])
        assertEquals(needs.toLong(), counts[P6Counters.NEEDS_UNHAPPINESS])
        assertEquals(1L, counts[P6Counters.UNIT_COST_QUOTES])
        assertEquals(1L, counts[P6Counters.UNIT_COST_NONZERO])
        assertEquals(1L, counts[P6Counters.UNIT_COST_PRICE_CHANGED])
    }

    @Test fun `zero weariness is evaluated without a nonzero result`() {
        civ.ai.diplomacy.memoryOf(enemy).warWeariness = 0
        P6Counters.enabled = true
        assertEquals(0, civ.stats.needs.warWeariness())
        val counts = P6Counters.snapshot()
        assertEquals(1L, counts[P6Counters.NEEDS_EVALUATIONS])
        assertEquals(0L, counts[P6Counters.NEEDS_NONZERO])
    }

    @Test fun `off switches have no entries`() {
        val constants = game.ruleset.modOptions.constants
        constants.warWearinessLikeVp = false
        constants.unitSupplyWarWearinessLikeVp = false
        constants.needsWarWearinessLikeVp = false
        constants.unitCostWarWearinessLikeVp = false
        P6Counters.enabled = true
        civ.stats.getUnitSupplyBreakdown(false)
        assertEquals(0, civ.stats.needs.warWeariness())
        assertEquals(0, WarDamageAi.unitCostIncreasePercent(civ))
        assertTrue(P6Counters.snapshot().all { it == 0L })
    }

    @Test fun `war updates and approach effects count observed values`() {
        val constants = game.ruleset.modOptions.constants
        constants.cityNeedsLikeVp = false
        constants.warStateWarWearinessLikeVp = true
        constants.approachWarWearinessLikeVp = true
        constants.approachWeightsWarWearinessLikeVp = true
        civ.stats.happiness = -100
        civ.ai.diplomacy.memoryOf(enemy).warWeariness = 650
        P6Counters.enabled = true
        assertEquals(-80, WarDamageAi.warStateScore(civ, enemy, -40))
        assertTrue(WarDamageAi.isWarWearinessPenalty(civ, enemy))
        val weights = IntArray(MajorCivApproach.entries.size)
        ApproachPart6Ai.addWarWearinessWeights(civ, enemy, weights)
        val sum = weights.sumOf { it.toLong() }
        assertTrue(weights.any { it != 0 })
        WarDamageAi.applyWarDamage(civ, enemy, 100, noRating = true, noCommonFoe = true)
        val counts = P6Counters.snapshot()
        assertEquals(1L, counts[P6Counters.WAR_STATE_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.WAR_STATE_CHANGED])
        assertEquals(1L, counts[P6Counters.APPROACH_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.APPROACH_PENALTIES])
        assertEquals(1L, counts[P6Counters.WEIGHTS_CALLS])
        assertEquals(1L, counts[P6Counters.WEIGHTS_NONZERO])
        assertEquals(sum, counts[P6Counters.WEIGHTS_DELTA_SUM])
        assertEquals(1L, counts[P6Counters.WAR_DAMAGE_UPDATES])
        assertEquals(2L, counts[P6Counters.WAR_CHANGES])
        assertEquals(150L, counts[P6Counters.WAR_CHANGE_SUM])
        assertTrue(counts[P6Counters.WAR_READS] > 0)
        assertTrue(counts[P6Counters.WAR_TEAM_READS] > 0)
        WarDamageAi.doTurn(civ)
        assertEquals(1L, P6Counters.snapshot()[P6Counters.WAR_TURN_UPDATES])
    }

    @Test fun `peace evaluations count input and score effects`() {
        val constants = game.ruleset.modOptions.constants
        constants.cityNeedsLikeVp = false
        constants.peaceWillingnessWarWearinessLikeVp = true
        constants.peaceOffersWarWearinessLikeVp = true
        enemy.stats.happiness = -1
        enemy.ai.diplomacy.cachedWarValue = 650
        enemy.ai.diplomacy.memoryOf(civ).warWeariness = 650
        enemy.ai.diplomacy.memoryOf(civ).warProgress = -100
        enemy.ai.warStates.warStates[civ.civID] = WarState.Calm
        enemy.ai.warStates.turnsAtWar[civ.civID] = 30
        civ.ai.diplomacy.memoryOf(enemy).warValueLost = 100
        P6Counters.enabled = true
        PeaceAi.update(enemy, listOf(civ), game.ruleset.ai)
        val counts = P6Counters.snapshot()
        assertEquals(1L, counts[P6Counters.PEACE_WILLINGNESS_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.PEACE_WILLINGNESS_NONZERO])
        assertEquals(1L, counts[P6Counters.PEACE_OFFERS_EVALUATIONS])
        assertEquals(1L, counts[P6Counters.PEACE_OFFERS_NONZERO])
        assertEquals(1L, counts[P6Counters.PEACE_OFFERS_SCORE_CHANGED])
    }

    @Test fun `defeated supply queries count only the enabled path`() {
        val constants = game.ruleset.modOptions.constants
        civ.hasEverOwnedOriginalCapital = true
        civ.cities = listOf()
        constants.unitSupplyDeadPlayerLikeVp = true
        P6Counters.enabled = true
        assertEquals(0, civ.stats.getUnitSupplyBreakdown(false).total)
        assertEquals(1L, P6Counters.snapshot()[P6Counters.SUPPLY_DEAD])
        constants.unitSupplyDeadPlayerLikeVp = false
        civ.stats.getUnitSupplyBreakdown(false)
        assertEquals(1L, P6Counters.snapshot()[P6Counters.SUPPLY_DEAD])
    }

    @Test fun `city damage exclusion is observational and switch gated`() {
        val constants = game.ruleset.modOptions.constants
        val original = constants.cityDamageTrackingLikeVp
        val city = civ.cities.first()
        val combatant = CityCombatant(city)
        val health = city.health
        try {
            constants.cityDamageTrackingLikeVp = true
            P6Counters.enabled = false
            combatant.takeDamage(7)
            val uncountedHealth = city.health
            assertEquals(0L, P6Counters.snapshot()[P6Counters.CITY_DAMAGE_EXCLUDED])
            city.health = health
            P6Counters.enabled = true
            combatant.takeDamage(7)
            assertEquals(uncountedHealth, city.health)
            assertEquals(1L, P6Counters.snapshot()[P6Counters.CITY_DAMAGE_EXCLUDED])
            constants.cityDamageTrackingLikeVp = false
            combatant.takeDamage(7)
            assertEquals(1L, P6Counters.snapshot()[P6Counters.CITY_DAMAGE_EXCLUDED])
        } finally {
            constants.cityDamageTrackingLikeVp = original
        }
    }

    @Test fun `blockade modifier observations include projections`() {
        val constants = game.ruleset.modOptions.constants
        val oldCombat = constants.cityCombatLikeVp
        val oldBlockade = constants.cityBlockadeStrengthLikeVp
        val oldEspionage = constants.espionageLikeVp
        val oldBonus = constants.cityCombat.blockadedCityAttackModifier
        try {
            constants.cityCombatLikeVp = true
            constants.cityBlockadeStrengthLikeVp = true
            constants.espionageLikeVp = true
            constants.cityCombat.blockadedCityAttackModifier = 20
            val city = enemy.cities.first()
            city.missionEffects.add(TemporaryUnique().apply { unique = "City is sapped"; turnsLeft = 3 })
            val attacker = MapUnitCombatant(game.addDefaultRangedUnitWithUniques(civ, game.getTile(5, 0)))
            val defender = CityCombatant(city)
            fun modifier() = BattleDamage.getAttackModifiers(attacker, defender, attacker.getTile(), quickAndDirty = true)["Blockaded city"]
            P6Counters.enabled = false
            assertEquals(20, modifier())
            assertEquals(0L, P6Counters.snapshot()[P6Counters.BLOCKADE_EVALUATIONS])
            P6Counters.enabled = true
            assertEquals(20, modifier())
            val counts = P6Counters.snapshot()
            assertEquals(1L, counts[P6Counters.BLOCKADE_EVALUATIONS])
            assertEquals(1L, counts[P6Counters.BLOCKADE_POSITIVE])
            assertEquals(20L, counts[P6Counters.BLOCKADE_BONUS_SUM])
            constants.cityBlockadeStrengthLikeVp = false
            assertEquals(0, modifier())
            assertEquals(1L, P6Counters.snapshot()[P6Counters.BLOCKADE_EVALUATIONS])
        } finally {
            constants.cityCombatLikeVp = oldCombat
            constants.cityBlockadeStrengthLikeVp = oldBlockade
            constants.espionageLikeVp = oldEspionage
            constants.cityCombat.blockadedCityAttackModifier = oldBonus
        }
    }

    @Test fun `air casualty sites are counted independently`() {
        val c = game.ruleset.modOptions.constants
        val oldCasualty = c.airCasualtyEventsLikeVp
        val oldInterception = c.airInterceptionLikeVp
        val oldDefense = c.airDefenseLikeVp
        val oldCityCombat = c.cityCombatLikeVp
        val ids = intArrayOf(P6Counters.AIR_INTERCEPT_ATTACKER, P6Counters.AIR_MUTUAL_ATTACKER,
            P6Counters.AIR_GARRISON, P6Counters.AIR_SWEEP_GROUND, P6Counters.AIR_SWEEP_ATTACKER,
            P6Counters.AIR_SWEEP_INTERCEPTOR)
        try {
            c.airCasualtyEventsLikeVp = true
            c.airInterceptionLikeVp = true
            c.airDefenseLikeVp = true
            c.cityCombatLikeVp = true
            val baseline = mutableMapOf<Pair<Int, Boolean>, List<Int>>()
            for (site in ids) for (switched in listOf(false, true)) for (counted in listOf(false, true)) {
                val g = TestGame()
                g.ruleset.modOptions.constants.apply {
                    airCasualtyEventsLikeVp = switched
                    airInterceptionLikeVp = true
                    airDefenseLikeVp = true
                    cityCombatLikeVp = true
                }
                g.makeHexagonalMap(8)
                val a = g.addCiv()
                val b = g.addCiv()
                g.addCity(a, g.getTile(0, 0))
                val targetCity = g.addCity(b, g.getTile(3, 0))
                a.diplomacyFunctions.makeCivilizationsMeet(b)
                a.getDiplomacyManager(b)!!.declareWar()
                val bomberBase = g.createBaseUnit("Bomber")
                bomberBase.strength = 45
                bomberBase.rangedStrength = 45
                bomberBase.range = 8
                bomberBase.movement = 2
                val bomber = g.addUnit(bomberBase.name, a, g.getTile(0, 0))
                if (site in intArrayOf(P6Counters.AIR_INTERCEPT_ATTACKER, P6Counters.AIR_MUTUAL_ATTACKER,
                        P6Counters.AIR_SWEEP_GROUND, P6Counters.AIR_SWEEP_ATTACKER)) bomber.health = 1
                if (site == P6Counters.AIR_INTERCEPT_ATTACKER || site == P6Counters.AIR_SWEEP_ATTACKER ||
                    site == P6Counters.AIR_SWEEP_INTERCEPTOR) {
                    val fighter = g.createBaseUnit("Fighter", "[100]% chance to intercept air attacks")
                    fighter.strength = 100
                    fighter.rangedStrength = 100
                    fighter.interceptRange = 8
                    val unit = g.addUnit(fighter.name, b, g.getTile(3, 0))
                    if (site == P6Counters.AIR_SWEEP_INTERCEPTOR) unit.health = 1
                } else if (site == P6Counters.AIR_SWEEP_GROUND || site == P6Counters.AIR_MUTUAL_ATTACKER) {
                    val guard = if (site == P6Counters.AIR_SWEEP_GROUND)
                        g.createBaseUnit("Sword", "[100]% chance to intercept air attacks")
                    else g.createBaseUnit("Sword", "[50] air defense")
                    guard.strength = 45
                    guard.interceptRange = 8
                    val unit = g.addUnit(guard.name, b, g.getTile(2, 0))
                    if (site == P6Counters.AIR_MUTUAL_ATTACKER) unit.health = 1
                } else if (site == P6Counters.AIR_GARRISON) {
                    g.addUnit("Warrior", b, targetCity.getCenterTile()).health = 1
                }
                P6Counters.reset()
                P6Counters.enabled = counted
                when (site) {
                    P6Counters.AIR_SWEEP_GROUND, P6Counters.AIR_SWEEP_ATTACKER, P6Counters.AIR_SWEEP_INTERCEPTOR ->
                        AirInterception.airSweep(MapUnitCombatant(bomber), g.getTile(2, 0))
                    P6Counters.AIR_MUTUAL_ATTACKER -> Battle.attack(MapUnitCombatant(bomber), MapUnitCombatant(g.getTile(2, 0).militaryUnit!!))
                    else -> Battle.attack(MapUnitCombatant(bomber), CityCombatant(targetCity))
                }
                val counts = P6Counters.snapshot()
                val outcome = listOf(bomber.health, bomber.promotions.XP, targetCity.health,
                    b.units.getCivUnits().count(), a.ai.diplomacy.memoryOf(b).warValueLost, b.ai.diplomacy.memoryOf(a).warValueLost)
                val key = site to switched
                if (!counted) baseline[key] = outcome else assertEquals("air site $site switch=$switched", baseline[key], outcome)
                for (id in ids) assertEquals("air site $site recorded as $id", if (counted && switched && id == site) 1L else 0L, counts[id])
                if (!switched || !counted) for (id in intArrayOf(P6Counters.AIR_INTERCEPT_ENTRY, P6Counters.AIR_MUTUAL_ENTRY,
                        P6Counters.AIR_GARRISON_ENTRY, P6Counters.AIR_SWEEP_GROUND_ENTRY, P6Counters.AIR_SWEEP_ENTRY))
                    assertEquals("disabled air entry $id", 0L, counts[id])
            }
        } finally {
            c.airCasualtyEventsLikeVp = oldCasualty
            c.airInterceptionLikeVp = oldInterception
            c.airDefenseLikeVp = oldDefense
            c.cityCombatLikeVp = oldCityCombat
        }
    }

    @Test fun `mutual air casualty counts the switch gated attacker kill`() {
        val constants = game.ruleset.modOptions.constants
        val oldAir = constants.airCasualtyEventsLikeVp
        val oldDefense = constants.airDefenseLikeVp
        try {
            constants.airCasualtyEventsLikeVp = true
            constants.airDefenseLikeVp = true
            val bomberBase = game.createBaseUnit("Bomber")
            bomberBase.strength = 45
            bomberBase.rangedStrength = 45
            bomberBase.range = 8
            val bomber = game.addUnit(bomberBase.name, civ, civ.cities.first().getCenterTile())
            bomber.health = 1
            val targetBase = game.createBaseUnit("Sword", "[50] air defense")
            targetBase.strength = 45
            val target = game.addUnit(targetBase.name, enemy, game.getTile(5, 0))
            target.health = 1
            P6Counters.enabled = true
            Battle.attack(MapUnitCombatant(bomber), MapUnitCombatant(target))
            assertEquals(1L, P6Counters.snapshot()[P6Counters.AIR_MUTUAL_ENTRY])
            assertEquals(1L, P6Counters.snapshot()[P6Counters.AIR_MUTUAL_ATTACKER])
        } finally {
            constants.airCasualtyEventsLikeVp = oldAir
            constants.airDefenseLikeVp = oldDefense
        }
    }

    @Test fun `capture counts early experience and garrison kill once`() {
        val constants = game.ruleset.modOptions.constants
        val old = constants.captureOrderingLikeVp
        val oldCombat = constants.cityCombatLikeVp
        try {
            constants.captureOrderingLikeVp = true
            constants.cityCombatLikeVp = false
            game.gameInfo.currentPlayerCiv = enemy
            game.gameInfo.currentPlayer = enemy.civID
            game.addCity(enemy, game.getTile(0, 6))
            val city = enemy.cities.first()
            city.health = 1
            game.addUnit("Warrior", enemy, city.getCenterTile())
            val unit = game.addUnit("Warrior", civ, game.getTile(5, 0))
            P6Counters.enabled = true
            Battle.attack(MapUnitCombatant(unit), CityCombatant(city))
            val counts = P6Counters.snapshot()
            assertEquals(1L, counts[P6Counters.CAPTURE_EARLY_XP])
            assertEquals(1L, counts[P6Counters.CAPTURE_GARRISON])
            assertEquals(civ, city.civ)
        } finally {
            constants.captureOrderingLikeVp = old
            constants.cityCombatLikeVp = oldCombat
        }
    }

    @Test fun `city combat damage records capped delta once`() {
        val constants = game.ruleset.modOptions.constants
        val old = constants.cityDamageTrackingLikeVp
        try {
            constants.cityDamageTrackingLikeVp = true
            val city = enemy.cities.first()
            city.health = 2
            val unit = game.addDefaultRangedUnitWithUniques(civ, game.getTile(5, 0))
            val attacker = MapUnitCombatant(unit)
            val defender = CityCombatant(city)
            val raw = BattleDamage.calculateDamageToDefender(attacker, defender)
            P6Counters.enabled = true
            Battle.attack(attacker, defender)
            val counts = P6Counters.snapshot()
            assertEquals(1L, counts[P6Counters.CITY_DAMAGE_RECORDS])
            assertEquals(1L - raw, counts[P6Counters.CITY_DAMAGE_DELTA])
            assertEquals(1, city.damageTakenThisTurn)
        } finally {
            constants.cityDamageTrackingLikeVp = old
        }
    }

    @Test fun `conquest counts inspected retained and removed buildings`() {
        val constants = game.ruleset.modOptions.constants
        val old = constants.keepConqueredBuildingsLikeVp
        val oldNeeds = constants.cityNeedsLikeVp
        try {
            constants.keepConqueredBuildingsLikeVp = true
            constants.cityNeedsLikeVp = false
            game.gameInfo.currentPlayerCiv = civ
            game.gameInfo.currentPlayer = civ.civID
            game.addCity(enemy, game.getTile(0, 6))
            val city = enemy.cities.first()
            val protected = game.createBuilding("Never destroyed when the city is captured")
            val doomed = game.createBuilding("Destroyed when the city is captured")
            val keptEquivalent = game.createBuilding().apply { replaces = protected.name }
            val removedEquivalent = game.createBuilding().apply { replaces = doomed.name }
            civ.cache.uniqueBuildings.add(keptEquivalent)
            civ.cache.uniqueBuildings.add(removedEquivalent)
            city.cityConstructions.addBuilding(protected.name)
            city.cityConstructions.addBuilding(doomed.name)
            P6Counters.enabled = true
            CityConquestFunctions(city).puppetCity(civ)
            val counts = P6Counters.snapshot()
            assertEquals(1L, counts[P6Counters.CONQUEST_ENTRIES])
            assertEquals(counts[P6Counters.CONQUEST_INSPECTED], counts[P6Counters.CONQUEST_REMOVED] + counts[P6Counters.CONQUEST_RETAINED])
            assertTrue(counts[P6Counters.CONQUEST_REMOVED] >= 1)
            assertTrue(counts[P6Counters.CONQUEST_RETAINED] >= 1)
            assertEquals(1L, counts[P6Counters.CONQUEST_EQUIVALENTS])
            assertTrue(city.cityConstructions.getBuiltBuildings().any { it.name == keptEquivalent.name })
            assertTrue(city.cityConstructions.getBuiltBuildings().none { it.name == removedEquivalent.name })
        } finally {
            constants.keepConqueredBuildingsLikeVp = old
            constants.cityNeedsLikeVp = oldNeeds
        }
    }

    @Test fun `nuclear surviving city counters do not change outcome`() {
        val constants = game.ruleset.modOptions.constants
        val oldPopulation = constants.nukePopulationLossLikeVp
        val oldTracking = constants.cityDamageTrackingLikeVp
        try {
            constants.nukePopulationLossLikeVp = true
            constants.cityDamageTrackingLikeVp = true
            val city = enemy.cities.first()
            val bomb = game.addUnit("Atomic Bomb", civ, civ.cities.first().getCenterTile())
            P6Counters.enabled = true
            val before = city.population.population
            Nuke.NUKE(MapUnitCombatant(bomb), city.getCenterTile())
            val counts = P6Counters.snapshot()
            assertEquals(1L, counts[P6Counters.NUKE_HITS])
            assertEquals((before - city.population.population).toLong(), counts[P6Counters.NUKE_POPULATION_LOST])
            assertEquals(city.health.toLong(), counts[P6Counters.NUKE_RESULTING_HP])
            assertEquals(1L, counts[P6Counters.NUKE_EXCLUDED])
            assertTrue(city.population.population > 0)
        } finally {
            constants.nukePopulationLossLikeVp = oldPopulation
            constants.cityDamageTrackingLikeVp = oldTracking
        }
    }

    @Test fun `combat and conquest outcomes do not depend on telemetry`() {
        val allIds = intArrayOf(P6Counters.NUKE_HITS, P6Counters.CONQUEST_ENTRIES, P6Counters.CAPTURE_EARLY_XP,
            P6Counters.CITY_DAMAGE_RECORDS, P6Counters.BLOCKADE_EVALUATIONS)
        val groups = arrayOf(
            intArrayOf(P6Counters.NUKE_HITS, P6Counters.NUKE_POPULATION_LOST, P6Counters.NUKE_RESULTING_HP),
            intArrayOf(P6Counters.CONQUEST_ENTRIES, P6Counters.CONQUEST_INSPECTED, P6Counters.CONQUEST_REMOVED,
                P6Counters.CONQUEST_RETAINED, P6Counters.CONQUEST_EQUIVALENTS, P6Counters.CONQUEST_FREE_SNAPSHOTS),
            intArrayOf(P6Counters.CAPTURE_EARLY_XP, P6Counters.CAPTURE_GARRISON),
            intArrayOf(P6Counters.CITY_DAMAGE_RECORDS, P6Counters.CITY_DAMAGE_DELTA, P6Counters.CITY_DAMAGE_EXCLUDED, P6Counters.NUKE_EXCLUDED),
            intArrayOf(P6Counters.BLOCKADE_EVALUATIONS, P6Counters.BLOCKADE_POSITIVE, P6Counters.BLOCKADE_BONUS_SUM))
        fun run(kind: Int, switched: Boolean, counted: Boolean): Pair<List<Any>, LongArray> {
            val g = TestGame()
            g.makeHexagonalMap(8)
            val c = g.ruleset.modOptions.constants
            c.nukePopulationLossLikeVp = kind == 0 && switched
            c.keepConqueredBuildingsLikeVp = kind == 1 && switched
            c.captureOrderingLikeVp = kind == 2 && switched
            c.cityDamageTrackingLikeVp = kind == 3 && switched
            c.cityBlockadeStrengthLikeVp = kind == 4 && switched
            c.cityCombatLikeVp = kind == 4
            c.espionageLikeVp = kind == 4
            c.cityNeedsLikeVp = false
            val a = g.addCiv()
            val b = g.addCiv()
            val home = g.addCity(a, g.getTile(0, 0))
            val city = g.addCity(b, g.getTile(3, 0), initialPopulation = 10)
            g.addCity(b, g.getTile(0, 6))
            a.diplomacyFunctions.makeCivilizationsMeet(b)
            a.getDiplomacyManager(b)!!.declareWar()
            g.gameInfo.currentPlayerCiv = b
            g.gameInfo.currentPlayer = b.civID
            val result: List<Any>
            when (kind) {
                0 -> {
                    val shelter = g.createBuilding("Population loss from nuclear attacks [-50]% [in this city]")
                    city.cityConstructions.addBuilding(shelter.name)
                    val bomb = g.addUnit("Atomic Bomb", a, home.getCenterTile())
                    P6Counters.reset(); P6Counters.enabled = counted
                    Nuke.NUKE(MapUnitCombatant(bomb), city.getCenterTile())
                    result = listOf(city.population.population, city.health, city.damageTakenThisTurn)
                }
                1 -> {
                    val kept = g.createBuilding("Never destroyed when the city is captured")
                    val removed = g.createBuilding("Destroyed when the city is captured")
                    city.cityConstructions.addBuilding(kept.name)
                    city.cityConstructions.addBuilding(removed.name)
                    P6Counters.reset(); P6Counters.enabled = counted
                    CityConquestFunctions(city).puppetCity(a)
                    result = listOf(city.cityConstructions.containsBuildingOrEquivalent(kept.name),
                        city.cityConstructions.containsBuildingOrEquivalent(removed.name), city.population.population, city.health)
                }
                2 -> {
                    city.health = 1
                    g.addUnit("Warrior", b, city.getCenterTile())
                    val unit = g.addUnit("Warrior", a, g.getTile(2, 0))
                    P6Counters.reset(); P6Counters.enabled = counted
                    Battle.attack(MapUnitCombatant(unit), CityCombatant(city))
                    result = listOf(unit.promotions.XP, unit.health, city.health, city.civ == a)
                }
                3 -> {
                    city.health = 2
                    val unit = g.addDefaultRangedUnitWithUniques(a, g.getTile(2, 0))
                    P6Counters.reset(); P6Counters.enabled = counted
                    Battle.attack(MapUnitCombatant(unit), CityCombatant(city))
                    result = listOf(city.health, city.damageTakenThisTurn, unit.health)
                }
                else -> {
                    city.missionEffects.add(TemporaryUnique().apply { unique = "City is sapped"; turnsLeft = 3 })
                    val unit = MapUnitCombatant(g.addDefaultRangedUnitWithUniques(a, g.getTile(2, 0)))
                    P6Counters.reset(); P6Counters.enabled = counted
                    result = listOf(BattleDamage.getAttackModifiers(unit, CityCombatant(city), unit.getTile())["Blockaded city"])
                }
            }
            return result to P6Counters.snapshot()
        }
        val c = game.ruleset.modOptions.constants
        val old = listOf(c.nukePopulationLossLikeVp, c.keepConqueredBuildingsLikeVp, c.captureOrderingLikeVp,
            c.cityDamageTrackingLikeVp, c.cityBlockadeStrengthLikeVp, c.cityCombatLikeVp, c.espionageLikeVp, c.cityNeedsLikeVp)
        try {
            for (kind in allIds.indices) for (switched in listOf(false, true)) {
                val uncounted = run(kind, switched, false)
                val counted = run(kind, switched, true)
                assertEquals("kind=$kind switch=$switched", uncounted.first, counted.first)
                assertTrue(uncounted.second.all { it == 0L })
                if (!switched) for (id in groups[kind]) assertEquals("kind=$kind counter=$id", 0L, counted.second[id])
                assertEquals("kind=$kind switch=$switched", if (switched) 1L else 0L, counted.second[allIds[kind]])
            }
        } finally {
            c.nukePopulationLossLikeVp = old[0]
            c.keepConqueredBuildingsLikeVp = old[1]
            c.captureOrderingLikeVp = old[2]
            c.cityDamageTrackingLikeVp = old[3]
            c.cityBlockadeStrengthLikeVp = old[4]
            c.cityCombatLikeVp = old[5]
            c.espionageLikeVp = old[6]
            c.cityNeedsLikeVp = old[7]
        }
    }

    @Test fun `healing observations distinguish turns from projections`() {
        val constants = game.ruleset.modOptions.constants
        val old = constants.flatHealingLikeVp
        val name = "Counter flat healing"
        try {
            val unit = game.addUnit("Warrior", civ, game.getTile(1, 0))
            game.ruleset.unitPromotions[name] = Promotion().apply {
                this.name = name
                unitTypes = listOf(unit.type.name)
                uniques = arrayListOf("[10] HP healed per turn from VP promotion")
            }
            unit.promotions.addPromotion(name, isFree = true)
            for (switched in listOf(false, true)) {
                constants.flatHealingLikeVp = switched
                fun projection(enabled: Boolean): Pair<Int, LongArray> {
                    P6Counters.enabled = enabled
                    P6Counters.reset()
                    return TacticalSafety.actualHealRate(unit) to P6Counters.snapshot()
                }
                val plain = projection(false)
                val observed = projection(true)
                assertEquals(plain.first, observed.first)
                assertTrue(plain.second.all { it == 0L })
                assertEquals(if (switched) 1L else 0L, observed.second[P6Counters.HEAL_PROJECTIONS])
                assertEquals(0L, observed.second[P6Counters.HEAL_TURN_ENTRIES])
                assertEquals(if (switched) 1L else 0L, observed.second[P6Counters.HEAL_FLAT_ADDITIONS])
                assertEquals(if (switched) 10L else 0L, observed.second[P6Counters.HEAL_FLAT_SUM])
                fun turn(enabled: Boolean): Pair<Int, LongArray> {
                    unit.health = 50
                    P6Counters.enabled = enabled
                    P6Counters.reset()
                    UnitTurnManager(unit).endTurn()
                    return unit.health to P6Counters.snapshot()
                }
                val plainTurn = turn(false)
                val countedTurn = turn(true)
                assertEquals(plainTurn.first, countedTurn.first)
                assertTrue(plainTurn.second.all { it == 0L })
                assertEquals(if (switched) 1L else 0L, countedTurn.second[P6Counters.HEAL_TURN_ENTRIES])
                assertEquals(if (switched) (countedTurn.first - 50).toLong() else 0L, countedTurn.second[P6Counters.HEAL_TURN_HP])
                assertEquals(0L, countedTurn.second[P6Counters.HEAL_PROJECTIONS])
            }
            constants.flatHealingLikeVp = true
            unit.attacksThisTurn = 1
            unit.health = 50
            P6Counters.enabled = false
            UnitTurnManager(unit).endTurn()
            val plainMovedHp = unit.health
            unit.health = 50
            P6Counters.enabled = true
            P6Counters.reset()
            UnitTurnManager(unit).endTurn()
            assertEquals(plainMovedHp, unit.health)
            val movedCounts = P6Counters.snapshot()
            assertEquals(1L, movedCounts[P6Counters.HEAL_TURN_ENTRIES])
            assertEquals(1L, movedCounts[P6Counters.HEAL_MOVED_ELIGIBLE])
            assertEquals(1L, movedCounts[P6Counters.HEAL_CHANGED_ELIGIBILITY])
            assertEquals(10L, movedCounts[P6Counters.HEAL_TURN_HP])
        } finally {
            P6Counters.enabled = false
            constants.flatHealingLikeVp = old
            game.ruleset.unitPromotions.remove(name)
        }
    }

    @Test fun `barbarian observations preserve grants and distinguish thresholds`() {
        fun run(switched: Boolean, enabled: Boolean, living: Int): Pair<Boolean, LongArray> {
            val fixture = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
            fixture.makeHexagonalMap(4)
            fixture.addBarbarianCiv().setTransients()
            fixture.gameInfo.barbarians.setTransients(fixture.gameInfo)
            val constants = fixture.ruleset.modOptions.constants
            val old = constants.barbarianTechLikeVp
            try {
                constants.barbarianTechLikeVp = switched
                repeat(living) { index ->
                    val major = fixture.addCiv()
                    fixture.addUnit("Warrior", major, fixture.tileMap.values.elementAt(index))
                    if (index < 3) major.tech.addTechnology("Pottery", showNotification = false)
                }
                P6Counters.enabled = enabled
                P6Counters.reset()
                fixture.gameInfo.barbarians.updateBarbarianTech()
                return fixture.gameInfo.getBarbarianCivilization().tech.isResearched("Pottery") to P6Counters.snapshot()
            } finally {
                P6Counters.enabled = false
                constants.barbarianTechLikeVp = old
            }
        }
        for (living in listOf(4, 5)) for (switched in listOf(false, true)) {
            val plain = run(switched, false, living)
            val counted = run(switched, true, living)
            assertEquals(plain.first, counted.first)
            assertTrue(plain.second.all { it == 0L })
            assertEquals(if (switched) 1L else 0L, counted.second[P6Counters.BARBARIAN_UPDATES])
            assertEquals(if (switched && living == 5) 1L else 0L, counted.second[P6Counters.BARBARIAN_THRESHOLD_CHANGED])
            assertEquals(if (switched && living == 5) 1L else 0L, counted.second[P6Counters.BARBARIAN_WITHHELD])
        }
    }

    @Test fun `swap counter observes changed readiness without changing search`() {
        val fixture = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        fixture.makeHexagonalMap(8)
        val us = fixture.addCiv("Provides [100] [Horses]")
        val them = fixture.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        for (tile in fixture.tileMap.values) tile.setExplored(us, true)
        val a = fixture.getTile(0, 0)
        val b = fixture.getTile(0, 1)
        for (tile in (a.neighbors + b.neighbors).toSet()) {
            if (tile == a || tile == b) continue
            tile.baseTerrain = "Mountain"
            tile.setTransients()
        }
        val first = fixture.addUnit("Camel Archer", us, a)
        val second = fixture.addUnit("Camel Archer", us, b)
        val units = listOf(first, second)
        us.viewableTiles = fixture.tileMap.values.toSet()
        us.ai.invalidateTurnCaches()
        val map = us.ai.tactical.map
        val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), units, TacticalTargets.find(us, map))
        val world = SimWorld(ctx, a, units, AggressionLevel.Braveheart, false, false, 0f)
        val scoring = SimScoring(world)
        val pos = SimPosition.root(world)
        pos.startUnits(scoring)
        val cls = Class.forName("com.unciv.logic.automation.unit.tactical.TacticalSimSearch\$Search")
        val constructor = cls.getDeclaredConstructor(SimWorld::class.java, SimScoring::class.java).apply { isAccessible = true }
        val search = constructor.newInstance(world, scoring)
        val method = cls.getDeclaredMethod("makeNextAssignments", SimPosition::class.java, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, java.util.PriorityQueue::class.java, MutableList::class.java)
        method.isAccessible = true
        fun run(enabled: Boolean): Pair<List<List<AssignmentType>>, LongArray> {
            P6Counters.enabled = enabled
            P6Counters.reset()
            pos.children.clear()
            val open = java.util.PriorityQueue<SimPosition>(compareBy { it.id })
            method.invoke(search, pos, 100, 100, false, open, arrayListOf<SimPosition>())
            return pos.children.map { it.assignments.map { assignment -> assignment.type } } to P6Counters.snapshot()
        }
        val c = fixture.ruleset.modOptions.constants
        val old = c.tacticalSwapReadinessLikeVp
        try {
            for (switched in listOf(false, true)) {
                c.tacticalSwapReadinessLikeVp = switched
                pos.last[0] = AssignmentType.RangeAttack
                pos.last[1] = AssignmentType.RangeAttack
                val plain = run(false)
                val counted = run(true)
                assertEquals(plain.first, counted.first)
                assertTrue(plain.second.all { it == 0L })
                if (switched) {
                    assertTrue(counted.second[P6Counters.SWAP_EVALUATIONS] > 0)
                    assertTrue(counted.second[P6Counters.SWAP_CHANGED] > 0)
                } else assertEquals(0L, counted.second[P6Counters.SWAP_EVALUATIONS])
                assertEquals(0L, counted.second[P6Counters.GARRISON_EVALUATIONS])
                assertEquals(0L, counted.second[P6Counters.TACTICAL_BLOCKADE_EVALUATIONS])
            }
        } finally { P6Counters.enabled = false; c.tacticalSwapReadinessLikeVp = old }
    }

    private fun assignmentSnapshot(a: SimAssignment): List<Any> = listOf(
        a.type, a.unit, a.from, a.to, a.remainingMoves, a.moveType, a.oldPlotScore,
        a.unitDamage.toMap(), a.cityIndex, a.cityDamage, a.garrisonDamage, a.selfDamage,
        a.plotScore, a.bonusScore, a.damageDelta, a.totalScore, a.isAcceptable,
    )

    /** The search does not expose its aggregate plan score; equal selected assignments and per-assignment scores are the proxy. */
    @Test fun `selected swap plans and assignment scores are independent of counters`() {
        val fixture = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        fixture.makeHexagonalMap(8)
        val us = fixture.addCiv("Provides [100] [Horses]")
        val them = fixture.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        for (tile in fixture.tileMap.values) tile.setExplored(us, true)
        val a = fixture.getTile(0, 0)
        val b = fixture.getTile(0, 1)
        val enemyTile = fixture.getTile(0, -1)
        for (tile in (a.neighbors + b.neighbors).toSet()) {
            if (tile == a || tile == b || tile == enemyTile) continue
            tile.baseTerrain = "Mountain"
            tile.setTransients()
        }
        fixture.addCity(us, a)
        val first = fixture.addUnit("Camel Archer", us, a)
        val second = fixture.addUnit("Great War Infantry", us, b)
        fixture.addUnit("Warrior", them, enemyTile)
        val units = listOf(first, second)
        us.viewableTiles = fixture.tileMap.values.toSet()
        us.ai.invalidateTurnCaches()
        val map = us.ai.tactical.map
        val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), units, TacticalTargets.find(us, map))
        val c = fixture.ruleset.modOptions.constants
        val old = c.tacticalSwapReadinessLikeVp
        try {
            val plans = ArrayList<List<List<Any>>>()
            for (switched in listOf(false, true)) {
                c.tacticalSwapReadinessLikeVp = switched
                fun chosen(enabled: Boolean): Pair<List<List<Any>>, LongArray> {
                    P6Counters.enabled = enabled
                    P6Counters.reset()
                    val selected = TacticalSimSearch.findBestUnitAssignments(ctx, units, a, AggressionLevel.Braveheart,
                        targetDistanceRelevant = false)
                    return selected.assignments.map(::assignmentSnapshot) to P6Counters.snapshot()
                }
                val plain = chosen(false)
                val counted = chosen(true)
                assertTrue("search must choose a nonempty plan", plain.first.isNotEmpty())
                assertEquals("switch=$switched selected plan and each score", plain.first, counted.first)
                assertTrue(plain.second.all { it == 0L })
                if (switched) assertTrue(counted.second[P6Counters.SWAP_EVALUATIONS] > 0)
                else assertEquals(0L, counted.second[P6Counters.SWAP_EVALUATIONS])
                plans.add(plain.first)
            }
            assertTrue("fixture must expose distinct achievable chosen plans", plans[0] != plans[1])
            assertTrue("VP plan must actually contain a swap", plans[1].any { it[0] == AssignmentType.MoveSwap })
        } finally { P6Counters.enabled = false; c.tacticalSwapReadinessLikeVp = old }
    }

    @Test fun `city scoring counters isolate garrison and blockade`() {
        val fixture = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        fixture.makeHexagonalMap(6)
        val us = fixture.addCiv()
        val them = fixture.addCiv()
        us.diplomacyFunctions.makeCivilizationsMeet(them)
        us.getDiplomacyManager(them)!!.declareWar()
        val c = fixture.ruleset.modOptions.constants
        val oldCity = c.cityCombatLikeVp
        val oldGarrison = c.tacticalGarrisonScoringLikeVp
        val oldBlockade = c.tacticalBlockadeScoringLikeVp
        val oldEspionage = c.espionageLikeVp
        try {
            c.cityCombatLikeVp = true
            c.espionageLikeVp = true
            val city = fixture.addCity(them, fixture.getTile(0, 0))
            fixture.addUnit("Warrior", them, city.getCenterTile())
            val attacker = fixture.addUnit("Archer", us, fixture.getTile(0, 1))
            city.missionEffects.add(TemporaryUnique().apply { unique = "City is sapped"; turnsLeft = 3 })
            us.viewableTiles = fixture.tileMap.values.toSet()
            us.ai.invalidateTurnCaches()
            val map = us.ai.tactical.map
            val ctx = TacticalContext(us, map, us.ai.plotDanger, AutomationCache(), listOf(attacker), TacticalTargets.find(us, map))
            val world = SimWorld(ctx, city.getCenterTile(), listOf(attacker), AggressionLevel.Medium, false, false, 0f)
            val scoring = SimScoring(world)
            val pos = SimPosition.root(world)
            pos.startUnits(scoring)
            val from = world.plotOf(attacker.getTile())
            val target = world.plotOf(city.getCenterTile())
            world.cachedAttack(0, from, -1, pos.enemyCityAt(target), 0, 0, 0) { intArrayOf(23, 0, 17) }
            fun attack(enabled: Boolean): Pair<List<Any>, LongArray> {
                P6Counters.enabled = enabled
                P6Counters.reset()
                val result = SimAssignment(AssignmentType.RangeAttack, 0, from, target, 0f, MoveStrategy.FirstLine, 0)
                scoring.scoreAttackDamage(pos, pos.stats(0), from, target, result, pos.damage)
                return assignmentSnapshot(result) to P6Counters.snapshot()
            }
            for (kind in 0..1) for (switched in listOf(false, true)) {
                c.tacticalGarrisonScoringLikeVp = kind == 0 && switched
                c.tacticalBlockadeScoringLikeVp = kind == 1 && switched
                val plain = attack(false)
                val observed = attack(true)
                assertEquals(plain.first, observed.first)
                assertTrue(plain.second.all { it == 0L })
                assertEquals(if (kind == 0 && switched) 1L else 0L, observed.second[P6Counters.GARRISON_EVALUATIONS])
                assertEquals(if (kind == 0 && switched) 1L else 0L, observed.second[P6Counters.GARRISON_NONZERO])
                assertEquals(if (kind == 1 && switched) 1L else 0L, observed.second[P6Counters.TACTICAL_BLOCKADE_EVALUATIONS])
                assertEquals(if (kind == 1 && switched) 1L else 0L, observed.second[P6Counters.TACTICAL_BLOCKADE_CHANGED])
                assertEquals(0L, observed.second[P6Counters.SWAP_EVALUATIONS])
            }
        } finally {
            P6Counters.enabled = false
            c.cityCombatLikeVp = oldCity
            c.tacticalGarrisonScoringLikeVp = oldGarrison
            c.tacticalBlockadeScoringLikeVp = oldBlockade
            c.espionageLikeVp = oldEspionage
        }
    }

    @Test fun `emergency purchase gates count actual decisions`() {
        val constants = game.ruleset.modOptions.constants
        val oldSwitch = constants.emergencyPurchasesLikeVp
        val oldInvestments = constants.buildingInvestments
        val city = civ.cities.first()
        val map = civ.ai.tactical.map
        fun zone(water: Boolean = false, ownerCity: com.unciv.logic.city.City? = city) =
            DominanceZone(0, TacticalTerritory.Friendly, civ, 0, water, ownerCity).apply { dominance = TacticalDominance.Even }
        fun evaluate(z: DominanceZone): LongArray {
            P6Counters.reset()
            EmergencyPurchases.plot(civ, z, map) { error("VP path must not request legacy targets") }
            return P6Counters.snapshot()
        }
        try {
            constants.emergencyPurchasesLikeVp = true
            constants.buildingInvestments = false
            P6Counters.enabled = true
            assertEquals(1L, evaluate(zone(water = true))[P6Counters.EMERGENCY_WATER])
            assertEquals(1L, evaluate(zone(ownerCity = null))[P6Counters.EMERGENCY_NO_OWN_CITY])
            assertEquals(1L, evaluate(zone(ownerCity = enemy.cities.first()))[P6Counters.EMERGENCY_NO_OWN_CITY])
            city.damageTakenLastTurn = city.health + 1
            assertEquals(1L, evaluate(zone())[P6Counters.EMERGENCY_FALLING]) // capital has no exception
            city.damageTakenLastTurn = 0
            val friendly = zone().apply { dominance = TacticalDominance.Friendly }
            assertEquals(1L, evaluate(friendly)[P6Counters.EMERGENCY_SAFE])
            val attempts = evaluate(zone())
            assertEquals(1L, attempts[P6Counters.EMERGENCY_BUILDING_ATTEMPTS])
            assertEquals(1L, attempts[P6Counters.EMERGENCY_RANGED_ATTEMPTS])
            assertEquals(0L, attempts[P6Counters.EMERGENCY_DEFENSE_ATTEMPTS])
            constants.buildingInvestments = true
            assertEquals(0L, evaluate(zone())[P6Counters.EMERGENCY_BUILDING_ATTEMPTS])
            game.addUnit("Warrior", civ, city.getCenterTile())
            val garrisoned = evaluate(zone())
            assertEquals(0L, garrisoned[P6Counters.EMERGENCY_RANGED_ATTEMPTS])
            assertEquals(1L, garrisoned[P6Counters.EMERGENCY_DEFENSE_ATTEMPTS])
            val otherCity = game.addCity(civ, game.getTile(HexCoord(-6, 0)))
            otherCity.damageTakenLastTurn = otherCity.health + 1
            assertEquals(1L, evaluate(zone(ownerCity = otherCity))[P6Counters.EMERGENCY_FALLING])
            city.turnAcquired = -10
            val blockaded = city.getCenterTile().neighbors.first { it.getOwner() == civ }
            game.addUnit("Warrior", enemy, blockaded)
            city.damageTakenLastTurn = 10
            assertTrue(com.unciv.logic.automation.strategy.CityDangerAi.isUnderSiege(city))
            val siege = evaluate(friendly)
            assertEquals(1L, siege[P6Counters.EMERGENCY_DEFENSE_ATTEMPTS])
            constants.emergencyPurchasesLikeVp = false
            P6Counters.reset()
            EmergencyPurchases.plot(civ, friendly, map) { emptySet() }
            assertEquals(0L, P6Counters.snapshot()[P6Counters.EMERGENCY_EVALUATIONS])
        } finally {
            city.damageTakenLastTurn = 0
            constants.emergencyPurchasesLikeVp = oldSwitch
            constants.buildingInvestments = oldInvestments
            P6Counters.enabled = false
        }
    }

    @Test fun `emergency purchase buys walls and ranged unit without investment`() {
        val fixture = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        fixture.makeHexagonalMap(8)
        val buyer = fixture.addCiv()
        val city = fixture.addCity(buyer, fixture.getTile(HexCoord.Zero))
        city.turnAcquired = -10
        city.cityConstructions.addBuilding("Barracks")
        buyer.tech.addTechnology("Construction")
        buyer.tech.addTechnology("Military Strategy")
        buyer.addGold(5000)
        val bomber = fixture.createBaseUnit("Bomber").apply {
            cost = 20
            strength = 20
            rangedStrength = 20
            range = 4
            movement = 2
        }
        val constants = fixture.ruleset.modOptions.constants
        val oldSwitch = constants.emergencyPurchasesLikeVp
        val oldInvestments = constants.buildingInvestments
        try {
            constants.emergencyPurchasesLikeVp = true
            constants.buildingInvestments = false
            val zone = DominanceZone(0, TacticalTerritory.Friendly, buyer, 0, false, city)
            zone.dominance = TacticalDominance.Enemy
            val result = EmergencyPurchases.plot(buyer, zone, buyer.ai.tactical.map) { error("legacy targets") }!!
            assertTrue(city.cityConstructions.containsBuildingOrEquivalent("Walls"))
            assertTrue(result.units.any { it.name == "Archer" || it.name == "Composite Bowman" })
            assertTrue(buyer.units.getCivUnits().none { it.baseUnit.isAirUnit() })
            assertEquals(bomber.name, com.unciv.logic.automation.strategy.ProductionAi.recommendUnit(city,
                com.unciv.logic.automation.strategy.UnitAiType.ATTACK_AIR)?.name)
            city.purchaseCooldowns.gold = 0 // The ranged purchase set the ordinary military cooldown.
            val cost = bomber.getStatBuyCost(city, Stat.Gold)!!
            assertTrue("air purchase must be permitted", city.cityConstructions.isConstructionPurchaseAllowed(bomber, Stat.Gold, cost))
            val air = com.unciv.logic.automation.civilization.UseGoldAutomation.buyEmergencyUnit(buyer,
                com.unciv.logic.automation.strategy.UnitAiType.ATTACK_AIR, city)
            assertEquals(bomber.name, air?.name) // Air was actually affordable and eligible; the VP subset did not try it.
        } finally {
            constants.emergencyPurchasesLikeVp = oldSwitch
            constants.buildingInvestments = oldInvestments
        }
    }

    @Test fun `tactical supply guard uses current unit and strict supply boundary`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(5)
        val civ = game.addCiv(isPlayer = true)
        game.addCity(civ, game.getTile(HexCoord.Zero))
        val constants = game.ruleset.modOptions.constants
        val difficulty = civ.getDifficulty()
        val oldBase = difficulty.unitSupplyBase
        val oldCity = difficulty.unitSupplyPerCity
        val oldPopulation = constants.unitSupplyPerPopulation
        val oldSupply = constants.unitSupplyLikeVp
        val oldGuard = constants.tacticalUpgradeSupplyLikeVp
        val oldWeariness = constants.unitSupplyWarWearinessLikeVp
        try {
            constants.unitSupplyWarWearinessLikeVp = false
            // One city's empire divisor reduces 11 to 10 in the BNW fixture.
            difficulty.unitSupplyBase = 11
            difficulty.unitSupplyPerCity = 0
            constants.unitSupplyPerPopulation = 0.0
            constants.unitSupplyLikeVp = true
            constants.tacticalUpgradeSupplyLikeVp = true
            val target = game.createBaseUnit("Sword").apply { strength = 10; movement = 2; cost = 100 }
            val using = game.createBaseUnit("Sword").apply { strength = 8; movement = 2; cost = 40; upgradesTo = target.name }
            val free = game.createBaseUnit("Sword", "Does not use unit supply").apply {
                strength = 8; movement = 2; cost = 40; upgradesTo = target.name
            }
            val tile = civ.cities.first().getCenterTile()
            civ.addGold(10000)
            val fillers = (0 until 11).map { game.addUnit(using.name, civ, null) }
            P6Counters.enabled = true
            for (used in 9..11) {
                for (noSupply in listOf(false, true)) {
                    val needed = used - if (noSupply) 0 else 1
                    for ((index, filler) in fillers.withIndex()) {
                        if (index < needed && filler !in civ.units.getCivUnits().toList()) civ.units.addUnit(filler)
                        if (index >= needed && filler in civ.units.getCivUnits().toList()) civ.units.removeUnit(filler)
                    }
                    val unit = game.addUnit(if (noSupply) free.name else using.name, civ, tile)
                    assertEquals(10, civ.stats.getUnitSupply())
                    assertEquals(used, civ.units.getNumUnitsToSupply())
                    val gold = civ.gold
                    val cost = unit.upgrade.getCostOfUpgrade(target)
                    val result = com.unciv.logic.automation.civilization.UseGoldAutomation.upgradeNow(unit)
                    val allowed = used < 10 || !noSupply
                    if (allowed) {
                        assertTrue(unit.isDestroyed)
                        assertEquals(target.name, result?.name)
                        assertEquals(gold - cost, civ.gold)
                        result!!.destroy()
                    } else {
                        assertTrue(result == null)
                        assertEquals(unit, tile.militaryUnit)
                        assertEquals(gold, civ.gold)
                        unit.destroy()
                    }
                }
            }
            val counts = P6Counters.snapshot()
            assertEquals(6L, counts[P6Counters.UPGRADE_SUPPLY_EVALUATIONS])
            assertEquals(2L, counts[P6Counters.UPGRADE_SUPPLY_BLOCKED])
            assertEquals(2L, counts[P6Counters.UPGRADE_SUPPLY_USING])
            assertEquals(2L, counts[P6Counters.UPGRADE_SUPPLY_UNDER])

            // At 11/10 the legacy, free and homeland paths must still upgrade a no-supply unit.
            constants.tacticalUpgradeSupplyLikeVp = false
            var unit = game.addUnit(free.name, civ, tile)
            var result = com.unciv.logic.automation.civilization.UseGoldAutomation.upgradeNow(unit)
            assertEquals(target.name, result?.name)
            result!!.destroy()
            constants.tacticalUpgradeSupplyLikeVp = true
            unit = game.addUnit(free.name, civ, tile)
            val gold = civ.gold
            result = com.unciv.logic.automation.civilization.UseGoldAutomation.upgradeNow(unit, free = true)
            assertEquals(target.name, result?.name)
            assertEquals(gold, civ.gold)
            result!!.destroy()
            unit = game.addUnit(free.name, civ, tile)
            assertEquals(1, com.unciv.logic.automation.civilization.UseGoldAutomation.plotUpgradeMoves(civ, sequenceOf(unit)).upgraded)
            assertEquals(target.name, tile.militaryUnit?.name)
            tile.militaryUnit!!.destroy()
            unit = game.addUnit(using.name, civ, tile)
            unit.currentMovement = 0f
            assertTrue(com.unciv.logic.automation.civilization.UseGoldAutomation.upgradeNow(unit) == null)
            assertEquals(unit, tile.militaryUnit)
            unit.currentMovement = 2f
            target.requiredResource = "Iron"
            assertTrue(com.unciv.logic.automation.civilization.UseGoldAutomation.upgradeNow(unit) == null)
            assertEquals(unit, tile.militaryUnit)
            target.requiredResource = null
            unit.destroy()
            val outside = game.getTile(HexCoord(0, 4))
            unit = game.addUnit(using.name, civ, outside)
            assertTrue(com.unciv.logic.automation.civilization.UseGoldAutomation.upgradeNow(unit) == null)
            assertEquals(unit, outside.militaryUnit)
        } finally {
            difficulty.unitSupplyBase = oldBase
            difficulty.unitSupplyPerCity = oldCity
            constants.unitSupplyPerPopulation = oldPopulation
            constants.unitSupplyLikeVp = oldSupply
            constants.tacticalUpgradeSupplyLikeVp = oldGuard
            constants.unitSupplyWarWearinessLikeVp = oldWeariness
        }
    }

    @Test fun `garrison tactical upgrade marks the replacement processed`() {
        val fixture = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        fixture.makeHexagonalMap(16)
        val owner = fixture.addCiv()
        val opponent = fixture.addCiv()
        owner.diplomacyFunctions.makeCivilizationsMeet(opponent)
        owner.getDiplomacyManager(opponent)!!.declareWar()
        val city = fixture.addCity(owner, fixture.getTile(HexCoord(0, -10)))
        fixture.addCity(opponent, fixture.getTile(HexCoord.Zero))
        fixture.addUnit("Warrior", opponent, fixture.getTile(HexCoord(0, -9)))
        for (tile in fixture.tileMap.values) tile.setExplored(owner, true)
        owner.viewableTiles = fixture.tileMap.values.toSet()
        val target = fixture.createBaseUnit("Sword").apply { strength = 10; movement = 2; cost = 100 }
        val source = fixture.createBaseUnit("Sword").apply { strength = 8; movement = 2; cost = 40; upgradesTo = target.name }
        val unit = fixture.addUnit(source.name, owner, city.getCenterTile())
        owner.addGold(10000)
        val constants = fixture.ruleset.modOptions.constants
        val old = constants.tacticalUpgradeSupplyLikeVp
        try {
            constants.tacticalUpgradeSupplyLikeVp = true
            owner.ai.invalidateTurnCaches()
            val map = owner.ai.tactical.map
            val ctx = TacticalContext(owner, map, owner.ai.plotDanger, AutomationCache(), listOf(unit), TacticalTargets.find(owner, map))
            unit.health = 99
            GarrisonMoves.plotGarrisonMoves(ctx, 2)
            assertEquals(unit, city.getCenterTile().militaryUnit)
            assertTrue(unit in ctx.cache.processedUnits)
            unit.health = unit.getMaxHealth()
            unit.currentMovement = unit.getMaxMovement().toFloat()
            ctx.cache.processedUnits.clear()
            GarrisonMoves.plotGarrisonMoves(ctx, 2)
            val replacement = city.getCenterTile().militaryUnit!!
            assertEquals(target.name, replacement.name)
            assertTrue(unit.isDestroyed)
            assertTrue(replacement in ctx.cache.processedUnits)
        } finally {
            constants.tacticalUpgradeSupplyLikeVp = old
        }
    }

    @Test fun `barbarian camp defense still upgrades for free and processes replacement`() {
        val fixture = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        fixture.makeHexagonalMap(5)
        val barbarians = fixture.addBarbarianCiv()
        barbarians.ai.setTransients(barbarians)
        fixture.gameInfo.barbarians.gameInfo = fixture.gameInfo
        val camp = fixture.getTile(HexCoord.Zero)
        camp.setImprovementBasic(com.unciv.Constants.barbarianEncampment)
        val target = fixture.createBaseUnit("Sword").apply { strength = 10; movement = 2; cost = 100 }
        val source = fixture.createBaseUnit("Sword", "Does not use unit supply").apply {
            strength = 8; movement = 2; cost = 40; upgradesTo = target.name
        }
        val unit = fixture.addUnit(source.name, barbarians, camp)
        barbarians.viewableTiles = fixture.tileMap.values.toSet()
        val constants = fixture.ruleset.modOptions.constants
        val old = constants.tacticalUpgradeSupplyLikeVp
        try {
            constants.tacticalUpgradeSupplyLikeVp = true
            val cache = AutomationCache()
            val ctx = TacticalContext(barbarians, null, barbarians.ai.plotDanger, cache, listOf(unit), TacticalTargets.find(barbarians, null))
            val gold = barbarians.gold
            BarbarianMoves.plotCampDefenseMoves(ctx)
            val replacement = camp.militaryUnit!!
            assertEquals(target.name, replacement.name)
            assertTrue(unit.isDestroyed)
            assertEquals(gold, barbarians.gold)
            assertTrue(replacement in cache.processedUnits)
        } finally {
            constants.tacticalUpgradeSupplyLikeVp = old
        }
    }

    @Test fun `report has fixed names and order`() {
        val report = P6Counters.report()
        assertTrue(report.startsWith("## P6 switch counters\n"))
        assertTrue(report.indexOf("unitSupplyDeadPlayerLikeVp") < report.indexOf("warWearinessLikeVp"))
        assertTrue(report.indexOf("warWearinessLikeVp") < report.indexOf("peaceOffersWarWearinessLikeVp"))
        assertTrue(report.contains("not observable in the headless sim"))
        assertTrue(!report.contains("not instrumented yet"))
        for (name in listOf("flatHealingLikeVp", "tacticalSwapReadinessLikeVp", "tacticalGarrisonScoringLikeVp",
                "tacticalBlockadeScoringLikeVp", "barbarianTechLikeVp", "emergencyPurchasesLikeVp", "tacticalUpgradeSupplyLikeVp"))
            assertTrue(report.contains("- $name:\n"))
        assertTrue(report.contains("supply-cap slots removed sum: 0"))
        val groups = listOf("airCasualtyEventsLikeVp", "keepConqueredBuildingsLikeVp", "captureOrderingLikeVp",
            "cityBlockadeStrengthLikeVp", "cityDamageTrackingLikeVp", "nukePopulationLossLikeVp")
        assertTrue(groups.zipWithNext().all { (a, b) -> report.indexOf("- $a:") < report.indexOf("- $b:") })
        for (group in groups) assertTrue(report.contains("- $group:\n"))
        for (label in listOf("intercepted attack gate entries", "air sweep interceptor kills", "equivalent substitutions",
                "early XP calls", "bonus percentage points sum", "capped minus raw combat damage sum", "population lost sum"))
            assertTrue(report.contains("  - $label: 0"))
    }
}
