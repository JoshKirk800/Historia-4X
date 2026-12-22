package com.unciv.logic.battle

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.LocationAction
import com.unciv.logic.civilization.NotificationCategory
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.mapunit.VpPlague
import com.unciv.logic.map.mapunit.VpPlagueFixture
import com.unciv.logic.map.mapunit.VpPlagueFixture.boardingParty1
import com.unciv.logic.map.mapunit.VpPlagueFixture.boardingParty3
import com.unciv.logic.map.mapunit.VpPlagueFixture.boarded1
import com.unciv.logic.map.mapunit.VpPlagueFixture.boarded2
import com.unciv.logic.map.mapunit.VpPlagueFixture.concussiveHit
import com.unciv.logic.map.mapunit.VpPlagueFixture.dazed
import com.unciv.logic.map.mapunit.VpPlagueFixture.greekFire
import com.unciv.logic.map.mapunit.VpPlagueFixture.indomitable
import com.unciv.logic.map.mapunit.VpPlagueFixture.maimed
import com.unciv.logic.map.mapunit.VpPlagueFixture.pow
import com.unciv.logic.map.mapunit.VpPlagueFixture.onFire
import com.unciv.logic.map.tile.Tile
import com.unciv.models.ruleset.unit.BaseUnit
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Slice P4: combat hands plagues over: in a melee attack on a unit (V:CvUnitCombat.cpp:201-206), a ranged attack on a unit (V:CvUnitCombat.cpp:612-637) and an air strike on a unit (V:CvUnitCombat.cpp:1425-1448). The plagues, their inflictors and blockers are those of [VpPlagueFixture].
 *
 * Damage arithmetic of these fights is never worked by hand here: each fight is played twice on the same layout (the plague switch on and off) or against a unit that already had the ailment,
 * because what is under test is WHEN the ailment lands (before or after the damage is worked out), not the damage formula.
 */
@RunWith(BaseTestRunner::class)
class VpPlagueCombatTests {
    private val poke = "Defensive Poke"       // Dazed on Land units, only when defending
    private val sting = "Air Sting"           // Dazed on Air units, only when defending
    private val enslave = "Enslave"           // Prisoners of War on Land units, only when attacking: a plague that slows work, which only a unit that can build may gain
    private val unchain = "Unchain"           // a plague (ID 9) that blocks Indomitable, which blocks Boarded I and II
    private val unchaining = "Unchaining"     // gives Unchain to Water units when attacking
    private val bulwark = "Bulwark"           // a plague (ID 10) of 50 air defense
    private val bulwarking = "Bulwarking"     // gives Bulwark to Land units when attacking
    private val halfMaim = "Half Maim"        // Maimed on Land units, 50% chance, only when attacking

