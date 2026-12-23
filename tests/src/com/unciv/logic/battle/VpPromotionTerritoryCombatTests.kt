package com.unciv.logic.battle

import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.automation.unit.PromotionProjectionCoverage
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class VpPromotionTerritoryCombatTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(5) }
    private val constants = game.ruleset.modOptions.constants
    private val old = constants.promotionTerritoryCombatLikeVp
    private val ours = game.addCiv(isPlayer = true)
    private val theirs = game.addCiv(isPlayer = true)
    private val city = game.addCity(ours, game.getTile(-2, 0))

    init {
        ours.diplomacyFunctions.makeCivilizationsMeet(theirs)
        ours.getDiplomacyManager(theirs)!!.declareWar()
    }

    @After fun restore() { constants.promotionTerritoryCombatLikeVp = old }

    private fun unit(civ: Civilization, x: Int, y: Int, ranged: Boolean = false): MapUnit {
        val base = game.createBaseUnit(if (ranged) "Archery" else "Sword")
        base.strength = 10
        base.rangedStrength = if (ranged) 10 else 0
        base.range = 2
        return game.addUnit(base.name, civ, game.getTile(x, y))
    }
    private fun grant(unit: MapUnit, text: String) {
        unit.promotions.addPromotion(game.createUnitPromotion(text).name, isFree = true)
    }
    private fun attack(a: MapUnit, d: MapUnit) =
        BattleDamage.getAttackingStrength(MapUnitCombatant(a), MapUnitCombatant(d), a.getTile(), ignoreFlanking = true)

    @Test fun `ranged generic friendly and foreign bonuses use the shooter plot`() {
        val archer = unit(ours, 0, 0, true)
        val target = unit(theirs, 2, 0)
        city.expansion.takeOwnership(archer.getTile())
        grant(archer, "[+20]% Strength <when fighting in [Friendly Land] tiles>")
        grant(archer, "[+30]% Strength <when fighting in [Foreign Land] tiles>")
        constants.promotionTerritoryCombatLikeVp = false
        assertEquals(13f, attack(archer, target), 0.001f)
        constants.promotionTerritoryCombatLikeVp = true
        // Source friendly, target unowned: friendly +20%, not foreign +30%.
        assertEquals(12f, attack(archer, target), 0.001f)
    }

    @Test fun `melee generic territory follows battle plot but friendly attack only follows origin`() {
        val attacker = unit(ours, 0, 0)
        val target = unit(theirs, 1, 0)
        city.expansion.takeOwnership(attacker.getTile())
        grant(attacker, "[+20]% Strength <when fighting in [Friendly Land] tiles>")
        grant(attacker, "[+30]% Strength <when fighting in [Foreign Land] tiles>")
        grant(attacker, "[+40]% Strength <when fighting in [Friendly Land] tiles> <when attacking>")
        constants.promotionTerritoryCombatLikeVp = false
        assertEquals(13f, attack(attacker, target), 0.001f)
        constants.promotionTerritoryCombatLikeVp = true
        // Battle plot is outside: +30; origin is friendly: attack-only +40.
        assertEquals(17f, attack(attacker, target), 0.001f)
    }

    @Test fun `defense uses defender battle plot`() {
        val defender = unit(ours, 0, 0)
        val attacker = unit(theirs, 1, 0)
        city.expansion.takeOwnership(defender.getTile())
        grant(defender, "[+20]% Strength <when fighting in [Friendly Land] tiles>")
        constants.promotionTerritoryCombatLikeVp = true
        assertEquals(12f, BattleDamage.getDefendingStrength(MapUnitCombatant(attacker), MapUnitCombatant(defender),
            attacker.getTile(), ignoreFlanking = true), 0.001f)
    }

    @Test fun `territory switch preserves unrelated countable strength effects`() {
        game.addCity(ours, game.getTile(-3, 2))
        val base = game.createBaseUnit("Sword", "[+10]% Strength <for every [Cities]>")
        base.strength = 10
        val attacker = game.addUnit(base.name, ours, game.getTile(0, 0))
        val target = unit(theirs, 1, 0)
        constants.promotionTerritoryCombatLikeVp = false
        assertEquals(12f, attack(attacker, target), 0.001f)
        constants.promotionTerritoryCombatLikeVp = true
        assertEquals(12f, attack(attacker, target), 0.001f)
    }

    @Test fun `innate ranged territory ability uses the shooter plot`() {
        val base = game.createBaseUnit("Archery", "[+30]% Strength <when fighting in [Foreign Land] tiles>")
        base.strength = 10
        base.rangedStrength = 10
        base.range = 2
        val attacker = game.addUnit(base.name, ours, game.getTile(0, 0))
        val target = unit(theirs, 2, 0)
        city.expansion.takeOwnership(attacker.getTile())
        // The live rules read the friendly shooting plot, not the unowned target plot.
        assertEquals(10f, attack(attacker, target), 0.001f)
        constants.promotionTerritoryCombatLikeVp = false
        assertEquals(13f, attack(attacker, target), 0.001f)
        constants.promotionTerritoryCombatLikeVp = true
        assertEquals(10f, attack(attacker, target), 0.001f)
    }

    @Test fun `territory projection preserves distinct field shapes`() {
        val subject = unit(ours, 0, 0)
        val generic = game.createUnitPromotion("[+20]% Strength <when fighting in [Friendly Land] tiles>")
        val attack = game.createUnitPromotion("[+40]% Strength <when fighting in [Friendly Land] tiles> <when attacking>")
        val foreign = game.createUnitPromotion("[+30]% Strength <when fighting in [Foreign Land] tiles>")
        val restricted = game.createUnitPromotion("[+30]% Strength <when fighting in [Foreign Land] tiles> <when defending>")
        fun read(field: String, promotion: com.unciv.models.ruleset.unit.Promotion) =
            PromotionProjectionCoverage.projectors.getValue(field).candidate(subject, promotion)
        constants.promotionTerritoryCombatLikeVp = false
        assertTrue(read("friendlyLandsModifier", generic) is PromotionProjection.Unprojectable)
        constants.promotionTerritoryCombatLikeVp = true
        assertEquals(20, (read("friendlyLandsModifier", generic) as PromotionProjection.Value<*>).value)
        assertEquals(0, (read("friendlyLandsAttackModifier", generic) as PromotionProjection.Value<*>).value)
        assertEquals(40, (read("friendlyLandsAttackModifier", attack) as PromotionProjection.Value<*>).value)
        assertEquals(30, (read("outsideFriendlyLands", foreign) as PromotionProjection.Value<*>).value)
        assertTrue(read("outsideFriendlyLands", restricted) is PromotionProjection.Unprojectable)
    }
}
