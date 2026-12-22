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
        assertTrue((result["level"] as PromotionProjection.Unprojectable).reason.contains("stores level separately"))
        assertEquals(true, (result["needAir"] as PromotionProjection.Value<*>).value)
        assertEquals(false, (result["goodyHutsEnabled"] as PromotionProjection.Value<*>).value)
        assertEquals(PromotionProjection.Value(listOf(true)), result["playerUnits.isProjectedToDieNextTurn"])
        assertEquals(PromotionProjection.Value(listOf(PromotionValueVpPlayerUnit(PromotionValueVpDomain.LAND, isCombatUnit = true,
            isProjectedToDieNextTurn = true))), result["playerUnits"])
        assertTrue((result["baseMoves"] as PromotionProjection.Unprojectable).reason.contains("baseMoves"))
        val coverage = PromotionProjectionCoverage.reportContext(unit)
        assertEquals(result.size, coverage.size)
        assertEquals(32, coverage.count { it.result is PromotionProjection.Value })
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
        // Generated independently from unique texts by logs/promotion-projection-l3c-check.py and logs/p6-projection-l6-census.py and logs/p6-projection-l7-census.py and logs/p6-projection-l8-census.py and logs/p6-projection-l9-census.py.
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val report = PromotionProjectionCoverage.report(game.ruleset)
        assertEquals(170, report.size)
        assertEquals(237, PromotionProjectionCoverage.fieldFamilies.size)
        assertEquals(0, report.count { it.admitted })
        val counts = mapOf("combatPercent" to 158, "instantHeal" to 170, "attackMod" to 158,
            "rangedAttackModifier" to 158, "defenseMod" to 158, "damageTakenMod" to 170,
            "maxHitPointsChange" to 170, "extraFlankPower" to 170,
            "damageReductionCityAssault" to 170, "extraAttacks" to 170, "rangeChange" to 170,
            "sameTileHealChange" to 170, "adjacentTileHealChange" to 170, "alwaysHeal" to 170,
            "flatHealRate" to 170, "healOutsideFriendly" to 170, "freePillageMoves" to 170,
            "amphib" to 170, "river" to 170, "landAirDefenseValue" to 170, "interceptionCombatModifier" to 170,
            "interceptChanceChange" to 170, "airInterceptRangeChange" to 170, "airSweepCombatModifier" to 170,
            "evasionChange" to 170, "numInterceptionChange" to 170, "interceptionDefenseDamageModifier" to 170,
            "plagueApplyChances" to 170, "blockedPromotionCount" to 170, "splashDamage" to 170, "aoeDamageOnKill" to 170,
            "attackAboveHealth" to 158, "attackBelowHealth" to 158, "attackWounded" to 158, "cityAttack" to 158,
            "openAttack" to 153, "openRangedAttack" to 153, "openDefense" to 154, "roughAttack" to 157,
            "roughRangedAttack" to 157, "roughDefense" to 157, "outsideFriendlyLands" to 157,
            "hpHealedIfDefeatEnemy" to 170, "extraWithdrawal" to 170, "flankAttack" to 162, "ignoreZoc" to 170,
            "friendlyHealChange" to 170, "neutralHealChange" to 170, "enemyHealChange" to 170, "cityAttackPlunder" to 170,
            "rangeAttackIgnoreLos" to 170, "candidateMoveAfterAttacking" to 170, "movesChange" to 170, "visibilityChange" to 170,
            "cargoChange" to 170, "friendlyLandsModifier" to 156, "friendlyLandsAttackModifier" to 156,
            "attackFullyHealedMod" to 158, "openFromPercent" to 170, "cityDefensePercent" to 170, "hillsAttackPercent" to 170,
            "hillsDefensePercent" to 170, "maxHitPointsModifier" to 170, "captureDefeatedEnemyChance" to 170,
            "gainsXpFromSpotting" to 170, "goldenAgeValueFromKills" to 170, "capitalDefenseModifier" to 170,
            "xpFromPillaging" to 170, "noSupply" to 170, "nearbyEnemyCombatMod" to 170, "nearbyEnemyCombatRange" to 170,
            "adjacent" to 170, "vsUnhappy" to 170, "adjacentEnemySapMovement" to 170, "combatPerLevel" to 170, "adjacentCityDefense" to 170)
        assertEquals(27616, report.sumOf { row -> row.fields.count { it.result is PromotionProjection.Unprojectable } })
        for (field in PromotionProjectionCoverage.fieldFamilies.keys) {
            val projected = report.count { row -> row.fields.single { it.field == field }.result is PromotionProjection.Value }
            assertEquals(field, counts[field] ?: 0, projected)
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
        assertTrue(row.fields.single { it.field == "splashDamage" }.result is PromotionProjection.Value)
        val missing = row.fields.single { it.field == "unitCombatClasses" }.result as PromotionProjection.Unprojectable
        assertTrue(missing.reason.contains("unitCombatClasses"))
        assertTrue(!row.admitted)
    }

    @Test
    fun `terrain movement projection preserves VP ids and rejects missing or different targets`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        val names = PromotionTerrainCrosswalk.slots.map { it.vpType }
        assertEquals(listOf("TERRAIN_GRASS", "TERRAIN_PLAINS", "TERRAIN_DESERT", "TERRAIN_TUNDRA", "TERRAIN_SNOW",
            "TERRAIN_COAST", "TERRAIN_OCEAN", "TERRAIN_MOUNTAIN", "TERRAIN_HILL"), names)
        assertEquals(listOf("Coast", "Lakes"), PromotionTerrainCrosswalk.slots[5].historiaNames)
        val ruleset = Ruleset()
        for (slot in PromotionTerrainCrosswalk.slots) for (name in slot.historiaNames) {
            val terrain = com.unciv.models.ruleset.tile.Terrain()
            terrain.name = name
            terrain.movementCost = when (slot.vpType) {
                "TERRAIN_DESERT", "TERRAIN_SNOW" -> 2
                "TERRAIN_MOUNTAIN" -> 3
                else -> 1
            }
            ruleset.terrains[name] = terrain
        }
        assertEquals(listOf(1, 1, 2, 1, 2, 1, 1, 3, 1), PromotionTerrainMovementCost.read(ruleset).map {
            (it as PromotionProjection.Value).value
        })
        ruleset.terrains.getValue("Lakes").movementCost = 2
        assertTrue(PromotionTerrainMovementCost.read(ruleset)[5] is PromotionProjection.Unprojectable)
        ruleset.terrains.remove("Lakes")
        assertTrue(PromotionTerrainCrosswalk.resolve(ruleset.terrains.keys) is PromotionProjection.Unprojectable)
        val missing = PromotionTerrainMovementCost.read(ruleset)[5] as PromotionProjection.Unprojectable
        assertTrue(missing.reason.contains("No Historia terrain Lakes"))
        assertTrue(PromotionTerrainCrosswalk.resolve(game.ruleset.terrains.keys) is PromotionProjection.Value)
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
        // Each condition is another field's: the generic subtotal takes neither.
        assertEquals(0, (PromotionCombatPercentProjector.total(effects) as PromotionProjection.Value).value)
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
        val subtotal = PromotionStrengthClassifier.totals(effects, "combatPercent") as PromotionProjection.Value
        assertEquals(5, subtotal.value.total)
        assertTrue(PromotionStrengthClassifier.totals(listOf(effects[0].copy(parameters = listOf("invalid"))), "combatPercent")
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
        val totals = PromotionStrengthClassifier.totals(PromotionEffectProvenance.own(unit), "combatPercent") as PromotionProjection.Value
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
    fun `combat fields project source metadata rather than current conditions`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        fun candidate(field: String, vararg texts: String): PromotionProjection<*> =
            PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, game.createUnitPromotion(*texts))
        for ((field, text, expected) in listOf(
            Triple("attackMod", "[+12]% Strength <when attacking>", 12),
            Triple("rangedAttackModifier", "[-9]% Strength <when making a ranged attack>", -9),
            Triple("defenseMod", "[+8]% Strength <when defending>", 8),
        )) {
            assertEquals(expected, (candidate(field, text) as PromotionProjection.Value<*>).value)
            assertTrue(candidate(field, "$text <vs units above half health>") is PromotionProjection.Unprojectable)
            assertTrue(candidate(field, text.replace(Regex("\\[[+-]?\\d+\\]"), "[invalid]")) is PromotionProjection.Unprojectable)
        }
        val skip = "Doing so will consume this opportunity to choose a Promotion"
        assertEquals(true, (candidate("instantHeal", "[This Unit] heals [50] HP", skip) as PromotionProjection.Value<*>).value)
        val retained = candidate("instantHeal", "[This Unit] heals [50] HP") as PromotionProjection.Unprojectable
        assertEquals("Instant heal must not retain its promotion", retained.reason)
        assertTrue(candidate("instantHeal", "[This Unit] heals [20] HP", skip) is PromotionProjection.Unprojectable)
        assertTrue(candidate("instantHeal", "[This Unit] heals [50] HP <when attacking>", skip) is PromotionProjection.Unprojectable)
        assertTrue(candidate("instantHeal", "[This Unit] heals [50] HP", "$skip <when attacking>") is PromotionProjection.Unprojectable)
        assertTrue(candidate("instantHeal", "[This Unit] heals [50] HP", "[This Unit] heals [50] HP", skip)
            is PromotionProjection.Unprojectable)
        assertEquals(false, (candidate("instantHeal", "[+5] Movement") as PromotionProjection.Value<*>).value)
        assertEquals(0, (candidate("attackMod", "[+15]% Strength <vs units above half health>") as PromotionProjection.Value<*>).value)
    }

    @Test
    fun `switched combat fields preserve signed amounts and reject conditions`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val constants = game.ruleset.modOptions.constants
        val oldDamage = constants.combatHealthStrengthLikeVp
        val oldHealth = constants.unitMaxHitPointsLikeVp
        val oldFlank = constants.flankPowerLikeVp
        try {
            for ((field, text, value) in listOf(
                Triple("damageTakenMod", "[-7]% damage taken", -7),
                Triple("maxHitPointsChange", "[+12] maximum hit points", 12),
                Triple("extraFlankPower", "[+2] extra flanking power", 2),
            )) {
                val projector = PromotionProjectionCoverage.projectors.getValue(field)
                val promotion = game.createUnitPromotion(text)
                constants.combatHealthStrengthLikeVp = field == "damageTakenMod"
                constants.unitMaxHitPointsLikeVp = field == "maxHitPointsChange"
                constants.flankPowerLikeVp = field == "extraFlankPower"
                assertEquals(value, (projector.candidate(unit, promotion) as PromotionProjection.Value<*>).value)
                val conditional = game.createUnitPromotion("$text <when attacking>")
                assertTrue(projector.candidate(unit, conditional) is PromotionProjection.Unprojectable)
                val invalid = game.createUnitPromotion(text.replace(Regex("\\[[+-]?\\d+\\]"), "[invalid]"))
                assertTrue(projector.candidate(unit, invalid) is PromotionProjection.Unprojectable)
                constants.combatHealthStrengthLikeVp = false
                constants.unitMaxHitPointsLikeVp = false
                constants.flankPowerLikeVp = false
                assertEquals(0, (projector.candidate(unit, promotion) as PromotionProjection.Value<*>).value)
                assertTrue(projector.candidate(unit, conditional) is PromotionProjection.Unprojectable)
            }
        } finally {
            constants.combatHealthStrengthLikeVp = oldDamage
            constants.unitMaxHitPointsLikeVp = oldHealth
            constants.flankPowerLikeVp = oldFlank
        }
    }

    @Test
    fun `rejected combat inputs explain what was not mapped`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val attack = PromotionProjectionCoverage.projectors.getValue("attackMod")
        val conditional = game.createUnitPromotion("[+3]% Strength <when attacking> <when defending>")
        val invalid = game.createUnitPromotion("[bad]% Strength <when attacking>")
        val conditionReason = (attack.candidate(unit, conditional) as PromotionProjection.Unprojectable).reason
        val amountReason = (attack.candidate(unit, invalid) as PromotionProjection.Unprojectable).reason
        assertTrue(conditionReason.startsWith("Unmapped ") && conditionReason.contains(" modifiers in "))
        assertTrue(amountReason.startsWith("Invalid ") && amountReason.contains(" amount in "))
        assertTrue(attack.candidateCoverage(conditional) is PromotionProjection.Unprojectable)
        val heal = PromotionProjectionCoverage.projectors.getValue("instantHeal")
        val wrongHeal = game.createUnitPromotion("[This Unit] heals [20] HP", "Doing so will consume this opportunity to choose a Promotion")
        assertEquals("Instant heal must target this unit for exactly 50 HP without modifiers",
            (heal.candidate(unit, wrongHeal) as PromotionProjection.Unprojectable).reason)
        assertTrue(heal.candidateCoverage(wrongHeal) is PromotionProjection.Unprojectable)
        assertEquals("Instant heal is a candidate action, not an owned effect", (heal.own(unit) as PromotionProjection.Unprojectable).reason)
        assertEquals("VP defense modifier includes an unresolved friendly promotion aura",
            (PromotionProjectionCoverage.projectors.getValue("ownDefenseModifier").own(unit) as PromotionProjection.Unprojectable).reason)
    }

    @Test
    fun `owned attack excludes civilization and counts free promotion once`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv("[+40]% Strength <when attacking>")
        val type = game.createUnitType("[+3]% Strength <when attacking>")
        val base = game.createBaseUnit(type.name, "[+2]% Strength <when attacking>")
        base.movement = 2
        base.strength = 10
        val free = game.createUnitPromotion("[+7]% Strength <when attacking>")
        base.promotions.add(free.name)
        base.setRuleset(game.ruleset)
        val unit = game.gameInfo.tileMap.placeUnitNearTile(game.getTile(0, 0).position, base, civ)!!
        assertTrue(free.name in unit.promotions.promotions)
        val attack = PromotionProjectionCoverage.projectors.getValue("ownAttackModifier")
        assertEquals(12, (attack.own(unit) as PromotionProjection.Value<*>).value)
        assertTrue(PromotionProjectionCoverage.projectors.getValue("ownDefenseModifier").own(unit)
            is PromotionProjection.Unprojectable)
        unit.promotions.addPromotion(game.createUnitPromotion("[+5]% Strength <when defending>").name, isFree = true)
        assertEquals(12, (attack.own(unit) as PromotionProjection.Value<*>).value)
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
        val totals = PromotionStrengthClassifier.totals(snapshot, "combatPercent") as PromotionProjection.Value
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
