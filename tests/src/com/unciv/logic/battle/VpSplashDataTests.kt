package com.unciv.logic.battle

import com.badlogic.gdx.Gdx
import com.unciv.models.ModConstants
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unique.Unique
import com.unciv.models.ruleset.unique.UniqueTarget
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.ruleset.validation.RulesetErrorSeverity
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class VpSplashDataTests {
    private val splash = "[5] splash damage from VP promotion"
    private val aoe = "[15] AOE damage on kill from VP promotion"
    private val fort = "Blocks follow-up damage from VP promotions"

    @Test
    fun `definitions parse validate and have documented headings`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val shapes = listOf(
            Triple(splash, UniqueType.SplashDamageVpPromotion, UniqueTarget.Unit),
            Triple(aoe, UniqueType.AoeDamageOnKillVpPromotion, UniqueTarget.Unit),
            Triple(fort, UniqueType.BlocksVpFollowUpDamage, UniqueTarget.Improvement),
        )
        val docs = Gdx.files.local("../../docs/Modders/uniques.md").readString()
        for ((text, type, target) in shapes) {
            assertEquals(type, Unique(text).type)
            assertTrue(type.canAcceptUniqueTarget(target))
            assertNotNull(type.docDescription)
            assertTrue(type.name, "\"${type.text}\"" in docs)
        }
        val unit = game.createBaseUnit("Sword", splash, aoe)
        val improvement = game.createTileImprovement(fort).apply { terrainsCanBeBuiltOn = listOf("Plains") }
        val errors = game.ruleset.getErrorList().filter {
            (it.text.contains(unit.name) || it.text.contains(improvement.name)) && it.errorSeverityToReport >= RulesetErrorSeverity.Warning
        }
        assertTrue(errors.joinToString { it.text }, errors.isEmpty())
    }

    @Test
    fun `switches are off by default and the live ruleset plays splash and AOE damage on kill`() {
        val default = ModConstants()
        assertFalse(default.splashDamageLikeVp)
        assertFalse(default.aoeDamageOnKillLikeVp)
        val live = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).ruleset.modOptions.constants
        assertTrue(live.splashDamageLikeVp)
        assertTrue(live.aoeDamageOnKillLikeVp)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `unit and promotion values stack without civilization values`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv("[99] splash damage from VP promotion")
        val unit = game.addUnit(game.createBaseUnit("Sword", splash, aoe).name, civ, game.getTile(0, 0))
        fun sum(type: UniqueType) = unit.getMatchingUniques(type).sumOf { it.params[0].toInt() }
        assertEquals(5, sum(UniqueType.SplashDamageVpPromotion))
        assertEquals(15, sum(UniqueType.AoeDamageOnKillVpPromotion))
        val chosen = game.createUnitPromotion(splash)
        unit.promotions.addPromotion(chosen.name, isFree = true)
        assertEquals(10, sum(UniqueType.SplashDamageVpPromotion))
        assertEquals(109, unit.getMatchingUniques(UniqueType.SplashDamageVpPromotion, checkCivInfoUniques = true).sumOf { it.params[0].toInt() })
        assertEquals(15, sum(UniqueType.AoeDamageOnKillVpPromotion))
        val type = game.createUnitType(splash)
        val typed = game.createBaseUnit(type.name)
        val other = game.addUnit(typed.name, civ, game.getTile(1, 0))
        assertEquals(5, other.getMatchingUniques(UniqueType.SplashDamageVpPromotion).sumOf { it.params[0].toInt() })
    }

    @Test
    fun `dedicated fortification marker requires an unpillaged improvement`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val tile = game.getTile(0, 0)
        val marked = game.createTileImprovement(fort)
        val plain = game.createTileImprovement()
        tile.setImprovement(marked.name)
        assertTrue(tile.isFortificationLikeVp())
        tile.improvementIsPillaged = true
        assertFalse(tile.isFortificationLikeVp())
        tile.improvementIsPillaged = false
        tile.setImprovement(plain.name)
        assertFalse(tile.isFortificationLikeVp())
        for (name in listOf("Fort", "Citadel", "Chateau", "Oppidum", "Barbarian encampment")) {
            tile.setImprovement(name)
            assertTrue(name, tile.isFortificationLikeVp())
        }
        tile.setImprovement("Farm")
        assertFalse(tile.isFortificationLikeVp())
    }
}
