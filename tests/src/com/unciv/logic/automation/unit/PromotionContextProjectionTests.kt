package com.unciv.logic.automation.unit

import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionContextProjectionTests {
    @Test
    fun `domains come from unit types and preserve unresolved owner entries`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        game.addCity(civ, game.getTile(0, 0))
        val land = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val seaTile = game.getTile(1, 0)
        seaTile.baseTerrain = "Coast"
        seaTile.setTerrainTransients()
        val sea = game.addUnit("Frigate", civ, seaTile)
        val air = game.addUnit("Fighter", civ, game.getTile(0, 0))
        val unknownType = game.createUnitType()
        val unknownBase = game.createBaseUnit(unknownType.name).apply { strength = 10; movement = 2 }
        val unknown = game.addUnit(unknownBase.name, civ, game.getTile(0, 1))
        val rival = game.addCiv()
        game.addCity(rival, game.getTile(-2, 0))
        game.addUnit("Fighter", rival, game.getTile(-2, 0))
        land.health = 63
        land.damageTakenLastTurn = 63
        sea.health = 63
        sea.damageTakenLastTurn = 64
        air.health = 63
        air.damageTakenLastTurn = 0
        air.damageTakenThisTurn = 100

        val domains = listOf(land, sea, air).map { PromotionContextProjector.project(it) }
        assertEquals(listOf(PromotionValueVpDomain.LAND, PromotionValueVpDomain.SEA, PromotionValueVpDomain.AIR),
            domains.map { (it["otherDomain"] as PromotionProjection.Value<*>).value })
        assertEquals(listOf(false, true, false), domains.map { (it["seaDomain"] as PromotionProjection.Value<*>).value })
        assertEquals(listOf(false, false, true), domains.map { (it["airDomain"] as PromotionProjection.Value<*>).value })
        assertEquals(false, (domains[0]["canAirPatrol"] as PromotionProjection.Value<*>).value)
        // an air unit patrols when its stored intercept chance is not zero (CvUnit::canAirDefend), a land unit never does
        assertEquals(air.getMatchingUniques(UniqueType.ChanceInterceptAirAttacks).sumOf { it.params[0].toInt() } != 0,
            (domains[2]["canAirPatrol"] as PromotionProjection.Value<*>).value)
        assertEquals(true, (domains[0]["everFortifiable"] as PromotionProjection.Value<*>).value)
        assertEquals(false, (domains[1]["everFortifiable"] as PromotionProjection.Value<*>).value)
        assertEquals(false, (domains[2]["everFortifiable"] as PromotionProjection.Value<*>).value)
        val unknownContext = PromotionContextProjector.project(unknown)
        for (field in listOf("otherDomain", "seaDomain", "airDomain", "canAirPatrol", "everFortifiable"))
            assertTrue(unknownContext[field] is PromotionProjection.Unprojectable)
        val owner = PromotionContextProjector.ownerRecords(land)
        assertEquals(4, owner.size)
        assertEquals(listOf(PromotionValueVpDomain.LAND, PromotionValueVpDomain.SEA, PromotionValueVpDomain.AIR),
            owner.map { it.domain }.filterIsInstance<PromotionProjection.Value<*>>().map { it.value })
        assertEquals(1, owner.count { it.domain is PromotionProjection.Unprojectable })
        assertEquals(listOf(false, true, false), owner.take(3).map { it.isProjectedToDieNextTurn })
        assertTrue(PromotionContextProjector.project(land)["playerUnits"] is PromotionProjection.Unprojectable)
    }

    @Test
    fun `level follows earned promotions through conversion not purchased count`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val original = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val converted = game.addUnit("Spearman", civ, game.getTile(1, 0))
        val promotion = game.createUnitPromotion("[+10]% Strength")
        original.promotions.addPromotion(promotion.name, isFree = true)
        assertEquals(0, original.promotions.numberOfPromotions)
        assertEquals(PromotionProjection.Value(1), PromotionContextProjector.project(original)["level"])
        original.promotions.numberOfPromotions = 3
        assertEquals(PromotionProjection.Value(1), PromotionContextProjector.project(original)["level"])
        original.promotions.addPromotion(game.createUnitPromotion("[+5]% Strength").name, isFree = false)
        original.copyStatisticsTo(converted)
        assertEquals(4, converted.promotions.numberOfPromotions)
        assertEquals(PromotionProjection.Value(2), PromotionContextProjector.project(converted)["level"])
        assertEquals(PromotionProjection.Value(2), PromotionContextProjector.project(original)["level"])
    }
}
