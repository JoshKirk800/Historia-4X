package com.unciv.logic.automation.unit

import com.unciv.logic.civilization.Civilization
import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.logic.map.tile.Tile
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Tail columns of V:CvUnit.cpp:33399-33610, the fully healed and friendly lands strength shapes, and the owner leadership records. */
@RunWith(GdxTestRunner::class)
class PromotionTailProjectionTests {
    private lateinit var game: TestGame
    private lateinit var unit: MapUnit

    @Before
    fun setUp() {
        game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        unit = game.addUnit("Warrior", game.addCiv(), game.getTile(0, 0))
    }

    private fun projector(field: String) = PromotionProjectionCoverage.projectors.getValue(field)

    private fun value(field: String, vararg texts: String): Any? {
        val promotion = game.createUnitPromotion(*texts)
        val projected = projector(field).candidate(unit, promotion)
        assertTrue("$field ${texts.toList()}: $projected", projected is PromotionProjection.Value<*>)
        assertTrue(field, projector(field).candidateCoverage(promotion) is PromotionProjection.Value)
        return (projected as PromotionProjection.Value<*>).value
    }

    private fun rejected(field: String, vararg texts: String) {
        val promotion = game.createUnitPromotion(*texts)
        assertTrue("$field ${texts.toList()}", projector(field).candidate(unit, promotion) is PromotionProjection.Unprojectable)
        assertTrue(field, projector(field).candidateCoverage(promotion) is PromotionProjection.Unprojectable)
    }

    private fun own(field: String, subject: MapUnit = unit): Any? {
        val owned = projector(field).own(subject)
        assertTrue("$field: $owned", owned is PromotionProjection.Value<*>)
        return (owned as PromotionProjection.Value<*>).value
    }

    private fun held(subject: MapUnit, vararg texts: String) =
        subject.promotions.addPromotion(game.createUnitPromotion(*texts).name, isFree = true)

    private fun unitWith(vararg uniques: String, civ: Civilization = unit.civ, q: Int = 1): MapUnit {
        val base = game.createBaseUnit(game.ruleset.units.getValue("Warrior").unitType, *uniques)
        base.movement = 2
        base.strength = 10
        return game.addUnit(base.name, civ, game.getTile(q, 0))
    }

    @Test
    fun `golden age from kills reads only the generated golden age form and adds sources`() {
        val gold = "Earn [100]% of killed [Military] unit's [Strength] as [Golden Age points]"
        assertEquals(100, value("goldenAgeValueFromKills", gold))
        assertEquals(1100, value("goldenAgeValueFromKills", gold, "Earn [1000]% of killed [Military] unit's [Strength] as [Golden Age points]"))
        assertEquals(0, value("goldenAgeValueFromKills"))
        // Another stockpile is another column and does not make this one unprojectable.
        assertEquals(0, value("goldenAgeValueFromKills", "Earn [50]% of killed [Military] unit's [Strength] as [Culture]"))
        assertEquals(100, value("goldenAgeValueFromKills", gold, "Earn [50]% of killed [Barbarian] unit's [Cost] as [Gold]"))
        rejected("goldenAgeValueFromKills", "Earn [100]% of killed [Barbarian] unit's [Strength] as [Golden Age points]")
        rejected("goldenAgeValueFromKills", "Earn [100]% of killed [Military] unit's [Cost] as [Golden Age points]")
        rejected("goldenAgeValueFromKills", "$gold <when attacking>")
        rejected("goldenAgeValueFromKills", gold, "Earn [20]% of killed [Land] unit's [Strength] as [Golden Age points]")
    }

    @Test
    fun `capital defense is a stored sum of unit type, held promotion and unit effects without civilization effects`() {
        val text = "[+30]% Strength decreasing with distance from the capital"
        assertEquals(30, value("capitalDefenseModifier", text))
        assertEquals(25, value("capitalDefenseModifier", text, "[-5]% Strength decreasing with distance from the capital"))
        assertEquals(0, value("capitalDefenseModifier", "[+30]% Strength"))
        rejected("capitalDefenseModifier", "$text <when defending>")
        rejected("capitalDefenseModifier", "[abc]% Strength decreasing with distance from the capital")

        val civ = game.addCiv("[+99]% Strength decreasing with distance from the capital")
        val subject = unitWith("[+10]% Strength decreasing with distance from the capital", civ = civ, q = 1)
        assertEquals(10, own("ownCapitalDefenseModifier", subject))
        held(subject, "[+15]% Strength decreasing with distance from the capital")
        assertEquals(25, own("ownCapitalDefenseModifier", subject))
        assertEquals(0, own("ownCapitalDefenseModifier"))
        held(subject, "[+15]% Strength decreasing with distance from the capital <when defending>")
        assertTrue(projector("ownCapitalDefenseModifier").own(subject) is PromotionProjection.Unprojectable)
    }

