package com.unciv.logic.automation.unit

/**
 * CvUnit::AI_promotionValue (V:CvUnit.cpp:33534-33609). The goody-hut source
 * computes an intermediate then discards it: it adds candidate plus recon instead.
 * The option input is true when huts are enabled. The conditional modifier and
 * final cast beginning at V:CvUnit.cpp:33611 are not yet ported.
 */
internal fun promotionValueVpFinal(input: PromotionValueVpInput, prior: Double): Double {
    val offense = input.offense.coerceIn(1, 20)
    val defense = input.defense.coerceIn(1, 20)
    val city = input.cityDefense.coerceIn(1, 20)
    val recon = input.recon.coerceIn(1, 20)
    val ranged = input.ranged.coerceIn(1, 20)
    val naval = input.naval.coerceIn(1, 20)
    var value = prior
    if (input.goodyHutYieldBonus != 0 && input.goodyHutsEnabled)
        value += input.goodyHutYieldBonus + recon
    if (input.captureDefeatedEnemyChance != 0) {
        var extra = (input.captureDefeatedEnemyChance * (2 * offense + defense)).toDouble()
        extra *= 0.5
        value += extra
    }
    if (input.friendlyHealChange != 0) {
        val own = (input.ownFriendlyHeal + input.ownSameTileHeal).toDouble()
        var extra = (input.friendlyHealChange + own) * (naval + 2 * city)
        extra *= 0.5 + 0.5 * input.damage / maxOf(1, input.maxHitPoints)
        if (input.ownAlwaysHeal) extra *= 4
        if (input.plotOwnerAtWar) extra *= 0.5
        value += extra
    }
    if (input.cityDefensePercent != 0) {
        var extra = (input.cityDefensePercent + input.ownCityDefensePercent.toDouble()) * (3 * city)
        extra *= 0.2
        value += extra
    }
    if (input.hillsAttackPercent != 0) {
        var extra = (input.hillsAttackPercent + input.ownHillsAttackPercent.toDouble()) * (2 * offense + defense)
        extra *= 0.2
        value += extra
    }
    if (input.hillsDefensePercent != 0) {
        var extra = (input.hillsDefensePercent + input.ownHillsDefensePercent.toDouble()) * (2 * defense + city)
        extra *= 0.2
        value += extra
    }
    if (input.nearbyEnemyCombatMod != 0) {
        var extra = (input.nearbyEnemyCombatMod * (offense + defense + city)).toDouble()
        extra *= 2
        if (input.canAttackRanged) extra *= 0.5
        value += extra
    }
    if (input.nearbyEnemyCombatRange != 0) {
        var extra = (input.nearbyEnemyCombatRange * (offense + 2 * ranged)).toDouble()
        extra *= 20
        if (input.canAttackRanged) extra *= 0.5
        value += extra
    }
    return value
}
