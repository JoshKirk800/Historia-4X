package com.unciv.models.ruleset

import com.unciv.logic.map.HexCoord
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Which promotions a unit may take follows VP UnitPromotions_UnitCombats by the unit's combat class (V:CvGameCoreUtils.cpp:847-863), not by its Historia unit type */
@RunWith(BaseTestRunner::class)
class PromotionEligibilityTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }
    private val civ = game.addCiv()
    private var next = 0

    private fun unitOf(combatClass: String, unitType: String): MapUnit {
        val base = game.ruleset.units.values.first { it.vpCombatClass == combatClass && it.unitType == unitType }
        val tile = HexCoord(next++ - 3, 0)
        if (base.isWaterUnit) game.setTileTerrain(tile, "Coast")
        return game.addUnit(base.name, civ, game.getTile(tile))
    }

    private fun MapUnit.canTake(promotion: String) = promotions.isApplicableToUnit(game.ruleset.unitPromotions.getValue(promotion))

    @Test fun `an archer takes Accuracy whether it is an archer or a horse archer, and a catapult or a swordsman does not`() {
        val archer = unitOf("UNITCOMBAT_ARCHER", "Archery")
        val horseArcher = unitOf("UNITCOMBAT_ARCHER", "Mounted")
        val catapult = unitOf("UNITCOMBAT_SIEGE", "Siege")
        val swordsman = unitOf("UNITCOMBAT_MELEE", "Sword")
        for (unit in listOf(archer, horseArcher)) assertTrue(unit.name, unit.canTake("Accuracy I"))
        for (unit in listOf(catapult, swordsman)) assertFalse(unit.name, unit.canTake("Accuracy I"))
    }

    @Test fun `units of one Historia unit type take the promotions of their own combat class`() {
        val knight = unitOf("UNITCOMBAT_MOUNTED", "Mounted")
        val horseArcher = unitOf("UNITCOMBAT_ARCHER", "Mounted")
        assertTrue(knight.canTake("Charge I"))
        assertFalse(horseArcher.canTake("Charge I"))
        assertFalse(knight.canTake("Accuracy I"))
        assertTrue(horseArcher.canTake("Accuracy I"))
    }

    @Test fun `no ship but a ranged one takes Targeting and no submarine takes Mobility Sentry or Targeting`() {
        val submarine = unitOf("UNITCOMBAT_SUBMARINE", "Submarine")
        val ranged = unitOf("UNITCOMBAT_NAVALRANGED", "Ranged Water")
        val melee = unitOf("UNITCOMBAT_NAVALMELEE", "Melee Water")
        for (promotion in listOf("Mobility", "Sentry", "Targeting I")) assertFalse(promotion, submarine.canTake(promotion))
        assertTrue(ranged.canTake("Targeting I"))
        assertFalse(melee.canTake("Targeting I"))
        assertTrue(melee.canTake("Blitz"))
        assertFalse(melee.canTake("Landing Party"))
    }

    @Test fun `a naval melee ship that has Boarding Party III is offered Blitz`() {
        val melee = unitOf("UNITCOMBAT_NAVALMELEE", "Melee Water")
        assertFalse(melee.promotions.getAvailablePromotions().any { it.name == "Blitz" })
        melee.promotions.addPromotion("Boarding Party III", isFree = true)
        assertTrue(melee.promotions.getAvailablePromotions().any { it.name == "Blitz" })
    }

    @Test fun `a promotion a unit already holds or was given free stays whatever its class`() {
        val swordsman = unitOf("UNITCOMBAT_MELEE", "Sword")
        assertFalse(swordsman.canTake("Accuracy I"))
        swordsman.promotions.addPromotion("Accuracy I", isFree = true)
        assertTrue("Accuracy I" in swordsman.promotions.promotions)
        assertTrue(swordsman.promotions.getPromotionTreeCandidates().any { it.promotion.name == "Accuracy I" })
        assertFalse(swordsman.promotions.getAvailablePromotions().any { it.name == "Accuracy I" })
        // the promotion the unit took before its class lost it keeps its effect
        assertEquals(1, swordsman.promotions.promotions.count { it == "Accuracy I" })
    }

    @Test fun `a unit whose combat class is not verified keeps the unit type rule`() {
        val swordsman = unitOf("UNITCOMBAT_MELEE", "Sword")
        val verified = swordsman.baseUnit.vpCombatClass
        try {
            swordsman.baseUnit.vpCombatClass = null
            assertTrue(swordsman.canTake("Shock I"))
            assertFalse(swordsman.canTake("Accuracy I"))
        } finally {
            swordsman.baseUnit.vpCombatClass = verified   // the ruleset is shared with the other tests
        }
    }

    @Test fun `a promotion VP does not list for any combat class is decided by the unit type as before`() {
        val promotion = game.ruleset.unitPromotions.getValue("Heal Instantly")
        assertEquals(null, promotion.vpUnitCombats)
        assertTrue(unitOf("UNITCOMBAT_MELEE", "Sword").promotions.isApplicableToUnit(promotion))
    }

    @Test fun `a civilian listed by name takes a promotion that also lists combat classes`() {
        val worker = game.addUnit("Worker", civ, game.getTile(HexCoord(0, 2)))
        val promotion = game.createUnitPromotion().apply { vpUnitCombats = listOf("UNITCOMBAT_MELEE"); unitTypes = listOf("Worker") }
        assertTrue(game.ruleset.modOptions.constants.civilianPromotionApplicabilityLikeVp)
        assertTrue(worker.promotions.isApplicableToUnit(promotion))
        promotion.unitTypes = listOf("Settler")
        assertFalse(worker.promotions.isApplicableToUnit(promotion))
    }

    private fun links(lines: List<com.unciv.ui.screens.civilopediascreen.FormattedLine>) = lines.mapNotNull { it.link }.toSet()

    @Test fun `the Civilopedia page of a promotion with combat classes names the units that can take it`() {
        val ruleset = game.ruleset
        val accuracy = links(ruleset.unitPromotions.getValue("Accuracy I").getCivilopediaTextLines(ruleset))
        for (unit in listOf("Archer", "Chariot Archer")) assertTrue(unit, "Unit/$unit" in accuracy)
        for (unit in listOf("Catapult", "Knight", "Swordsman")) assertFalse(unit, "Unit/$unit" in accuracy)
        assertTrue("no unit type is claimed", accuracy.none { it.startsWith("UnitType/") })
        // a promotion without combat classes lists its unit types as before
        val heal = links(ruleset.unitPromotions.getValue("Heal Instantly").getCivilopediaTextLines(ruleset))
        assertTrue("UnitType/Sword" in heal)
    }

    @Test fun `the unit type page lists the promotions a unit of the type can take`() {
        val ruleset = game.ruleset
        fun promotionsOnPage(unitType: String) = ruleset.unitTypes.getValue(unitType).getCivilopediaTextLines(ruleset).map { it.text }
        assertFalse("Accuracy I" in promotionsOnPage("Siege"))
        assertTrue("Accuracy I" in promotionsOnPage("Archery"))
        // the Mounted type holds the horse archers and the knights
        assertTrue("Accuracy I" in promotionsOnPage("Mounted"))
        assertTrue("Charge I" in promotionsOnPage("Mounted"))
        assertFalse("Charge I" in promotionsOnPage("Archery"))
    }
}
