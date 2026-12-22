package com.unciv.logic.battle

import com.unciv.logic.automation.unit.PlotDanger
import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.automation.unit.PromotionProjectionCoverage
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.HexCoord
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.tile.Tile
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 *  The combat result columns of VP's UnitPromotions that carry a Historia unique behind `promotionCombatResultColumnsLikeVp`:
 *  ChangeDamageValue, TileDamageIfNotMoved and InfluenceFromCombatXpTimes100, as the damage of fights, the tile damage of a ranged attack, the
 *  influence of combat XP, and the projection of the promotion. Units of strength 10 fight each other, so a melee hit is 24 (VP's melee base 2400 with the random part 0,
 *  an even match: damage ratio 1) and a ranged hit is 12 (ranged base 1200); the map is flat, so nothing but the unique changes it.
 */
@RunWith(GdxTestRunner::class)
class VpPromotionResultColumnsTests {
    private val restore = ArrayList<() -> Unit>()

    @After
    fun restoreConstants() {
        restore.asReversed().forEach { it() }
        restore.clear()
    }

    /** The switch is set by name, so that this class compiles without the Historia effects (the red run of the slice) */
    private fun change(name: String, value: Boolean, game: TestGame) {
        val constants = game.ruleset.modOptions.constants
        val getter = constants.javaClass.getMethod("get" + name.replaceFirstChar { it.uppercase() })
        val setter = constants.javaClass.getMethod("set" + name.replaceFirstChar { it.uppercase() }, Boolean::class.javaPrimitiveType)
        val old = getter.invoke(constants)
        setter.invoke(constants, value)
        restore.add { setter.invoke(constants, old) }
    }

    private fun ch(amount: Int) = "[$amount] damage taken in each combat"
    private fun tile(amount: Int) = "Ranged attacks deal [$amount] extra damage to every enemy unit on the target tile when the unit has not moved"
    private fun influence(percent: Int) =
        "[${if (percent >= 0) "+" else ""}$percent]% of the experience from combat is gained as influence with the nearest City-State"

