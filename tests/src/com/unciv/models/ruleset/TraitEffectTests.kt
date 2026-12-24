package com.unciv.models.ruleset

import com.unciv.logic.BackwardCompatibility
import com.unciv.logic.automation.unit.PromotionProjection
import com.unciv.logic.automation.unit.PromotionProjectionCoverage
import com.unciv.logic.automation.unit.PromotionVpIdentityProjectors
import com.unciv.logic.automation.unit.tactical.PillageRules
import com.unciv.logic.battle.Battle
import com.unciv.logic.battle.BattleDamage
import com.unciv.logic.battle.MapUnitCombatant
import com.unciv.logic.civilization.Civilization
import com.unciv.logic.civilization.managers.ResourceShortage
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.mapunit.movement.MovementCost
import com.unciv.logic.map.tile.RoadStatus
import com.unciv.logic.map.tile.Tile
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 *  The effects of the trait promotions that Historia had no engine for: Denmark's Viking (Land) and Longboat pillage (PartialHealOnPillage, AOEDamageOnPillage, CvUnit::getPillageHealAmount V:CvUnit.cpp:10376-10395, CvUnit::shouldPillage 10397-10415),
 *  England's Sun Never Sets (CapitalDefenseFalloff and CapitalDefenseLimit, CvUnit::GetCombatModifierFromCapitalDistance V:CvUnit.cpp:16247-16263), Songhai's Sewn Canoes (RiverDoubleMove, CvUnitMovement::GetCostsForMove V:CvUnitMovement.cpp:338-346),
 *  France's Par le Sang Versé (CaptureDefeatedEnemy, CapturedUnitsConscripted, V:CvUnit.cpp:6790-6840, V:CvUnitCombat.cpp:251-258, 454-461). Numbers are derived by hand.
 */
