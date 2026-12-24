package com.unciv.models.ruleset

import com.unciv.logic.BackwardCompatibility.addMissingAuditedFreePromotions
import com.unciv.logic.BackwardCompatibility.removeMissingModReferences
import com.unciv.logic.civilization.Civilization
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
 *  The units list the free promotions of Vox Populi (Unit_FreePromotions, ref/db/vp.sqlite) that the ruleset has a promotion for: `tools/rulegen/freepromotions.py` makes the list of each unit
 *  from its `vpFreePromotions`. The Privateer has none (VP's UNIT_PRIVATEER has no row), the Sea Beggar has Vanguard, Supply and Prize Ships (UNIT_DUTCH_SEA_BEGGAR).
 */
@RunWith(BaseTestRunner::class)
class FreePromotionAuditTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
    private val ruleset get() = game.ruleset

    /** The promotions of the Brave New World that are named for a unit's own ability: they carry one VP type, but are not VP's row for every unit that has it. A unit keeps them though its rows do not give the type. */
    private val bnwNamed = setOf("Ignore terrain cost", "Slinger Withdraw", "[Sipahi] ability", "[Hussar] ability")

    /** unit -> the promotions of its free rows that it does not list: the Brave New World's own named promotions (the carriers above and `[Cossack] ability`, `[Norwegian Ski Infantry] ability`),
     *  Sentry (the Hakkapeliitta's Sight is written as the unit's own unique) and Ace Pilot I (the air units have their interception chance as a unique of their own, a second one would add to it) */
    private val unlisted = mapOf(
        "Bowman" to setOf("[Cossack] ability"), "Pictish Warrior" to setOf("[Norwegian Ski Infantry] ability", "[Sipahi] ability"), "Nau" to setOf("Slinger Withdraw"),
        "Minuteman" to setOf("Ignore terrain cost"), "Berber Cavalry" to setOf("Ignore terrain cost"), "Hakkapeliitta" to setOf("Sentry"),
        "Comanche Riders" to setOf("[Sipahi] ability", "Slinger Withdraw"), "Paratrooper" to setOf("[Sipahi] ability"),
        "Triplane" to setOf("Ace Pilot I"), "Fighter" to setOf("Ace Pilot I"), "Zero" to setOf("Ace Pilot I"), "Jet Fighter" to setOf("Ace Pilot I"),
        "Great Musician" to setOf("Can Enter Rival Territory"), "Great Prophet" to setOf("Can Enter Rival Territory"),
    )

    /** The promotions of unique units that their rows do not give and the ruleset keeps: it has no VP promotion for what they do yet, and a unique unit loses no ability without one */
    private val kept = setOf("Longbowman" to "Extended Range", "Keshik" to "Great Generals I", "Keshik" to "Quick Study", "Minuteman" to "Drill I", "Horse Archer" to "Accuracy I",
        "African Forest Elephant" to "Great Generals II")

    private fun carriers(type: String) = ruleset.unitPromotions.values.filter { p -> p.vpTypes.orEmpty().let { it.size == 1 && it.single().type == type } }

    @Test
    fun `no unit lists a promotion of one VP row that its free rows do not give`() {
        val extra = mutableListOf<String>()
        for (unit in ruleset.units.values) {
            val free = unit.vpFreePromotions?.map { it.type } ?: continue
            for (name in unit.promotions) {
                val types = ruleset.unitPromotions[name]?.vpTypes.orEmpty().map { it.type }
                if (types.size == 1 && types.single() !in free && name !in bnwNamed && unit.name to name !in kept) extra += "${unit.name} lists $name (${types.single()})"
            }
        }
        assertEquals(emptyList<String>(), extra)
        // the exceptions are real: a unit that lists one of them has the row of another unit's type
        for (name in bnwNamed) assertTrue(name, ruleset.units.values.any { name in it.promotions })
        for ((unit, name) in kept) assertTrue("$unit $name", name in ruleset.units.getValue(unit).promotions)
    }

    @Test
    fun `each unit lists the promotion of every free row that has one, but the declared`() {
        val missing = mutableMapOf<String, MutableSet<String>>()
        for (unit in ruleset.units.values) {
            val free = unit.vpFreePromotions?.map { it.type } ?: continue
            for (type in free) for (promotion in carriers(type)) if (promotion.name !in unit.promotions) missing.getOrPut(unit.name) { mutableSetOf() } += promotion.name
        }
        assertEquals(unlisted, missing)
    }

    @Test
    fun `the Privateer has no free promotion and the Sea Beggar those of its VP rows`() {
        assertTrue(ruleset.units.getValue("Privateer").promotions.isEmpty())
        assertEquals(setOf("Vanguard", "Supply", "Prize Ships"), ruleset.units.getValue("Sea Beggar").promotions.toSet())
        assertEquals(3, ruleset.units.getValue("Sea Beggar").promotions.size)
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply {
            makeHexagonalMap(3)
            for (tile in tileMap.values.toList()) setTileTerrain(tile.position, "Coast")
        }
        val civ = world.addCiv()
        for (tech in world.ruleset.technologies.keys) civ.tech.addTechnology(tech)
        assertEquals(emptySet<String>(), created(world, civ, "Privateer").promotions.promotions)
        assertEquals(setOf("Vanguard", "Supply", "Prize Ships"), created(world, civ, "Sea Beggar").promotions.promotions)
    }

    @Test
    fun `the unique units have the promotions of their VP rows`() {
        val expected = mapOf(
            "Jaguar" to setOf("[Jaguar] ability", "Coup de Grace"), "Samurai" to setOf("Great Generals II", "Quick Study"),
            "Sipahi" to setOf("[Sipahi] ability", "Overrun"), "Hakkapeliitta" to setOf("[Hakkapeliitta] ability"),
            "Minuteman" to setOf("Drill I", "Barrage I"), "Longbowman" to setOf("Extended Range"), "Keshik" to setOf("Great Generals I", "Quick Study"),
            "African Forest Elephant" to setOf("Great Generals II"), "Horse Archer" to setOf("Accuracy I"),
            "Mehal Sefari" to setOf("Home Sweet Home", "Field Works I", "Formation I", "Cover I", "Homeland Guardian"),
            "Persian Immortal" to setOf("[Persian Immortal] ability", "Formation I", "Armor Plating I"),
            "Maori Warrior" to setOf("Haka War Dance", "Formation I"), "Pathfinder" to setOf("Ignore terrain cost"),
            "Hwach'a" to setOf("Cover I", "Splash I"), "Panzer" to setOf("Armor Plating I", "Mobility"),
        )
        for ((name, promotions) in expected) {
            assertEquals(name, promotions, ruleset.units.getValue(name).promotions.toSet())
            assertEquals(name, promotions.size, ruleset.units.getValue(name).promotions.size)
        }
    }

    @Test
    fun `Mobility is the sixth move of the Panzer and Air Supremacy I the bonus of the fighters against Air units, not beside the old ones`() {
        val panzer = ruleset.units.getValue("Panzer")
        assertEquals(5, panzer.movement)   // UNIT_GERMAN_PANZER.Moves, the tank's; Mobility's +1 comes on top as it did when the ruleset had it folded into the unit's 6
        assertTrue("Mobility" in panzer.promotions)
        assertEquals(1, ruleset.unitPromotions.getValue("Mobility").uniques.count { it == "[+1] Movement" })
        for (name in listOf("Fighter", "Triplane", "Zero", "Jet Fighter")) {
            val unit = ruleset.units.getValue(name)
            assertTrue(name, "Air Supremacy I" in unit.promotions)
            assertFalse(name, "[+150]% Strength <vs [Bomber] units>" in unit.uniques)
            assertEquals(name, name == "Jet Fighter", "[+150]% Strength <vs [Helicopter] units>" in unit.uniques)   // PROMOTION_ANTI_HELICOPTER is the Jet Fighter's own row
        }
    }

    @Test
    fun `Formation I is the anti-mounted bonus of the Spearman and its line, not one beside the Brave New World's`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(3) }
        val civ = world.addCiv()
        for (tech in world.ruleset.technologies.keys) civ.tech.addTechnology(tech)
        for (name in listOf("Spearman", "Hoplite", "Pikeman", "Impi", "Landsknecht", "Tercio", "Persian Immortal", "Marauder")) {
            val unit = ruleset.units.getValue(name)
            assertTrue(name, "Formation I" in unit.promotions)
            assertFalse(name, "[+50]% Strength <vs [Mounted] units>" in unit.uniques)
            val made = created(world, civ, name)
            assertEquals(name, if (name == "Landsknecht") 2 else 1, made.getUniques().count { it.text == "[+33]% Strength <vs [Mounted] units>" })
            assertEquals(name, 0, made.getUniques().count { it.text == "[+50]% Strength <vs [Mounted] units>" })
        }
    }

    @Test
    fun `a saved unit keeps the promotions it holds when its unit lists others now`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply {
            makeHexagonalMap(3)
            for (tile in tileMap.values.toList()) setTileTerrain(tile.position, "Coast")
        }
        val civ = world.addCiv()
        val ship = world.addUnit("Privateer", civ, world.getTile(0, 0))
        ship.promotions.promotions.clear()
        ship.promotions.promotions.addAll(listOf("Hull I", "Prize Ships", "Cover I"))
        world.gameInfo.removeMissingModReferences()
        world.gameInfo.addMissingAuditedFreePromotions()
        assertEquals(setOf("Hull I", "Prize Ships", "Cover I"), ship.promotions.promotions)
    }

    @Test
    fun `a unit made before the audit gets the promotions the audit listed, once, and nothing is taken away`() {
        val world = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(3) }
        val civ = world.addCiv()
        for (tech in world.ruleset.technologies.keys) civ.tech.addTechnology(tech)
        val spearman = created(world, civ, "Spearman")
        val rifleman = civ.units.placeUnitNearTile(world.getTile(1, 0).position, "Rifleman")!!
        val warrior = world.addUnit("Warrior", civ, world.getTile(-1, 0))
        assertEquals(setOf("Formation I"), spearman.promotions.promotions)
        // as saved before the audit: no Formation I (the Spearman had the +50% against Mounted of its base unit), and a promotion it was given otherwise
        spearman.promotions.promotions.clear()
        spearman.promotions.promotions.add("Shock I")
        rifleman.promotions.promotions.clear()
        warrior.promotions.promotions.add("Shock I")
        for (unit in listOf(spearman, rifleman, warrior)) unit.updateUniques()
        world.gameInfo.freePromotionsAuditMigrated = false
        assertEquals(0, spearman.getUniques().count { it.text == "[+33]% Strength <vs [Mounted] units>" })

        world.gameInfo.addMissingAuditedFreePromotions()

        assertEquals(setOf("Shock I", "Formation I"), spearman.promotions.promotions)
        assertEquals(1, spearman.getUniques().count { it.text == "[+33]% Strength <vs [Mounted] units>" })
        assertEquals(setOf("Field Works I", "Formation I"), rifleman.promotions.promotions)
        assertEquals(setOf("Shock I"), warrior.promotions.promotions)
        assertTrue(world.gameInfo.clone().freePromotionsAuditMigrated)
        spearman.promotions.promotions.remove("Formation I")
        world.gameInfo.addMissingAuditedFreePromotions()
        assertEquals("not given back once the migration has run", setOf("Shock I"), spearman.promotions.promotions)
    }

    private fun created(world: TestGame, civ: Civilization, name: String): MapUnit =
        civ.units.placeUnitNearTile(world.getTile(0, 0).position, name) ?: error("$name was not placed")
}
