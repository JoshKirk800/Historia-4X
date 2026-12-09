package com.unciv.logic.map.mapunit

import com.unciv.json.json
import com.unciv.logic.automation.unit.VpSeeder
import com.unciv.logic.automation.unit.randRangeInclusive
import com.unciv.logic.map.mapunit.VpPlagueFixture.boarded1
import com.unciv.logic.map.mapunit.VpPlagueFixture.boarded2
import com.unciv.logic.map.mapunit.VpPlagueFixture.boardingParty1
import com.unciv.logic.map.mapunit.VpPlagueFixture.boardingParty2
import com.unciv.logic.map.mapunit.VpPlagueFixture.boardingParty3
import com.unciv.logic.map.mapunit.VpPlagueFixture.concussiveHit
import com.unciv.logic.map.mapunit.VpPlagueFixture.dazed
import com.unciv.logic.map.mapunit.VpPlagueFixture.greekFire
import com.unciv.logic.map.mapunit.VpPlagueFixture.indomitable
import com.unciv.logic.map.mapunit.VpPlagueFixture.maim
import com.unciv.logic.map.mapunit.VpPlagueFixture.maimed
import com.unciv.logic.map.mapunit.VpPlagueFixture.onFire
import com.unciv.logic.map.mapunit.VpPlagueFixture.pow
import com.unciv.logic.map.mapunit.VpPlagueFixture.promotion
import com.unciv.logic.map.mapunit.VpPlagueFixture.riachuelo
import com.unciv.logic.map.mapunit.VpPlagueFixture.statueOfZeus
import com.unciv.logic.map.mapunit.VpPlagueFixture.withSwitch
import com.unciv.testing.BaseTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Slice P2: plague transfer (CvUnit::DoPlagueTransfer, V:CvUnit.cpp:31651-31701), the plague and blocked promotion rules of CvUnit::setHasPromotion (V:CvUnit.cpp:27846-27906)
 * and the plague helpers around them, played with real units and the plague data of [VpPlagueFixture].
 */
@RunWith(BaseTestRunner::class)
class VpPlagueTransferTests {
    private fun MapUnit.give(vararg names: String) = names.forEach { promotions.addPromotion(it, isFree = true) }
    private fun MapUnit.has(name: String) = name in promotions.promotions
    private fun MapUnit.gained(name: String) = promotions.plagueGainedTurns[name]

    private fun rowsOf(unit: MapUnit) = VpPlague.plaguesToInflict(unit).map { listOf(it.plague, it.domain, it.onAttack, it.onDefense, it.chance) }

    /** [chance] rows of the Dazed plague, one promotion each, for the roll tests */
    private fun chancePromotion(game: com.unciv.testing.TestGame, name: String, plague: String, chance: Int) =
        promotion(game, name, "Inflicts VP plague [$plague] on [Land] units with a [$chance]% chance").name

    // ---- rows ----

