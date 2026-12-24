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
        // A swordsman (unit AI attack) fortifies: Shock = open attack and defense 15 + flavor x 2 each, Drill's rough terrain doubled.
        // Their uniques add the terms of Vox Populi's scorer the rows do not describe (offense 5, defense 3, city defense 0 taken as 1, mobile 0 as 1):
        // `[+10]% Strength` is 10 x (5 + 3 + 1) = 90 (CombatPercent), Shock's `[+5]% to Flank Attack bonuses` 5 x (3 + 5 + 1) x 0.5 x ((2 + moves) / 2) (V:CvUnit.cpp:32503-32515),
        // Drill's `[15]% less damage from cities` 15 x 3 x 5 x 0.25 = 56.25 (DamageReductionCityAssault)
        val swordsman = unit("Swordsman")
        assertValue(15 + 5 * 2 + 15 + 3 * 2 + 90 + 45, value(swordsman, "Shock I"), "Shock I")
        assertValue(15 * 2 + 5 * 2 + 15 * 2 + 3 * 2 + 146, value(swordsman, "Drill I"), "Drill I")
        // A horseman has no defensive bonus: the open terrain is doubled instead; with 4 moves the flank bonus is 22.5 x 3, the sum of the terms 157.5.
        // Its Mounted promotion makes it 33% weaker against cities, and the less damage from cities of Drill counts for 15 x 15 x 0.67 x 0.25 = 37.7: the terms 90 + 37.7 = 127.7
        val horseman = unit("Horseman", HexCoord(0, 1))
        assertValue(15 * 2 + 5 * 2 + 15 * 2 + 3 * 2 + 157, value(horseman, "Shock I"), "Shock I of a horseman")
        assertValue(15 + 5 * 2 + 15 + 3 * 2 + 127, value(horseman, "Drill I"), "Drill I of a horseman")
    }

    @Test
    fun `what the unit has makes the next tier worth more by twice its extra`() {
        val swordsman = unit("Swordsman")
        swordsman.promotions.addPromotion("Shock I", isFree = true)
        // 15 x (100 + 15 x 2) / 100 = 19 in both, open attack and open defense; and the flank bonus of the next tier counts the unit's own 5: 45 x 1.05 x 0.5 x 2 = 47.25 + 90
        assertValue(19 + 5 * 2 + 19 + 3 * 2 + 137, value(swordsman, "Shock II"), "Shock II")
    }

    @Test
    fun `ranged promotions need a ranged unit and use the ranged flavor`() {
        val archer = unit("Archer")
        // The row of AI.json (open 15 / rough 15, + ranged flavor x 2) plus the terms of Vox Populi's promotions, which the ruleset now has: Accuracy I has
        // `<vs units at or below half health>` +10: 10 x (defense 3 + 2 x offense 5) x 0.25 (a shooter) = 32.5; Barrage I `<vs units above half health>` +10:
        // 10 x (defense 3 + 2 x city defense 0 taken as 1) x 0.45 = 22.5 (the test of Vox Populi's terms below has them alone); both `<when making a ranged attack>` +10:
        // 10 x (5 + 3 + 1) x 0.7 = 63 (RangedAttackModifier, a term of any unit)
        assertValue(15 + 4 * 2 + 95, value(archer, "Accuracy I"), "Accuracy I")
        assertValue(15 * 2 + 4 * 2 + 85, value(archer, "Barrage I"), "Barrage I")
        val swordsman = unit("Swordsman", HexCoord(0, 1))
        // The row of AI.json rates nothing for a unit that cannot shoot; what stays are the health term, 10 x (3 + 2 x 5) x 0.4 for a melee unit, and the ranged attack's 63
        assertValue(52 + 63, value(swordsman, "Accuracy I"), "Accuracy I of a melee unit")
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
        // MaxHitPointsChange: a shooter half of 25 x (offense 5 + defense 3 + city defense 0 taken as 1, V:CvUnit.cpp:32156-32165), the others 25 x (2 x offense 5 + defense 3)
        assertValue(112, value(archer, hitPoints.name), "hit points, a shooter")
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
    fun `an artillery unit with Field II takes Field III and then Siege I`() {
        val catapult = unit("Catapult")
        for (name in listOf("Field I", "Field II")) catapult.promotions.addPromotion(name, isFree = true)
        // Field III: 10 x (5 + 3 + 1) x 0.7 = 63 for the ranged attack, (10 + the 20 it has) x 9 x 0.3 = 81 for the open terrain attack and
        // (10 + 20) x 9 x 0.35 = 94.5 for the open terrain ranged attack: 238.5; Splash I (see above) 135;
        // Siege I (Land) has the ranged attack 63 and 15% against cities: 15 x (3 x offense 5) x (100 + the 100 the catapult has) / 100 x 0.2 = 90 (V:CvUnit.cpp:32649-32664): 153
        assertValue(238, value(catapult, "Field III"), "Field III")
        assertValue(135, value(catapult, "Splash I"), "Splash I")
        assertValue(153, value(catapult, "Siege I (Land)"), "Siege I (Land)")
        catapult.promotions.XP = catapult.promotions.xpForNextNPromotions(2)
        PromotionAi.promoteUnits(civ)
        assertEquals(setOf("Field I", "Field II", "Field III", "Siege I (Land)"), catapult.promotions.promotions)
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
        // Drill I (222 with the strength and the less damage from cities of its uniques) first; then Drill II (19 x 2 + 10 + 19 x 2 + 6 and 90 + 15 x 15 x 1.15 x 0.25 = 154)
        // over Cover I (33 ranged defense, doubled for unit AI attack and again for a unit with 2 moves, + 3 x 2 = 138)
        assertEquals(setOf("Drill I", "Drill II"), swordsman.promotions.promotions)
        // it holds no Cover I: the ranged defense 33 of the row, doubled twice, and the defense flavor 3 x 2
        assertValue(33 * 2 * 2 + 3 * 2, value(swordsman, "Cover II"), "Cover II")
        assertEquals(0, swordsman.promotions.XP)
    }

    @Test
    fun `the domain strength of the Torpedo promotions is rated`() {
        // The Torpedo promotions of a submarine have no row; what they do is `+30% vs [Land] units` and `+30% vs [Water] units` when attacking, which the original scores
        // per domain (V:CvUnit.cpp:33370-33394): land 30 x (defense 3 + offense 5 + city defense 1) x 0.5 = 135, sea 30 x (defense 3 + 2 x naval 1) x 0.5 = 75. Targeting and Mobility are not a submarine's promotions in Vox Populi.
        game.setTileTerrain(HexCoord(2, 0), "Ocean")
        val submarine = unit("Submarine", HexCoord(2, 0))
        submarine.promotions.addPromotion("Torpedo I", isFree = true)
        assertValue(135 + 75, value(submarine, "Torpedo I"), "Torpedo I")
        assertValue(135 + 75, value(submarine, "Torpedo II"), "Torpedo II")
        assertValue(135 + 75, value(submarine, "Torpedo III"), "Torpedo III")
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
    fun `interception chance and dogfighting are rated`() {
        val fighter = unit("Fighter", HexCoord(0, 0))
        // Ace Pilot I is VP's PROMOTION_INTERCEPTION_1 (InterceptChanceChange 33 only): 33 x (2 x anti-air 1 + defense 3) = 165, x 2 for the 100% interception chance
        // of the fighter itself, x 0.2 x its interception range 8 (V:CvUnit.cpp:33051-33066)
        assertValue(165 * 2 * 8 / 5, value(fighter, "Ace Pilot I"), "Ace Pilot I")
        // 33 x 100 / 100 + air flavor x 2
        assertValue(33 + 2 * 2, value(fighter, "Dogfighting I"), "Dogfighting I")
    }

    private fun promotion(vararg uniques: String): String = game.createUnitPromotion(*uniques).name

    @Test
    fun `flank attack is rated by the amount, the unit's own flank bonus and its moves`() {
        // CvUnit::AI_promotionValue (V:CvUnit.cpp:32503-32515): amount x (defense 3 + offense 5 + mobile 0 taken as 1) x (100 + own) / 100 x 0.5 x ((2 + moves) / 2, integer)
        val flank = promotion("[+25]% to Flank Attack bonuses")
        val swordsman = unit("Swordsman")
        assertValue(225, value(swordsman, flank), "2 moves: 25 x 9 x 0.5 x 2")
        // a unit with 3 moves: (2 + 3) / 2 is 2, not 2.5 (that would be 281); with 4: 3
        assertValue(225, value(unit("Berserker", HexCoord(0, 1)), flank), "3 moves")
        assertValue(337, value(unit("Horseman", HexCoord(1, -1)), flank), "4 moves: 112.5 x 3")
        swordsman.promotions.addPromotion(promotion("[+10]% to Flank Attack bonuses"), isFree = true)
        assertValue(247, value(swordsman, flank), "with a flank bonus of 10: 225 x 1.1")
        // Sneak Attack has a row of AI.json for it (flank 50): (2 x offense 5 + mobile 0) x 2 moves x 50 / 100 = 10 and nothing from the original's term, which would be 450 more
        assertValue(10, value(unit("Swordsman", HexCoord(-1, 1)), "Sneak Attack"), "Sneak Attack")
        val constants = game.ruleset.modOptions.constants
        try {
            constants.promotionStrengthColumnsLikeVp = false
            assertEquals("the switch off: not read", 0, value(swordsman, flank))
        } finally {
            constants.promotionStrengthColumnsLikeVp = true
        }
    }

    @Test
    fun `strength modifiers are rated by the flavors, a shooter less than a melee unit for the attack`() {
        // offense 5, defense 3, city defense 1: 9 for the attack, 2 x 5 + 3 = 13 for the defense
        val archer = unit("Archer")
        val swordsman = unit("Swordsman", HexCoord(0, 1))
        val strength = promotion("[+10]% Strength")
        assertValue(90, value(swordsman, strength), "CombatPercent: 10 x 9")
        assertValue(90, value(archer, strength), "CombatPercent of a shooter")
        val attacking = promotion("[+20]% Strength <when attacking>")
        assertValue(72, value(swordsman, attacking), "AttackMod: 20 x 9 x 0.4")
        assertValue(126, value(archer, attacking), "AttackMod of a shooter: x 0.7")
        swordsman.promotions.addPromotion(promotion("[+10]% Strength <when attacking>"), isFree = true)
        assertValue(108, value(swordsman, attacking), "AttackMod with the unit's own 10: 30 x 9 x 0.4")
        val defending = promotion("[+25]% Strength <when defending>")
        assertValue(227, value(unit("Swordsman", HexCoord(1, -1)), defending), "DefenseMod: 25 x 13 x 0.7")
        assertValue(113, value(archer, defending), "DefenseMod of a shooter: x 0.35")
        val shooting = promotion("[+10]% Strength <when making a ranged attack>")
        assertValue(63, value(archer, shooting), "RangedAttackModifier: 10 x 9 x 0.7")
        assertValue(63, value(unit("Swordsman", HexCoord(-1, 1)), shooting), "RangedAttackModifier of a melee unit")
    }

    @Test
    fun `a column its row describes is rated by the row alone`() {
        val swordsman = unit("Swordsman")
        // Volley's row has the city attack 50 (50 + offense 5 x 2 + ranged 4 x 2 for a shooter = 68) and the attack against fortified units 50 (50 + 5 x 4 x 2 = 90);
        // the original's terms for them (city attack 50 x 15 x 0.2 = 150, fortified 50 x (2 x 4 + 5) x 0.3 = 195) are not added
        assertValue(158, value(unit("Archer", HexCoord(0, 1)), "Volley"), "Volley")
        // Anti-Armor I: the row's class modifier 25 for UNITCOMBAT_ARMOR (25 x 30 / 50 for unit AI attack) stands for the class term, 25 x 11 x 0.15 + 25 x 13 x 0.15
        assertValue(15, value(swordsman, "Anti-Armor I"), "Anti-Armor I")
        // Formation I: its row has the class modifier of mounted units (33 x 30 / 50 = 19), not the open terrain defense 15, which is 15 x 13 x 0.3 = 58.5
        assertValue(58 + 19, value(swordsman, "Formation I"), "Formation I")
        // Targeting I: the row has the domain modifier of the sea 15; the land's 10 is the original's 10 x (3 + 5 + 1) x 0.5 = 45, and the half health term 10 x 13 x 0.4 = 52
        assertValue(15 + 45 + 52, value(swordsman, "Targeting I"), "Targeting I")
        // Altitude Training: the row has the strength in hills (attack 10 + 5 x 2 doubled for unit AI attack, defense 10 + 3 x 2 = 56) but not the double movement in them: 3 x 8 = 24
        assertValue(56 + 24, value(swordsman, "Altitude Training"), "Altitude Training")
        // Armor Plating I: the row's defense modifier 25 + defense 3 x 2 stands for `[+25]% Strength <when defending>`, which the original scores as 25 x 13 x 0.4 = 130 again
        assertValue(25 + 3 * 2, value(swordsman, "Armor Plating I"), "Armor Plating I")
        // Extended Range: the row's range (200 for a shooter) stands for `[+1] Range`, which is 1 x (3 x ranged 4) x 100 / range 2 = 600 in the original;
        // its `[-20]% Strength <when making a ranged attack>` is -20 x (5 + 3 + 1) x 0.7 = -126
        assertValue(200 - 126, value(unit("Archer", HexCoord(-1, 1)), "Extended Range"), "Extended Range")
        // Scouting I: the row's sight 1 x (10 + recon 0 x 2) stands for `[+1] Sight`, which is 15 (see below) in the original
        assertValue(10, value(swordsman, "Scouting I"), "Scouting I")
        // Woodsman: the row's double movement in jungle and forest (3 x (offense 5 + mobile 0) each for unit AI attack) stands for the two uniques, 24 each in the original;
        // `[+10]% Strength <when fighting from rough ground>` is 10 x (5 + 2 x 3) x 0.3 = 33 (the rough-from term of [PromotionAi])
        assertValue(30 + 33, value(swordsman, "Woodsman"), "Woodsman")
    }

    @Test
    fun `what a unit heals and what killing heals it are rated by its health`() {
        val swordsman = unit("Swordsman")
        val heals = promotion("Heals [10] damage if it kills a unit")
        // HPHealedIfDefeatEnemy (V:CvUnit.cpp:32562-32571): (10 + own) x (offense 5 + 2 x defense 3) x 1.5 x (0.5 + 0.5 x damage / max hit points)
        assertValue(82, value(swordsman, heals), "not damaged: 165 x 0.5")
        swordsman.health = 50
        assertValue(123, value(swordsman, heals), "half damaged: 165 x 0.75")
        swordsman.health = 100
        swordsman.promotions.addPromotion(promotion("[+10]% Strength <vs units at or below half health>"), isFree = true)
        assertValue(165, value(swordsman, heals), "with the unit's own strength at or below half health: (10 + 10) x 11 x 1.5 x 0.5")

        val sameTile = promotion("Units on this tile heal [5] HP when healing")
        val flat = promotion("[10] HP healed per turn from VP promotion")
        val pillage = promotion("No movement cost to pillage")
        val healthy = unit("Swordsman", HexCoord(0, 1))
        // x (0.7 + 0.3 x damage / max hit points): 5 x (naval 1 + offense 5 + defense 3) = 45; 10 x 2 x (5 + 1 + 3) x 5 = 900
        assertValue(31, value(healthy, sameTile), "heal on the tile: 45 x 0.7")
        assertValue(630, value(healthy, flat), "flat heal: 900 x 0.7")
        // (offense 5 + 2 x mobile 1) x 8 x health factor; (2 x offense 5 + mobile 1) x (0.2 + 0.8 x damage / max hit points) x 25
        assertValue(39, value(healthy, pillage), "free pillage: 56 x 0.7")
        // Longboat is the one carrier of the full heal on pillage (a promotion without the identity of VP's is not projected): + 11 x 0.2 x 25 = 55
        assertValue(39 + 55, value(healthy, "Longboat"), "Longboat has both")
        healthy.health = 50
        assertValue(38, value(healthy, sameTile), "45 x 0.85")
        assertValue(765, value(healthy, flat), "900 x 0.85")
        assertValue(47, value(healthy, pillage), "56 x 0.85")
        assertValue(47 + 165, value(healthy, "Longboat"), "Longboat: 56 x 0.85 and 11 x 0.6 x 25")
    }

    @Test
    fun `withdrawal, city attack, extra attacks and range are rated for the kind of unit`() {
        val swordsman = unit("Swordsman")
        val archer = unit("Archer", HexCoord(0, 1))
        val withdraws = promotion("Withdraws before melee combat <with [80]% chance>")
        // ExtraWithdrawal (V:CvUnit.cpp:32586-32597): (80 + (-2 x own defense modifier)) x (2 x mobile 1 + defense 3) x 0.2, twice for a shooter
        assertValue(80, value(swordsman, withdraws), "withdrawal")
        assertValue(160, value(archer, withdraws), "withdrawal of a shooter")
        swordsman.promotions.addPromotion(promotion("[+10]% Strength <when defending>"), isFree = true)
        assertValue(60, value(swordsman, withdraws), "a unit with defense 10 is the less likely to need it: (80 - 20) x 5 x 0.2")

        val cities = promotion("[+50]% Strength <vs cities> <when attacking>")
        assertValue(150, value(unit("Swordsman", HexCoord(1, -1)), cities), "CityAttack: 50 x (3 x offense 5) x 0.2")
        val twice = unit("Swordsman", HexCoord(2, -1))
        twice.promotions.addPromotion(promotion("[1] additional attacks per turn"), isFree = true)
        assertValue(300, value(twice, cities), "CityAttack is multiplied by the attacks of the unit")
        val attacks = promotion("[1] additional attacks per turn")
        // ExtraAttacks x (2 x offense 5 + defense 3) x 10 x 2 moves; a shooter 1 x (5 + 3 + 1) x 20 x 2 moves
        assertValue(260, value(unit("Swordsman", HexCoord(-1, 1)), attacks), "extra attack")
        assertValue(360, value(archer, attacks), "extra attack of a shooter")
        val range = promotion("[+1] Range")
        assertValue(600, value(archer, range), "RangeChange: 1 x (3 x ranged 4) x 100 / range 2")
        assertEquals("only a shooter has a use for range", 0, value(unit("Swordsman", HexCoord(-1, 0)), range))
    }

    @Test
    fun `sight, cargo, supply and the lands a unit fights in are rated`() {
        val swordsman = unit("Swordsman")
        assertValue(15, value(swordsman, promotion("[+1] Sight")), "VisibilityChange: 1 x (2 x recon 1 + naval recon 1) x 5")
        assertValue(140, value(swordsman, promotion("Can carry [1] extra [Aircraft] units")), "CargoChange: 1 x (2 x mobile 1 + offense 5) x 20")
        assertValue(55, value(swordsman, "Conscript"), "NoSupply: (naval 1 + 2 x offense 5) x 5")
        // OutsideFriendlyLands 20 x (mobile 1 + 2 x offense 5) x 0.7
        assertValue(154, value(swordsman, "Foreign Lands"), "Foreign Lands")
        assertValue(37, value(swordsman, promotion("[+25]% Strength <when fighting in [Friendly Land] tiles>")), "friendly lands: 25 x (defense 3 + 2 x city defense 1) x 0.3")
        assertValue(18, value(swordsman, "Home Sweet Home"), "capital defense: 30 x (3 x city defense 1) x 0.2")
        // nearby enemies: -10 x (5 + 3 + 1) x 2, and the range 1 x (offense 5 + 2 x ranged 4) x 20
        assertValue(-180 + 260, value(swordsman, "Haka War Dance"), "Haka War Dance")
        // Open Terrain: attack 30 x (5 + 3 + mobile 1) x 0.3 and defense 30 x 13 x 0.3
        assertValue(81 + 117, value(swordsman, "Open Terrain"), "Open Terrain")
        val constants = game.ruleset.modOptions.constants
        try {
            constants.promotionTerritoryCombatLikeVp = false
            assertEquals("the switch off: not read", 0, value(swordsman, "Foreign Lands"))
        } finally {
            constants.promotionTerritoryCombatLikeVp = true
        }
    }

    @Test
    fun `strength against a class or domain and on a terrain or feature is rated by the entry`() {
        val swordsman = unit("Swordsman")
        val archer = unit("Archer", HexCoord(0, 1))
        val armored = promotion("[+25]% Strength <vs [Armored] units>")
        // for a class the attack counts 25 x (2 x offense 5 + defense 3) x 0.15 and the defense 25 x (5 + 2 x 3) x 0.15, a shooter x 0.6
        assertValue(90, value(swordsman, armored), "class: 48.75 + 41.25")
        assertValue(54, value(archer, armored), "class of a shooter")
        // domains: 10 x (defense 3 + offense 5 + city defense 1) x 0.5 for land and 10 x (defense 3 + 2 x naval 1) x 0.5 for water
        assertValue(45, value(swordsman, promotion("[+10]% Strength <vs [Land] units> <when attacking>")), "land")
        assertValue(25, value(swordsman, promotion("[+10]% Strength <vs [Water] units> <when attacking>")), "water")
        // terrains: double movement 3 x 8; features: 33 x 9 x 0.2 for the attack and 33 x 13 x 0.2 for the defense
        assertValue(24, value(swordsman, promotion("Double movement in [Hill]")), "double movement in hills")
        assertValue(145, value(swordsman, promotion("[+33]% Strength <when fighting in [Forest] tiles>")), "forest")
        // what [PromotionAi]'s terrain movement block scores is not scored again: ignoring the cost of forests is (2 x mobile 1 + recon 1) x 8
        assertValue(24, value(swordsman, promotion("Ignores terrain cost in [Forest] tiles")), "ignoring the cost of forests")
    }
}
