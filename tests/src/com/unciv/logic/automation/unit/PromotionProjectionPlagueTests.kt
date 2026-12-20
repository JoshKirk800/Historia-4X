package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.VpPlagueFixture
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.BaseTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(BaseTestRunner::class)
class PromotionProjectionPlagueTests {
    @Test
    fun `real plague rows and blocker sets follow candidate order and switches`() {
        val game = VpPlagueFixture.game()
        val unit = VpPlagueFixture.World(game).unit("Warrior")
        val constants = game.ruleset.modOptions.constants
        val old = constants.plagueLikeVp
        try {
            val plagues = PromotionProjectionCoverage.projectors.getValue("plagueApplyChances")
            val blocks = PromotionProjectionCoverage.projectors.getValue("blockedPromotionCount")
            fun candidate(field: PromotionFieldProjector<*>, name: String) =
                (field.candidate(unit, game.ruleset.unitPromotions.getValue(name)) as PromotionProjection.Value<*>).value
            constants.plagueLikeVp = true
            for (name in listOf(VpPlagueFixture.boardingParty1, VpPlagueFixture.boardingParty3,
                VpPlagueFixture.concussiveHit, VpPlagueFixture.maim))
                assertEquals(name, listOf(100), candidate(plagues, name))
            assertEquals(listOf(100, 100), candidate(plagues, VpPlagueFixture.greekFire))
            for (name in listOf(VpPlagueFixture.boardingParty2, VpPlagueFixture.indomitable, VpPlagueFixture.riachuelo))
                assertEquals(name, 2, candidate(blocks, name))
            assertEquals(1, candidate(blocks, VpPlagueFixture.statueOfZeus))
            val mixed = VpPlagueFixture.promotion(game, "Mixed", "Blocks VP promotion [Mixed]",
                "Blocks VP promotion [Dazed]", "Blocks VP promotion [Dazed]",
                "Inflicts VP plague [Dazed] on [Land] units with a [30]% chance <when attacking>",
                "Inflicts VP plague [On Fire] on [Water] units with a [70]% chance <when defending>")
            assertEquals(2, (blocks.candidate(unit, mixed) as PromotionProjection.Value<*>).value)
            assertEquals(listOf(30, 70), (plagues.candidate(unit, mixed) as PromotionProjection.Value<*>).value)
            constants.plagueLikeVp = false
            assertEquals(emptyList<Int>(), (plagues.candidate(unit, mixed) as PromotionProjection.Value<*>).value)
            assertEquals(0, (blocks.candidate(unit, mixed) as PromotionProjection.Value<*>).value)
            assertTrue(plagues.candidateCoverage(mixed) is PromotionProjection.Value)
            assertTrue(blocks.candidateCoverage(mixed) is PromotionProjection.Value)
        } finally { constants.plagueLikeVp = old }
    }

    @Test
    fun `plague rejects unsupported conditions and malformed chance even when switched off`() {
        val game = VpPlagueFixture.game()
        val unit = VpPlagueFixture.World(game).unit("Warrior")
        val constants = game.ruleset.modOptions.constants
        val old = constants.plagueLikeVp
        try {
            constants.plagueLikeVp = false
            val plagues = PromotionProjectionCoverage.projectors.getValue("plagueApplyChances")
            val blocks = PromotionProjectionCoverage.projectors.getValue("blockedPromotionCount")
            val conditional = game.createUnitPromotion("Inflicts VP plague [Dazed] on [Land] units with a [100]% chance <when defending> <in friendly territory>")
            val invalid = game.createUnitPromotion("Inflicts VP plague [Dazed] on [Land] units with a [bad]% chance")
            val filter = game.createUnitPromotion("Inflicts VP plague [Dazed] on [Melee] units with a [100]% chance")
            val duplicate = game.createUnitPromotion("Inflicts VP plague [Dazed] on [Land] units with a [100]% chance <when attacking> <when attacking>")
            val blankPlague = game.createUnitPromotion("Inflicts VP plague [ ] on [Land] units with a [100]% chance")
            val blankBlocker = game.createUnitPromotion("Blocks VP promotion [ ]")
            val blocker = game.createUnitPromotion("Blocks VP promotion [Dazed] <when attacking>")
            val missing = game.createUnitPromotion("Blocks VP promotion [No Such Promotion]")
            assertTrue((blocks.candidate(unit, missing) as PromotionProjection.Unprojectable).reason.contains("No Such Promotion"))
            assertTrue(blocks.own(unit) is PromotionProjection.Unprojectable)
            assertTrue(plagues.own(unit) is PromotionProjection.Unprojectable)
            for ((field, promotion) in listOf(plagues to conditional, plagues to invalid, plagues to filter,
                plagues to duplicate, plagues to blankPlague, blocks to blankBlocker, blocks to blocker)) {
                assertTrue(field.candidate(unit, promotion) is PromotionProjection.Unprojectable)
                assertTrue(field.candidateCoverage(promotion) is PromotionProjection.Unprojectable)
            }
        } finally { constants.plagueLikeVp = old }
    }

    @Test
    fun `splash and on kill damage project candidate and owned non civilization totals with separate switches`() {
        val game = VpPlagueFixture.game()
        val civ = game.addCiv("[99] splash damage from VP promotion", "[99] AOE damage on kill from VP promotion")
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[5] splash damage from VP promotion", "[10] AOE damage on kill from VP promotion")
        val second = game.createUnitPromotion("[10] splash damage from VP promotion", "[15] AOE damage on kill from VP promotion")
        unit.promotions.addPromotion(promotion.name, true)
        unit.promotions.addPromotion(second.name, true)
        val constants = game.ruleset.modOptions.constants
        val oldSplash = constants.splashDamageLikeVp
        val oldAoe = constants.aoeDamageOnKillLikeVp
        try {
            val splash = PromotionProjectionCoverage.projectors.getValue("splashDamage")
            val ownSplash = PromotionProjectionCoverage.projectors.getValue("ownSplashDamage")
            val aoe = PromotionProjectionCoverage.projectors.getValue("aoeDamageOnKill")
            for (onSplash in listOf(false, true)) for (onAoe in listOf(false, true)) {
                constants.splashDamageLikeVp = onSplash
                constants.aoeDamageOnKillLikeVp = onAoe
                assertEquals(if (onSplash) 5 else 0, (splash.candidate(unit, promotion) as PromotionProjection.Value<*>).value)
                assertEquals(if (onSplash) 15 else 0, (ownSplash.own(unit) as PromotionProjection.Value<*>).value)
                assertEquals(if (onAoe) 10 else 0, (aoe.candidate(unit, promotion) as PromotionProjection.Value<*>).value)
                assertEquals(if (onAoe) 25 else 0, (aoe.own(unit) as PromotionProjection.Value<*>).value)
            }
            val bad: Promotion = game.createUnitPromotion("[5] splash damage from VP promotion <when attacking>")
            assertTrue(splash.candidate(unit, bad) is PromotionProjection.Unprojectable)
            assertTrue(splash.candidateCoverage(bad) is PromotionProjection.Unprojectable)
        } finally {
            constants.splashDamageLikeVp = oldSplash
            constants.aoeDamageOnKillLikeVp = oldAoe
        }
    }
}
