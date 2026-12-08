package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.GlobalUniques
import com.unciv.models.ruleset.Ruleset
import com.unciv.models.ruleset.ai.Flavor
import com.unciv.models.ruleset.ai.PromotionAiDef
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionProjectionTests {
    @Test
    fun `context reads raw personality health option and strategy from the unit`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val flavors = listOf(Flavor.Offense, Flavor.Defense, Flavor.CityDefense, Flavor.Ranged, Flavor.Mobile,
            Flavor.Recon, Flavor.Naval, Flavor.NavalRecon, Flavor.Air, Flavor.Antiair)
        val names = listOf("offense", "defense", "cityDefense", "ranged", "mobile", "recon", "naval", "navalRecon", "air", "antiAir")
        for ((index, flavor) in flavors.withIndex()) civ.ai.setPersonalityFlavor(flavor, index * 3)
        civ.ai.militaryStrategies["MILITARYAISTRATEGY_NEED_AIR"] = 0
        game.gameInfo.tileMap.mapParameters.noRuins = true
        unit.health = 63
        unit.damageTakenLastTurn = 64
        unit.promotions.numberOfPromotions = 3
        val result = PromotionContextProjector.project(unit)
        for ((index, name) in names.withIndex()) assertEquals(index * 3, (result[name] as PromotionProjection.Value<*>).value)
        assertEquals(37, (result["damage"] as PromotionProjection.Value<*>).value)
        assertEquals(100, (result["maxHitPoints"] as PromotionProjection.Value<*>).value)
        assertEquals(4, (result["level"] as PromotionProjection.Value<*>).value)
        assertEquals(true, (result["needAir"] as PromotionProjection.Value<*>).value)
        assertEquals(false, (result["goodyHutsEnabled"] as PromotionProjection.Value<*>).value)
        val prediction = result["playerUnits.isProjectedToDieNextTurn"] as PromotionProjection.Unprojectable
        assertTrue(prediction.reason.contains("Owner records"))
        assertTrue((result["baseMoves"] as PromotionProjection.Unprojectable).reason.contains("baseMoves"))
        val coverage = PromotionProjectionCoverage.reportContext(unit)
        assertEquals(result.size, coverage.size)
        assertEquals(22, coverage.count { it.result is PromotionProjection.Value })
    }

    @Test
    fun `base movement is not replaced with current maximum movement`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val before = unit.getMaxMovement()
        unit.promotions.addPromotion(game.createUnitPromotion("[+1] Movement").name, isFree = true)
        assertEquals(before + 1, unit.getMaxMovement())
        assertTrue(PromotionContextProjector.project(unit)["baseMoves"] is PromotionProjection.Unprojectable)
    }

    @Test
    fun `health context follows enabled maximum hit point effects`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val constants = game.ruleset.modOptions.constants
        val previous = constants.unitMaxHitPointsLikeVp
        try {
            constants.unitMaxHitPointsLikeVp = true
            val civ = game.addCiv()
            val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
            unit.promotions.addPromotion(game.createUnitPromotion("[+25] maximum hit points").name, isFree = true)
            unit.health = 100
            val context = PromotionContextProjector.project(unit)
            assertEquals(125, (context["maxHitPoints"] as PromotionProjection.Value<*>).value)
            assertEquals(25, (context["damage"] as PromotionProjection.Value<*>).value)
        } finally {
            constants.unitMaxHitPointsLikeVp = previous
        }
    }

    @Test
    fun `context combines owned air effects once and rejects conditional effects`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv("[+40]% chance to intercept air attacks", "[+4] Air Interception Range",
            "[+50]% Damage when intercepting", "[+60]% Strength when performing Air Sweep", "Gains XP from scouting")
        val type = game.createUnitType()
        val base = game.createBaseUnit(type.name, "[+10]% chance to intercept air attacks")
        base.movement = 2
        base.strength = 10
        base.interceptRange = 3
        val unit = game.addUnit(base.name, civ, game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[+15]% chance to intercept air attacks", "[+2] Air Interception Range",
            "[+8]% Damage when intercepting", "[+9]% Strength when performing Air Sweep", "Gains XP from scouting")
        unit.promotions.addPromotion(promotion.name, isFree = true)
        val context = PromotionContextProjector.project(unit)
        assertEquals(true, (context["gainsXpFromScouting"] as PromotionProjection.Value<*>).value)
        assertEquals(8, (context["ownInterceptionCombatModifier"] as PromotionProjection.Value<*>).value)
        assertEquals(9, (context["ownAirSweepCombatModifier"] as PromotionProjection.Value<*>).value)
        assertEquals(25, (context["ownInterceptChance"] as PromotionProjection.Value<*>).value)
        assertEquals(6, (context["ownExtraAirInterceptRange"] as PromotionProjection.Value<*>).value)
        assertEquals(9, (context["airInterceptRange"] as PromotionProjection.Value<*>).value)
        val scoutWithoutAbility = game.addUnit(base.name, civ, game.getTile(1, 0))
        assertEquals(false, (PromotionContextProjector.project(scoutWithoutAbility)["gainsXpFromScouting"]
            as PromotionProjection.Value<*>).value)
        val conditional = game.createUnitPromotion("[+10]% chance to intercept air attacks <when attacking>",
            "Gains XP from scouting <when attacking>")
        unit.promotions.addPromotion(conditional.name, isFree = true)
        val conditioned = PromotionContextProjector.project(unit)
        assertTrue(conditioned["ownInterceptChance"] is PromotionProjection.Unprojectable)
        assertTrue(conditioned["gainsXpFromScouting"] is PromotionProjection.Unprojectable)
        assertTrue(PromotionProjectionCoverage.reportContext(unit).single { it.field == "ownInterceptChance" }.result
            is PromotionProjection.Unprojectable)
    }

    @Test
    fun `invalid owned air amount is unprojectable`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val base = game.createBaseUnit(game.createUnitType().name, "[invalid]% chance to intercept air attacks")
        base.movement = 2
        base.strength = 10
        val unit = game.addUnit(base.name, civ, game.getTile(0, 0))
        assertTrue(PromotionContextProjector.project(unit)["ownInterceptChance"] is PromotionProjection.Unprojectable)
    }

    @Test
    fun `context reads plot war rather than war anywhere`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        val enemy = game.addCiv()
        civ.diplomacyFunctions.makeCivilizationsMeet(enemy)
        civ.getDiplomacyManager(enemy)!!.declareWar()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        fun atWar() = (PromotionContextProjector.project(unit)["plotOwnerAtWar"] as PromotionProjection.Value<*>).value
        assertEquals(false, atWar())
        val city = game.addCity(enemy, game.getTile(2, 0))
        unit.currentTile.setOwningCity(city)
        assertEquals(true, atWar())
    }

    @Test
    fun `real ruleset coverage matches independent JSON census`() {
        // Generated by logs/promotion-projection-l1-check.py, independently from the Kotlin registry.
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val report = PromotionProjectionCoverage.report(game.ruleset)
        assertEquals(170, report.size)
        assertEquals(237, PromotionProjectionCoverage.fieldFamilies.size)
        assertEquals(0, report.count { it.admitted })
        assertEquals(80, report.count { row -> row.fields.single { it.field == "combatPercent" }.result is PromotionProjection.Value })
        assertEquals(40210, report.sumOf { row -> row.fields.count { it.result is PromotionProjection.Unprojectable } })
        for (field in PromotionProjectionCoverage.fieldFamilies.keys) {
            val projected = report.count { row -> row.fields.single { it.field == field }.result is PromotionProjection.Value }
            assertEquals(field, if (field == "combatPercent") 80 else 0, projected)
        }
    }

    @Test
    fun `coverage identifies missing projector instead of a zero`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.ruleset.unitPromotions.clear()
        val promotion = game.createUnitPromotion("[+10]% Strength")
        val row = PromotionProjectionCoverage.report(game.ruleset).single()
        assertEquals(promotion.name, row.identity.historiaName)
        assertTrue(row.fields.single { it.field == "combatPercent" }.result is PromotionProjection.Value)
        val missing = row.fields.single { it.field == "splashDamage" }.result as PromotionProjection.Unprojectable
        assertTrue(missing.reason.contains("splashDamage"))
        assertTrue(!row.admitted)
    }

    @Test
    fun `source order requires an explicit complete crosswalk`() {
        val names = listOf("Hill", "Grassland")
        assertTrue(resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, names, null) is PromotionProjection.Unprojectable)
        val slots = listOf(PromotionSourceIdentity("Grassland", "TERRAIN_GRASS"), null,
            PromotionSourceIdentity("Hill", "TERRAIN_HILL"))
        val resolved = resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, names, slots) as PromotionProjection.Value
        assertEquals(slots, resolved.value.slots)
        assertTrue(resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, names, slots.dropLast(1)) is PromotionProjection.Unprojectable)
        assertTrue(resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, names,
            listOf(PromotionSourceIdentity("Hill"), PromotionSourceIdentity("Grassland", "TERRAIN_GRASS")))
            is PromotionProjection.Unprojectable)
        assertTrue(resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, emptyList(), emptyList()) is PromotionProjection.Value)
        assertTrue(resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, names,
            listOf(PromotionSourceIdentity("Hill", ""), PromotionSourceIdentity("Grassland", "TERRAIN_GRASS")))
            is PromotionProjection.Unprojectable)
        assertTrue(resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, names,
            listOf(PromotionSourceIdentity("Hill", "SAME"), PromotionSourceIdentity("Grassland", "SAME")))
            is PromotionProjection.Unprojectable)
        assertTrue(resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, listOf("Hill"),
            listOf(PromotionSourceIdentity("Hill", "TERRAIN_HILL"), PromotionSourceIdentity("Hill", "TERRAIN_GRASS")))
            is PromotionProjection.Unprojectable)
        assertTrue(resolvePromotionIndexOrder(PromotionIndexFamily.TERRAIN, listOf("Hill", "Hill"),
            listOf(PromotionSourceIdentity("Hill", "TERRAIN_HILL"))) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `candidate keeps conditional metadata in original order`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val promotion = game.createUnitPromotion(
            "[+15]% Strength <vs units above half health>",
            "[+10]% Strength <when fighting in [Foreign Land] tiles>"
        )
        val effects = PromotionEffectProvenance.candidate(promotion)
        assertEquals(listOf(0, 1), effects.map { it.index })
        assertEquals(listOf(UniqueType.Strength, UniqueType.Strength), effects.map { it.template })
        assertEquals(listOf("vs units above half health"), effects[0].modifiers)
        assertEquals(listOf("when fighting in [Foreign Land] tiles"), effects[1].modifiers)
        val result = PromotionCombatPercentProjector.total(effects) as PromotionProjection.Unprojectable
        assertTrue(result.reason.contains("Conditional strength"))
    }

    @Test
    fun `unknown classified effect rejects the whole sourced total`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val promotion = game.createUnitPromotion("[+5]% Strength")
        val result = sumPromotionEffects(PromotionEffectProvenance.candidate(promotion)) {
            PromotionProjection.Unprojectable("unmapped condition")
        }
        assertEquals("unmapped condition", (result as PromotionProjection.Unprojectable).reason)
    }

    @Test
    fun `strength subtotal ignores unrelated and conditional effects and rejects malformed amounts`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val promotion = game.createUnitPromotion("[+5]% Strength", "[+2] Movement <when attacking>",
            "[+15]% Strength <vs units above half health>")
        val effects = PromotionEffectProvenance.candidate(promotion)
        val subtotal = unconditionalStrengthTotals(effects) as PromotionProjection.Value
        assertEquals(5, subtotal.value.total)
        assertTrue(unconditionalStrengthTotals(listOf(effects[0].copy(parameters = listOf("invalid"))))
            is PromotionProjection.Unprojectable)
        val separate = game.createUnitPromotion("[+5]% Strength", "[+2] Movement <when attacking>")
        assertEquals(5, (PromotionCombatPercentProjector.total(PromotionEffectProvenance.candidate(separate))
            as PromotionProjection.Value).value)
    }

    @Test
    fun `global unit and temporary status effects retain their sources`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val globalField = Ruleset::class.java.getDeclaredField("globalUniques").apply { isAccessible = true }
        (globalField.get(game.ruleset) as GlobalUniques).unitUniques.add("[+6]% Strength")
        val civ = game.addCiv()
        val base = game.createBaseUnit(game.createUnitType().name)
        base.movement = 2
        base.strength = 10
        val statusPromotion = game.createUnitPromotion("[+7]% Strength")
        val unit = game.addUnit(base.name, civ, game.getTile(0, 0))
        val status = MapUnit.UnitStatus(statusPromotion.name, 2)
        status.setTransients(unit)
        unit.statusMap[statusPromotion.name] = status
        unit.updateUniques()
        val totals = unconditionalStrengthTotals(PromotionEffectProvenance.own(unit)) as PromotionProjection.Value
        assertEquals(6, totals.value.bySource[PromotionEffectSource.GLOBAL_UNIT])
        assertEquals(7, totals.value.bySource[PromotionEffectSource.STATUS])
    }

    @Test
    fun `civilization effect keeps its policy source identity`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val policy = game.createPolicy("[+4]% Strength")
        civ.policies.adopt(policy, true)
        val base = game.createBaseUnit(game.createUnitType().name)
        base.movement = 2
        base.strength = 10
        val unit = game.addUnit(base.name, civ, game.getTile(0, 0))
        val effect = PromotionEffectProvenance.own(unit).single {
            it.source == PromotionEffectSource.CIVILIZATION && it.text == "[+4]% Strength"
        }
        assertEquals(policy.name, effect.identity.historiaName)
    }

    @Test
    fun `owned strength is decomposed without adding a legacy row`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv("[+4]% Strength")
        val type = game.createUnitType("[+3]% Strength", "[+1]% Strength")
        val base = game.createBaseUnit(type.name, "[+2]% Strength")
        base.movement = 2
        base.strength = 10
        val promotion = game.createUnitPromotion("[+5]% Strength")
        game.ruleset.ai.promotionAi.add(PromotionAiDef().apply {
            name = promotion.name
            this.type = "PROMOTION_TEST_FREE"
            openAttack = 50
        })
        val unit = game.addUnit(base.name, civ, game.getTile(0, 0))
        unit.promotions.addPromotion(promotion.name, isFree = true)
        val snapshot = PromotionEffectProvenance.own(unit)
        val totals = unconditionalStrengthTotals(snapshot) as PromotionProjection.Value
        assertEquals(15, totals.value.total)
        assertEquals(2, totals.value.bySource[PromotionEffectSource.UNIT])
        assertEquals(4, totals.value.bySource[PromotionEffectSource.UNIT_TYPE])
        assertEquals(4, totals.value.bySource[PromotionEffectSource.CIVILIZATION])
        assertEquals(5, totals.value.bySource[PromotionEffectSource.HELD_PROMOTION])
        assertTrue(snapshot.any { it.source == PromotionEffectSource.UNIT_TYPE && it.identity.historiaName == type.name })
        assertTrue(snapshot.any { it.source == PromotionEffectSource.CIVILIZATION && it.identity.historiaName == civ.nation.name })
        assertTrue(snapshot.any { it.identity.historiaName == promotion.name })
    }
}