    private inner class World(switchOn: Boolean, civilianDamage: Int = 12, cityCombat: Boolean = false, airDefense: Boolean = false, vpStrength: Boolean = true) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(6) }
        val constants = game.ruleset.modOptions.constants
        val ours: Civilization = game.addCiv(isPlayer = true)
        val theirs: Civilization = game.addCiv(isPlayer = true)

        init {
            change("promotionCombatResultColumnsLikeVp", switchOn, game)
            val oldHealth = constants.combatHealthStrengthLikeVp
            val oldDamage = constants.combatDamage
            val oldCity = constants.cityCombatLikeVp
            val oldAir = constants.airDefenseLikeVp
            constants.combatHealthStrengthLikeVp = vpStrength
            constants.cityCombatLikeVp = cityCombat
            constants.airDefenseLikeVp = airDefense
            constants.combatDamage = oldDamage.copy(meleeBase = 2400, meleeRandom = 0, rangedBase = 1200, rangedRandom = 0, rangedCivilianDamage = civilianDamage)
            restore.add {
                constants.combatHealthStrengthLikeVp = oldHealth
                constants.combatDamage = oldDamage
                constants.cityCombatLikeVp = oldCity
                constants.airDefenseLikeVp = oldAir
            }
            ours.diplomacyFunctions.makeCivilizationsMeet(theirs)
            ours.getDiplomacyManager(theirs)!!.declareWar()
        }

        fun tile(q: Int, r: Int): Tile = game.getTile(q, r)

        fun interceptionLikeVp(value: Boolean) {
            val old = constants.airInterceptionLikeVp
            constants.airInterceptionLikeVp = value
            restore.add { constants.airInterceptionLikeVp = old }
        }

        fun melee(civ: Civilization, at: Tile, vararg uniques: String): MapUnit {
            val base = game.createBaseUnit("Sword", *uniques)
            base.movement = 2
            base.strength = 10
            return game.addUnit(base.name, civ, at)
        }

        fun archer(civ: Civilization, at: Tile, vararg uniques: String): MapUnit {
            val base = game.createBaseUnit("Archery", *uniques)
            base.movement = 2
            base.strength = 10
            base.rangedStrength = 10
            base.range = 4
            return game.addUnit(base.name, civ, at)
        }

        private var airfield: Tile? = null

        /** An air unit of [ours] in its city in the corner of the map */
        fun bomber(vararg uniques: String): MapUnit {
            val base = game.createBaseUnit("Bomber", *uniques)
            base.movement = 2
            base.strength = 10
            base.rangedStrength = 10
            base.range = 8
            val at = airfield ?: tile(-6, -6).also { game.addCity(ours, it); airfield = it }
            return game.addUnit(base.name, ours, at)
        }

        fun toDefender(attacker: MapUnit, defender: MapUnit) =
            BattleDamage.calculateDamageToDefender(MapUnitCombatant(attacker), MapUnitCombatant(defender), randomnessFactor = 0f, ignoreFlanking = true)

        fun toAttacker(attacker: MapUnit, defender: MapUnit) =
            BattleDamage.calculateDamageToAttacker(MapUnitCombatant(attacker), MapUnitCombatant(defender), randomnessFactor = 0f, ignoreFlanking = true)

        fun promote(unit: MapUnit, vararg uniques: String) =
            unit.promotions.addPromotion(game.createUnitPromotion(*uniques).name, isFree = true)
    }

    // ---------------------------------------------------------------- ChangeDamageValue

    @Test
    fun `a melee fight adds each unit's own damage change to the damage it takes, after the sum, never below 0`() {
        val world = World(true)
        // two of +3 and +4 on the defender stack to 7; the attacker's -5 is its own
        val attacker = world.melee(world.ours, world.tile(0, 0), ch(-5))
        val defender = world.melee(world.theirs, world.tile(1, 0), ch(3), ch(4))
        assertEquals(24 + 7, world.toDefender(attacker, defender))
        assertEquals(24 - 5, world.toAttacker(attacker, defender))
        Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(defender))
        assertEquals(100 - 19, attacker.health)
        assertEquals(100 - 31, defender.health)

        // a change below what is dealt gives 0, not a negative damage that would heal
        val shielded = world.melee(world.theirs, world.tile(2, 0), ch(-30))
        val bold = world.melee(world.ours, world.tile(-1, 0), ch(-30))
        assertEquals(0, world.toDefender(attacker, shielded))
        assertEquals(0, world.toAttacker(bold, defender))
        // the change of the attacker is not part of the damage it deals
        assertEquals(24, world.toDefender(bold, world.melee(world.theirs, world.tile(0, 1))))
    }

    @Test
    fun `a ranged attack adds the defender's damage change after its damage taken percentage, the shooter takes nothing`() {
        val world = World(true)
        val archer = world.archer(world.ours, world.tile(-1, 0), ch(4))
        val defender = world.melee(world.theirs, world.tile(1, 0), ch(-2), "[+50]% damage taken")
        // 12 x 150% = 18, then -2; changing first would give (12 - 2) x 150% = 15
        assertEquals(16, world.toDefender(archer, defender))
        assertEquals(0, world.toAttacker(archer, defender))
        val plain = world.melee(world.theirs, world.tile(1, -1))
        assertEquals(12, world.toDefender(archer, plain))
    }

    @Test
    fun `a melee attack on a city gives the attacker its change and the city none`() {
        val world = World(true)
        val city = world.game.addCity(world.theirs, world.tile(1, 0))
        val plain = world.melee(world.ours, world.tile(0, 0))
        val steady = world.melee(world.ours, world.tile(0, -1), ch(-5))
        val reckless = world.melee(world.ours, world.tile(-1, 0), ch(6))
        val cityCombatant = CityCombatant(city)
        fun taken(unit: MapUnit) =
            BattleDamage.calculateDamageToAttacker(MapUnitCombatant(unit), cityCombatant, randomnessFactor = 0f, ignoreFlanking = true)
        fun dealt(unit: MapUnit) =
            BattleDamage.calculateDamageToDefender(MapUnitCombatant(unit), cityCombatant, randomnessFactor = 0f, ignoreFlanking = true)
        val base = taken(plain)
        assertTrue("retaliation $base", base > 5)
        assertEquals(base - 5, taken(steady))
        assertEquals(base + 6, taken(reckless))
        assertEquals(dealt(plain), dealt(steady))
        assertEquals(dealt(plain), dealt(reckless))
    }

    @Test
    fun `a city that shoots a unit meets the unit's damage change`() {
        val world = World(true)
        val city = world.game.addCity(world.ours, world.tile(0, 0))
        val target = world.melee(world.theirs, world.tile(1, 0))
        fun shot() = BattleDamage.calculateDamageToDefender(CityCombatant(city), MapUnitCombatant(target), randomnessFactor = 0f, ignoreFlanking = true)
        val base = shot()
        assertTrue("city damage $base", base > 3)
        world.promote(target, ch(-3))
        assertEquals(base - 3, shot())
    }

    @Test
    fun `an air strike gives the bomber its change on the damage the unit it bombs does, a city gives it none`() {
        val world = World(true, airDefense = true)
        val guard = world.melee(world.theirs, world.tile(1, 0), "[30] air defense")
        val steady = world.bomber(ch(-8))
        val plain = world.bomber()
        // the air defense of the unit is 30, the random part 0
        assertEquals(30, world.toAttacker(plain, guard))
        assertEquals(22, world.toAttacker(steady, guard))
        // a base of 30 for 22 + 15 = 37 (a change of +7), and below zero for the change of -40
        world.promote(steady, ch(15))
        assertEquals(37, world.toAttacker(steady, guard))
        world.promote(steady, ch(-47))
        assertEquals(0, world.toAttacker(steady, guard))

        val city = world.game.addCity(world.theirs, world.tile(2, 2))
        val cityCombatant = CityCombatant(city)
        fun onCity(bomber: MapUnit) =
            BattleDamage.calculateDamageToAttacker(MapUnitCombatant(bomber), cityCombatant, randomnessFactor = 0f, ignoreFlanking = true)
        assertEquals(onCity(plain), onCity(steady))

        // without airDefenseLikeVp the bomber takes the damage of a fight, and a city still gives back none of its change
        val fight = World(true)
        val fightCity = CityCombatant(fight.game.addCity(fight.theirs, fight.tile(2, 2)))
        val first = fight.bomber()
        val second = fight.bomber(ch(9))
        fun retaliation(bomber: MapUnit) =
            BattleDamage.calculateDamageToAttacker(MapUnitCombatant(bomber), fightCity, randomnessFactor = 0f, ignoreFlanking = true)
        assertTrue("retaliation ${retaliation(first)}", retaliation(first) > 0)
        assertEquals(retaliation(first), retaliation(second))
    }

    @Test
    fun `a unit bombed from the air adds its change to the damage the bomb does`() {
        val world = World(true, airDefense = true)
        val bomber = world.bomber()
        val target = world.melee(world.theirs, world.tile(1, 0))
        val base = world.toDefender(bomber, target)
        assertTrue("bomb $base", base > 4)
        world.promote(target, ch(-4))
        assertEquals(base - 4, world.toDefender(bomber, target))
    }

    @Test
    fun `an interception does not add the bomber's damage change`() {
        fun intercepted(change: Boolean, vpStrength: Boolean, vpInterception: Boolean): Int {
            val world = World(true, vpStrength = vpStrength)
            world.interceptionLikeVp(vpInterception)
            val interceptor = world.melee(world.theirs, world.tile(1, 0), "[100]% chance to intercept air attacks")
            interceptor.baseUnit.interceptRange = 8
            val bomber = world.bomber(*(if (change) arrayOf(ch(9)) else emptyArray()))
            // tryInterceptAirAttack is internal to the core module
            val method = AirInterception::class.java.declaredMethods.single { it.name.startsWith("tryInterceptAirAttack") && !it.name.contains("LikeVp") && it.parameterCount == 4 }
            val dealt = method.invoke(AirInterception, MapUnitCombatant(bomber), world.tile(2, 0), world.theirs, null) as Battle.DamageDealt
            assertEquals(bomber.health, 100 - dealt.defenderDealt)
            return dealt.defenderDealt
        }
        // the damage formula of the interception in Historia's own form, in VP's and with the damage formula of the other kind
        for ((vpStrength, vpInterception) in listOf(true to false, false to false, true to true)) {
            val plain = intercepted(false, vpStrength, vpInterception)
            assertTrue("interception $plain", plain > 0)
            assertEquals("$vpStrength $vpInterception", plain, intercepted(true, vpStrength, vpInterception))
        }
    }

    @Test
    fun `the change is added to the damage of the other formula too, and the danger estimate of an interception leaves it out`() {
        val world = World(true, vpStrength = false)
        val attacker = world.melee(world.ours, world.tile(0, 0))
        val defender = world.melee(world.theirs, world.tile(1, 0))
        val dealt = world.toDefender(attacker, defender)
        val taken = world.toAttacker(attacker, defender)
        assertTrue("damage $dealt and $taken", dealt > 3 && taken > 3)
        world.promote(defender, ch(7))
        world.promote(attacker, ch(-3))
        assertEquals(dealt + 7, world.toDefender(attacker, defender))
        assertEquals(taken - 3, world.toAttacker(attacker, defender))

        val air = World(true)
        air.interceptionLikeVp(false)
        val interceptor = air.melee(air.theirs, air.tile(1, 0), "[100]% chance to intercept air attacks")
        interceptor.baseUnit.interceptRange = 8
        val plain = air.bomber()
        val changed = air.bomber(ch(9))
        air.ours.viewableTiles = air.game.tileMap.values.toSet()
        air.theirs.viewableTiles = air.game.tileMap.values.toSet()
        val danger = PlotDanger(air.ours, emptySet())
        val estimate = danger.airUnitDamage(plain, air.tile(2, 0))
        assertTrue("interception estimate $estimate", estimate > 0)
        assertEquals(estimate, danger.airUnitDamage(changed, air.tile(2, 0)))
    }

    @Test
    fun `the damage change is not read with the switch off`() {
        val world = World(false, airDefense = true)
        val attacker = world.melee(world.ours, world.tile(0, 0), ch(-5))
        val defender = world.melee(world.theirs, world.tile(1, 0), ch(3))
        assertEquals(24, world.toDefender(attacker, defender))
        assertEquals(24, world.toAttacker(attacker, defender))
        val guard = world.melee(world.theirs, world.tile(1, 1), "[30] air defense")
        assertEquals(30, world.toAttacker(world.bomber(ch(-8)), guard))
    }

    // ---------------------------------------------------------------- TileDamageIfNotMoved

    private fun notificationsAbout(civ: Civilization, text: String) = civ.notifications.count { it.text.contains(text) }

    @Test
    fun `a ranged attack that has not moved hits every unit on the tile for the lesser of the amount and its damage`() {
        // a civilian target takes the fixed 12 (or 3); the soldier with it, fortified, takes min(that, 5) all the same
        for ((civilianDamage, expectedTile) in listOf(12 to 5, 3 to 3)) {
            val world = World(true, civilianDamage = civilianDamage)
            val attacker = world.archer(world.ours, world.tile(-2, 0), tile(3), tile(2))
            val target = world.game.addUnit("Worker", world.theirs, world.tile(0, 0))
            val soldier = world.melee(world.theirs, world.tile(0, 0)).also { it.fortify(); it.turnsFortified = 4 }
            val outside = world.melee(world.theirs, world.tile(1, 0))
            Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
            assertEquals("damage $civilianDamage", 100 - expectedTile, soldier.health)
            assertEquals(100 - expectedTile - civilianDamage, target.health)
            assertEquals(100, outside.health)
            assertEquals(100, attacker.health)
        }

        // a soldier as the target: 5 first, then the 12 of the shot; the trade unit with it is not hit, the other civilian is
        val world = World(true)
        val attacker = world.archer(world.ours, world.tile(-2, 0), tile(5))
        val primary = world.melee(world.theirs, world.tile(0, 0))
        val caravan = world.game.addUnit(world.game.createBaseUnit("Civilian",
            "Can establish trade routes with a base range of [5] tiles, travelling [5] tiles per turn").name, world.theirs, world.tile(0, 0))
        Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(primary))
        assertEquals(100 - 5 - 12, primary.health)
        assertEquals(100, caravan.health)

        val other = World(true)
        val shooter = other.archer(other.ours, other.tile(-2, 0), tile(5))
        val weak = other.melee(other.theirs, other.tile(0, 0)).also { it.health = 3 }
        val worker = other.game.addUnit("Worker", other.theirs, other.tile(0, 0))
        Battle.takeDamage(MapUnitCombatant(shooter), MapUnitCombatant(weak))
        // min(stored damage 3, 5) = 3: the worker takes 3
        assertEquals(97, worker.health)
    }

    @Test
    fun `tile damage spares nonenemy units on the target tile`() {
        val world = World(true)
        val attacker = world.archer(world.ours, world.tile(-2, 0), tile(5))
        val city = world.game.addCity(world.theirs, world.tile(0, 0))
        val enemy = world.melee(world.theirs, world.tile(0, 0))
        val friendlyAir = world.bomber()
        friendlyAir.removeFromTile()
        city.getCenterTile().airUnits.add(friendlyAir)
        friendlyAir.currentTile = city.getCenterTile()
        Battle.takeDamage(MapUnitCombatant(attacker), CityCombatant(city))
        assertTrue("enemy takes tile damage", enemy.health < 100)
        assertEquals("nonenemy aircraft is spared", 100, friendlyAir.health)
    }

    @Test
    fun `tile damage is only for a ranged unit on land that has not moved or attacked`() {
        fun victimHealth(switchOn: Boolean = true, prepare: (MapUnit) -> Unit = {}): Int {
            val world = World(switchOn)
            val attacker = world.archer(world.ours, world.tile(-2, 0), tile(5))
            val target = world.melee(world.theirs, world.tile(0, 0))
            val worker = world.game.addUnit("Worker", world.theirs, world.tile(0, 0))
            prepare(attacker)
            Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
            return worker.health
        }
        assertEquals(95, victimHealth())
        assertEquals(100, victimHealth { it.currentMovement = 1f })
        assertEquals(100, victimHealth { it.attacksThisTurn = 1 })
        assertEquals(100, victimHealth(switchOn = false))

        // a melee unit and an air unit with the unique do not use it
        val world = World(true)
        val melee = world.melee(world.ours, world.tile(-1, 0), tile(5))
        val bomber = world.bomber(tile(5))
        val target = world.melee(world.theirs, world.tile(0, 0))
        val worker = world.game.addUnit("Worker", world.theirs, world.tile(0, 0))
        Battle.takeDamage(MapUnitCombatant(melee), MapUnitCombatant(target))
        assertEquals(100, worker.health)
        Battle.takeDamage(MapUnitCombatant(bomber), MapUnitCombatant(target))
        assertEquals(100, worker.health)
    }

    @Test
    fun `the primary defender is left to the attack when the tile damage would kill it`() {
        // the tile damage is min(stored damage, 5): 5 on a target of 5 HP kills it, which the attack does alone (one notice, for the worker); on 6 HP it leaves 1 (two notices)
        for ((health, notices) in listOf(5 to 1, 6 to 2)) {
            val world = World(true)
            val attacker = world.archer(world.ours, world.tile(-2, 0), tile(5))
            val target = world.melee(world.theirs, world.tile(0, 0)).also { it.health = health }
            val worker = world.game.addUnit("Worker", world.theirs, world.tile(0, 0))
            Battle.takeDamage(MapUnitCombatant(attacker), MapUnitCombatant(target))
            assertEquals("health $health", 100 - 5, worker.health)
            assertEquals("health $health", notices, notificationsAbout(world.theirs, "tile damage"))
            assertTrue(target.isDestroyed)
        }
    }

    @Test
    fun `a ranged attack on a city hits the units in it, and a garrison it has killed takes no share of the city's damage`() {
        for (cityCombat in listOf(false, true)) {
            val world = World(true, cityCombat = cityCombat)
            val attacker = world.archer(world.ours, world.tile(-2, 0), tile(5))
            val city = world.game.addCity(world.theirs, world.tile(0, 0))
            val garrison = world.melee(world.theirs, world.tile(0, 0))
            val damage = BattleDamage.calculateDamageToDefender(MapUnitCombatant(attacker), CityCombatant(city), randomnessFactor = 0f)
            assertTrue("city damage $damage", damage > 5)
            Battle.takeDamage(MapUnitCombatant(attacker), CityCombatant(city))
            if (!cityCombat) assertEquals(95, garrison.health)
            else assertTrue("garrison ${garrison.health}", garrison.health < 95)
        }
        val world = World(true, cityCombat = true)
        val attacker = world.archer(world.ours, world.tile(-2, 0), tile(5))
        val city = world.game.addCity(world.theirs, world.tile(0, 0))
        val garrison = world.melee(world.theirs, world.tile(0, 0)).also { it.health = 5; it.attacksSinceTurnStart.add(HexCoord(1, 1)) }
        Battle.takeDamage(MapUnitCombatant(attacker), CityCombatant(city))
        assertTrue(garrison.isDestroyed)
        // a unit is destroyed once: its attacks are noted for the civilization once
        assertEquals(1, world.theirs.attacksSinceTurnStart.size)
        assertEquals(1, notificationsAbout(world.theirs, "tile damage"))
    }

    // ---------------------------------------------------------------- InfluenceFromCombatXpTimes100

    private fun cityState(world: World, q: Int, r: Int, met: Boolean = true): Civilization {
        val state = world.game.addCiv(cityStateType = "Cultured")
        world.game.addCity(state, world.tile(q, r))
        if (met) state.diplomacyFunctions.makeCivilizationsMeet(world.ours)
        return state
    }

    private fun gain(world: World, unit: MapUnit, xp: Int = 5) =
        Battle.addXp(MapUnitCombatant(unit), xp, MapUnitCombatant(world.melee(world.theirs, world.tile(5, 0))))

    private fun influenceOf(state: Civilization, civ: Civilization) = state.getDiplomacyManager(civ)?.getInfluence() ?: 0f

    @Test
    fun `combat XP gives the percentage of it as influence with the nearest met City-State`() {
        for ((uniques, expected) in listOf(listOf(100) to 5f, listOf(150) to 7.5f, listOf(20) to 1f, listOf(60, 40) to 5f)) {
            val world = World(true)
            val near = cityState(world, 2, 0)
            val far = cityState(world, 0, 5)
            assertTrue(world.tile(0, 0).aerialDistanceTo(world.tile(2, 0)) < world.tile(0, 0).aerialDistanceTo(world.tile(0, 5)))
            val unit = world.melee(world.ours, world.tile(0, 0), *uniques.map { influence(it) }.toTypedArray())
            gain(world, unit)
            assertEquals("$uniques", expected, influenceOf(near, world.ours), 0.001f)
            assertEquals(0f, influenceOf(far, world.ours), 0.001f)
            assertEquals(5, unit.promotions.XP)
        }
    }

    @Test
    fun `the influence follows the XP after the unit's gain bonuses and without the cap`() {
        val world = World(true)
        val state = cityState(world, 2, 0)
        val unit = world.melee(world.ours, world.tile(0, 0), influence(100), "[+100]% XP gained from combat", "[3] XP gained from combat")
        gain(world, unit)
        // (5 + 3) x 200% = 16
        assertEquals(16, unit.promotions.XP)
        assertEquals(16f, influenceOf(state, world.ours), 0.001f)

        // a barbarian opponent that gives no more XP still gives influence for the XP that would have been gained
        val capped = World(true)
        val oldCap = capped.constants.maxXPfromBarbarians
        capped.constants.maxXPfromBarbarians = 0
        restore.add { capped.constants.maxXPfromBarbarians = oldCap }
        val cappedState = cityState(capped, 2, 0)
        val barbarian = capped.game.addBarbarianCiv()
        val veteran = capped.melee(capped.ours, capped.tile(0, 0), influence(100))
        Battle.addXp(MapUnitCombatant(veteran), 5, MapUnitCombatant(capped.melee(barbarian, capped.tile(5, 0))))
        assertEquals(0, veteran.promotions.XP)
        assertEquals(5f, influenceOf(cappedState, capped.ours), 0.001f)
    }

    @Test
    fun `the nearest City-State is the one with the nearest city that has been met and can take the influence`() {
        // each way a nearer City-State is passed over: it was not met, has no ally slot, has a permanent ally, or is at war with us
        val skips = listOf<(World, Civilization) -> Unit>(
            { _, _ -> },
            { _, state -> state.noAlly = true },
            { world, state -> state.permanentAllyCiv = world.theirs },
            { world, state -> state.getDiplomacyManager(world.ours)!!.declareWar() },
        )
        for ((index, skip) in skips.withIndex()) {
            val world = World(true)
            // out of the unit's sight, so that seeing its city does not meet it
            val near = cityState(world, 4, 0, met = index != 0)
            val far = cityState(world, 0, 5)
            skip(world, near)
            val unit = world.melee(world.ours, world.tile(0, 0), influence(100))
            gain(world, unit)
            assertEquals("skip $index", 5f, influenceOf(far, world.ours), 0.001f)
            if (index != 3) assertEquals("skip $index", 0f, influenceOf(near, world.ours), 0.001f)
        }
    }

    @Test
    fun `the nearest city of a City-State counts, and the first of two equally near wins`() {
        val world = World(true)
        val between = cityState(world, 3, 0)
        val spread = cityState(world, 0, 5)
        world.game.addCity(spread, world.tile(1, 0))
        val unit = world.melee(world.ours, world.tile(0, 0), influence(100))
        gain(world, unit)
        assertEquals(5f, influenceOf(spread, world.ours), 0.001f)
        assertEquals(0f, influenceOf(between, world.ours), 0.001f)

        val tied = World(true)
        val first = cityState(tied, 3, 0)
        val second = cityState(tied, 0, 3)
        assertEquals(tied.tile(0, 0).aerialDistanceTo(tied.tile(3, 0)), tied.tile(0, 0).aerialDistanceTo(tied.tile(0, 3)))
        gain(tied, tied.melee(tied.ours, tied.tile(0, 0), influence(100)))
        assertEquals(5f, influenceOf(first, tied.ours), 0.001f)
        assertEquals(0f, influenceOf(second, tied.ours), 0.001f)
    }

    @Test
    fun `only a major civilization's unit gives influence, and not with the switch off or a negative sum`() {
        val world = World(true)
        val rival = cityState(world, 2, 0)
        val owner = world.game.addCiv(cityStateType = "Cultured")
        world.game.addCity(owner, world.tile(-4, 0))
        owner.diplomacyFunctions.makeCivilizationsMeet(world.theirs)
        owner.getDiplomacyManager(world.theirs)!!.declareWar()
        owner.diplomacyFunctions.makeCivilizationsMeet(rival)
        val minorUnit = world.melee(owner, world.tile(0, 0), influence(100))
        Battle.addXp(MapUnitCombatant(minorUnit), 5, MapUnitCombatant(world.melee(world.theirs, world.tile(5, 0))))
        assertEquals(0f, influenceOf(rival, owner), 0.001f)
        assertEquals(0f, influenceOf(rival, world.ours), 0.001f)

        val off = World(false)
        val state = cityState(off, 2, 0)
        gain(off, off.melee(off.ours, off.tile(0, 0), influence(100)))
        assertEquals(0f, influenceOf(state, off.ours), 0.001f)

        val negative = World(true)
        val other = cityState(negative, 2, 0)
        gain(negative, negative.melee(negative.ours, negative.tile(0, 0), influence(-50)))
        assertEquals(0f, influenceOf(other, negative.ours), 0.001f)
    }

    // ---------------------------------------------------------------- projection

    private fun candidate(world: World, field: String, vararg uniques: String): PromotionProjection<*> {
        val unit = world.melee(world.ours, world.tile(-6, -6))
        return PromotionProjectionCoverage.project(unit, world.game.createUnitPromotion(*uniques)).getValue(field)
    }

    private val columns = listOf(
        Triple("changeDamageValue", ch(-3), -3),
        Triple("tileDamageIfNotMoved", tile(15), 15),
        Triple("influenceFromCombatXpTimes100", influence(100), 100),
    )

    @Test
    fun `the result columns project the unique with the switch on and zero with it off`() {
        for ((field, unique, amount) in columns) {
            assertEquals(field, PromotionProjection.Value(amount), candidate(World(true), field, unique))
            assertEquals(field, PromotionProjection.Value(0), candidate(World(false), field, unique))
            assertEquals(field, PromotionProjection.Value(0), candidate(World(true), field, "[+10]% Strength"))
            assertTrue(field, field in PromotionProjectionCoverage.projectors)
            assertFalse(field, candidate(World(true), field, "$unique <when attacking>") is PromotionProjection.Value)
        }
    }
}
