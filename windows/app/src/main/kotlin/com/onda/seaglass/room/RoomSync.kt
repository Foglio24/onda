package com.onda.seaglass.room

import kotlin.math.abs

/** The speed to play at, and where to jump first when a jump is needed. */
data class RoomStep(val rate: Double = 1.0, val jump: Double? = null)

/**
 * How a player that has drifted from the room gets back to it, asked a few times a second. A few hundredths of a
 * second aren't heard as two songs, and a jump is always heard: so a small drift is caught up by playing 2 % faster or
 * slower, 4 % when it's over a tenth of a second (the pitch kept: a change of speed that small goes unnoticed), and only a
 * large one, or the first moment of a song just loaded, by one jump.
 */
class RoomSync {
    private companion object {
        const val STARTS = 0.03
        const val SETTLED = 0.015
        const val SPEED = 0.02
        const val FAR = 0.1
        const val JUMPS = 0.5
        const val JUMPS_WHEN_LOADED = 0.08
        /** Readings waver (the sound card's, mostly): decided on the middle one of the last few. */
        const val READINGS = 5
        const val NEEDED = 3
        /** Seconds between two jumps, doubled each time jumping didn't settle it. */
        const val PAUSE = 3.0
        const val LONGEST_PAUSE = 60.0
    }

    private val drifts = ArrayDeque<Double>()
    private var rate = 1.0
    private var loaded = false
    private var jumped = Double.NEGATIVE_INFINITY
    private var pause = PAUSE
    /** How long a jump takes to be heard here, learned from the last ones, and whether the last is still to be judged. */
    private var jumpTakes = 0.0
    private var judging = false

    /** A song has just been loaded, or started again: nothing heard yet is worth keeping. */
    fun loaded() {
        drifts.clear()
        rate = 1.0
        loaded = true
        judging = false
    }

    /** At [here] (seconds) the room is at [expected] and the player at [actual], or not playing yet (null). */
    fun step(here: Double, expected: Double, actual: Double?): RoomStep {
        if (actual == null) {
            drifts.clear()
            rate = 1.0
            return RoomStep()
        }
        drifts.addLast(actual - expected)
        if (drifts.size > READINGS) drifts.removeFirst()
        if (drifts.size < NEEDED) return RoomStep(rate)
        val drift = drifts.takeLast(if (drifts.size % 2 == 0) drifts.size - 1 else drifts.size).sorted().let { it[it.size / 2] }
        if (judging) {
            judging = false
            jumpTakes = (jumpTakes - drift).coerceIn(0.0, 3.0)
        }
        if (here - jumped > 2 * LONGEST_PAUSE) pause = PAUSE
        if (if (loaded) abs(drift) > JUMPS_WHEN_LOADED else abs(drift) > JUMPS && here - jumped >= pause) {
            if (!loaded && here - jumped < LONGEST_PAUSE) pause = minOf(pause * 2, LONGEST_PAUSE)
            loaded = false
            jumped = here
            judging = true
            drifts.clear()
            rate = 1.0
            return RoomStep(1.0, expected + jumpTakes)
        }
        loaded = false
        rate = when {
            abs(drift) > FAR -> if (drift < 0) 1 + 2 * SPEED else 1 - 2 * SPEED
            drift < -STARTS -> 1 + SPEED
            drift > STARTS -> 1 - SPEED
            rate > 1 && drift < -SETTLED -> 1 + SPEED
            rate < 1 && drift > SETTLED -> 1 - SPEED
            else -> 1.0
        }
        return RoomStep(rate)
    }
}