    @Test
    fun `pillage experience and unit supply need their switches`() {
        val constants = game.ruleset.modOptions.constants
        val pillage = constants.pillageXpLikeVp
        val supply = constants.unitSupplyLikeVp
        try {
            constants.pillageXpLikeVp = true
            constants.unitSupplyLikeVp = true
            assertEquals(5, value("xpFromPillaging", "[5] XP when pillaging"))
            assertEquals(8, value("xpFromPillaging", "[5] XP when pillaging", "[3] XP when pillaging"))
            assertEquals(true, value("noSupply", "Does not use unit supply"))
            assertEquals(false, value("noSupply"))
            rejected("xpFromPillaging", "[5] XP when pillaging <when attacking>")
            rejected("noSupply", "Does not use unit supply <when attacking>")
            val flier = unitWith("Does not use unit supply")
            assertEquals(true, own("ownNoSupply", flier))
            assertEquals(false, own("ownNoSupply"))
            held(unit, "Does not use unit supply")
            assertEquals(true, own("ownNoSupply"))

            constants.pillageXpLikeVp = false
            constants.unitSupplyLikeVp = false
            assertEquals(0, value("xpFromPillaging", "[5] XP when pillaging"))
            assertEquals(false, value("noSupply", "Does not use unit supply"))
            assertEquals(false, own("ownNoSupply", flier))
            rejected("xpFromPillaging", "[5] XP when pillaging <when attacking>")
        } finally {
            constants.pillageXpLikeVp = pillage
            constants.unitSupplyLikeVp = supply
        }
    }

    private fun aura(vararg texts: String): Pair<Any?, Any?> = value("nearbyEnemyCombatMod", *texts) to value("nearbyEnemyCombatRange", *texts)

    @Test
    fun `nearby enemy aura is one modifier and one range`() {
        assertEquals(0 to 0, aura())
        assertEquals(-20 to 1, aura("[-20]% Strength for enemy [Military] units in adjacent [All] tiles"))
        assertEquals(-15 to 2, aura("[-15]% Strength for enemy [Military] units within [2] tiles"))
        assertEquals(-10 to 4, aura("[-10]% Strength for enemy [Military] units within [4] tiles", "[+10]% Strength"))
        for (text in listOf(
            "[-20]% Strength for enemy [Land] units in adjacent [All] tiles",
            "[-20]% Strength for enemy [Military] units in adjacent [Hill] tiles",
            "[-20]% Strength for enemy [Military] units within [0] tiles",
            "[-20]% Strength for enemy [Military] units within [2] tiles <when attacking>",
        )) {
            rejected("nearbyEnemyCombatMod", text)
            rejected("nearbyEnemyCombatRange", text)
        }
        // VP stores one modifier and one range, so a sum of two auras has no meaning.
        val two = arrayOf("[-20]% Strength for enemy [Military] units in adjacent [All] tiles",
            "[-15]% Strength for enemy [Military] units within [2] tiles")
        rejected("nearbyEnemyCombatMod", *two)
        rejected("nearbyEnemyCombatRange", *two)
    }

    @Test
    fun `columns VP never populates are zero and false whatever the promotion says`() {
        val promotion = game.createUnitPromotion("[+10]% Strength", "[+10]% Strength <when defending>")
        for (field in listOf("openFromPercent", "cityDefensePercent", "hillsAttackPercent", "hillsDefensePercent",
            "maxHitPointsModifier", "captureDefeatedEnemyChance")) {
            assertEquals(field, PromotionProjection.Value(0), projector(field).candidate(unit, promotion))
            assertEquals(field, PromotionProjection.Value(Unit), projector(field).candidateCoverage(promotion))
        }
        assertEquals(PromotionProjection.Value(false), projector("gainsXpFromSpotting").candidate(unit, promotion))
        for (field in listOf("ownOpenFromPercent", "ownCityDefensePercent", "ownHillsAttackPercent", "ownHillsDefensePercent"))
            assertEquals(field, 0, own(field))
        assertEquals(false, own("ownGainsXpFromSpotting"))
    }

