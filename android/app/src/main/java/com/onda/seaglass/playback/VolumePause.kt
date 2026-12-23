package com.onda.seaglass.playback

/**
 * "Pausa quando il volume è a zero": pauses the music when the phone's volume goes to zero and plays it
 * again when it's raised, but only music this paused (not what the user paused), and only for a while:
 * the volume raised an hour later is for something else.
 */
class VolumePause {
    enum class Action { NONE, PAUSE, RESUME }

    /** When the volume paused the music (milliseconds); null when it isn't paused by it. */
    private var pausedAt: Long? = null

    /** The phone's volume is now [level] ([now]: any clock, in milliseconds). */
    fun changed(level: Int, playing: Boolean, now: Long = 0): Action {
        if (level <= 0) {
            if (!playing) return Action.NONE
            pausedAt = now
            return Action.PAUSE
        }
        val since = pausedAt ?: return Action.NONE
        pausedAt = null
        return if (!playing && now - since <= RESUME_WITHIN_MS) Action.RESUME else Action.NONE
    }

    /** Music that starts again by other means is the user's from there on. */
    fun playbackChanged(playing: Boolean) {
        if (playing) pausedAt = null
    }

    companion object {
        const val RESUME_WITHIN_MS = 10 * 60_000L
    }
}
