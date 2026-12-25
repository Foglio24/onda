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

    /**
     * Counts down to [end] on the clock [now], saying the [minutes] left, then goes down through [quiet] and
     * pauses. The volume comes back only once the music has stopped, or at once if the timer is turned off
     * (the coroutine cancelled). [fades]: whether the volume may be touched at all.
     */
    suspend fun run(
        end: Long, now: () -> Long, wait: suspend (Long) -> Unit, fades: () -> Boolean,
        quiet: (Float) -> Unit, minutes: (Int) -> Unit, pause: () -> Unit,
    ) {
        if (end <= now()) return
        try {
            while (true) {
                val left = end - now()
                if (left <= LENGTH_MS) break
                minutes(((left + 59_999) / 60_000).toInt())
                // Until the minute changes, or the music starts going down.
                wait(minOf((left - 1) % 60_000 + 1, left - LENGTH_MS))
            }
            while (true) {
                val left = end - now()
                if (fades()) quiet(gain(left))
                if (left <= 0) break
                wait(minOf(STEP_MS, left))
            }
            pause()
            wait(AFTER_MS)
        } finally {
            quiet(1f)
        }
    }

    /** What is already on its way to the speaker when the music pauses. */
    private const val AFTER_MS = 500L
}

/**
 * The volumes of the player heard and of the hidden one that mixes with it, both under the sleep timer's:
 * a mix goes on as it was while the music goes down.
 */
class MixVolumes(private val setMain: (Float) -> Unit, private val setHidden: (Float) -> Unit) {
    var main = 1f
        set(value) {
            field = value
            setMain(value * quiet)
        }
    var hidden = 0f
        set(value) {
            field = value
            setHidden(value * quiet)
        }

    /** The sleep timer's (1: none). */
    var quiet = 1f
        set(value) {
            field = value
            setMain(main * value)
            setHidden(hidden * value)
        }
}
