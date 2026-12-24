package com.unciv.models.ruleset

import com.unciv.logic.BackwardCompatibility
import com.unciv.logic.automation.unit.PromotionSelectorVp
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A promotion's prerequisites are VP's columns PromotionPrereq and PromotionPrereqOr1..9 (V:CvUnit.cpp:27415 CvUnit::canAcquirePromotion: the unit must hold
 * the AND one and at least one OR one), and its TechPrereq is a technology the civilization must have. The expected sets below are read off
 * `UnitPromotions` of ref/db/vp.sqlite, not taken from the ruleset.
 */
@RunWith(BaseTestRunner::class)
class PromotionPrerequisiteTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }
    private val civ = game.addCiv()
    private var next = 0
    private val promotions get() = game.ruleset.unitPromotions

    private fun unitOf(combatClass: String, unitType: String): MapUnit {
        val base = game.ruleset.units.values.first { it.vpCombatClass == combatClass && it.unitType == unitType }
        val tile = com.unciv.logic.map.HexCoord(if (base.isAirUnit()) 3 else next++ - 3, 0)
        if (base.isWaterUnit) game.setTileTerrain(tile, "Coast")
        if (base.isAirUnit() && game.getTile(tile).getCity() == null) game.addCity(civ, game.getTile(tile))
        return game.addUnit(base.name, civ, game.getTile(tile))
    }

    private fun MapUnit.offered(promotion: String) = promotions.getAvailablePromotions().any { it.name == promotion }
    private fun MapUnit.give(vararg names: String) = names.forEach { promotions.addPromotion(it, isFree = true) }

    @Test
    fun `the promotions VP gives a second or third way in list it`() {
        val expected = mapOf(
            "Charge II" to setOf("Charge I"),
            "Charge I" to setOf("Shock II"),
            "Woodsman" to setOf("Shock I", "Drill II", "Buffalo Horns"),
            "Amphibious" to setOf("Shock I", "Drill II"),
            "Ambush I" to setOf("Shock III", "Drill III", "Buffalo Loins"),
            "Hull III" to setOf("Hull II"),
            "Blockade" to setOf("Hull III"),
            "Torpedo III" to setOf("Torpedo II"),
            "Periscope Depth" to setOf("Torpedo III"),
            "Ace Pilot II" to setOf("Ace Pilot I"),
            "Ace Pilot IV" to setOf("Ace Pilot III"),
            "Operational Range" to setOf("Ace Pilot III", "Dogfighting III", "Siege III"),
            "Mobility" to setOf("Shock III", "Drill III", "Targeting II", "Bombardment II", "Flight Deck II", "Armor Plating II", "Buffalo Loins"),
            "Cover I" to setOf("Shock II", "Drill I", "Barrage II", "Accuracy I", "Hull I"),
            "Supply" to setOf("Targeting III", "Bombardment III", "Torpedo I", "Flight Deck III", "Armor Plating III", "Boarding Party III"),
            "Mobility I" to setOf("Hovering Unit"),
            "Anti-Armor I" to setOf("Hovering Unit"),
        )
        for ((name, prerequisites) in expected) {
            val actual = promotions.getValue(name).prerequisites
            assertEquals(name, prerequisites, actual.toSet())
            assertEquals("$name lists no prerequisite twice", actual.size, actual.toSet().size)
        }
    }

    @Test
    fun `no promotion needs itself, directly or through the others`() {
        for (start in promotions.values) {
            val seen = HashSet<String>()
            val open = ArrayDeque(start.prerequisites)
            while (open.isNotEmpty()) {
                val name = open.removeFirst()
                assertFalse("${start.name} is its own prerequisite", name == start.name)
                if (seen.add(name)) open.addAll(promotions.getValue(name).prerequisites)
            }
        }
    }

    @Test
    fun `a fighter with the old Sortie prerequisites is not offered Ace Pilot IV, one with Ace Pilot III is`() {
        val fighter = unitOf("UNITCOMBAT_FIGHTER", "Fighter")
        fighter.give("Ace Pilot I", "Ace Pilot II", "Dogfighting I", "Dogfighting II")
        assertFalse(fighter.offered("Ace Pilot IV"))
        fighter.give("Ace Pilot III")
        assertTrue(fighter.offered("Ace Pilot IV"))
    }

    @Test
    fun `a ship with Hull I is offered Hull II but not Hull III`() {
        val ship = unitOf("UNITCOMBAT_NAVALMELEE", "Melee Water")
        assertFalse(ship.offered("Hull II"))
        ship.give("Hull I")
        assertTrue(ship.offered("Hull II"))
        assertFalse(ship.offered("Hull III"))
        ship.give("Hull II")
        assertTrue(ship.offered("Hull III"))
    }

    @Test
    fun `the old Mobility prerequisites no longer open Mobility`() {
        val swordsman = unitOf("UNITCOMBAT_MELEE", "Sword")
        swordsman.give("Drill I")
        assertFalse(swordsman.offered("Mobility"))
        val ranged = unitOf("UNITCOMBAT_NAVALRANGED", "Ranged Water")
        ranged.give("Targeting I")
        assertFalse(ranged.offered("Mobility"))
        ranged.give("Targeting II")
        assertTrue(ranged.offered("Mobility"))
    }

    @Test
    fun `Amphibious needs Shock I or Drill II`() {
        val swordsman = unitOf("UNITCOMBAT_MELEE", "Sword")
        assertFalse(swordsman.offered("Amphibious"))
        swordsman.give("Shock I")
        assertTrue(swordsman.offered("Amphibious"))
    }

    @Test
    fun `a promotion with a technology waits for the technology`() {
        val swordsman = unitOf("UNITCOMBAT_MELEE", "Sword")
        swordsman.give("Drill III")
        assertFalse(swordsman.offered("Ambush I"))
        civ.tech.addTechnology("Combustion")
        assertTrue(swordsman.offered("Ambush I"))
        val catapult = unitOf("UNITCOMBAT_SIEGE", "Siege")
        catapult.give("Field I")
        assertFalse(catapult.offered("Coastal Artillery"))
        civ.tech.addTechnology("Gunpowder")
        assertTrue(catapult.offered("Coastal Artillery"))
    }

    @Test
    fun `only the Helicopter Gunship has the hovering prerequisite, so the other archers are not offered Mobility I`() {
        civ.tech.addTechnology("Computers")
        val archer = unitOf("UNITCOMBAT_ARCHER", "Archery")
        val horseArcher = unitOf("UNITCOMBAT_ARCHER", "Mounted")
        val gunship = civ.units.placeUnitNearTile(game.getTile(com.unciv.logic.map.HexCoord(0, 0)).position, "Helicopter Gunship")!!
        assertTrue("Hovering Unit" in gunship.promotions.promotions)
        for (unit in listOf(archer, horseArcher)) {
            assertFalse(unit.name, unit.offered("Mobility I"))
            assertFalse(unit.name, unit.offered("Anti-Armor I"))
        }
        assertTrue(gunship.offered("Mobility I"))
        assertTrue(gunship.offered("Anti-Armor I"))
    }

    @Test
    fun `an existing Gunship gets Hovering Unit once and the other units are left alone`() {
        val gunship = unitOf("UNITCOMBAT_ARCHER", "Helicopter")
        val archer = unitOf("UNITCOMBAT_ARCHER", "Archery")
        assertFalse("Hovering Unit" in gunship.promotions.promotions)
        game.gameInfo.hoveringUnitMigrated = false
        with(BackwardCompatibility) { game.gameInfo.migrateHoveringUnit() }
        assertTrue("Hovering Unit" in gunship.promotions.promotions)
        assertTrue(game.gameInfo.clone().hoveringUnitMigrated)
        assertFalse("Hovering Unit" in archer.promotions.promotions)
        gunship.promotions.promotions.remove("Hovering Unit")
        with(BackwardCompatibility) { game.gameInfo.migrateHoveringUnit() }
        assertFalse("Hovering Unit" in gunship.promotions.promotions)
    }

    @Test
    fun `the AI selector counts the successors of a promotion that has other prerequisites too`() {
        val all = promotions.values
        val scores = all.associateWith { if (it.name == "Ace Pilot II") 40 else 0 }
        val picked = PromotionSelectorVp.select(listOf(promotions.getValue("Ace Pilot I")), all, 1, { scores.getValue(it) }) { _, _ -> 0 }
        assertSame(promotions.getValue("Ace Pilot I"), picked)
        val ignored = PromotionSelectorVp.select(listOf(promotions.getValue("Hull I")), all, 1, { scores.getValue(it) }) { _, _ -> 0 }
        assertEquals(null, ignored)
    }

    @Test
    fun `a held promotion stays when its prerequisites change`() {
        val fighter = unitOf("UNITCOMBAT_FIGHTER", "Fighter")
        fighter.give("Ace Pilot IV")
        assertTrue("Ace Pilot IV" in fighter.promotions.promotions)
        assertTrue(fighter.promotions.getPromotionTreeCandidates().any { it.promotion.name == "Ace Pilot IV" })
    }
}
