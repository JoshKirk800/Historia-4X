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

    private val traitPromotions = listOf("Gå-På", "Eight Virtues of Bushido", "Righteousness", "Courage", "Benevolence", "Respect", "Sincerity",
        "Honor", "Loyalty", "Self Control")

    /** The promotion combat switches the live ruleset ships ON; every count below names the ones it expects. */
    private fun admittedWith(
        strength: Boolean = false, terrain: Boolean = false, territory: Boolean = false,
        rangedDefense: Boolean = false, mounted: Boolean = false, roughFrom: Boolean = false,
        check: (TestGame, MapUnit, List<String>) -> Unit
    ) {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val constants = game.ruleset.modOptions.constants
        constants.promotionStrengthColumnsLikeVp = strength
        constants.promotionTerrainCombatLikeVp = terrain
        constants.promotionTerritoryCombatLikeVp = territory
        constants.promotionRangedDefenseLikeVp = rangedDefense
        constants.mountedClassMatchupLikeVp = mounted
        constants.promotionRoughFromLikeVp = roughFrom
        val unit = game.addUnit("Warrior", game.addCiv(game.ruleset.nations.getValue("America")), game.getTile(0, 0))
        check(game, unit, game.ruleset.unitPromotions.values.filter { PromotionPairAdmission.evaluate(unit, it).admitted }.map { it.name })
    }

    @Test
    fun `fresh American warrior admits the promotions supported by identified types`() = admittedWith { game, unit, admitted ->
        assertEquals(191, game.ruleset.unitPromotions.size)
        assertEquals(162, admitted.size)
        // The AOE promotions: Overrun's flank column waits for the strength switch, Breacher and Grenadier have only the AOE column.
        assertFalse("Overrun" in admitted)
        for (name in listOf("Breacher", "Grenadier")) assertTrue(name, name in admitted)
        assertTrue("Medic I" in admitted)
        for (name in listOf("Rejuvenation", "Devout", "Unable to pillage tiles")) assertTrue(name, name in admitted)
        assertFalse("Woodsman" in admitted)
    }

    @Test
    fun `fresh American warrior admission with switched promotion combat`() = admittedWith(strength = true) { _, _, admitted ->
        assertEquals(170, admitted.size)
        // Of the ten trait promotions of Sweden and Japan only the two that read the owner of the tile wait for the territory switch.
        assertEquals(listOf("Honor", "Loyalty"), traitPromotions.filter { it !in admitted })
    }

    @Test
    fun `fresh American warrior admission with terrain and strength switches`() = admittedWith(strength = true, terrain = true) { _, _, admitted ->
        assertEquals(177, admitted.size)
    }

    @Test
    fun `fresh American warrior admission with strength terrain and territory switches`() =
        admittedWith(strength = true, terrain = true, territory = true) { _, _, admitted -> assertEquals(183, admitted.size) }

    @Test
    fun `real pair no longer waits on movement sight level or plot records`() = admittedWith { game, unit, _ ->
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
        // Embark defense and general stacking are columns VP's scorer never reads; Rejuvenation, Devout and the pillage ban are declared Historia-only.
        admittedWith(strength = true, terrain = true, territory = true, rangedDefense = true, mounted = true) { game, _, admitted ->
            assertEquals(listOf("Woodsman"), game.ruleset.unitPromotions.keys.filter { it !in admitted })
        }
        admittedWith(strength = true, terrain = true, territory = true, rangedDefense = true, mounted = true, roughFrom = true) { game, _, admitted ->
            assertEquals(game.ruleset.unitPromotions.size, admitted.size)
        }
    }

    @Test
    fun `the live ruleset ships every promotion combat switch on`() {
        val constants = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).ruleset.modOptions.constants
        assertTrue(constants.promotionStrengthColumnsLikeVp && constants.promotionTerrainCombatLikeVp && constants.promotionTerritoryCombatLikeVp &&
            constants.promotionRangedDefenseLikeVp && constants.mountedClassMatchupLikeVp && constants.promotionRoughFromLikeVp)
    }
}
