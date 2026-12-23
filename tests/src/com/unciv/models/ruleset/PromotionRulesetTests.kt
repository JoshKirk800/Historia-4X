package com.unciv.models.ruleset

import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The promotion trees of Brave New World hang together */
@RunWith(BaseTestRunner::class)
class PromotionRulesetTests {
    private val ruleset = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).ruleset   // TestGame loads the rulesets when run alone

    /** The promotions a unit of this type and VP combat class can take, as [com.unciv.logic.map.mapunit.UnitPromotions.isApplicableToUnit] decides for a military unit */
    private fun promotionsOf(unitType: String, combatClass: String?) = ruleset.unitPromotions.values.filter {
        val combats = it.vpUnitCombats
        if (combats != null && combatClass != null && combatClass != "NO_VP_COUNTERPART") combatClass in combats else unitType in it.unitTypes
    }

    /** A promotion a unit class can take can be reached by that class: it has no prerequisite, or one of its prerequisites is reachable for the
     *  class, a unit of the class starts with it, or no unit type lists it (a promotion that buildings, policies or abilities give, like the
     *  Ikanda's Buffalo Horns). Catches promotions merged across types whose prerequisites only one type can have (the air units' Ambush once
     *  needed Shock II or Drill II) and a combat class given a promotion whose prerequisites it cannot take (Blitz of the naval melee ships). */
    @Test
    fun `every promotion a unit class can take can be reached by that class`() {
        val unreachable = mutableListOf<String>()
        for ((unitType, combatClass) in ruleset.units.values.map { it.unitType to it.vpCombatClass }.distinct()) {
            val listed = promotionsOf(unitType, combatClass).associateBy { it.name }
            val reachable = listed.values.filter { it.prerequisites.isEmpty() }.map { it.name }.toMutableSet()
            reachable += ruleset.units.values.filter { it.unitType == unitType }.flatMap { it.promotions }
            reachable += ruleset.unitPromotions.values.filter { it.unitTypes.isEmpty() }.map { it.name }
            do {
                val more = listed.values.filter { it.name !in reachable && it.prerequisites.any { p -> p in reachable } }
                reachable += more.map { it.name }
            } while (more.isNotEmpty())
            unreachable += listed.keys.filter { it !in reachable }.map { "$unitType/$combatClass: $it" }
        }
        assertEquals(emptyList<String>(), unreachable.sorted())
    }

    /** unitTypes of a promotion with VP combat classes names the unit types that hold units of those classes (the Civilopedia and the picker order read it) */
    @Test
    fun `the unit types of a promotion with VP combat classes are the types of units of those classes`() {
        val typeNames = ruleset.unitTypes.keys
        val wrong = ruleset.unitPromotions.values.filter { it.vpUnitCombats != null }.mapNotNull {
            val expected = ruleset.units.values.filter { u -> u.vpCombatClass in it.vpUnitCombats!! }.map { u -> u.unitType }.toSet()
            val listed = it.unitTypes.filter { t -> t in typeNames }.toSet()
            if (listed == expected) null else "${it.name}: listed $listed, units of its classes are in $expected"
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
