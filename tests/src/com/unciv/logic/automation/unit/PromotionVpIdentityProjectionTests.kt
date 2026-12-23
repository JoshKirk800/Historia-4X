package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.models.ruleset.unit.VpPromotionIdentity
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The columns of VP's UnitPromotions that Historia has no effect for, read from the generator's identity metadata (`python -m rulegen vpidentity`):
 * a zero is only known for an identified object whose Vox Populi rows are all zero there.
 */
@RunWith(GdxTestRunner::class)
class PromotionVpIdentityProjectionTests {
    private lateinit var game: TestGame
    private lateinit var unit: MapUnit

    /** field -> sets the column of that name on an identity */
    private val columns: Map<String, VpPromotionIdentity.() -> Unit> = mapOf(
        "healOnPillage" to { healOnPillage = 1 },
        "roughFromPercent" to { roughFromPercent = 10 },
        "reconChange" to { reconChange = 2 },
        "extraXpOnKill" to { extraXpOnKill = 5 },
        "goodyHutYieldBonus" to { goodyHutYieldBonus = 25 },
        "rangedDefenseMod" to { rangedDefenseMod = 25 },
        "minEffectiveHealth" to { minEffectiveHealth = 100 },
        "requiresLeadership" to { requiresLeadership = 1 },
    )
    private val booleans = setOf("healOnPillage", "requiresLeadership", "isConditionalPromotion")

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        unit.baseUnit.vpCombatClass = "UNITCOMBAT_MELEE"
        unit.baseUnit.vpFreePromotions = arrayListOf()
        unit.civ.nation.vpTraitPromotions = arrayListOf()
    }

    private fun identity(type: String, set: VpPromotionIdentity.() -> Unit = {}) = VpPromotionIdentity().apply { this.type = type; set() }

    private fun promotion(vararg types: VpPromotionIdentity): Promotion =
        game.createUnitPromotion("[+10]% Strength").also { it.vpTypes = arrayListOf(*types) }

    private fun candidate(field: String, promotion: Promotion) = PromotionVpIdentityProjectors.projectors.getValue(field).candidate(unit, promotion)
    private fun own(field: String) = PromotionVpIdentityProjectors.projectors.getValue(field).own(unit)

    private fun zero(field: String): Any = if (field in booleans) false else 0

    @Test
    fun `an identified promotion with no value projects a zero in every column and its coverage`() {
        val promotion = promotion(identity("PROMOTION_ACCURACY_1"))
        for ((field, projector) in PromotionVpIdentityProjectors.projectors) {
            if (field.startsWith("own")) continue
            assertEquals(field, PromotionProjection.Value(zero(field)), projector.candidate(unit, promotion))
            assertEquals(field, PromotionProjection.Value(Unit), projector.candidateCoverage(promotion))
        }
    }

    @Test
    fun `a value in a column is unprojectable for that column only and names the type and amount`() {
        val reasons = mapOf("healOnPillage" to "V:CvUnit.cpp:10388", "roughFromPercent" to "V:CvUnit.cpp:28222", "reconChange" to "V:CvUnit.cpp:28171",
            "extraXpOnKill" to "V:CvPlayer.cpp:18412", "goodyHutYieldBonus" to "V:CvPlayer.cpp:12474", "rangedDefenseMod" to "opponent's unit type",
            "minEffectiveHealth" to "V:CvUnit.cpp:27795", "requiresLeadership" to "V:CvUnit.cpp:27795")
        for ((column, set) in columns) {
            val promotion = promotion(identity("PROMOTION_X", set))
            // the derived conditional flag follows both of its sources
            val expected = setOf(column) + if (column == "minEffectiveHealth" || column == "requiresLeadership") setOf("isConditionalPromotion") else emptySet()
            for ((field, projector) in PromotionVpIdentityProjectors.projectors) {
                if (field.startsWith("own")) continue
                val result = projector.candidate(unit, promotion)
                if (field in expected) {
                    assertTrue("$column -> $field: $result", result is PromotionProjection.Unprojectable)
                    val reason = (result as PromotionProjection.Unprojectable).reason
                    assertTrue(reason, "PROMOTION_X" in reason && reasons.getValue(column) in reason)
                    assertTrue(field, projector.candidateCoverage(promotion) is PromotionProjection.Unprojectable)
                } else assertEquals("$column -> $field", PromotionProjection.Value(zero(field)), result)
            }
        }
    }

    @Test
    fun `a promotion that is not identified is unprojectable in every column and never zero`() {
        val promotion = game.createUnitPromotion("[+10]% Strength")
        assertEquals(null, promotion.vpTypes)
        for ((field, projector) in PromotionVpIdentityProjectors.projectors) {
            if (field.startsWith("own")) continue
            val result = projector.candidate(unit, promotion)
            assertTrue("$field: $result", result is PromotionProjection.Unprojectable && "no Vox Populi promotion identity" in result.reason)
            assertTrue(field, projector.candidateCoverage(promotion) is PromotionProjection.Unprojectable)
        }
    }

    @Test
    fun `every type of a promotion counts, so one valued type among zeros is a value`() {
        assertEquals(PromotionProjection.Value(0), candidate("roughFromPercent", promotion(identity("PROMOTION_A"), identity("PROMOTION_B"))))
        val result = candidate("roughFromPercent", promotion(identity("PROMOTION_A"), identity("PROMOTION_B") { roughFromPercent = 10 }))
        assertTrue("$result", result is PromotionProjection.Unprojectable && "PROMOTION_B" in result.reason)
    }

    @Test
    fun `the conditional flag is minimum health above zero or a leadership requirement, not either alone at zero`() {
        assertEquals(PromotionProjection.Value(false), candidate("isConditionalPromotion", promotion(identity("PROMOTION_A") { rangedDefenseMod = 25 })))
        assertTrue(candidate("isConditionalPromotion", promotion(identity("PROMOTION_A") { minEffectiveHealth = 1 })) is PromotionProjection.Unprojectable)
        assertTrue(candidate("isConditionalPromotion", promotion(identity("PROMOTION_A") { requiresLeadership = 1 })) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `own side is zero when every source of the unit is identified with no value`() {
        assertEquals(PromotionProjection.Value(0), own("roughFromPercent"))
        assertEquals(PromotionProjection.Value(false), own("healOnPillage"))
        assertEquals(PromotionProjection.Value(0), PromotionProjectionCoverage.projectors.getValue("ownRoughFromPercent").own(unit))
        assertEquals(PromotionProjection.Value(false), PromotionProjectionCoverage.projectors.getValue("ownHealOnPillage").own(unit))
        unit.baseUnit.vpFreePromotions = arrayListOf(identity("PROMOTION_BRUTE_FORCE"))
        unit.civ.nation.vpTraitPromotions = arrayListOf(identity("PROMOTION_SENTRY") { unitCombats = arrayListOf("UNITCOMBAT_MELEE") })
        val held = promotion(identity("PROMOTION_ACCURACY_1"))
        unit.promotions.addPromotion(held.name, isFree = true)
        assertEquals(PromotionProjection.Value(0), own("roughFromPercent"))
    }

    @Test
    fun `own side is unprojectable for a value in a held promotion, a free promotion or a trait, naming the source`() {
        val held = promotion(identity("PROMOTION_WOODSMAN") { roughFromPercent = 10 })
        unit.promotions.addPromotion(held.name, isFree = true)
        val fromHeld = own("roughFromPercent") as PromotionProjection.Unprojectable
        assertTrue(fromHeld.reason, held.name in fromHeld.reason && "PROMOTION_WOODSMAN" in fromHeld.reason)
        // the other columns of the same sources are unaffected
        assertEquals(PromotionProjection.Value(false), own("healOnPillage"))
        unit.promotions.promotions.clear()

        unit.baseUnit.vpFreePromotions = arrayListOf(identity("PROMOTION_WOODSMAN") { roughFromPercent = 10 })
        val fromFree = own("roughFromPercent") as PromotionProjection.Unprojectable
        assertTrue(fromFree.reason, "Warrior (free)" in fromFree.reason)
        unit.baseUnit.vpFreePromotions = arrayListOf()

        unit.civ.nation.vpTraitPromotions = arrayListOf(identity("PROMOTION_WOODSMAN") { roughFromPercent = 10 })
        val fromTrait = own("roughFromPercent") as PromotionProjection.Unprojectable
        assertTrue(fromTrait.reason, "(trait)" in fromTrait.reason)
    }

    @Test
    fun `own side is unprojectable when a source of the unit is not identified`() {
        val unidentified = game.createUnitPromotion("[+10]% Strength")
        unit.promotions.addPromotion(unidentified.name, isFree = true)
        assertTrue(own("roughFromPercent") is PromotionProjection.Unprojectable)
        unit.promotions.promotions.clear()
        assertEquals(PromotionProjection.Value(0), own("roughFromPercent"))

        unit.baseUnit.vpFreePromotions = null
        assertTrue(own("roughFromPercent") is PromotionProjection.Unprojectable)
        unit.baseUnit.vpFreePromotions = arrayListOf()

        unit.civ.nation.vpTraitPromotions = null
        assertTrue(own("roughFromPercent") is PromotionProjection.Unprojectable)
    }

    @Test
    fun `a trait promotion reaches the units of its combat classes only, and every unit when it names none`() {
        val woodsman = identity("PROMOTION_WOODSMAN") { roughFromPercent = 10; unitCombats = arrayListOf("UNITCOMBAT_ARCHER") }
        unit.civ.nation.vpTraitPromotions = arrayListOf(woodsman)
        assertEquals(PromotionProjection.Value(0), own("roughFromPercent"))
        woodsman.unitCombats = arrayListOf("UNITCOMBAT_ARCHER", "UNITCOMBAT_MELEE")
        assertTrue(own("roughFromPercent") is PromotionProjection.Unprojectable)
        woodsman.unitCombats = arrayListOf()
        assertTrue(own("roughFromPercent") is PromotionProjection.Unprojectable)
        // a combat class that VP does not give the unit means no restricted entry can be placed
        woodsman.unitCombats = arrayListOf("UNITCOMBAT_ARCHER")
        unit.baseUnit.vpCombatClass = "NO_VP_COMBAT_CLASS"
        assertEquals(PromotionProjection.Value(0), own("roughFromPercent"))
        for (unverified in listOf(null, "NO_VP_COUNTERPART")) {
            unit.baseUnit.vpCombatClass = unverified
            val result = own("roughFromPercent")
            assertTrue("$unverified: $result", result is PromotionProjection.Unprojectable && "combat class" in result.reason)
        }
    }

    @Test
    fun `the checked in metadata marks the Iroquois trait and Denmark's longboats and no other civilization`() {
        val ruleset = game.ruleset
        var column = 0
        fun owned(civName: String, unitName: String): MapUnit {
            val civ = game.addCiv(ruleset.nations.getValue(civName))
            val tile = game.tileMap.tileList[++column]
            if (ruleset.units.getValue(unitName).isWaterUnit) game.setTileTerrain(tile.position, "Coast")
            return game.addUnit(unitName, civ, tile)
        }
        fun ownOf(subject: MapUnit, field: String) = PromotionVpIdentityProjectors.projectors.getValue(field).own(subject)

        assertEquals(PromotionProjection.Value(0), ownOf(owned("America", "Warrior"), "roughFromPercent"))
        val iroquois = ownOf(owned("Iroquois", "Warrior"), "roughFromPercent")
        assertTrue("$iroquois", iroquois is PromotionProjection.Unprojectable && "PROMOTION_WOODSMAN" in iroquois.reason && "(trait)" in iroquois.reason)
        assertEquals(PromotionProjection.Value(false), ownOf(owned("Denmark", "Warrior"), "healOnPillage"))
        val longboat = ownOf(owned("Denmark", "Trireme"), "healOnPillage")
        assertTrue("$longboat", longboat is PromotionProjection.Unprojectable && "PROMOTION_LONGBOAT" in longboat.reason)
        assertEquals(PromotionProjection.Value(false), ownOf(owned("America", "Trireme"), "healOnPillage"))
    }

    @Test
    fun `the checked in promotions are identified exactly where the generator verified them`() {
        val promotions = game.ruleset.unitPromotions
        assertEquals(listOf(10), promotions.getValue("Woodsman").vpTypes!!.map { it.roughFromPercent })
        assertEquals(listOf(25), promotions.getValue("Cover I").vpTypes!!.map { it.rangedDefenseMod })
        assertEquals(PromotionProjection.Value(0), candidate("roughFromPercent", promotions.getValue("Barrage I")))
        assertTrue(candidate("roughFromPercent", promotions.getValue("Woodsman")) is PromotionProjection.Unprojectable)
        // BNW UnitPromotions.Type identifies Charge even though VP renamed that row.
        assertEquals(listOf("PROMOTION_CHARGE"), promotions.getValue("Charge").vpTypes!!.map { it.type })
        assertEquals(PromotionProjection.Value(0), candidate("extraXpOnKill", promotions.getValue("Charge")))
        assertEquals(listOf("PROMOTION_BOARDED_1"), promotions.getValue("Boarded I").vpTypes!!.map { it.type })
        assertEquals(listOf("PROMOTION_FOREIGN_LANDS", "PROMOTION_FREE_PILLAGE_MOVES"),
            promotions.getValue("Pictish Courage").vpTypes!!.map { it.type })
        // VP's Fountain promotion uses a different ownership condition and healing effect.
        assertEquals(null, promotions.getValue("Rejuvenation").vpTypes)
        // No VP identity has been established for the barbarian-only synthetic rule.
        assertEquals(null, promotions.getValue("Unable to pillage tiles").vpTypes)
        assertTrue(candidate("extraXpOnKill", promotions.getValue("Unable to pillage tiles")) is PromotionProjection.Unprojectable)
        // VP Unit_FreePromotions for UNIT_BARBARIAN_SPEARMAN is formation, not the unrelated Skirmisher's ranged promotions.
        assertEquals(listOf("PROMOTION_FORMATION_1"), game.ruleset.units.getValue("Marauder").vpFreePromotions!!.map { it.type })
    }
}
