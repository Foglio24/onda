package com.onda.seaglass.data

import kotlin.math.log10
import kotlin.test.Test
import kotlin.test.assertEquals

/** "Livello del volume", as on the iPhone (Tools/VolumeLevelCheck) and Android (VolumeLevelCheck). */
class VolumeLevelTest {
    private fun decibels(gain: Float) = 20 * log10(gain.toDouble())

    @Test
    fun normalKeepsTheOldVolumeUniforme() {
        assertEquals(1f, Streams.gain(null), "unmeasured songs stay as they are")
        assertEquals(1f, Streams.gain(-3.0), "quieter songs are never made louder")
        assertEquals(-6.0, decibels(Streams.gain(6.0)), 0.01)
        assertEquals(-20.0, decibels(Streams.gain(30.0)), 0.01, "at most 20 dB down")
        assertEquals(Streams.gain(6.0), Streams.gain(6.0, "normal"))
        assertEquals(Streams.gain(6.0), Streams.gain(6.0, "something new"), "an unknown value plays as Normal")
    }

    @Test
    fun loudLetsSongsThreeDecibelsAboveYouTube() {
        assertEquals(1f, Streams.gain(2.5, "loud"), "up to -11 LUFS nothing changes")
        assertEquals(-3.0, decibels(Streams.gain(6.0, "loud")), 0.01)
        assertEquals(1f, Streams.gain(null, "loud"))
    }

    @Test
    fun quietBringsEverySongToMinusNineteen() {
        assertEquals(-5.0, decibels(Streams.gain(null, "quiet")), 0.01, "unmeasured songs count as -14 LUFS")
        assertEquals(-11.0, decibels(Streams.gain(6.0, "quiet")), 0.01)
        assertEquals(-1.0, decibels(Streams.gain(-4.0, "quiet")), 0.01)
        assertEquals(1f, Streams.gain(-6.0, "quiet"), "already below -19 LUFS: as it is")
    }
}
