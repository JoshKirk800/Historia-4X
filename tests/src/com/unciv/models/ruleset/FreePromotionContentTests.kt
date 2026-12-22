package com.unciv.models.ruleset

import com.badlogic.gdx.Gdx
import com.unciv.UncivGame
import com.unciv.logic.BackwardCompatibility
import com.unciv.logic.BackwardCompatibility.addMissingFreePromotions
import com.unciv.logic.GameStarter
import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.CityCombatant
import com.unciv.logic.battle.MapUnitCombatant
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
import com.unciv.models.ruleset.unit.Promotion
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
        "Missile Cruiser" to listOf("Armor Plating I", "Indirect Fire"), "Giant Death Robot" to listOf("Armor Plating I", "Amphibious"),
        "Modern Armor" to listOf("Armor Plating I"), "Tank" to listOf("Armor Plating I"), "Landship" to listOf("Armor Plating I"),
        "Mobile SAM" to listOf("Air Supremacy I", "Interceptor I", "Interceptor II", "Interceptor III"),
        "Anti-Aircraft Gun" to listOf("Air Supremacy I", "Interceptor I", "Interceptor II"),
        "Fleet Destroyer" to listOf("Interceptor I"), "Sensor Combat Ship" to listOf("Interceptor I", "Interceptor II"),
        "Rocket Artillery" to listOf("Cover I", "Indirect Fire"), "Artillery" to listOf("Cover I", "Indirect Fire"), "Cannon" to listOf("Cover I"), "Trebuchet" to listOf("Cover I"),
        "Catapult" to listOf("Cover I"), "Cataphract" to listOf("Cover I"), "Field Gun" to listOf("Cover I", "Indirect Fire"), "Licorne" to listOf("Cover I", "Indirect Fire"),
        "Battleship" to listOf("Indirect Fire"), "Dreadnought" to listOf("Indirect Fire"), "Atlatlist" to listOf("Indirect Fire"),
        "Battering Ram" to listOf("Cover I", "Besiege"), "Chu-Ko-Nu" to listOf("Logistics"),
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
                val repeated = effects.filter { it in unit.uniques }
                if (unit.name == "Siege Tower" && promotion == "Medic I") {
                    // Medic II's flat effects remain until its territory-healing rule is complete.
                    assertEquals(setOf("Units on this tile heal [5] HP when healing", "All adjacent units heal [+5] HP when healing"), repeated.toSet())
                } else assertEquals("${unit.name} writes the effects of $promotion again", emptyList<String>(), repeated)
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
    fun `old promotions and former flat unit abilities migrate once without losing experience`() {
        val (world, civ) = world()
        val artillery = created(world, civ, "Artillery")
        val tower = created(world, civ, "Siege Tower")
        val archer = created(world, civ, "Chu-Ko-Nu")
        val ram = created(world, civ, "Battering Ram")
        val unrelatedType = world.createBaseUnit("Sword")
        unrelatedType.promotions = linkedSetOf("Besiege")
        val unrelated = world.addUnit(unrelatedType.name, civ, world.getTile(2, 0))
        artillery.promotions.promotions.remove("Indirect Fire")
        tower.promotions.promotions.removeAll(listOf("Medic I", "Medic II"))
        archer.promotions.promotions.remove("Logistics")
        archer.promotions.promotions.add("[Chu-Ko-Nu] ability")
        archer.promotions.promotions.add("Medic")
        archer.promotions.XP = 30
        ram.promotions.promotions.remove("Besiege")
        world.gameInfo.completedPromotionsMigrated = false

        with(BackwardCompatibility) { world.gameInfo.migrateCompletedPromotions() }

        assertTrue("Indirect Fire" in artillery.promotions.promotions)
        assertEquals(setOf("Medic I"), tower.promotions.promotions)
        assertEquals(setOf("Logistics", "Medic I"), archer.promotions.promotions)
        assertEquals(30, archer.promotions.XP)
        assertEquals(0, archer.promotions.numberOfPromotions)
        assertTrue("Besiege" in ram.promotions.promotions)
        assertFalse("an unrelated unit's lost Besiege is not restored", "Besiege" in unrelated.promotions.promotions)
        assertEquals(1, times(artillery, "[-10]% Strength <when making a ranged attack>"))
        assertEquals(2, times(tower, "Units on this tile heal [5] HP when healing"))

        artillery.promotions.removePromotion("Indirect Fire")
        with(BackwardCompatibility) { world.gameInfo.migrateCompletedPromotions() }
        assertFalse("a promotion lost after migration stays lost", "Indirect Fire" in artillery.promotions.promotions)
    }

    @Test
    fun `migration gives nothing that the ruleset or the unit does not list`() {
        val (world, civ) = world()
        val artillery = created(world, civ, "Artillery")
        val ram = created(world, civ, "Battering Ram")
        val archer = created(world, civ, "Chu-Ko-Nu")
        artillery.promotions.promotions.remove("Indirect Fire")
        ram.promotions.promotions.remove("Besiege")
        archer.promotions.promotions.remove("Logistics")
        archer.promotions.promotions.add("[Chu-Ko-Nu] ability")
        val ramType = world.ruleset.units["Battering Ram"]!!
        val missing = listOf("Indirect Fire", "Besiege", "Logistics").associateWith { world.ruleset.unitPromotions.remove(it)!! }
        try {
            world.gameInfo.completedPromotionsMigrated = false
            with(BackwardCompatibility) { world.gameInfo.migrateCompletedPromotions() }
            assertFalse("a promotion the ruleset lacks is not given", "Indirect Fire" in artillery.promotions.promotions)
            assertFalse("a promotion neither listed by the unit nor defined is not given", "Besiege" in ram.promotions.promotions)
            assertTrue("no replacement exists to rename to", "[Chu-Ko-Nu] ability" in archer.promotions.promotions)
            assertFalse("Logistics" in archer.promotions.promotions)
            assertTrue(world.gameInfo.completedPromotionsMigrated)
        } finally {
            world.ruleset.unitPromotions.putAll(missing)
        }

        ram.promotions.promotions.remove("Besiege")
        ramType.promotions.remove("Besiege")
        try {
            world.gameInfo.completedPromotionsMigrated = false
            with(BackwardCompatibility) { world.gameInfo.migrateCompletedPromotions() }
            assertFalse("a unit type that no longer lists Besiege does not get it", "Besiege" in ram.promotions.promotions)
        } finally {
            ramType.promotions.add("Besiege")
        }
    }

    @Test
    fun `the migration marker survives cloning`() {
        val (world, _) = world()
        world.gameInfo.completedPromotionsMigrated = true
        assertTrue(world.gameInfo.clone().completedPromotionsMigrated)
    }

    @Test
    fun `completed promotions carry their effects and AI weight`() {
        val (world, civ) = world()
        val medic = world.ruleset.unitPromotions["Medic I"]!!
        assertEquals(-50, medic.getMatchingUniques(UniqueType.AiChoiceWeight).sumOf { it.params[0].toInt() })
        for (name in listOf("Artillery", "Atlatlist", "Field Gun"))
            assertTrue("$name shoots over obstacles", created(world, civ, name).hasUnique(UniqueType.IndirectFire))
        assertTrue(world.ruleset.unitPromotions["Indirect Fire"]!!.hasUnique(UniqueType.IndirectFire))
    }

    @Test
    fun `existing old promotion definitions preserve only their own names without blocking other migrations`() {
        for ((existing, replaced, replacement) in listOf(
            Triple("Medic", "[Chu-Ko-Nu] ability", "Logistics"),
            Triple("[Chu-Ko-Nu] ability", "Medic", "Medic I"),
        )) {
            val (world, civ) = world()
            val unit = world.addUnit("Warrior", civ, world.getTile(0, 0))
            val artillery = created(world, civ, "Artillery")
            artillery.promotions.promotions.remove("Indirect Fire")
            unit.promotions.promotions.addAll(listOf(existing, replaced))
            world.ruleset.unitPromotions[existing] = Promotion().apply { name = existing }
            try {
                world.gameInfo.completedPromotionsMigrated = false
                with(BackwardCompatibility) { world.gameInfo.migrateCompletedPromotions() }
                assertTrue("$existing is still defined", existing in unit.promotions.promotions)
                assertFalse("$replaced no longer exists", replaced in unit.promotions.promotions)
                assertTrue("$replacement replaces only the missing name", replacement in unit.promotions.promotions)
                assertTrue("a defined old name must not block unit grants", "Indirect Fire" in artillery.promotions.promotions)
            } finally {
                world.ruleset.unitPromotions.remove(existing)
            }
        }
    }

    @Test
    fun `indirect fire logistics and besiege affect actual attacks`() {
        val (world, civ) = world()
        val enemy = world.addCiv()
        val attacker = world.addUnit("Archer", civ, world.getTile(0, 0))
        val defender = world.addUnit("Warrior", enemy, world.getTile(1, 0))
        fun rangedModifiers() = BattleDamage.getAttackModifiers(
            MapUnitCombatant(attacker), MapUnitCombatant(defender), attacker.getTile()).values.sum()
        val before = rangedModifiers()
        attacker.promotions.addPromotion("Indirect Fire", isFree = true)
        assertEquals(before - 10, rangedModifiers())
        attacker.promotions.addPromotion("Logistics", isFree = true)
        assertEquals(before - 30, rangedModifiers())
        assertEquals(2, attacker.maxAttacksPerTurn())

        val swordsman = world.addUnit("Warrior", civ, world.getTile(-1, 0))
        val city = world.addCity(enemy, world.getTile(-2, 0))
        fun cityModifiers() = BattleDamage.getAttackModifiers(
            MapUnitCombatant(swordsman), CityCombatant(city), swordsman.getTile()).values.sum()
        val againstCity = cityModifiers()
        swordsman.promotions.addPromotion("Besiege", isFree = true)
        assertEquals(againstCity + 90, cityModifiers())
    }

    @Test
    fun `promotion choices respect the corrected prerequisites`() {
        val (world, civ) = world()
        val archer = world.addUnit("Archer", civ, world.getTile(0, 0))
        fun available() = archer.promotions.getAvailablePromotions().map { it.name }.toSet()
        archer.promotions.addPromotion("Barrage I", isFree = true)
        assertTrue("Medic I" in available())
        assertFalse("Logistics" in available())
        assertFalse("Indirect Fire" in available())
        archer.promotions.addPromotion("Accuracy III", isFree = true)
        assertTrue("Logistics" in available())
        val swordsman = world.addUnit("Warrior", civ, world.getTile(1, 0))
        assertFalse("Medic II needs Medic I", swordsman.promotions.getAvailablePromotions().any { it.name == "Medic II" })
        swordsman.promotions.addPromotion("Medic I", isFree = true)
        assertTrue(swordsman.promotions.getAvailablePromotions().any { it.name == "Medic II" })
    }

    @Test
    fun `morale and native tongue are lost when a unit is gifted`() {
        val (world, civ) = world()
        val recipient = world.addCiv()
        val unit = world.addUnit("Warrior", civ, world.getTile(0, 0))
        unit.promotions.addPromotion("Morale", isFree = true)
        unit.promotions.addPromotion("Native Tongue", isFree = true)
        val before = BattleDamage.getAttackModifiers(MapUnitCombatant(unit),
            MapUnitCombatant(world.addUnit("Warrior", recipient, world.getTile(1, 0))), unit.getTile()).values.sum()
        unit.gift(recipient, keepsPromotions = false)
        assertFalse("Morale" in unit.promotions.promotions)
        assertFalse("Native Tongue" in unit.promotions.promotions)
        assertEquals(10, before)
    }

    @Test
    fun `war canoes adds one sight while embarked`() {
        val (world, civ) = world(water = true)
        val unit = world.addUnit("Warrior", civ, world.getTile(0, 0))
        assertTrue(unit.isEmbarked())
        val before = unit.getVisibilityRange()
        unit.promotions.addPromotion("War Canoes", isFree = true)
        assertEquals(before + 1, unit.getVisibilityRange())
    }

    @Test
    fun `supply adds five healing in neutral waters`() {
        val (world, civ) = world(water = true)
        val ship = world.addUnit("Trireme", civ, world.getTile(0, 0))
        val before = ship.healingAmountForTile(ship.getTile(), noTerrainDamage = true)
        ship.promotions.addPromotion("Supply", isFree = true)
        assertEquals(before + 5, ship.healingAmountForTile(ship.getTile(), noTerrainDamage = true))
    }

    @Test
    fun `a new Siege Tower retains both healing contributions`() {
        val (world, civ) = world()
        val patient = world.addUnit("Warrior", civ, world.getTile(-2, 0))
        val tile = world.getTile(0, 0)
        val before = patient.healingAmountForTile(tile, noTerrainDamage = true)
        val tower = created(world, civ, "Siege Tower")
        assertTrue("Medic I" in tower.promotions.promotions)
        assertEquals(before + 10, patient.healingAmountForTile(tile, noTerrainDamage = true))
        assertFalse("Medic II remains flat until its territory rule is complete", "Medic II" in tower.promotions.promotions)
    }

    @Test
    fun `Medic I heals same-tile and adjacent units`() {
        val (world, civ) = world()
        val constants = world.ruleset.modOptions.constants
        val previous = constants.unitHealingLikeVp
        try {
            constants.unitHealingLikeVp = true
            val patient = world.addUnit("Warrior", civ, world.getTile(-2, 0))
            val tower = world.addUnit("Siege Tower", civ, world.getTile(0, 0))
            val sameTile = world.getTile(0, 0)
            val adjacentTile = world.getTile(1, 0)
            val sameBefore = patient.healingAmountForTile(sameTile, noTerrainDamage = true)
            val adjacentBefore = patient.healingAmountForTile(adjacentTile, noTerrainDamage = true)
            tower.promotions.addPromotion("Medic I", isFree = true)
            assertEquals(sameBefore + 5, patient.healingAmountForTile(sameTile, noTerrainDamage = true))
            assertEquals(adjacentBefore + 5, patient.healingAmountForTile(adjacentTile, noTerrainDamage = true))
        } finally {
            constants.unitHealingLikeVp = previous
        }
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
            game.completedPromotionsMigrated = false
            val archer = rome.units.placeUnitNearTile(tank.getTile().position, "Chu-Ko-Nu")!!
            archer.promotions.promotions.clear()
            archer.promotions.promotions.addAll(listOf("[Chu-Ko-Nu] ability", "Medic"))
            archer.promotions.XP = 30
            val loaded = UncivFiles.gameInfoFromString(UncivFiles.gameInfoToString(game, forceZip = false))

            val loadedTank = loaded.getCivilization("Rome").units.getUnitById(tank.id)!!
            assertTrue(loaded.freePromotionsMigrated)
            assertEquals(setOf("Armor Plating I"), loadedTank.promotions.promotions)
            assertEquals(1, times(loadedTank, "[+25]% Strength <when defending>"))
            val loadedArcher = loaded.getCivilization("Rome").units.getUnitById(archer.id)!!
            assertTrue(loaded.completedPromotionsMigrated)
            assertEquals(setOf("Logistics", "Medic I"), loadedArcher.promotions.promotions)
            assertEquals(30, loadedArcher.promotions.XP)
            assertEquals(1, times(loadedArcher, "[-20]% Strength <when making a ranged attack>"))
            assertEquals(1, times(loadedArcher, "Units on this tile heal [5] HP when healing"))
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
