package com.unciv.logic.battle

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** `Strength <when fighting from rough ground>` is VP's RoughFromMod: the melee battle plot and a ranged attacker's own plot (V:CvUnit.cpp:16403-16405, 17526-17528). */
@RunWith(GdxTestRunner::class)
class VpPromotionRoughFromTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }
    private val constants = game.ruleset.modOptions.constants
    private val old = constants.promotionRoughFromLikeVp
    private val ours = game.addCiv(isPlayer = true)
    private val theirs = game.addCiv(isPlayer = true)
    private val bonus = "[+10]% Strength <when fighting from rough ground>"

    init {
        ours.diplomacyFunctions.makeCivilizationsMeet(theirs)
        ours.getDiplomacyManager(theirs)!!.declareWar()
    }

    @After fun restore() { constants.promotionRoughFromLikeVp = old }

    private fun unit(civ: Civilization, x: Int, y: Int, ranged: Boolean = false): MapUnit {
        val base = game.createBaseUnit(if (ranged) "Archery" else "Sword")
        base.strength = 10
        base.rangedStrength = if (ranged) 10 else 0
        base.range = 2
        return game.addUnit(base.name, civ, game.getTile(x, y))
    }
    private fun attack(a: MapUnit, d: MapUnit) =
        BattleDamage.getAttackingStrength(MapUnitCombatant(a), MapUnitCombatant(d), a.getTile(), ignoreFlanking = true)
    private fun defense(a: MapUnit, d: MapUnit) =
        BattleDamage.getDefendingStrength(MapUnitCombatant(a), MapUnitCombatant(d), d.getTile(), ignoreFlanking = true)
    private fun grant(unit: MapUnit) { unit.promotions.addPromotion(game.createUnitPromotion(bonus).name, isFree = true) }

    @Test fun `melee attack and defense read the battle plot`() {
        val a = unit(ours, 0, 0)
        val d = unit(theirs, 1, 0)
        d.getTile().setTerrainFeatures(listOf("Hill"))
        // Hill terrain gives the defender its own bonus; the rough-from number is measured against these.
        val hillDefense = defense(a, d)
        grant(a)
        grant(d)
        constants.promotionRoughFromLikeVp = false
        assertEquals(10f, attack(a, d), 0.001f)
        assertEquals(hillDefense, defense(a, d), 0.001f)
        constants.promotionRoughFromLikeVp = true
        // The battle plot is rough: both melee sides gain it, whichever plot the attacker stands on.
        assertEquals(11f, attack(a, d), 0.001f)
        // Percent bonuses add up: +10% of the base strength 10.
        assertEquals(hillDefense + 1f, defense(a, d), 0.001f)
        a.getTile().setTerrainFeatures(listOf("Hill"))
        d.getTile().setTerrainFeatures(emptyList())
        assertEquals(10f, attack(a, d), 0.001f)
        assertEquals(10f, defense(a, d), 0.001f)
    }

    @Test fun `a ranged attacker reads its own plot and not the target plot`() {
        val archer = unit(ours, 0, 0, true)
        val target = unit(theirs, 2, 0)
        grant(archer)
        constants.promotionRoughFromLikeVp = true
        target.getTile().setTerrainFeatures(listOf("Hill"))
        assertEquals(10f, attack(archer, target), 0.001f)
        archer.getTile().setTerrainFeatures(listOf("Forest"))
        assertEquals(11f, attack(archer, target), 0.001f)
        constants.promotionRoughFromLikeVp = false
        assertEquals(10f, attack(archer, target), 0.001f)
    }

    @Test fun `a ranged attack on a city gains rough-from from the shooter plot`() {
        val archer = unit(ours, 0, 0, true)
        val city = game.addCity(theirs, game.getTile(2, 0))
        grant(archer)
        constants.promotionRoughFromLikeVp = true
        archer.getTile().setTerrainFeatures(listOf("Forest"))
        assertEquals(11f, BattleDamage.getAttackingStrength(MapUnitCombatant(archer), CityCombatant(city), archer.getTile(), ignoreFlanking = true), 0.001f)
        archer.getTile().setTerrainFeatures(emptyList())
        assertEquals(10f, BattleDamage.getAttackingStrength(MapUnitCombatant(archer), CityCombatant(city), archer.getTile(), ignoreFlanking = true), 0.001f)
    }

    @Test fun `live Woodsman grants strength on the rough battle plot`() {
        val attacker = unit(ours, 0, 0)
        val defender = unit(theirs, 1, 0)
        attacker.promotions.addPromotion("Woodsman", isFree = true)
        defender.getTile().setTerrainFeatures(listOf("Hill"))
        // Woodsman's +10% adds one to the attacker's base strength of 10.
        assertEquals(11f, attack(attacker, defender), 0.001f)
        defender.getTile().setTerrainFeatures(emptyList())
        assertEquals(10f, attack(attacker, defender), 0.001f)
    }

    @Test fun `a melee city attack gains rough-from on the city plot`() {
        val a = unit(ours, 0, 0)
        val city = game.addCity(theirs, game.getTile(1, 0))
        city.getCenterTile().setTerrainFeatures(listOf("Hill"))
        grant(a)
        constants.promotionRoughFromLikeVp = true
        // CvUnitCombat::GenerateMeleeCombatInfo supplies the city plot as the battle plot.
        assertEquals(11f, BattleDamage.getAttackingStrength(MapUnitCombatant(a), CityCombatant(city), a.getTile(), ignoreFlanking = true), 0.001f)
        city.getCenterTile().setTerrainFeatures(emptyList())
        assertEquals(10f, BattleDamage.getAttackingStrength(MapUnitCombatant(a), CityCombatant(city), a.getTile(), ignoreFlanking = true), 0.001f)
    }
}
