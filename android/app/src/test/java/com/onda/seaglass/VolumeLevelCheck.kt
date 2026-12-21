package com.onda.seaglass

import com.onda.seaglass.data.Streams
import com.onda.seaglass.data.VolumeLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10
import kotlin.math.pow

/** "Livello del volume", as on the iPhone: the volume "Volume uniforme" gives a song at each level. */
class VolumeLevelCheck {
    private fun db(value: Double) = 10.0.pow(-value / 20).toFloat()

    @Test
    fun normalIsYouTubesReferenceAsBefore() {
        assertEquals(1f, VolumeLevel.NORMAL.gain(null))
        assertEquals(1f, VolumeLevel.NORMAL.gain(-3.0))
        assertEquals(db(6.0), VolumeLevel.NORMAL.gain(6.0), 0.0001f)
        assertEquals(db(20.0), VolumeLevel.NORMAL.gain(30.0), 0.0001f)
        // The player's default level is the normal one.
        assertEquals(VolumeLevel.NORMAL.gain(6.0), Streams.gain(6.0), 0f)
    }

    @Test
    fun loudAndQuietMoveTheTarget() {
        assertEquals(db(3.0), VolumeLevel.LOUD.gain(6.0), 0.0001f)
        assertEquals(1f, VolumeLevel.LOUD.gain(2.0))
        assertEquals(1f, VolumeLevel.LOUD.gain(null))
        assertEquals(db(11.0), VolumeLevel.QUIET.gain(6.0), 0.0001f)
        assertEquals(db(5.0), VolumeLevel.QUIET.gain(null), 0.0001f)
        assertEquals(1f, VolumeLevel.QUIET.gain(-6.0))
    }

    @Test
    fun levelsStayInOrderAndNeverClip() {
        var value = -10.0
        while (value <= 25.0) {
            val loud = VolumeLevel.LOUD.gain(value)
            val normal = VolumeLevel.NORMAL.gain(value)
            val quiet = VolumeLevel.QUIET.gain(value)
            assertTrue("in order at $value dB", loud >= normal && normal >= quiet && loud <= 1f && quiet > 0f)
            value += 0.5
        }
        // The song's details say the lowering that plays.
        assertEquals(-20 * log10(VolumeLevel.QUIET.gain(4.0).toDouble()), VolumeLevel.QUIET.lowering(4.0), 0.01)
        assertEquals(0.0, VolumeLevel.LOUD.lowering(1.0), 0.0)
    }
}
