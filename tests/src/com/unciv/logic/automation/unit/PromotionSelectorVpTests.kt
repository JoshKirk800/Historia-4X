package com.unciv.logic.automation.unit

import com.unciv.UncivGame
import com.unciv.logic.automation.civilization.NextTurnAutomation
import com.unciv.logic.map.HexCoord
import com.unciv.models.metadata.GameSettings
import com.unciv.view.GameView
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.BaseTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

@RunWith(BaseTestRunner::class)
class PromotionSelectorVpTests {
    private fun promotion(name: String, vararg prereqs: String) = Promotion().apply {
        this.name = name
        prerequisites = prereqs.toList()
    }

    @Test
    fun `root discount and best raw successor precede the positive bounded draw`() {
        val a = promotion("A")
        val b = promotion("B", "old")
        val next = promotion("next", "A", "A")
        val other = promotion("other", "A")
        val negative = promotion("negative", "A")
        val scores = mapOf(a to 30, b to 19, next to 21, other to 19, negative to -8)
        val calls = mutableListOf<Pair<String, Int>>()
        val result = PromotionSelectorVp.select(listOf(a, b), scores.keys, 2, { scores.getValue(it) }) { p, bound ->
            calls += p.name to bound
            0
        }
        // A: 30*1/3 + max(21,19,0)/2 = 20; B: 19. No successor is drawn.
        assertSame(a, result)
        assertEquals(listOf("A" to 20, "B" to 19), calls)
    }

    @Test
    fun `first strict maximum wins and only positive adjusted values draw`() {
        val a = promotion("A", "old")
        val b = promotion("B", "old")
        val zero = promotion("zero")
        val bad = promotion("bad")
        val child = promotion("child", "bad")
        val scores = mapOf(a to 1, b to 1, zero to 0, bad to -2, child to 6)
        val calls = mutableListOf<Pair<String, Int>>()
        val winner = PromotionSelectorVp.select(listOf(a, b, zero, bad), scores.keys, 1, { scores.getValue(it) }) { p, bound ->
            calls += p.name to bound
            0
        }
        assertSame(a, winner)
        assertEquals(listOf("A" to 1, "B" to 1, "bad" to 1), calls)
        assertNull(PromotionSelectorVp.select(listOf(zero), listOf(zero), 1, { 0 }) { _, _ -> error("no draw") })
    }

    @Test
    fun `level, truncation, saturation and long final comparison`() {
        val root = promotion("root")
        val child = promotion("child", "root")
        val other = promotion("other", "old")
        val bounds = mutableListOf<Int>()
        val winner = PromotionSelectorVp.select(listOf(root, other), listOf(root, child, other), 3,
            { if (it === root) 3 else if (it === child) 0 else 1 }) { _, bound -> bounds.add(bound); 0 }
        // 3*2/4 = 1 and the first of two equal results wins.
        assertSame(root, winner)
        assertEquals(listOf(1, 1), bounds)
        bounds.clear()
        val high = PromotionSelectorVp.select(listOf(root, other), listOf(root, child, other), Int.MAX_VALUE,
            { if (it === root || it === child) Int.MAX_VALUE else Int.MAX_VALUE - 1 }) { p, bound ->
            bounds.add(bound)
            if (p === root) bound - 1 else 0
        }
        assertSame(root, high)
        assertEquals(Int.MAX_VALUE, bounds.first())
        val negBounds = mutableListOf<Int>()
        PromotionSelectorVp.select(listOf(root), listOf(root, child), 3, { if (it === root) -3 else 4 }) { _, bound ->
            negBounds.add(bound); 0
        }
        // -3*2/4 truncates to -1; +4/2 = 1.
        assertEquals(listOf(1), negBounds)
    }

    @Test
    fun `a bounded draw can overturn a higher base score`() {
        val a = promotion("a", "old")
        val b = promotion("b", "old")
        val bounds = mutableListOf<Int>()
        val winner = PromotionSelectorVp.select(listOf(a, b), listOf(a, b), 1, { if (it === a) 20 else 19 }) { p, bound ->
            bounds.add(bound)
            if (p === b) 18 else 0
        }
        assertSame(b, winner)
        assertEquals(listOf(20, 19), bounds)
    }

