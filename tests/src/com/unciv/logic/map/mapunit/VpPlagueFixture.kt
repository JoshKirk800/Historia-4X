package com.unciv.logic.map.mapunit

import com.unciv.logic.civilization.Civilization
import com.unciv.models.metadata.BaseRuleset
import com.unciv.models.ruleset.unit.Promotion
import com.unciv.testing.TestGame

/**
 * The plague data of Vox Populi as the uniques of a test ruleset (the numbers of the `UnitPromotions` rows with `PlagueID != -1`, `UnitPromotions_Plagues` and the plague rows of
 * `UnitPromotions_BlockedPromotions`, as slice P1 wrote them) and a world of two civilizations to play them in.
 */
object VpPlagueFixture {
    const val boarded1 = "Boarded I"
    const val boarded2 = "Boarded II"
    const val dazed = "Dazed"
    const val onFire = "On Fire"
    const val maimed = "Maimed"
    const val pow = "Prisoners of War"
    const val boardingParty1 = "Boarding Party I"
    const val boardingParty2 = "Boarding Party II"
    const val boardingParty3 = "Boarding Party III"
    const val concussiveHit = "Concussive Hit"
    const val greekFire = "Greek Fire"
    const val maim = "Maim"
    const val indomitable = "Indomitable"
    const val riachuelo = "Riachuelo"
    const val statueOfZeus = "Statue of Zeus"

    private val plagues = mapOf(
        boarded1 to listOf("Unavailable", "[-2] Movement", "VP plague ID [1] priority [0] duration [1]"),
        boarded2 to listOf("Unavailable", "[-4] Movement", "VP plague ID [1] priority [1] duration [1]"),
        dazed to listOf("Unavailable", "[-15]% Strength", "VP plague ID [2] priority [0] duration [5]"),
        onFire to listOf("Unavailable", "[+20]% damage taken", "VP plague ID [4] priority [0] duration [1]"),
        maimed to listOf("Unavailable", "[-1] Movement", "VP plague ID [5] priority [0] duration [1]"),
        pow to listOf("Unavailable", "Can build [All] improvements at a [-50]% rate", "VP plague ID [3] priority [0] duration [50]"),
    )

    private val inflictors = mapOf(
        boardingParty1 to listOf("Inflicts VP plague [$boarded1] on [Water] units with a [100]% chance"),
        boardingParty3 to listOf("Inflicts VP plague [$boarded2] on [Water] units with a [100]% chance"),
        concussiveHit to listOf("Unavailable", "Inflicts VP plague [$dazed] on [Land] units with a [100]% chance <when attacking>"),
        greekFire to listOf(
            "Unavailable",
            "Inflicts VP plague [$onFire] on [Land] units with a [100]% chance <when attacking>",
            "Inflicts VP plague [$onFire] on [Water] units with a [100]% chance <when attacking>"
        ),
        maim to listOf("Unavailable", "Inflicts VP plague [$maimed] on [Land] units with a [100]% chance <when attacking>"),
    )

    private val blockers = mapOf(
        boardingParty2 to listOf("Blocks VP promotion [$boarded1]", "Blocks VP promotion [$boarded2]"),
        indomitable to listOf("Blocks VP promotion [$boarded1]", "Blocks VP promotion [$boarded2]"),
        riachuelo to listOf("Blocks VP promotion [$boarded1]", "Blocks VP promotion [$boarded2]"),
        statueOfZeus to listOf("Blocks VP promotion [$pow]"),
    )

    /** A BNW test game whose ruleset has the plague promotions. New objects go in the clone's own map: the live Boarding Party objects are shared with the cached ruleset and stay as they are. */
    fun game(): TestGame {
        val game = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW)
        for ((name, uniques) in plagues + inflictors + blockers) promotion(game, name, *uniques.toTypedArray())
        game.makeHexagonalMap(7)
        game.gameInfo.turns = 42
        return game
    }

    fun promotion(game: TestGame, name: String, vararg uniques: String): Promotion {
        val promotion = Promotion().apply {
            this.name = name
            this.uniques = ArrayList(uniques.toList())
        }
        game.ruleset.unitPromotions[name] = promotion
        return promotion
    }

    /** Runs [block] with the plague switch [on] and the Prisoners of War constant [powName], restoring the shared constants afterwards. */
    fun <T> withSwitch(game: TestGame, on: Boolean = true, powName: String = "", block: () -> T): T {
        val constants = game.ruleset.modOptions.constants
        val oldSwitch = constants.plagueLikeVp
        val oldPow = constants.prisonersOfWarPromotion
        try {
            constants.plagueLikeVp = on
            constants.prisonersOfWarPromotion = powName
            return block()
        } finally {
            constants.plagueLikeVp = oldSwitch
            constants.prisonersOfWarPromotion = oldPow
        }
    }

    /** Two civilizations and a supply of free tiles along the map's first row. */
    class World(val game: TestGame) {
        val a: Civilization = game.addCiv()
        val b: Civilization = game.addCiv(isPlayer = true)
        private var next = -6

        fun unit(name: String, civ: Civilization = b): MapUnit {
            val position = game.getTile(next++, 0).position
            val tile = if (game.ruleset.units[name]!!.isWaterUnit) game.setTileTerrain(position, "Coast") else game.getTile(position)
            return game.addUnit(name, civ, tile)
        }
    }
}
