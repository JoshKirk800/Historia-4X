package com.unciv.logic.battle

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.PlayerType
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.mapunit.VpPlague
import com.unciv.logic.map.mapunit.VpPlagueFixture
import com.unciv.logic.map.mapunit.VpPlagueFixture.pow
import com.unciv.logic.map.mapunit.VpPlagueFixture.statueOfZeus
import com.unciv.logic.map.mapunit.VpPlagueFixture.withSwitch
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Slice P2: the Prisoners of War promotion of a captured civilian (CvUnit::createCaptureUnit, V:CvUnit.cpp:2834-2847) on the capture paths of [BattleUnitCapture].
 * `a` captures from `b`; a civilian's `originalOwner` is whoever the test makes it.
 */
@RunWith(BaseTestRunner::class)
class VpPrisonersOfWarTests {
    private class Scene(val game: TestGame) {
        val world = VpPlagueFixture.World(game)
        val a: Civilization = world.a
        val b: Civilization = world.b
        val captor: MapUnit

        init {
            a.diplomacyFunctions.makeCivilizationsMeet(b)
            a.getDiplomacyManager(b)!!.declareWar()
            captor = world.unit("Warrior", a)
        }

        fun owned(name: String, original: Civilization?, civ: Civilization = b): MapUnit =
            world.unit(name, civ).also { it.originalOwner = original?.civID }

        fun capture(unit: MapUnit) = BattleUnitCapture.captureCivilianUnit(MapUnitCombatant(captor), MapUnitCombatant(unit), checkDefeat = false)
    }

    private fun MapUnit.has(name: String) = name in promotions.promotions

    private fun scene(on: Boolean = true, powName: String = pow, block: Scene.() -> Unit) {
        val game = VpPlagueFixture.game()
        withSwitch(game, on, powName) { Scene(game).block() }
    }

    @Test
    fun aCivilianCapturedByAnotherCivThanItsOriginalOwnerGetsThePromotion() {
        scene {
            val worker = owned("Worker", b)
            capture(worker)
            assertSame(a, worker.civ)
            assertTrue(worker.has(pow))
            assertEquals(42, worker.promotions.plagueGainedTurns[pow])
            // a free promotion: no experience is spent and no promotion counted
            assertEquals(0, worker.promotions.XP)
            assertEquals(0, worker.promotions.numberOfPromotions)
        }
    }

    @Test
    fun aCapturedCivilianWithNoOriginalOwnerGetsThePromotion() {
        scene {
            val worker = owned("Worker", null)
            capture(worker)
            assertSame(a, worker.civ)
            assertTrue(worker.has(pow))
        }
    }

    @Test
    fun aCivilianReturnedToItsOriginalOwnerLosesThePromotionAndGetsNoNewOne() {
        scene {
            val worker = owned("Worker", a)
            worker.promotions.addPromotion(pow, isFree = true)
            assertTrue(worker.has(pow))
            capture(worker)
            assertSame(a, worker.civ)
            assertFalse(worker.has(pow))
            assertNull(worker.promotions.plagueGainedTurns[pow])
        }
    }

    @Test
    fun aSlowingPlagueRequiresCurrentWorkRateAboveOne() {
        scene {
            val worker = owned("Worker", b)
            val slow = game.createUnitPromotion("Can build [All] improvements at a [-98]% rate")
            worker.promotions.addPromotion(slow.name, isFree = true)
            assertTrue("Historia's 100 - 98 = 2: the guard admits the worker", VpPlague.canGain(worker, game.ruleset.unitPromotions.getValue(pow)))
            val slower = game.createUnitPromotion("Can build [All] improvements at a [-1]% rate")
            worker.promotions.addPromotion(slower.name, isFree = true)
            assertFalse("100 - 98 - 1 = 1: VP refuses a further penalty", VpPlague.canGain(worker, game.ruleset.unitPromotions.getValue(pow)))
            worker.promotions.addPromotion(pow, isFree = true)
            assertFalse(worker.has(pow))
            val engineer = owned("Great Engineer", b)
            assertFalse("an instant-only builder has VP work rate 1", VpPlague.canGain(engineer, game.ruleset.unitPromotions.getValue(pow)))
        }
    }

    @Test
    fun aCombatUnitIsNotGivenThePromotion() {
        scene {
            val warrior = owned("Warrior", b)
            capture(warrior)
            assertSame(a, warrior.civ)
            assertFalse(warrior.has(pow))
        }
    }

    @Test
    fun aCombatUnitThatCanBuildImprovementsIsStillNotGivenThePromotion() {
        scene {
            val builder = game.createBaseUnit("Melee", "Can build [Land] improvements on tiles")
            builder.strength = 5
            builder.setRuleset(game.ruleset)
            val unit = game.addUnit(builder.name, b, game.getTile(0, 3)).also { it.originalOwner = b.civID }
            assertTrue(unit.isMilitary())
            capture(unit)
            assertSame(a, unit.civ)
            assertFalse(unit.has(pow))
        }
    }

    @Test
    fun aCivilianThatCannotBuildImprovementsIsRefusedThePromotion() {
        scene {
            val nonWorker = game.createBaseUnit("Civilian")
            val unit = game.addUnit(nonWorker.name, b, game.getTile(0, 3)).also { it.originalOwner = b.civID }
            capture(unit)
            assertSame(a, unit.civ)
            assertFalse(unit.has(pow))
        }
    }

