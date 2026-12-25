package com.onda.seaglass

import com.onda.seaglass.playback.SleepFade
import com.onda.seaglass.playback.MixVolumes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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

    /** The fade against a clock of our own: what happened, and when. */
    private class Night(var now: Long = 0) {
        val told = mutableListOf<Pair<Long, String>>()
        val volumes = mutableListOf<Float>()
        suspend fun run(end: Long, fades: Boolean = true, stopAt: Long = Long.MAX_VALUE) = SleepFade.run(
            end, now = { now }, wait = { now += it; if (now >= stopAt) throw CancellationException() }, fades = { fades },
            quiet = { volumes += it }, minutes = { told += now to "$it" }, pause = { told += now to "pause at ${volumes.lastOrNull()}" },
        )
    }

    @Test
    fun itPausesInSilenceThenGivesTheVolumeBack() = runBlocking {
        val night = Night()
        night.run(3 * 60_000L)
        assertEquals(listOf(0L to "3", 60_000L to "2", 120_000L to "1"), night.told.dropLast(1))
        val (at, pause) = night.told.last()
        assertEquals(3 * 60_000L, at)
        assertEquals("silent before it pauses, and the volume isn't given back until after", "pause at 0.0", pause)
        assertEquals("the next song is heard", 1f, night.volumes.last(), 0f)
        assertEquals("the last twenty seconds only", SleepFade.LENGTH_MS / SleepFade.STEP_MS, night.volumes.size - 2L)
        assertTrue(night.now > at)
    }

    @Test
    fun turnedOffHalfWayTheMusicComesBack() = runBlocking {
        val night = Night()
        runCatching { night.run(60_000, stopAt = 50_000) }
        assertTrue("no pause", night.told.none { "pause" in it.second })
        assertTrue(night.volumes.any { it < 0.5f })
        assertEquals(1f, night.volumes.last(), 0f)
    }

    @Test
    fun withASoundThatMustntChangeItOnlyPauses() = runBlocking {
        val night = Night()
        night.run(60_000, fades = false)
        assertTrue("bit-perfect output: the volume is left alone", night.volumes.all { it == 1f })
        assertEquals(60_000L, night.told.last().first)
    }

    @Test
    fun aTimerAlreadyOverDoesNothing() = runBlocking {
        val night = Night(now = 100_000)
        night.run(90_000)
        assertTrue(night.told.none { "pause" in it.second })
    }

    @Test
    fun aMixGoesDownWithTheRestWithoutAJump() {
        var main = 0f
        var hidden = 0f
        val volumes = MixVolumes({ main = it }, { hidden = it })
        volumes.main = 0.8f
        volumes.hidden = 0.4f
        assertEquals(0.8f, main, 0f)
        volumes.quiet = 0.5f
        assertEquals("both players, of what the mix gives them", listOf(0.4f, 0.2f), listOf(main, hidden))
        // The mix goes on while it fades: its own changes stay under the timer's.
        volumes.main = 0f
        volumes.hidden = 1f
        assertEquals(listOf(0f, 0.5f), listOf(main, hidden))
        volumes.quiet = 1f
        assertEquals(listOf(0f, 1f), listOf(main, hidden))
    }
}
