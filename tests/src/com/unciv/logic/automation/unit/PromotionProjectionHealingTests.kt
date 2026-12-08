package com.unciv.logic.automation.unit

import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionProjectionHealingTests {
    @Test
    fun `recipient doubling does not change stored healing promotion values`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unitCiv = game.addCiv()
        val doublingCiv = game.addCiv("All healing effects doubled")
        val unit = game.addUnit("Warrior", unitCiv, game.getTile(0, 0))
        val civUnit = game.addUnit("Warrior", doublingCiv, game.getTile(1, 0))
        val rejuvenation = game.ruleset.unitPromotions.getValue("Rejuvenation")
        val heal = game.createUnitPromotion("Units on this tile heal [+3] HP when healing",
            "All adjacent units heal [+5] HP when healing", "[+7] HP healed per turn from VP promotion",
            "Unit will heal every turn, even if it performs an action")
        unit.promotions.addPromotion(rejuvenation.name, isFree = true)
        unit.promotions.addPromotion(heal.name, isFree = true)
        civUnit.promotions.addPromotion(heal.name, isFree = true)
        val constants = game.ruleset.modOptions.constants
        val oldHealing = constants.unitHealingLikeVp
        val oldFlat = constants.flatHealingLikeVp
        try {
            constants.unitHealingLikeVp = true
            constants.flatHealingLikeVp = true
            for (subject in listOf(unit, civUnit)) {
                subject.health = 50
                subject.healBy(5)
                assertEquals(60, subject.health) // The live recipient multiplier applies, but the counters below do not double.
                for ((field, expected) in listOf("ownSameTileHeal" to 3, "ownAdjacentTileHeal" to 5, "ownFlatHealRate" to 7))
                    assertEquals(field, expected, (PromotionProjectionCoverage.projectors.getValue(field).own(subject)
                        as PromotionProjection.Value<*>).value)
                assertEquals(true, (PromotionProjectionCoverage.projectors.getValue("ownAlwaysHeal").own(subject)
                    as PromotionProjection.Value<*>).value)
            }
            for (field in listOf("sameTileHealChange", "adjacentTileHealChange", "flatHealRate")) {
                val projector = PromotionProjectionCoverage.projectors.getValue(field)
                assertEquals(field, 0, (projector.candidate(unit, rejuvenation) as PromotionProjection.Value<*>).value)
                assertTrue(field, projector.candidateCoverage(rejuvenation) is PromotionProjection.Value)
            }
            val combined = game.createUnitPromotion("All healing effects doubled",
                "Units on this tile heal [+3] HP when healing", "All adjacent units heal [+5] HP when healing",
                "[+7] HP healed per turn from VP promotion", "Unit will heal every turn, even if it performs an action")
            for ((field, expected) in listOf("sameTileHealChange" to 3, "adjacentTileHealChange" to 5, "flatHealRate" to 7))
                assertEquals(field, expected, (PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, combined)
                    as PromotionProjection.Value<*>).value)
            val always = PromotionProjectionCoverage.projectors.getValue("alwaysHeal")
            assertEquals(true, (always.candidate(unit, combined) as PromotionProjection.Value<*>).value)
            assertEquals(false, (always.candidate(unit, rejuvenation) as PromotionProjection.Value<*>).value)
            assertTrue(always.candidateCoverage(rejuvenation) is PromotionProjection.Value)
        } finally {
            constants.unitHealingLikeVp = oldHealing
            constants.flatHealingLikeVp = oldFlat
        }
    }

    @Test
    fun `candidate amounts reject conditions and invalid values`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val old = Triple(constants.combatHealthStrengthLikeVp, constants.unitHealingLikeVp, constants.flatHealingLikeVp)
        try {
            constants.combatHealthStrengthLikeVp = true
            constants.unitHealingLikeVp = true
            constants.flatHealingLikeVp = true
            for ((field, text) in listOf(
                "damageReductionCityAssault" to "[+7]% less damage from cities",
                "extraAttacks" to "[+7] additional attacks per turn",
                "rangeChange" to "[+7] Range",
                "sameTileHealChange" to "Units on this tile heal [+7] HP when healing",
                "adjacentTileHealChange" to "All adjacent units heal [+7] HP when healing",
                "flatHealRate" to "[+7] HP healed per turn from VP promotion",
            )) {
                val projector = PromotionProjectionCoverage.projectors.getValue(field)
                assertEquals(field, 7, (projector.candidate(unit, game.createUnitPromotion(text)) as PromotionProjection.Value<*>).value)
                assertTrue(field, projector.candidate(unit, game.createUnitPromotion("$text <when attacking>")) is PromotionProjection.Unprojectable)
                assertTrue(field, projector.candidate(unit, game.createUnitPromotion(text.replace("+7", "invalid"))) is PromotionProjection.Unprojectable)
                assertTrue(field, projector.candidateCoverage(game.createUnitPromotion("$text <when attacking>")) is PromotionProjection.Unprojectable)
            }
        } finally {
            constants.combatHealthStrengthLikeVp = old.first
            constants.unitHealingLikeVp = old.second
            constants.flatHealingLikeVp = old.third
        }
    }

    @Test
    fun `flags are not granted by conditional uniques`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        for ((field, text) in listOf(
            "alwaysHeal" to "Unit will heal every turn, even if it performs an action",
            "healOutsideFriendly" to "May heal outside of friendly territory",
            "freePillageMoves" to "No movement cost to pillage",
        )) {
            val projector = PromotionProjectionCoverage.projectors.getValue(field)
            assertEquals(false, (projector.candidate(unit, game.createUnitPromotion("[+2] Movement")) as PromotionProjection.Value<*>).value)
            assertEquals(true, (projector.candidate(unit, game.createUnitPromotion(text)) as PromotionProjection.Value<*>).value)
            assertTrue(projector.candidate(unit, game.createUnitPromotion("$text <when attacking>")) is PromotionProjection.Unprojectable)
            assertTrue(projector.candidateCoverage(game.createUnitPromotion("$text <when attacking>")) is PromotionProjection.Unprojectable)
        }
    }

    @Test
    fun `rejections preserve actionable reasons`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val amount = game.createUnitPromotion("[+3] additional attacks per turn <when attacking>")
        val invalid = game.createUnitPromotion("[invalid] additional attacks per turn")
        val flag = game.createUnitPromotion("No movement cost to pillage <when attacking>")
        assertEquals("Unmapped [amount] additional attacks per turn modifiers in ${amount.name}",
            (PromotionProjectionCoverage.projectors.getValue("extraAttacks").candidate(unit, amount) as PromotionProjection.Unprojectable).reason)
        assertEquals("Invalid [amount] additional attacks per turn amount in ${invalid.name}",
            (PromotionProjectionCoverage.projectors.getValue("extraAttacks").candidate(unit, invalid) as PromotionProjection.Unprojectable).reason)
        assertEquals("Unmapped No movement cost to pillage modifiers in ${flag.name}",
            (PromotionProjectionCoverage.projectors.getValue("freePillageMoves").candidate(unit, flag) as PromotionProjection.Unprojectable).reason)
        assertEquals("VP total attacks include an unresolved friendly promotion aura",
            PromotionContextProjector.unavailable("numAttacks").reason)
    }

    @Test
    fun `owned conditional and malformed effects do not become unconditional`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val entries = listOf(
            "ownDamageReductionCityAssault" to "[+3]% less damage from cities",
            "ownSameTileHeal" to "Units on this tile heal [+3] HP when healing",
            "ownAdjacentTileHeal" to "All adjacent units heal [+3] HP when healing",
            "ownFlatHealRate" to "[+3] HP healed per turn from VP promotion",
            "ownAlwaysHeal" to "Unit will heal every turn, even if it performs an action",
            "ownHealOutsideFriendly" to "May heal outside of friendly territory",
            "ownFreePillageMoves" to "No movement cost to pillage",
        )
        for ((field, text) in entries) {
            val base = game.createBaseUnit(game.createUnitType().name, "$text <when attacking>")
            base.strength = 10
            base.movement = 2
            val unit = game.addUnit(base.name, civ, game.getTile(0, 0))
            assertTrue(field, PromotionProjectionCoverage.projectors.getValue(field).own(unit) is PromotionProjection.Unprojectable)
            unit.destroy()
            if ("[+3]" in text) {
                val invalidBase = game.createBaseUnit(game.createUnitType().name, text.replace("+3", "invalid"))
                invalidBase.strength = 10
                invalidBase.movement = 2
                val invalid = game.addUnit(invalidBase.name, civ, game.getTile(0, 0))
                assertTrue(field, PromotionProjectionCoverage.projectors.getValue(field).own(invalid) is PromotionProjection.Unprojectable)
                invalid.destroy()
            }
        }
    }

    @Test
    fun `owned counters exclude civ but retain the unit and held promotion`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv("[+99]% less damage from cities", "Units on this tile heal [+99] HP when healing",
            "All adjacent units heal [+99] HP when healing", "[+99] HP healed per turn from VP promotion",
            "Unit will heal every turn, even if it performs an action", "May heal outside of friendly territory",
            "No movement cost to pillage")
        val base = game.createBaseUnit(game.createUnitType().name, "[+4]% less damage from cities",
            "Units on this tile heal [+4] HP when healing", "All adjacent units heal [+4] HP when healing",
            "[+4] HP healed per turn from VP promotion")
        base.movement = 2
        base.strength = 10
        val withoutPromotion = game.addUnit(base.name, civ, game.getTile(1, 0))
        val civEffects = PromotionEffectProvenance.own(withoutPromotion).filter { it.source == PromotionEffectSource.CIVILIZATION }
        assertEquals(7, civEffects.count { it.text.contains("[+99]") || it.text in listOf(
            "Unit will heal every turn, even if it performs an action", "May heal outside of friendly territory",
            "No movement cost to pillage") })
        assertEquals(false, (PromotionProjectionCoverage.projectors.getValue("ownAlwaysHeal").own(withoutPromotion)
            as PromotionProjection.Value<*>).value)
        val promotion = game.createUnitPromotion("[+3]% less damage from cities", "Units on this tile heal [+3] HP when healing",
            "All adjacent units heal [+3] HP when healing", "[+3] HP healed per turn from VP promotion",
            "Unit will heal every turn, even if it performs an action")
        base.promotions.add(promotion.name)
        base.setRuleset(game.ruleset)
        val unit = game.gameInfo.tileMap.placeUnitNearTile(game.getTile(0, 0).position, base, civ)!!
        assertTrue(promotion.name in unit.promotions.promotions)
        val constants = game.ruleset.modOptions.constants
        val old = Triple(constants.combatHealthStrengthLikeVp, constants.unitHealingLikeVp, constants.flatHealingLikeVp)
        try {
            constants.combatHealthStrengthLikeVp = true
            constants.unitHealingLikeVp = true
            constants.flatHealingLikeVp = true
            fun own(field: String) = (PromotionProjectionCoverage.projectors.getValue(field).own(unit) as PromotionProjection.Value<*>).value
            for (field in listOf("ownDamageReductionCityAssault", "ownSameTileHeal", "ownAdjacentTileHeal", "ownFlatHealRate"))
                assertEquals(field, 7, own(field))
            assertEquals(true, own("ownAlwaysHeal"))
            assertEquals(false, own("ownHealOutsideFriendly"))
            assertEquals(false, own("ownFreePillageMoves"))
            for ((field, select) in listOf(
                "ownDamageReductionCityAssault" to 0, "ownSameTileHeal" to 1, "ownFlatHealRate" to 2,
            )) {
                constants.combatHealthStrengthLikeVp = select == 0
                constants.unitHealingLikeVp = select == 1
                constants.flatHealingLikeVp = select == 2
                assertEquals(field, 7, own(field))
            }
            constants.combatHealthStrengthLikeVp = false
            constants.unitHealingLikeVp = false
            constants.flatHealingLikeVp = false
            for (field in listOf("ownDamageReductionCityAssault", "ownSameTileHeal", "ownFlatHealRate")) assertEquals(field, 0, own(field))
            assertEquals(7, own("ownAdjacentTileHeal"))
            val flags = game.createUnitPromotion("May heal outside of friendly territory", "No movement cost to pillage")
            unit.promotions.addPromotion(flags.name, isFree = true)
            assertEquals(true, own("ownHealOutsideFriendly"))
            assertEquals(true, own("ownFreePillageMoves"))
        } finally {
            constants.combatHealthStrengthLikeVp = old.first
            constants.unitHealingLikeVp = old.second
            constants.flatHealingLikeVp = old.third
        }
    }
}