    @Test
    fun `fully healed attack is its own strength column and never a neighbour`() {
        val text = "[+30]% Strength <vs fully healed units>"
        assertEquals(30, value("attackFullyHealedMod", text))
        assertEquals(30, value("attackFullyHealedMod", "$text <when attacking>"))
        for (neighbour in listOf("combatPercent", "attackMod", "defenseMod", "rangedAttackModifier", "attackAboveHealth",
            "attackWounded", "cityAttack", "friendlyLandsModifier"))
            assertEquals(neighbour, 0, value(neighbour, text))
        assertEquals(0, value("attackFullyHealedMod", "[+30]% Strength", "[+30]% Strength <vs units above half health>"))
        // Historia's condition is attack only; paired with `when defending` the shape has no VP column and rejects every strength field.
        for (field in listOf("attackFullyHealedMod", "combatPercent", "defenseMod"))
            rejected(field, "$text <when defending>")

        val civ = game.addCiv("[+50]% Strength <vs fully healed units>")
        val subject = unitWith(civ = civ, q = 1)
        assertEquals(0, own("ownAttackFullyHealedMod", subject))
        held(subject, text)
        held(subject, "[+5]% Strength <vs fully healed units>")
        assertEquals(35, own("ownAttackFullyHealedMod", subject))
        assertEquals(0, own("ownAttackWounded", subject))
    }

    @Test
    fun `friendly lands strength is a VP column Historia reproduces only behind the territory switch`() {
        val text = "[+15]% Strength <when fighting in [Friendly Land] tiles>"
        val defenseOnly = "[+15]% Strength <when defending> <when fighting in [Friendly Land] tiles>"
        val constants = game.ruleset.modOptions.constants
        val old = constants.promotionTerritoryCombatLikeVp
        try {
            constants.promotionTerritoryCombatLikeVp = false
            for (field in listOf("friendlyLandsModifier", "friendlyLandsAttackModifier")) {
                assertEquals(0, value(field, "[+15]% Strength"))
                // Switch off: the candidate value is unprojectable. Coverage (switch on) knows the shape.
                val promotion = game.createUnitPromotion(text)
                assertTrue(field, projector(field).candidate(unit, promotion) is PromotionProjection.Unprojectable)
                assertTrue(field, projector(field).candidateCoverage(promotion) is PromotionProjection.Value)
                // VP has no stored defense-only friendly column.
                rejected(field, defenseOnly)
            }
            // The effect belongs to those columns alone: every other strength column is unaffected.
            assertEquals(0, value("combatPercent", text))
            assertEquals(0, value("attackFullyHealedMod", text))
            val subject = unitWith(q = 1)
            held(subject, text)
            assertEquals(0, own("ownAttackFullyHealedMod", subject))
            assertTrue(projector("ownFriendlyLandsModifier").own(subject) is PromotionProjection.Unprojectable)
            assertTrue(projector("ownFriendlyLandsAttackModifier").own(subject) is PromotionProjection.Unprojectable)
            assertEquals(0, own("ownFriendlyLandsModifier"))
            // Switch on, as shipped: the plain shape fills the both-roles column and `when attacking` the attack column, each alone.
            constants.promotionTerritoryCombatLikeVp = true
            assertEquals(15, value("friendlyLandsModifier", text))
            assertEquals(0, value("friendlyLandsAttackModifier", text))
            assertEquals(0, value("friendlyLandsModifier", "$text <when attacking>"))
            assertEquals(15, value("friendlyLandsAttackModifier", "$text <when attacking>"))
            for (field in listOf("friendlyLandsModifier", "friendlyLandsAttackModifier")) rejected(field, defenseOnly)
            assertEquals(15, own("ownFriendlyLandsModifier", subject))
            assertEquals(0, own("ownFriendlyLandsAttackModifier", subject))
            assertEquals(0, own("ownFriendlyLandsModifier"))
        } finally {
            constants.promotionTerritoryCombatLikeVp = old
        }
    }

