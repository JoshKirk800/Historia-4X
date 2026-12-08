package com.unciv.logic.map.mapunit

import com.unciv.json.json
import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueTriggerActivation
import com.unciv.models.ruleset.unique.UniqueParameterType
import com.unciv.models.ruleset.unique.UniqueTarget
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.models.ruleset.validation.RulesetErrorSeverity
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Plague slice P1: the VP plague promotions, their inflictor rows and the promotion blocks as DATA (the uniques of a TEST ruleset, parsed and validated like any other),
 * and `UnitPromotions.plagueGainedTurns` as persisted state. Nothing reads either at runtime yet, so nothing here changes a game.
 * Values: Vox Populi `UnitPromotions` rows with `PlagueID != -1` (PROMOTION_BOARDED_1/2, DAZED, ON_FIRE, MAIMED, PRISONERS_OF_WAR), `UnitPromotions_Plagues` and `UnitPromotions_BlockedPromotions`.
 */
@RunWith(BaseTestRunner::class)
class VpPlagueDataTests {
    private val boarded1 = "Boarded I"
    private val boarded2 = "Boarded II"
    private val dazed = "Dazed"
    private val onFire = "On Fire"
    private val maimed = "Maimed"
    private val pow = "Prisoners of War"
    private val plagueNames = listOf(boarded1, boarded2, dazed, onFire, maimed, pow)

    /** name to uniques, in the order the rulegen candidate writes them: `Unavailable` (CannotBeChosen), the stat, then the plague metadata. */
    private val plagues = mapOf(
        boarded1 to listOf("Unavailable", "[-2] Movement", "VP plague ID [1] priority [0] duration [1]"),
        boarded2 to listOf("Unavailable", "[-4] Movement", "VP plague ID [1] priority [1] duration [1]"),
        dazed to listOf("Unavailable", "[-15]% Strength", "VP plague ID [2] priority [0] duration [5]"),
        onFire to listOf("Unavailable", "[+20]% damage taken", "VP plague ID [4] priority [0] duration [1]"),
        maimed to listOf("Unavailable", "[-1] Movement", "VP plague ID [5] priority [0] duration [1]"),
        pow to listOf("Unavailable", "Can build [All] improvements at a [-50]% rate", "VP plague ID [3] priority [0] duration [50]"),
    )

    /** The six UnitPromotions_Plagues rows by inflicting promotion: one unique per row, `<when attacking>` where only ApplyOnAttack is set, none where both are. */
    private val inflictors = mapOf(
        "Boarding Party I" to listOf("Inflicts VP plague [$boarded1] on [Water] units with a [100]% chance"),
        "Boarding Party III" to listOf("Inflicts VP plague [$boarded2] on [Water] units with a [100]% chance"),
        "Concussive Hit" to listOf("Unavailable", "Inflicts VP plague [$dazed] on [Land] units with a [100]% chance <when attacking>"),
        "Greek Fire" to listOf(
            "Unavailable",
            "Inflicts VP plague [$onFire] on [Land] units with a [100]% chance <when attacking>",
            "Inflicts VP plague [$onFire] on [Water] units with a [100]% chance <when attacking>"
        ),
        "Maim" to listOf("Unavailable", "Inflicts VP plague [$maimed] on [Land] units with a [100]% chance <when attacking>"),
    )

    /** UnitPromotions_BlockedPromotions rows that block a plague: the holder blocks it. */
    private val blockers = mapOf(
        "Boarding Party II" to listOf("Blocks VP promotion [$boarded1]", "Blocks VP promotion [$boarded2]"),
        "Indomitable" to listOf("Blocks VP promotion [$boarded1]", "Blocks VP promotion [$boarded2]"),
        "Riachuelo" to listOf("Blocks VP promotion [$boarded1]", "Blocks VP promotion [$boarded2]"),
        "Statue of Zeus" to listOf("Blocks VP promotion [$pow]"),
    )

    private fun fixtureGame(): TestGame {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        // New objects in the clone's own map: the live Boarding Party objects are shared with the cached ruleset and stay as they are
        for ((name, uniques) in plagues + inflictors + blockers)
            game.ruleset.unitPromotions[name] = Promotion().apply {
                this.name = name
                this.uniques = ArrayList(uniques)
            }
        return game
    }

    private fun Promotion.uniqueOf(type: UniqueType) = uniqueObjects.filter { it.type == type }

    // ---- the data ----

