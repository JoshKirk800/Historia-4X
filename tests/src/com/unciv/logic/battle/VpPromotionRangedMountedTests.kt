package com.unciv.logic.battle

import com.unciv.logic.automation.unit.PromotionCombatClassification
import com.unciv.logic.automation.unit.PromotionMatchupEffects
import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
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
 *  VP 5.4.8 RangedDefenseMod (CvUnit::GetMaxDefenseStrength, V:CvUnit.cpp:16829-16830; every ranged attack, city bombardment included:
 *  V:CvCity.cpp:33288) and the Mounted class (V:CvUnit.cpp:17510-17513), behind `promotionRangedDefenseLikeVp` and `mountedClassMatchupLikeVp`.
 */
@RunWith(GdxTestRunner::class)
class VpPromotionRangedMountedTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(5) }
    private val constants = game.ruleset.modOptions.constants
    private val oldRanged = constants.promotionRangedDefenseLikeVp
    private val oldClass = constants.mountedClassMatchupLikeVp
    private val oldFlag = constants.mountedUnitFlagLikeVp
    private val ours = game.addCiv(isPlayer = true)
    private val theirs = game.addCiv(isPlayer = true)

    init {
        ours.diplomacyFunctions.makeCivilizationsMeet(theirs)
        ours.getDiplomacyManager(theirs)!!.declareWar()
    }

    @After fun restore() {
        constants.promotionRangedDefenseLikeVp = oldRanged
        constants.mountedClassMatchupLikeVp = oldClass
        constants.mountedUnitFlagLikeVp = oldFlag
    }

    private fun unit(civ: Civilization, x: Int, y: Int, type: String = "Sword", ranged: Boolean = false, vpClass: String? = null, uniques: List<String> = emptyList()): MapUnit {
        val base = game.createBaseUnit(type, *uniques.toTypedArray())
        base.strength = 10
        base.rangedStrength = if (ranged) 10 else 0
        base.range = 2
        base.vpCombatClass = vpClass
        return game.addUnit(base.name, civ, game.getTile(x, y))
    }
    private fun grant(unit: MapUnit, text: String) {
        unit.promotions.addPromotion(game.createUnitPromotion(text).name, isFree = true)
    }
    private fun defend(attacker: ICombatant, defender: MapUnit) =
        BattleDamage.getDefendingStrength(attacker, MapUnitCombatant(defender), defender.getTile())

    @Test fun `a ranged attacker triggers the defense bonus and a melee one does not`() {
        val defender = unit(ours, 0, 0)
        grant(defender, "[+50]% Strength <vs [Ranged] units> <when defending>")
        val shooter = MapUnitCombatant(unit(theirs, 2, 0, ranged = true))
        val swordsman = MapUnitCombatant(unit(theirs, 0, 1))
        assertEquals(15f, defend(shooter, defender), 0.001f)
        assertEquals(10f, defend(swordsman, defender), 0.001f)
    }

    @Test fun `a city bombards as a ranged attacker only with the switch`() {
        val defender = unit(ours, 0, 0)
        grant(defender, "[+50]% Strength <vs [Ranged] units> <when defending>")
        val city = CityCombatant(game.addCity(theirs, game.getTile(2, 0)))
        constants.promotionRangedDefenseLikeVp = false
        assertEquals(10f, defend(city, defender), 0.001f)
        constants.promotionRangedDefenseLikeVp = true
        assertEquals(15f, defend(city, defender), 0.001f)
    }

    @Test fun `the switch does not make a city ranged for other filters or while attacking`() {
        val defender = unit(ours, 0, 0)
        grant(defender, "[+50]% Strength <vs [Melee] units> <when defending>")
        grant(defender, "[+50]% Strength <vs [Ranged] units> <when attacking>")
        val city = CityCombatant(game.addCity(theirs, game.getTile(2, 0)))
        constants.promotionRangedDefenseLikeVp = true
        assertEquals(10f, defend(city, defender), 0.001f)
        // The city is the target here: a bonus against ranged attackers must not apply to a unit attacking it.
        val attackOn = BattleDamage.getAttackingStrength(MapUnitCombatant(defender), city, defender.getTile(), ignoreFlanking = true)
        constants.promotionRangedDefenseLikeVp = false
        assertEquals(attackOn, BattleDamage.getAttackingStrength(MapUnitCombatant(defender), city, defender.getTile(), ignoreFlanking = true), 0.001f)
    }

    @Test fun `the projection reads Historia's effect and demands the VP column to agree`() {
        val warrior = game.addUnit("Warrior", game.addCiv(game.ruleset.nations.getValue("America")), game.getTile(0, 0))
        val field = PromotionCombatClassification.projectors.getValue("rangedDefenseMod")
        val cover = game.ruleset.unitPromotions.getValue("Cover I")
        constants.promotionRangedDefenseLikeVp = true
        assertEquals(PromotionProjection.Value(25), field.candidate(warrior, cover))
        assertEquals(PromotionProjection.Value(0), field.candidate(warrior, game.ruleset.unitPromotions.getValue("Buffalo Horns")))
        constants.promotionRangedDefenseLikeVp = false
        assertTrue(field.candidate(warrior, cover) is PromotionProjection.Unprojectable)
        assertTrue(field.candidateCoverage(cover) is PromotionProjection.Value)
        // A promotion carrying the effect without VP's column is a content difference, not a projection.
        val horns = game.ruleset.unitPromotions.getValue("Buffalo Horns").vpTypes
        val invented = game.createUnitPromotion("[+10]% Strength <vs [Ranged] units> <when defending>").apply { vpTypes = horns }
        constants.promotionRangedDefenseLikeVp = true
        assertTrue((field.candidate(warrior, invented) as PromotionProjection.Unprojectable).reason.contains("differs from VP"))
        // Only the defending shape is that column.
        val attacking = game.createUnitPromotion("[+10]% Strength <vs [Ranged] units> <when attacking>").apply { vpTypes = horns }
        assertEquals(PromotionProjection.Value(0), field.candidate(warrior, attacking))
    }

    @Test fun `the Mounted opponent follows the VP class only with the class switch`() {
        constants.mountedUnitFlagLikeVp = true
        val scout = MapUnitCombatant(unit(ours, 0, 0, "Mounted", vpClass = "UNITCOMBAT_RECON"))
        val horseman = MapUnitCombatant(unit(ours, 0, 1, "Mounted", vpClass = "UNITCOMBAT_MOUNTED"))
        val classOnly = MapUnitCombatant(unit(ours, 1, 0, "Sword", vpClass = "UNITCOMBAT_MOUNTED"))
        val flagged = MapUnitCombatant(unit(ours, 1, -1, "Gunpowder", vpClass = "UNITCOMBAT_ARCHER", uniques = listOf("Is a mounted unit")))
        val unclassified = MapUnitCombatant(unit(ours, -1, 1, "Mounted"))
        constants.mountedClassMatchupLikeVp = false
        assertTrue(scout.matchesOpponentFilter("Mounted"))
        assertFalse(classOnly.matchesOpponentFilter("Mounted"))
        constants.mountedClassMatchupLikeVp = true
        assertFalse(scout.matchesOpponentFilter("Mounted"))
        assertTrue(horseman.matchesOpponentFilter("Mounted"))
        assertTrue(classOnly.matchesOpponentFilter("Mounted"))
        assertTrue(flagged.matchesOpponentFilter("Mounted"))
        // No verified class: Historia's unit type decides.
        assertTrue(unclassified.matchesOpponentFilter("Mounted"))
        // Other terms of a filter are untouched.
        assertTrue(horseman.matchesOpponentFilter("Land"))
    }

    @Test fun `Formation is a Mounted class bonus only with the class switch`() {
        val warrior = game.addUnit("Warrior", game.addCiv(game.ruleset.nations.getValue("America")), game.getTile(0, 0))
        val field = PromotionMatchupEffects.projectors.getValue("unitCombatClasses.unitCombatModifierPercent")
        val formation = game.ruleset.unitPromotions.getValue("Formation I")
        constants.mountedUnitFlagLikeVp = true
        constants.mountedClassMatchupLikeVp = false
        assertTrue(field.candidate(warrior, formation) is PromotionProjection.Unprojectable)
        // A flagged unit without a verified class is Mounted through the flag alone.
        game.createBaseUnit("Sword", "Is a mounted unit")
        constants.mountedClassMatchupLikeVp = true
        val amounts = (field.candidate(warrior, formation) as PromotionProjection.Value).value as List<*>
        val mounted = com.unciv.logic.automation.unit.PromotionMatchupCrosswalk.classes.indexOfFirst { it.vpType == "UNITCOMBAT_MOUNTED" }
        assertTrue((amounts[mounted] as Int) > 0)
        assertEquals(listOf(mounted), amounts.indices.filter { amounts[it] != 0 })
    }

    @Test fun `live rules apply Cover to city strikes and Formation to the VP mounted class`() {
        val defender = unit(ours, 0, 0)
        defender.promotions.addPromotion("Cover I", isFree = true)
        val city = CityCombatant(game.addCity(theirs, game.getTile(2, 0)))
        // Cover I grants 25%: 10 base strength x 1.25 = 12.5 against a bombardment.
        assertEquals(12.5f, defend(city, defender), 0.001f)

        val formation = unit(ours, -1, 0)
        formation.promotions.addPromotion("Formation I", isFree = true)
        val recon = unit(theirs, -1, 1, "Mounted", vpClass = "UNITCOMBAT_RECON")
        val mounted = unit(theirs, 0, 1, "Sword", vpClass = "UNITCOMBAT_MOUNTED")
        val fighter = MapUnitCombatant(formation)
        val againstRecon = BattleDamage.getAttackingStrength(fighter, MapUnitCombatant(recon), formation.getTile(), ignoreFlanking = true)
        val againstMounted = BattleDamage.getAttackingStrength(fighter, MapUnitCombatant(mounted), formation.getTile(), ignoreFlanking = true)
        assertEquals(10f, againstRecon, 0.001f)
        assertEquals(13.3f, againstMounted, 0.001f)
    }

    @Test fun `the Buffalo promotions carry VP's flat bonuses`() {
        val strength = { name: String -> game.ruleset.unitPromotions.getValue(name).uniques }
        assertEquals(listOf("[+10]% Strength", "[+25]% to Flank Attack bonuses"), strength("Buffalo Horns"))
        assertEquals(listOf("[+10]% Strength", "[+25] maximum hit points"), strength("Buffalo Chest"))
        assertEquals(listOf("[+1] Movement", "[+10]% Strength"), strength("Buffalo Loins"))
    }
}
