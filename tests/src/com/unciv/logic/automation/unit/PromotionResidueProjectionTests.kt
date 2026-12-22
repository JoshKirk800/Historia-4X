package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The combat residue columns of CvUnit::AI_promotionValue (V:CvUnit.cpp:32193-32785): the adjacent city defense sum Historia carries, the
 * columns VP's pinned data leaves at zero, and the columns whose VP data has no Historia effect.
 */
@RunWith(GdxTestRunner::class)
class PromotionResidueProjectionTests {
    private lateinit var game: TestGame
    private lateinit var unit: MapUnit

    private val city = "defense for this and adjacent cities"

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
    }

    private fun projector(field: String) = PromotionProjectionCoverage.projectors.getValue(field)

    private fun candidate(field: String, vararg texts: String): Any? {
        val promotion = game.createUnitPromotion(*texts)
        val projected = projector(field).candidate(unit, promotion)
        assertTrue("$field ${texts.toList()}: $projected", projected is PromotionProjection.Value<*>)
        assertTrue(field, projector(field).candidateCoverage(promotion) is PromotionProjection.Value)
        return (projected as PromotionProjection.Value<*>).value
    }

    private fun own(field: String, subject: MapUnit = unit): Any? {
        val owned = projector(field).own(subject)
        assertTrue("$field: $owned", owned is PromotionProjection.Value<*>)
        return (owned as PromotionProjection.Value<*>).value
    }

    private inline fun withCityCombat(on: Boolean, block: () -> Unit) {
        val constants = game.ruleset.modOptions.constants
        val before = constants.cityCombatLikeVp
        try {
            constants.cityCombatLikeVp = on
            block()
        } finally {
            constants.cityCombatLikeVp = before
        }
    }

    @Test
    fun `adjacent city defense is a stored sum that only counts with VP city combat`() {
        withCityCombat(true) {
            assertEquals(5, candidate("adjacentCityDefense", "[+5]% $city"))
            assertEquals(2, candidate("adjacentCityDefense", "[+5]% $city", "[-3]% $city"))
            assertEquals(0, candidate("adjacentCityDefense", "[+10]% Strength"))
        }
        // CityCombatant only reads it with cityCombatLikeVp; without the switch the unique has no effect, so VP's sum would be zero.
        withCityCombat(false) { assertEquals(0, candidate("adjacentCityDefense", "[+5]% $city")) }
    }

    @Test
    fun `adjacent city defense reads only a plain amount`() {
        withCityCombat(true) {
            for (texts in listOf(listOf("[+5]% $city <when attacking>"), listOf("[x]% $city"), listOf("[+5]% $city", "[+2]% $city <when defending>"))) {
                val promotion = game.createUnitPromotion(*texts.toTypedArray())
                assertTrue(texts.toString(), projector("adjacentCityDefense").candidate(unit, promotion) is PromotionProjection.Unprojectable)
                assertTrue(texts.toString(), projector("adjacentCityDefense").candidateCoverage(promotion) is PromotionProjection.Unprojectable)
            }
        }
    }

    @Test
    fun `own adjacent city defense sums the unit type and held promotions`() {
        withCityCombat(true) {
            val base = game.createBaseUnit(game.ruleset.units.getValue("Warrior").unitType, "[+4]% $city")
            base.movement = 2
            base.strength = 10
            val subject = game.addUnit(base.name, unit.civ, game.getTile(1, 0))
            assertEquals(4, own("ownAdjacentCityDefense", subject))
            subject.promotions.addPromotion(game.createUnitPromotion("[+5]% $city").name, isFree = true)
            assertEquals(9, own("ownAdjacentCityDefense", subject))
            assertEquals(0, own("ownAdjacentCityDefense"))
            subject.promotions.addPromotion(game.createUnitPromotion("[+5]% $city <when attacking>").name, isFree = true)
            assertTrue(projector("ownAdjacentCityDefense").own(subject) is PromotionProjection.Unprojectable)
        }
        withCityCombat(false) {
            val base = game.createBaseUnit(game.ruleset.units.getValue("Warrior").unitType, "[+4]% $city")
            val subject = game.addUnit(base.name, unit.civ, game.getTile(1, 1))
            assertEquals(0, own("ownAdjacentCityDefense", subject))
        }
    }

    @Test
    fun `columns that VP never populates are zero whatever the promotion says`() {
        for (field in listOf("adjacent", "vsUnhappy", "adjacentEnemySapMovement", "combatPerLevel")) {
            assertEquals(field, 0, candidate(field))
            // A promotion with a neighbouring effect does not leak into an unpopulated column.
            assertEquals(field, 0, candidate(field, "[+25]% Strength", "[+5]% $city", "[+20]% Strength <when defending>"))
            assertEquals(field, 0, own(field))
        }
    }

    @Test
    fun `columns with VP data and no Historia effect stay unprojectable and say why`() {
        val promotion = game.createUnitPromotion("[+25]% Strength <vs [Ranged] units> <when defending>", "[+5]% $city")
        val projected = PromotionProjectionCoverage.project(unit, promotion)
        val expected = mapOf(
            "attackFortified" to "AttackFortifiedMod", "ownAttackFortified" to "AttackFortifiedMod",
            "rangedFlankAttack" to "ranged flank attack", "ownRangedFlankAttack" to "ranged flank attack",
            "noAdjacentUnit" to "NoAdjacentUnitMod", "combatChange" to "CombatChange",
            "tileDamageIfNotMoved" to "TileDamageIfNotMoved", "fortifiedModifier" to "FortifiedModifier",
            "changeDamageValue" to "ChangeDamageValue", "influenceFromCombatXpTimes100" to "InfluenceFromCombatXpTimes100",
            "combatPerAlliance" to "CombatModPerCSAlliance",
        )
        for ((field, column) in expected) {
            val result = projected.getValue(field)
            assertTrue("$field: $result", result is PromotionProjection.Unprojectable)
            val reason = (result as PromotionProjection.Unprojectable).reason
            assertTrue("$field: $reason", reason.startsWith("Historia has no effect for VP's $column") && "V:Cv" in reason)
            assertFalse(field, field in PromotionProjectionCoverage.projectors)
        }
        // The Historia form of a ranged defense modifier is not the same test: it says so instead of reading the amount.
        val ranged = projected.getValue("rangedDefenseMod") as PromotionProjection.Unprojectable
        assertTrue(ranged.reason, "opponent's unit type" in ranged.reason && "V:CvUnit.cpp:16829" in ranged.reason)
        assertFalse("rangedDefenseMod" in PromotionProjectionCoverage.projectors)
    }
}
