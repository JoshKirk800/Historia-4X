package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionPairAdmissionTests {
    private class Fake(
        private val coverage: PromotionProjection<Unit>,
        private val live: PromotionProjection<Int>,
    ) : PromotionFieldProjector<Int> {
        override fun candidate(unit: MapUnit, promotion: Promotion) = live
        override fun own(unit: MapUnit) = live
        override fun candidateCoverage(promotion: Promotion) = coverage
    }

    private val ok = PromotionProjection.Value(Unit)
    private val bad = PromotionProjection.Unprojectable("gap")
    private val families = mapOf("combat" to PromotionProjectionFamily.COMBAT, "terrain" to PromotionProjectionFamily.TERRAIN)

    private fun pair(vararg projectors: Pair<String, Fake>): PromotionPairAdmission {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[+10]% Strength")
        return PromotionPairAdmission.evaluate(unit, promotion, mapOf(*projectors), families)
    }

    @Test
    fun `pair is admitted only when candidate and live evidence are both complete`() {
        val full = pair("combat" to Fake(ok, PromotionProjection.Value(7)), "terrain" to Fake(bad, PromotionProjection.Value(3)))
        assertTrue(full.admitted)
        assertEquals(mapOf("combat" to 7, "terrain" to 3), full.values)

        val candidateOnly = pair("combat" to Fake(bad, PromotionProjection.Value(7)), "terrain" to Fake(ok, PromotionProjection.Value(3)))
        assertFalse(candidateOnly.admitted)
        assertEquals(listOf("combat"), candidateOnly.candidateGaps.map { it.field })
        assertTrue(candidateOnly.liveGaps.isEmpty())
        assertNull(candidateOnly.values)

        val liveOnly = pair("combat" to Fake(ok, PromotionProjection.Value(7)), "terrain" to Fake(ok, bad))
        assertFalse(liveOnly.admitted)
        assertTrue(liveOnly.candidateGaps.isEmpty())
        assertEquals(listOf("terrain"), liveOnly.liveGaps.map { it.field })
    }

    @Test
    fun `fields only a live unit can supply are judged by the live side alone`() {
        val liveFamily = pair("combat" to Fake(ok, PromotionProjection.Value(1)), "terrain" to Fake(bad, PromotionProjection.Value(2)))
        assertNull(liveFamily.fields.single { it.field == "terrain" }.candidate)
        assertTrue(liveFamily.admitted)
        val ruleFamily = pair("combat" to Fake(bad, PromotionProjection.Value(1)), "terrain" to Fake(ok, PromotionProjection.Value(2)))
        assertFalse(ruleFamily.admitted)
    }

    @Test
    fun `a field without a projector blocks both sides`() {
        val missing = pair("combat" to Fake(ok, PromotionProjection.Value(1)))
        assertFalse(missing.admitted)
        assertEquals(listOf("terrain"), missing.candidateGaps.map { it.field })
        assertEquals(listOf("terrain"), missing.liveGaps.map { it.field })
    }

    @Test
    fun `fresh American warrior admits the promotions supported by identified types`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(game.ruleset.nations.getValue("America")), game.getTile(0, 0))
        val promotions = game.ruleset.unitPromotions.values
        assertEquals(179, promotions.size)
        assertEquals(153, promotions.count { PromotionPairAdmission.evaluate(unit, it).admitted })
        assertTrue(PromotionPairAdmission.evaluate(unit, game.ruleset.unitPromotions.getValue("Medic I")).admitted)
        for (name in listOf("Rejuvenation", "Devout", "Unable to pillage tiles"))
            assertTrue(name, PromotionPairAdmission.evaluate(unit, game.ruleset.unitPromotions.getValue(name)).admitted)
        assertFalse(PromotionPairAdmission.evaluate(unit, game.ruleset.unitPromotions.getValue("Woodsman")).admitted)
    }

    @Test
    fun `fresh American warrior admission with switched promotion combat`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val constants = game.ruleset.modOptions.constants
        val old = constants.promotionStrengthColumnsLikeVp
        try {
            constants.promotionStrengthColumnsLikeVp = true
            val unit = game.addUnit("Warrior", game.addCiv(game.ruleset.nations.getValue("America")), game.getTile(0, 0))
            val promotions = game.ruleset.unitPromotions.values
            assertEquals(179, promotions.size)
            assertEquals(164, promotions.count { PromotionPairAdmission.evaluate(unit, it).admitted })
        } finally {
            constants.promotionStrengthColumnsLikeVp = old
        }
    }

    @Test
    fun `fresh American warrior admission with terrain and strength switches`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val constants = game.ruleset.modOptions.constants
        val oldStrength = constants.promotionStrengthColumnsLikeVp
        val oldTerrain = constants.promotionTerrainCombatLikeVp
        try {
            constants.promotionStrengthColumnsLikeVp = true
            constants.promotionTerrainCombatLikeVp = true
            val unit = game.addUnit("Warrior", game.addCiv(game.ruleset.nations.getValue("America")), game.getTile(0, 0))
            assertEquals(169, game.ruleset.unitPromotions.values.count { PromotionPairAdmission.evaluate(unit, it).admitted })
        } finally {
            constants.promotionStrengthColumnsLikeVp = oldStrength
            constants.promotionTerrainCombatLikeVp = oldTerrain
        }
    }

    @Test
    fun `fresh American warrior admission with strength terrain and territory switches`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val constants = game.ruleset.modOptions.constants
        val oldStrength = constants.promotionStrengthColumnsLikeVp
        val oldTerrain = constants.promotionTerrainCombatLikeVp
        val oldTerritory = constants.promotionTerritoryCombatLikeVp
        try {
            constants.promotionStrengthColumnsLikeVp = true
            constants.promotionTerrainCombatLikeVp = true
            constants.promotionTerritoryCombatLikeVp = true
            val unit = game.addUnit("Warrior", game.addCiv(game.ruleset.nations.getValue("America")), game.getTile(0, 0))
            assertEquals(172, game.ruleset.unitPromotions.values.count { PromotionPairAdmission.evaluate(unit, it).admitted })
        } finally {
            constants.promotionStrengthColumnsLikeVp = oldStrength
            constants.promotionTerrainCombatLikeVp = oldTerrain
            constants.promotionTerritoryCombatLikeVp = oldTerritory
        }
    }

    @Test
    fun `real pair no longer waits on movement sight level or plot records`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val pair = PromotionPairAdmission.evaluate(unit, game.ruleset.unitPromotions.getValue("Woodsman"))
        val live = pair.liveGaps.map { it.field }.toSet()
        for (field in listOf("baseMoves", "visibilityRange", "level", "terrains", "features", "terrains.movementCost", "features.movementCost"))
            assertFalse(field, field in live)
        assertFalse(pair.admitted)
        // Woodsman is identified: its zero columns project and its RoughFromMod row (10) is Historia's strength unique, which needs promotionRoughFromLikeVp
        assertTrue("roughFromPercent" in live)
        assertFalse("extraXpOnKill" in live)
    }

    @Test
    fun `fresh American warrior admission with every promotion combat switch`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val constants = game.ruleset.modOptions.constants
        val old = listOf(constants.promotionStrengthColumnsLikeVp, constants.promotionTerrainCombatLikeVp,
            constants.promotionTerritoryCombatLikeVp, constants.promotionRangedDefenseLikeVp, constants.mountedClassMatchupLikeVp,
            constants.promotionRoughFromLikeVp)
        try {
            constants.promotionStrengthColumnsLikeVp = true
            constants.promotionTerrainCombatLikeVp = true
            constants.promotionTerritoryCombatLikeVp = true
            constants.promotionRangedDefenseLikeVp = true
            constants.mountedClassMatchupLikeVp = true
            val unit = game.addUnit("Warrior", game.addCiv(game.ruleset.nations.getValue("America")), game.getTile(0, 0))
            val refused = game.ruleset.unitPromotions.values.filter { !PromotionPairAdmission.evaluate(unit, it).admitted }.map { it.name }.sorted()
            // Embark defense and general stacking are columns VP's scorer never reads; Rejuvenation, Devout and the pillage ban are declared Historia-only.
            assertEquals(listOf("Woodsman"), refused)
            constants.promotionRoughFromLikeVp = true
            assertEquals(emptyList<String>(), game.ruleset.unitPromotions.values.filter { !PromotionPairAdmission.evaluate(unit, it).admitted }.map { it.name })
        } finally {
            constants.promotionStrengthColumnsLikeVp = old[0]
            constants.promotionTerrainCombatLikeVp = old[1]
            constants.promotionTerritoryCombatLikeVp = old[2]
            constants.promotionRangedDefenseLikeVp = old[3]
            constants.mountedClassMatchupLikeVp = old[4]
            constants.promotionRoughFromLikeVp = old[5]
        }
    }
}