    @Test
    fun `the six plague promotions carry the exact VP stat, metadata and unavailable uniques`() {
        val game = fixtureGame()
        for ((name, uniques) in plagues) {
            val promotion = game.ruleset.unitPromotions[name]!!
            assertEquals(name, uniques, promotion.uniques)
            assertTrue(name, promotion.uniqueObjects.all { it.type != null })
            assertTrue("$name is not choosable", promotion.hasUnique(UniqueType.Unavailable))
            assertFalse("$name does not use SkipPromotion", promotion.hasUnique(UniqueType.SkipPromotion))
        }
    }

    @Test
    fun `plague metadata parses to the VP ID, priority and duration`() {
        val game = fixtureGame()
        val expected = mapOf(
            boarded1 to listOf("1", "0", "1"), boarded2 to listOf("1", "1", "1"), dazed to listOf("2", "0", "5"),
            onFire to listOf("4", "0", "1"), maimed to listOf("5", "0", "1"), pow to listOf("3", "0", "50")
        )
        for ((name, params) in expected) {
            val metadata = game.ruleset.unitPromotions[name]!!.uniqueOf(UniqueType.PlagueMetadataVp)
            assertEquals(name, 1, metadata.size)
            assertEquals(name, params, metadata.single().params)
        }
        // IDs 1..5, one per kind of penalty: Boarded I and II share an ID and differ in priority
        assertEquals(setOf("1", "2", "3", "4", "5"), plagueNames.map { game.ruleset.unitPromotions[it]!!.uniqueOf(UniqueType.PlagueMetadataVp).single().params[0] }.toSet())
    }

    @Test
    fun `signed stat values parse with their sign`() {
        val game = fixtureGame()
        fun single(name: String, type: UniqueType) = game.ruleset.unitPromotions[name]!!.uniqueOf(type).single()
        assertEquals("-2", single(boarded1, UniqueType.Movement).params[0])
        assertEquals("-4", single(boarded2, UniqueType.Movement).params[0])
        assertEquals("-1", single(maimed, UniqueType.Movement).params[0])
        assertEquals("-15", single(dazed, UniqueType.Strength).params[0])
        assertEquals("+20", single(onFire, UniqueType.DamageTakenModifier).params[0])
        assertEquals(20, single(onFire, UniqueType.DamageTakenModifier).params[0].toInt())
        val rate = single(pow, UniqueType.ImprovementTimeIncrease)
        assertEquals(listOf("All", "-50"), rate.params)
        // The work rate of every build, not a filtered subset
        assertEquals(-50, rate.params[1].toInt())
    }

    @Test
    fun `the six transfer rows parse one unique each with both Greek Fire domains`() {
        val game = fixtureGame()
        val rows = inflictors.flatMap { (name, _) ->
            game.ruleset.unitPromotions[name]!!.uniqueOf(UniqueType.PlagueTransferVp).map { name to it }
        }
        assertEquals(6, rows.size)
        val byInflictor = rows.groupBy({ it.first }, { it.second })
        assertEquals(setOf("Boarding Party I", "Boarding Party III", "Concussive Hit", "Greek Fire", "Maim"), byInflictor.keys)
        assertEquals(listOf(listOf(onFire, "Land", "100"), listOf(onFire, "Water", "100")), byInflictor["Greek Fire"]!!.map { it.params })
        assertEquals(listOf(boarded1, "Water", "100"), byInflictor["Boarding Party I"]!!.single().params)
        assertEquals(listOf(boarded2, "Water", "100"), byInflictor["Boarding Party III"]!!.single().params)
        assertEquals(listOf(dazed, "Land", "100"), byInflictor["Concussive Hit"]!!.single().params)
        assertEquals(listOf(maimed, "Land", "100"), byInflictor["Maim"]!!.single().params)
    }

    @Test
    fun `attack and defense flags are the conditionals, both flags meaning none`() {
        val game = fixtureGame()
        fun row(name: String) = game.ruleset.unitPromotions[name]!!.uniqueOf(UniqueType.PlagueTransferVp).first()
        // Boarding Party rows have ApplyOnAttack = ApplyOnDefense = 1: no conditional, so both
        for (both in listOf("Boarding Party I", "Boarding Party III"))
            assertTrue(both, row(both).modifiers.isEmpty())
        // the others ApplyOnAttack only
        for (attackOnly in listOf("Concussive Hit", "Greek Fire", "Maim")) {
            assertEquals(attackOnly, listOf(UniqueType.ConditionalAttacking), row(attackOnly).modifiers.map { it.type })
            assertFalse(attackOnly, row(attackOnly).hasModifier(UniqueType.ConditionalDefending))
        }
    }

    @Test
    fun `inflictors that VP does not let a player choose are unavailable`() {
        val game = fixtureGame()
        for (name in listOf("Concussive Hit", "Greek Fire", "Maim"))
            assertTrue(name, game.ruleset.unitPromotions[name]!!.hasUnique(UniqueType.Unavailable))
        for (name in listOf("Boarding Party I", "Boarding Party III"))
            assertFalse(name, game.ruleset.unitPromotions[name]!!.hasUnique(UniqueType.Unavailable))
    }

