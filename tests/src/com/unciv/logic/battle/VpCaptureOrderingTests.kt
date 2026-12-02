package com.unciv.logic.battle

import com.unciv.logic.automation.diplomacy.WarDamageAi
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpCaptureOrderingTests {
    private fun scenario(enabled: Boolean, minor: Boolean = false, cityCombat: Boolean = false,
                         block: (TestGame, com.unciv.logic.civilization.Civilization,
                                 com.unciv.logic.civilization.Civilization, com.unciv.logic.city.City) -> Unit) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val c = game.ruleset.modOptions.constants
        val oldOrdering = c.captureOrderingLikeVp
        val oldCaps = c.combatXpCapsLikeVp
        val oldFirst = c.combatXpFirstAttackOnly
        val oldCity = c.cityCombatLikeVp
        val oldWeariness = c.warWearinessLikeVp
        val oldCap = c.maxXPfromCityStates
        try {
            c.captureOrderingLikeVp = enabled
            c.combatXpCapsLikeVp = true
            c.combatXpFirstAttackOnly = true
            c.cityCombatLikeVp = cityCombat
            c.warWearinessLikeVp = true
            c.maxXPfromCityStates = 30
            game.makeHexagonalMap(6)
            val a = game.addCiv(isPlayer = true)
            val b = if (minor) game.addCiv(cityStateType = "Cultured") else game.addCiv()
            a.diplomacyFunctions.makeCivilizationsMeet(b)
            a.getDiplomacyManager(b)!!.declareWar()
            game.gameInfo.currentPlayerCiv = game.addCiv()
            game.gameInfo.currentPlayer = game.gameInfo.currentPlayerCiv.civID
            val city = game.addCity(b, game.getTile(0, 0))
            game.addCity(b, game.getTile(0, 5))
            city.health = 1
            block(game, a, b, city)
        } finally {
            c.captureOrderingLikeVp = oldOrdering
            c.combatXpCapsLikeVp = oldCaps
            c.combatXpFirstAttackOnly = oldFirst
            c.cityCombatLikeVp = oldCity
            c.warWearinessLikeVp = oldWeariness
            c.maxXPfromCityStates = oldCap
        }
    }

    @Test
    fun `city state capture uses the old owner for capped XP`() {
        for (enabled in listOf(false, true)) for (xp in listOf(29, 30)) scenario(enabled, minor = true) { game, a, _, city ->
            val unit = game.addUnit("Warrior", a, game.getTile(1, 0))
            unit.promotions.XP = xp
            Battle.attack(MapUnitCombatant(unit), CityCombatant(city))
            assertEquals(a, city.civ)
            // OFF resolves against the new major owner and grants five uncapped XP.
            assertEquals(if (enabled) 30 else xp + 5, unit.promotions.XP)
            // City attacks count as in borders: the default 100% bonus doubles five XP.
            assertEquals(if (enabled) 0 else 10, a.greatPeople.greatGeneralPointsCounter["Great General"])
        }
    }

    @Test
    fun `major capture earns XP once and respects first attack rule`() {
        for (enabled in listOf(false, true)) for (prior in listOf(0, 1)) scenario(enabled) { game, a, _, city ->
            val unit = game.addUnit("Warrior", a, game.getTile(1, 0))
            unit.attacksThisTurn = prior
            Battle.attack(MapUnitCombatant(unit), CityCombatant(city))
            assertEquals(a, city.civ)
            assertEquals(if (prior == 0) 5 else 0, unit.promotions.XP)
        }
    }

    @Test
    fun `capture accounts for surviving military occupant exactly once`() {
        for (enabled in listOf(false, true)) for (cityCombat in listOf(false, true)) scenario(enabled, cityCombat = cityCombat) { game, a, b, city ->
            val attacker = game.addUnit("Warrior", a, game.getTile(1, 0))
            val guard = game.addUnit("Warrior", b, city.getCenterTile())
            val cityValue = WarDamageAi.cityWarValue(city)
            val unitValue = WarDamageAi.unitWarValue(guard.baseUnit, b)
            Battle.attack(MapUnitCombatant(attacker), CityCombatant(city))
            assertEquals(a, city.civ)
            assertTrue(guard.isDestroyed)
            assertEquals(cityValue + if (enabled) unitValue else 0, b.ai.diplomacy.memoryOf(a).warValueLost)
        }
    }

    @Test
    fun `modded ranged and air attacks use the original owner when a capital transfers`() {
        for (enabled in listOf(false, true)) for (air in listOf(false, true)) scenario(enabled, minor = true) { game, a, _, city ->
            city.health = 2
            val unique = "Destroys [All] cities instead of capturing"
            val attacker = if (air) {
                val base = game.createBaseUnit("Bomber", unique)
                base.strength = 45
                base.rangedStrength = 45
                base.range = 8
                game.addCity(a, game.getTile(2, 0))
                game.addUnit(base.name, a, game.getTile(2, 0))
            } else game.addDefaultRangedUnitWithUniques(a, game.getTile(2, 0), unique)
            attacker.promotions.XP = 29
            Battle.attack(MapUnitCombatant(attacker), CityCombatant(city))
            assertEquals(a, city.civ)
            assertEquals(if (enabled) 30 else if (air) 33 else 32, attacker.promotions.XP)
        }
    }

    @Test
    fun `capture heals for a surviving garrison kill only when enabled`() {
        for (enabled in listOf(false, true)) scenario(enabled) { game, a, b, city ->
            val base = game.createBaseUnit("Sword", "Heals [100] damage if it kills a unit",
                "Earn [100]% of killed [Military] unit's [Strength] as [Gold]")
            base.strength = 45
            val attacker = game.addUnit(base.name, a, game.getTile(1, 0))
            val guard = game.addUnit("Warrior", b, city.getCenterTile())
            val beforeGold = a.gold
            Battle.attack(MapUnitCombatant(attacker), CityCombatant(city))
            if (enabled) assertEquals(100, attacker.health) else assertTrue(attacker.health < 100)
            // At turn zero city plunder is zero; the unique pays the guard's strength.
            assertEquals(beforeGold + if (enabled) guard.baseUnit.strength else 0, a.gold)
        }
    }

    @Test
    fun `ranged attack on an already defeated city does not earn XP`() {
        for (enabled in listOf(false, true)) scenario(enabled) { game, a, b, city ->
            val attacker = game.addUnit("Archer", a, game.getTile(2, 0))
            Battle.attack(MapUnitCombatant(attacker), CityCombatant(city))
            assertEquals(b, city.civ)
            assertEquals(0, attacker.promotions.XP)
        }
    }

    @Test
    fun `capture ordering composes with conquest building and air switches`() {
        for (conquest in listOf(false, true)) for (buildings in listOf(false, true)) for (air in listOf(false, true))
            scenario(true, minor = true) { game, a, b, city ->
                val c = game.ruleset.modOptions.constants
                val oldConquest = c.conquestLikeVp
                val oldBuildings = c.keepConqueredBuildingsLikeVp
                val oldAir = c.airCasualtyEventsLikeVp
                try {
                    c.conquestLikeVp = conquest
                    c.keepConqueredBuildingsLikeVp = buildings
                    c.airCasualtyEventsLikeVp = air
                    val attacker = game.addUnit("Warrior", a, game.getTile(1, 0))
                    attacker.promotions.XP = 30
                    val guard = game.addUnit("Warrior", b, city.getCenterTile())
                    val cityValue = WarDamageAi.cityWarValue(city)
                    val unitValue = WarDamageAi.unitWarValue(guard.baseUnit, b)
                    Battle.attack(MapUnitCombatant(attacker), CityCombatant(city))
                    assertEquals(a, city.civ)
                    assertEquals(30, attacker.promotions.XP)
                    assertEquals(cityValue + unitValue, b.ai.diplomacy.memoryOf(a).warValueLost)
                } finally {
                    c.conquestLikeVp = oldConquest
                    c.keepConqueredBuildingsLikeVp = oldBuildings
                    c.airCasualtyEventsLikeVp = oldAir
                }
            }
    }

    @Test
    fun `civilian and air occupants do not receive garrison kill credit`() {
        for (enabled in listOf(false, true)) for (air in listOf(false, true)) scenario(enabled) { game, a, b, city ->
            val attacker = game.addUnit("Warrior", a, game.getTile(1, 0))
            val occupant = game.addUnit(if (air) "Fighter" else "Worker", b, city.getCenterTile())
            val cityValue = WarDamageAi.cityWarValue(city)
            Battle.attack(MapUnitCombatant(attacker), CityCombatant(city))
            assertEquals(a, city.civ)
            assertEquals(cityValue, b.ai.diplomacy.memoryOf(a).warValueLost)
            if (air) assertTrue(occupant.isDestroyed)
        }
    }

    @Test
    fun `noncapture attacks retain city ownership and XP`() {
        for (enabled in listOf(false, true)) scenario(enabled) { game, a, b, city ->
            city.health = CityCombatant(city).getMaxHealth()
            val attacker = game.addUnit("Warrior", a, game.getTile(1, 0))
            Battle.attack(MapUnitCombatant(attacker), CityCombatant(city))
            assertEquals(b, city.civ)
            assertEquals(5, attacker.promotions.XP)
        }
    }

    @Test
    fun `share killed garrison is not credited again on capture`() {
        for (enabled in listOf(false, true)) scenario(enabled, cityCombat = true) { game, a, b, city ->
            val attacker = game.addUnit("Warrior", a, game.getTile(1, 0))
            val guard = game.addUnit("Warrior", b, city.getCenterTile())
            guard.health = 1
            val cityValue = WarDamageAi.cityWarValue(city)
            Battle.attack(MapUnitCombatant(attacker), CityCombatant(city))
            assertTrue(guard.isDestroyed)
            assertEquals(cityValue, b.ai.diplomacy.memoryOf(a).warValueLost)
        }
    }
}
