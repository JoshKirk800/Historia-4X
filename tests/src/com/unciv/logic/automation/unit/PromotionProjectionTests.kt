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
    fun `plot records assemble in order and reject unresolved members`() {
        fun record(attack: Int): Map<String, PromotionProjection<*>> = buildMap {
            for (name in listOf("movementCost", "attack", "defense", "modifierAttack", "modifierDefense", "ownAttack", "ownDefense", "doubleHeal"))
                put("terrains.$name", PromotionProjection.Value(if (name == "attack") attack else 0))
            for (name in listOf("ignoreIn", "ignoreFrom", "ownIgnoreIn", "ownIgnoreFrom", "doubleMove", "ownDoubleMove", "halfMove", "ownHalfMove", "extraMove", "ownExtraMove"))
                put("terrains.$name", PromotionProjection.Value(name == "ownHalfMove"))
        }
        val first = record(7)
        val second = record(-3)
        val result = assemblePromotionPlotRecords(listOf(first, second), "terrains") as PromotionProjection.Value
        assertEquals(listOf(7, -3), result.value.map { it.attack })
        assertTrue(result.value.all { it.ownHalfMove && !it.halfMove })
        val broken = second + ("terrains.movementCost" to PromotionProjection.Unprojectable("missing movement"))
        val rejected = assemblePromotionPlotRecords(listOf(first, broken), "terrains") as PromotionProjection.Unprojectable
        assertEquals("missing movement", rejected.reason)

        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[+5]% Strength")
        for ((field, size) in listOf("terrains" to PromotionTerrainCrosswalk.slots.size, "features" to PromotionFeatureCrosswalk.slots.size)) {
            val whole = PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, promotion) as PromotionProjection.Value<*>
            assertEquals(size, (whole.value as List<*>).size)
        }
    }

    @Test
    fun `origin flags stay false for candidate and held effects`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val promotion = game.createUnitPromotion("Double movement in [Forest]")
        for ((prefix, size) in listOf("terrains" to PromotionTerrainCrosswalk.slots.size, "features" to PromotionFeatureCrosswalk.slots.size)) {
            for (field in listOf("ignoreFrom", "ownIgnoreFrom")) {
                val projector = PromotionProjectionCoverage.projectors.getValue("$prefix.$field")
                assertEquals(List(size) { false }, (projector.candidate(unit, promotion) as PromotionProjection.Value<*>).value)
                assertEquals(List(size) { false }, (projector.own(unit) as PromotionProjection.Value<*>).value)
            }
        }
    }

    @Test
    fun `wounded target is not a combat class`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        game.ruleset.modOptions.constants.promotionStrengthColumnsLikeVp = false
        val promotion = game.createUnitPromotion("[+20]% Strength <vs [Wounded] units>")
        val field = PromotionProjectionCoverage.projectors.getValue("unitCombatClasses.unitCombatModifierPercent")
        val result = field.candidate(unit, promotion)
        assertTrue(result is PromotionProjection.Value<*>)
        assertTrue((result as PromotionProjection.Value<*>).value.let { it is List<*> && it.all { n -> n == 0 } })
        assertTrue(PromotionProjectionCoverage.projectors.getValue("attackWounded").candidate(unit, promotion) is PromotionProjection.Unprojectable)
        val unknown = game.createUnitPromotion("[+20]% Strength <vs [Wounded] units> <when [Embarked]>")
        assertTrue(field.candidate(unit, unknown) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `ground strength does not contaminate terrain and feature records`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        for (filter in listOf("Open terrain", "Rough terrain", "Friendly Land", "Foreign Land")) {
            val promotion = game.createUnitPromotion("[+10]% Strength <when fighting in [$filter] tiles> <when attacking>")
            for (field in listOf("terrains.attack", "terrains.modifierAttack", "features.attack", "features.defense")) {
                val value = PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, promotion)
                assertTrue("$filter $field: $value", value is PromotionProjection.Value<*>)
                assertTrue((value as PromotionProjection.Value<*>).value.let { it is List<*> && it.all { n -> n == 0 } })
            }
        }
        val unknown = game.createUnitPromotion("[+10]% Strength <when fighting in [Open terrain] tiles> <when [Embarked]>")
        for (field in listOf("terrains.attack", "features.attack"))
            assertTrue(PromotionProjectionCoverage.projectors.getValue(field).candidate(unit, unknown) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `feature modifier columns are inert in candidate and owned records`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val promotion = game.createUnitPromotion("[+20]% Strength <when fighting in [Forest] tiles>")
        val expected = List(PromotionFeatureCrosswalk.slots.size) { 0 }
        for (field in listOf("features.modifierAttack", "features.modifierDefense")) {
            val projector = PromotionProjectionCoverage.projectors.getValue(field)
            assertEquals(expected, (projector.candidate(unit, promotion) as PromotionProjection.Value<*>).value)
            assertEquals(expected, (projector.own(unit) as PromotionProjection.Value<*>).value)
        }
        for (record in PromotionFeatureEffects.records(unit, promotion))
            for (field in listOf("features.modifierAttack", "features.modifierDefense"))
                assertEquals(0, (record.fields.getValue(field) as PromotionProjection.Value<*>).value)
    }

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
        assertEquals(PromotionProjection.Value(1), result["level"])
        assertEquals(true, (result["needAir"] as PromotionProjection.Value<*>).value)
        assertEquals(false, (result["goodyHutsEnabled"] as PromotionProjection.Value<*>).value)
        assertEquals(PromotionProjection.Value(listOf(true)), result["playerUnits.isProjectedToDieNextTurn"])
        assertEquals(PromotionProjection.Value(listOf(PromotionValueVpPlayerUnit(PromotionValueVpDomain.LAND, isCombatUnit = true,
            isProjectedToDieNextTurn = true))), result["playerUnits"])
        assertEquals(PromotionProjection.Value(unit.getMaxMovementWhenEmbarked(false, true)), result["baseMoves"])
        assertEquals(PromotionProjection.Value(unit.getVisibilityRange()), result["visibilityRange"])
        val coverage = PromotionProjectionCoverage.reportContext(unit)
        assertEquals(result.size, coverage.size)
        assertEquals(47, coverage.count { it.result is PromotionProjection.Value })
    }

    @Test
    fun `level counts earned promotions only and survives clone and save`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        fun level() = PromotionContextProjector.project(unit)["level"]
        assertEquals(PromotionProjection.Value(1), level())
        unit.promotions.addPromotion(game.createUnitPromotion("[+1] Movement").name, isFree = true)
        assertEquals(PromotionProjection.Value(1), level())
        unit.promotions.addPromotion(game.createUnitPromotion("[+1] Sight").name, isFree = false)
        unit.promotions.addPromotion(game.createUnitPromotion("[+2] Sight").name, isFree = false)
        assertEquals(PromotionProjection.Value(3), level())
        assertEquals(3, unit.promotions.clone(unit).vpProjectionLevel)
        val restored = com.unciv.json.json().fromJson(com.unciv.logic.map.mapunit.UnitPromotions::class.java, com.unciv.json.json().toJson(unit.promotions))
        assertEquals(3, restored.vpProjectionLevel)
        // a first level is not saved, so a save with no promotions block (a fresh unit, before or after level tracking) is level one
        val fresh = com.unciv.json.json().fromJson(com.unciv.logic.map.mapunit.UnitPromotions::class.java, "{}")
        assertEquals(1, fresh.vpProjectionLevel)
        // a block with promotions earned and no level is from before level tracking: its level is unknown, one with only free promotions is not
        val earned = com.unciv.json.json().fromJson(com.unciv.logic.map.mapunit.UnitPromotions::class.java,
            """{"XP":5,"promotions":["[+1] Sight"],"numberOfPromotions":1}""")
        assertEquals(1, earned.vpProjectionLevel)
        earned.setTransients(unit)
        assertEquals(null, earned.vpProjectionLevel)
        val freeOnly = com.unciv.json.json().fromJson(com.unciv.logic.map.mapunit.UnitPromotions::class.java, """{"promotions":["[+1] Sight"]}""")
        freeOnly.setTransients(unit)
        assertEquals(1, freeOnly.vpProjectionLevel)
        unit.promotions.vpProjectionLevel = null
        assertTrue((level() as PromotionProjection.Unprojectable).reason.contains("level"))
    }

    @Test
    fun `vision projection follows unit sight effects`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
        assertEquals(PromotionProjection.Value(2), PromotionContextProjector.project(unit)["visibilityRange"])
        unit.promotions.addPromotion(game.createUnitPromotion("[+1] Sight").name, isFree = true)
        assertEquals(PromotionProjection.Value(3), PromotionContextProjector.project(unit)["visibilityRange"])
    }

    @Test
    fun `base movement includes current promotion movement`() {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(2)
        val civ = game.addCiv()
        val unit = game.addUnit("Warrior", civ, game.getTile(0, 0))
        val before = unit.getMaxMovement()
        unit.promotions.addPromotion(game.createUnitPromotion("[+1] Movement").name, isFree = true)
        assertEquals(before + 1, unit.getMaxMovement())
        assertEquals(PromotionProjection.Value(before + 1), PromotionContextProjector.project(unit)["baseMoves"])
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
        // Six plague promotions and Indomitable add seven rows; replacing the synthetic Chu-Ko-Nu ability with Logistics removes one.
        // The net six rows each project all 83 fields below.
        val addedPlagueRows = 7
        // Open Terrain, Shock Cavalry, Foreign Lands and Field Works I carry the effects Cataphract, Iron Chariot and Foreign Legion had as unit uniques;
        // each is a fully representable row like the plague rows and adds the same 151 unprojectable fields.
        val addedCarrierRows = 4
        // Gå-På, Eight Virtues of Bushido and its eight virtues (Japan and Sweden), the Longboat, Viking (Land), Sun Never Sets, Sewn Canoes, Par le Sang Versé
        // and Conscript, and the AOE-on-kill promotions Overrun, Breacher and Grenadier, are fully representable rows of the same kind, and so is the Hovering Unit marker (a promotion without effects).
        val addedTraitRows = 20
        // Greek Fire (the Dromon's plague inflicter), the Statue of Zeus promotion (+25% against cities, blocks Prisoners of War), Can Enter Rival Territory (England's trait promotion)
        // and Chasqui Training (the Inca's, enters Mountains) are fully representable rows of the same kind.
        val addedPlagueHolderRows = 4
        // VP has one promotion for each type, so the 14 Brave New World promotions that stood beside VP's (Charge, Landing Party, the Coastal Raiders, Wolfpacks and
        // Interceptions, Sortie, [Zero] ability, [Privateer] ability) are gone from every count below, each with the 142 unprojectable fields it had.
        val removedDuplicates = 14
        assertEquals(172 - removedDuplicates + addedPlagueRows + addedCarrierRows + addedTraitRows + addedPlagueHolderRows, report.size)
        assertEquals(237, PromotionProjectionCoverage.fieldFamilies.size)
        assertEquals(0, report.count { it.admitted })
        val counts = mapOf("combatPercent" to 169, "instantHeal" to 172, "attackMod" to 169,
            "rangedAttackModifier" to 169, "defenseMod" to 169, "damageTakenMod" to 172,
            "maxHitPointsChange" to 172, "extraFlankPower" to 172,
            "damageReductionCityAssault" to 172, "extraAttacks" to 172, "rangeChange" to 172,
            "sameTileHealChange" to 172, "adjacentTileHealChange" to 172, "alwaysHeal" to 172,
            "flatHealRate" to 172, "healOutsideFriendly" to 172, "freePillageMoves" to 172,
            "amphib" to 172, "river" to 172, "landAirDefenseValue" to 172, "interceptionCombatModifier" to 172,
            "interceptChanceChange" to 172, "airInterceptRangeChange" to 172, "airSweepCombatModifier" to 172,
            "evasionChange" to 172, "numInterceptionChange" to 172, "interceptionDefenseDamageModifier" to 172,
            "plagueApplyChances" to 172, "blockedPromotionCount" to 172, "splashDamage" to 172, "aoeDamageOnKill" to 172,
            "attackAboveHealth" to 169, "attackBelowHealth" to 169, "attackWounded" to 169, "cityAttack" to 169,
            "openAttack" to 162, "openRangedAttack" to 162, "openDefense" to 165, "roughAttack" to 168,
            "roughRangedAttack" to 168, "roughDefense" to 168, "outsideFriendlyLands" to 168,
            "hpHealedIfDefeatEnemy" to 172, "extraWithdrawal" to 172, "flankAttack" to 172, "ignoreZoc" to 172,
            "friendlyHealChange" to 172, "neutralHealChange" to 172, "enemyHealChange" to 172, "cityAttackPlunder" to 172,
            "rangeAttackIgnoreLos" to 172, "candidateMoveAfterAttacking" to 172, "movesChange" to 172, "visibilityChange" to 172,
            "cargoChange" to 172, "friendlyLandsModifier" to 167, "friendlyLandsAttackModifier" to 167,
            "attackFullyHealedMod" to 169, "openFromPercent" to 172, "cityDefensePercent" to 172, "hillsAttackPercent" to 172,
            "hillsDefensePercent" to 172, "maxHitPointsModifier" to 172, "captureDefeatedEnemyChance" to 172,
            "gainsXpFromSpotting" to 172, "goldenAgeValueFromKills" to 172, "capitalDefenseModifier" to 172,
            "xpFromPillaging" to 172, "noSupply" to 172, "nearbyEnemyCombatMod" to 172, "nearbyEnemyCombatRange" to 172,
            "domains.domain" to 172, "features.modifierAttack" to 172, "features.modifierDefense" to 172,
            "features.ignoreFrom" to 172, "features.ownIgnoreFrom" to 172,
            "terrains.ignoreFrom" to 172, "terrains.ownIgnoreFrom" to 172,
            "adjacent" to 172, "vsUnhappy" to 172, "adjacentEnemySapMovement" to 172, "combatPerLevel" to 172, "adjacentCityDefense" to 172,
            "attackFortified" to 172, "noAdjacentUnit" to 172, "combatChange" to 172, "fortifiedModifier" to 172, "combatPerAlliance" to 172,
            "rangedFlankAttack" to 172, "changeDamageValue" to 172, "tileDamageIfNotMoved" to 172, "influenceFromCombatXpTimes100" to 172)
        // The generator's explicit VP type provenance identifies 202 of the 205 promotions, including the six plague rows; Rejuvenation, Devout and Unable to pillage tiles are declared Historia-only (no VP column), so their identity columns project as zero.
        // A column projects for an identified promotion whose VP rows have no value there: the one RoughFromMod row (Woodsman) is Historia's `Strength <when fighting from rough ground>`, which projects with the identity value;
        // the RangedDefenseMod rows (Cover I, Cover II, Blockade, Periscope Depth) are Historia's `vs [Ranged] units <when defending>`.
        val identified = mapOf("healOnPillage" to 207, "roughFromPercent" to 207, "reconChange" to 207, "extraXpOnKill" to 207,
            "goodyHutYieldBonus" to 207, "rangedDefenseMod" to 207, "minEffectiveHealth" to 207, "requiresLeadership" to 207,
            "isConditionalPromotion" to 207)
        // The unused feature modifiers and absent origin flags project for every promotion.
        // Besiege's attack-only city bonus, and the embark defense and general stacking effects of War Canoes, [Conquistador] ability and
        // [Hakkapeliitta] ability that VP's scorer never reads, make 18 additional strength fields representable each.
        val improvedStrength = setOf("combatPercent", "attackMod", "defenseMod", "rangedAttackModifier", "attackAboveHealth",
            "attackBelowHealth", "attackWounded", "cityAttack", "openAttack", "openRangedAttack", "openDefense", "roughAttack",
            "roughRangedAttack", "roughDefense", "outsideFriendlyLands", "friendlyLandsModifier", "friendlyLandsAttackModifier", "attackFullyHealedMod")
        // The integration removes [Chu-Ko-Nu] ability from the strength fields; the identified counts above already include the split Skirmisher March row.
        val removedAbility = setOf("attackAboveHealth", "attackBelowHealth", "attackFullyHealedMod", "attackMod", "attackWounded", "cityAttack",
            "combatPercent", "defenseMod", "friendlyLandsAttackModifier", "friendlyLandsModifier", "outsideFriendlyLands", "rangedAttackModifier")
        val groundGain = mapOf("openAttack" to 6, "openRangedAttack" to 6, "openDefense" to 3)
        val landsGain = mapOf("friendlyLandsModifier" to 2, "friendlyLandsAttackModifier" to 2, "outsideFriendlyLands" to 1)
        assertEquals(26218 + (addedCarrierRows + addedTraitRows + addedPlagueHolderRows) * 151 + addedPlagueRows * 151 - report.size * 6 - identified.values.sum() - 8 - 158 - improvedStrength.size * 4 + 1 - identified.size - removedDuplicates * 142,
            report.sumOf { row -> row.fields.count { it.result is PromotionProjection.Unprojectable } })
        for (field in PromotionProjectionCoverage.fieldFamilies.keys) {
            val projected = report.count { row -> row.fields.single { it.field == field }.result is PromotionProjection.Value }
            val expected = ((counts[field]?.plus(addedPlagueRows + addedCarrierRows + addedTraitRows + addedPlagueHolderRows) ?: identified[field])?.minus(removedDuplicates) ?: 0) +
                (if (field in improvedStrength) 4 else 0) - (if (field in removedAbility) 1 else 0) +
                (groundGain[field] ?: 0) + (landsGain[field] ?: 0)
            assertEquals(field, expected, projected)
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
        assertTrue(missing.reason.contains("live ruleset identity"))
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
        val projected = PromotionTerrainMovementCost.read(ruleset)
        assertEquals(listOf(1, 1, 2, 1, 2, 1, 1, 3, 1), projected.map { (it as PromotionProjection.Value).value })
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
        val defense = PromotionProjectionCoverage.projectors.getValue("ownDefenseModifier")
        assertEquals(0, (defense.own(unit) as PromotionProjection.Value<*>).value)
        unit.promotions.addPromotion(game.createUnitPromotion("[+5]% Strength <when defending>").name, isFree = true)
        assertEquals(12, (attack.own(unit) as PromotionProjection.Value<*>).value)
        assertEquals(5, (defense.own(unit) as PromotionProjection.Value<*>).value)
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
