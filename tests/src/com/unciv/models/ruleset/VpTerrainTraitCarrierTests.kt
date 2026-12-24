package com.unciv.models.ruleset

import com.unciv.logic.BackwardCompatibility
import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.automation.unit.PromotionProjectionCoverage
import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** VP sqlite Unit_FreePromotions, UnitPromotions and Trait_FreePromotionUnitCombats. */
@RunWith(BaseTestRunner::class)
class VpTerrainTraitCarrierTests {
    private fun world() = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }

    @Test fun `open carriers project melee attack and defense but not ranged attack`() {
        val game = world()
        val constants = game.ruleset.modOptions.constants
        val old = constants.promotionTerrainCombatLikeVp
        try {
            constants.promotionTerrainCombatLikeVp = true
            val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
            for ((name, value) in listOf("Open Terrain" to 30, "Shock Cavalry" to 20)) {
                val promotion = game.ruleset.unitPromotions.getValue(name)
                fun amount(field: String) = (PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, promotion) as PromotionProjection.Value<*>).value
                assertEquals(value, amount("openAttack"))
                assertEquals(value, amount("openDefense"))
                assertEquals(0, amount("openRangedAttack"))
            }
        } finally { constants.promotionTerrainCombatLikeVp = old }
    }

    @Test fun `open carrier changes melee attack and defense but not ranged attack`() {
        val game = world()
        val constants = game.ruleset.modOptions.constants
        val old = constants.promotionTerrainCombatLikeVp
        try {
            constants.promotionTerrainCombatLikeVp = true
            val ours = game.addCiv(isPlayer = true)
            val theirs = game.addCiv(isPlayer = true)
            ours.diplomacyFunctions.makeCivilizationsMeet(theirs)
            ours.getDiplomacyManager(theirs)!!.declareWar()
            val swordType = game.createBaseUnit("Sword").apply { strength = 10 }
            val archerType = game.createBaseUnit("Archery").apply { strength = 10; rangedStrength = 10 }
            val sword = game.addUnit(swordType.name, ours, game.getTile(0, 0))
            val archer = game.addUnit(archerType.name, ours, game.getTile(0, 1))
            val target = game.addUnit(swordType.name, theirs, game.getTile(1, 0))
            fun attack(unit: com.unciv.logic.map.mapunit.MapUnit) = BattleDamage.getAttackingStrength(
                MapUnitCombatant(unit), MapUnitCombatant(target), unit.getTile(), ignoreFlanking = true)
            sword.promotions.addPromotion("Open Terrain", true)
            archer.promotions.addPromotion("Open Terrain", true)
            assertEquals(13f, attack(sword), 0.001f)
            assertEquals(10f, attack(archer), 0.001f)
            target.promotions.addPromotion("Open Terrain", true)
            assertEquals(13f, BattleDamage.getDefendingStrength(MapUnitCombatant(sword), MapUnitCombatant(target), sword.getTile(), ignoreFlanking = true), 0.001f)
        } finally { constants.promotionTerrainCombatLikeVp = old }
    }

    @Test fun `Iroquois grants Woodsman to exactly its VP combat classes and migrates once`() {
        val game = world()
        val constants = game.ruleset.modOptions.constants
        val old = constants.traitCombatClassPromotionsLikeVp
        try {
            constants.traitCombatClassPromotionsLikeVp = true
            val iroquois = game.addCiv(game.ruleset.nations.getValue("Iroquois"))
            val america = game.addCiv(game.ruleset.nations.getValue("America"))
            for (name in listOf("Scout", "Archer", "Horseman", "Warrior", "Catapult", "Musketman", "Tank", "Helicopter Gunship")) {
                val unit = iroquois.units.placeUnitNearTile(game.getTile(0, 0).position, name)!!
                assertTrue(name, "Woodsman" in unit.promotions.promotions)
                unit.destroy()
            }
            val worker = iroquois.units.placeUnitNearTile(game.getTile(0, 0).position, "Worker")!!
            assertFalse("Woodsman" in worker.promotions.promotions)
            val warrior = iroquois.units.placeUnitNearTile(game.getTile(0, 0).position, "Warrior")!!
            val foreign = america.units.placeUnitNearTile(game.getTile(2, 0).position, "Warrior")!!
            assertFalse("Woodsman" in foreign.promotions.promotions)
            warrior.promotions.removePromotion("Woodsman")
            game.gameInfo.unitClassPromotionGrantsMigrated = false
            with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
            assertTrue("Woodsman" in warrior.promotions.promotions)
            assertTrue(game.gameInfo.clone().unitClassPromotionGrantsMigrated)
            warrior.promotions.removePromotion("Woodsman")
            with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
            assertFalse("Woodsman" in warrior.promotions.promotions)
        } finally { constants.traitCombatClassPromotionsLikeVp = old }
    }

    @Test fun `an upgrade keeps a lost-on-upgrade promotion newly granted by its destination`() {
        val game = world()
        val constants = game.ruleset.modOptions.constants
        val old = constants.promotionLostOnUpgradeLikeVp
        val infantry = game.ruleset.units.getValue("Infantry")
        try {
            constants.promotionLostOnUpgradeLikeVp = true
            infantry.promotions.add("Field Works I")
            val civ = game.addCiv()
            for (tech in game.ruleset.technologies.keys) civ.tech.addTechnology(tech)
            val legion = civ.units.placeUnitNearTile(game.getTile(0, 0).position, "Foreign Legion")!!
            legion.upgrade.performUpgrade(legion.upgrade.getUpgrades().single { it.upgradedUnit.name == "Infantry" }, isFree = true)
            assertTrue("Field Works I" in civ.units.getUnitById(legion.id)!!.promotions.promotions)
        } finally {
            infantry.promotions.remove("Field Works I")
            constants.promotionLostOnUpgradeLikeVp = old
        }
    }

    @Test fun `old carrier effects migrate once and Field Works is lost on upgrade`() {
        val game = world()
        val constants = game.ruleset.modOptions.constants
        val oldHp = constants.unitMaxHitPointsLikeVp
        val oldLoss = constants.promotionLostOnUpgradeLikeVp
        try {
            constants.unitMaxHitPointsLikeVp = true
            constants.promotionLostOnUpgradeLikeVp = true
            val civ = game.addCiv()
            for (tech in game.ruleset.technologies.keys) civ.tech.addTechnology(tech)
            val legion = civ.units.placeUnitNearTile(game.getTile(0, 0).position, "Foreign Legion")!!
            for (p in listOf("Field Works I", "Formation I", "Foreign Lands")) legion.promotions.removePromotion(p)
            legion.health = 70
            game.gameInfo.terrainCarriersMigrated = false
            with(BackwardCompatibility) { game.gameInfo.migrateTerrainCarriers() }
            assertEquals(85, legion.health)
            assertTrue(legion.promotions.promotions.containsAll(listOf("Field Works I", "Formation I", "Foreign Lands")))
            assertTrue(game.gameInfo.clone().terrainCarriersMigrated)
            legion.upgrade.performUpgrade(legion.upgrade.getUpgrades().single { it.upgradedUnit.name == "Infantry" }, isFree = true)
            val upgraded = civ.units.getUnitById(legion.id)!!
            assertFalse("Field Works I" in upgraded.promotions.promotions)
            assertTrue("Foreign Lands" in upgraded.promotions.promotions)
            // Infantry's own Field Works III has +25 max HP: its 30 damage leaves 95 of 125.
            assertEquals(95, upgraded.health)
            with(BackwardCompatibility) { game.gameInfo.migrateTerrainCarriers() }
            assertFalse("Field Works I" in upgraded.promotions.promotions)
        } finally {
            constants.unitMaxHitPointsLikeVp = oldHp
            constants.promotionLostOnUpgradeLikeVp = oldLoss
        }
    }
}