    @Test
    fun rowsFollowTheHeldPromotionsSortedByPlaguePriorityThenRulesetOrder() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a)
            // given in an order that is not the ruleset order
            source.give(greekFire, concussiveHit, boardingParty3, boardingParty1)
            assertEquals(
                listOf(
                    listOf(boarded2, "Water", true, true, 100),
                    listOf(boarded1, "Water", true, true, 100),
                    listOf(dazed, "Land", true, false, 100),
                    listOf(onFire, "Land", true, false, 100),
                    listOf(onFire, "Water", true, false, 100),
                ),
                rowsOf(source)
            )
        }
    }

    @Test
    fun rowsOfEqualPriorityFollowTheRulesetOrderWhateverTheOrderOfGaining() {
        val game = VpPlagueFixture.game()
        val names = (0 until 12).map { promotion(game, "Row%02d".format(it), "Inflicts VP plague [$dazed] on [Land] units with a [${100 + it}]% chance").name }
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a)
            source.give(*names.reversed().toTypedArray())
            assertEquals((100 until 112).toList(), VpPlague.plaguesToInflict(source).map { it.chance })
        }
    }

    @Test
    fun aRowForAPromotionWithoutPlagueDataSortsAsPriorityZero() {
        val game = VpPlagueFixture.game()
        promotion(game, "Plain", "Unavailable")
        promotion(game, "Plainer", "Inflicts VP plague [Plain] on [Land] units with a [100]% chance")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a)
            source.give("Plainer", concussiveHit, boardingParty3)
            // Boarded II has priority 1; Dazed (0) and Plain (no data, 0) follow in ruleset order
            assertEquals(listOf(boarded2, dazed, "Plain"), VpPlague.plaguesToInflict(source).map { it.plague })
        }
    }

    @Test
    fun conditionalsChooseTheSideAndNoneOrBothMeanBothSides() {
        val game = VpPlagueFixture.game()
        promotion(game, "Defender", "Inflicts VP plague [$maimed] on [Land] units with a [100]% chance <when defending>")
        promotion(game, "Either", "Inflicts VP plague [$maimed] on [Land] units with a [100]% chance <when attacking> <when defending>")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a)
            source.give("Defender")
            assertEquals(listOf(listOf(maimed, "Land", false, true, 100)), rowsOf(source))
            val other = world.unit("Warrior", world.a)
            other.give("Either")
            assertEquals(listOf(listOf(maimed, "Land", true, true, 100)), rowsOf(other))
        }
    }

    @Test
    fun onlyPromotionsGiveRowsAndAnUnknownPlagueIsLeftOut() {
        val game = VpPlagueFixture.game()
        val row = "Inflicts VP plague [$dazed] on [Land] units with a [100]% chance"
        val unitType = game.createBaseUnit("Melee", row)
        promotion(game, "Ghost", "Inflicts VP plague [No Such Plague] on [Land] units with a [100]% chance")
        val nation = game.addCiv(row)
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = game.addUnit(unitType.name, nation, game.getTile(0, 3))
            assertEquals(emptyList<Any>(), rowsOf(source))
            val ghost = world.unit("Warrior", world.a)
            ghost.give("Ghost")
            assertEquals(emptyList<Any>(), rowsOf(ghost))
            assertEquals(emptyList<Any>(), rowsOf(world.unit("Warrior", world.a)))
        }
    }

    // ---- transfer ----

    @Test
    fun anAttackerPassesAnAttackRowAndTheGainedTurnIsRecorded() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a).also { it.give(concussiveHit) }
            val recipient = world.unit("Warrior")
            VpPlague.doPlagueTransfer(source, recipient, attacking = true)
            assertTrue(recipient.has(dazed))
            assertEquals(42, recipient.gained(dazed))
            assertFalse(source.has(dazed))
        }
    }

    @Test
    fun anAttackOnlyRowDoesNothingWhenDefendingAndABothSidesRowWorksEitherWay() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val land = world.unit("Warrior", world.a).also { it.give(concussiveHit) }
            val victim = world.unit("Warrior")
            VpPlague.doPlagueTransfer(land, victim, attacking = false)
            assertFalse(victim.has(dazed))

            val boarder = world.unit("Warrior", world.a).also { it.give(boardingParty1) }
            val ship1 = world.unit("Trireme")
            val ship2 = world.unit("Trireme")
            VpPlague.doPlagueTransfer(boarder, ship1, attacking = true)
            VpPlague.doPlagueTransfer(boarder, ship2, attacking = false)
            assertTrue(ship1.has(boarded1))
            assertTrue(ship2.has(boarded1))
        }
    }

    @Test
    fun theRecipientsStaticDomainSelectsTheRowIncludingBothGreekFireRows() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val fire = world.unit("Warrior", world.a).also { it.give(greekFire) }
            val land = world.unit("Warrior")
            val ship = world.unit("Trireme")
            val cityTile = game.getTile(0, 5)
            game.addCity(world.b, cityTile)
            val plane = game.addUnit("Fighter", world.b, cityTile)
            for (recipient in listOf(land, ship, plane)) VpPlague.doPlagueTransfer(fire, recipient, attacking = true)
            assertTrue(land.has(onFire))
            assertTrue(ship.has(onFire))
            assertFalse(plane.has(onFire))

            val concussive = world.unit("Warrior", world.a).also { it.give(concussiveHit) }
            val ship2 = world.unit("Trireme")
            VpPlague.doPlagueTransfer(concussive, ship2, attacking = true)
            assertFalse(ship2.has(dazed))
            val boarder = world.unit("Warrior", world.a).also { it.give(boardingParty1) }
            val land2 = world.unit("Warrior")
            VpPlague.doPlagueTransfer(boarder, land2, attacking = true)
            assertFalse(land2.has(boarded1))
        }
    }

    @Test
    fun withoutRowsOrWithADeadRecipientNothingChangesAndNothingIsRolled() {
        val game = VpPlagueFixture.game()
        promotion(game, "Chancy", "Inflicts VP plague [$dazed] on [Land] units with a [50]% chance")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val calls = ArrayList<Int>()
            val roll = { _: MapUnit, _: MapUnit, count: Int -> calls += count; 1 }
            val plain = world.unit("Warrior", world.a)
            val victim = world.unit("Warrior")
            VpPlague.doPlagueTransfer(plain, victim, attacking = true, roll = roll)
            assertTrue(victim.promotions.promotions.isEmpty())

            val source = world.unit("Warrior", world.a).also { it.give("Chancy") }
            val dying = world.unit("Warrior").also { it.health = 0 }
            VpPlague.doPlagueTransfer(source, dying, attacking = true, roll = roll)
            assertFalse(dying.has(dazed))
            val destroyed = world.unit("Warrior")
            destroyed.destroy()
            VpPlague.doPlagueTransfer(source, destroyed, attacking = true, roll = roll)
            assertFalse(destroyed.has(dazed))
            assertEquals(emptyList<Int>(), calls)

            // the same source does reach a living recipient
            VpPlague.doPlagueTransfer(source, victim, attacking = true, roll = roll)
            assertTrue(victim.has(dazed))
            assertEquals(listOf(2), calls)
        }
    }

    @Test
    fun aBlockedPlagueIsSkippedBeforeItsChanceIsRolled() {
        val game = VpPlagueFixture.game()
        val chancy = chancePromotion(game, "Chancy", dazed, 50)
        promotion(game, "Shield", "Blocks VP promotion [$dazed]")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val calls = ArrayList<Int>()
            val roll = { _: MapUnit, _: MapUnit, count: Int -> calls += count; 1 }
            val source = world.unit("Warrior", world.a).also { it.give(chancy) }
            val shielded = world.unit("Warrior").also { it.give("Shield") }
            VpPlague.doPlagueTransfer(source, shielded, attacking = true, roll = roll)
            assertFalse(shielded.has(dazed))
            assertEquals(emptyList<Int>(), calls)

            val boarder = world.unit("Warrior", world.a).also { it.give(boardingParty1) }
            val ship = world.unit("Trireme").also { it.give(boardingParty2) }
            VpPlague.doPlagueTransfer(boarder, ship, attacking = true, roll = roll)
            assertFalse(ship.has(boarded1))
            assertEquals(emptyList<Int>(), calls)
        }
    }

    @Test
    fun aChanceOfOneHundredOrMoreRollsNothingAndTheOthersRollWithVpsDescendingCount() {
        val game = VpPlagueFixture.game()
        val dazer = chancePromotion(game, "Dazer50", dazed, 50)
        val burner = chancePromotion(game, "Burner100", onFire, 100)
        val maimer = chancePromotion(game, "Maimer50", maimed, 50)
        val hot = chancePromotion(game, "Burner150", onFire, 150)
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val calls = ArrayList<Int>()
            val miss = { _: MapUnit, _: MapUnit, count: Int -> calls += count; 100 }
            val source = world.unit("Warrior", world.a).also { it.give(dazer, burner, maimer) }
            val victim = world.unit("Warrior")
            VpPlague.doPlagueTransfer(source, victim, attacking = true, roll = miss)
            // 3 rows: VP's iCount starts at 4, and only the rolled rows (the first and the third) count it down
            assertEquals(listOf(4, 3), calls)
            assertTrue(victim.has(onFire))
            assertFalse(victim.has(dazed))
            assertFalse(victim.has(maimed))

            calls.clear()
            val hotSource = world.unit("Warrior", world.a).also { it.give(hot) }
            val victim2 = world.unit("Warrior")
            VpPlague.doPlagueTransfer(hotSource, victim2, attacking = true, roll = miss)
            assertEquals(emptyList<Int>(), calls)
            assertTrue(victim2.has(onFire))
        }
    }

    @Test
    fun aRowAppliesWhenTheRollIsAtMostItsChance() {
        val game = VpPlagueFixture.game()
        val table = listOf(Triple(0, 1, false), Triple(1, 1, true), Triple(50, 50, true), Triple(50, 51, false), Triple(99, 99, true), Triple(99, 100, false))
        val names = table.map { (chance, _, _) -> chancePromotion(game, "Chance$chance", dazed, chance) }
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            for ((index, entry) in table.withIndex()) {
                val (_, rolled, expected) = entry
                val source = world.unit("Warrior", world.a).also { it.give(names[index]) }
                val victim = world.unit("Warrior")
                var calls = 0
                VpPlague.doPlagueTransfer(source, victim, attacking = true) { _, _, _ -> calls++; rolled }
                assertEquals("$entry", expected, victim.has(dazed))
                assertEquals(1, calls)
            }
        }
    }

    @Test
    fun theDefaultRollIsVpsFormulaOnHistoriaIdsTurnAndMapSeed() {
        val game = VpPlagueFixture.game()
        val dazer = chancePromotion(game, "Dazer50", dazed, 50)
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a).also { it.give(dazer) }
            val seed = game.tileMap.mapParameters.seed.toUInt()
            val seen = HashSet<Int>()
            val victims = game.tileMap.values.filter { it.getUnits().none() }.take(24).map { game.addUnit("Warrior", world.b, it) }
            for (victim in victims) {
                val expected = randRangeInclusive(seed, 42, 1, 100, VpSeeder.fromRaw(0x09527e40u).mix(source.id).mix(victim.id).mix(2))
                assertEquals(expected, VpPlague.rollPercent(source, victim, 2))
                assertEquals(expected, VpPlague.rollPercent(source, victim, 2))
                assertTrue(expected in 1..100)
                seen += expected
                VpPlague.doPlagueTransfer(source, victim, attacking = true)
                assertEquals("roll $expected", expected <= 50, victim.has(dazed))
            }
            assertTrue(victims.any { it.has(dazed) } && victims.any { !it.has(dazed) })
            assertTrue(seen.size > 8)
            // the count and the turn are part of the key
            assertNotEquals((1..30).map { VpPlague.rollPercent(source, victims[0], it) }.toSet().size, 1)
            val before = victims.map { VpPlague.rollPercent(source, it, 2) }
            game.gameInfo.turns = 43
            assertNotEquals(before, victims.map { VpPlague.rollPercent(source, it, 2) })
        }
    }

    // ---- plague strength, replacement, no refresh ----

    @Test
    fun aStrongerPlagueOfTheSameIdRefusesAWeakerOne() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val boarder = world.unit("Warrior", world.a).also { it.give(boardingParty1) }
            val ship = world.unit("Trireme").also { it.give(boarded2) }
            VpPlague.doPlagueTransfer(boarder, ship, attacking = true)
            assertTrue(ship.has(boarded2))
            assertFalse(ship.has(boarded1))
            assertNull(ship.gained(boarded1))
            // the same through a plain gain
            ship.give(boarded1)
            assertFalse(ship.has(boarded1))
        }
    }

    @Test
    fun aStrongerPlagueReplacesTheWeakerOneAndItsGainedTurn() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val ship = world.unit("Trireme")
            ship.give(boarded1)
            assertEquals(42, ship.gained(boarded1))
            game.gameInfo.turns = 50
            val boarder = world.unit("Warrior", world.a).also { it.give(boardingParty3) }
            VpPlague.doPlagueTransfer(boarder, ship, attacking = true)
            assertFalse(ship.has(boarded1))
            assertNull(ship.gained(boarded1))
            assertTrue(ship.has(boarded2))
            assertEquals(50, ship.gained(boarded2))
        }
    }

    @Test
    fun plaguesOfEqualPriorityAndOfOtherIdsCoexist() {
        val game = VpPlagueFixture.game()
        promotion(game, "Boarded Twin", "Unavailable", "VP plague ID [1] priority [0] duration [1]")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val ship = world.unit("Trireme")
            ship.give(boarded1, "Boarded Twin", dazed, onFire)
            assertTrue(listOf(boarded1, "Boarded Twin", dazed, onFire).all { ship.has(it) })
            // a plague of ID 1 and priority 1 beats both ID 1 holders but touches no other ID
            ship.give(boarded2)
            assertFalse(ship.has(boarded1))
            assertFalse(ship.has("Boarded Twin"))
            assertTrue(ship.has(dazed) && ship.has(onFire) && ship.has(boarded2))
        }
    }

    @Test
    fun aPlagueAlreadyHeldIsNotRefreshed() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a).also { it.give(concussiveHit) }
            val victim = world.unit("Warrior")
            VpPlague.doPlagueTransfer(source, victim, attacking = true)
            game.gameInfo.turns = 50
            VpPlague.doPlagueTransfer(source, victim, attacking = true)
            assertEquals(42, victim.gained(dazed))
        }
    }

    @Test
    fun hasPlagueAndRemovePlagueFollowIdAndPriorityRules() {
        val game = VpPlagueFixture.game()
        promotion(game, "Boarded Twin", "Unavailable", "VP plague ID [1] priority [0] duration [1]")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val unit = world.unit("Warrior")
            assertFalse(VpPlague.hasPlague(unit, -1))
            unit.give(concussiveHit)
            assertFalse(VpPlague.hasPlague(unit, -1))
            unit.give(boarded1, dazed)
            assertTrue(VpPlague.hasPlague(unit, 1, 0))
            assertFalse(VpPlague.hasPlague(unit, 1, 1))
            assertFalse(VpPlague.hasPlague(unit, 4))
            assertTrue(VpPlague.hasPlague(unit, 2))
            assertTrue(VpPlague.hasPlague(unit, -1, 99))
            VpPlague.removePlague(unit, 1, 0)
            assertTrue(unit.has(boarded1))
            VpPlague.removePlague(unit, 1, 1)
            assertFalse(unit.has(boarded1))
            assertTrue(unit.has(dazed))
            VpPlague.removePlague(unit, 2)
            assertFalse(unit.has(dazed))
            unit.give(boarded2)
            VpPlague.removePlague(unit, 1)
            assertFalse(unit.has(boarded2))
        }
    }

    @Test
    fun aTransferGivesNoXpAndNoPromotionCount() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a).also { it.give(concussiveHit) }
            val victim = world.unit("Warrior").also { it.promotions.XP = 10 }
            val count = victim.promotions.numberOfPromotions
            VpPlague.doPlagueTransfer(source, victim, attacking = true)
            assertTrue(victim.has(dazed))
            assertEquals(10, victim.promotions.XP)
            assertEquals(count, victim.promotions.numberOfPromotions)
        }
    }

    @Test
    fun movementIsCutToTheNewMaximumOnlyWhenAboveIt() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a).also { it.give(maim) }
            val full = world.unit("Warrior")
            assertEquals(2f, full.currentMovement)
            VpPlague.doPlagueTransfer(source, full, attacking = true)
            assertEquals(1, full.getMaxMovement())
            assertEquals(1f, full.currentMovement)

            val tired = world.unit("Warrior").also { it.currentMovement = 0.5f }
            VpPlague.doPlagueTransfer(source, tired, attacking = true)
            assertEquals(0.5f, tired.currentMovement)
        }
    }

    @Test
    fun aRowThatInflictsAPromotionWithoutPlagueDataIsRefusedByAnyHeldPlagueAsVpsIdMinusOneDoes() {
        val game = VpPlagueFixture.game()
        promotion(game, "Plain", "Unavailable")
        promotion(game, "Plainer", "Inflicts VP plague [Plain] on [Land] units with a [100]% chance")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a).also { it.give("Plainer") }
            val clean = world.unit("Warrior")
            val plagued = world.unit("Warrior").also { it.give(dazed) }
            VpPlague.doPlagueTransfer(source, clean, attacking = true)
            VpPlague.doPlagueTransfer(source, plagued, attacking = true)
            assertTrue(clean.has("Plain"))
            assertFalse(plagued.has("Plain"))
            assertTrue(plagued.has(dazed))
        }
    }

    @Test
    fun aTransferOfAnEqualPriorityPlagueOfAnotherPromotionIsNotRefused() {
        val game = VpPlagueFixture.game()
        promotion(game, "Boarded Twin", "Unavailable", "VP plague ID [1] priority [0] duration [1]")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val boarder = world.unit("Warrior", world.a).also { it.give(boardingParty1) }
            val ship = world.unit("Trireme").also { it.give("Boarded Twin") }
            VpPlague.doPlagueTransfer(boarder, ship, attacking = true)
            assertTrue(ship.has(boarded1) && ship.has("Boarded Twin"))
        }
    }

    @Test
    fun removePlagueWithIdMinusOneRemovesEveryPlagueAndNoOtherPromotion() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val unit = world.unit("Warrior")
            unit.give(dazed, onFire, concussiveHit)
            VpPlague.removePlague(unit, -1)
            assertFalse(unit.has(dazed) || unit.has(onFire))
            assertTrue(unit.has(concussiveHit))
        }
    }

    @Test
    fun aRecipientThatTheGainDestroysStaysDestroyedWithoutFailure() {
        val game = VpPlagueFixture.game()
        val doomed = game.createBaseUnit("Melee", "[This Unit] is destroyed <upon gaining the [$maimed] promotion>")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val source = world.unit("Warrior", world.a).also { it.give(maim) }
            val victim = game.addUnit(doomed.name, world.b, game.getTile(0, 2))
            VpPlague.doPlagueTransfer(source, victim, attacking = true)
            assertTrue(victim.isDestroyed)
            assertEquals(0f, victim.currentMovement)
        }
    }

    // ---- blocked promotions ----

    @Test
    fun gainingABlockerFillsTheSetAndRemovesTheHeldBlockedPromotion() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val ship = world.unit("Trireme")
            ship.give(boarded1)
            assertTrue(ship.has(boarded1))
            ship.give(indomitable)
            assertEquals(setOf(boarded1, boarded2), ship.promotions.vpBlockedPromotions)
            assertFalse(ship.has(boarded1))
            assertNull(ship.gained(boarded1))
            assertTrue(VpPlague.isPromotionBlocked(ship, boarded2))
            ship.give(boarded2)
            assertFalse(ship.has(boarded2))
        }
    }

    @Test
    fun theBlockedSetIsNotReferenceCounted() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val ship = world.unit("Trireme")
            ship.give(boardingParty2, indomitable, riachuelo)
            // losing one of three blockers unblocks what all of them block, as CvUnit::SetPromotionBlocked erases the name
            ship.promotions.removePromotion(boardingParty2)
            assertTrue(ship.has(indomitable) && ship.has(riachuelo))
            assertEquals(emptySet<String>(), ship.promotions.vpBlockedPromotions)
            ship.give(boarded1)
            assertTrue(ship.has(boarded1))
        }
    }

    @Test
    fun aPromotionThatBlocksItselfDoesNotHangAndIsNotBlocked() {
        val game = VpPlagueFixture.game()
        promotion(game, "Selfblock", "Blocks VP promotion [Selfblock]", "Blocks VP promotion [$dazed]")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val unit = world.unit("Warrior")
            unit.give("Selfblock")
            assertTrue(unit.has("Selfblock"))
            assertEquals(setOf(dazed), unit.promotions.vpBlockedPromotions)
            unit.promotions.removePromotion("Selfblock")
            assertEquals(emptySet<String>(), unit.promotions.vpBlockedPromotions)
        }
    }

    @Test
    fun aBlockedPromotionTheRulesetLacksIsLeftHeldWithoutFailing() {
        val game = VpPlagueFixture.game()
        promotion(game, "Veto", "Blocks VP promotion [Gone]")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val unit = world.unit("Warrior")
            unit.promotions.promotions.add("Gone")
            unit.give("Veto")
            assertTrue(unit.has("Veto") && unit.has("Gone"))
            assertEquals(setOf("Gone"), unit.promotions.vpBlockedPromotions)
        }
    }

    @Test
    fun aSelfBlockingPromotionThatAnotherBlockerRemovesStaysBlocked() {
        val game = VpPlagueFixture.game()
        promotion(game, "Selfblock", "Blocks VP promotion [Selfblock]")
        promotion(game, "Veto", "Blocks VP promotion [Selfblock]")
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val unit = world.unit("Warrior")
            unit.give("Selfblock", "Veto")
            assertFalse(unit.has("Selfblock"))
            assertEquals(setOf("Selfblock"), unit.promotions.vpBlockedPromotions)
        }
    }

    @Test
    fun aBlockerOfOnePlagueLeavesOtherPlaguesAlone() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val unit = world.unit("Warrior")
            unit.give(dazed, statueOfZeus)
            assertTrue(unit.has(dazed))
            assertEquals(setOf(pow), unit.promotions.vpBlockedPromotions)
        }
    }

    // ---- gains and losses ----

    @Test
    fun aPlagueIsGainedWithItsTurnAndLosingItErasesTheTurn() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val unit = world.unit("Warrior")
            unit.give(dazed, concussiveHit)
            assertEquals(mapOf(dazed to 42), unit.promotions.plagueGainedTurns)
            unit.promotions.removePromotion(dazed)
            assertEquals(emptyMap<String, Int>(), unit.promotions.plagueGainedTurns)
            VpPlague.setTurnPromotionGained(unit, dazed, 7)
            assertEquals(7, unit.gained(dazed))
            VpPlague.setTurnPromotionGained(unit, dazed, 0)
            assertNull(unit.gained(dazed))
            VpPlague.setTurnPromotionGained(unit, dazed, 3)
            VpPlague.setTurnPromotionGained(unit, dazed, -1)
            assertNull(unit.gained(dazed))
        }
    }

    @Test
    fun aWorkSlowingPlagueNeedsAUnitThatCanBuildImprovements() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val settler = world.unit("Settler")
            val warrior = world.unit("Warrior")
            val worker = world.unit("Worker")
            for (unit in listOf(settler, warrior)) {
                unit.give(pow, dazed)
                assertFalse(unit.has(pow))
                assertNull(unit.gained(pow))
                assertTrue(unit.has(dazed))
            }
            worker.give(pow)
            assertTrue(worker.has(pow))
            assertEquals(42, worker.gained(pow))
        }
    }

    @Test
    fun theBlockedSetAndTheGainedTurnsSurviveCloneEqualsAndJson() {
        val game = VpPlagueFixture.game()
        withSwitch(game) {
            val world = VpPlagueFixture.World(game)
            val ship = world.unit("Trireme")
            ship.give(indomitable, dazed)
            val promotions = ship.promotions
            assertEquals(setOf(boarded1, boarded2), promotions.vpBlockedPromotions)

            val clone = promotions.clone()
            assertEquals(promotions, clone)
            clone.vpBlockedPromotions.add("X")
            assertNotEquals(promotions, clone)
            assertEquals(setOf(boarded1, boarded2), promotions.vpBlockedPromotions)

            val loaded = json().fromJson(UnitPromotions::class.java, json().toJson(promotions))
            assertEquals(setOf(boarded1, boarded2), loaded.vpBlockedPromotions)
            assertEquals(mapOf(dazed to 42), loaded.plagueGainedTurns)
            assertEquals(promotions, loaded)

            val onlyBlocked = UnitPromotions().apply { vpBlockedPromotions.add(dazed) }
            assertNotEquals(UnitPromotions(), onlyBlocked)
        }
    }

    @Test
    fun aSaveWithoutTheBlockedSetLoadsWithAnEmptyOne() {
        val loaded = json().fromJson(UnitPromotions::class.java, """{"XP":15,"promotions":["Shock I"],"numberOfPromotions":1}""")
        assertEquals(emptySet<String>(), loaded.vpBlockedPromotions)
        assertEquals(15, loaded.XP)
        assertEquals("""{"XP":15,"promotions":["Shock I"],"numberOfPromotions":1}""", json().toJson(loaded))
    }

    @Test
    fun theSwitchAndThePrisonersOfWarConstantDefaultToOff() {
        val constants = com.unciv.models.ModConstants()
        assertFalse(constants.plagueLikeVp)
        assertEquals("", constants.prisonersOfWarPromotion)
    }

    // ---- switch off ----

    @Test
    fun withTheSwitchOffAgainLosingAPromotionLeavesTheRecordedStateAlone() {
        val game = VpPlagueFixture.game()
        val world = VpPlagueFixture.World(game)
        val ship = world.unit("Trireme")
        withSwitch(game) { ship.give(dazed, indomitable) }
        assertEquals(mapOf(dazed to 42), ship.promotions.plagueGainedTurns)
        assertEquals(setOf(boarded1, boarded2), ship.promotions.vpBlockedPromotions)
        withSwitch(game, on = false) {
            ship.promotions.removePromotion(dazed)
            ship.promotions.removePromotion(indomitable)
        }
        assertEquals(mapOf(dazed to 42), ship.promotions.plagueGainedTurns)
        assertEquals(setOf(boarded1, boarded2), ship.promotions.vpBlockedPromotions)
    }

    @Test
    fun withTheSwitchOffNoPlagueRuleRuns() {
        val game = VpPlagueFixture.game()
        withSwitch(game, on = false) {
            val world = VpPlagueFixture.World(game)
            val ship = world.unit("Trireme")
            ship.give(boarded2, boarded1)
            assertTrue(ship.has(boarded1) && ship.has(boarded2))
            ship.give(indomitable, dazed)
            assertTrue(ship.has(boarded1) && ship.has(boarded2) && ship.has(dazed))
            assertEquals(emptySet<String>(), ship.promotions.vpBlockedPromotions)
            assertEquals(emptyMap<String, Int>(), ship.promotions.plagueGainedTurns)
            val settler = world.unit("Settler")
            settler.give(pow)
            assertTrue(settler.has(pow))
            ship.promotions.removePromotion(indomitable)
            assertFalse(ship.has(indomitable))
        }
    }
}
