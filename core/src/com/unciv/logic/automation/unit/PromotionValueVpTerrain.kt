package com.unciv.logic.automation.unit

/** Synthetic per-database-index values. Terrain modifier-table values are separate from terrain attack/defense. */
data class PromotionValueVpTerrainEntry(
    val movementCost: Int = 1,
    val attack: Int = 0,
    val defense: Int = 0,
    val modifierAttack: Int = 0,
    val modifierDefense: Int = 0,
    val ownAttack: Int = 0,
    val ownDefense: Int = 0,
    val doubleHeal: Int = 0,
    val ignoreIn: Boolean = false,
    val ignoreFrom: Boolean = false,
    val ownIgnoreIn: Boolean = false,
    val ownIgnoreFrom: Boolean = false,
    val doubleMove: Boolean = false,
    val ownDoubleMove: Boolean = false,
    val halfMove: Boolean = false,
    val ownHalfMove: Boolean = false,
    val extraMove: Boolean = false,
    val ownExtraMove: Boolean = false,
)

/**
 * CvUnit::AI_promotionValue (V:CvUnit.cpp:33117-33306). Lists preserve database index order,
 * including null metadata entries. VP resets the temporary for each term, not the running score;
 * double-heal's magnitude is ignored. Feature modifier-table fields are not read by VP.
 */
internal fun promotionValueVpTerrain(input: PromotionValueVpInput, prior: Double): Double {
    var value = prior
    for (entry in input.terrains) if (entry != null) value = terrainEntry(input, entry, value, false)
    for (entry in input.features) if (entry != null) value = terrainEntry(input, entry, value, true)
    return promotionValueVpClass(input, value)
}

private fun terrainEntry(input: PromotionValueVpInput, entry: PromotionValueVpTerrainEntry, prior: Double, feature: Boolean): Double {
    val offense = input.offense.coerceIn(1, 20)
    val defense = input.defense.coerceIn(1, 20)
    var value = prior
    val attack = entry.attack + if (feature) 0 else entry.modifierAttack
    if (attack != 0) {
        var extra = (attack + entry.ownAttack.toDouble()) * (offense + defense + input.cityDefense.coerceIn(1, 20))
        extra *= 0.2
        value += extra
    }
    val defenseAmount = entry.defense + if (feature) 0 else entry.modifierDefense
    if (defenseAmount != 0) {
        var extra = (defenseAmount + entry.ownDefense.toDouble()) * (2 * offense + defense)
        extra *= 0.2
        value += extra
    }
    if (entry.doubleHeal != 0) {
        var extra = (10 + input.ownSameTileHeal).toDouble()
        extra += (input.ownFriendlyHeal + input.ownNeutralHeal + input.ownEnemyHeal) / 3
        extra *= offense + 2 * defense
        extra *= 0.5
        extra *= 0.5 + 0.5 * input.damage / maxOf(1, input.maxHitPoints)
        if (input.ownAlwaysHeal) extra *= 5
        value += extra
    }
    return terrainMovement(input, entry, value, feature)
}

private fun terrainMovement(input: PromotionValueVpInput, entry: PromotionValueVpTerrainEntry, prior: Double, feature: Boolean): Double {
    val mobile = input.mobile.coerceIn(1, 20)
    val recon = input.recon.coerceIn(1, 20)
    val weight = 2 * mobile + recon
    var value = prior
    if (entry.movementCost > 1 && !entry.ownIgnoreIn && !input.ignoreTerrainCost) {
        if (entry.ignoreIn) {
            var extra = weight.toDouble()
            extra *= 8
            if (input.gainsXpFromScouting) extra *= 3
            if (entry.ownIgnoreFrom) extra *= 0.5
            value += extra
        }
        if (entry.ignoreFrom) {
            var extra = weight.toDouble()
            extra *= 4
            if (input.gainsXpFromScouting) extra *= 3
            value += extra
        }
    }
    if (entry.doubleMove && !entry.ownDoubleMove) {
        var extra = weight.toDouble()
        extra *= 8
        if (input.gainsXpFromScouting) extra *= 3
        if (input.ignoreTerrainCost) extra *= 0.5
        value += extra
    }
    if (entry.halfMove && !entry.ownHalfMove) {
        var extra = (if (feature) weight else 3 * mobile).toDouble()
        extra *= if (feature) -5 else -8
        if (feature) extra *= maxOf(1, input.numAttacks)
        if (input.gainsXpFromScouting) extra *= 2
        value += extra
    }
    if (entry.extraMove && !entry.ownExtraMove) {
        var extra = (if (feature) weight else 3 * mobile).toDouble()
        extra *= -5
        if (feature) extra *= maxOf(1, input.numAttacks)
        if (input.gainsXpFromScouting) extra *= 1.8
        value += extra
    }
    return value
}
