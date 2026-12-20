package com.onda.seaglass

import com.onda.seaglass.core.L10n
import com.onda.seaglass.playback.PlaybackTempo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.NumberFormat

/** The tempo fader's values, as the iPhone's PlaybackTempo: snapped, kept in range, and written with their sign. */
class PlaybackTempoCheck {
    @Test
    fun snapsToTheDetentAndTheRange() {
        // To the nearest 0.1 %.
        assertEquals(0.045, PlaybackTempo.snapped(0.04512, 0.15), 1e-12)
        assertEquals(-0.012, PlaybackTempo.snapped(-0.01249, 0.15), 1e-12)
        // Close to 0 is 0, the fader's detent.
        assertEquals(0.0, PlaybackTempo.snapped(0.0024, 0.15), 0.0)
        assertEquals(0.0, PlaybackTempo.snapped(-0.002, 0.15), 0.0)
        assertEquals(0.003, PlaybackTempo.snapped(0.003, 0.15), 1e-12)
        // Never beyond the range, and nothing that isn't a number.
        assertEquals(0.15, PlaybackTempo.snapped(0.4, 0.15), 0.0)
        assertEquals(-0.08, PlaybackTempo.snapped(-0.2, 0.08), 0.0)
        assertEquals(0.0, PlaybackTempo.snapped(Double.NaN, 0.15), 0.0)
    }

    @Test
    fun readsTheStoredRange() {
        // A float keeps 0.15 as 0.150000006; anything else is the default range.
        assertEquals(0.15, PlaybackTempo.limitOf(0.15f.toDouble()), 0.0)
        assertEquals(0.5, PlaybackTempo.limitOf(0.5f.toDouble()), 0.0)
        assertEquals(0.08, PlaybackTempo.limitOf(0.08f.toDouble()), 0.0)
        assertEquals(PlaybackTempo.DEFAULT_LIMIT, PlaybackTempo.limitOf(0.0), 0.0)
        assertEquals(PlaybackTempo.DEFAULT_LIMIT, PlaybackTempo.limitOf(0.3), 0.0)
    }

    @Test
    fun writesThePercentWithItsSign() {
        // In the app's language (here the computer's): the number as it writes it, with the sign before it.
        val format = NumberFormat.getPercentInstance(L10n.locale).apply { maximumFractionDigits = 1 }
        assertEquals("+" + format.format(0.045), PlaybackTempo.percent(0.045))
        assertEquals("\u2212" + format.format(0.15), PlaybackTempo.percent(-0.15))
        assertEquals(format.format(0.0), PlaybackTempo.percent(0.0))
        assertTrue(PlaybackTempo.percent(0.045).contains("4"))
    }
}
