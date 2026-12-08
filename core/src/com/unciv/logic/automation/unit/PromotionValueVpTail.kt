package com.unciv.logic.automation.unit

/**
 * CvUnit::AI_promotionValue (V:CvUnit.cpp:33399-33532). VP tests the unit's own
 * open-from total when discounting rough-from, not its rough-from total. The melee
 * max-HP branch retains VP's literal multiplication by one. The J2 terms follow;
 * the conditional modifier and final cast remain omitted.
 */
internal fun promotionValueVpTail(input: PromotionValueVpInput, prior: Double): Double {
    val offense = input.offense.coerceIn(1, 20)
    val defense = input.defense.coerceIn(1, 20)
    val city = input.cityDefense.coerceIn(1, 20)
    val mobile = input.mobile.coerceIn(1, 20)
    val recon = input.recon.coerceIn(1, 20)
    val naval = input.naval.coerceIn(1, 20)
    var value = prior
    if (input.openFromPercent != 0) {
        var extra = (input.openFromPercent + input.ownOpenFromPercent.toDouble()) * (offense + defense + mobile)
        extra *= 0.3
        if (input.mounted) extra *= 2
        value += extra
    }
    if (input.roughFromPercent != 0) {
        var extra = (input.roughFromPercent + input.ownRoughFromPercent.toDouble()) * (offense + 2 * defense)
        extra *= 0.3
        if (input.ownOpenFromPercent != 0) extra *= 0.5
        value += extra
    }
    if (input.reconChange != 0) {
        var extra = (input.reconChange * (3 * recon)).toDouble()
        extra *= 5
        value += extra
    }
    if (input.goldenAgeValueFromKills != 0) {
        var extra = (input.goldenAgeValueFromKills * (2 * offense + defense)).toDouble()
        extra *= 0.2
        value += extra
    }
    if (input.attackFullyHealedMod != 0) {
        var extra = (input.attackFullyHealedMod + input.ownAttackFullyHealedMod.toDouble()) * (defense + 2 * city)
        if (input.canAttackRanged) extra *= 0.3 else extra *= 0.15
        value += extra
    }
    if (input.maxHitPointsModifier != 0) {
        var extra: Double
        if (input.canAttackRanged) {
            extra = (input.maxHitPointsModifier * (offense + defense + city)).toDouble()
            extra *= 0.5
        } else {
            extra = (input.maxHitPointsModifier * (2 * offense + defense)).toDouble()
            extra *= 1
        }
        value += extra
    }
    if (input.noSupply && !input.ownNoSupply) {
        var extra = (naval + 2 * offense).toDouble()
        extra *= 5
        value += extra
    }
    return promotionValueVpTailLands(input, value, offense, defense, city, mobile, recon)
}

private fun promotionValueVpTailLands(
    input: PromotionValueVpInput, prior: Double, offense: Int, defense: Int, city: Int, mobile: Int, recon: Int,
): Double {
    var value = prior
    if (input.friendlyLandsModifier != 0) {
        var extra = (input.friendlyLandsModifier + input.ownFriendlyLandsModifier.toDouble()) * (defense + 2 * city)
        extra *= 0.3
        value += extra
    }
    if (input.capitalDefenseModifier != 0) {
        var extra = (input.capitalDefenseModifier + input.ownCapitalDefenseModifier.toDouble()) * (3 * city)
        extra *= 0.2
        value += extra
    }
    if (input.friendlyLandsAttackModifier != 0) {
        var extra = (input.friendlyLandsAttackModifier + input.ownFriendlyLandsAttackModifier.toDouble()) * (defense + 2 * city)
        extra *= 0.15
        value += extra
    }
    if (input.gainsXpFromSpotting && !input.ownGainsXpFromSpotting) {
        var extra = (input.visibilityRange + input.baseMoves).toDouble()
        extra *= 3 * recon
        extra *= 5
        value += extra
    }
    if (input.xpFromPillaging > 0) {
        var extra = (input.xpFromPillaging * (offense + 2 * mobile)).toDouble()
        extra *= input.baseMoves
        if (input.ownFreePillageMoves) extra *= 2
        value += extra
    }
    if (input.extraXpOnKill > 0) {
        var extra = (input.extraXpOnKill * (offense + 2 * defense)).toDouble()
        extra *= 0.5
        value += extra
    }
    return promotionValueVpFinal(input, value)
}
