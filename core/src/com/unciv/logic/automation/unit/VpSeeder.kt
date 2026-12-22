package com.unciv.logic.automation.unit

/** VP's unsigned 32-bit hash (V:CvRandom.h:20-25). */
fun hash32(input: UInt): UInt {
    val state = input * 747796405u + 2891336453u
    val word = ((state shr ((state shr 28).toInt() + 4)) xor state) * 277803737u
    return (word shr 22) xor word
}

/** Immutable VP seeder (V:CvRandom.h:41-90). */
@JvmInline
value class VpSeeder private constructor(val bits: UInt) {
    companion object {
        /** Preserve raw bits (V:CvRandom.h:48-53). */
        fun fromRaw(bits: UInt) = VpSeeder(bits)

        /** Hash an integer's bits (V:CvRandom.h:45). */
        fun of(value: Int) = VpSeeder(hash32(value.toUInt()))
    }

    /** Mix already-hashed seeder bits (V:CvRandom.h:55-70). */
    fun mix(other: VpSeeder): VpSeeder = mixRaw(other.bits)

    /** Hash the integer before mixing (V:CvRandom.h:55-64). */
    fun mix(other: Int): VpSeeder = mixRaw(hash32(other.toUInt()))

    private fun mixRaw(other: UInt) = VpSeeder(bits xor (other + 0x9e3779b9u + (bits shl 6) + (bits shr 2)))
}

/** Stateless game random bits (V:CvGame.cpp:10126-10131). */
fun randCore(mapSeed: UInt, gameTurn: Int, extra: VpSeeder): UInt =
    VpSeeder.fromRaw(mapSeed).mix(VpSeeder.of(gameTurn)).mix(extra).bits

/** Unsigned exclusive limit (V:CvGame.cpp:10133-10138). */
fun urandLimitExclusive(mapSeed: UInt, gameTurn: Int, limit: UInt, extra: VpSeeder): UInt {
    require(limit != 0u)
    return randCore(mapSeed, gameTurn, extra) % limit
}

/** Signed exclusive range with unsigned width and addition (V:CvGame.cpp:10165-10169). */
fun randRangeExclusive(mapSeed: UInt, gameTurn: Int, min: Int, max: Int, extra: VpSeeder): Int {
    require(min < max)
    return (urandLimitExclusive(mapSeed, gameTurn, max.toUInt() - min.toUInt(), extra) + min.toUInt()).toInt()
}

/** Signed inclusive range; UINT_MAX width returns the full core (V:CvGame.cpp:10140-10150,10171-10175). */
fun randRangeInclusive(mapSeed: UInt, gameTurn: Int, min: Int, max: Int, extra: VpSeeder): Int {
    require(min <= max)
    val width = max.toUInt() - min.toUInt()
    val random = randCore(mapSeed, gameTurn, extra)
    return ((if (width == UInt.MAX_VALUE) random else random % (width + 1u)) + min.toUInt()).toInt()
}

/** VP plot seed, with coordinates already converted to VP coordinates (V:CvPlot.cpp:16444-16447). */
fun plotSeed(x: Int, y: Int): VpSeeder = VpSeeder.of((x.toUInt() * 17u + y.toUInt() * 23u).toInt())

/**
 * Promotion draw (V:CvUnit.cpp:32089-32091); the source guards it with `if (iValue > 0)`.
 *
 * VP uses a uint32 map seed, odd-r coordinates, getGameTurn and a database promotion ID. The Historia selector
 * instead supplies the low 32 seed bits, its stored hex coordinates (including negatives), current turn, and
 * FNV-1a of the untranslated promotion name. Name collisions share a draw; candidates remain distinct.
 * All inputs are explicit; no random stream is consumed.
 */
fun promotionDraw(mapSeed: UInt, gameTurn: Int, plotX: Int, plotY: Int, promotionIndex: Int, value: Int): Int {
    require(value > 0)
    val extra = VpSeeder.fromRaw(0xe1bc5321u).mix(plotSeed(plotX, plotY)).mix(promotionIndex)
    return randRangeExclusive(mapSeed, gameTurn, 0, value, extra)
}