    /** Two civilizations at war and a third, each with a city when [cities]. [a] and [b] are human players when asked, since only those keep notifications. */
    private inner class Scene(val game: TestGame, humanA: Boolean, humanB: Boolean, cities: Boolean) {
        val a: Civilization = game.addCiv(isPlayer = humanA)
        val b: Civilization = game.addCiv(isPlayer = humanB)
        val c: Civilization = game.addCiv()

        init {
            for ((x, y) in listOf(a to b, a to c, b to c)) {
                x.diplomacyFunctions.makeCivilizationsMeet(y)
                x.getDiplomacyManager(y)!!.declareWar()
            }
            if (cities) {
                game.addCity(a, game.getTile(0, 0))
                game.addCity(b, game.getTile(3, 0))
                game.addCity(c, game.getTile(-3, 0))
            }
        }

        fun tile(x: Int, y: Int = 0): Tile = game.getTile(x, y)

        /** A unit of the ruleset on a land tile, or a coast tile for a ship; [promotions] are given free. */
        fun unit(name: String, civ: Civilization, x: Int, y: Int = 0, vararg promotions: String, health: Int = 100): MapUnit {
            val tile = if (game.ruleset.units[name]!!.isWaterUnit) game.setTileTerrain(tile(x, y).position, "Coast") else tile(x, y)
            val unit = game.addUnit(name, civ, tile)
            for (promotion in promotions) unit.promotions.addPromotion(promotion, true)
            unit.health = health
            return unit
        }

        private fun custom(type: String, civ: Civilization, x: Int, y: Int, promotions: Array<out String>, health: Int, vararg uniques: String,
                           setup: BaseUnit.() -> Unit): MapUnit {
            val base = game.createBaseUnit(type, *uniques).apply(setup)
            return unit(base.name, civ, x, y, *promotions, health = health)
        }

        fun swordsman(civ: Civilization, x: Int, y: Int = 0, vararg promotions: String, health: Int = 100) =
            custom("Sword", civ, x, y, promotions, health) { strength = 20; movement = 2 }

        /** [range] 0 is a unit with a ranged strength that cannot shoot. */
        fun archer(civ: Civilization, x: Int, y: Int = 0, vararg promotions: String, range: Int = 2, health: Int = 100) =
            custom("Archery", civ, x, y, promotions, health) { strength = 20; rangedStrength = 20; this.range = range; movement = 2 }

        fun bomber(civ: Civilization, x: Int = 0, vararg promotions: String) =
            custom("Bomber", civ, x, 0, promotions, 100) { strength = 45; rangedStrength = 45; range = 8; movement = 2 }

        fun fighter(civ: Civilization, x: Int, vararg promotions: String) =
            custom("Fighter", civ, x, 0, promotions, 100, "[100]% chance to intercept air attacks") {
                strength = 45; rangedStrength = 45; range = 8; movement = 2; interceptRange = 8
            }
    }

    /** Runs [block] on a fresh BNW game with the plague switch [on]; the shared constants are put back afterwards. */
    private fun scenario(on: Boolean = true, humanA: Boolean = false, humanB: Boolean = false, cities: Boolean = false, airDefenseLikeVp: Boolean = false,
                         airInterceptionLikeVp: Boolean = false, block: Scene.() -> Unit) {
        val game = VpPlagueFixture.game()
        VpPlagueFixture.promotion(game, poke, "Unavailable", "Inflicts VP plague [$dazed] on [Land] units with a [100]% chance <when defending>")
        VpPlagueFixture.promotion(game, sting, "Unavailable", "Inflicts VP plague [$dazed] on [Air] units with a [100]% chance <when defending>")
        VpPlagueFixture.promotion(game, enslave, "Unavailable", "Inflicts VP plague [$pow] on [Land] units with a [100]% chance <when attacking>")
        VpPlagueFixture.promotion(game, unchain, "Unavailable", "VP plague ID [9] priority [0] duration [1]", "Blocks VP promotion [$indomitable]")
        VpPlagueFixture.promotion(game, unchaining, "Unavailable", "Inflicts VP plague [$unchain] on [Water] units with a [100]% chance <when attacking>")
        VpPlagueFixture.promotion(game, bulwark, "Unavailable", "VP plague ID [10] priority [0] duration [1]", "[50] air defense")
        VpPlagueFixture.promotion(game, bulwarking, "Unavailable", "Inflicts VP plague [$bulwark] on [Land] units with a [100]% chance <when attacking>")
        VpPlagueFixture.promotion(game, halfMaim, "Unavailable", "Inflicts VP plague [$maimed] on [Land] units with a [50]% chance <when attacking>")
        val constants = game.ruleset.modOptions.constants
        val old = listOf(constants.plagueLikeVp, constants.combatHealthStrengthLikeVp, constants.airDefenseLikeVp, constants.airInterceptionLikeVp)
        try {
            constants.plagueLikeVp = on
            constants.combatHealthStrengthLikeVp = true
            constants.airDefenseLikeVp = airDefenseLikeVp
            constants.airInterceptionLikeVp = airInterceptionLikeVp
            Scene(game, humanA, humanB, cities).block()
        } finally {
            constants.plagueLikeVp = old[0]
            constants.combatHealthStrengthLikeVp = old[1]
            constants.airDefenseLikeVp = old[2]
            constants.airInterceptionLikeVp = old[3]
        }
    }

