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
class PromotionFeatureProjectionTests {
    private fun scene(): Pair<TestGame, MapUnit> {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        return game to game.addUnit("Warrior", civ, game.getTile(0, 0))
    }
    private fun record(unit: MapUnit, promotion: Promotion, vpType: String) =
        PromotionFeatureEffects.records(unit, promotion).single { it.feature.vpType == vpType }
    private fun value(record: PromotionFeatureRecord, field: String) =
        (record.fields.getValue("features.$field") as PromotionProjection.Value<*>).value

    @Test
    fun `feature identity uses VP order and costs are independently resolved`() {
        val (game, unit) = scene()
        assertEquals(listOf("FEATURE_ICE", "FEATURE_JUNGLE", "FEATURE_MARSH", "FEATURE_OASIS", "FEATURE_FLOOD_PLAINS",
            "FEATURE_FOREST", "FEATURE_FALLOUT", "FEATURE_CRATER", "FEATURE_FUJI", "FEATURE_MESA", "FEATURE_REEF",
            "FEATURE_VOLCANO", "FEATURE_GIBRALTAR", "FEATURE_GEYSER", "FEATURE_FOUNTAIN_YOUTH", "FEATURE_POTOSI",
            "FEATURE_EL_DORADO", "FEATURE_ATOLL", "FEATURE_SRI_PADA", "FEATURE_MT_SINAI", "FEATURE_MT_KAILASH",
            "FEATURE_ULURU", "FEATURE_LAKE_VICTORIA", "FEATURE_KILIMANJARO", "FEATURE_SOLOMONS_MINES"),
            PromotionFeatureCrosswalk.slots.map { it.vpType })
        assertEquals(listOf("Ice", "Jungle", "Marsh", "Oasis", "Flood plains", "Forest", "Fallout", "Barringer Crater",
            "Mount Fuji", "Grand Mesa", "Great Barrier Reef", "Krakatoa", "Rock of Gibraltar", "Old Faithful",
            "Fountain of Youth", "Cerro de Potosi", "El Dorado", "Atoll", "Sri Pada", "Mount Sinai", "Mount Kailash",
            "Uluru", "Lake Victoria", "Mount Kilimanjaro", "King Solomon's Mines"), PromotionFeatureCrosswalk.slots.map { it.historiaName })
        assertEquals(listOf(1, 2, 3, 1, 1, 2, 2, 2, 1, 2, 2, 1, 1, 2, 2, 1, 2, 4, 1, 1, 1, 2, 1, 1, 2),
            PromotionFeatureCrosswalk.slots.map { it.movementCost })
        assertEquals(PromotionProjection.Value(2), PromotionFeatureMovementCost.read(game.ruleset)[1])
        assertEquals(PromotionProjection.Value(3), PromotionFeatureMovementCost.read(game.ruleset)[2])
        assertTrue(PromotionFeatureMovementCost.read(game.ruleset)[17] is PromotionProjection.Unprojectable)
        val ice = game.ruleset.terrains.remove("Ice")!!
        try {
            assertTrue(PromotionFeatureMovementCost.read(game.ruleset)[0] is PromotionProjection.Unprojectable)
            assertTrue(PromotionFeatureMovementCost.own(unit) is PromotionProjection.Unprojectable)
            val promotion = game.createUnitPromotion("[+5]% Strength")
            assertTrue(record(unit, promotion, "FEATURE_FOREST").fields.getValue("features.attack") is PromotionProjection.Unprojectable)
        } finally { game.ruleset.terrains["Ice"] = ice }
    }

    @Test
    fun `equal feature movement costs do not hide different passability`() {
        val ruleset = com.unciv.models.ruleset.Ruleset()
        val crater = com.unciv.models.ruleset.tile.Terrain().apply {
            name = "Barringer Crater"
            movementCost = 2
            impassable = true
        }
        ruleset.terrains[crater.name] = crater
        val result = PromotionFeatureMovementCost.read(ruleset)[7] as PromotionProjection.Unprojectable
        assertTrue(result.reason.contains("Passability"))
        crater.impassable = false
        assertEquals(PromotionProjection.Value(2), PromotionFeatureMovementCost.read(ruleset)[7])
        crater.movementCost = 1
        assertTrue(PromotionFeatureMovementCost.read(ruleset)[7] is PromotionProjection.Unprojectable)
    }

    @Test
    fun `live jaguar and mohawk strength goes in feature rows and owned counters`() {
        val (game, unit) = scene()
        val jaguar = game.ruleset.unitPromotions.getValue("[Jaguar] ability")
        val mohawk = game.ruleset.unitPromotions.getValue("[Mohawk Warrior] ability")
        for (promotion in listOf(jaguar, mohawk)) {
            for (type in listOf("FEATURE_FOREST", "FEATURE_JUNGLE")) {
                val feature = record(unit, promotion, type)
                assertEquals(33, value(feature, "attack"))
                assertEquals(33, value(feature, "defense"))
                assertEquals(0, value(feature, "modifierAttack"))
                assertEquals(0, value(feature, "ownAttack"))
            }
            assertEquals(0, value(record(unit, promotion, "FEATURE_MARSH"), "attack"))
        }
        val signed = game.createUnitPromotion("[+10]% Strength <when fighting in [Forest] tiles>",
            "[-7]% Strength <when fighting in [Forest] tiles>")
        assertEquals(3, value(record(unit, signed, "FEATURE_FOREST"), "attack"))
        unit.promotions.addPromotion(jaguar.name, isFree = true)
        unit.promotions.addPromotion(mohawk.name, isFree = false)
        val candidate = game.createUnitPromotion("[+10]% Strength <when fighting in [Forest] tiles>")
        val forest = record(unit, candidate, "FEATURE_FOREST")
        assertEquals(66, value(forest, "ownAttack"))
        assertEquals(66, value(forest, "ownDefense"))
        assertEquals(10, value(forest, "attack"))
        val entry = PromotionValueVpTerrainEntry(attack = 10, defense = 10, ownAttack = 66, ownDefense = 66)
        val input = PromotionValueVpInput(offense = 2, defense = 3, cityDefense = 4)
        // Attack (10+66)*9*.2 = 136.8; defense (10+66)*7*.2 = 106.4.
        assertEquals(243.2, PromotionValueVp.partialValue(input.copy(features = listOf(entry))) -
            PromotionValueVp.partialValue(input), 1e-9)
        val projected = PromotionProjectionCoverage.project(unit, candidate).getValue("features.attack") as PromotionProjection.Value<*>
        assertEquals(10, (projected.value as List<*>)[5])
    }

