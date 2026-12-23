package com.onda.seaglass.audio

import com.onda.seaglass.audio.Player.Repeat

/**
 * "Pausa quando il volume è a zero": pauses the music when Seaglass's volume goes to zero and plays it
 * again when it's raised, but only music this paused (not what the user paused), and only for a while:
 * the volume raised an hour later is for something else.
 */
class VolumePause {
    enum class Action { NONE, PAUSE, RESUME }

    /** When the volume paused the music (milliseconds); null when it isn't paused by it. */
    private var pausedAt: Long? = null

    /** The volume is now [level] ([now]: any clock, in milliseconds). */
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

/** The order of the queue's songs. */
object QueueOrder {
    /** What a queue gets before it ends. */
    enum class More { NOTHING, SHUFFLE, RADIO }

    /**
     * What to add to a queue with [left] songs after the one playing: all of them again when it's shuffled
     * with "Mischia persistente" ([shuffleAgain]), else the radio, three songs from the end as on the Mac.
     */
    fun more(left: Int, repeat: Repeat, shuffleAgain: Boolean, autoRadio: Boolean): More = when {
        repeat == Repeat.ONE -> More.NOTHING
        shuffleAgain -> if (left <= 1) More.SHUFFLE else More.NOTHING
        autoRadio && repeat == Repeat.OFF && left <= 2 -> More.RADIO
        else -> More.NOTHING
    }

    /**
     * "Mischia persistente": every song of [queue] again, each once, in a new random order that doesn't
     * open with [last], the song that comes just before it. Nothing for a queue of a single song.
     */
    fun <T, K> anotherRound(queue: List<T>, last: K, random: kotlin.random.Random = kotlin.random.Random, key: (T) -> K): List<T> {
        val round = queue.distinctBy(key).shuffled(random)
        if (round.size < 2) return emptyList()
        return if (key(round.first()) == last) round.drop(1) + round.first() else round
    }
}
