package com.onda.seaglass.playback

import com.onda.seaglass.data.SongTransition
import com.onda.seaglass.playback.automix.TransitionPlan

/**
 * "Dissolvenza incrociata" and the choice it is one of, apart from the players so that it can be checked
 * without a phone (`PlainCrossfadeCheck`).
 */
internal object PlainCrossfade {
    /** Seconds the hidden player needs to be ready to take a song over. */
    const val READY = 2.5

    /** Seconds before a transition when the hidden player begins to load what it will play. */
    const val LEAD = 20.0

    /** What is chosen in the settings: a transition readied for another choice starts over. */
    data class Choice(val mode: SongTransition, val seconds: Double)

    /**
     * The crossfade over a song's last [chosen] seconds, seen from [position]. With less left than that (a
     * seek near the end, or the seconds raised there) a shorter one, as on the iPhone; with too little even
     * for that, one already gone by: the song ends as it is.
     */
    fun plan(duration: Double, position: Double, chosen: Double): TransitionPlan {
        val left = duration - position - READY
        val seconds = if (left < chosen && left >= 1) left else chosen
        return TransitionPlan(
            style = TransitionPlan.Style.BLEND, outStart = duration - seconds, outEnd = duration,
            inStart = 0.0, incomingRate = 1.0,
        )
    }

    /** Whether two songs of one album stay as the album has them: with AutoMix. A crossfade was asked for between any two. */
    fun keepsAlbum(mode: SongTransition, sameAlbum: Boolean): Boolean = sameAlbum && mode == SongTransition.AUTOMIX

    /** Whether what the hidden player was readied for ([readied], null: nothing yet) is still what is chosen. */
    fun keeps(readied: Choice?, now: Choice): Boolean = readied == null || readied == now
}