@RunWith(BaseTestRunner::class)
class TraitEffectTests {
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }

    private fun nation(name: String) = game.addCiv(game.ruleset.nations.getValue(name))
    private fun war(a: Civilization, b: Civilization) {
        a.diplomacyFunctions.makeCivilizationsMeet(b)
        a.getDiplomacyManager(b)!!.declareWar()
    }
    private fun placed(civ: Civilization, type: String, tile: Tile) = civ.units.placeUnitNearTile(tile.position, type)!!.also { assertEquals(tile, it.getTile()) }
    private fun near(civ: Civilization, type: String) = civ.units.placeUnitNearTile(game.getTile(0, 0).position, type)!!
    private fun has(unit: MapUnit, promotion: String) = promotion in unit.promotions.promotions

    // ---- Denmark: Viking (Land) and Longboat ----

    /** A Farm on (1,0) for the pillager, a pillager at 10 health, a unit of [enemy] on each of the given neighbours */
    private class Raid(val unit: MapUnit, val tile: Tile, val enemies: List<MapUnit>)

    private fun raid(civ: Civilization, enemy: Civilization, type: String = "Warrior", promotion: String? = null, adjacent: Int = 2): Raid {
        val tile = game.getTile(1, 0)
        tile.setImprovementBasic("Farm")
        val unit = placed(civ, type, tile)
        if (promotion != null) unit.promotions.addPromotion(promotion, true)
        unit.health = 10
        val neighbours = tile.neighbors.filter { it.getUnits().none() }.take(adjacent).toList()
        return Raid(unit, tile, neighbours.map { game.addUnit("Warrior", enemy, it) }.toList())
    }

    @Test fun `a Viking land unit heals 10 more and hurts the enemies next to it for 10 when it pillages`() {
        val denmark = nation("Denmark")
        val enemy = game.addCiv(isPlayer = true)
        war(denmark, enemy)
        val raid = raid(denmark, enemy)
        val far = game.addUnit("Warrior", enemy, game.getTile(-2, 0))
        assertTrue(has(raid.unit, "Viking (Land)"))
        // PILLAGE_HEAL_AMOUNT 25 and PartialHealOnPillage 10
        assertEquals(35, PillageRules.pillageHealAmount(raid.unit, raid.tile))
        assertTrue(PillageRules.pillage(raid.unit))
        assertEquals(45, raid.unit.health)
        assertEquals(listOf(90, 90), raid.enemies.map { it.health })
        assertEquals(100, far.health)
    }

    @Test fun `another civilization's unit heals 25 and hurts nobody`() {
        val america = nation("America")
        val enemy = game.addCiv(isPlayer = true)
        war(america, enemy)
        val raid = raid(america, enemy)
        assertFalse(has(raid.unit, "Viking (Land)"))
        assertTrue(PillageRules.pillage(raid.unit))
        assertEquals(35, raid.unit.health)
        assertEquals(listOf(100, 100), raid.enemies.map { it.health })
    }

    @Test fun `a longboat heals fully and hurts the enemies next to it for 15`() {
        val denmark = nation("Denmark")
        val enemy = game.addCiv(isPlayer = true)
        war(denmark, enemy)
        val raid = raid(denmark, enemy, type = "Archer", promotion = "Longboat")
        assertTrue(PillageRules.pillage(raid.unit))
        assertEquals(100, raid.unit.health)
        assertEquals(listOf(85, 85), raid.enemies.map { it.health })
    }

    @Test fun `Denmark's melee mounted recon gun and armor units get Viking and its ships and cargo the Longboat`() {
        val denmark = nation("Denmark")
        val america = nation("America")
        for (name in listOf("Warrior", "Horseman", "Scout", "Rifleman", "Tank")) {
            val unit = near(denmark, name)
            assertTrue(name, has(unit, "Viking (Land)"))
            assertTrue(name, PillageRules.hasFreePillageMove(unit))
        }
        for (name in listOf("Archer", "Catapult", "Worker")) {
            val unit = near(denmark, name)
            assertFalse(name, has(unit, "Viking (Land)"))
            assertFalse(name, PillageRules.hasFreePillageMove(unit))
        }
        assertFalse(has(near(america, "Warrior"), "Viking (Land)"))
    }

    @Test fun `a unit that cannot heal for a resource shortage still hurts the enemies next to it but heals nothing`() {
        val denmark = nation("Denmark")
        val enemy = game.addCiv(isPlayer = true)
        war(denmark, enemy)
        val raid = raid(denmark, enemy, type = "Horseman")
        assertTrue(ResourceShortage.cannotHeal(raid.unit))
        assertEquals(0, PillageRules.pillageHealAmount(raid.unit, raid.tile))
        assertTrue(PillageRules.pillage(raid.unit))
        assertEquals(10, raid.unit.health)
        assertEquals(listOf(90, 90), raid.enemies.map { it.health })
    }

    @Test fun `pillaging a road hurts and heals nobody`() {
        val denmark = nation("Denmark")
        val enemy = game.addCiv(isPlayer = true)
        war(denmark, enemy)
        val tile = game.getTile(1, 0)
        tile.roadStatus = RoadStatus.Road
        val unit = placed(denmark, "Warrior", tile)
        unit.health = 10
        val victim = game.addUnit("Warrior", enemy, tile.neighbors.first())
        assertTrue(PillageRules.pillage(unit))
        assertEquals(10, unit.health)
        assertEquals(100, victim.health)
    }

    @Test fun `with the switches off a Viking pillages for the usual heal and hurts nobody`() {
        val constants = game.ruleset.modOptions.constants
        constants.pillagePartialHealLikeVp = false
        constants.pillageAoeDamageLikeVp = false
        val denmark = nation("Denmark")
        val enemy = game.addCiv(isPlayer = true)
        war(denmark, enemy)
        val raid = raid(denmark, enemy)
        assertTrue(PillageRules.pillage(raid.unit))
        assertEquals(35, raid.unit.health)
        assertEquals(listOf(100, 100), raid.enemies.map { it.health })
    }

    @Test fun `the pillage choice of a slightly wounded Viking is the area damage, not the heal`() {
        val denmark = nation("Denmark")
        val america = nation("America")
        val enemy = game.addCiv(isPlayer = true)
        war(denmark, enemy)
        war(america, enemy)
        val viking = raid(denmark, enemy)
        viking.unit.health = 90
        // conservative: a unit pillages when its damage (10) is at least the heal (35), which is a full 25 or more: 10 < 35, so only the area damage can ask for it
        assertTrue(PillageRules.shouldPillage(viking.unit, viking.tile, conservative = true, ignoreMovement = true))
        val constants = game.ruleset.modOptions.constants
        constants.pillageAoeDamageLikeVp = false
        assertFalse(PillageRules.shouldPillage(viking.unit, viking.tile, conservative = true, ignoreMovement = true))
    }

    // ---- England: Sun Never Sets ----

    private class Duel(val game: TestGame, england: Civilization) {
        val ours = england
        val theirs = game.addCiv(isPlayer = true).also {
            ours.diplomacyFunctions.makeCivilizationsMeet(it)
            ours.getDiplomacyManager(it)!!.declareWar()
        }
        val sword = game.createBaseUnit("Sword").apply { strength = 10 }
        val archery = game.createBaseUnit("Archery").apply { strength = 5; rangedStrength = 10; range = 4 }
        fun ours(x: Int, y: Int, vararg promotions: String, type: String = sword.name): MapUnit = game.addUnit(type, ours, game.getTile(x, y)).also { unit ->
            for (promotion in promotions) unit.promotions.addPromotion(promotion, isFree = true)
        }
        fun theirs(x: Int, y: Int, type: String = sword.name): MapUnit = game.addUnit(type, theirs, game.getTile(x, y))
        fun attack(unit: MapUnit, target: MapUnit) = BattleDamage.getAttackingStrength(MapUnitCombatant(unit), MapUnitCombatant(target), unit.getTile(), ignoreFlanking = true)
        fun defence(unit: MapUnit, attacker: MapUnit) = BattleDamage.getDefendingStrength(MapUnitCombatant(attacker), MapUnitCombatant(unit), attacker.getTile(), ignoreFlanking = true)
    }

    private fun englishDuel(withCapital: Boolean = true): Duel {
        val england = nation("England")
        if (withCapital) game.addCity(england, game.getTile(0, 0))
        return Duel(game, england)
    }

    @Test fun `a melee attack gets one percent per tile between its target and the capital`() {
        val duel = englishDuel()
        val unit = duel.ours(1, 0, "Sun Never Sets")
        val target = duel.theirs(3, 0)
        // the target is 3 tiles from the capital, the attacker 1: 10 * 1.03
        assertEquals(10.3f, duel.attack(unit, target), 0.001f)
        assertEquals(10f, duel.attack(duel.ours(0, 1), target), 0.001f)
    }

    @Test fun `a defender gets the bonus for its own tile and not for where the attacker stands`() {
        val duel = englishDuel()
        val unit = duel.ours(4, 0, "Sun Never Sets")
        val attacker = duel.theirs(3, 0)
        assertEquals(10.4f, duel.defence(unit, attacker), 0.001f)
    }

    @Test fun `a ranged attack gets the bonus for the tile it shoots from`() {
        val duel = englishDuel()
        val archer = duel.ours(2, 0, "Sun Never Sets", type = duel.archery.name)
        val target = duel.theirs(4, 0)
        // 2 tiles from the capital, the target is 4
        assertEquals(10.2f, duel.attack(archer, target), 0.001f)
    }

    @Test fun `the bonus stops at the limit`() {
        val duel = englishDuel()
        val capped = game.createUnitPromotion("[+10]% Strength per tile of distance from the capital, limited to [+25]%").name
        val target = duel.theirs(3, 0)
        val unit = duel.ours(2, 0, capped)
        assertEquals(12.5f, duel.attack(unit, target), 0.001f) // min(25, 3 * 10)
        assertEquals(12f, duel.attack(duel.ours(0, 1, capped), duel.theirs(2, 2)), 0.001f) // min(25, 2 * 10)
    }

    @Test fun `a negative falloff is a penalty that stops at its negative limit`() {
        val duel = englishDuel()
        val penalty = game.createUnitPromotion("[-10]% Strength per tile of distance from the capital, limited to [-25]%").name
        assertEquals(7.5f, duel.attack(duel.ours(2, 0, penalty), duel.theirs(3, 0)), 0.001f) // max(-25, 3 * -10)
        assertEquals(8f, duel.attack(duel.ours(0, 1, penalty), duel.theirs(2, 2)), 0.001f) // max(-25, 2 * -10)
    }

    @Test fun `falloffs and limits of several promotions are added up`() {
        val duel = englishDuel()
        val other = game.createUnitPromotion("[+10]% Strength per tile of distance from the capital, limited to [+25]%").name
        val unit = duel.ours(2, 0, "Sun Never Sets", other)
        // falloff 1 + 10, limit 30 + 25: min(55, 3 * 11)
        assertEquals(13.3f, duel.attack(unit, duel.theirs(3, 0)), 0.001f)
    }

    @Test fun `the Sun Never Sets bonus stops at 30 percent`() {
        val big = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(32) }
        val england = big.addCiv(big.ruleset.nations.getValue("England"))
        big.addCity(england, big.getTile(0, 0))
        val duel = Duel(big, england)
        assertEquals(13f, duel.attack(duel.ours(31, 0, "Sun Never Sets"), duel.theirs(32, 0)), 0.001f) // min(30, 32)
        assertEquals(12.9f, duel.attack(duel.ours(28, 28, "Sun Never Sets"), duel.theirs(29, 29)), 0.001f) // min(30, 29)
    }

    @Test fun `a civilization without a capital or with the switch off gets nothing`() {
        val noCapital = englishDuel(withCapital = false)
        assertEquals(10f, noCapital.attack(noCapital.ours(2, 0, "Sun Never Sets"), noCapital.theirs(3, 0)), 0.001f)
    }

    @Test fun `the bonus is not read with the strength columns switch off`() {
        game.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp = false
        val duel = englishDuel()
        assertEquals(10f, duel.attack(duel.ours(2, 0, "Sun Never Sets"), duel.theirs(3, 0)), 0.001f)
    }

    @Test fun `England gives Sun Never Sets and one movement to its naval ranged melee submarine and carrier units only`() {
        val england = nation("England")
        val america = nation("America")
        for (tile in game.tileMap.values.toList()) game.setTileTerrain(tile.position, "Coast")
        var x = -3
        fun at() = game.getTile(x++, 0)
        for (name in listOf("Trireme", "Frigate", "Submarine", "Carrier")) {
            val ship = placed(england, name, at())
            val foreign = placed(america, name, at())
            assertTrue(name, has(ship, "Sun Never Sets"))
            assertFalse(name, has(foreign, "Sun Never Sets"))
            assertEquals(name, foreign.getMaxMovement() + 1, ship.getMaxMovement())
        }
        // the Brave New World +2 Movement for water units and embarked units is gone: a work boat is no ship of the four classes
        val boat = placed(england, "Work Boats", game.getTile(-4, 0))
        assertFalse(has(boat, "Sun Never Sets"))
        assertEquals(placed(america, "Work Boats", game.getTile(-4, -1)).getMaxMovement(), boat.getMaxMovement())
    }

    // ---- Songhai: Sewn Canoes ----

    /** Two neighbours with a river along the corner they share with a third tile: [a] to [b] is along the river. [b] is a forest, which costs 2 */
    private class River(val a: Tile, val b: Tile, val third: Tile)

    private fun river(onlyOneSide: Boolean = false): River {
        val a = game.getTile(0, 0)
        val b = game.getTile(1, 0)
        game.setTileTerrainAndFeatures(b.position, "Grassland", "Forest")
        val third = a.neighbors.first { it.aerialDistanceTo(b) == 1 }
        a.setConnectedByRiver(third, true)
        if (!onlyOneSide) b.setConnectedByRiver(third, true)
        return River(a, b, third)
    }

    private fun cost(unit: MapUnit, river: River) = MovementCost.getMovementCostBetweenAdjacentTiles(unit, river.a, river.b, considerZoneOfControl = false)

    @Test fun `a Songhai unit moves along a river for half the cost and across it as everyone`() {
        val songhai = nation("Songhai")
        val america = nation("America")
        val river = river()
        val canoe = placed(songhai, "Warrior", river.a)
        val plain = placed(america, "Warrior", game.getTile(0, -1))
        assertTrue(has(canoe, "Sewn Canoes"))
        assertEquals(2f, cost(plain, river), 0.001f)
        assertEquals(1f, cost(canoe, river), 0.001f)
        // back along the river onto the desert, which costs 1
        assertEquals(0.5f, MovementCost.getMovementCostBetweenAdjacentTiles(canoe, river.b, river.a, considerZoneOfControl = false), 0.001f)
        assertEquals(1f, MovementCost.getMovementCostBetweenAdjacentTiles(plain, river.b, river.a, considerZoneOfControl = false), 0.001f)
        // a river between the two tiles takes the whole turn, with or without Sewn Canoes
        river.a.setConnectedByRiver(river.b, true)
        assertEquals(100f, cost(canoe, river), 0.001f)
        assertEquals(100f, cost(plain, river), 0.001f)
    }

    @Test fun `a city centre is entered at the normal cost`() {
        val river = river()
        val unit = placed(nation("Songhai"), "Warrior", river.a)
        game.addCity(game.addCiv(isPlayer = true), river.b)
        assertEquals(1f, cost(unit, river), 0.001f)
    }

    @Test fun `a unit that ignores terrain cost moves along a river for half a move`() {
        val river = river()
        val unit = placed(nation("Songhai"), "Warrior", river.a)
        unit.promotions.addPromotion(game.createUnitPromotion("Ignores terrain cost").name, true)
        assertEquals(0.5f, cost(unit, river), 0.001f)
        assertEquals(1f, cost(placed(nation("America"), "Warrior", game.getTile(0, -1)).also { it.promotions.addPromotion("Ignore terrain cost", true) }, river), 0.001f)
    }

    @Test fun `a river on one side only is not along the river`() {
        val songhai = nation("Songhai")
        val river = river(onlyOneSide = true)
        assertEquals(2f, cost(placed(songhai, "Warrior", river.a), river), 0.001f)
    }

    @Test fun `two different rivers on the two tiles are not along the same river`() {
        val songhai = nation("Songhai")
        val river = river(onlyOneSide = true)
        river.b.setConnectedByRiver(game.getTile(2, 0), true) // a river of its own on the far side of the target
        assertEquals(2f, cost(placed(songhai, "Warrior", river.a), river), 0.001f)
    }

    @Test fun `half movement in the tile is not halved again`() {
        val songhai = nation("Songhai")
        val river = river()
        val half = game.createUnitPromotion("Half movement in [Forest] tiles").name
        val unit = placed(songhai, "Warrior", river.a)
        unit.promotions.addPromotion(half, true)
        assertEquals(4f, cost(unit, river), 0.001f)
        unit.promotions.removePromotion(half)
        assertEquals(1f, cost(unit, river), 0.001f)
    }

    @Test fun `with the movement promotions switch off a Sewn Canoes unit pays the normal cost`() {
        game.ruleset.modOptions.constants.terrainMovementPromotionsLikeVp = false
        val river = river()
        val unit = placed(nation("Songhai"), "Warrior", river.a)
        assertEquals(2f, cost(unit, river), 0.001f)
    }

    @Test fun `Sewn Canoes lifts the penalty of attacking over a river`() {
        val songhai = nation("Songhai")
        val duel = Duel(game, songhai)
        val target = duel.theirs(1, 0)
        val attacker = duel.ours(0, 0)
        attacker.getTile().setConnectedByRiver(target.getTile(), true)
        assertEquals(8f, duel.attack(attacker, target), 0.001f)
        attacker.promotions.addPromotion("Sewn Canoes", true)
        assertEquals(10f, duel.attack(attacker, target), 0.001f)
    }

    @Test fun `Songhai gives Sewn Canoes to land units, workers and settlers, and no more Amphibious`() {
        val songhai = nation("Songhai")
        for (name in listOf("Warrior", "Archer", "Horseman", "Catapult", "Rifleman", "Tank", "Scout", "Worker", "Settler")) {
            val unit = near(songhai, name)
            assertTrue(name, has(unit, "Sewn Canoes"))
            assertFalse(name, has(unit, "Amphibious"))
        }
        assertFalse(has(near(nation("America"), "Warrior"), "Sewn Canoes"))
    }

    // ---- France: Par le Sang Versé ----

    private class Corner(val defender: MapUnit, val attacker: MapUnit, val tile: Tile, val others: List<Tile>)

    /** The tile (4,0) at the corner of the map has the three neighbours (3,0), (4,1) and (3,-1); the defender of [enemy] on it has 1 health, the attacker is [civ]'s on (3,0) */
    private fun corner(civ: Civilization, enemy: Civilization, defenderType: String = "Warrior", attackerType: String = "Warrior"): Corner {
        val tile = game.getTile(4, 0)
        if (game.ruleset.units.getValue(defenderType).isWaterUnit) game.setTileTerrain(tile.position, "Coast")
        val neighbours = listOf(game.getTile(3, 0), game.getTile(4, 1), game.getTile(3, -1))
        assertEquals(neighbours.toSet(), tile.neighbors.toSet())
        val defender = game.addUnit(defenderType, enemy, tile).also { it.health = 1 }
        if (game.ruleset.units.getValue(attackerType).isWaterUnit) game.setTileTerrain(neighbours[0].position, "Coast")
        return Corner(defender, placed(civ, attackerType, neighbours[0]), tile, neighbours.drop(1))
    }

    private fun fight(corner: Corner): MapUnit? {
        Battle.attack(MapUnitCombatant(corner.attacker), MapUnitCombatant(corner.defender))
        assertTrue(corner.defender.isDestroyed)
        return corner.tile.militaryUnit?.takeIf { it !== corner.attacker } // the attacker advances onto the tile of a unit it does not capture
    }

    @Test fun `a French melee unit captures the defeated enemy that is surrounded and it is a conscript`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        val corner = corner(france, enemy)
        assertTrue(has(corner.attacker, "Par le Sang Versé"))
        placed(france, "Warrior", corner.others[0]) // the attacker and this one: 2 of the 3 enterable tiles, 2 * 2 >= 3
        val captured = fight(corner)
        assertNotNull(captured)
        assertEquals(france, captured!!.civ)
        assertEquals("Warrior", captured.name)
        assertTrue(has(captured, "Conscript"))
        assertTrue(captured.isNoSupply())
        assertFalse(captured.usesUnitSupply())
        assertTrue(corner.attacker.usesUnitSupply())
    }

    @Test fun `one enemy of three open tiles is not a surrounded unit`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        assertNull(fight(corner(france, enemy))) // 1 * 2 < 3
    }

    @Test fun `tiles the defender could not enter do not count as open`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        val mountain = corner(france, enemy)
        game.setTileTerrain(mountain.others[1].position, "Mountain")
        assertNotNull(fight(mountain)) // 1 enemy, 2 open tiles: 1 * 2 >= 2
    }

    @Test fun `water next to a land defender is not an open tile either`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        val shore = corner(france, enemy)
        game.setTileTerrain(shore.others[1].position, "Coast")
        assertNotNull(fight(shore))
    }

    @Test fun `civilians, units not at war with the defender and ships of another domain do not surround it`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        val civilians = corner(france, enemy)
        placed(france, "Worker", civilians.others[0])
        placed(france, "Worker", civilians.others[1])
        assertNull(fight(civilians)) // 1 soldier of 3 open tiles
    }

    @Test fun `air units next to the defender are not enemies of its domain`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        val airfield = corner(france, enemy)
        for (tile in airfield.others) {   // aircraft need a city to stand in
            game.addCity(france, tile)
            game.addUnit("Fighter", france, tile)
        }
        assertNull(fight(airfield)) // CvPlot::GetNumEnemyUnitsAdjacent (V:CvPlot.cpp:15897) counts the domain of the defender and hovering units, never aircraft
    }

    @Test fun `neighbours that are not at war with the defender do not count`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        val bystanders = corner(france, enemy)
        placed(nation("America"), "Warrior", bystanders.others[0])
        placed(nation("America"), "Warrior", bystanders.others[1])
        assertNull(fight(bystanders))
    }

    @Test fun `a ship does not capture a land unit however surrounded`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        val shore = corner(france, enemy, attackerType = "Trireme")
        shore.attacker.promotions.addPromotion(game.createUnitPromotion("May capture a surrounded defeated enemy of its domain").name, true)
        placed(france, "Warrior", shore.others[0])
        placed(france, "Warrior", shore.others[1])
        assertNull(fight(shore))
    }

    @Test fun `a unit in a city is not captured however surrounded`() {
        val france = nation("France")
        val enemy = game.addCiv(isPlayer = true)
        war(france, enemy)
        val corner = corner(france, enemy)
        placed(france, "Warrior", corner.others[0])
        placed(france, "Warrior", corner.others[1])
        game.addCity(enemy, corner.tile)
        assertNull(fight(corner))
    }

    @Test fun `a unit without Par le Sang Versé or with the switch off captures nothing`() {
        val america = nation("America")
        val enemy = game.addCiv(isPlayer = true)
        war(america, enemy)
        val plain = corner(america, enemy)
        placed(america, "Warrior", plain.others[0])
        assertNull(fight(plain))

        val other = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(4) }
        other.ruleset.modOptions.constants.captureDefeatedEnemyLikeVp = false
        val france = other.addCiv(other.ruleset.nations.getValue("France"))
        val foe = other.addCiv(isPlayer = true)
        france.diplomacyFunctions.makeCivilizationsMeet(foe)
        france.getDiplomacyManager(foe)!!.declareWar()
        val defender = other.addUnit("Warrior", foe, other.getTile(4, 0)).also { it.health = 1 }
        val attacker = france.units.placeUnitNearTile(other.getTile(3, 0).position, "Warrior")!!
        france.units.placeUnitNearTile(other.getTile(4, 1).position, "Warrior")
        Battle.attack(MapUnitCombatant(attacker), MapUnitCombatant(defender))
        assertTrue(defender.isDestroyed)
        assertNull(other.getTile(4, 0).militaryUnit?.takeIf { it !== attacker }) // the attacker advances onto the tile
    }

    @Test fun `France gives Par le Sang Versé to melee and gun units only`() {
        val france = nation("France")
        for (name in listOf("Warrior", "Rifleman")) assertTrue(name, has(near(france, name), "Par le Sang Versé"))
        for (name in listOf("Archer", "Horseman", "Scout", "Worker")) assertFalse(name, has(near(france, name), "Par le Sang Versé"))
        assertFalse(has(near(nation("America"), "Warrior"), "Par le Sang Versé"))
    }

    // ---- Saved games ----

    @Test fun `a unit that existed before the grants gets them once`() {
        val denmark = nation("Denmark")
        val england = nation("England")
        val songhai = nation("Songhai")
        val france = nation("France")
        game.setTileTerrain(game.getTile(2, 2).position, "Coast")
        val units = listOf(
            placed(denmark, "Warrior", game.getTile(0, 0)) to "Viking (Land)",
            placed(england, "Trireme", game.getTile(2, 2)) to "Sun Never Sets",
            placed(songhai, "Worker", game.getTile(1, 0)) to "Sewn Canoes",
            placed(france, "Warrior", game.getTile(0, 1)) to "Par le Sang Versé")
        for ((unit, promotion) in units) unit.promotions.removePromotion(promotion)
        game.gameInfo.unitClassPromotionGrantsMigrated = false
        with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
        for ((unit, promotion) in units) assertTrue(promotion, has(unit, promotion))
        // a unit that lost it afterwards does not get it again
        units[0].first.promotions.removePromotion("Viking (Land)")
        with(BackwardCompatibility) { game.gameInfo.migrateTraitPromotionGrants() }
        assertFalse(has(units[0].first, "Viking (Land)"))
    }

    // ---- The selector ----

    @Test fun `the new promotions leave no column unprojectable that an identified promotion without their effects projects`() {
        val report = PromotionProjectionCoverage.report(game.ruleset).associateBy { it.identity.historiaName }
        fun gaps(name: String) = report.getValue(name).fields.filter { it.result !is PromotionProjection.Value }.map { it.field }.toSet()
        val baseline = gaps("Charge I")
        assertTrue(baseline.isNotEmpty()) // the context and own-side columns have no candidate form
        for (name in listOf("Viking (Land)", "Longboat", "Sun Never Sets", "Sewn Canoes", "Par le Sang Versé", "Conscript"))
            assertEquals(name, baseline, gaps(name))
    }

    @Test fun `the units that get the new promotions project the columns Historia has no effect for`() {
        for ((civ, unit) in listOf("Denmark" to "Warrior", "Songhai" to "Warrior", "France" to "Warrior", "England" to "Trireme")) {
            if (game.ruleset.units.getValue(unit).isWaterUnit) for (tile in game.tileMap.values.toList()) game.setTileTerrain(tile.position, "Coast")
            val subject = near(nation(civ), unit)
            for ((field, projector) in PromotionVpIdentityProjectors.projectors)
                assertEquals("$civ $field", PromotionProjection.Value::class, projector.own(subject)::class)
        }
    }
}
