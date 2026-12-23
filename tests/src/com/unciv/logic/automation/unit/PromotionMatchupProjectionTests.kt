package com.unciv.logic.automation.unit

import com.unciv.logic.map.mapunit.MapUnit
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class PromotionMatchupProjectionTests {
    private fun scene(): Pair<TestGame, MapUnit> {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        game.makeHexagonalMap(3)
        val civ = game.addCiv()
        return game to game.addUnit("Warrior", civ, game.getTile(0, 0))
    }
    private fun klass(unit: MapUnit, promotion: Promotion, type: String) =
        PromotionMatchupEffects.classRecords(unit, promotion).single { it.combatClass.vpType == type }
    private fun domain(unit: MapUnit, promotion: Promotion, type: PromotionValueVpDomain) =
        PromotionMatchupEffects.domainRecords(unit, promotion).single { it.domain == type }
    private fun classValue(record: PromotionCombatClassRecord, name: String) =
        (record.fields.getValue("unitCombatClasses.$name") as PromotionProjection.Value<*>).value
    private fun domainValue(record: PromotionDomainRecord, name: String) =
        (record.fields.getValue("domains.$name") as PromotionProjection.Value<*>).value

    @Test
    fun `class and domain identities follow VP order with unresolved slots`() {
        val (game, unit) = scene()
        val promotion = game.createUnitPromotion("[+5]% Strength")
        val records = PromotionMatchupEffects.classRecords(unit, promotion)
        assertEquals(listOf("UNITCOMBAT_RECON", "UNITCOMBAT_ARCHER", "UNITCOMBAT_MOUNTED", "UNITCOMBAT_MELEE",
            "UNITCOMBAT_SIEGE", "UNITCOMBAT_GUN", "UNITCOMBAT_ARMOR", "UNITCOMBAT_HELICOPTER", "UNITCOMBAT_NAVALRANGED",
            "UNITCOMBAT_FIGHTER", "UNITCOMBAT_BOMBER", "UNITCOMBAT_NAVALMELEE", "UNITCOMBAT_SUBMARINE", "UNITCOMBAT_CARRIER",
            "UNITCOMBAT_MISSILE", "UNITCOMBAT_NUKE", "UNITCOMBAT_SETTLER", "UNITCOMBAT_WORKER", "UNITCOMBAT_WORKBOAT",
            "UNITCOMBAT_CARAVAN", "UNITCOMBAT_CARGO", "UNITCOMBAT_MISSIONARY", "UNITCOMBAT_INQUISITOR", "UNITCOMBAT_DIPLOMACY",
            "UNITCOMBAT_ARCHAEOLOGIST", "UNITCOMBAT_SPECIAL_PEOPLE", "UNITCOMBAT_SPACESHIP"), records.map { it.combatClass.vpType })
        assertEquals(0, classValue(records[14], "unitCombatModifierPercent"))
        assertEquals(0, classValue(records[2], "unitCombatModifierPercent"))
        for ((type, filter) in listOf("UNITCOMBAT_SIEGE" to "Siege", "UNITCOMBAT_BOMBER" to "Bomber",
            "UNITCOMBAT_ARMOR" to "Armored",
            "UNITCOMBAT_NAVALRANGED" to "Ranged Water", "UNITCOMBAT_FIGHTER" to "Fighter",
            "UNITCOMBAT_NAVALMELEE" to "Melee Water", "UNITCOMBAT_SUBMARINE" to "Submarine",
            "UNITCOMBAT_CARRIER" to "Aircraft Carrier")) {
            val targeted = game.createUnitPromotion("[+17]% Strength <vs [$filter] units>")
            assertEquals(type, 17, classValue(klass(unit, targeted, type), "unitCombatModifierPercent"))
        }
        val domains = PromotionMatchupEffects.domainRecords(unit, promotion)
        assertEquals(listOf(PromotionValueVpDomain.SEA, PromotionValueVpDomain.AIR, PromotionValueVpDomain.LAND,
            PromotionValueVpDomain.IMMOBILE, PromotionValueVpDomain.HOVER), domains.map { it.domain })
        assertEquals(PromotionValueVpDomain.AIR, domainValue(domains[1], "domain"))
        assertEquals(0, domainValue(domains[3], "domainModifierPercent"))
        assertEquals(0, domainValue(domains[4], "domainAttackPercent"))
        val projected = PromotionProjectionCoverage.project(unit, promotion)
        val classes = (projected.getValue("unitCombatClasses") as PromotionProjection.Value<*>).value as List<*>
        val projectedDomains = (projected.getValue("domains") as PromotionProjection.Value<*>).value as List<*>
        assertEquals(27, classes.size)
        assertEquals(5, projectedDomains.size)
        assertEquals(PromotionValueVpDomainEntry(PromotionValueVpDomain.HOVER), projectedDomains[4])
        assertEquals(PromotionValueVpClassEntry(), classes[14])
        assertEquals(listOf(PromotionValueVpDomain.SEA, PromotionValueVpDomain.AIR, PromotionValueVpDomain.LAND,
            PromotionValueVpDomain.IMMOBILE, PromotionValueVpDomain.HOVER),
            (projected.getValue("domains.domain") as PromotionProjection.Value<*>).value)
    }

    @Test
    fun `live formation ambush and fighter modifiers retain class slots`() {
        val (game, unit) = scene()
        val formation = game.ruleset.unitPromotions.getValue("Formation I")
        val constants = game.ruleset.modOptions.constants
        val oldClass = constants.mountedClassMatchupLikeVp
        try {
            constants.mountedClassMatchupLikeVp = false
            val mixed = klass(unit, formation, "UNITCOMBAT_MOUNTED").fields.getValue("unitCombatClasses.unitCombatModifierPercent")
            assertTrue((mixed as PromotionProjection.Unprojectable).reason.contains("differs from VP's mounted class"))
            assertTrue(PromotionProjectionCoverage.project(unit, formation).getValue("unitCombatClasses") is PromotionProjection.Unprojectable)
            constants.mountedClassMatchupLikeVp = true
            assertTrue((classValue(klass(unit, formation, "UNITCOMBAT_MOUNTED"), "unitCombatModifierPercent") as Int) > 0)
            assertTrue(PromotionProjectionCoverage.project(unit, formation).getValue("unitCombatClasses") is PromotionProjection.Value<*>)
        } finally {
            constants.mountedClassMatchupLikeVp = oldClass
        }
        val ambush = game.ruleset.unitPromotions.getValue("Ambush I")
        assertEquals(33, classValue(klass(unit, ambush, "UNITCOMBAT_ARMOR"), "unitCombatModifierPercent"))
        val whole = (PromotionProjectionCoverage.project(unit, ambush).getValue("unitCombatClasses") as PromotionProjection.Value<*>).value as List<*>
        assertEquals(33, (whole[6] as PromotionValueVpClassEntry).unitCombatModifierPercent)
        assertEquals(0, (whole[2] as PromotionValueVpClassEntry).unitCombatModifierPercent)
        val fighter = game.ruleset.unitPromotions.getValue("[Zero] ability")
        assertEquals(33, classValue(klass(unit, fighter, "UNITCOMBAT_FIGHTER"), "unitCombatModifierPercent"))
        val entry = PromotionValueVpClassEntry(unitCombatModifierPercent = classValue(klass(unit, ambush, "UNITCOMBAT_ARMOR"), "unitCombatModifierPercent") as Int)
        val input = PromotionValueVpInput(offense = 2, defense = 3, canAttackRanged = true, seaDomain = true, airInterceptRange = 1)
        // (33*7*.15 + 33*8*.15) * .6 * .8 * 1.5 = 53.46.
        assertEquals(53.46, PromotionValueVp.partialValue(input.copy(unitCombatClasses = listOf(entry))) -
            PromotionValueVp.partialValue(input), 1e-9)
    }

    @Test
    fun `class generic attack and defense stay distinct and signed`() {
        val (game, unit) = scene()
        val promotion = game.createUnitPromotion("[+10]% Strength <vs [Armored] units>",
            "[-3]% Strength <vs [Armored] units>", "[+7]% Strength <vs [Armored] units> <when attacking>",
            "[+4]% Strength <vs [Armored] units> <when defending>")
        val mounted = klass(unit, promotion, "UNITCOMBAT_ARMOR")
        assertEquals(7, classValue(mounted, "unitCombatModifierPercent"))
        assertEquals(7, classValue(mounted, "unitCombatModifierPercentAttack"))
        assertEquals(4, classValue(mounted, "unitCombatModifierPercentDefense"))
        val whole = (PromotionProjectionCoverage.project(unit, promotion).getValue("unitCombatClasses") as PromotionProjection.Value<*>).value as List<*>
        assertEquals(PromotionValueVpClassEntry(unitCombatModifierPercent = 7, unitCombatModifierPercentAttack = 7,
            unitCombatModifierPercentDefense = 4), whole[6])
        assertEquals(0, classValue(mounted, "combatModPerAdjacentUnitCombatAttackModifier"))
        assertEquals(0, classValue(mounted, "combatModPerAdjacentUnitCombatDefenseModifier"))
    }

    @Test
    fun `a matching unit needs a verified class and cannot split that class`() {
        val (game, unit) = scene()
        val promotion = game.createUnitPromotion("[+17]% Strength <vs [Armored] units>")
        val added = game.createBaseUnit("Armored")
        fun result() = PromotionProjectionCoverage.project(unit, promotion).getValue("unitCombatClasses")
        assertTrue(result() is PromotionProjection.Unprojectable)
        added.vpCombatClass = "NO_VP_COUNTERPART"
        assertTrue(result() is PromotionProjection.Unprojectable)
        added.vpCombatClass = "NO_VP_COMBAT_CLASS"
        assertTrue(result() is PromotionProjection.Unprojectable)
        added.vpCombatClass = "UNITCOMBAT_ARMOR"
        val entries = (result() as PromotionProjection.Value<*>).value as List<*>
        assertEquals(17, (entries[6] as PromotionValueVpClassEntry).unitCombatModifierPercent)
        added.vpCombatClass = "UNITCOMBAT_ARCHER"
        assertTrue(result() is PromotionProjection.Unprojectable)
    }

    @Test
    fun `ruleset unit class metadata preserves distinct VP identities`() {
        val (game, _) = scene()
        assertEquals("UNITCOMBAT_WORKER", game.ruleset.units.getValue("Worker").vpCombatClass)
        assertEquals("UNITCOMBAT_SETTLER", game.ruleset.units.getValue("Settler").vpCombatClass)
        assertEquals("UNITCOMBAT_ARCHER", game.ruleset.units.getValue("Keshik").vpCombatClass)
        assertEquals("UNITCOMBAT_MOUNTED", game.ruleset.units.getValue("Horseman").vpCombatClass)
        assertEquals("UNITCOMBAT_MELEE", game.ruleset.units.getValue("Marauder").vpCombatClass)
    }

    @Test
    fun `live domain filters preserve generic and directional rows`() {
        val (game, unit) = scene()
        val targeting = game.ruleset.unitPromotions.getValue("Air Targeting I")
        for (d in listOf(PromotionValueVpDomain.SEA, PromotionValueVpDomain.LAND)) {
            val r = domain(unit, targeting, d)
            assertEquals(0, domainValue(r, "domainModifierPercent"))
            assertEquals(15, domainValue(r, "domainAttackPercent"))
            assertEquals(0, domainValue(r, "domainDefensePercent"))
        }
        assertEquals(0, domainValue(domain(unit, targeting, PromotionValueVpDomain.AIR), "domainAttackPercent"))
        val air = game.ruleset.unitPromotions.getValue("Air Supremacy I")
        val row = domain(unit, air, PromotionValueVpDomain.AIR)
        assertEquals(100, domainValue(row, "domainModifierPercent"))
        val whole = (PromotionProjectionCoverage.project(unit, air).getValue("domains") as PromotionProjection.Value<*>).value as List<*>
        assertEquals(PromotionValueVpDomainEntry(PromotionValueVpDomain.AIR, domainModifierPercent = 100), whole[1])
        assertEquals(PromotionValueVpDomainEntry(PromotionValueVpDomain.HOVER), whole[4])
        val entry = PromotionValueVpDomainEntry(PromotionValueVpDomain.AIR, domainModifierPercent = 100)
        val input = PromotionValueVpInput(antiAir = 4)
        // (100*2)*3*4*.5 = 1200.
        assertEquals(1200.0, PromotionValueVp.partialValue(input.copy(domains = listOf(entry))) -
            PromotionValueVp.partialValue(input), 1e-9)
        val signed = game.createUnitPromotion("[+10]% Strength <vs [Water] units>",
            "[-4]% Strength <vs [Water] units>", "[+7]% Strength <vs [Water] units> <when defending>")
        val sea = domain(unit, signed, PromotionValueVpDomain.SEA)
        assertEquals(6, domainValue(sea, "domainModifierPercent"))
        assertEquals(7, domainValue(sea, "domainDefensePercent"))
        assertEquals(0, domainValue(sea, "domainAttackPercent"))
        val seaWhole = (PromotionProjectionCoverage.project(unit, signed).getValue("domains") as PromotionProjection.Value<*>).value as List<*>
        assertEquals(PromotionValueVpDomainEntry(PromotionValueVpDomain.SEA, domainModifierPercent = 6, domainDefensePercent = 7), seaWhole[0])
    }

    @Test
    fun `unsupported filters and adjacency do not become zero`() {
        val (game, unit) = scene()
        for (text in listOf("[+10]% Strength <vs [Imaginary] units>",
            "[bad]% Strength <vs [Armored] units>",
            "[+10]% Strength <vs [Armored] units> <when fortified>",
            "[+10]% Strength <vs [Ranged] units>",
            "[+10]% Strength <vs [Mounted] units> <when fortified>",
            "[+10]% Strength <vs [Mounted] units> <when attacking> <when fortified>",
            "Unknown domain effect <vs [Mounted] units>", "[bad]% Strength <vs [Mounted] units>")) {
            val r = klass(unit, game.createUnitPromotion(text), "UNITCOMBAT_MOUNTED")
            assertTrue(text, r.fields.getValue("unitCombatClasses.unitCombatModifierPercent") is PromotionProjection.Unprojectable)
        }
        val adjacent = game.createUnitPromotion("[+10]% Strength <when adjacent to a [Mounted] unit>")
        val r = klass(unit, adjacent, "UNITCOMBAT_MOUNTED")
        for (name in listOf("combatModPerAdjacentUnitCombatModifierPercent", "combatModPerAdjacentUnitCombatAttackModifier",
            "combatModPerAdjacentUnitCombatDefenseModifier"))
            assertTrue(r.fields.getValue("unitCombatClasses.$name") is PromotionProjection.Unprojectable)
        assertEquals(0, classValue(r, "unitCombatModifierPercent"))
        val known = game.createUnitPromotion("[+10]% Strength <vs [Mounted] units>")
        assertEquals(0, domainValue(domain(unit, known, PromotionValueVpDomain.SEA), "domainModifierPercent"))
        val dom = game.createUnitPromotion("[+10]% Strength <vs [Water] units>")
        assertEquals(0, classValue(klass(unit, dom, "UNITCOMBAT_MOUNTED"), "unitCombatModifierPercent"))
        val conditionalDomain = game.createUnitPromotion("[+10]% Strength <vs [Water] units> <when attacking> <when fortified>")
        assertEquals(0, classValue(klass(unit, conditionalDomain, "UNITCOMBAT_MOUNTED"), "unitCombatModifierPercent"))
        assertTrue(domain(unit, conditionalDomain, PromotionValueVpDomain.SEA).fields.getValue("domains.domainAttackPercent")
            is PromotionProjection.Unprojectable)
    }
}
