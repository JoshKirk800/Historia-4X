package com.unciv.logic.map.mapunit

import com.unciv.json.json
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
 * The saved form of a unit's promotions as it was before `UnitPromotions.plagueGainedTurns` (plague slice P1). These tests name no new symbol: the same file passes on the parent commit
 * and on the slice, which is what makes the literals the proof that a save with no plague is byte for byte the same.
 */
@RunWith(BaseTestRunner::class)
class VpPromotionsJsonGoldenTests {
    @Test
    fun `promotions with experience, a promotion and a count save as they always did`() {
        val p = UnitPromotions()
        p.XP = 15
        p.numberOfPromotions = 1
        p.promotions.add("Shock I")
        assertEquals("""{"XP":15,"promotions":["Shock I"],"numberOfPromotions":1}""", json().toJson(p))
    }

    @Test
    fun `promotions with the experience hundredths save as they always did`() {
        val p = UnitPromotions()
        p.XP = 3
        p.xpHundredths = 40
        p.promotions.add("Shock I")
        assertEquals("""{"XP":3,"xpHundredths":40,"promotions":["Shock I"]}""", json().toJson(p))
    }

    @Test
    fun `a unit with promotions saves the promotions block it always did and one without leaves it out`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(HexCoord.Zero))
        assertFalse(json().toJson(unit).contains("\"promotions\""))
        unit.promotions.XP = 15
        unit.promotions.numberOfPromotions = 1
        unit.promotions.promotions.add("Shock I")
        val text = json().toJson(unit)
        assertTrue(text, text.contains("\"promotions\":{\"XP\":15,\"promotions\":[\"Shock I\"],\"numberOfPromotions\":1}"))
    }
}
