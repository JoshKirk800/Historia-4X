package com.unciv.models.ruleset

import com.unciv.logic.BackwardCompatibility
import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.automation.unit.PromotionProjectionCoverage
import com.unciv.logic.automation.unit.tactical.PillageRules
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The class trait grant and the lost-on-upgrade rule as the shipped ruleset runs them, without any test opting in. */
@RunWith(BaseTestRunner::class)
class VpCarrierSwitchLiveTests {
    private fun world() = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }

    @Test fun `the live ruleset ships both carrier switches on`() {
        val constants = world().ruleset.modOptions.constants
        assertTrue(constants.traitCombatClassPromotionsLikeVp)
        assertTrue(constants.promotionLostOnUpgradeLikeVp)
    }

    @Test fun `a new Iroquois warrior and scout have Woodsman but a worker and a foreign warrior do not`() {
        val game = world()
        val iroquois = game.addCiv(game.ruleset.nations.getValue("Iroquois"))
        val america = game.addCiv(game.ruleset.nations.getValue("America"))
        val position = game.getTile(0, 0).position
        for (name in listOf("Warrior", "Scout", "Archer"))
            assertTrue(name, "Woodsman" in iroquois.units.placeUnitNearTile(position, name)!!.promotions.promotions)
        assertFalse("Woodsman" in iroquois.units.placeUnitNearTile(position, "Worker")!!.promotions.promotions)
        assertFalse("Woodsman" in america.units.placeUnitNearTile(position, "Warrior")!!.promotions.promotions)
    }

    @Test fun `Danish naval melee and cargo ships have the Longboat, foreign ones do not, and a loaded Danish save gets it once`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply {
            makeHexagonalMap(4)
            for (tile in tileMap.values.toList()) setTileTerrain(tile.position, "Coast")
        }
        val sea = game.getTile(0, 0).position
        val denmark = game.addCiv(game.ruleset.nations.getValue("Denmark"))
        val america = game.addCiv(game.ruleset.nations.getValue("America"))
        for (name in listOf("Caravel", "Privateer"))
            assertTrue(name, "Longboat" in denmark.units.placeUnitNearTile(sea, name)!!.promotions.promotions)
        assertFalse("Longboat" in america.units.placeUnitNearTile(sea, "Caravel")!!.promotions.promotions)
        val ship = denmark.units.placeUnitNearTile(sea, "Caravel")!!
        ship.promotions.removePromotion("Longboat")
        game.gameInfo.unitClassPromotionGrantsMigrated = false
        with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
        assertTrue("Longboat" in ship.promotions.promotions)
    }

    @Test fun `a Danish ship heals to full when it pillages an improvement and a foreign one heals 25`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply {
            makeHexagonalMap(4)
            for (tile in tileMap.values.toList()) if (tile.position != getTile(2, 0).position) setTileTerrain(tile.position, "Coast")
        }
        val farm = game.getTile(2, 0).apply { setImprovementBasic("Farm") }
        val sea = game.getTile(0, 0).position
        assertTrue(game.ruleset.modOptions.constants.pillageFullHealLikeVp)
        fun healOf(nation: String): Int {
            val ship = game.addCiv(game.ruleset.nations.getValue(nation)).units.placeUnitNearTile(sea, "Caravel")!!
            ship.health = 10
            assertEquals(nation, nation == "Denmark", PillageRules.hasFreePillageMove(ship))
            return PillageRules.pillageHealAmount(ship, farm)
        }
        assertEquals(90, healOf("Denmark"))
        assertEquals(25, healOf("America"))
    }

    @Test fun `the Iroquois description names the grant in words and not the VP class list`() {
        val game = world()
        val nation = game.ruleset.nations.getValue("Iroquois")
        val text = nation.getCivilopediaTextLines(game.ruleset).joinToString("\n") { it.text }
        assertTrue(text, "All military land units start with the [Woodsman] promotion" in text)
        assertFalse(text, "UNITCOMBAT" in text)
    }

    @Test fun `the carrier promotions project their VP columns under the live switches`() {
        val game = world()
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        fun amount(field: String, promotion: String): Any? {
            val result = PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, game.ruleset.unitPromotions.getValue(promotion))
            assertTrue("$promotion $field: $result", result is PromotionProjection.Value<*>)
            return (result as PromotionProjection.Value<*>).value
        }
        assertEquals(20, amount("outsideFriendlyLands", "Foreign Lands"))
        assertEquals(0, amount("friendlyLandsModifier", "Foreign Lands"))
        assertEquals(15, amount("rangedDefenseMod", "Field Works I"))
        assertEquals(15, amount("maxHitPointsChange", "Field Works I"))
        assertEquals(30, amount("openAttack", "Open Terrain"))
        assertEquals(30, amount("openDefense", "Open Terrain"))
        assertEquals(20, amount("openAttack", "Shock Cavalry"))
    }

    @Test fun `a lost-on-upgrade promotion granted only by the class trait is not kept by the upgrade`() {
        // The first object a TestGame creates is named Promotion-0
        val game = TestGame("Units of VP combat classes [UNITCOMBAT_MELEE] gain the [Promotion-0] promotion", baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(4)
        val lost = game.createUnitPromotion("Lost when the unit is upgraded")
        assertEquals("Promotion-0", lost.name)
        val kept = game.createUnitPromotion("Lost when the unit is upgraded")
        val to = game.createBaseUnit("Sword").apply { strength = 10; vpCombatClass = "UNITCOMBAT_MELEE"; promotions.add(kept.name) }
        val from = game.createBaseUnit("Sword").apply { strength = 8; vpCombatClass = "UNITCOMBAT_MELEE"; upgradesTo = to.name; promotions.add(kept.name) }
        val civ = game.addCiv()
        val unit = civ.units.placeUnitNearTile(game.getTile(0, 0).position, from)!!
        assertTrue(lost.name in unit.promotions.promotions && kept.name in unit.promotions.promotions)
        unit.upgrade.performUpgrade(unit.upgrade.getUpgrades().single(), isFree = true)
        val upgraded = civ.units.getUnitById(unit.id)!!
        assertEquals(to.name, upgraded.baseUnit.name)
        assertFalse(lost.name in upgraded.promotions.promotions)
        assertTrue(kept.name in upgraded.promotions.promotions)
    }

    @Test fun `a Conquistador loses its embarked defense on upgrade while a new one has it`() {
        val game = world()
        val civ = game.addCiv()
        for (tech in game.ruleset.technologies.keys) civ.tech.addTechnology(tech)
        val conquistador = civ.units.placeUnitNearTile(game.getTile(0, 0).position, "Conquistador")!!
        assertTrue("[Conquistador] ability" in conquistador.promotions.promotions)
        conquistador.upgrade.performUpgrade(conquistador.upgrade.getUpgrades().single { it.upgradedUnit.name == "Cavalry" }, isFree = true)
        val cavalry = civ.units.getUnitById(conquistador.id)!!
        assertEquals("Cavalry", cavalry.baseUnit.name)
        assertFalse("[Conquistador] ability" in cavalry.promotions.promotions)
    }
}