    @Test
    fun `fnv uses stable unsigned UTF8 bytes and does not merge collisions`() {
        assertEquals(0x811c9dc5u.toInt(), promotionNameNumber(""))
        assertEquals(0xb15c671eu.toInt(), promotionNameNumber("Shock I"))
        assertEquals(0x1e9de8c1, promotionNameNumber("é"))
        assertEquals(0xfa9bc71fu.toInt(), promotionNameNumber("e\u0301"))
        val a = promotion("promotion-17613038846492206142")
        val b = promotion("promotion-624980726290448279")
        assertEquals(0xe12ebc00u.toInt(), promotionNameNumber(a.name))
        assertEquals(promotionNameNumber(a.name), promotionNameNumber(b.name))
        assertSame(b, PromotionSelectorVp.select(listOf(a, b), listOf(a, b), 1, { if (it === a) 1 else 2 }) { _, _ -> 0 })
    }

    @Test
    fun `legacy value consumes its fixed roll only for positive eligible scores`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
        val random = Random(7)
        val reference = Random(7)
        assertEquals(0, PromotionAi.promotionValue(unit, game.ruleset.unitPromotions.getValue("Heal Instantly"), random))
        val shock = game.ruleset.unitPromotions.getValue("Shock I")
        val raw = PromotionAi.promotionValue(unit, shock, object : Random() { override fun nextBits(bitCount: Int) = 0 })
        assertTrue(raw > 0)
        assertEquals(raw + reference.nextInt(15), PromotionAi.promotionValue(unit, shock, random))
        assertEquals(reference.nextInt(), random.nextInt())
    }

    @Test
    fun `ineligible heal cannot become selectable through a valuable successor`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
        val successor = game.createUnitPromotion("[+10000] maximum hit points")
        successor.unitTypes = listOf("Archery")
        successor.prerequisites = listOf("Heal Instantly")
        val constants = game.ruleset.modOptions.constants
        val oldChoice = constants.promotionChoiceLikeVp
        val oldHp = constants.unitMaxHitPointsLikeVp
        try {
            constants.promotionChoiceLikeVp = true
            constants.unitMaxHitPointsLikeVp = true
            unit.promotions.XP = 10
            PromotionAi.promote(unit, Random(7))
            assertEquals(0, unit.promotions.XP)
            assertTrue("a real promotion was acquired instead of ineligible healing", unit.promotions.promotions.isNotEmpty())
        } finally {
            constants.promotionChoiceLikeVp = oldChoice
            constants.unitMaxHitPointsLikeVp = oldHp
        }
    }

    @Test(timeout = 3000)
    fun `legacy selector skips a positively scored blocked promotion`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
        val blocked = game.createUnitPromotion("[+1000000] maximum hit points")
        blocked.unitTypes = listOf("Sword")
        val alternative = game.createUnitPromotion("[+10000] maximum hit points")
        alternative.unitTypes = listOf("Sword")
        val constants = game.ruleset.modOptions.constants
        val oldChoice = constants.promotionChoiceLikeVp
        val oldPlague = constants.plagueLikeVp
        val oldHp = constants.unitMaxHitPointsLikeVp
        try {
            constants.promotionChoiceLikeVp = false
            constants.plagueLikeVp = true
            constants.unitMaxHitPointsLikeVp = true
            unit.promotions.vpBlockedPromotions.add(blocked.name)
            unit.promotions.XP = 10
            PromotionAi.promote(unit, Random(7))
            assertTrue(alternative.name in unit.promotions.promotions)
            assertFalse(blocked.name in unit.promotions.promotions)
            assertEquals(0, unit.promotions.XP)
        } finally {
            constants.promotionChoiceLikeVp = oldChoice
            constants.plagueLikeVp = oldPlague
            constants.unitMaxHitPointsLikeVp = oldHp
        }
    }

    @Test(timeout = 3000)
    fun `blocked root with valuable successor is skipped without hanging`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
        val blocked = game.createUnitPromotion()
        blocked.unitTypes = listOf("Sword")
        val successor = game.createUnitPromotion("[+1000000] maximum hit points")
        successor.unitTypes = listOf("Sword")
        successor.prerequisites = listOf(blocked.name)
        val alternative = game.createUnitPromotion("[+10000] maximum hit points")
        alternative.unitTypes = listOf("Sword")
        val constants = game.ruleset.modOptions.constants
        val oldChoice = constants.promotionChoiceLikeVp
        val oldPlague = constants.plagueLikeVp
        val oldHp = constants.unitMaxHitPointsLikeVp
        try {
            constants.promotionChoiceLikeVp = true
            constants.plagueLikeVp = true
            constants.unitMaxHitPointsLikeVp = true
            unit.promotions.vpBlockedPromotions.add(blocked.name)
            unit.promotions.XP = 10
            PromotionAi.promote(unit, Random(7))
            assertTrue(alternative.name in unit.promotions.promotions)
            assertFalse(blocked.name in unit.promotions.promotions)
            assertEquals(0, unit.promotions.XP)
        } finally {
            constants.promotionChoiceLikeVp = oldChoice
            constants.plagueLikeVp = oldPlague
            constants.unitMaxHitPointsLikeVp = oldHp
        }
    }

    @Test(timeout = 3000)
    fun `blocked successor does not inflate its root`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
        val root = game.createUnitPromotion()
        root.unitTypes = listOf("Sword")
        val blocked = game.createUnitPromotion("[+1000000] maximum hit points")
        blocked.unitTypes = listOf("Sword")
        blocked.prerequisites = listOf(root.name)
        val alternative = game.createUnitPromotion("[+10000] maximum hit points")
        alternative.unitTypes = listOf("Sword")
        val constants = game.ruleset.modOptions.constants
        val oldChoice = constants.promotionChoiceLikeVp
        val oldPlague = constants.plagueLikeVp
        val oldHp = constants.unitMaxHitPointsLikeVp
        try {
            constants.promotionChoiceLikeVp = true
            constants.plagueLikeVp = true
            constants.unitMaxHitPointsLikeVp = true
            unit.promotions.vpBlockedPromotions.add(blocked.name)
            unit.promotions.XP = 10
            PromotionAi.promote(unit, Random(7))
            assertTrue(alternative.name in unit.promotions.promotions)
            assertFalse(root.name in unit.promotions.promotions)
            assertEquals(0, unit.promotions.XP)
        } finally {
            constants.promotionChoiceLikeVp = oldChoice
            constants.plagueLikeVp = oldPlague
            constants.unitMaxHitPointsLikeVp = oldHp
        }
    }

    @Test(timeout = 3000)
    fun `both selectors respect stronger plague and work rate refusals without mutating other plagues`() {
        for (selector in listOf(false, true)) {
            val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
            game.makeHexagonalMap(2)
            val civ = game.addCiv()
            val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
            val strong = game.createUnitPromotion("VP plague ID [1] priority [2] duration [5]")
            val weak = game.createUnitPromotion("VP plague ID [2] priority [0] duration [5]")
            val refused = game.createUnitPromotion("[+1000000] maximum hit points", "VP plague ID [1] priority [1] duration [5]")
            val cannotWork = game.createUnitPromotion("[+1000000] maximum hit points", "VP plague ID [3] priority [1] duration [5]",
                "Can build [All] improvements at a [-50]% rate")
            val wouldReplaceWeak = game.createUnitPromotion("[+1] maximum hit points", "VP plague ID [2] priority [1] duration [5]")
            val alternative = game.createUnitPromotion("[+10000] maximum hit points")
            for (promotion in listOf(refused, cannotWork, wouldReplaceWeak, alternative)) promotion.unitTypes = listOf("Sword")
            val constants = game.ruleset.modOptions.constants
            val oldChoice = constants.promotionChoiceLikeVp
            val oldPlague = constants.plagueLikeVp
            val oldHp = constants.unitMaxHitPointsLikeVp
            try {
                constants.promotionChoiceLikeVp = selector
                constants.plagueLikeVp = true
                constants.unitMaxHitPointsLikeVp = true
                unit.promotions.addPromotion(strong.name, isFree = true)
                unit.promotions.addPromotion(weak.name, isFree = true)
                unit.promotions.XP = 10
                PromotionAi.promote(unit, Random(7))
                assertTrue(alternative.name in unit.promotions.promotions)
                assertTrue("checking a stronger plague must not remove a weaker one", weak.name in unit.promotions.promotions)
                assertTrue(strong.name in unit.promotions.promotions)
                assertFalse(refused.name in unit.promotions.promotions)
                assertFalse(cannotWork.name in unit.promotions.promotions)
                assertEquals(0, unit.promotions.XP)
            } finally {
                constants.promotionChoiceLikeVp = oldChoice
                constants.plagueLikeVp = oldPlague
                constants.unitMaxHitPointsLikeVp = oldHp
            }
        }
    }

    @Test
    fun `plague switch off leaves blocked names selectable for either selector`() {
        for (selector in listOf(false, true)) {
            val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
            game.makeHexagonalMap(2)
            val civ = game.addCiv()
            val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
            val promotion = game.createUnitPromotion("[+10000] maximum hit points")
            promotion.unitTypes = listOf("Sword")
            val constants = game.ruleset.modOptions.constants
            val oldChoice = constants.promotionChoiceLikeVp
            val oldPlague = constants.plagueLikeVp
            val oldHp = constants.unitMaxHitPointsLikeVp
            try {
                constants.promotionChoiceLikeVp = selector
                constants.plagueLikeVp = false
                constants.unitMaxHitPointsLikeVp = true
                unit.promotions.vpBlockedPromotions.add(promotion.name)
                unit.promotions.XP = 10
                PromotionAi.promote(unit, Random(7))
                assertTrue(promotion.name in unit.promotions.promotions)
                assertEquals(0, unit.promotions.XP)
            } finally {
                constants.promotionChoiceLikeVp = oldChoice
                constants.plagueLikeVp = oldPlague
                constants.unitMaxHitPointsLikeVp = oldHp
            }
        }
    }

    @Test
    fun `real choices use map seed turn coordinates and untranslated name`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(4)
        val civ = game.addCiv()
        val first = game.createUnitPromotion("[+10000] maximum hit points")
        val second = game.createUnitPromotion("[+10000] maximum hit points")
        first.unitTypes = listOf("Sword")
        second.unitTypes = listOf("Sword")
        val constants = game.ruleset.modOptions.constants
        val oldChoice = constants.promotionChoiceLikeVp
        val oldHp = constants.unitMaxHitPointsLikeVp
        val zero = object : Random() { override fun nextBits(bitCount: Int) = 0 }
        val outcomes = mutableSetOf<String>()
        try {
            constants.promotionChoiceLikeVp = true
            constants.unitMaxHitPointsLikeVp = true
            for (i in 0 until 12) {
                game.tileMap.mapParameters.seed = 0x1234567800000000L + i
                game.gameInfo.turns = 17 + i
                val tile = game.getTile(HexCoord(-1 - i % 2, -1 + i % 2))
                val unit = game.addUnit("Swordsman", civ, tile)
                val value = PromotionAi.promotionValue(unit, first, zero)
                assertTrue(value > 0)
                val x = tile.position.x.toInt()
                val y = tile.position.y.toInt()
                val seed = game.tileMap.mapParameters.seed.toUInt()
                val drawA = promotionDraw(seed, game.gameInfo.turns, x, y, promotionNameNumber(first.name), value)
                val drawB = promotionDraw(seed, game.gameInfo.turns, x, y, promotionNameNumber(second.name), value)
                val expected = if (drawA >= drawB) first.name else second.name
                unit.promotions.XP = 10
                PromotionAi.promote(unit, object : Random() { override fun nextBits(bitCount: Int): Int = error("legacy stream") })
                assertTrue(expected in unit.promotions.promotions)
                outcomes.add(expected)
                unit.destroy()
            }
            assertEquals(setOf(first.name, second.name), outcomes)
        } finally {
            constants.promotionChoiceLikeVp = oldChoice
            constants.unitMaxHitPointsLikeVp = oldHp
        }
    }

    @Test
    fun `paid promotion count discounts root choices on the next selection`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
        val root = game.createUnitPromotion("[+10000] maximum hit points")
        val branch = game.createUnitPromotion("[+10000] maximum hit points")
        root.unitTypes = listOf("Sword")
        branch.unitTypes = listOf("Sword")
        branch.prerequisites = listOf("Drill I")
        unit.promotions.addPromotion("Drill I", isFree = true)
        unit.promotions.numberOfPromotions = 1
        unit.promotions.XP = unit.promotions.xpForNextPromotion()
        val constants = game.ruleset.modOptions.constants
        val oldChoice = constants.promotionChoiceLikeVp
        val oldHp = constants.unitMaxHitPointsLikeVp
        try {
            constants.promotionChoiceLikeVp = true
            constants.unitMaxHitPointsLikeVp = true
            val value = PromotionAi.promotionValue(unit, root, object : Random() { override fun nextBits(bitCount: Int) = 0 })
            val seed = (1L..100L).first { s ->
                promotionDraw(s.toUInt(), 0, 0, 0, promotionNameNumber(root.name), value) >=
                    promotionDraw(s.toUInt(), 0, 0, 0, promotionNameNumber(branch.name), value)
            }
            game.tileMap.mapParameters.seed = seed
            PromotionAi.promote(unit, Random(3))
            assertTrue("level 2 root has at most two thirds of the branch's minimum", branch.name in unit.promotions.promotions)
            assertFalse(root.name in unit.promotions.promotions)
        } finally {
            constants.promotionChoiceLikeVp = oldChoice
            constants.unitMaxHitPointsLikeVp = oldHp
        }
    }

    @Test
    fun `human auto promotion honors off and enabled settings while AI promotes`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val human = game.addCiv(isPlayer = true)
        val ai = game.addCiv()
        val humanUnit = game.addUnit("Swordsman", human, game.getTile(HexCoord(0, 0)))
        val aiUnit = game.addUnit("Swordsman", ai, game.getTile(HexCoord(1, 0)))
        humanUnit.promotions.XP = 10
        aiUnit.promotions.XP = 10
        val constants = game.ruleset.modOptions.constants
        val previous = constants.promotionChoiceLikeVp
        val settings = UncivGame.Current.settings
        val previousSetting = settings.automaticPromotions
        try {
            constants.promotionChoiceLikeVp = true
            settings.automaticPromotions = GameSettings.AutomaticPromotions.Off
            NextTurnAutomation.applyPromotions(GameView(game.gameInfo, human).getMapUnitView(humanUnit))
            assertEquals(10, humanUnit.promotions.XP)
            PromotionAi.promoteUnits(ai)
            assertEquals(0, aiUnit.promotions.XP)
            settings.automaticPromotions = GameSettings.AutomaticPromotions.ForAutomatedUnits
            NextTurnAutomation.applyPromotions(GameView(game.gameInfo, human).getMapUnitView(humanUnit))
            assertEquals(0, humanUnit.promotions.XP)
        } finally {
            constants.promotionChoiceLikeVp = previous
            settings.automaticPromotions = previousSetting
        }
    }

    @Test
    fun `real unit reselects after acquiring a promotion without reading legacy random`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        val unit = game.addUnit("Swordsman", civ, game.getTile(HexCoord(0, 0)))
        val first = game.createUnitPromotion("[+10000] maximum hit points")
        first.unitTypes = listOf(unit.type.name)
        val second = game.createUnitPromotion("[+10000] maximum hit points")
        second.unitTypes = listOf(unit.type.name)
        second.prerequisites = listOf(first.name)
        unit.promotions.XP = unit.promotions.xpForNextNPromotions(2)
        val constants = game.ruleset.modOptions.constants
        val oldChoice = constants.promotionChoiceLikeVp
        val oldHp = constants.unitMaxHitPointsLikeVp
        try {
            constants.promotionChoiceLikeVp = true
            constants.unitMaxHitPointsLikeVp = true
            PromotionAi.promote(unit, object : Random() { override fun nextBits(bitCount: Int): Int = error("legacy random used") })
            assertTrue(first.name in unit.promotions.promotions)
            assertTrue(second.name in unit.promotions.promotions)
            assertEquals(0, unit.promotions.XP)
        } finally {
            constants.promotionChoiceLikeVp = oldChoice
            constants.unitMaxHitPointsLikeVp = oldHp
        }
    }
}
