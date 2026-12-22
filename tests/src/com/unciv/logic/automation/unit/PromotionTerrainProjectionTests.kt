package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionTerrainProjectionTests {
    private fun scene(): Pair<TestGame, MapUnit> {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        return game to game.addUnit("Warrior", civ, game.getTile(0, 0))
    }

    private fun record(unit: MapUnit, promotion: Promotion, vpType: String) =
        PromotionTerrainEffects.records(unit, promotion).single { it.terrain.vpType == vpType }

    private fun value(record: PromotionTerrainRecord, field: String) =
        (record.fields.getValue("terrains.$field") as PromotionProjection.Value<*>).value

    @Test
    fun `live ski and altitude effects project symmetric VP modifier rows`() {
        val (game, unit) = scene()
        val ski = game.ruleset.unitPromotions.getValue("[Norwegian Ski Infantry] ability")
        val altitude = game.ruleset.unitPromotions.getValue("Altitude Training")
        val records = PromotionTerrainEffects.records(unit, ski)
        val projected = PromotionProjectionCoverage.project(unit, ski).getValue("terrains.modifierAttack") as PromotionProjection.Value<*>
        assertEquals(25, (projected.value as List<*>)[8])
        assertEquals(PromotionTerrainCrosswalk.slots.map { it.vpType }, records.map { it.terrain.vpType })
        for (terrain in listOf("TERRAIN_SNOW", "TERRAIN_TUNDRA", "TERRAIN_HILL")) {
            val r = records.single { it.terrain.vpType == terrain }
            assertEquals(0, value(r, "attack"))
            assertEquals(0, value(r, "defense"))
            assertEquals(25, value(r, "modifierAttack"))
            assertEquals(25, value(r, "modifierDefense"))
            assertEquals(true, value(r, "doubleMove"))
            assertTrue(r.fields.getValue("terrains.ignoreFrom") is PromotionProjection.Unprojectable)
        }
        assertEquals(0, value(record(unit, ski, "TERRAIN_GRASS"), "modifierAttack"))
        assertEquals(1, value(record(unit, ski, "TERRAIN_GRASS"), "movementCost"))
        assertTrue(record(unit, ski, "TERRAIN_HILL").fields.getValue("terrains.movementCost")
            is PromotionProjection.Unprojectable)
        assertEquals(10, value(record(unit, altitude, "TERRAIN_HILL"), "modifierAttack"))
        assertEquals(10, value(record(unit, altitude, "TERRAIN_HILL"), "modifierDefense"))
        val archer = game.addUnit("Archer", unit.civ, game.getTile(1, 0))
        assertEquals(25, value(record(archer, ski, "TERRAIN_HILL"), "modifierAttack"))

        val hill = record(unit, ski, "TERRAIN_HILL")
        val entry = PromotionValueVpTerrainEntry(modifierAttack = value(hill, "modifierAttack") as Int,
            modifierDefense = value(hill, "modifierDefense") as Int)
        val input = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4)
        // VP candidate attack: 25*(2+3+4)*0.2=45; defense: 25*(2*2+3)*0.2=35.
        assertEquals(80.0, PromotionValueVp.partialValue(input.copy(terrains = listOf(entry))) -
            PromotionValueVp.partialValue(input), 1e-9)
    }

    @Test
    fun `terrain modifier totals preserve signed live effects`() {
        val (game, unit) = scene()
        val promotion = game.createUnitPromotion("[+10]% Strength <when fighting in [Hill] tiles>",
            "[-7]% Strength <when fighting in [Hill] tiles>", "[+20]% Strength <when fighting in [Forest] tiles>")
        val hill = record(unit, promotion, "TERRAIN_HILL")
        assertEquals(3, value(hill, "modifierAttack"))
        assertEquals(3, value(hill, "modifierDefense"))
        assertEquals(0, value(hill, "ownAttack"))
    }

    @Test
    fun `movement flags follow switches and held promotion provenance`() {
        val (game, unit) = scene()
        val constants = game.ruleset.modOptions.constants
        val oldMovement = constants.terrainMovementPromotionsLikeVp
        val oldHealing = constants.flatHealingLikeVp
        try {
            val held = game.createUnitPromotion("Double movement in [Hill]", "Ignores terrain cost in [Hill] tiles",
                "Half movement in [Hill] tiles", "[1] extra movement cost in [Hill] tiles",
                "Double healing in [Hill] from VP promotion")
            constants.terrainMovementPromotionsLikeVp = false
            constants.flatHealingLikeVp = false
            var hill = record(unit, held, "TERRAIN_HILL")
            assertEquals(true, value(hill, "doubleMove"))
            assertEquals(false, value(hill, "ignoreIn"))
            assertEquals(false, value(hill, "halfMove"))
            assertEquals(false, value(hill, "extraMove"))
            assertEquals(0, value(hill, "doubleHeal"))
            constants.terrainMovementPromotionsLikeVp = true
            constants.flatHealingLikeVp = true
            hill = record(unit, held, "TERRAIN_HILL")
            assertEquals(true, value(hill, "ignoreIn"))
            assertEquals(true, value(hill, "halfMove"))
            assertEquals(true, value(hill, "extraMove"))
            assertEquals(1, value(hill, "doubleHeal"))
            val halfOnly = game.createUnitPromotion("Half movement in [Hill] tiles")
            assertEquals(true, value(record(unit, halfOnly, "TERRAIN_HILL"), "halfMove"))
            assertEquals(false, value(record(unit, halfOnly, "TERRAIN_HILL"), "extraMove"))
            assertEquals(false, value(hill, "ownDoubleMove"))
            unit.promotions.addPromotion(held.name, isFree = true)
            val other = game.createUnitPromotion("[+3]% Strength")
            hill = record(unit, other, "TERRAIN_HILL")
            assertEquals(false, value(hill, "doubleMove"))
            assertEquals(true, value(hill, "ownDoubleMove"))
            assertEquals(true, value(hill, "ownIgnoreIn"))
            assertEquals(true, value(hill, "ownHalfMove"))
            assertEquals(true, value(hill, "ownExtraMove"))
        } finally {
            constants.terrainMovementPromotionsLikeVp = oldMovement
            constants.flatHealingLikeVp = oldHealing
        }
    }

    @Test
    fun `owned effects combine free and acquired promotions without treating modifiers as terrain attack`() {
        val (game, unit) = scene()
        val free = game.ruleset.unitPromotions.getValue("[Norwegian Ski Infantry] ability")
        val acquired = game.createUnitPromotion("Double movement in [Desert]", "[+5]% Strength <when fighting in [Desert] tiles>")
        unit.promotions.addPromotion(free.name, isFree = true)
        unit.promotions.addPromotion(acquired.name, isFree = false)
        val policy = game.createPolicy("Double movement in [Plains]")
        unit.civ.policies.adopt(policy, true)
        val candidate = game.createUnitPromotion("[+10]% Strength <when fighting in [Hill] tiles>")
        val hill = record(unit, candidate, "TERRAIN_HILL")
        assertEquals(10, value(hill, "modifierAttack"))
        assertEquals(0, value(hill, "ownAttack")) // VP reads the Terrains counter, not held TerrainModifiers.
        assertEquals(0, value(hill, "ownDefense"))
        assertEquals(true, value(hill, "ownDoubleMove"))
        assertEquals(true, value(record(unit, candidate, "TERRAIN_DESERT"), "ownDoubleMove"))
        assertEquals(false, value(record(unit, candidate, "TERRAIN_DESERT"), "doubleMove"))
        assertEquals(false, value(record(unit, candidate, "TERRAIN_PLAINS"), "ownDoubleMove")) // VP unit counter excludes civ policy.
    }

    @Test
    fun `coast requires matching lake effect while feature filters stay separate`() {
        val (game, unit) = scene()
        val coast = game.createUnitPromotion("Double movement in [Coast]")
        assertTrue(record(unit, coast, "TERRAIN_COAST").fields.getValue("terrains.doubleMove")
            is PromotionProjection.Unprojectable)
        val both = game.createUnitPromotion("Double movement in [Coast]", "Double movement in [Lakes]",
            "Double movement in [Forest]")
        assertEquals(true, value(record(unit, both, "TERRAIN_COAST"), "doubleMove"))
        assertEquals(false, value(record(unit, both, "TERRAIN_HILL"), "doubleMove"))
        val same = game.createUnitPromotion("[+10]% Strength <when fighting in [Coast] tiles>",
            "[+10]% Strength <when fighting in [Lakes] tiles>")
        assertEquals(10, value(record(unit, same, "TERRAIN_COAST"), "modifierAttack"))
        val unequal = game.createUnitPromotion("[+10]% Strength <when fighting in [Coast] tiles>",
            "[+7]% Strength <when fighting in [Lakes] tiles>")
        assertTrue(record(unit, unequal, "TERRAIN_COAST").fields.getValue("terrains.modifierAttack")
            is PromotionProjection.Unprojectable)
    }

    @Test
    fun `runtime cost projection requires every mapped live movement cost`() {
        val (game, unit) = scene()
        val names = PromotionTerrainCrosswalk.slots.flatMap { it.historiaNames }
        val originals = names.associateWith { game.ruleset.terrains.getValue(it) }
        val costs = listOf(1, 1, 2, 1, 2, 1, 1, 3, 1)
        try {
            for ((index, slot) in PromotionTerrainCrosswalk.slots.withIndex()) for (name in slot.historiaNames) {
                val terrain = com.unciv.models.ruleset.tile.Terrain().apply { this.name = name; movementCost = costs[index] }
                game.ruleset.terrains[name] = terrain
            }
            val own = PromotionTerrainMovementCost.own(unit) as PromotionProjection.Unprojectable
            assertTrue(own.reason.contains("TERRAIN_MOUNTAIN"))
            val candidate = game.createUnitPromotion("[+1]% Strength")
            assertEquals(own, PromotionTerrainMovementCost.candidate(unit, candidate))
            game.ruleset.terrains.getValue("Lakes").movementCost = 9
            val different = PromotionTerrainMovementCost.own(unit) as PromotionProjection.Unprojectable
            assertTrue(different.reason.contains("Lakes"))
        } finally {
            for ((name, terrain) in originals) game.ruleset.terrains[name] = terrain
        }
    }

    @Test
    fun `unsupported shapes remain unprojectable instead of becoming zero`() {
        val (game, unit) = scene()
        val bad = listOf(
            "[+10]% Strength <when fighting in [Hill] tiles> <when attacking>",
            "[+10]% Strength <when fighting in [Open terrain] tiles>",
            "[+10]% Strength <when attacking from [Hill] tiles>",
            "Unknown terrain effect in [Hill]",
            "[bad]% Strength <when fighting in [Hill] tiles>",
        )
        for (text in bad) {
            val r = record(unit, game.createUnitPromotion(text), "TERRAIN_HILL")
            assertTrue(text, r.fields.getValue("terrains.modifierAttack") is PromotionProjection.Unprojectable)
            assertTrue(text, r.fields.getValue("terrains.modifierDefense") is PromotionProjection.Unprojectable)
        }
        for (text in listOf("[2] extra movement cost in [Hill] tiles", "[bad] extra movement cost in [Hill] tiles",
            "[1] extra movement cost in [Hill] tiles <when attacking>")) {
            assertTrue(text, record(unit, game.createUnitPromotion(text), "TERRAIN_HILL")
                .fields.getValue("terrains.extraMove") is PromotionProjection.Unprojectable)
        }
        val custom = com.unciv.models.ruleset.tile.Terrain().apply {
            name = "Custom Land"
            type = com.unciv.models.ruleset.tile.TerrainType.Land
        }
        game.ruleset.terrains[custom.name] = custom
        try {
            val promotion = game.createUnitPromotion("Double movement in [Custom Land]")
            assertTrue(record(unit, promotion, "TERRAIN_HILL").fields.getValue("terrains.doubleMove")
                is PromotionProjection.Unprojectable)
        } finally {
            game.ruleset.terrains.remove(custom.name)
        }
        val ordinary = game.createUnitPromotion("[+5]% Strength")
        assertTrue(PromotionTerrainEffects.projectors.getValue("terrains.modifierAttack").candidateCoverage(ordinary)
            is PromotionProjection.Unprojectable)
        assertTrue(record(unit, ordinary, "TERRAIN_HILL").fields.getValue("terrains.ownIgnoreFrom")
            is PromotionProjection.Unprojectable)
    }
}
