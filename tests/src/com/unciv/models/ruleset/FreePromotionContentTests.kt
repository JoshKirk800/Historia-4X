package com.unciv.models.ruleset

import com.badlogic.gdx.Gdx
import com.unciv.UncivGame
import com.unciv.logic.BackwardCompatibility
import com.unciv.logic.BackwardCompatibility.addMissingFreePromotions
import com.unciv.logic.GameStarter
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.PlayerType
import com.unciv.logic.files.UncivFiles
import com.unciv.logic.map.MapParameters
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.metadata.GameParameters
import com.unciv.models.metadata.GameSettings
import com.unciv.models.metadata.GameSetupInfo
import com.unciv.models.metadata.Player
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import com.unciv.testing.UncivMapSizes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 *  The free promotions of the Vox Populi units of the Brave New World ruleset (Unit_FreePromotions) are promotions of the unit, not copies of their effects
 *  written as uniques of the unit, and the units see as far as Vox Populi's `Units.BaseSightRange` says (CvUnit::visibilityRange, V:CvUnit.cpp:14721).
 */
@RunWith(BaseTestRunner::class)
class FreePromotionContentTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private val ruleset get() = game.ruleset

    /** unit -> its free promotions that are promotions of UnitPromotions.json (Unit_FreePromotions of Vox Populi 5.4.8, in the order of the database) */
    private val converted = mapOf(
        "Missile Cruiser" to listOf("Armor Plating I"), "Giant Death Robot" to listOf("Armor Plating I", "Amphibious"),
        "Modern Armor" to listOf("Armor Plating I"), "Tank" to listOf("Armor Plating I"), "Landship" to listOf("Armor Plating I"),
        "Mobile SAM" to listOf("Air Supremacy I", "Interceptor I", "Interceptor II", "Interceptor III"),
        "Anti-Aircraft Gun" to listOf("Air Supremacy I", "Interceptor I", "Interceptor II"),
        "Fleet Destroyer" to listOf("Interceptor I"), "Sensor Combat Ship" to listOf("Interceptor I", "Interceptor II"),
        "Rocket Artillery" to listOf("Cover I"), "Artillery" to listOf("Cover I"), "Cannon" to listOf("Cover I"), "Trebuchet" to listOf("Cover I"),
        "Catapult" to listOf("Cover I"), "Cataphract" to listOf("Cover I"), "Field Gun" to listOf("Cover I"), "Licorne" to listOf("Cover I"),
        "Winged Hussar" to listOf("Formation I"), "Great Galleass" to listOf("Bombardment I"), "XCOM Squad" to listOf("Amphibious"),
        "Ship of the Line" to listOf("Splash I", "Splash II"),
        "Berserker" to listOf("Formation I", "Amphibious", "Charge I"),
    )

    /** unit -> the sight Vox Populi gives it (Units.BaseSightRange plus the visibility of its free promotions) where it is not Unciv's 2; every unit not in it sees 2.
     *  Derived from the whole of the Vox Populi `Units` table (tools/rulegen/test_unit_sight.py checks the table against the ruleset the same way). */
    private val sight = mapOf(
        "Conquistador" to 3, "Missile Cruiser" to 3, "Nuclear Submarine" to 4, "Carrier" to 3, "Battleship" to 3, "Submarine" to 3, "Destroyer" to 3,
        "Ship of the Line" to 3, "Rocket Artillery" to 1, "Paratrooper" to 3, "Artillery" to 1, "Cannon" to 1, "Trebuchet" to 1, "Catapult" to 1, "Scout" to 3,
        "Hussar" to 3, "Hakkapeliitta" to 3, "Battering Ram" to 1, "Siege Tower" to 3, "Nau" to 3, "XCOM Squad" to 3, "Great Prophet" to 1, "Missionary" to 1,
        "Field Gun" to 1, "Fleet Destroyer" to 3, "Sensor Combat Ship" to 3, "Dreadnought" to 3, "Attack Submarine" to 3, "Licorne" to 1,
    )

    /** A unit made the way the game makes one (TileMap.placeUnitNearTile gives the free promotions of its base unit; TestGame.addUnit does not). */
    private fun created(world: TestGame, civ: Civilization, name: String): MapUnit =
        civ.units.placeUnitNearTile(world.getTile(0, 0).position, name) ?: error("$name was not placed")

    private fun world(water: Boolean = false): Pair<TestGame, Civilization> {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        world.makeHexagonalMap(3)
        if (water) for (tile in world.tileMap.values.toList()) world.setTileTerrain(tile.position, "Coast")
        val civ = world.addCiv()
        for (tech in world.ruleset.technologies.keys) civ.tech.addTechnology(tech)
        return world to civ
    }

    private fun world(unitName: String) = world(ruleset.units[unitName]!!.isWaterUnit)

    private fun times(unit: MapUnit, text: String) = unit.getUniques().count { it.text == text }

    @Test
    fun `the units list their free promotions and do not write the effects of them a second time`() {
        for ((name, promotions) in converted) {
            val unit = ruleset.units[name]!!
            assertEquals(name, promotions.toSet(), unit.promotions.toSet())
            assertEquals(name, promotions.size, unit.promotions.size)
            for (promotion in promotions) assertTrue("$name lists $promotion, which has effects", ruleset.unitPromotions[promotion]!!.uniques.isNotEmpty())
        }
        for (unit in ruleset.units.values) {
            for (promotion in unit.promotions) {
                val effects = ruleset.unitPromotions[promotion]?.uniques ?: continue
                assertEquals("${unit.name} writes the effects of $promotion again", emptyList<String>(), effects.filter { it in unit.uniques })
            }
        }
    }

    @Test
    fun `a new unit has the effect of each free promotion once`() {
        for ((name, promotions) in converted) {
            val (world, civ) = world(name)
            val unit = created(world, civ, name)
            assertEquals(name, promotions.toSet(), unit.promotions.promotions)
            assertEffectsOnce(unit, promotions)
        }
    }

    /** Each effect of [promotions] is there as often as the promotions say it (the three Interceptors each have the same 15%), not once more for a unique of the unit. */
    private fun assertEffectsOnce(unit: MapUnit, promotions: Collection<String>) {
        val expected = promotions.flatMap { ruleset.unitPromotions[it]!!.uniques }.groupingBy { it }.eachCount()
        for ((effect, count) in expected) assertEquals("${unit.name} $effect", count, times(unit, effect))
    }

    @Test
    fun `the Berserker has the promotions of Vox Populi and not the old Pikeman bonus`() {
        val berserker = ruleset.units["Berserker"]!!
        assertEquals(listOf("Can only be purchased in cities with [Barracks]"), berserker.uniques)
        val (world, civ) = world()
        val unit = created(world, civ, "Berserker")
        assertEquals(1, times(unit, "[+33]% Strength <vs [Mounted] units>"))
        assertEquals(0, times(unit, "[+50]% Strength <vs [Mounted] units>"))
        assertEquals(1, times(unit, "[+20]% Strength <vs [Wounded] units>"))
    }

    @Test
    fun `Indirect Fire and Medic II stay uniques of their units because the promotions of the ruleset lack part of their effect`() {
        // CannotBeChosen = 1 promotions with a -10% ranged attack (Indirect Fire) and a 5 HP heal on the tile (Medic II) that UnitPromotions.json does not have
        for (name in listOf("Artillery", "Battleship", "Siege Tower")) assertTrue(name, ruleset.units[name]!!.promotions.none { it == "Indirect Fire" || it == "Medic II" })
        assertTrue("[-10]% Strength <when making a ranged attack>" in ruleset.units["Artillery"]!!.uniques)
        assertTrue("Ranged attacks may be performed over obstacles" in ruleset.units["Artillery"]!!.uniques)
        assertTrue("Units on this tile heal [5] HP when healing" in ruleset.units["Siege Tower"]!!.uniques)
    }

    @Test
    fun `no unit of the ruleset has a sight other than the one of Vox Populi`() {
        for (unit in ruleset.units.values) {
            val uniques = unit.uniqueObjects + unit.promotions.flatMap { ruleset.unitPromotions[it]!!.uniqueObjects }
            val own = uniques.filter { it.type == UniqueType.Sight && it.modifiers.isEmpty() }.sumOf { it.params[0].toInt() }
            assertEquals(unit.name, sight[unit.name] ?: 2, 2 + own)
        }
    }

    @Test
    fun `the sight of the units is the one of Vox Populi`() {
        for ((name, expected) in sight) {
            val (world, civ) = world(name)
            assertEquals(name, expected, created(world, civ, name).getVisibilityRange())
        }
        val (world, civ) = world()
        assertEquals(2, created(world, civ, "Warrior").getVisibilityRange())
        assertEquals(2, created(world, civ, "Tank").getVisibilityRange())
    }

    @Test
    fun `an upgraded unit keeps its free promotions and the effect once`() {
        for ((from, to) in listOf("Tank" to "Modern Armor", "Catapult" to "Trebuchet", "Cataphract" to "Lancer", "Cannon" to "Field Gun")) {
            val (world, civ) = world(from)
            val unit = created(world, civ, from)
            val promotions = unit.promotions.promotions.toSet()
            assertTrue(from, promotions.isNotEmpty())
            unit.upgrade.performUpgrade(unit.upgrade.getUpgrades().single { it.upgradedUnit.name == to }, isFree = true)
            val upgraded = civ.units.getUnitById(unit.id)!!
            assertEquals(to, upgraded.name)
            assertTrue("$from -> $to keeps $promotions", upgraded.promotions.promotions.containsAll(promotions))
            assertEffectsOnce(upgraded, promotions)
        }
    }

    @Test
    fun `a free promotion is not offered again and opens its follow-up`() {
        val (world, civ) = world()
        val catapult = created(world, civ, "Catapult")
        val available = catapult.promotions.getAvailablePromotions().map { it.name }.toSet()
        assertFalse("Cover I", "Cover I" in available)
        assertTrue("Cover II follows the free Cover I", "Cover II" in available)
    }

    @Test
    fun `a unit made before the promotions were listed gets them back when the game is loaded`() {
        val (world, civ) = world()
        val tank = created(world, civ, "Tank")
        val catapult = created(world, civ, "Catapult")
        val kris = created(world, civ, "Kris Swordsman")
        for (unit in listOf(tank, catapult, kris)) {
            unit.promotions.promotions.clear()
            unit.updateUniques()
        }
        assertEquals(0, times(tank, "[+25]% Strength <when defending>"))

        with(BackwardCompatibility) { world.gameInfo.addMissingFreePromotions() }

        assertEquals(setOf("Armor Plating I"), tank.promotions.promotions)
        assertEquals("the effect is back, once", 1, times(tank, "[+25]% Strength <when defending>"))
        assertEquals(setOf("Cover I"), catapult.promotions.promotions)
        assertEquals("a promotion that is used up on a fight is not given again", emptySet<String>(), kris.promotions.promotions)

        tank.promotions.removePromotion("Armor Plating I")
        with(BackwardCompatibility) { world.gameInfo.addMissingFreePromotions() }
        assertEquals("a promotion lost after the migration is not given again", emptySet<String>(), tank.promotions.promotions)
    }

    @Test
    fun `a promotion a unit chose or earned stays and the migration does not change its experience`() {
        val (world, civ) = world()
        val catapult = created(world, civ, "Catapult")
        catapult.promotions.promotions.remove("Cover I")
        catapult.promotions.addPromotion("Field I", isFree = true)
        catapult.promotions.XP = 30
        with(BackwardCompatibility) { world.gameInfo.addMissingFreePromotions() }
        assertEquals(setOf("Cover I", "Field I"), catapult.promotions.promotions)
        assertEquals(30, catapult.promotions.XP)
        assertEquals(0, catapult.promotions.numberOfPromotions)
    }

    @Test
    fun `a saved game loads with the free promotions of its units`() {
        val parameters = GameParameters().apply {
            baseRuleset = BaseRuleset.Civ_V_BNW.fullName
            numberOfCityStates = 0
            players.clear()
            players.add(Player("Rome", PlayerType.Human))
            players.add(Player("Greece"))
        }
        UncivGame.Current = UncivGame()
        UncivGame.Current.files = UncivFiles(Gdx.files)
        val settingsBackup = UncivGame.Current.files.getGeneralSettings()
        UncivGame.Current.settings = GameSettings()
        try {
            val game = GameStarter.startNewGame(GameSetupInfo(parameters, MapParameters().apply { mapSize = UncivMapSizes.Tiny; seed = 42L }))
            assertTrue("a new game has nothing to migrate", game.freePromotionsMigrated)
            val rome = game.getCivilization("Rome")
            val tank = rome.units.placeUnitNearTile(rome.units.getCivUnits().first().getTile().position, "Tank")!!
            tank.promotions.promotions.clear()

            val reloaded = UncivFiles.gameInfoFromString(UncivFiles.gameInfoToString(game, forceZip = false))
            assertEquals("a promotion lost in a game that was migrated stays lost", emptySet<String>(),
                reloaded.getCivilization("Rome").units.getUnitById(tank.id)!!.promotions.promotions)

            game.freePromotionsMigrated = false   // a save made before the ruleset listed the promotion of the Tank
            val loaded = UncivFiles.gameInfoFromString(UncivFiles.gameInfoToString(game, forceZip = false))

            val loadedTank = loaded.getCivilization("Rome").units.getUnitById(tank.id)!!
            assertTrue(loaded.freePromotionsMigrated)
            assertEquals(setOf("Armor Plating I"), loadedTank.promotions.promotions)
            assertEquals(1, times(loadedTank, "[+25]% Strength <when defending>"))
        } finally {
            settingsBackup.save()
        }
    }

    @Test
    fun `a promotion that consumes the choice of a promotion is not stored, and only the named promotions are migrated`() {
        val (world, civ) = world()
        val skipping = world.createUnitPromotion("Doing so will consume this opportunity to choose a Promotion")
        val plain = world.createUnitPromotion("[+10]% Strength")
        val unlisted = world.createUnitPromotion("[+10]% Strength")
        val baseUnit = world.createBaseUnit("Sword")
        baseUnit.promotions = linkedSetOf(skipping.name, plain.name, unlisted.name)
        val unit = world.addUnit(baseUnit.name, civ, world.getTile(0, 0))
        assertEquals(emptySet<String>(), unit.promotions.promotions)

        with(BackwardCompatibility) { world.gameInfo.addMissingFreePromotions(setOf(skipping.name, plain.name)) }

        assertEquals(setOf(plain.name), unit.promotions.promotions)
        assertEquals(0, unit.promotions.numberOfPromotions)
    }

    @Test
    fun `a migrated promotion that raises the maximum hit points keeps the damage of the unit`() {
        val (world, civ) = world()
        val constants = world.ruleset.modOptions.constants
        val previous = constants.unitMaxHitPointsLikeVp
        try {
            constants.unitMaxHitPointsLikeVp = true
            val tough = world.createUnitPromotion("[+25] maximum hit points")
            val baseUnit = world.createBaseUnit("Sword")
            baseUnit.promotions = linkedSetOf(tough.name)
            val unit = world.addUnit(baseUnit.name, civ, world.getTile(0, 0))
            unit.health = 60

            with(BackwardCompatibility) { world.gameInfo.addMissingFreePromotions(setOf(tough.name)) }

            assertEquals(125, unit.getMaxHealth())
            assertEquals("the hit points move with the maximum, as when the promotion is gained", 85, unit.health)
        } finally {
            constants.unitMaxHitPointsLikeVp = previous
        }
    }
}
