package com.onda.seaglass.playback

import com.onda.seaglass.account.Account
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.room.ListenTogether
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The songs' tempo, as on the iPhone (PlaybackTempo.swift) and as a DJ app's tempo fader: faster or
 * slower by up to 15 % (or 8, 25 or 50 %), with the key lock on (the voice keeps its pitch: the audio
 * is time-stretched) or off (as on a turntable: faster is higher, slower is lower). It stays until it's
 * set back to 0. It is Premium, as on the iPhone; while it is changed, AutoMix and the crossfade pause
 * (see [Transitions]), and bit-perfect output, which passes the samples as they are, plays the song's
 * own tempo.
 */
object PlaybackTempo {
    /** The fader's ranges, either way. */
    val ranges = listOf(0.08, 0.15, 0.25, 0.5)
    const val DEFAULT_LIMIT = 0.15

    /** A stored range read back: one of [ranges] (a float keeps them only to about 1e-7), else the default. */
    fun limitOf(stored: Double): Double = ranges.firstOrNull { abs(it - stored) < 1e-4 } ?: DEFAULT_LIMIT

    /**
     * A tempo to the nearest 0.1 %, kept within [limit], with values close to 0 back on 0 (the fader's
     * detent), as on the iPhone.
     */
    fun snapped(value: Double, limit: Double): Double {
        if (!value.isFinite()) return 0.0
        val clamped = value.coerceIn(-limit, limit)
        val rounded = (clamped * 1000).roundToLong() / 1000.0
        return if (abs(rounded) < 0.003) 0.0 else rounded
    }

    /** The tempo that plays: the one set, unless Premium is locked, bit-perfect output is on or others are listening too. */
    fun effective(): Double = if (Account.unlocks() && !BitPerfect.active && !ListenTogether.inRoom) Prefs.tempo.value else 0.0

    /** "+4.5%", "−15%", "0%", in the app's language. */
    fun percent(value: Double, digits: Int = 1): String {
        val format = NumberFormat.getPercentInstance(com.onda.seaglass.core.L10n.locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = digits
        }
        val text = format.format(abs(value))
        return when {
            value > 0 -> "+$text"
            value < 0 -> "\u2212$text"
            else -> text
        }
    }
}
