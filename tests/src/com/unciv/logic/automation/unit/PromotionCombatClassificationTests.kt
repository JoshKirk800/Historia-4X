package com.unciv.logic.automation.unit

import com.unciv.logic.automation.unit.PromotionStrengthClassifier.Slot
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionCombatClassificationTests {
    private fun newGame() = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).also { it.makeHexagonalMap(2) }

    private fun projector(field: String) = PromotionProjectionCoverage.projectors.getValue(field)

    private fun candidate(game: TestGame, unit: MapUnit, field: String, promotion: Promotion) =
        projector(field).candidate(unit, promotion)

    private fun value(result: PromotionProjection<*>) = (result as PromotionProjection.Value<*>).value

    private fun reason(result: PromotionProjection<*>) = (result as PromotionProjection.Unprojectable).reason

    private val ownerFields = listOf("openAttack", "openRangedAttack", "openDefense", "roughAttack", "roughRangedAttack",
        "roughDefense", "outsideFriendlyLands", "attackAboveHealth", "attackBelowHealth", "attackWounded", "cityAttack",
        "hpHealedIfDefeatEnemy", "flankAttack")

    @Test
    fun `each exact shape maps to its own field in any order`() {
        val exact = mapOf(
            emptyList<String>() to "combatPercent",
            listOf("when attacking") to "attackMod",
            listOf("when defending") to "defenseMod",
            listOf("when making a ranged attack") to "rangedAttackModifier",
            listOf("vs units above half health") to "attackAboveHealth",
            listOf("vs units at or below half health") to "attackBelowHealth",
            listOf("vs [Wounded] units", "when attacking") to "attackWounded",
            listOf("when attacking", "vs [Wounded] units") to "attackWounded",
            listOf("vs cities", "when attacking") to "cityAttack",
            listOf("when attacking", "vs cities") to "cityAttack",
        )
        for ((modifiers, field) in exact)
            assertEquals(modifiers.toString(), Slot.Exact(field), PromotionStrengthClassifier.classify(modifiers))
    }

    @Test
    fun `conditions VP cannot read are unknown`() {
        val unknown = listOf(
            listOf("vs [Wounded] units"), listOf("vs [Wounded] units", "when defending"),
            listOf("vs cities"), listOf("vs cities", "when defending"),
            listOf("when attacking", "when defending"), listOf("when attacking", "when attacking"),
            listOf("vs units above half health", "when attacking"), listOf("vs units at or below half health", "when defending"),
            listOf("when making a ranged attack", "when attacking"), listOf("when attacking", "when [Embarked]"),
            listOf("when [Embarked]"), listOf("when stacked with a [Great General] unit", "when attacking"),
            listOf("vs [Mounted] units", "vs cities"), listOf("when fighting from rough ground", "when attacking"),
        )
        for (modifiers in unknown)
            assertTrue(modifiers.toString(), PromotionStrengthClassifier.classify(modifiers) is Slot.Unknown)
    }

    @Test
    fun `conditions on columns VP's scorer never reads are in no strength field`() {
        // EmbarkDefenseModifier (V:CvUnit.cpp:28159) and GreatGeneralCombatModifier (V:CvUnit.cpp:28236) have no use in CvUnit::AI_promotionValue.
        for (modifiers in listOf(listOf("when defending", "when [Embarked]"), listOf("when [Embarked]", "when defending"),
            listOf("when stacked with a [Great General] unit")))
            assertEquals(modifiers.toString(), Slot.NotScored, PromotionStrengthClassifier.classify(modifiers))
        assertEquals(Slot.RoughFrom, PromotionStrengthClassifier.classify(listOf("when fighting from rough ground")))
    }

    @Test
    fun `matchup and terrain conditions belong to their own projectors`() {
        for (modifiers in listOf(
            listOf("vs [Mounted] units"), listOf("vs [Mounted] units", "when attacking"), listOf("when defending", "vs [Melee] units"),
            listOf("when fighting in [Forest] tiles"), listOf("when fighting in [Hill] tiles", "when attacking"),
            listOf("when defending", "when fighting in [Snow] tiles"),
        ))
            assertEquals(modifiers.toString(), Slot.OtherProjector, PromotionStrengthClassifier.classify(modifiers))
    }

    @Test
    fun `ground and lands conditions are unrepresented only for the fields they would fill`() {
        fun fields(vararg modifiers: String) = (PromotionStrengthClassifier.classify(modifiers.toList()) as Slot.Unrepresented).fields
        val openAttack = setOf("openAttack", "openRangedAttack")
        val openDefense = setOf("openDefense")
        assertEquals(openAttack + openDefense, fields("when fighting in [Open terrain] tiles"))
        assertEquals(openAttack, fields("when fighting in [Open terrain] tiles", "when attacking"))
        assertEquals(openDefense, fields("when defending", "when fighting in [Open terrain] tiles"))
        val roughAttack = setOf("roughAttack", "roughRangedAttack")
        val roughDefense = setOf("roughDefense")
        assertEquals(roughAttack + roughDefense, fields("when fighting in [Rough terrain] tiles"))
        assertEquals(roughAttack, fields("when attacking", "when fighting in [Rough terrain] tiles"))
        assertEquals(roughDefense, fields("when fighting in [Rough terrain] tiles", "when defending"))
        assertEquals(setOf("outsideFriendlyLands"), fields("when fighting in [Foreign Land] tiles"))
        assertEquals(setOf("outsideFriendlyLands"), fields("when fighting in [Foreign Land] tiles", "when defending"))
        assertEquals(setOf("friendlyLandsModifier", "friendlyLandsAttackModifier"), fields("when fighting in [Friendly Land] tiles"))
    }

    @Test
    fun `candidate fields take distinct signed amounts from their own conditions`() {
        val game = newGame()
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val promotion = game.createUnitPromotion(
            "[+10]% Strength", "[-3]% Strength <when attacking>", "[+4]% Strength <when defending>",
            "[+7]% Strength <when making a ranged attack>", "[+6]% Strength <vs units above half health>",
            "[+8]% Strength <vs units at or below half health>", "[+9]% Strength <when attacking> <vs [Wounded] units>",
            "[+11]% Strength <vs cities> <when attacking>", "[+2]% Strength <when attacking>",
            "[+5]% Strength <vs [Mounted] units>", "[+13]% Strength <when fighting in [Forest] tiles>")
        val expected = mapOf("combatPercent" to 10, "attackMod" to -1, "defenseMod" to 4, "rangedAttackModifier" to 7,
            "attackAboveHealth" to 6, "attackBelowHealth" to 8, "attackWounded" to 9, "cityAttack" to 11)
        for ((field, amount) in expected) {
            assertEquals(field, amount, value(candidate(game, unit, field, promotion)))
            assertTrue(field, projector(field).candidateCoverage(promotion) is PromotionProjection.Value)
        }
        assertEquals(10, value(PromotionCombatPercentProjector.total(PromotionEffectProvenance.candidate(promotion))))
        for (field in listOf("openAttack", "openRangedAttack", "openDefense", "roughAttack", "roughRangedAttack", "roughDefense",
            "outsideFriendlyLands"))
            assertEquals(field, 0, value(candidate(game, unit, field, promotion)))
    }

    @Test
    fun `an effect without a field reads as zero and unrelated uniques add nothing`() {
        val game = newGame()
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[+2] Movement")
        for (field in ownerFields + listOf("combatPercent", "attackMod", "defenseMod", "rangedAttackModifier", "extraWithdrawal"))
            assertEquals(field, 0, value(candidate(game, unit, field, promotion)))
        assertEquals(false, value(candidate(game, unit, "ignoreZoc", promotion)))
        assertEquals(false, value(projector("ownIgnoreZoc").own(unit)))
    }

    @Test
    fun `an unknown strength shape makes every strength field unprojectable but no other field`() {
        val game = newGame()
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[+5]% Strength <when [Embarked]>", "Heals [6] damage if it kills a unit")
        for (field in listOf("combatPercent", "attackMod", "defenseMod", "rangedAttackModifier", "attackAboveHealth",
            "attackBelowHealth", "attackWounded", "cityAttack", "openAttack", "roughDefense", "outsideFriendlyLands")) {
            val text = reason(candidate(game, unit, field, promotion))
            assertTrue(field + text, text.startsWith("Unmapped Strength modifiers in ${promotion.name}"))
            assertTrue(projector(field).candidateCoverage(promotion) is PromotionProjection.Unprojectable)
        }
        assertEquals(6, value(candidate(game, unit, "hpHealedIfDefeatEnemy", promotion)))
        assertEquals(0, value(candidate(game, unit, "flankAttack", promotion)))
    }

    @Test
    fun `bare wounded and city promotions project as attack-only with VP strength enabled`() {
        val game = newGame()
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val wounded = game.createUnitPromotion("[+33]% Strength <vs [Wounded] units>")
        val city = game.createUnitPromotion("[+50]% Strength <vs cities>")
        val constants = game.ruleset.modOptions.constants
        val old = constants.promotionStrengthColumnsLikeVp
        try {
            constants.promotionStrengthColumnsLikeVp = false
            assertTrue(candidate(game, unit, "attackWounded", wounded) is PromotionProjection.Unprojectable)
            assertTrue(candidate(game, unit, "cityAttack", city) is PromotionProjection.Unprojectable)
            assertTrue(projector("attackWounded").candidateCoverage(wounded) is PromotionProjection.Value)
            constants.promotionStrengthColumnsLikeVp = true
            assertEquals(33, value(candidate(game, unit, "attackWounded", wounded)))
            assertEquals(0, value(candidate(game, unit, "defenseMod", wounded)))
            assertEquals(50, value(candidate(game, unit, "cityAttack", city)))
            unit.promotions.addPromotion(wounded.name, isFree = true)
            assertEquals(33, value(projector("ownAttackWounded").own(unit)))
        } finally {
            constants.promotionStrengthColumnsLikeVp = old
        }
    }

    @Test
    fun `unrepresented ground and lands block only the fields they would fill`() {
        val game = newGame()
        val constants = game.ruleset.modOptions.constants
        val oldTerrain = constants.promotionTerrainCombatLikeVp
        val oldTerritory = constants.promotionTerritoryCombatLikeVp
        try {
            constants.promotionTerrainCombatLikeVp = false
            constants.promotionTerritoryCombatLikeVp = false
            val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
            fun blocked(promotion: Promotion) = ownerFields.filter { candidate(game, unit, it, promotion) is PromotionProjection.Unprojectable }
            assertEquals(listOf("openAttack", "openRangedAttack"),
                blocked(game.createUnitPromotion("[+10]% Strength <when fighting in [Open terrain] tiles> <when attacking>")))
            assertEquals(listOf("openDefense"),
                blocked(game.createUnitPromotion("[+10]% Strength <when defending> <when fighting in [Open terrain] tiles>")))
            assertEquals(listOf("openAttack", "openRangedAttack", "openDefense"),
                blocked(game.createUnitPromotion("[+10]% Strength <when fighting in [Open terrain] tiles>")))
            assertEquals(listOf("roughAttack", "roughRangedAttack"),
                blocked(game.createUnitPromotion("[+10]% Strength <when fighting in [Rough terrain] tiles> <when attacking>")))
            assertEquals(listOf("roughDefense"),
                blocked(game.createUnitPromotion("[+10]% Strength <when fighting in [Rough terrain] tiles> <when defending>")))
            assertEquals(listOf("outsideFriendlyLands"),
                blocked(game.createUnitPromotion("[+10]% Strength <when fighting in [Foreign Land] tiles>")))
            assertEquals(emptyList<String>(),
                blocked(game.createUnitPromotion("[+10]% Strength <when fighting in [Friendly Land] tiles>")))
            val open = game.createUnitPromotion("[+10]% Strength <when fighting in [Open terrain] tiles> <when attacking>")
            assertTrue(reason(candidate(game, unit, "openAttack", open)).contains("see-through"))
            assertEquals(0, value(candidate(game, unit, "attackMod", open)))
            assertEquals(0, value(candidate(game, unit, "combatPercent", open)))
            assertTrue(projector("openAttack").candidateCoverage(open) is PromotionProjection.Value)
            val foreign = game.createUnitPromotion("[+10]% Strength <when fighting in [Foreign Land] tiles>")
            assertTrue(reason(candidate(game, unit, "outsideFriendlyLands", foreign)).contains("attacked tile"))
            val friendly = game.createUnitPromotion("[+10]% Strength <when fighting in [Friendly Land] tiles>")
            for (field in listOf("friendlyLandsModifier", "friendlyLandsAttackModifier"))
                assertTrue(reason(candidate(game, unit, field, friendly)).contains("attacked tile"))
        } finally {
            constants.promotionTerrainCombatLikeVp = oldTerrain
            constants.promotionTerritoryCombatLikeVp = oldTerritory
        }
    }

    @Test
    fun `an invalid amount rejects only the field that would sum it`() {
        val game = newGame()
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[bad]% Strength <vs cities> <when attacking>")
        assertEquals("Invalid Strength amount in ${promotion.name}", reason(candidate(game, unit, "cityAttack", promotion)))
        assertEquals(0, value(candidate(game, unit, "attackMod", promotion)))
        assertEquals(0, value(candidate(game, unit, "combatPercent", promotion)))
    }

    @Test
    fun `owned sums count each held source once and skip civilization`() {
        val game = newGame()
        val civ = game.addCiv("[+40]% Strength <vs cities> <when attacking>", "[+9]% Strength <when fighting in [Open terrain] tiles> <when attacking>")
        val type = game.createUnitType("[+3]% Strength <vs units above half health>")
        val base = game.createBaseUnit(type.name, "[+2]% Strength <vs units above half health>")
        base.movement = 2
        base.strength = 10
        val unit = game.addUnit(base.name, civ, game.getTile(0, 0))
        assertEquals(5, value(projector("ownAttackAboveHealth").own(unit)))
        assertEquals(0, value(projector("ownCityAttack").own(unit)))
        assertEquals(0, value(projector("ownOpenAttack").own(unit)))
        unit.promotions.addPromotion(game.createUnitPromotion("[+5]% Strength <vs units above half health>",
            "[+7]% Strength <vs cities> <when attacking>", "[+3]% Strength <when fighting in [Open terrain] tiles> <when defending>").name, isFree = true)
        assertEquals(10, value(projector("ownAttackAboveHealth").own(unit)))
        assertEquals(7, value(projector("ownCityAttack").own(unit)))
        assertEquals(0, value(projector("ownOpenAttack").own(unit)))
        assertEquals(3, value(projector("ownOpenDefense").own(unit)))
        assertEquals(0, value(projector("ownOutsideFriendlyLands").own(unit)))
        assertEquals(0, value(projector("ownAttackWounded").own(unit)))
    }

    @Test
    fun `generic strength subtotal keeps the civilization effect in its owned sum`() {
        val game = newGame()
        val civ = game.addCiv("[+4]% Strength", "[+40]% Strength <vs cities> <when attacking>")
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        unit.promotions.addPromotion(game.createUnitPromotion("[+3]% Strength").name, isFree = true)
        assertEquals(7, value(PromotionCombatPercentProjector.own(unit)))
        assertEquals(0, value(projector("ownCityAttack").own(unit)))
    }

    @Test
    fun `kill healing adds both heal after kill uniques and rejects conditions`() {
        val game = newGame()
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val promotion = game.createUnitPromotion("Heals [10] damage if it kills a unit",
            "Heals [4] damage if it kills a non-Barbarian unit", "Heals [1] damage if it kills a unit")
        assertEquals(15, value(candidate(game, unit, "hpHealedIfDefeatEnemy", promotion)))
        assertTrue(projector("hpHealedIfDefeatEnemy").candidateCoverage(promotion) is PromotionProjection.Value)
        val conditional = game.createUnitPromotion("Heals [10] damage if it kills a unit <when attacking>")
        assertTrue(reason(candidate(game, unit, "hpHealedIfDefeatEnemy", conditional)).startsWith("Unmapped "))
        assertTrue(candidate(game, unit, "hpHealedIfDefeatEnemy", game.createUnitPromotion("Heals [bad] damage if it kills a unit"))
            is PromotionProjection.Unprojectable)
        civ.policies.adopt(game.createPolicy("Heals [20] damage if it kills a unit"), true)
        unit.promotions.addPromotion(promotion.name, isFree = true)
        assertEquals(15, value(projector("ownHpHealedIfDefeatEnemy").own(unit)))
    }

    @Test
    fun `withdrawal adds chances like VP only under the withdrawal switch`() {
        val game = newGame()
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val old = constants.withdrawLikeCivV
        val withdrawal = projector("extraWithdrawal")
        val promotion = game.createUnitPromotion("Withdraws before melee combat <with [30]% chance>",
            "Withdraws before melee combat <with [20]% chance>", "Withdraws before melee combat")
        val none = game.createUnitPromotion("[+2] Movement")
        try {
            constants.withdrawLikeCivV = true
            assertEquals(150, value(withdrawal.candidate(unit, promotion)))
            assertEquals(30, value(withdrawal.candidate(unit, game.createUnitPromotion("Withdraws before melee combat <with [30]% chance>"))))
            assertTrue(reason(withdrawal.candidate(unit, game.createUnitPromotion(
                "Withdraws before melee combat <with [30]% chance> <with [20]% chance>"))).startsWith("Unmapped "))
            assertTrue(withdrawal.candidate(unit, game.createUnitPromotion(
                "Withdraws before melee combat <with [30]% chance> <when attacking>")) is PromotionProjection.Unprojectable)
            constants.withdrawLikeCivV = false
            assertTrue(withdrawal.candidate(unit, promotion) is PromotionProjection.Unprojectable)
            assertEquals(0, value(withdrawal.candidate(unit, none)))
            assertTrue(withdrawal.candidateCoverage(promotion) is PromotionProjection.Value)
            assertTrue(withdrawal.candidateCoverage(game.createUnitPromotion(
                "Withdraws before melee combat <when attacking>")) is PromotionProjection.Unprojectable)
            assertTrue(withdrawal.own(unit) is PromotionProjection.Unprojectable)
        } finally {
            constants.withdrawLikeCivV = old
        }
    }

    @Test
    fun `ignore zone of control reads promotions and honours the VP mapping switch`() {
        val game = newGame()
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val old = constants.ignoreZocPromotionMappingLikeVp
        val flag = projector("ignoreZoc")
        val plain = game.createUnitPromotion("Ignores Zone of Control")
        val mapped = game.createUnitPromotion("Ignores Zone of Control from VP promotion")
        try {
            constants.ignoreZocPromotionMappingLikeVp = false
            assertEquals(true, value(flag.candidate(unit, plain)))
            assertEquals(false, value(flag.candidate(unit, mapped)))
            constants.ignoreZocPromotionMappingLikeVp = true
            assertEquals(true, value(flag.candidate(unit, mapped)))
            assertTrue(flag.candidate(unit, game.createUnitPromotion("Ignores Zone of Control <when attacking>"))
                is PromotionProjection.Unprojectable)
            assertTrue(flag.candidateCoverage(game.createUnitPromotion("Ignores Zone of Control <when attacking>"))
                is PromotionProjection.Unprojectable)
            assertTrue(flag.candidateCoverage(mapped) is PromotionProjection.Value)
            civ.policies.adopt(game.createPolicy("Ignores Zone of Control"), true)
            assertEquals(false, value(projector("ownIgnoreZoc").own(unit)))
            unit.promotions.addPromotion(mapped.name, isFree = true)
            assertEquals(true, value(projector("ownIgnoreZoc").own(unit)))
            constants.ignoreZocPromotionMappingLikeVp = false
            assertEquals(false, value(projector("ownIgnoreZoc").own(unit)))
        } finally {
            constants.ignoreZocPromotionMappingLikeVp = old
        }
    }

    @Test
    fun `flank attack projects its additive amount only with VP combat arithmetic`() {
        val game = newGame()
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[+5]% to Flank Attack bonuses")
        val constants = game.ruleset.modOptions.constants
        val old = constants.promotionStrengthColumnsLikeVp
        try {
            constants.promotionStrengthColumnsLikeVp = false
            assertTrue(reason(candidate(game, unit, "flankAttack", promotion)).contains("promotionStrengthColumnsLikeVp"))
            assertTrue(projector("flankAttack").candidateCoverage(promotion) is PromotionProjection.Value)
            civ.policies.adopt(game.createPolicy("[+5]% to Flank Attack bonuses"), true)
            assertEquals(0, value(projector("ownFlankAttack").own(unit)))
            unit.promotions.addPromotion(promotion.name, isFree = true)
            assertTrue(projector("ownFlankAttack").own(unit) is PromotionProjection.Unprojectable)
            constants.promotionStrengthColumnsLikeVp = true
            assertEquals(5, value(candidate(game, unit, "flankAttack", promotion)))
            assertEquals(5, value(projector("ownFlankAttack").own(unit)))
        } finally {
            constants.promotionStrengthColumnsLikeVp = old
        }
    }
}
