package com.unciv.logic.automation.unit

import com.unciv.logic.automation.civilization.NextTurnAutomation
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.HexCoord
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.ai.Flavor
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import com.unciv.view.GameView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/**
 *  Decision-level checks of CvPlayerAI::AI_doTurnUnitsPost / CvUnit::AI_promote / CvUnit::AI_promotionValue (PromotionAi.kt) against the
 *  DLL formulas with the BNW XML values (Shock 15/15 open, Drill 15/15 rough, Accuracy 15 open ranged, Barrage 15 rough ranged, ...).
 *  The rating adds a roll of 0 to 14 to every positive value, so values are checked as the formula up to 14 more.
 */
@RunWith(GdxTestRunner::class)
class PromotionAiTests {
    private lateinit var game: TestGame
    private lateinit var civ: Civilization

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(5)
        // These checks read the legacy rating and its fixed roll; the VP selector the ruleset ships is tested in PromotionSelectorVpTests and PromotionSelectorLiveTests
        game.ruleset.modOptions.constants.promotionChoiceLikeVp = false
        civ = game.addCiv()
        for (flavor in Flavor.entries) civ.ai.setPersonalityFlavor(flavor, 0)
        civ.ai.setPersonalityFlavor(Flavor.Offense, 5)
        civ.ai.setPersonalityFlavor(Flavor.Defense, 3)
        civ.ai.setPersonalityFlavor(Flavor.Ranged, 4)
        civ.ai.setPersonalityFlavor(Flavor.Air, 2)
        game.addCity(civ, game.getTile(HexCoord(0, 0)))
    }

    private fun unit(name: String, at: HexCoord = HexCoord(1, 0)): MapUnit = game.addUnit(name, civ, game.getTile(at))

    private fun value(unit: MapUnit, promotion: String): Int =
        PromotionAi.promotionValue(unit, game.ruleset.unitPromotions[promotion]!!, Random(7))

    private fun assertValue(formula: Int, actual: Int, message: String) =
        assertTrue("$message: $formula to ${formula + 14}, was $actual", actual in formula..formula + 14)

    @Test
    fun `open and rough terrain promotions follow the unit's defensive bonus`() {
        // A swordsman (unit AI attack) fortifies: Shock = open attack and defense 15 + flavor x 2 each, Drill's rough terrain doubled
        val swordsman = unit("Swordsman")
        assertValue(15 + 5 * 2 + 15 + 3 * 2, value(swordsman, "Shock I"), "Shock I")
        assertValue(15 * 2 + 5 * 2 + 15 * 2 + 3 * 2, value(swordsman, "Drill I"), "Drill I")
        // A horseman has no defensive bonus: the open terrain is doubled instead
        val horseman = unit("Horseman", HexCoord(0, 1))
        assertValue(15 * 2 + 5 * 2 + 15 * 2 + 3 * 2, value(horseman, "Shock I"), "Shock I of a horseman")
        assertValue(15 + 5 * 2 + 15 + 3 * 2, value(horseman, "Drill I"), "Drill I of a horseman")
    }

    @Test
    fun `what the unit has makes the next tier worth more by twice its extra`() {
        val swordsman = unit("Swordsman")
        swordsman.promotions.addPromotion("Shock I", isFree = true)
        // 15 x (100 + 15 x 2) / 100 = 19 in both, open attack and open defense
        assertValue(19 + 5 * 2 + 19 + 3 * 2, value(swordsman, "Shock II"), "Shock II")
    }

    @Test
    fun `ranged promotions need a ranged unit and use the ranged flavor`() {
        val archer = unit("Archer")
        // The row of AI.json (open 15 / rough 15, + ranged flavor x 2) plus the term of Vox Populi's promotions, which the ruleset now has: Accuracy I has
        // `<vs units at or below half health>` +10: 10 x (defense 3 + 2 x offense 5) x 0.25 (a shooter) = 32; Barrage I `<vs units above half health>` +10:
        // 10 x (defense 3 + 2 x city defense 0) x 0.45 = 13 (the test of Vox Populi's terms below has them alone)
        assertValue(15 + 4 * 2 + 32, value(archer, "Accuracy I"), "Accuracy I")
        assertValue(15 * 2 + 4 * 2 + 13, value(archer, "Barrage I"), "Barrage I")
        val swordsman = unit("Swordsman", HexCoord(0, 1))
        // The row of AI.json rates nothing for a unit that cannot shoot; what stays is the health term, 10 x (3 + 2 x 5) x 0.4 for a melee unit
        assertValue(52, value(swordsman, "Accuracy I"), "Accuracy I of a melee unit")
    }

    @Test
    fun `Vox Populi's terms rate what the uniques of a promotion do, those with a switch only while it is on`() {
        // CvUnit::AI_promotionValue (VP 5.4.8) for promotions with no row in AI.json: only the terms of PromotionAi.vpUniqueValue
        val belowHalf = game.createUnitPromotion("[+10]% Strength <vs units at or below half health>")
        val archer = unit("Archer")
        val swordsman = unit("Swordsman", HexCoord(0, 1))
        // AttackBelowEqual50HealthMod x (defense 3 + 2 x offense 5) x 0.25 for a shooter, 0.4 for the others
        assertValue(32, value(archer, belowHalf.name), "below half health, a shooter")
        assertValue(52, value(swordsman, belowHalf.name), "below half health")

        val hitPoints = game.createUnitPromotion("[+25] maximum hit points")
        // MaxHitPointsChange: a shooter half of 25 x (offense 5 + defense 3 + city defense 0), the others 25 x (2 x offense 5 + defense 3)
        assertValue(100, value(archer, hitPoints.name), "hit points, a shooter")
        assertValue(325, value(swordsman, hitPoints.name), "hit points")
        game.ruleset.modOptions.constants.unitMaxHitPointsLikeVp = false
        assertEquals("the switch off: not read", 0, value(swordsman, hitPoints.name))
    }

    @Test
    fun `rough-from strength contributes to promotion selection only while enabled`() {
        val subject = unit("Swordsman")
        val rough = game.createUnitPromotion("[+10]% Strength <when fighting from rough ground>")
        val constants = game.ruleset.modOptions.constants
        val old = constants.promotionRoughFromLikeVp
        try {
            constants.promotionRoughFromLikeVp = false
            assertEquals(0, value(subject, rough.name))
            constants.promotionRoughFromLikeVp = true
            // 10 x (offense 5 + 2 x defense 3) x 0.3 = 33, plus the selection roll.
            assertValue(33, value(subject, rough.name), "rough-from strength")
            subject.promotions.addPromotion(rough.name, isFree = true)
            assertValue(66, value(subject, rough.name), "including the unit's existing rough-from strength")
        } finally {
            constants.promotionRoughFromLikeVp = old
        }
    }

    @Test
    fun `plague transfers and blocked promotions use VP flavors only while enabled`() {
        val transfer = game.createUnitPromotion(
            "Inflicts VP plague [Boarded I] on [Water] units with a [100]% chance",
            "Inflicts VP plague [Boarded II] on [Water] units with a [50]% chance")
        val blocker = game.createUnitPromotion("Blocks VP promotion [Boarded I]", "Blocks VP promotion [Boarded II]")
        val ship = unit("Swordsman")
        val constants = game.ruleset.modOptions.constants
        val old = constants.plagueLikeVp
        try {
            constants.plagueLikeVp = false
            assertEquals(0, value(ship, transfer.name))
            assertEquals(0, value(ship, blocker.name))
            constants.plagueLikeVp = true
            // offense 5, defense 3, city defense clamped 0 -> 1: 150 * 9 * 0.08 = 108
            assertValue(108, value(ship, transfer.name), "two transfer rows")
            // (2*5 + 3) * 2 blocks * 4 = 104
            assertValue(104, value(ship, blocker.name), "two blocked promotions")
            civ.ai.setPersonalityFlavor(Flavor.Offense, 30)
            civ.ai.setPersonalityFlavor(Flavor.Defense, 0)
            assertValue(150 * (20 + 1 + 1) * 8 / 100, value(ship, transfer.name), "clamped transfer flavors")
        } finally {
            constants.plagueLikeVp = old
        }
    }

    @Test
    fun `splash damage is rated by the sum of the candidate and the unit's own, with the flavors clamped to 1 to 20`() {
        // CvUnit::AI_promotionValue (V:CvUnit.cpp:32752-32770). Offense 5, defense 3, city defense 0 (taken as 1).
        // A shooter: (5 + own) x (5 + 3 + 1) x 1.5 x range 2; the others: (5 + own) x (2 x 5 + 3) x 1.5
        val catapult = unit("Catapult")
        assertEquals(2, catapult.getRange())
        assertValue(135, value(catapult, "Splash I"), "Splash I of a shooter")
        catapult.promotions.addPromotion("Splash I", isFree = true)
        assertValue(270, value(catapult, "Splash II"), "Splash II of a shooter with Splash I")
        val swordsman = unit("Swordsman", HexCoord(0, 1))
        assertValue(97, value(swordsman, "Splash I"), "Splash I of a melee unit")
        // range(flavor, 1, 20): offense 30 is 20, defense 0 is 1
        civ.ai.setPersonalityFlavor(Flavor.Offense, 30)
        civ.ai.setPersonalityFlavor(Flavor.Defense, 0)
        val clamped = unit("Catapult", HexCoord(1, -1))
        assertValue(5 * (20 + 1 + 1) * 3 / 2 * 2, value(clamped, "Splash I"), "flavors clamped")
        game.ruleset.modOptions.constants.splashDamageLikeVp = false
        assertEquals("the switch off: not read", 0, value(catapult, "Splash II"))
    }

    @Test
    fun `AOE damage on kill is rated by the amount and the unit's own strength against wounded units, with the flavors clamped to 1 to 20`() {
        // CvUnit::AI_promotionValue (V:CvUnit.cpp:32576-32584): (amount + getExtraAttackBelowHealthMod) x (2 offense + mobile). Offense 5, mobile 0 (taken as 1).
        val swordsman = unit("Swordsman")
        assertValue(15 * (2 * 5 + 1), value(swordsman, "Grenadier"), "Grenadier")
        civ.ai.setPersonalityFlavor(Flavor.Mobile, 3)
        assertValue(15 * (2 * 5 + 3), value(swordsman, "Grenadier"), "offense counts twice, mobile once")
        val wounded = game.createUnitPromotion("[+10]% Strength <vs units at or below half health>")
        swordsman.promotions.addPromotion(wounded.name, isFree = true)
        assertValue((15 + 10) * (2 * 5 + 3), value(swordsman, "Grenadier"), "the unit's own strength against wounded units adds to the amount")
        civ.ai.setPersonalityFlavor(Flavor.Offense, 30)
        civ.ai.setPersonalityFlavor(Flavor.Mobile, 40)
        assertValue((15 + 10) * (2 * 20 + 20), value(swordsman, "Grenadier"), "flavors clamped")
        game.ruleset.modOptions.constants.aoeDamageOnKillLikeVp = false
        assertEquals("the switch off: not read", 0, value(swordsman, "Grenadier"))
    }

    @Test
    fun `an artillery unit with Field II takes Splash I as the best promotion`() {
        val catapult = unit("Catapult")
        for (name in listOf("Field I", "Field II")) catapult.promotions.addPromotion(name, isFree = true)
        catapult.promotions.XP = catapult.promotions.xpForNextNPromotions(1)
        PromotionAi.promoteUnits(civ)
        assertEquals(setOf("Field I", "Field II", "Splash I"), catapult.promotions.promotions)
    }

    @Test
    fun `a heal is rated only for a unit that has lost half its health`() {
        val swordsman = unit("Swordsman")
        assertEquals("not damaged: not a promotion it can take", 0, value(swordsman, "Heal Instantly"))
        swordsman.health = 55
        assertEquals("damaged less than half", 0, value(swordsman, "Heal Instantly"))
        swordsman.health = 50
        assertValue(1000, value(swordsman, "Heal Instantly"), "half health")
    }

    @Test
    fun `a unit takes the best promotion and again while it has the experience`() {
        val swordsman = unit("Swordsman")
        swordsman.promotions.XP = swordsman.promotions.xpForNextNPromotions(2)
        PromotionAi.promoteUnits(civ)
        // Drill I (rough terrain doubled) first; then Cover I: 33 ranged defense, doubled for unit AI attack and again for a unit with 2 moves, + 3 x 2
        assertEquals(setOf("Drill I", "Cover I"), swordsman.promotions.promotions)
        // 33 x (100 + 33 x 2) / 100 = 54 for the next tier, doubled twice
        assertValue(54 * 2 * 2 + 3 * 2, value(swordsman, "Cover II"), "Cover II")
        assertEquals(0, swordsman.promotions.XP)
    }

    @Test
    fun `a promotion the original rates nothing of is not taken`() {
        // A submarine that has Torpedo I may take Torpedo II or III (plain attack bonuses Historia's rating does not read). In Vox Populi's promotions neither
        // Targeting nor Mobility nor Sentry is a submarine's
        game.setTileTerrain(HexCoord(2, 0), "Ocean")
        val submarine = unit("Submarine", HexCoord(2, 0))
        submarine.promotions.addPromotion("Torpedo I", isFree = true)
        assertEquals(0, value(submarine, "Torpedo I"))
        assertEquals(0, value(submarine, "Torpedo II"))
        assertEquals(0, value(submarine, "Torpedo III"))
        submarine.promotions.XP = 1000
        NextTurnAutomation.applyPromotions(GameView(game.gameInfo, civ).getMapUnitView(submarine))
        assertTrue(submarine.promotions.promotions.none { it.startsWith("Torpedo") && it != "Torpedo I" || it == "Mobility" })
    }

    @Test
    fun `a damaged unit heals instead of promoting only when half its health is gone`() {
        val swordsman = unit("Swordsman")
        swordsman.promotions.XP = 10
        swordsman.health = 55
        NextTurnAutomation.applyPromotions(GameView(game.gameInfo, civ).getMapUnitView(swordsman))
        assertEquals("not worth a heal yet: Drill I", true, "Drill I" in swordsman.promotions.promotions)
        assertEquals(55, swordsman.health)

        val hurt = unit("Swordsman", HexCoord(0, 1))
        hurt.promotions.XP = 10
        hurt.health = 40
        NextTurnAutomation.applyPromotions(GameView(game.gameInfo, civ).getMapUnitView(hurt))
        assertEquals(90, hurt.health)
        assertTrue(hurt.promotions.promotions.isEmpty())
    }

    @Test
    fun `interception chance is not rated and dogfighting is`() {
        val fighter = unit("Fighter", HexCoord(0, 0))
        // Ace Pilot I is VP's PROMOTION_INTERCEPTION_1 (InterceptChanceChange 33 only): CvUnit::AI_promotionValue (CvUnit.cpp:32133) reads no interception column of it
        assertEquals(0, value(fighter, "Ace Pilot I"))
        // 33 x 100 / 100 + air flavor x 2
        assertValue(33 + 2 * 2, value(fighter, "Dogfighting I"), "Dogfighting I")
    }
}