    private fun leadership(records: List<PromotionValueVpPlayerUnit>, sea: Boolean = false): Int {
        val method = Class.forName("com.unciv.logic.automation.unit.PromotionValueVpConditionalKt")
            .getDeclaredMethod("promotionValueVpConditional", PromotionValueVpInput::class.java, Double::class.javaPrimitiveType)
        val input = PromotionValueVpInput(isConditionalPromotion = true, requiresLeadership = true, seaDomain = sea, playerUnits = records)
        try {
            return method.invoke(null, input, 150.7) as Int
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.targetException
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun playerUnits(subject: MapUnit = unit) =
        PromotionContextProjector.project(subject).getValue("playerUnits") as PromotionProjection<List<PromotionValueVpPlayerUnit>>

    private fun seaTile(): Tile {
        val tile = game.getTile(2, 0)
        tile.baseTerrain = "Coast"
        tile.setTerrainTransients()
        return tile
    }

    @Test
    fun `owner records decide combat status and leader roles from the unit entry`() {
        val landType = game.ruleset.units.getValue("Warrior").unitType
        val seaType = game.ruleset.units.getValue("Frigate").unitType
        fun entry(type: String, strength: Int, vararg uniques: String) =
            game.createBaseUnit(type, *uniques).apply { movement = 2; this.strength = strength }
        val general = game.addUnit(entry(landType, 0, "Is part of Great Person group [General]").name, unit.civ, game.getTile(1, 0))
        val admiral = game.addUnit(entry(seaType, 0, "Is part of Great Person group [Admiral]").name, unit.civ, seaTile())
        val civilian = game.addUnit(entry(landType, 0).name, unit.civ, game.getTile(0, 1))
        val armedGeneral = game.addUnit(entry(landType, 8, "Is part of Great Person group [General]").name, unit.civ, game.getTile(-1, 1))
        assertEquals(5, PromotionContextProjector.ownerRecords(unit).size)
        fun record(subject: MapUnit) = PromotionContextProjector.ownerRecords(unit)[unit.civ.units.getCivUnits().toList().indexOf(subject)]
        assertEquals(PromotionProjection.Value(true), record(unit).isCombatUnit)
        assertEquals(PromotionProjection.Value(false), record(civilian).isCombatUnit)
        assertEquals(PromotionProjection.Value(false), record(general).isCombatUnit)
        assertEquals(listOf(true, false, false, false), listOf(general, admiral, civilian, armedGeneral).map {
            (record(it).isGreatGeneral as PromotionProjection.Value).value
        })
        assertEquals(listOf(false, true, false, false), listOf(general, admiral, civilian, armedGeneral).map {
            (record(it).isGreatAdmiral as PromotionProjection.Value).value
        })
        assertEquals(PromotionProjection.Value(false), record(unit).isGreatGeneral)
        assertEquals(List(5) { false }, PromotionContextProjector.ownerRecords(unit).map { it.isDelayedDeath })

        // The records feed VP's leadership loop: one general leads the one land combat unit and the armed general counts as a unit too.
        val list = (playerUnits() as PromotionProjection.Value).value
        assertEquals(5, list.size)
        assertEquals(1, list.count { it.isGreatGeneral })
        assertEquals(1, list.count { it.isGreatAdmiral })
        assertEquals(1, list.count { it.domain == PromotionValueVpDomain.SEA && it.isGreatAdmiral })
        assertEquals(2, list.count { it.isCombatUnit && it.domain == PromotionValueVpDomain.LAND })
        // 5 * 1 leader / 2 land combat units = 2 (integer), so 150 * 200 / 100.
        assertEquals(300, leadership(list))
        // No sea combat unit: VP divides by zero and the synthetic interface refuses rather than guarding.
        assertThrows(IllegalArgumentException::class.java) { leadership(list, sea = true) }
    }

    @Test
    fun `leader that is projected to die or hidden by an unmapped unit is not counted or not guessed`() {
        val landType = game.ruleset.units.getValue("Warrior").unitType
        val base = game.createBaseUnit(landType, "Is part of Great Person group [General]").apply { movement = 2; strength = 0 }
        val general = game.addUnit(base.name, unit.civ, game.getTile(1, 0))
        val soldier = (playerUnits() as PromotionProjection.Value).value
        assertEquals(750, leadership(soldier))
        general.health = 40
        general.damageTakenLastTurn = 41
        assertEquals(0, leadership((playerUnits() as PromotionProjection.Value).value))
        general.damageTakenLastTurn = 40
        assertEquals(750, leadership((playerUnits() as PromotionProjection.Value).value))

        game.addCity(unit.civ, game.getTile(0, 1))
        val unknownAir = game.createBaseUnit("Fighter").apply { strength = 45; rangedStrength = 45 }
        game.addUnit(unknownAir.name, unit.civ, game.getTile(0, 1))
        val withAir = playerUnits()
        assertTrue(withAir.toString(), withAir is PromotionProjection.Unprojectable)
        assertTrue((withAir as PromotionProjection.Unprojectable).reason.contains("air strength"))
        val nested = PromotionContextProjector.project(unit)
        assertTrue(nested.getValue("playerUnits.isCombatUnit") is PromotionProjection.Unprojectable)
        assertEquals(PromotionProjection.Value(listOf(PromotionValueVpDomain.LAND, PromotionValueVpDomain.LAND, PromotionValueVpDomain.AIR)),
            nested.getValue("playerUnits.domain"))
        assertEquals(PromotionProjection.Value(listOf(false, false, false)), nested.getValue("playerUnits.isDelayedDeath"))
        assertEquals(PromotionProjection.Value(listOf(false, true, false)), nested.getValue("playerUnits.isGreatGeneral"))
        assertEquals(PromotionProjection.Value(listOf(false, false, false)), nested.getValue("playerUnits.isGreatAdmiral"))

        val conditional = game.createBaseUnit(landType, "Is part of Great Person group [General] <when attacking>")
            .apply { movement = 2; strength = 0 }
        val odd = game.addUnit(conditional.name, unit.civ, game.getTile(1, 1))
        assertTrue(PromotionContextProjector.project(odd).getValue("playerUnits.isGreatGeneral") is PromotionProjection.Unprojectable)
    }
}
