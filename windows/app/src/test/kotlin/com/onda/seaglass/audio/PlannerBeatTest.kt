package com.onda.seaglass.audio

import com.onda.seaglass.audio.automix.MixOptions
import com.onda.seaglass.audio.automix.Planner
import com.onda.seaglass.audio.automix.TransitionPlan
import com.onda.seaglass.audio.automix.WindowAnalysis
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Where AutoMix may put two songs' beats together: only where both are sure (Android's `PlannerCheck`). */
class PlannerBeatTest {
    private val duration = 240.0

    /** 80 seconds of a steady song at [bpm] from [start], its beats marked and in time. */
    private fun window(bpm: Double, start: Double): WindowAnalysis {
        val beats = generateSequence(start + 0.2) { it + 60 / bpm }.takeWhile { it < start + 80 }.toList()
        return WindowAnalysis(
            start, start + 80, bpm, beats, beats.filterIndexed { i, _ -> i % 4 == 0 }, 0.9, start, start + 80, List(320) { -14f },
            gridFit = 0.9, beatPulse = List(beats.size) { 1f }, beatOffset = List(beats.size) { 0 }, beatBass = List(beats.size) { 0f },
        )
    }

    private val outgoing = window(124.0, 160.0)
    private val incoming = window(126.0, 0.0)

    private fun plan(next: WindowAnalysis, playing: WindowAnalysis = outgoing, options: MixOptions = MixOptions(), notBefore: Double = 0.0) =
        Planner.plan(playing, duration, next, options, notBefore)

    private fun matched(next: WindowAnalysis) = plan(next).style == TransitionPlan.Style.BEAT_MATCHED

    @Test
    fun matchesOnlyWhereTheBeatIsSure() {
        assertTrue(matched(incoming))
        // A weaker grid is enough where the mix's own beats are marked and in time, as on the iPhone…
        val local = incoming.copy(gridFit = 0.45)
        assertTrue(matched(local))
        // …not where they wander off it, nor where nothing marks them, nor without a grid at all.
        assertTrue(!matched(local.copy(beatOffset = List(local.beats.size) { if (it % 2 == 0) 60 else -5 })))
        assertTrue(!matched(local.copy(beatPulse = List(local.beats.size) { 0.1f })))
        assertTrue(!matched(incoming.copy(gridFit = 0.1)))
        // The playing song's beats count as much.
        assertTrue(plan(incoming, outgoing.copy(gridFit = 0.1)).style != TransitionPlan.Style.BEAT_MATCHED)
    }

    @Test
    fun aShorterMixWhereOnlyItsBarsAreSure() {
        // The next song keeps its beat for 20 s, then loses it: 8 bars fit there, 16 don't.
        val short = incoming.copy(gridFit = 0.5, beatOffset = incoming.beats.map { if (it > 20) 70 else 0 })
        val plan = plan(short)
        assertEquals(TransitionPlan.Style.BEAT_MATCHED, plan.style)
        assertEquals(8, plan.bars)
    }

    @Test
    fun leavesAnEndingThatLosesItsBeat() {
        // The last [seconds] slow down: the beats there drift off the grid.
        fun slowing(seconds: Double) =
            outgoing.copy(gridFit = 0.5, beatOffset = outgoing.beats.map { if (it > duration - seconds) 70 else 0 })
        val plan = plan(incoming, slowing(18.0), MixOptions(maxBars = 8))
        assertEquals(TransitionPlan.Style.BEAT_MATCHED, plan.style)
        assertTrue(plan.outEnd in 217.0..228.0, "ends at ${plan.outEnd}")
        // Never more than half a minute of the song left out.
        assertTrue(plan(incoming, slowing(45.0)).style != TransitionPlan.Style.BEAT_MATCHED)
    }

    @Test
    fun theSpeedComesFromTheBeatsInTheMix() {
        // The windows' tempo a percent out (as a wandering intro makes it): the beats themselves give the speed.
        val plan = plan(incoming.copy(tempo = 126 * 1.012))
        assertEquals(TransitionPlan.Style.BEAT_MATCHED, plan.style)
        assertEquals(124.0 / 126.0, plan.incomingRate, 0.0005)
        val worst = outgoing.beats.filter { it >= plan.outStart - 0.01 && it <= plan.outEnd + 0.01 }.maxOf { beat ->
            val at = plan.inStart + (beat - plan.outStart) * plan.incomingRate
            incoming.beats.minOf { abs(it - at) }
        }
        assertTrue(worst < 0.02, "beats off by ${worst * 1000} ms")
    }

    @Test
    fun halfAndDoubleTemposStillMatch() {
        val plan = plan(window(62.5, 0.0))
        assertEquals(TransitionPlan.Style.BEAT_MATCHED, plan.style)
        assertEquals(124.0 / 125.0, plan.incomingRate, 0.001)
    }

    @Test
    fun neverPlansAMixForAPartAlreadyPlayed() {
        // The song is at 215 s: 16 bars (31 s) from the end would have started at 209 s, 8 bars still fit.
        val plan = plan(incoming, notBefore = 215.0)
        assertEquals(TransitionPlan.Style.BEAT_MATCHED, plan.style)
        assertEquals(8, plan.bars)
        assertTrue(plan.outStart >= 215.0, "starts at ${plan.outStart}")
    }
}
