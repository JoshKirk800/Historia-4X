package com.unciv.logic.automation.unit

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionUnitScalarProjectionTests {
    private class Setup(vararg civUniques: String) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(6) }
        val civ: Civilization = game.addCiv(*civUniques)
        private var next = 0
        private val cityTiles = listOf(game.getTile(0, -2), game.getTile(3, -2), game.getTile(-3, -2))
        private var nextAir = 0
        init { for (tile in cityTiles) game.addCity(civ, tile) }

        fun unit(type: String, strength: Int, ranged: Int = 0, range: Int? = null, vararg uniques: String): MapUnit {
            val base = game.createBaseUnit(type, *uniques).apply {
                movement = 2
                this.strength = strength
                rangedStrength = ranged
                if (range != null) this.range = range
            }
            val tile = when {
                type == "Bomber" || type == "Fighter" -> cityTiles[nextAir++ % cityTiles.size]
                type.endsWith("Water") -> game.getTile(next++ - 3, 1).apply { baseTerrain = "Ocean"; setTerrainTransients() }
                else -> game.getTile(next++ - 3, 0)
            }
            return game.addUnit(base.name, civ, tile)
        }

        fun hold(unit: MapUnit, vararg uniques: String) {
            unit.promotions.addPromotion(game.createUnitPromotion(*uniques).name, isFree = true)
        }
    }

    private fun field(unit: MapUnit, name: String) = PromotionContextProjector.project(unit).getValue(name)
    private fun value(unit: MapUnit, name: String): Any? = (field(unit, name) as PromotionProjection.Value<*>).value

    @Test
    fun `range is the entry range plus held promotions, not Historia's range`() {
        val s = Setup("[+1] Range")
        val bow = s.unit("Archery", strength = 4, ranged = 6, range = 3)
        s.hold(bow, "[+1] Range")
        // Historia's getRange adds the civilization's Range; VP's extra range comes only from promotions.
        assertEquals(5, bow.getRange())
        assertEquals(4, value(bow, "range"))
        assertEquals(true, value(bow, "canAttackRanged"))

        val spear = s.unit("Sword", strength = 6)
        assertEquals(1, spear.getRange())
        assertEquals(0, value(spear, "range"))
        s.hold(spear, "[+1] Range")
        assertEquals(1, value(spear, "range"))
        assertEquals(false, value(spear, "canAttackRanged"))

        // The two nuclear missiles are the only VP units with a Range and no ranged strength.
        val missile = s.unit("Bomber", strength = 0, ranged = 0, range = 24)
        assertEquals(24, value(missile, "range"))
        assertEquals(false, value(missile, "canAttackRanged"))
    }

    @Test
    fun `a ranged unit that loses all of its range cannot attack ranged`() {
        val s = Setup()
        val shortBow = s.unit("Archery", strength = 4, ranged = 6, range = 3)
        s.hold(shortBow, "[-2] Range")
        assertEquals(1, value(shortBow, "range"))
        assertEquals(true, value(shortBow, "canAttackRanged"))
        s.hold(shortBow, "[-1] Range")
        assertEquals(0, value(shortBow, "range"))
        assertEquals(false, value(shortBow, "canAttackRanged"))
    }

    @Test
    fun `a conditional range has no VP form but a unit without ranged strength still cannot attack ranged`() {
        val s = Setup()
        val bow = s.unit("Archery", strength = 4, ranged = 6, range = 3)
        val spear = s.unit("Sword", strength = 6)
        for (unit in listOf(bow, spear)) s.hold(unit, "[+1] Range <when attacking>")
        assertTrue(field(bow, "range") is PromotionProjection.Unprojectable)
        assertTrue(field(bow, "canAttackRanged") is PromotionProjection.Unprojectable)
        assertTrue(field(spear, "range") is PromotionProjection.Unprojectable)
        assertEquals(false, value(spear, "canAttackRanged"))
    }

    @Test
    fun `attacks start at one for a unit with a strength and add the held promotions only`() {
        val s = Setup("[+5] additional attacks per turn")
        val warrior = s.unit("Sword", strength = 6)
        assertEquals(1, value(warrior, "numAttacks"))
        s.hold(warrior, "[+1] additional attacks per turn")
        assertEquals(2, value(warrior, "numAttacks"))
        // Historia's maxAttacksPerTurn counts the civilization too.
        assertEquals(7, warrior.maxAttacksPerTurn())

        val worker = s.unit("Civilian", strength = 0)
        assertEquals(0, value(worker, "numAttacks"))
        s.hold(worker, "[+1] additional attacks per turn")
        assertEquals(1, value(worker, "numAttacks"))

        val archer = s.unit("Archery", strength = 0, ranged = 6)
        assertEquals(1, value(archer, "numAttacks"))
        s.hold(warrior, "[+1] additional attacks per turn <when attacking>")
        assertTrue(field(warrior, "numAttacks") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `air units take their ranged strength so an air unit without it is not decided`() {
        val s = Setup()
        val fighter = s.unit("Bomber", strength = 45, ranged = 45, range = 8)
        assertEquals(1, value(fighter, "numAttacks"))
        assertTrue(field(fighter, "baseCombatStrength") is PromotionProjection.Unprojectable)
        val unclear = s.unit("Bomber", strength = 20, ranged = 0, range = 8)
        assertTrue(field(unclear, "numAttacks") is PromotionProjection.Unprojectable)
        fighter.baseUnit.vpBaseCombat = 0
        unclear.baseUnit.vpBaseCombat = 0
        assertEquals(0, value(fighter, "baseCombatStrength"))
        assertEquals(0, value(unclear, "numAttacks"))
        fun combatRecord(unit: MapUnit) = PromotionContextProjector.ownerRecords(unit)[unit.civ.units.getCivUnits().toList().indexOf(unit)].isCombatUnit
        assertEquals(PromotionProjection.Value(false), combatRecord(fighter))
        unclear.baseUnit.vpBaseCombat = 7
        assertEquals(7, value(unclear, "baseCombatStrength"))
        assertEquals(1, value(unclear, "numAttacks"))
        assertEquals(PromotionProjection.Value(true), combatRecord(unclear))
        val none = s.unit("Bomber", strength = 0, ranged = 0, range = 8)
        assertEquals(0, value(none, "numAttacks"))
        none.baseUnit.vpBaseCombat = 7
        assertEquals(1, value(none, "numAttacks"))

        val warrior = s.unit("Sword", strength = 6)
        s.hold(warrior, "[+10]% Strength")
        assertEquals(6, value(warrior, "baseCombatStrength"))
        assertEquals(0, value(s.unit("Civilian", strength = 0), "baseCombatStrength"))
        assertEquals(9, value(s.unit("Melee Water", strength = 9), "baseCombatStrength"))
    }

    @Test
    fun `interceptions start at one and add the held promotions`() {
        val s = Setup("[+4] extra interceptions may be made per turn")
        val unit = s.unit("Bomber", strength = 45, ranged = 45, range = 8)
        assertEquals(1, value(unit, "ownNumInterceptions"))
        s.hold(unit, "[2] extra interceptions may be made per turn")
        assertEquals(3, value(unit, "ownNumInterceptions"))
        s.hold(unit, "[1] extra interceptions may be made per turn <when attacking>")
        assertTrue(field(unit, "ownNumInterceptions") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `promotion flags are held flags and a conditional flag is not decided`() {
        val s = Setup("No defensive terrain bonus")
        val unit = s.unit("Sword", strength = 6)
        assertEquals(false, value(unit, "canMoveAfterAttacking"))
        assertEquals(false, value(unit, "ignoreTerrainCost"))
        s.hold(unit, "Can move after attacking")
        assertEquals(true, value(unit, "canMoveAfterAttacking"))
        assertEquals(false, value(unit, "ignoreTerrainCost"))
        val walker = s.unit("Sword", strength = 6)
        s.hold(walker, "Ignores terrain cost")
        assertEquals(false, value(walker, "canMoveAfterAttacking"))
        assertEquals(true, value(walker, "ignoreTerrainCost"))
        val other = s.unit("Sword", strength = 6)
        s.hold(other, "Can move after attacking <when attacking>", "Ignores terrain cost <when attacking>")
        assertTrue(field(other, "canMoveAfterAttacking") is PromotionProjection.Unprojectable)
        assertTrue(field(other, "ignoreTerrainCost") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `only a land combat unit without the held no defensive bonus can ever fortify`() {
        val s = Setup("No defensive terrain bonus")
        val warrior = s.unit("Sword", strength = 6)
        // Historia's canFortify counts the civilization's unique; VP's flag comes from promotions only.
        assertEquals(false, warrior.canFortify())
        assertEquals(true, value(warrior, "everFortifiable"))
        s.hold(warrior, "No defensive terrain bonus")
        assertEquals(false, value(warrior, "everFortifiable"))
        assertEquals(false, value(s.unit("Civilian", strength = 0), "everFortifiable"))
        assertEquals(false, value(s.unit("Melee Water", strength = 9), "everFortifiable"))
        assertEquals(false, value(s.unit("Bomber", strength = 45, ranged = 45, range = 8), "everFortifiable"))
        val other = s.unit("Sword", strength = 6)
        s.hold(other, "No defensive terrain bonus <when attacking>")
        assertTrue(field(other, "everFortifiable") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `an air sweep needs the flag, range, ranged strength, movement and an attack left`() {
        val s = Setup()
        val fighter = s.unit("Bomber", strength = 45, ranged = 45, range = 3)
        assertEquals(false, value(fighter, "canAirSweep"))
        s.hold(fighter, "Can perform Air Sweep")
        assertEquals(true, value(fighter, "canAirSweep"))
        fighter.attacksThisTurn = 1
        assertEquals(false, value(fighter, "canAirSweep"))
        s.hold(fighter, "[+1] additional attacks per turn")
        assertEquals(true, value(fighter, "canAirSweep"))
        fighter.currentMovement = 0f
        assertEquals(false, value(fighter, "canAirSweep"))
        fighter.currentMovement = 1f
        s.hold(fighter, "[-3] Range")
        assertEquals(false, value(fighter, "canAirSweep"))

        // The BNW Fighter unit type carries the unique itself, which counts as held.
        assertEquals(true, value(s.unit("Fighter", strength = 45, ranged = 45, range = 3), "canAirSweep"))
        val archer = s.unit("Archery", strength = 4, ranged = 6, range = 3)
        s.hold(archer, "Can perform Air Sweep")
        assertEquals(true, value(archer, "canAirSweep"))
        archer.currentTile.baseTerrain = "Ocean"
        archer.currentTile.setTerrainTransients()
        assertTrue(archer.isEmbarked())
        assertEquals(false, value(archer, "canAirSweep"))
        val noRanged = s.unit("Bomber", strength = 45, ranged = 0, range = 3)
        s.hold(noRanged, "Can perform Air Sweep")
        assertEquals(false, value(noRanged, "canAirSweep"))
        val conditional = s.unit("Bomber", strength = 45, ranged = 45, range = 3)
        s.hold(conditional, "Can perform Air Sweep <when attacking>")
        assertTrue(field(conditional, "canAirSweep") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `the mounted flag is read only with the switch and is not decided when conditional`() {
        val s = Setup()
        val constants = s.game.ruleset.modOptions.constants
        val unit = s.unit("Mounted", strength = 12, uniques = arrayOf("Is a mounted unit"))
        val plain = s.unit("Mounted", strength = 12)
        val conditional = s.unit("Mounted", strength = 12, uniques = arrayOf("Is a mounted unit <when attacking>"))
        val previous = constants.mountedUnitFlagLikeVp
        try {
            constants.mountedUnitFlagLikeVp = false
            assertEquals(false, value(unit, "mounted"))
            constants.mountedUnitFlagLikeVp = true
            assertEquals(true, value(unit, "mounted"))
            assertEquals(false, value(plain, "mounted"))
            assertTrue(field(conditional, "mounted") is PromotionProjection.Unprojectable)
        } finally {
            constants.mountedUnitFlagLikeVp = previous
        }
    }

    @Test
    fun `allies are the alive City-States allied with a major civilization`() {
        val s = Setup()
        val game = s.game
        val states = List(5) { game.addCiv(cityStateType = "Cultured") }
        val rival = game.addCiv()
        for ((index, state) in states.withIndex()) if (index != 3) game.addCity(state, game.getTile(index, 2))
        states[4].allyCiv = states[0] // City-States do not count their own allies
        states[0].allyCiv = s.civ
        states[1].allyCiv = s.civ
        states[2].allyCiv = rival
        states[3].allyCiv = s.civ // dead: no city and no unit
        assertEquals(false, states[3].isAlive())
        val unit = s.unit("Sword", strength = 6)
        assertEquals(2, value(unit, "allies"))
        assertEquals(5, value(unit, "allianceCap"))
        val stateUnit = game.addUnit("Warrior", states[0], game.getTile(0, 3))
        assertEquals(0, value(stateUnit, "allies"))
    }

    @Test
    fun `level, base moves, vision and air patrol are live`() {
        val s = Setup()
        val warrior = s.unit("Sword", strength = 6)
        assertEquals(PromotionProjection.Value(1), field(warrior, "level"))
        assertEquals(PromotionProjection.Value(warrior.getMaxMovementWhenEmbarked(false, true)), field(warrior, "baseMoves"))
        assertEquals(PromotionProjection.Value(warrior.getVisibilityRange()), field(warrior, "visibilityRange"))
        assertEquals(false, value(warrior, "canAirPatrol"))
        // CvUnit::canAirPatrol: an air unit with a non-zero stored intercept chance, which is the sum of its promotions' unique
        assertEquals(PromotionProjection.Value(false), field(s.unit("Bomber", strength = 45, ranged = 45, range = 8), "canAirPatrol"))
        val fighter = s.unit("Fighter", strength = 45, ranged = 45, range = 8, "[50]% chance to intercept air attacks")
        assertEquals(PromotionProjection.Value(true), field(fighter, "canAirPatrol"))
        s.hold(fighter, "[-50]% chance to intercept air attacks")
        assertEquals(PromotionProjection.Value(false), field(fighter, "canAirPatrol"))
        val conditional = s.unit("Fighter", strength = 45, ranged = 45, range = 8, "[50]% chance to intercept air attacks <when defending>")
        assertTrue(field(conditional, "canAirPatrol") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `defense modifier is the held sum of defending strength`() {
        val s = Setup("[+40]% Strength <when defending>")
        val unit = s.unit("Sword", strength = 6, uniques = arrayOf("[+2]% Strength <when defending>"))
        val defense = PromotionProjectionCoverage.projectors.getValue("ownDefenseModifier")
        assertEquals(2, (defense.own(unit) as PromotionProjection.Value<*>).value)
        s.hold(unit, "[+5]% Strength <when defending>", "[+7]% Strength <when attacking>")
        assertEquals(7, (defense.own(unit) as PromotionProjection.Value<*>).value)
        s.hold(unit, "[+9]% Strength <when defending> <vs units above half health>")
        assertTrue(defense.own(unit) is PromotionProjection.Unprojectable)
    }
}