    @Test
    fun `blockers parse with the plague they block`() {
        val game = fixtureGame()
        for ((name, uniques) in blockers) {
            val parsed = game.ruleset.unitPromotions[name]!!.uniqueOf(UniqueType.BlocksVpPromotion)
            assertEquals(name, uniques.size, parsed.size)
            assertEquals(name, uniques.map { it.substringAfter('[').substringBefore(']') }, parsed.map { it.params[0] })
        }
        assertEquals(7, blockers.values.sumOf { it.size })
    }

    @Test
    fun `the new uniques are Unit uniques with the intended parameter types`() {
        fun types(type: UniqueType) = type.parameterTypeMap.map { it.single() }
        assertEquals(listOf(UniqueParameterType.NonNegativeNumber, UniqueParameterType.NonNegativeNumber, UniqueParameterType.PositiveNumber), types(UniqueType.PlagueMetadataVp))
        assertEquals(listOf(UniqueParameterType.Promotion, UniqueParameterType.UnitTypeFilter, UniqueParameterType.NonNegativeNumber), types(UniqueType.PlagueTransferVp))
        assertEquals(listOf(UniqueParameterType.Promotion), types(UniqueType.BlocksVpPromotion))
        for (type in listOf(UniqueType.PlagueMetadataVp, UniqueType.PlagueTransferVp, UniqueType.BlocksVpPromotion))
            assertEquals(type.name, listOf(UniqueTarget.Unit), type.targetTypes.toList())
    }

    @Test
    fun `the fixture passes the ruleset validator and typos in the new uniques do not`() {
        val game = fixtureGame()
        val names = plagues.keys + inflictors.keys + blockers.keys
        fun errorsOf(ruleset: com.unciv.models.ruleset.Ruleset) = ruleset.getErrorList().filter {
            it.errorSeverityToReport >= RulesetErrorSeverity.Warning && names.any { name -> it.text.contains(name) } }
        assertEquals(emptyList<String>(), errorsOf(game.ruleset).map { it.text })

        val broken = fixtureGame()
        val bad = listOf(
            "VP plague ID [-1] priority [0] duration [1]",            // no negative ID: -1 is how VP says "none"
            "VP plague ID [1] priority [-1] duration [1]",            // no negative priority
            "VP plague ID [1] priority [0] duration [0]",             // duration must be positive
            "Inflicts VP plague [No such promotion] on [Land] units with a [100]% chance",
            "Inflicts VP plague [$dazed] on [Land] units with a [many]% chance",
            "Inflicts VP plague [$dazed] on [Land] units with a [-5]% chance",
            "Blocks VP promotion [No such promotion]",
            "[x] Movement",
        )
        val holder = broken.ruleset.unitPromotions[dazed]!!
        holder.uniques = ArrayList(holder.uniques + bad)
        val problems = broken.ruleset.getErrorList().filter { it.errorSeverityToReport >= RulesetErrorSeverity.Warning && it.text.contains(dazed) }.map { it.text }
        // each broken unique is reported by its own text, by an error that is about that unique and no other
        for (text in bad)
            assertEquals("$text: $problems", 1, problems.count { it.contains("\"$text\"") })
    }

    // ---- the persisted map ----