    @Test
    fun aSettlerConvertedToAWorkerGetsThePromotionFromTheSettlersOriginalOwner() {
        scene {
            val settler = owned("Settler", b)
            capture(settler)
            assertTrue(settler.isDestroyed)
            val worker = a.units.getCivUnits().single { it.id == settler.id }
            assertEquals("Worker", worker.name)
            assertTrue(worker.has(pow))
            // the replacement is new: its own original owner is the capturer, which a comparison on it would take for a recapture
            assertEquals(a.civID, worker.originalOwner)
        }
    }

    @Test
    fun aSettlerOfTheCapturersOwnIsRecapturedWithoutThePromotion() {
        scene {
            val settler = owned("Settler", a)
            settler.promotions.addPromotion(pow, isFree = true)
            capture(settler)
            assertSame(a, settler.civ)
            assertFalse(settler.isDestroyed)
            assertFalse(settler.has(pow))
        }
    }

    @Test
    fun aCivilianTakenBackFromBarbariansForItsOwnerIsGivenThePromotionToo() {
        val game = VpPlagueFixture.game()
        withSwitch(game, true, pow) {
            val world = VpPlagueFixture.World(game)
            val human = game.addCiv(isPlayer = true)
            val owner = world.b
            game.addUnit("Warrior", owner, game.getTile(0, 5))
            val barbarians = game.addBarbarianCiv()
            human.diplomacyFunctions.makeCivilizationsMeet(owner)
            human.diplomacyFunctions.makeCivilizationsMeet(barbarians)
            human.getDiplomacyManager(barbarians)!!.declareWar()
            val worker = game.addUnit("Worker", barbarians, game.getTile(0, 4)).also { it.originalOwner = owner.civID }
            val knight = game.addUnit("Warrior", human, game.getTile(1, 4))
            assertEquals(PlayerType.Human, human.playerType)
            BattleUnitCapture.captureCivilianUnit(MapUnitCombatant(knight), MapUnitCombatant(worker), checkDefeat = false)
            assertSame(human, worker.civ)
            assertTrue(worker.has(pow))
        }
    }

    @Test
    fun aCivilianThatKeepsItsTypeUnderTheCaptureClassRuleGetsThePromotion() {
        scene {
            val constants = game.ruleset.modOptions.constants
            val own = game.createBaseUnit("Civilian", "Can build [Land] improvements on tiles")
            own.uniques.add("Becomes [${own.name}] when captured")
            own.setRuleset(game.ruleset)
            val unit = game.addUnit(own.name, b, game.getTile(0, 3)).also { it.originalOwner = b.civID }
            val oldSwitch = constants.captureClassLikeVp
            try {
                constants.captureClassLikeVp = true
                capture(unit)
            } finally {
                constants.captureClassLikeVp = oldSwitch
            }
            assertSame(a, unit.civ)
            assertFalse(unit.isDestroyed)
            assertTrue(unit.has(pow))
        }
    }

    @Test
    fun aCivilianWhoseCaptureClassCannotBePlacedIsDestroyedWithoutAPromotion() {
        scene {
            val constants = game.ruleset.modOptions.constants
            val ship = game.createBaseUnit("Civilian", "Becomes [Trireme] when captured")
            ship.setRuleset(game.ruleset)
            val unit = game.addUnit(ship.name, b, game.getTile(0, 3)).also { it.originalOwner = b.civID }
            val oldSwitch = constants.captureClassLikeVp
            try {
                constants.captureClassLikeVp = true
                assertNull(BattleUnitCapture.captureOrConvertToWorker(unit, a))
            } finally {
                constants.captureClassLikeVp = oldSwitch
            }
            assertTrue(unit.isDestroyed)
            assertTrue(a.units.getCivUnits().none { it.id == unit.id })
        }
    }

    @Test
    fun aMeleeAttackThatCapturesACivilianGivesThePromotion() {
        scene {
            val worker = owned("Worker", b)
            val beside = game.getTile(captor.getTile().position).neighbors.first { it.getUnits().none() }
            worker.removeFromTile()
            worker.putInTile(beside)
            Battle.attack(MapUnitCombatant(captor), MapUnitCombatant(worker))
            assertSame(a, worker.civ)
            assertTrue(worker.has(pow))
        }
    }

    @Test
    fun anEmptyOrUnknownConstantAppliesNothing() {
        scene(powName = "") {
            val worker = owned("Worker", b)
            capture(worker)
            assertFalse(worker.has(pow))
        }
        scene(powName = "No Such Promotion") {
            val worker = owned("Worker", b)
            capture(worker)
            assertTrue(worker.promotions.promotions.isEmpty())
        }
    }

    @Test
    fun aBlockerOfThePromotionRefusesIt() {
        scene {
            val worker = owned("Worker", b)
            worker.promotions.addPromotion(statueOfZeus, isFree = true)
            capture(worker)
            assertSame(a, worker.civ)
            assertFalse(worker.has(pow))
        }
    }

    @Test
    fun withTheSwitchOffNothingIsAppliedOrRemoved() {
        scene(on = false) {
            val worker = owned("Worker", b)
            capture(worker)
            assertSame(a, worker.civ)
            assertFalse(worker.has(pow))
            val returned = owned("Worker", a)
            returned.promotions.addPromotion(pow, isFree = true)
            capture(returned)
            assertTrue(returned.has(pow))
            VpPlague.applyPrisonersOfWar(worker, a, null)
            assertFalse(worker.has(pow))
        }
    }
}
