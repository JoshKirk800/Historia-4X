package com.unciv.logic.battle

import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.automation.unit.PromotionProjectionCoverage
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
class VpPromotionTerrainCombatTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }
    private val constants = game.ruleset.modOptions.constants
    private val old = constants.promotionTerrainCombatLikeVp
    private val ours = game.addCiv(isPlayer = true)
    private val theirs = game.addCiv(isPlayer = true)

    init {
        ours.diplomacyFunctions.makeCivilizationsMeet(theirs)
        ours.getDiplomacyManager(theirs)!!.declareWar()
    }

    @After fun restore() { constants.promotionTerrainCombatLikeVp = old }

    private fun unit(civ: com.unciv.logic.civilization.Civilization, x: Int, y: Int): MapUnit {
        val base = game.createBaseUnit("Sword", "Can pass through impassable tiles")
        base.strength = 10
        return game.addUnit(base.name, civ, game.getTile(x, y))
    }

    private fun attack(a: MapUnit, d: MapUnit) =
        BattleDamage.getAttackingStrength(MapUnitCombatant(a), MapUnitCombatant(d), a.getTile(), ignoreFlanking = true)

    @Test fun `land elevation and forest cross the VP rough threshold`() {
        val a = unit(ours, 0, 0)
        val d = unit(theirs, 1, 0)
        val open = game.createUnitPromotion("[+20]% Strength <when fighting in [Open terrain] tiles>")
        val rough = game.createUnitPromotion("[+30]% Strength <when fighting in [Rough terrain] tiles>")
        a.promotions.addPromotion(open.name, isFree = true)
        a.promotions.addPromotion(rough.name, isFree = true)
        d.getTile().setTerrainFeatures(listOf("Hill"))
        constants.promotionTerrainCombatLikeVp = false
        assertEquals(13f, attack(a, d), 0.001f)
        constants.promotionTerrainCombatLikeVp = true
        // Base 1 + hill 1 + land 1 = 3 on a normal land base: rough in VP.
        assertEquals(13f, attack(a, d), 0.001f)
        d.getTile().setTerrainFeatures(emptyList())
        // Base 1 + land 1 = 2: open.
        assertEquals(12f, attack(a, d), 0.001f)
        d.getTile().setTerrainFeatures(listOf("Forest"))
        // Base 1 + forest 1 + land 1 = 3: rough.
        assertEquals(13f, attack(a, d), 0.001f)
        d.getTile().setTerrainFeatures(listOf("Marsh"))
        // Marsh has SeeThrough 0: 1 + 0 + 1 = 2, open.
        assertEquals(12f, attack(a, d), 0.001f)
        d.getTile().naturalWonder = "Old Faithful"
        d.getTile().setTerrainFeatures(emptyList())
        // A reachable impassable wonder: 1 + 1 + 1 = 3 (rough), but Historia has no Rough terrain unique here.
        assertEquals(13f, attack(a, d), 0.001f)
        constants.promotionTerrainCombatLikeVp = false
        assertEquals(12f, attack(a, d), 0.001f)
    }

    @Test fun `terrain switch keeps countable multipliers and conditions of other strength bonuses`() {
        game.addCity(ours, game.getTile(-2, 0))
        game.addCity(ours, game.getTile(0, -3))
        val base = game.createBaseUnit("Sword", "[+10]% Strength <for every [Cities]>", "[+50]% Strength <vs [City] units>")
        base.strength = 10
        val a = game.addUnit(base.name, ours, game.getTile(0, 0))
        val d = unit(theirs, 1, 0)
        constants.promotionTerrainCombatLikeVp = false
        assertEquals(12f, attack(a, d), 0.001f)
        constants.promotionTerrainCombatLikeVp = true
        assertEquals(12f, attack(a, d), 0.001f)
    }

    @Test fun `city attack never gains open or rough promotion bonuses`() {
        constants.promotionTerrainCombatLikeVp = true
        val a = unit(ours, 0, 0)
        val promotion = game.createUnitPromotion("[+20]% Strength <when fighting in [Open terrain] tiles>")
        a.promotions.addPromotion(promotion.name, isFree = true)
        val city = CityCombatant(game.addCity(theirs, game.getTile(1, 0)))
        assertEquals(10f, BattleDamage.getAttackingStrength(MapUnitCombatant(a), city, a.getTile(), ignoreFlanking = true), 0.001f)
    }

    @Test fun `Cataphract Open Terrain promotion does not apply against a city`() {
        val rider = ours.units.placeUnitNearTile(game.getTile(0, 0).position, "Cataphract")!!
        assertTrue("Open Terrain" in rider.promotions.promotions)
        val city = CityCombatant(game.addCity(theirs, game.getTile(1, 0)))
        val combatant = MapUnitCombatant(rider)
        val live = BattleDamage.getAttackingStrength(combatant, city, rider.getTile(), ignoreFlanking = true)
        constants.promotionTerrainCombatLikeVp = false
        val legacy = BattleDamage.getAttackingStrength(combatant, city, rider.getTile(), ignoreFlanking = true)
        constants.promotionTerrainCombatLikeVp = true
        val vp = BattleDamage.getAttackingStrength(combatant, city, rider.getTile(), ignoreFlanking = true)
        // Its free Open Terrain promotion's +30% melee-attack bonus is suppressed, exactly 30% of base 28.
        assertEquals(8.4f, legacy - vp, 0.001f)
        assertEquals(vp, live, 0.001f)
    }

    @Test fun `open promotion projects only with the terrain switch`() {
        val a = unit(ours, 0, 0)
        val promotion = game.createUnitPromotion("[+20]% Strength <when fighting in [Open terrain] tiles>")
        val projector = PromotionProjectionCoverage.projectors.getValue("openAttack")
        constants.promotionTerrainCombatLikeVp = false
        assertTrue(projector.candidate(a, promotion) is PromotionProjection.Unprojectable)
        constants.promotionTerrainCombatLikeVp = true
        assertEquals(20, (projector.candidate(a, promotion) as PromotionProjection.Value<*>).value)
        assertEquals(20, (PromotionProjectionCoverage.projectors.getValue("openDefense").candidate(a, promotion) as PromotionProjection.Value<*>).value)
    }
}
