package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Territory heal, city plunder, indirect fire, move-after-attack, moves, sight and cargo columns of V:CvUnit.cpp:32649-33015. */
@RunWith(GdxTestRunner::class)
class PromotionHealMoveProjectionTests {
    private lateinit var game: TestGame
    private lateinit var unit: MapUnit

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
    }

    private fun candidate(field: String, promotion: Promotion): PromotionProjection<*> =
        PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, promotion)

    private fun value(field: String, vararg texts: String): Any? {
        val promotion = game.createUnitPromotion(*texts)
        val projected = candidate(field, promotion)
        assertTrue("$field ${texts.toList()}: $projected", projected is PromotionProjection.Value<*>)
        assertTrue(field, PromotionProjectionCoverage.projectors.getValue(field).candidateCoverage(promotion) is PromotionProjection.Value)
        return (projected as PromotionProjection.Value<*>).value
    }

    private fun rejected(field: String, vararg texts: String) {
        val promotion = game.createUnitPromotion(*texts)
        assertTrue("$field ${texts.toList()}", candidate(field, promotion) is PromotionProjection.Unprojectable)
        assertTrue(field, PromotionProjectionCoverage.projectors.getValue(field).candidateCoverage(promotion) is PromotionProjection.Unprojectable)
    }

    private fun own(field: String, subject: MapUnit = unit): PromotionProjection<*> =
        PromotionProjectionCoverage.projectors.getValue(field).own(subject)

    private val territoryCandidates = listOf("friendlyHealChange", "neutralHealChange", "enemyHealChange")
    private val territoryOwned = listOf("ownFriendlyHeal", "ownNeutralHeal", "ownEnemyHeal")

    @Test
    fun `territory heal is split by the three generated shapes and each amount lands in its own columns`() {
        // 1 everywhere, 20 in neutral and enemy land, 300 in friendly land: no column can take another's amount unnoticed.
        val all = "[+1] HP when healing"
        val foreign = "[+20] HP when healing <in [Foreign Land] tiles>"
        val friendly = "[+300] HP when healing <in [Friendly Land] tiles>"
        assertEquals(listOf(1, 1, 1), territoryCandidates.map { value(it, all) })
        assertEquals(listOf(0, 20, 20), territoryCandidates.map { value(it, foreign) })
        assertEquals(listOf(300, 0, 0), territoryCandidates.map { value(it, friendly) })
        assertEquals(listOf(301, 21, 21), territoryCandidates.map { value(it, all, foreign, friendly) })
        assertEquals(listOf(-4, 1, 1), territoryCandidates.map { value(it, all, "[-5] HP when healing <in [Friendly Land] tiles>") })
    }

    @Test
    fun `a heal condition that is not a VP column rejects all three columns instead of joining a neighbour`() {
        for (text in listOf(
            "[+5] HP when healing <in [Enemy Land] tiles>",
            "[+5] HP when healing <when attacking>",
            "[+5] HP when healing <in [Foreign Land] tiles> <when attacking>",
            "[+5] HP when healing <in [Friendly Land] tiles> <in [Foreign Land] tiles>",
            "[invalid] HP when healing",
        )) for (field in territoryCandidates) {
            rejected(field, text)
            rejected(field, "[+2] HP when healing", text)
        }
        // Unrelated uniques are not heals, whatever their text.
        for (field in territoryCandidates)
            assertEquals(0, value(field, "[+3] Movement <when attacking>", "Units on this tile heal [+4] HP when healing"))
    }

    @Test
    fun `owned territory heal counts the held promotion and unit type once and excludes civilization effects`() {
        val civ = game.addCiv("[+900] HP when healing")
        val base = game.createBaseUnit(game.createUnitType().name, "[+2000] HP when healing <in [Friendly Land] tiles>")
        base.movement = 2
        base.strength = 10
        val subject = game.addUnit(base.name, civ, game.getTile(1, 0))
        val held = game.createUnitPromotion("[+1] HP when healing", "[+30] HP when healing <in [Foreign Land] tiles>")
        subject.promotions.addPromotion(held.name, isFree = true)
        assertEquals(listOf(2001, 31, 31), territoryOwned.map { (own(it, subject) as PromotionProjection.Value<*>).value })
        assertEquals(listOf(0, 0, 0), territoryOwned.map { (own(it) as PromotionProjection.Value<*>).value })
        val unknown = game.createUnitPromotion("[+4] HP when healing <in [Enemy Land] tiles>")
        subject.promotions.addPromotion(unknown.name, isFree = true)
        for (field in territoryOwned) assertTrue(field, own(field, subject) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `city plunder is the City Gold plunder only and sums its percentages`() {
        assertEquals(33, value("cityAttackPlunder", "Earn [33]% of the damage done to [City] units as [Gold]"))
        assertEquals(67, value("cityAttackPlunder", "Earn [33]% of the damage done to [City] units as [Gold]",
            "Earn [34]% of the damage done to [City] units as [Gold]"))
        assertEquals(0, value("cityAttackPlunder", "[+5] Movement"))
        for (text in listOf(
            "Earn [33]% of the damage done to [Military] units as [Gold]",
            "Earn [33]% of the damage done to [City] units as [Culture]",
            "Earn [33]% of the damage done to [City] units as [Gold] <when attacking>",
            "Earn [invalid]% of the damage done to [City] units as [Gold]",
        )) {
            rejected("cityAttackPlunder", text)
            rejected("cityAttackPlunder", "Earn [10]% of the damage done to [City] units as [Gold]", text)
        }
    }

    @Test
    fun `owned plunder is the unit's promotions and unit type without the civilization`() {
        val civ = game.addCiv("Earn [500]% of the damage done to [City] units as [Gold]")
        val base = game.createBaseUnit(game.createUnitType().name, "Earn [40]% of the damage done to [City] units as [Gold]")
        base.movement = 2
        base.strength = 10
        val subject = game.addUnit(base.name, civ, game.getTile(1, 0))
        subject.promotions.addPromotion(game.createUnitPromotion("Earn [3]% of the damage done to [City] units as [Gold]").name, isFree = true)
        assertEquals(43, (own("ownCityAttackPlunder", subject) as PromotionProjection.Value<*>).value)
        assertEquals(0, (own("ownCityAttackPlunder") as PromotionProjection.Value<*>).value)
        subject.promotions.addPromotion(game.createUnitPromotion("Earn [3]% of the damage done to [Military] units as [Gold]").name, isFree = true)
        assertTrue(own("ownCityAttackPlunder", subject) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `indirect fire and move after attacking are exact unconditional flags`() {
        for ((field, text) in listOf("rangeAttackIgnoreLos" to "Ranged attacks may be performed over obstacles",
            "candidateMoveAfterAttacking" to "Can move after attacking")) {
            assertEquals(field, true, value(field, text))
            assertEquals(field, false, value(field, "[+1] Movement"))
            rejected(field, "$text <when attacking>")
        }
        // Each flag is its own column.
        assertEquals(false, value("candidateMoveAfterAttacking", "Ranged attacks may be performed over obstacles"))
        assertEquals(false, value("rangeAttackIgnoreLos", "Can move after attacking"))
    }

    @Test
    fun `owned indirect fire reads the unit type and held promotion but not the civilization`() {
        val civ = game.addCiv("Ranged attacks may be performed over obstacles")
        val civUnit = game.addUnit("Warrior", civ, game.getTile(1, 0))
        assertEquals(false, (own("ownRangeAttackIgnoreLos", civUnit) as PromotionProjection.Value<*>).value)
        civUnit.promotions.addPromotion(game.createUnitPromotion("Ranged attacks may be performed over obstacles").name, isFree = true)
        assertEquals(true, (own("ownRangeAttackIgnoreLos", civUnit) as PromotionProjection.Value<*>).value)
        val base = game.createBaseUnit(game.createUnitType().name, "Ranged attacks may be performed over obstacles")
        base.movement = 2
        base.strength = 10
        val typed = game.addUnit(base.name, game.addCiv(), game.getTile(0, 1))
        assertEquals(true, (own("ownRangeAttackIgnoreLos", typed) as PromotionProjection.Value<*>).value)
        assertEquals(false, (own("ownRangeAttackIgnoreLos") as PromotionProjection.Value<*>).value)
        typed.promotions.addPromotion(game.createUnitPromotion("Ranged attacks may be performed over obstacles <when attacking>").name, isFree = true)
        assertTrue(own("ownRangeAttackIgnoreLos", typed) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `moves change is the unconditional movement amount with its sign`() {
        assertEquals(2, value("movesChange", "[+2] Movement"))
        assertEquals(-1, value("movesChange", "[-1] Movement"))
        assertEquals(3, value("movesChange", "[+2] Movement", "[+1] Movement"))
        assertEquals(0, value("movesChange", "[+4] Sight"))
        rejected("movesChange", "[+2] Movement <when [Embarked]>")
        rejected("movesChange", "[+1] Movement", "[+2] Movement <when attacking>")
        rejected("movesChange", "[invalid] Movement")
        assertTrue(own("movesChange") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `visibility change takes plain sight and leaves embarked sight to its unscored column`() {
        assertEquals(2, value("visibilityChange", "[+2] Sight"))
        assertEquals(-1, value("visibilityChange", "[-1] Sight"))
        assertEquals(0, value("visibilityChange", "[+3] Sight <when [Embarked]>"))
        assertEquals(1, value("visibilityChange", "[+1] Sight", "[+5] Sight <when [Embarked]>"))
        assertEquals(0, value("visibilityChange", "Can see over obstacles"))
        assertEquals(0, value("visibilityChange", "[+2] Movement"))
        rejected("visibilityChange", "[+2] Sight <when attacking>")
        rejected("visibilityChange", "[+1] Sight", "[+2] Sight <in [Hill] tiles>")
        rejected("visibilityChange", "[invalid] Sight")
        // The air recon flag is generated as +4 Sight with Can see over obstacles and is not a visibility change.
        rejected("visibilityChange", "[+4] Sight", "Can see over obstacles")
        assertEquals(0, value("visibilityChange", "[+4] Sight <when [Embarked]>", "Can see over obstacles"))
    }

    @Test
    fun `cargo change is only extra Aircraft capacity`() {
        assertEquals(1, value("cargoChange", "Can carry [1] extra [Aircraft] units"))
        assertEquals(3, value("cargoChange", "Can carry [1] extra [Aircraft] units", "Can carry [2] extra [Aircraft] units"))
        assertEquals(0, value("cargoChange", "[+1] Movement"))
        rejected("cargoChange", "Can carry [1] extra [Missile] units")
        rejected("cargoChange", "Can carry [1] extra [Aircraft] units", "Can carry [1] extra [Air] units")
        rejected("cargoChange", "Can carry [1] extra [Aircraft] units <when attacking>")
        rejected("cargoChange", "Can carry [2] [Aircraft] units")
        rejected("cargoChange", "Can carry [invalid] extra [Aircraft] units")
        assertTrue(own("cargoChange") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `full heal on pillage stays unavailable with its reason`() {
        val projected = PromotionProjectionCoverage.project(unit, game.createUnitPromotion("[+1] Movement"))
        for (field in listOf("healOnPillage", "ownHealOnPillage"))
            assertTrue(field, (projected.getValue(field) as PromotionProjection.Unprojectable).reason.contains("getPillageHealAmount"))
    }
}
