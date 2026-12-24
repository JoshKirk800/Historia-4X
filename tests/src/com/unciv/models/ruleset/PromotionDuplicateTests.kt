package com.unciv.models.ruleset

import com.unciv.logic.BackwardCompatibility.removeMissingModReferences
import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * VP has one promotion for each `UnitPromotions.Type`, named by its text in the database (ref/db/vp.sqlite: TXT_KEY_PROMOTION_COASTAL_RAIDER_1 is "Hull I",
 * TXT_KEY_PROMOTION_WOLFPACK_1 is "Torpedo I", TXT_KEY_PROMOTION_INTERCEPTION_1 is "Ace Pilot I", TXT_KEY_PROMOTION_SORTIE is "Ace Pilot IV",
 * TXT_KEY_PROMOTION_CHARGE is "Charge I", TXT_KEY_PROMOTION_AMPHIBIOUS is "Amphibious"). The Brave New World names beside them are gone.
 */
@RunWith(BaseTestRunner::class)
class PromotionDuplicateTests {
    private val removed = mapOf(
        "Charge" to "Charge I", "Landing Party" to "Amphibious",
        "Coastal Raider I" to "Hull I", "Coastal Raider II" to "Hull II", "Coastal Raider III" to "Hull III",
        "Wolfpack I" to "Torpedo I", "Wolfpack II" to "Torpedo II", "Wolfpack III" to "Torpedo III",
        "Interception I" to "Ace Pilot I", "Interception II" to "Ace Pilot II", "Interception III" to "Ace Pilot III", "Sortie" to "Ace Pilot IV",
        "[Zero] ability" to "Eagle Hunter", "[Privateer] ability" to "Prize Ships",
    )
    private val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply {
        makeHexagonalMap(3)
        for (tile in tileMap.values.toList()) setTileTerrain(tile.position, "Coast")
    }
    private val civ = game.addCiv()
    private val ruleset get() = game.ruleset

    @Test
    fun `no two promotions have the same VP type, but a bundle of a unique unit with several types`() {
        val holders = ruleset.unitPromotions.values.filter { it.vpTypes.orEmpty().size == 1 }.groupBy { it.vpTypes!!.single().type }
        for ((type, promotions) in holders) assertEquals("$type is held by ${promotions.map { it.name }}", 1, promotions.size)
        // Pictish Courage is the Pict's Foreign Lands and the Sipahi's free pillage moves in one promotion: neither is chosen or given beside it
        val bundles = ruleset.unitPromotions.values.filter { it.vpTypes.orEmpty().size > 1 }
        assertEquals(setOf("Pictish Courage"), bundles.filter { b -> holders.keys.any { t -> b.vpTypes!!.any { it.type == t } } }.map { it.name }.toSet())
    }

    @Test
    fun `the promotions of the Brave New World beside VP's are gone and VP's stay with their effects`() {
        for ((old, kept) in removed) {
            assertFalse(old, old in ruleset.unitPromotions)
            assertTrue(kept, kept in ruleset.unitPromotions)
        }
        val uniques = { name: String -> ruleset.unitPromotions.getValue(name).uniques }
        assertTrue("[+10] maximum hit points" in uniques("Hull I"))
        assertTrue("[+15] maximum hit points" in uniques("Hull III"))
        assertTrue("[+30]% Strength <vs [Water] units> <when attacking>" in uniques("Torpedo II"))
        assertTrue("[33]% chance to intercept air attacks" in uniques("Ace Pilot I"))
        assertTrue("[1] extra interceptions may be made per turn" in uniques("Ace Pilot IV"))
        assertTrue("[+20]% Strength <vs [Wounded] units>" in uniques("Charge I"))
        assertTrue("Ignores terrain cost in [Marsh] tiles" in uniques("Amphibious"))
        assertTrue("[+33]% Strength <vs [Fighter] units>" in uniques("Eagle Hunter"))
        assertTrue("May capture killed [Water] units" in uniques("Prize Ships"))
        // none of what only the Brave New World had: the Coastal Raiders' gold from damage
        for (promotion in ruleset.unitPromotions.values) for (text in promotion.uniques) {
            assertFalse("${promotion.name}: $text", text.startsWith("Earn [") && "as [Gold]" in text)
        }
    }

    @Test
    fun `nothing in the ruleset names a removed promotion`() {
        for (promotion in ruleset.unitPromotions.values) for (name in promotion.prerequisites) assertFalse("${promotion.name} needs $name", name in removed)
        for (unit in ruleset.units.values) for (name in unit.promotions) assertFalse("${unit.name} has $name", name in removed)
        for (old in removed.keys) assertEquals(old, null, ruleset.ai.promotionAiOf(old))
    }

    @Test
    fun `the Privateer and the Zero are made with VP's promotions`() {
        civ.tech.addTechnology("Navigation")
        val privateer = civ.units.placeUnitNearTile(HexCoord(0, 0), "Privateer")!!
        assertEquals(emptySet<String>(), privateer.promotions.promotions)   // UNIT_PRIVATEER has no Unit_FreePromotions row
        assertEquals(setOf("Eagle Hunter", "Air Supremacy I", "Dogfighting I"), ruleset.units.getValue("Zero").promotions.toSet())
    }

    @Test
    fun `a saved unit holding a removed promotion holds VP's instead, and holds it once when it held both`() {
        val ship = game.addUnit("Privateer", civ, game.getTile(HexCoord(0, 0)))
        val old = game.addUnit("Privateer", civ, game.getTile(HexCoord(1, 0)))
        val both = game.addUnit("Privateer", civ, game.getTile(HexCoord(-1, 0)))
        ship.promotions.promotions.clear()
        ship.promotions.promotions.addAll(listOf("Hull I", "Cover I"))
        old.promotions.promotions.clear()
        old.promotions.promotions.addAll(listOf("Coastal Raider I", "Coastal Raider II", "Wolfpack I", "Interception III", "Sortie", "Charge", "Landing Party",
            "[Zero] ability", "[Privateer] ability", "Cover I"))
        both.promotions.promotions.clear()
        both.promotions.promotions.addAll(listOf("Coastal Raider I", "Hull I", "Torpedo I", "Wolfpack I"))
        game.gameInfo.removeMissingModReferences()
        assertEquals(setOf("Hull I", "Cover I"), ship.promotions.promotions)
        assertEquals(setOf("Hull I", "Hull II", "Torpedo I", "Ace Pilot III", "Ace Pilot IV", "Charge I", "Amphibious", "Eagle Hunter", "Prize Ships", "Cover I"),
            old.promotions.promotions)
        assertEquals(setOf("Hull I", "Torpedo I"), both.promotions.promotions)
        game.gameInfo.removeMissingModReferences()
        assertEquals(setOf("Hull I", "Torpedo I"), both.promotions.promotions)
    }
}
