package com.onda.seaglass

import com.onda.seaglass.playback.SleepFade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sleep timer's end: the music goes down little by little, with no step anyone could hear. */
class SleepFadeCheck {
    @Test
    fun itStartsFullAndEndsSilent() {
        assertEquals(1f, SleepFade.gain(SleepFade.LENGTH_MS), 0f)
        assertEquals("nothing before it", 1f, SleepFade.gain(SleepFade.LENGTH_MS * 3), 0f)
        assertEquals(0f, SleepFade.gain(0), 0f)
        assertEquals(0f, SleepFade.gain(-50), 0f)
    }

    @Test
    fun noStepIsHeard() {
        var last = 1f
        for (left in SleepFade.LENGTH_MS downTo 0 step SleepFade.STEP_MS) {
            val gain = SleepFade.gain(left)
            assertTrue("never louder again", gain <= last)
            assertTrue("a small step at $left: ${last - gain}", last - gain < 0.012f)
            last = gain
        }
        assertEquals(0f, last, 0f)
        assertTrue("half way it's clearly lower, not gone", SleepFade.gain(SleepFade.LENGTH_MS / 2) in 0.2f..0.4f)
    }
}