    private fun newUnitWithMap(): Pair<TestGame, MapUnit> {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(HexCoord.Zero))
        unit.promotions.plagueGainedTurns[dazed] = 7
        unit.promotions.plagueGainedTurns[pow] = 12
        return game to unit
    }

    @Test
    fun `old saves without the map load with an empty map`() {
        val old = json().fromJson(UnitPromotions::class.java, """{"XP":15,"promotions":["Shock I"],"numberOfPromotions":1}""")
        assertTrue(old.plagueGainedTurns.isEmpty())
        assertEquals(15, old.XP)
        assertEquals(setOf("Shock I"), old.promotions)
    }

    @Test
    fun `a non empty map survives a save and load`() {
        val (_, unit) = newUnitWithMap()
        val text = json().toJson(unit.promotions)
        assertTrue(text, text.contains("plagueGainedTurns"))
        val loaded = json().fromJson(UnitPromotions::class.java, text)
        assertEquals(mapOf(dazed to 7, pow to 12), loaded.plagueGainedTurns)
        assertEquals(unit.promotions, loaded)
    }

    @Test
    fun `a map is not lost even when nothing else in the promotions differs from a fresh unit`() {
        val only = UnitPromotions()
        only.plagueGainedTurns[onFire] = 3
        assertNotNull(only.plagueGainedTurns[onFire])
        assertFalse("equals ignores the map: the json would leave it out", only == UnitPromotions())
        val text = json().toJson(only)
        assertEquals(mapOf(onFire to 3), json().fromJson(UnitPromotions::class.java, text).plagueGainedTurns)
        // and the unit that holds it keeps it as well
        val (game, unit) = newUnitWithMap()
        unit.promotions.plagueGainedTurns.remove(pow)
        unit.promotions.plagueGainedTurns.remove(dazed)
        assertEquals(UnitPromotions(), unit.promotions)
        unit.promotions.plagueGainedTurns[dazed] = 1
        assertFalse(unit.promotions == UnitPromotions())
        assertNotNull(game)
    }

    @Test
    fun `turn zero is a plain value that round trips`() {
        val p = UnitPromotions()
        p.plagueGainedTurns[dazed] = 0
        assertEquals(mapOf(dazed to 0), json().fromJson(UnitPromotions::class.java, json().toJson(p)).plagueGainedTurns)
        assertEquals(mapOf(dazed to 0), p.clone().plagueGainedTurns)
        assertFalse(p == UnitPromotions())
    }

    @Test
    fun `equals compares the map by content`() {
        val a = UnitPromotions().apply { plagueGainedTurns[dazed] = 4 }
        val b = UnitPromotions().apply { plagueGainedTurns[dazed] = 4 }
        val c = UnitPromotions().apply { plagueGainedTurns[dazed] = 5 }
        val d = UnitPromotions().apply { plagueGainedTurns[pow] = 4 }
        assertEquals(a, b)
        assertFalse(a == c)
        assertFalse(a == d)
    }

    @Test
    fun `clone copies the map and is independent of the original`() {
        val (_, unit) = newUnitWithMap()
        val copy = unit.promotions.clone()
        assertEquals(unit.promotions, copy)
        assertNotSame(unit.promotions.plagueGainedTurns, copy.plagueGainedTurns)
        copy.plagueGainedTurns[dazed] = 99
        copy.plagueGainedTurns[onFire] = 1
        assertEquals(mapOf(dazed to 7, pow to 12), unit.promotions.plagueGainedTurns)
        unit.promotions.plagueGainedTurns[maimed] = 2
        assertNull(copy.plagueGainedTurns[maimed])
    }

    @Test
    fun `cloning a unit copies the map independently`() {
        val (_, unit) = newUnitWithMap()
        val cloned = unit.clone()
        assertEquals(mapOf(dazed to 7, pow to 12), cloned.promotions.plagueGainedTurns)
        assertNotSame(unit.promotions.plagueGainedTurns, cloned.promotions.plagueGainedTurns)
        cloned.promotions.plagueGainedTurns.clear()
        assertEquals(2, unit.promotions.plagueGainedTurns.size)
    }

    @Test
    fun `a unit upgrade keeps the map and does not crash`() {
        val game = TestGame()
        game.makeHexagonalMap(5)
        val from = game.createBaseUnit()
        from.upgradesTo = "Warrior"
        val civ = game.addCiv()
        var unit = game.addUnit(from.name, civ, game.getTile(HexCoord.Zero))
        unit.promotions.plagueGainedTurns[dazed] = 7
        UniqueTriggerActivation.triggerUnique(Unique("[This Unit] upgrades for free including special upgrades"), unit)
        unit = game.getTile(HexCoord.Zero).getFirstUnit()!!
        assertEquals("Warrior", unit.baseUnit.name)
        assertEquals(mapOf(dazed to 7), unit.promotions.plagueGainedTurns)
    }

    // ---- default JSON stays as it was ----

    @Test
    fun `a default promotions object leaves the plague map out of its json`() {
        assertFalse(json().toJson(UnitPromotions()).contains("plagueGainedTurns"))
        val (_, unit) = newUnitWithMap()
        unit.promotions.plagueGainedTurns.clear()
        assertFalse(json().toJson(unit).contains("plagueGainedTurns"))
    }

    // ---- nothing is switched on ----

    @Test
    fun `the plague switch is off by default and live promotions carry none of the new uniques`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        assertFalse(game.ruleset.modOptions.constants.plagueLikeVp)
        val newTypes = setOf(UniqueType.PlagueMetadataVp, UniqueType.PlagueTransferVp, UniqueType.BlocksVpPromotion)
        for (promotion in game.ruleset.unitPromotions.values)
            assertTrue(promotion.name, promotion.uniqueObjects.none { it.type in newTypes })
        assertTrue(plagueNames.none { it in game.ruleset.unitPromotions })
    }
}
