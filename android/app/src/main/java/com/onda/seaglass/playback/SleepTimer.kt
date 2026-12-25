package com.onda.seaglass.playback

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/** The sleep timer: set from the player's screen, kept by [PlaybackService], which ends it (see [SleepFade]). */
object SleepTimer {
    /** The minutes left as the screens show them (-1: the end of the song), or null when it's off. */
    val left = MutableStateFlow<Int?>(null)
    /** When the music pauses, on the clock of the phone's own time since it started. */
    val endsAt = MutableStateFlow<Long?>(null)
    /** Pauses at the end of the song playing. */
    val atSongEnd = MutableStateFlow(false)

    /** Pauses after [minutes]; -1 at the end of the song; null turns it off. */
    fun set(minutes: Int?) {
        left.value = minutes
        atSongEnd.value = minutes == -1
        endsAt.value = minutes?.takeIf { it > 0 }?.let { SystemClock.elapsedRealtime() + it * 60_000L }
    }
}
