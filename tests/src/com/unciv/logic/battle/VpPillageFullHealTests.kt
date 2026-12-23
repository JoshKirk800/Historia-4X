package com.unciv.logic.battle

import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.automation.unit.PromotionProjectionCoverage
import com.unciv.logic.automation.unit.tactical.PillageRules
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * VP UnitPromotions.HealOnPillage (PROMOTION_LONGBOAT, PROMOTION_COMMERCE_RAIDER), CvUnit::getPillageHealAmount (V:CvUnit.cpp:10376-10395):
 * the pillager heals to its maximum health, else by the pillage heal amount (25), and never past full health.
 */
@RunWith(BaseTestRunner::class)
class VpPillageFullHealTests {
    private fun game() = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(3) }

    private inline fun <T> withSwitches(game: TestGame, pillage: Boolean, trait: Boolean = true, block: () -> T): T {
        val constants = game.ruleset.modOptions.constants
        val old = constants.pillageFullHealLikeVp to constants.traitCombatClassPromotionsLikeVp
        try {
            constants.pillageFullHealLikeVp = pillage
            constants.traitCombatClassPromotionsLikeVp = trait
            return block()
        } finally {
            constants.pillageFullHealLikeVp = old.first
            constants.traitCombatClassPromotionsLikeVp = old.second
        }
    }

    private fun pillager(game: TestGame, promotion: String?, health: Int): MapUnit {
        val tile = game.getTile(1, 0)
        tile.setImprovementBasic("Farm")
        val unit = game.addUnit("Warrior", game.addCiv(isPlayer = true), tile)
        if (promotion != null) unit.promotions.addPromotion(promotion, true)
        unit.health = health
        return unit
    }

    @Test fun `a full heal pillage heals to the maximum and a normal one heals 25`() {
        val game = game()
        withSwitches(game, pillage = true) {
            val longboat = pillager(game, "Longboat", 10)
            assertEquals(90, PillageRules.pillageHealAmount(longboat, longboat.getTile()))
            assertTrue(PillageRules.pillage(longboat))
            assertEquals(100, longboat.health)
        }
        val plain = game()
        withSwitches(plain, pillage = true) {
            val unit = pillager(plain, null, 10)
            assertEquals(25, PillageRules.pillageHealAmount(unit, unit.getTile()))
            assertTrue(PillageRules.pillage(unit))
            assertEquals(35, unit.health)
        }
    }

    @Test fun `without the switch the longboat heals the usual amount`() {
        val game = game()
        withSwitches(game, pillage = false) {
            val unit = pillager(game, "Longboat", 10)
            assertEquals(25, PillageRules.pillageHealAmount(unit, unit.getTile()))
            assertTrue(PillageRules.pillage(unit))
            assertEquals(35, unit.health)
        }
    }

    @Test fun `a full heal reaches the raised maximum health and is not doubled`() {
        val game = game()
        withSwitches(game, pillage = true) {
            val unit = pillager(game, "Longboat", 20)
            unit.promotions.addPromotion(game.createUnitPromotion("[+15] maximum hit points").name, true)
            assertEquals(115, unit.getMaxHealth())
            assertTrue(PillageRules.pillage(unit))
            assertEquals(115, unit.health)
        }
    }

    @Test fun `a pillage of a road heals nothing even for a longboat`() {
        val game = game()
        withSwitches(game, pillage = true) {
            val tile = game.getTile(1, 0)
            tile.roadStatus = com.unciv.logic.map.tile.RoadStatus.Road
            val unit = game.addUnit("Warrior", game.addCiv(isPlayer = true), tile)
            unit.promotions.addPromotion("Longboat", true)
            unit.health = 10
            assertEquals(0, PillageRules.pillageHealAmount(unit, tile))
            assertTrue(PillageRules.pillage(unit))
            assertEquals(10, unit.health)
        }
    }

    @Test fun `Denmark gives its ships and cargo the Longboat and nobody else`() {
        val game = game()
        withSwitches(game, pillage = true) {
            val denmark = game.addCiv(game.ruleset.nations.getValue("Denmark"))
            val america = game.addCiv(game.ruleset.nations.getValue("America"))
            for ((x, y) in listOf(0 to 0, 0 to 1, 1 to 1)) game.setTileTerrain(game.getTile(x, y).position, "Coast")
            val cargo = game.ruleset.units.values.first { it.isWaterUnit && it.vpCombatClass == "UNITCOMBAT_CARGO" }.name
            fun held(civ: com.unciv.logic.civilization.Civilization, type: String, x: Int, y: Int) =
                civ.units.placeUnitNearTile(game.getTile(x, y).position, type)!!.let { "Longboat" in it.promotions.promotions }
            assertTrue(held(denmark, "Trireme", 0, 0))
            assertTrue(held(denmark, cargo, 0, 0))
            assertFalse(held(america, "Trireme", 0, 1))
            assertFalse(held(denmark, "Warrior", 1, 1))
        }
    }

    @Test fun `the projection agrees with VP for a Denmark ship only with the switches and the grant`() {
        val game = game()
        val denmark = game.addCiv(game.ruleset.nations.getValue("Denmark"))
        val america = game.addCiv(game.ruleset.nations.getValue("America"))
        for (tile in game.tileMap.values.toList()) game.setTileTerrain(tile.position, "Coast")
        fun ship(civ: com.unciv.logic.civilization.Civilization) = civ.units.placeUnitNearTile(game.getTile(0, 0).position, "Trireme")!!
        val own = PromotionProjectionCoverage.projectors.getValue("ownHealOnPillage")
        val candidate = PromotionProjectionCoverage.projectors.getValue("healOnPillage")
        val longboat = game.ruleset.unitPromotions.getValue("Longboat")
        withSwitches(game, pillage = true) {
            assertEquals(PromotionProjection.Value(true), own.own(ship(denmark)))
            assertEquals(PromotionProjection.Value(false), own.own(ship(america)))
            assertEquals(PromotionProjection.Value(true), candidate.candidate(ship(america), longboat))
            assertEquals(PromotionProjection.Value(false), candidate.candidate(ship(america), game.ruleset.unitPromotions.getValue("Heal Instantly")))
            assertEquals(PromotionProjection.Value(Unit), candidate.candidateCoverage(longboat))
        }
        withSwitches(game, pillage = false) {
            val result = own.own(ship(denmark))
            assertTrue("$result", result is PromotionProjection.Unprojectable && "differs from VP's true" in result.reason)
            assertTrue(candidate.candidate(ship(america), longboat) is PromotionProjection.Unprojectable)
        }
        withSwitches(game, pillage = true, trait = false) {
            val result = own.own(ship(denmark))
            assertTrue("$result", result is PromotionProjection.Unprojectable && "differs from VP's true" in result.reason)
        }
    }
}
