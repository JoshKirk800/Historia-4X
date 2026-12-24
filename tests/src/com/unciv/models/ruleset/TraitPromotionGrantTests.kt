package com.unciv.models.ruleset

import com.unciv.logic.BackwardCompatibility
import com.unciv.logic.battle.Battle
import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 *  The promotions a trait gives its civilization's units by VP combat class (Trait_FreePromotionUnitCombats, V:CvUnit.cpp:817-832, CvUnit::init;
 *  Trait_FreePromotions, V:CvUnit.cpp:901-914): Japan's Eight Virtues of Bushido, Sweden's Gå-På and Mobility, Shoshone's Native Tongue.
 *  A unit of the VP class is meant to have the promotion, any other unit of the civilization and every unit of another civilization is not.
 */
@RunWith(BaseTestRunner::class)
class TraitPromotionGrantTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }
    private val bushido = "Eight Virtues of Bushido"
    private val virtues = setOf("Righteousness", "Courage", "Benevolence", "Respect", "Sincerity", "Honor", "Loyalty", "Self Control")

    private fun nation(name: String) = game.addCiv(game.ruleset.nations.getValue(name))
    private fun placed(civ: Civilization, name: String) = civ.units.placeUnitNearTile(game.getTile(0, 0).position, name)!!
    private fun granted(civ: Civilization, name: String, promotion: String) =
        placed(civ, name).let { promotion in it.promotions.promotions }

    @Test fun `Japan gives Bushido to melee gun mounted and armor units and to no other`() {
        val japan = nation("Japan")
        for (name in listOf("Warrior", "Rifleman", "Horseman", "Tank")) assertTrue(name, granted(japan, name, bushido))
        for (name in listOf("Archer", "Musketman", "Catapult", "Scout", "Worker", "Helicopter Gunship"))
            assertFalse(name, granted(japan, name, bushido))
        assertFalse(granted(nation("America"), "Warrior", bushido))
    }

    @Test fun `Sweden gives Ga-Pa to six classes and Mobility to siege only`() {
        val sweden = nation("Sweden")
        for (name in listOf("Warrior", "Scout", "Horseman", "Rifleman", "Tank")) {
            assertTrue(name, granted(sweden, name, "Gå-På"))
            assertFalse(name, granted(sweden, name, "Mobility"))
        }
        // the Helicopter Gunship is an archer class unit in VP too, UNITCOMBAT_HELICOPTER has no unit
        for (name in listOf("Archer", "Musketman", "Helicopter Gunship", "Worker")) {
            assertFalse(name, granted(sweden, name, "Gå-På"))
            assertFalse(name, granted(sweden, name, "Mobility"))
        }
        val catapult = placed(sweden, "Catapult")
        assertTrue("Mobility" in catapult.promotions.promotions)
        assertFalse("Gå-På" in catapult.promotions.promotions)
        val foreign = placed(nation("America"), "Catapult")
        // the +1 Movement of Mobility on a siege unit that no promotion tree gives it
        assertEquals(foreign.getMaxMovement() + 1, catapult.getMaxMovement())
        assertFalse(granted(nation("America"), "Warrior", "Gå-På"))
    }

    @Test fun `Shoshone gives Native Tongue to recon units only`() {
        val shoshone = nation("Shoshone")
        assertTrue(granted(shoshone, "Scout", "Native Tongue"))
        for (name in listOf("Warrior", "Archer", "Horseman", "Catapult", "Worker")) assertFalse(name, granted(shoshone, name, "Native Tongue"))
        assertFalse(granted(nation("America"), "Scout", "Native Tongue"))
    }

    @Test fun `a unit that existed before the grant gets it once and keeps what it has`() {
        val japan = nation("Japan")
        val sweden = nation("Sweden")
        val shoshone = nation("Shoshone")
        val america = nation("America")
        val warrior = placed(japan, "Warrior")
        val swedish = placed(sweden, "Warrior")
        val catapult = placed(sweden, "Catapult")
        val scout = placed(shoshone, "Scout")
        val foreign = placed(america, "Warrior")
        val worker = placed(japan, "Worker")
        for ((unit, promotion) in listOf(warrior to bushido, swedish to "Gå-På", catapult to "Mobility", scout to "Native Tongue")) unit.promotions.removePromotion(promotion)
        swedish.promotions.addPromotion("Courage", isFree = true)
        game.gameInfo.unitClassPromotionGrantsMigrated = false
        with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
        assertTrue(bushido in warrior.promotions.promotions)
        assertEquals(setOf("Gå-På", "Courage"), swedish.promotions.promotions)
        assertTrue("Mobility" in catapult.promotions.promotions)
        assertTrue("Native Tongue" in scout.promotions.promotions)
        // America has a grant of its own (Sentry), and none of Japan, Sweden or the Shoshone leaks to it
        assertEquals(setOf("Sentry"), foreign.promotions.promotions)
        assertTrue(worker.promotions.promotions.isEmpty())
        warrior.promotions.removePromotion(bushido)
        with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
        assertFalse(bushido in warrior.promotions.promotions)
    }

    @Test fun `units made before the grants by unit filter get them once when the save is migrated`() {
        val mongolia = nation("Mongolia")
        val england = nation("England")
        val other = nation("America")
        // addUnit makes a unit without the free promotions of its civilization, as a save of before the grants holds it
        fun old(name: String, civ: Civilization, x: Int) = game.addUnit(name, civ, game.getTile(x, 0))
        val cavalry = old("Cavalry", mongolia, -3)
        val cossack = old("Cossack", mongolia, -2)
        val knight = old("Knight", mongolia, -1)
        val archaeologist = old("Archaeologist", england, 0)
        val settler = old("Settler", england, 1)
        val foreignCavalry = old("Cavalry", other, 2)
        val keshik = old("Keshik", mongolia, 3)
        assertTrue(cavalry.promotions.promotions.isEmpty())
        game.gameInfo.unitClassPromotionGrantsMigrated = false
        with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
        for (unit in listOf(cavalry, cossack, keshik)) assertTrue(unit.name, "Logistics" in unit.promotions.promotions && "Great Generals I" in unit.promotions.promotions)
        assertFalse("Logistics" in knight.promotions.promotions)
        assertEquals(setOf("Can Enter Rival Territory"), archaeologist.promotions.promotions)
        assertTrue(archaeologist.hasUnique(UniqueType.CanEnterForeignTiles))
        assertTrue(settler.promotions.promotions.isEmpty())
        // America's only grant is Sentry, by combat class
        assertEquals(setOf("Sentry"), foreignCavalry.promotions.promotions)
        // once: a promotion taken away afterwards is not given back
        cavalry.promotions.removePromotion("Logistics")
        with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
        assertFalse("Logistics" in cavalry.promotions.promotions)
    }

    @Test fun `Bushido is replaced by one virtue at the first combat and the virtue stays`() {
        val japan = nation("Japan")
        val enemy = game.addCiv()
        japan.diplomacyFunctions.makeCivilizationsMeet(enemy)
        japan.getDiplomacyManager(enemy)!!.declareWar()
        val unit = placed(japan, "Warrior")
        assertTrue(bushido in unit.promotions.promotions)
        Battle.attack(MapUnitCombatant(unit), MapUnitCombatant(game.addUnit("Warrior", enemy, game.getTile(1, 0))))
        assertFalse(bushido in unit.promotions.promotions)
        val virtue = unit.promotions.promotions.single()
        assertTrue(virtue, virtue in virtues)
        Battle.attack(MapUnitCombatant(unit), MapUnitCombatant(game.addUnit("Warrior", enemy, game.getTile(0, 1))))
        assertEquals(setOf(virtue), unit.promotions.promotions)
    }

    private class Duel(val game: TestGame) {
        val ours = game.addCiv(isPlayer = true)
        val theirs = game.addCiv(isPlayer = true).also {
            ours.diplomacyFunctions.makeCivilizationsMeet(it)
            ours.getDiplomacyManager(it)!!.declareWar()
        }
        val swordType = game.createBaseUnit("Sword").apply { strength = 10 }
        fun ourUnit(x: Int = 0, y: Int = 0, vararg promotions: String): MapUnit = game.addUnit(swordType.name, ours, game.getTile(x, y)).also { unit ->
            for (promotion in promotions) unit.promotions.addPromotion(promotion, isFree = true)
        }
        fun target(x: Int = 1, y: Int = 0, health: Int = 100): MapUnit = game.addUnit(swordType.name, theirs, game.getTile(x, y)).also { it.health = health }
        fun attack(unit: MapUnit, target: MapUnit) = BattleDamage.getAttackingStrength(
            MapUnitCombatant(unit), MapUnitCombatant(target), unit.getTile(), ignoreFlanking = true)
        fun defence(unit: MapUnit, attacker: MapUnit) = BattleDamage.getDefendingStrength(
            MapUnitCombatant(attacker), MapUnitCombatant(unit), attacker.getTile(), ignoreFlanking = true)
    }

    @Test fun `Ga-Pa adds 20 percent when attacking and nothing when defending`() {
        val duel = Duel(game)
        val unit = duel.ourUnit(promotions = arrayOf("Gå-På"))
        val enemy = duel.target()
        assertEquals(12f, duel.attack(unit, enemy), 0.001f)
        assertEquals(10f, duel.defence(unit, enemy), 0.001f)
    }

    @Test fun `Courage attacks and Self Control defends with 15 percent`() {
        val duel = Duel(game)
        val courage = duel.ourUnit(promotions = arrayOf("Courage"))
        val control = duel.ourUnit(0, 1, "Self Control")
        val enemy = duel.target(1, 0)
        assertEquals(11.5f, duel.attack(courage, enemy), 0.001f)
        assertEquals(10f, duel.defence(courage, enemy), 0.001f)
        assertEquals(10f, duel.attack(control, enemy), 0.001f)
        assertEquals(11.5f, duel.defence(control, enemy), 0.001f)
    }

    @Test fun `Respect and Righteousness attack a healthy or a wounded target at 20 percent more`() {
        val duel = Duel(game)
        val respect = duel.ourUnit(promotions = arrayOf("Respect"))
        val righteous = duel.ourUnit(0, 1, "Righteousness")
        val healthy = duel.target(1, 0, 100)
        val half = duel.target(1, 1, 50)
        val almost = duel.target(2, 1, 51)
        assertEquals(12f, duel.attack(respect, healthy), 0.001f)
        assertEquals(10f, duel.attack(righteous, healthy), 0.001f)
        // half of the health or less is not above half
        assertEquals(10f, duel.attack(respect, half), 0.001f)
        assertEquals(12f, duel.attack(righteous, half), 0.001f)
        assertEquals(12f, duel.attack(respect, almost), 0.001f)
    }

    @Test fun `Honor counts in foreign land and Loyalty at home`() {
        val duel = Duel(game)
        duel.ours.diplomacyFunctions.makeCivilizationsMeet(duel.theirs)
        game.addCity(duel.ours, game.getTile(0, 0))
        val home = duel.ourUnit(0, 0, "Honor", "Loyalty")
        val away = duel.ourUnit(3, 0, "Honor", "Loyalty")
        assertTrue(home.getTile().isFriendlyTerritory(duel.ours))
        assertFalse(away.getTile().isFriendlyTerritory(duel.ours))
        // the strength does not depend on where the target stands, which is outside the borders of the city
        assertEquals(11.5f, duel.attack(home, duel.target(0, 3)), 0.001f)  // Loyalty only
        assertEquals(11.5f, duel.attack(away, duel.target(3, -1)), 0.001f) // Honor only
    }

    @Test fun `a virtue is stronger the more wounded its unit is`() {
        // lost health 30 -> 30 * 33 / 100 = 9: a plain unit loses 9%, a virtue unit gains them (BattleConstants.WOUNDED_DAMAGE_MULTIPLIER, VP CvUnit::GetDamageCombatModifier)
        val duel = Duel(game)
        val plain = duel.ourUnit().also { it.health = 70 }
        val sincerity = duel.ourUnit(0, 1, "Sincerity").also { it.health = 70 }
        val courage = duel.ourUnit(0, 2, "Courage").also { it.health = 70 }
        val enemy = duel.target(1, 0)
        assertEquals(9.1f, duel.attack(plain, enemy), 0.001f)
        assertEquals(10.9f, duel.attack(sincerity, enemy), 0.001f)
        assertEquals(12.4f, duel.attack(courage, enemy), 0.001f)
    }

    @Test fun `Benevolence heals the units next to it five more HP`() {
        val duel = Duel(game)
        val wounded = duel.ourUnit(0, 0).also { it.health = 50 }
        val before = wounded.getHealAmountForCurrentTile()
        duel.ourUnit(1, 0, "Benevolence")
        assertEquals(before + 5, wounded.getHealAmountForCurrentTile())
        val far = duel.ourUnit(3, 0).also { it.health = 50 }
        assertEquals(before, far.getHealAmountForCurrentTile())
    }

    @Test fun `a virtue heals 10 after a kill and Sincerity earns half as much experience again`() {
        fun fight(promotion: String?): MapUnit {
            val duel = Duel(TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) })
            val unit = duel.ourUnit(promotions = if (promotion == null) emptyArray() else arrayOf(promotion)).also { it.health = 50 }
            val enemy = duel.target(1, 0, health = 1)
            Battle.attack(MapUnitCombatant(unit), MapUnitCombatant(enemy))
            assertTrue(enemy.isDestroyed)
            return unit
        }
        val plain = fight(null)
        val sincere = fight("Sincerity")
        // a unit that kills its enemy of 1 HP takes no damage
        assertEquals(50, plain.health)
        assertEquals(plain.health + 10, sincere.health)
        assertTrue("${sincere.promotions.XP} against ${plain.promotions.XP}", sincere.promotions.XP > plain.promotions.XP)
    }

    private fun upgradedWarrior(civ: Civilization, prepare: (MapUnit) -> Unit): MapUnit {
        for (tech in game.ruleset.technologies.keys) civ.tech.addTechnology(tech)
        val warrior = placed(civ, "Warrior")
        prepare(warrior)
        warrior.upgrade.performUpgrade(warrior.upgrade.getUpgrades().single { it.upgradedUnit.name == "Swordsman" }, isFree = true)
        return civ.units.getUnitById(warrior.id)!!
    }

    @Test fun `an upgrade does not give a unit whose Bushido became a virtue a new Bushido`() {
        // CvUnit::convert (V:CvUnit.cpp:1937-1993) keeps what the old unit has and gives what the destination type lists for free; the trait grant of CvUnit::init is not one of them
        val upgraded = upgradedWarrior(nation("Japan")) { it.promotions.removePromotion(bushido); it.promotions.addPromotion("Courage", isFree = true) }
        assertEquals(setOf("Courage"), upgraded.promotions.promotions)
    }

    @Test fun `an upgrade keeps a Bushido that has not been used and takes no trait promotion the old unit lacks`() {
        assertEquals(setOf(bushido), upgradedWarrior(nation("Japan")) { }.promotions.promotions)
        val sweden = nation("Sweden")
        assertEquals(emptySet<String>(), upgradedWarrior(sweden) { it.promotions.removePromotion("Gå-På") }.promotions.promotions)
    }

    @Test fun `an upgrade gives a trait promotion that its destination lists for free`() {
        val swordsman = game.ruleset.units.getValue("Swordsman")
        swordsman.promotions.add(bushido)
        try {
            val upgraded = upgradedWarrior(nation("Japan")) { it.promotions.removePromotion(bushido); it.promotions.addPromotion("Courage", isFree = true) }
            assertEquals(setOf("Courage", bushido), upgraded.promotions.promotions)
        } finally { swordsman.promotions.remove(bushido) }
    }
}