    @Test
    fun `feature movement flags follow switches and exclude civilization provenance`() {
        val (game, unit) = scene()
        val constants = game.ruleset.modOptions.constants
        val oldMovement = constants.terrainMovementPromotionsLikeVp
        val oldHealing = constants.flatHealingLikeVp
        try {
            val held = game.createUnitPromotion("Double movement in [Forest]", "Ignores terrain cost in [Forest] tiles",
                "Half movement in [Forest] tiles", "[1] extra movement cost in [Forest] tiles",
                "Double healing in [Forest] from VP promotion")
            constants.terrainMovementPromotionsLikeVp = false
            constants.flatHealingLikeVp = false
            var forest = record(unit, held, "FEATURE_FOREST")
            assertEquals(true, value(forest, "doubleMove"))
            assertEquals(false, value(forest, "ignoreIn"))
            assertEquals(false, value(forest, "halfMove"))
            assertEquals(false, value(forest, "extraMove"))
            assertEquals(0, value(forest, "doubleHeal"))
            constants.terrainMovementPromotionsLikeVp = true
            constants.flatHealingLikeVp = true
            forest = record(unit, held, "FEATURE_FOREST")
            assertEquals(true, value(forest, "ignoreIn"))
            assertEquals(true, value(forest, "halfMove"))
            assertEquals(true, value(forest, "extraMove"))
            assertEquals(1, value(forest, "doubleHeal"))
            val doubleOnly = game.createUnitPromotion("Double movement in [Forest]")
            val doubleForest = record(unit, doubleOnly, "FEATURE_FOREST")
            assertEquals(true, value(doubleForest, "doubleMove"))
            assertEquals(false, value(doubleForest, "halfMove"))
            assertEquals(false, value(doubleForest, "ignoreIn"))
            val halfOnly = game.createUnitPromotion("Half movement in [Forest] tiles")
            assertEquals(false, value(record(unit, halfOnly, "FEATURE_FOREST"), "doubleMove"))
            unit.promotions.addPromotion(held.name, isFree = true)
            val policy = game.createPolicy("Double movement in [Marsh]")
            unit.civ.policies.adopt(policy, true)
            val other = game.createUnitPromotion("[+3]% Strength")
            forest = record(unit, other, "FEATURE_FOREST")
            assertEquals(false, value(forest, "doubleMove"))
            assertEquals(true, value(forest, "ownDoubleMove"))
            assertEquals(true, value(forest, "ownIgnoreIn"))
            assertEquals(true, value(forest, "ownHalfMove"))
            assertEquals(true, value(forest, "ownExtraMove"))
            assertEquals(false, value(record(unit, other, "FEATURE_MARSH"), "ownDoubleMove"))
        } finally {
            constants.terrainMovementPromotionsLikeVp = oldMovement
            constants.flatHealingLikeVp = oldHealing
        }
    }

    @Test
    fun `unsupported feature shapes are not zero and terrain stays distinct`() {
        val (game, unit) = scene()
        for (text in listOf("[+10]% Strength <when fighting in [Forest] tiles> <when attacking>",
            "[+10]% Strength <when attacking from [Forest] tiles>", "[+10]% Strength <when fighting in [Marsh] tiles>",
            "Unknown feature effect in [Forest]", "Unknown terrain effect in [Bog]",
            "[bad]% Strength <when fighting in [Forest] tiles>")) {
            val feature = record(unit, game.createUnitPromotion(text), "FEATURE_FOREST")
            assertTrue(text, feature.fields.getValue("features.attack") is PromotionProjection.Unprojectable)
        }
        for (text in listOf("[2] extra movement cost in [Forest] tiles", "[bad] extra movement cost in [Forest] tiles",
            "[1] extra movement cost in [Forest] tiles <when attacking>")) {
            assertTrue(text, record(unit, game.createUnitPromotion(text), "FEATURE_FOREST")
                .fields.getValue("features.extraMove") is PromotionProjection.Unprojectable)
        }
        val terrain = game.createUnitPromotion("[+10]% Strength <when fighting in [Hill] tiles>", "Double movement in [Hill]")
        assertEquals(0, value(record(unit, terrain, "FEATURE_FOREST"), "attack"))
        assertEquals(false, value(record(unit, terrain, "FEATURE_FOREST"), "doubleMove"))
        val ordinary = game.createUnitPromotion("[+5]% Strength")
        assertTrue(record(unit, ordinary, "FEATURE_FOREST").fields.getValue("features.ignoreFrom") is PromotionProjection.Unprojectable)
        assertTrue(record(unit, ordinary, "FEATURE_FOREST").fields.getValue("features.ownIgnoreFrom") is PromotionProjection.Unprojectable)
        assertTrue(PromotionFeatureEffects.projectors.getValue("features.attack").candidateCoverage(ordinary) is PromotionProjection.Unprojectable)
    }
}