    private fun fight(attacker: MapUnit, defender: MapUnit) = Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(defender))

    private fun MapUnit.has(promotion: String) = promotion in promotions.promotions

    private fun MapUnit.held(): Set<String> = promotions.promotions.toSet()

    // region melee on a unit

    @Test
    fun aMeleeAttackerGivesTheDefenderTheAilmentAndTheMeleeDefenderGivesNothingBack() = scenario {
        val attacker = swordsman(a, -2, 0, concussiveHit)
        val defender = swordsman(b, -1)
        fight(attacker, defender)
        assertEquals(setOf(dazed), defender.held())
        assertEquals(emptySet<String>(), attacker.held() - concussiveHit)
    }

    @Test
    fun theDamageOfThatMeleeAttackIsTheSameAsWithoutTheSwitch() {
        // Dazed is -15% strength: on the defender before the damage was worked out it would change what the attacker deals, on the attacker what it takes back
        fun played(on: Boolean, attackerPromotion: String?, defenderPromotion: String?): Triple<Battle.DamageDealt, Int, Int> {
            var result: Triple<Battle.DamageDealt, Int, Int>? = null
            scenario(on) {
                val attacker = swordsman(a, -2, 0, *listOfNotNull(attackerPromotion).toTypedArray())
                val defender = swordsman(b, -1, 0, *listOfNotNull(defenderPromotion).toTypedArray())
                result = Triple(fight(attacker, defender), attacker.health, defender.health)
            }
            return result!!
        }

        val without = played(false, concussiveHit, poke)
        assertEquals(played(true, null, null), played(false, null, null)) // nothing is inflicted when no one inflicts
        val dazedDefender = played(false, null, dazed)
        val dazedAttacker = played(false, dazed, null)
        assertNotEquals("the ailment must matter for this layout", without.first.attackerDealt, dazedDefender.first.attackerDealt)
        assertNotEquals("the ailment must matter for this layout", without.first.defenderDealt, dazedAttacker.first.defenderDealt)
        // both ways at once: defender dazed by the attacker, attacker dazed by the defender (a defensive row), neither changing this fight
        assertEquals(without, played(true, concussiveHit, poke))
    }

    @Test
    fun aMeleeDefenderThatCannotShootGivesTheAttackerItsDefensiveAilment() = scenario {
        val attacker = swordsman(a, -2)
        val defender = swordsman(b, -1, 0, poke)
        fight(attacker, defender)
        assertEquals(setOf(dazed), attacker.held())
        assertEquals(emptySet<String>(), defender.held() - poke)
    }

    @Test
    fun aDefenderThatCanShootDoesNotGiveItsDefensiveAilmentInMelee() = scenario {
        val attacker = swordsman(a, -2, 0, concussiveHit)
        val defender = archer(b, -1, 0, poke)
        fight(attacker, defender)
        assertEquals("the attacker still infects", setOf(dazed, poke), defender.held())
        assertEquals(emptySet<String>(), attacker.held() - concussiveHit)
    }

    @Test
    fun aDefenderWithRangedStrengthButNoRangeCannotShootSoItGivesTheAilment() = scenario {
        val attacker = swordsman(a, -2)
        val defender = archer(b, -1, 0, poke, range = 0)
        fight(attacker, defender)
        assertEquals(setOf(dazed), attacker.held())
    }

    @Test
    fun theAttackingAndDefendingFlagsOfTheRowsDecideWhichSideGives() = scenario {
        // Concussive Hit only when attacking: as a defender it gives nothing; the defensive poke only when defending
        val attacker = swordsman(a, -2, 0, poke)
        val defender = swordsman(b, -1, 0, concussiveHit)
        fight(attacker, defender)
        assertEquals(emptySet<String>(), defender.held() - concussiveHit)
        assertEquals(emptySet<String>(), attacker.held() - poke)
    }

    @Test
    fun aMeleeAttackOnACityAndAnAttackByACityGiveNoAilmentAndDoNotFail() = scenario(cities = true) {
        val attacker = swordsman(a, 2, 0, concussiveHit, poke)
        fight(attacker, swordsman(b, 3, 1)) // a unit next to the city, for a normal fight first
        val city = b.cities.first()
        attacker.health = 100
        Battle.takeDamage(MapUnitCombatant(attacker), CityCombatant(city))
        assertEquals(setOf(concussiveHit, poke), attacker.held())
        val defender = swordsman(a, 1, 0, poke)
        Battle.takeDamage(CityCombatant(city), MapUnitCombatant(defender))
        assertEquals(setOf(poke), defender.held())
    }

    @Test
    fun aMeleeAttackOnACivilianCapturesItWithoutCombatTransfer() = scenario {
        val attacker = swordsman(a, -2, 0, concussiveHit)
        val worker = unit("Worker", b, -1)
        fight(attacker, worker)
        assertFalse("capture does not transfer Dazed", worker.has(dazed))
        assertTrue("capture gives POW", worker.has(pow))
        assertTrue("captured", worker.isDestroyed || worker.civ == a)
        assertTrue(a.units.getCivUnits().none { it.has(dazed) })
    }

    @Test
    fun aMeleeFightIsPlayedAgainstAnAilmentGivenByADefenderThatDiesInIt() = scenario {
        // the defender is infected by the attacker and infects the attacker before the damage is dealt: it does not matter that it dies in it
        val attacker = swordsman(a, -2, 0, concussiveHit)
        val defender = swordsman(b, -1, 0, poke, health = 1)
        fight(attacker, defender)
        assertTrue(defender.health <= 0)
        assertTrue("the dead defender still infected the attacker", attacker.has(dazed))
    }

    // endregion

    // region ranged on a unit

    @Test
    fun aRangedAttackGivesTheDefenderTheAilmentButTheDefenderGivesNothingBack() = scenario {
        val attacker = archer(a, -3, 0, concussiveHit)
        val defender = swordsman(b, -1, 0, poke)
        fight(attacker, defender)
        assertEquals(setOf(poke, dazed), defender.held())
        assertEquals(setOf(concussiveHit), attacker.held())
    }

    @Test
    fun theDamageOfThatRangedAttackIsTheSameAsWithoutTheSwitch() {
        fun played(on: Boolean, defenderPromotion: String?): Pair<Battle.DamageDealt, Int> {
            var result: Pair<Battle.DamageDealt, Int>? = null
            scenario(on) {
                val attacker = archer(a, -3, 0, concussiveHit)
                val defender = swordsman(b, -1, 0, *listOfNotNull(defenderPromotion).toTypedArray())
                result = fight(attacker, defender) to defender.health
            }
            return result!!
        }
        val with = played(true, null)
        assertEquals(played(false, null), with)
        assertNotEquals("the ailment must matter for this layout", with.first.attackerDealt, played(false, dazed).first.attackerDealt)
    }

    @Test
    fun aRangedAttackOnACivilianGivesTheAilmentToo() = scenario {
        val attacker = archer(a, -3, 0, concussiveHit)
        val worker = unit("Worker", b, -1)
        fight(attacker, worker)
        assertEquals(setOf(dazed), worker.held())
    }

    @Test
    fun aRangedAttackOnACityGivesNothingAndDoesNotFail() = scenario(cities = true) {
        val attacker = archer(a, 1, 0, concussiveHit)
        Battle.takeDamage(MapUnitCombatant(attacker), CityCombatant(b.cities.first()))
        assertEquals(setOf(concussiveHit), attacker.held())
    }

    @Test
    fun theExtraRangedAttackOfAMeleeUnitGivesTheRowsOfTheRealUnitAndOnlyForwards() = scenario {
        // An Impi throws its spear first; a defender that then withdraws is not fought in melee, so only the throw can have infected
        val withdraws = game.createUnitPromotion("Withdraws before melee combat <with [100]% chance>").name
        val impi = unit("Impi", a, 0, 0, concussiveHit)
        val defender = unit("Warrior", b, 1, 0, poke, withdraws)
        Battle.attack(MapUnitCombatant(impi), MapUnitCombatant(defender))
        assertTrue("the defender withdrew, no melee followed", defender.currentTile != tile(1, 0))
        assertEquals(setOf(poke, withdraws, dazed), defender.held())
        assertEquals("the throw is ranged: the defender does not infect back", setOf(concussiveHit), impi.held())
    }

    // endregion

    // region air strikes

    @Test
    fun anAirStrikeGivesTheAilmentBeforeItsDamageIsWorkedOutSoItChangesThatVeryAttack() {
        // Greek Fire: On Fire is +20% damage taken, and CvUnitCombat::GenerateAirCombatInfo gives it before CvUnit::GetAirCombatDamage
        fun played(on: Boolean): Pair<Int, Boolean> {
            var result: Pair<Int, Boolean>? = null
            scenario(on, cities = true) {
                val defender = swordsman(b, 2)
                val bomber = bomber(a, 0, greekFire)
                result = fight(bomber, defender).attackerDealt to defender.has(onFire)
            }
            return result!!
        }
        val (without, withoutFire) = played(false)
        val (with, withFire) = played(true)
        assertFalse(withoutFire)
        assertTrue(withFire)
        assertNotEquals(without, with)
        assertEquals(without * 120 / 100, with)
    }

    @Test
    fun greekFireBurnsALandUnitAndAShip() = scenario(cities = true) {
        val bomber = bomber(a, 0, greekFire)
        val land = swordsman(b, 2)
        val ship = unit("Trireme", b, 2, 1)
        fight(bomber, land)
        fight(bomber, ship)
        assertTrue(land.has(onFire))
        assertTrue(ship.has(onFire))
    }

    @Test
    fun theDefenderGivesItsAilmentToABomberBeforeTheBombersDamageIsWorkedOutToo() {
        // a defensive Dazed on air units: -15% strength for the bomber in the very attack that is made
        fun played(on: Boolean, bomberPromotion: String?): Pair<Int, Set<String>> {
            var result: Pair<Int, Set<String>>? = null
            scenario(on, cities = true) {
                val bomber = bomber(a, 0, *listOfNotNull(bomberPromotion).toTypedArray())
                val defender = swordsman(b, 2, 0, sting)
                result = fight(bomber, defender).attackerDealt to bomber.held()
            }
            return result!!
        }
        val reference = played(false, dazed) // a bomber that was Dazed already
        val plain = played(false, null)
        assertNotEquals("the ailment must matter for this layout", plain.first, reference.first)
        val infected = played(true, null)
        assertEquals(reference.first, infected.first)
        assertEquals(setOf(dazed), infected.second)
    }

    @Test
    fun theDefendersAirStrikeDefenceDamageDecidesWhetherItGivesItsAilmentBack() {
        // Without airDefenseLikeVp the defender's reply is the ordinary retaliation: a unit has one, a civilian none
        scenario(cities = true) {
            val bomber = bomber(a)
            fight(bomber, swordsman(b, 2, 0, sting))
            assertTrue(bomber.has(dazed))
        }
        scenario(cities = true) {
            val bomber = bomber(a)
            fight(bomber, unit("Worker", b, 2).also { it.promotions.addPromotion(sting, true) })
            assertFalse("a civilian does not answer a bombing", bomber.has(dazed))
        }
        // With airDefenseLikeVp it is CvUnit::GetAirStrikeDefenseDamage: Air Defense plus 0-4 (from the turn and the bomber's tile)
        for (turnsWithDamage in listOf(true, false)) scenario(cities = true, airDefenseLikeVp = true) {
            val bomber = bomber(a)
            val defender = swordsman(b, 2, 0, sting)
            val turn = (1..300).first { turn ->
                game.gameInfo.turns = turn
                (BattleDamage.calculateDamageToAttacker(MapUnitCombatant(bomber), MapUnitCombatant(defender)) > 0) == turnsWithDamage
            }
            game.gameInfo.turns = turn
            fight(bomber, defender)
            assertEquals("turn $turn", turnsWithDamage, bomber.has(dazed))
        }
    }

    @Test
    fun theAirStrikeTransfersOnceSoARowThatTheFirstPassUnblockedStaysRefused() = scenario(cities = true) {
        // Boarded II (priority 1, tried first) is blocked by Indomitable; Unchain, tried next, takes Indomitable away. A second pass over the rows would then give Boarded II.
        val bomber = bomber(a, 0, boardingParty3, unchaining)
        val ship = unit("Trireme", b, 2, 0, indomitable)
        fight(bomber, ship)
        assertEquals(setOf(unchain), ship.held())
    }

    @Test
    fun theDefenderAnswersAnAirStrikeWhenTheAilmentOfTheAttackerGaveItAirDefence() = scenario(cities = true, airDefenseLikeVp = true) {
        // The attacker's ailment is handed over first, then the defender's air strike defence damage is asked: with the Bulwark it is 50 or more, without it at most 4
        val bomber = bomber(a, 0, bulwarking)
        val defender = swordsman(b, 2, 0, sting)
        game.gameInfo.turns = (1..300).first {
            game.gameInfo.turns = it
            BattleDamage.calculateDamageToAttacker(MapUnitCombatant(bomber), MapUnitCombatant(defender)) == 0
        }
        fight(bomber, defender)
        assertTrue(defender.has(bulwark))
        assertTrue("the defender answered", bomber.has(dazed))
    }

    @Test
    fun anInterceptedBomberAbortsBeforeAnythingIsTransferred() = scenario(cities = true, airInterceptionLikeVp = true) {
        val bomber = bomber(a, 0, greekFire)
        val target = swordsman(b, 2, 0, sting)
        val interceptor = fighter(c, -3, sting)
        val result = Battle.attack(MapUnitCombatant(bomber), MapUnitCombatant(target))
        assertTrue("intercepted: $result", result.defenderDealt > 0 && target.health == 100)
        assertEquals(emptySet<String>(), target.held() - sting)
        assertEquals("the interceptor's defensive ailment is no part of an interception", emptySet<String>(), bomber.held() - greekFire)
        assertEquals(emptySet<String>(), interceptor.held() - sting)
    }

    @Test
    fun aBombingOfACityAndAnAirSweepGiveNothingAndDoNotFail() = scenario(cities = true) {
        val bomber = bomber(a, 0, greekFire, sting)
        Battle.takeDamage(MapUnitCombatant(bomber), CityCombatant(b.cities.first()))
        assertEquals(setOf(greekFire, sting), bomber.held())

        val sweeper = fighter(a, 0, greekFire, sting)
        val defender = fighter(b, 3, greekFire, sting)
        Battle.takeDamage(MapUnitCombatant(sweeper), MapUnitCombatant(defender))
        assertEquals(setOf(greekFire, sting), sweeper.held())
        assertEquals(setOf(greekFire, sting), defender.held())
    }

    // endregion

    // region domains, blockers and priorities

    @Test
    fun boardingPartyInfectsShipsOnlyAndInBothDirections() = scenario {
        val attacker = unit("Trireme", a, -2)
        val defender = unit("Trireme", b, -1, 0, boardingParty1)
        fight(attacker, defender)
        assertEquals("a Boarding Party also gives when defending", setOf(boarded1), attacker.held())
        assertEquals(setOf(boardingParty1), defender.held())

        val raider = unit("Trireme", a, -4, 0, boardingParty1)
        val ship = unit("Trireme", b, -3)
        val land = swordsman(b, 0)
        fight(raider, ship)
        fight(raider, land)
        assertEquals(setOf(boarded1), ship.held())
        assertEquals("a land unit is not a Water unit", emptySet<String>(), land.held())

        val soldier = swordsman(a, 1)
        fight(soldier, unit("Trireme", b, 2, 0, boardingParty1))
        assertEquals(emptySet<String>(), soldier.held())
    }

    @Test
    fun aBlockerKeepsTheAilmentAwayAndAStrongerPlagueIsNotReplacedButAWeakerOneIs() = scenario {
        val blocked = unit("Trireme", b, -1, 0, indomitable)
        fight(unit("Trireme", a, -2, 0, boardingParty1), blocked)
        assertEquals(setOf(indomitable), blocked.held())

        val strong = unit("Trireme", b, -3, 0, boarded2)
        fight(unit("Trireme", a, -4, 0, boardingParty1), strong)
        assertEquals("Boarded I does not replace Boarded II", setOf(boarded2), strong.held())

        val weak = unit("Trireme", b, 1, 0, boarded1)
        fight(unit("Trireme", a, 2, 0, boardingParty3), weak)
        assertEquals("Boarded II replaces Boarded I", setOf(boarded2), weak.held())
    }

    // endregion

    // region switch, rolls, notifications

    @Test
    fun attemptedTransferIsAnnouncedEvenWhenTheRecipientCannotGainIt() = scenario(humanA = true, humanB = true) {
        fun Civilization.told() = notifications.filter { "Status Effect" in it.text }
        val attacker = archer(a, -3, 0, enslave)
        val soldier = swordsman(b, -1)
        fight(attacker, soldier)
        assertEquals("a unit that cannot build does not take a work rate plague", emptySet<String>(), soldier.held())
        assertEquals(1, b.told().size)
        val worker = unit("Worker", b, 1)
        fight(attacker, worker)
        assertEquals(setOf(pow), worker.held())
        assertEquals(2, b.told().size)
    }

    @Test
    fun withTheSwitchOffNoFightChangesAnyPromotionOrRecordsAnything() {
        fun played(rows: Boolean): List<Any> {
            val log = ArrayList<Any>()
            scenario(on = false, cities = true) {
                val sword = swordsman(a, -2, 0, *(if (rows) arrayOf(concussiveHit, poke, greekFire) else emptyArray()))
                val target = swordsman(b, -1, 0, *(if (rows) arrayOf(poke, concussiveHit) else emptyArray()))
                val shooter = archer(a, -2, 1, *(if (rows) arrayOf(concussiveHit) else emptyArray()))
                val bomber = bomber(a, 0, *(if (rows) arrayOf(greekFire) else emptyArray()))
                val ground = swordsman(b, 2, 0, *(if (rows) arrayOf(sting) else emptyArray()))
                for ((x, y) in listOf(sword to target, shooter to target, bomber to ground)) {
                    log.add(fight(x, y))
                    log.addAll(listOf(x.health, y.health, x.held() - setOf(concussiveHit, poke, greekFire), y.held() - setOf(concussiveHit, poke, sting)))
                    assertTrue(x.promotions.plagueGainedTurns.isEmpty() && y.promotions.plagueGainedTurns.isEmpty())
                    assertTrue(x.promotions.vpBlockedPromotions.isEmpty() && y.promotions.vpBlockedPromotions.isEmpty())
                }
            }
            return log
        }
        assertEquals(played(false), played(true))
    }

    @Test
    fun aRowOfOneHundredPercentDoesNotUseUpTheRollAndALowerChanceFollowsTheRollOfTheTransfer() = scenario {
        // Rows [Concussive Hit] 100% and [Half Maim] 50%: VP counts the rows of the attacker plus one (3) and the 100% row does not change that, so the roll is the one for 3
        val attacker = swordsman(a, -2, 0, concussiveHit, halfMaim)
        var infected = 0
        var spared = 0
        for (turn in 1..40) {
            game.gameInfo.turns = turn
            val defender = swordsman(b, -1)
            val expected = VpPlague.rollPercent(attacker, defender, 3) <= 50
            attacker.health = 100
            fight(attacker, defender)
            assertTrue("Concussive Hit always gives Dazed (turn $turn)", defender.has(dazed))
            assertEquals("turn $turn", expected, defender.has(maimed))
            if (expected) infected++ else spared++
            defender.destroy()
        }
        assertTrue("both outcomes of the roll occur: $infected/$spared", infected > 3 && spared > 3)

        val single = swordsman(a, -4, 0, halfMaim)
        for (turn in 1..40) {
            game.gameInfo.turns = turn
            val defender = swordsman(b, -3)
            val expected = VpPlague.rollPercent(single, defender, 2) <= 50
            single.health = 100
            fight(single, defender)
            assertEquals("turn $turn", expected, defender.has(maimed))
            defender.destroy()
        }
    }

    @Test
    fun plagueNotificationPrecedesSplashNotificationToTheSameOwner() = scenario(humanB = true) {
        val constants = game.ruleset.modOptions.constants
        val oldSplash = constants.splashDamageLikeVp
        try {
            constants.splashDamageLikeVp = true
            val splash = "Test splash"
            VpPlagueFixture.promotion(game, splash, "[5] splash damage from VP promotion")
            val attacker = archer(a, -2, 0, concussiveHit, splash)
            val defender = swordsman(b, 0)
            val neighbor = swordsman(b, -1, 0)
            a.viewableTiles = a.viewableTiles + neighbor.currentTile
            assertEquals(5, vpSplashAmount(attacker))
            assertTrue("collateral eligible", neighbor in vpAdjacentVictims(attacker, defender.currentTile))
            fight(attacker, defender)
            assertTrue(defender.has(dazed))
            assertTrue(neighbor.health < 100)
            val messages = b.notifications.map { it.text }.filter { "Status Effect" in it || "splash damage" in it }
            assertEquals(listOf(
                "[$dazed] Status Effect was inflicted on our [${defender.name}] by an enemy [${attacker.name}] during combat!",
                "An enemy [${attacker.name}] damaged our [${neighbor.name}] with splash damage"
            ), messages)
        } finally {
            constants.splashDamageLikeVp = oldSplash
        }
    }

    @Test
    fun theOwnerOfTheRecipientIsToldAlwaysAndTheOwnerOfTheSourceOnlyForAChanceBelowOneHundred() {
        fun Civilization.told() = notifications.filter { "Status Effect" in it.text }
        scenario(humanA = true, humanB = true) {
            val attacker = swordsman(a, -2, 0, concussiveHit)
            val defender = swordsman(b, -1)
            fight(attacker, defender)
            assertEquals(emptyList<String>(), a.told().map { it.text })
            val told = b.told().single()
            assertEquals("[$dazed] Status Effect was inflicted on our [${defender.name}] by an enemy [${attacker.name}] during combat!", told.text)
            assertEquals(listOf(attacker.name, defender.name), told.icons)
            assertEquals(NotificationCategory.War, told.category)
            val location = told.actions.filterIsInstance<LocationAction>().single().let {
                LocationAction::class.java.getDeclaredField("location").apply { isAccessible = true }.get(it)
            }
            assertEquals("located at the source", attacker.getTile().position, location)
            // VP also notifies when the recipient already has the plague.
            fight(attacker, defender)
            assertEquals(2, b.told().size)
        }
        scenario(humanA = true, humanB = true) {
            val attacker = swordsman(a, -2, 0, halfMaim)
            val defender = swordsman(b, -1)
            game.gameInfo.turns = (1..300).first { game.gameInfo.turns = it; VpPlague.rollPercent(attacker, defender, 2) <= 50 }
            fight(attacker, defender)
            assertTrue(defender.has(maimed))
            assertEquals("[$maimed] Status Effect inflicted by our [${attacker.name}] on an enemy [${defender.name}] during combat!", a.told().single().text)
            assertEquals("[$maimed] Status Effect was inflicted on our [${defender.name}] by an enemy [${attacker.name}] during combat!", b.told().single().text)
        }
    }

    // endregion
}
