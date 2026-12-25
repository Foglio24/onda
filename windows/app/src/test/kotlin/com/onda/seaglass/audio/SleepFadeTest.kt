package com.onda.seaglass.audio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

/** The sleep timer's end: the music goes down little by little, with no step anyone could hear. */
class SleepFadeTest {
    @Test
    fun itStartsFullAndEndsSilent() {
        assertEquals(1f, SleepFade.gain(SleepFade.LENGTH_MS), 0f)
        assertEquals(1f, SleepFade.gain(SleepFade.LENGTH_MS * 3), 0f, "nothing before it")
        assertEquals(0f, SleepFade.gain(0), 0f)
        assertEquals(0f, SleepFade.gain(-50), 0f)
    }

    @Test
    fun noStepIsHeard() {
        var last = 1f
        for (left in SleepFade.LENGTH_MS downTo 0 step SleepFade.STEP_MS) {
            val gain = SleepFade.gain(left)
            assertTrue(gain <= last, "never louder again")
            assertTrue(last - gain < 0.012f, "a small step at $left: ${last - gain}")
            last = gain
        }
        assertEquals(0f, last, 0f)
        assertTrue(SleepFade.gain(SleepFade.LENGTH_MS / 2) in 0.2f..0.4f, "half way it's clearly lower, not gone")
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
        assertEquals("pause at 0.0", pause, "silent before it pauses, and the volume isn't given back until after")
        assertEquals(1f, night.volumes.last(), 0f, "the next song is heard")
        assertEquals(SleepFade.LENGTH_MS / SleepFade.STEP_MS, night.volumes.size - 2L, "the last twenty seconds only")
        assertTrue(night.now > at)
    }

    @Test
    fun turnedOffHalfWayTheMusicComesBack() = runBlocking {
        val night = Night()
        runCatching { night.run(60_000, stopAt = 50_000) }
        assertTrue(night.told.none { "pause" in it.second }, "no pause")
        assertTrue(night.volumes.any { it < 0.5f })
        assertEquals(1f, night.volumes.last(), 0f)
    }

    @Test
    fun withASoundThatMustntChangeItOnlyPauses() = runBlocking {
        val night = Night()
        night.run(60_000, fades = false)
        assertTrue(night.volumes.all { it == 1f }, "bit-perfect output: the volume is left alone")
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
        assertEquals(listOf(0.4f, 0.2f), listOf(main, hidden), "both players, of what the mix gives them")
        // The mix goes on while it fades: its own changes stay under the timer's.
        volumes.main = 0f
        volumes.hidden = 1f
        assertEquals(listOf(0f, 0.5f), listOf(main, hidden))
        volumes.quiet = 1f
        assertEquals(listOf(0f, 1f), listOf(main, hidden))
    }
}
