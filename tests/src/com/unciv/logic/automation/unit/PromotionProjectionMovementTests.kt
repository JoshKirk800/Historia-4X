package com.unciv.logic.automation.unit

import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionProjectionMovementTests {
    @Test
    fun `air candidate columns preserve amounts reject modifiers and invert reduction`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val oldIntercept = constants.airInterceptionLikeVp
        val oldDefense = constants.airDefenseLikeVp
        try {
            constants.airInterceptionLikeVp = true
            constants.airDefenseLikeVp = true
            for ((field, text, value) in listOf(
                Triple("landAirDefenseValue", "[+7] air defense", 7),
                Triple("interceptionCombatModifier", "[+7]% Damage when intercepting", 7),
                Triple("interceptChanceChange", "[+7]% chance to intercept air attacks", 7),
                Triple("airInterceptRangeChange", "[+7] Air Interception Range", 7),
                Triple("airSweepCombatModifier", "[+7]% Strength when performing Air Sweep", 7),
                Triple("evasionChange", "[+7]% chance to evade interception", 7),
                Triple("numInterceptionChange", "[+7] extra interceptions may be made per turn", 7),
                Triple("interceptionDefenseDamageModifier", "Damage taken from interception reduced by [+7]%", -7),
            )) {
                val projector = PromotionProjectionCoverage.projectors.getValue(field)
                assertEquals(field, value, (projector.candidate(unit, game.createUnitPromotion(text)) as PromotionProjection.Value<*>).value)
                assertTrue(field, projector.candidate(unit, game.createUnitPromotion("$text <when attacking>")) is PromotionProjection.Unprojectable)
                assertTrue(field, projector.candidate(unit, game.createUnitPromotion(text.replace("+7", "invalid"))) is PromotionProjection.Unprojectable)
                assertTrue(field, projector.candidateCoverage(game.createUnitPromotion("$text <when attacking>")) is PromotionProjection.Unprojectable)
            }
        } finally {
            constants.airInterceptionLikeVp = oldIntercept
            constants.airDefenseLikeVp = oldDefense
        }
    }

    @Test
    fun `air switches do not erase unmapped conditions or treat legacy stacking as additive`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val oldIntercept = constants.airInterceptionLikeVp
        val oldDefense = constants.airDefenseLikeVp
        try {
            val defense = PromotionProjectionCoverage.projectors.getValue("landAirDefenseValue")
            val evade = PromotionProjectionCoverage.projectors.getValue("evasionChange")
            val reduction = PromotionProjectionCoverage.projectors.getValue("interceptionDefenseDamageModifier")
            val defensePromotion = game.createUnitPromotion("[+4] air defense")
            val evadePromotion = game.createUnitPromotion("[+8]% chance to evade interception")
            val reductionPromotion = game.createUnitPromotion("Damage taken from interception reduced by [+9]%")
            val cancel = game.createUnitPromotion("Damage taken from interception reduced by [+9]%",
                "Damage taken from interception reduced by [-9]%")
            for (intercept in listOf(false, true)) for (defenseSwitch in listOf(false, true)) {
                constants.airInterceptionLikeVp = intercept
                constants.airDefenseLikeVp = defenseSwitch
                assertEquals(if (defenseSwitch) 4 else 0, (defense.candidate(unit, defensePromotion) as PromotionProjection.Value<*>).value)
                assertEquals(if (intercept) 8 else 0, (evade.candidate(unit, evadePromotion) as PromotionProjection.Value<*>).value)
                val result = reduction.candidate(unit, reductionPromotion)
                if (intercept && defenseSwitch) assertEquals(-9, (result as PromotionProjection.Value<*>).value)
                else {
                    assertEquals("Legacy interception reduction is multiplicative", (result as PromotionProjection.Unprojectable).reason)
                    assertTrue(reduction.candidate(unit, cancel) is PromotionProjection.Unprojectable)
                }
                assertEquals(0, (reduction.candidate(unit, game.createUnitPromotion("[+2] Movement")) as PromotionProjection.Value<*>).value)
                assertTrue(evade.candidate(unit, game.createUnitPromotion("[invalid]% chance to evade interception")) is PromotionProjection.Unprojectable)
            }
        } finally {
            constants.airInterceptionLikeVp = oldIntercept
            constants.airDefenseLikeVp = oldDefense
        }
    }

    @Test
    fun `separate immunity and terrain effects do not multiply raw air columns`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        unit.health = 50 // VP reads the raw promotion column, not current health-scaled interception chance.
        val promotion = game.createUnitPromotion("Cannot be intercepted", "[+11]% chance to intercept air attacks",
            "[+3] Air Interception Range", "[+2] Sight", "Double movement in [Forest] tiles")
        val chance = PromotionProjectionCoverage.projectors.getValue("interceptChanceChange")
        val range = PromotionProjectionCoverage.projectors.getValue("airInterceptRangeChange")
        assertEquals(11, (chance.candidate(unit, promotion) as PromotionProjection.Value<*>).value)
        assertEquals(3, (range.candidate(unit, promotion) as PromotionProjection.Value<*>).value)
        assertEquals("Candidate air column uses the registered context reader for owned values",
            (chance.own(unit) as PromotionProjection.Unprojectable).reason)
        val bad = game.createUnitPromotion("[invalid]% chance to intercept air attacks")
        assertEquals("Invalid [relativeAmount]% chance to intercept air attacks amount in ${bad.name}",
            (chance.candidate(unit, bad) as PromotionProjection.Unprojectable).reason)
        val conditional = game.createUnitPromotion("[+11]% chance to intercept air attacks <when attacking>")
        assertEquals("Unmapped [relativeAmount]% chance to intercept air attacks modifiers in ${conditional.name}",
            (chance.candidate(unit, conditional) as PromotionProjection.Unprojectable).reason)
    }

    @Test
    fun `crossing flags count unit and free promotions but not civilization`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val coast = "Eliminates combat penalty for attacking across a coast"
        val river = "Eliminates combat penalty for attacking over a river"
        val civ = game.addCiv(coast, river)
        val base = game.createBaseUnit(game.createUnitType().name, coast)
        base.movement = 2
        base.strength = 10
        val free = game.createUnitPromotion(river)
        base.promotions.add(free.name)
        base.setRuleset(game.ruleset)
        val unit = game.gameInfo.tileMap.placeUnitNearTile(game.getTile(0, 0).position, base, civ)!!
        assertTrue(free.name in unit.promotions.promotions)
        for ((field, ownField, text) in listOf(Triple("amphib", "ownAmphibious", coast),
            Triple("river", "ownRiverCrossingNoPenalty", river))) {
            val projector = PromotionProjectionCoverage.projectors.getValue(field)
            assertEquals(true, (projector.candidate(unit, game.createUnitPromotion(text)) as PromotionProjection.Value<*>).value)
            assertEquals(false, (projector.candidate(unit, game.createUnitPromotion("[+2] Movement")) as PromotionProjection.Value<*>).value)
            assertTrue(projector.candidate(unit, game.createUnitPromotion("$text <when attacking>")) is PromotionProjection.Unprojectable)
            assertTrue(projector.candidateCoverage(game.createUnitPromotion("$text <when attacking>")) is PromotionProjection.Unprojectable)
            assertEquals(true, (PromotionProjectionCoverage.projectors.getValue(ownField).own(unit) as PromotionProjection.Value<*>).value)
        }
        val conditionalCoast = game.createUnitPromotion("$coast <when attacking>")
        assertEquals("Unmapped Eliminates combat penalty for attacking across a coast modifiers in ${conditionalCoast.name}",
            (PromotionProjectionCoverage.projectors.getValue("amphib").candidate(unit, conditionalCoast) as PromotionProjection.Unprojectable).reason)
        val other = game.addUnit("Warrior", civ, game.getTile(1, 0))
        for (field in listOf("ownAmphibious", "ownRiverCrossingNoPenalty"))
            assertEquals(false, (PromotionProjectionCoverage.projectors.getValue(field).own(other) as PromotionProjection.Value<*>).value)
        val conditional = game.createUnitPromotion("$coast <when attacking>", "$river <when attacking>")
        other.promotions.addPromotion(conditional.name, isFree = true)
        for (field in listOf("ownAmphibious", "ownRiverCrossingNoPenalty"))
            assertTrue(field, PromotionProjectionCoverage.projectors.getValue(field).own(other) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `field map carries live own values and refuses unresolved records`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[+15]% chance to intercept air attacks", "[+1] Movement",
            "[+1] Sight", "Can carry [+1] extra [Air] units")
        @Suppress("UNCHECKED_CAST")
        val map = PromotionProjectionCoverage.javaClass.getMethod("project", unit.javaClass, promotion.javaClass)
            .invoke(PromotionProjectionCoverage, unit, promotion) as Map<String, PromotionProjection<*>>
        assertEquals(237, map.size)
        assertEquals(15, (map.getValue("interceptChanceChange") as PromotionProjection.Value<*>).value)
        assertEquals(0, (map.getValue("ownInterceptChance") as PromotionProjection.Value<*>).value)
        for (field in listOf("movesChange", "visibilityChange", "cargoChange", "terrains", "features", "unitCombatClasses", "domains", "playerUnits"))
            assertTrue(field, map.getValue(field) is PromotionProjection.Unprojectable)
        assertEquals("VP movement delta and Historia movement effects are not proven equivalent",
            (map.getValue("movesChange") as PromotionProjection.Unprojectable).reason)
        assertEquals("Embarked-only and terrain sight cannot be represented as unconditional VP visibility",
            (map.getValue("visibilityChange") as PromotionProjection.Unprojectable).reason)
        assertEquals("Filtered aircraft slots are not VP general cargo capacity",
            (map.getValue("cargoChange") as PromotionProjection.Unprojectable).reason)
        assertEquals("No verified TERRAIN projector for terrains", (map.getValue("terrains") as PromotionProjection.Unprojectable).reason)
        assertTrue((map.getValue("baseMoves") as PromotionProjection.Unprojectable).reason.contains("team"))
    }
}
