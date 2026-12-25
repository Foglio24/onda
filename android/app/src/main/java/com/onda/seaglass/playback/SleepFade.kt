package com.onda.seaglass.playback

/**
 * The sleep timer's end: over its last [LENGTH_MS] the music goes down little by little, then pauses, so it
 * doesn't stop dead on someone falling asleep. The same file on Android and Windows.
 */
object SleepFade {
    const val LENGTH_MS = 20_000L
    /** How often the volume is set while it goes down: a step no one can hear. */
    const val STEP_MS = 100L

    /** How loud the music plays [leftMs] before the pause, of its own volume: the ear hears the square go down evenly. */
    fun gain(leftMs: Long): Float {
        val left = (leftMs.toFloat() / LENGTH_MS).coerceIn(0f, 1f)
        return left * left
    }
}
