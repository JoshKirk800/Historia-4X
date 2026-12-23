package com.unciv.models.ruleset.unit

import com.unciv.UncivGame
import com.unciv.models.ruleset.Ruleset
import com.unciv.models.ruleset.RulesetObject
import com.unciv.models.ruleset.unique.GameContext
import com.unciv.models.ruleset.unique.UniqueTarget
import com.unciv.models.ruleset.unique.UniqueType
import com.unciv.models.translations.tr
import com.unciv.ui.objectdescriptions.uniquesToCivilopediaTextLines
import com.unciv.ui.screens.civilopediascreen.FormattedLine
import yairm210.purity.annotations.Readonly
import java.net.URLEncoder

class UnitNameGroup : RulesetObject() {
    /** A list of names available for this historical figure group. */
    var unitNames = ArrayList<String>()

    /**
     * The era a name is born in, for the names that have one (Vox Populi's `Unit_UniqueNames.EraType`): a Great Person of a civilization gets a name of
     * its own era or an earlier one first, then of the next era, and a name without an era last ([namesToChooseFrom]). Names not listed have no era.
     */
    var unitNameEras = HashMap<String, String>()

    fun clone(): UnitNameGroup {
        val newUnitNameGroup = UnitNameGroup()

        // RulesetObject fields
        newUnitNameGroup.name = name
        newUnitNameGroup.uniques = uniques

        // UnitNameGroup fields
        newUnitNameGroup.unitNames = unitNames
        newUnitNameGroup.unitNameEras = unitNameEras
        return newUnitNameGroup
    }

    /** The number of the era [name] is born in, null for a name without a known era */
    @Readonly
    fun getEraNumber(name: String, ruleset: Ruleset): Int? = unitNameEras[name]?.let { ruleset.eras[it]?.eraNumber }

    companion object {
        /**
         * The names (with their groups) a unit of a civilization in era [eraNumber] chooses from, in the order of CvUnit::init
         * (V:CvUnit.cpp:620-680): those born in this era or an earlier one; if there are none, those born in the next era; else all of [candidates],
         * those without an era too. Without any eras in the groups this is [candidates].
         */
        @Readonly
        fun namesToChooseFrom(candidates: List<Pair<String, UnitNameGroup>>, ruleset: Ruleset, eraNumber: Int): List<Pair<String, UnitNameGroup>> {
            val eraOf = { pair: Pair<String, UnitNameGroup> -> pair.second.getEraNumber(pair.first, ruleset) }
            return candidates.filter { eraOf(it).let { era -> era != null && era <= eraNumber } }
                .ifEmpty { candidates.filter { eraOf(it) == eraNumber + 1 } }
                .ifEmpty { candidates }
        }
    }

    /**
     * Retrieve a list of units that match this unit group name instance.
     */
    @Readonly
    fun getUnits(ruleset: Ruleset, gameContext: GameContext = GameContext.IgnoreConditionals) =
        ruleset.units.values.filter { unit ->
            unit.getMatchingUniques(UniqueType.OneTimeUnitGetsName).any { unique ->
                // Match by using either the direct name, or a tag
                unique.params[1] == name || hasTagUnique(unique.params[1], gameContext)
            }
        }

    override fun getUniqueTarget() = UniqueTarget.EventChoice
    override fun makeLink() = "Unit Names/$name"
    override fun getCivilopediaTextLines(ruleset: Ruleset): List<FormattedLine> {
        val lines = ArrayList<FormattedLine>()
        uniquesToCivilopediaTextLines(lines)

        // Units
        val units = getUnits(ruleset)
        if (units.isNotEmpty()) {
            lines.add(FormattedLine("Units", header = 4))
            for (unit in units) {
                lines.add(FormattedLine(unit.name, link = unit.makeLink()))
            }
        }

        // Names
        if (unitNames.isNotEmpty()) {
            lines.add(FormattedLine())
            lines.add(FormattedLine("Unit Names", header = 4))
            val (collator, language) = UncivGame.Current.settings.run { getCollatorFromLocale() to locale!!.language }
            fun wikilink(name: String) = "https://$language.wikipedia.org/w/index.php?search=${URLEncoder.encode(name.tr(), Charsets.UTF_8.name())}"
            for (name in unitNames.sortedWith(collator)) {
                lines.add(FormattedLine(name, link = wikilink(name)))
            }
        }

        return lines
    }

    override fun getSortGroup(ruleset: Ruleset) = getUnits(ruleset).firstOrNull()?.getSortGroup(ruleset) ?: 100
    override fun getSubCategory(ruleset: Ruleset): String? = getUnits(ruleset).firstOrNull()?.name ?: "Other"
}
