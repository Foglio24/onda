package com.onda.seaglass

import com.onda.seaglass.data.PartyPhase
import com.onda.seaglass.playback.automix.MixOptions
import com.onda.seaglass.playback.automix.MixRenderer
import com.onda.seaglass.playback.automix.Pcm
import com.onda.seaglass.playback.automix.Planner
import com.onda.seaglass.playback.automix.TransitionPlan
import com.onda.seaglass.playback.automix.WindowAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** "Durata del mix" and "Passaggio dei bassi": what they change, and that no choice makes the audio jump. */
class AutoMixOptionsCheck {
    private val outgoing = PatternSongs.window(124.0, 180.0, soundUntil = 58.0)
    private val incoming = PatternSongs.window(125.0, 0.0, soundFrom = 1.5)

    private fun plan(options: MixOptions) = Planner.plan(outgoing, 240.0, incoming, options)

    @Test
    fun lengthSetsTheMostBars() {
        assertEquals(8, plan(MixOptions(maxBars = 8)).bars)
        assertEquals(16, plan(MixOptions(maxBars = 16)).bars)
        // 32 bars of these songs don't fit in the minute that is analysed: the longest that does.
        assertEquals(16, plan(MixOptions(maxBars = 32)).bars)
        assertEquals("as before there was a choice", 8, plan(MixOptions()).bars)
    }

    /** Modalità serata: each moment's own length, speed and way of leaving a song. */
    @Test
    fun theEveningsMoments() {
        val plans = PartyPhase.entries.associateWith { plan(MixOptions.of(it)) }
        for ((phase, plan) in plans) {
            assertEquals("$phase", TransitionPlan.Style.BEAT_MATCHED, plan.style)
            assertTrue("$phase: ${plan.bars} bars", plan.bars!! <= phase.maxBars)
        }
        assertEquals("32 bars don't fit in the minute that is analysed", 16, plans.getValue(PartyPhase.WARM_UP).bars)
        assertEquals(16, plans.getValue(PartyPhase.FLOOR).bars)
        assertEquals(8, plans.getValue(PartyPhase.PEAK).bars)
        fun handover(phase: PartyPhase) = plans.getValue(phase).let { it.swapEnd!! - it.swapStart!! }
        assertTrue("the bass passes slowly at first", handover(PartyPhase.WARM_UP) > 2 * handover(PartyPhase.FLOOR))

        // Too far apart to match (30 %): a cut on the downbeat at the peak, never before it.
        val far = PatternSongs.window(95.0, 0.0, soundFrom = 1.5)
        fun apart(options: MixOptions) = Planner.plan(outgoing, 240.0, far, options)
        assertEquals("by itself", TransitionPlan.Style.CUT, apart(MixOptions()).style)
        assertEquals(TransitionPlan.Style.CUT, apart(MixOptions.of(PartyPhase.PEAK)).style)
        assertEquals(TransitionPlan.Style.BLEND, apart(MixOptions.of(PartyPhase.WARM_UP)).style)
        assertEquals(TransitionPlan.Style.BLEND, apart(MixOptions.of(PartyPhase.FLOOR)).style)
    }

    @Test
    fun bassHandoverOffLeavesTheBassAlone() {
        val plan = plan(MixOptions(bassHandover = false))
        assertEquals(TransitionPlan.Style.BEAT_MATCHED, plan.style)
        assertNull(plan.swapStart)
        for (step in 0..100) {
            val levels = plan.levels(step / 100.0)
            assertEquals(0f, levels.outgoingBassCut, 0f)
            assertEquals(0f, levels.incomingBassCut, 0f)
        }
    }

    /** With every choice: one song before the mix, the other after it, nothing in between that steps. */
    @Test
    fun noChoiceMakesTheAudioJump() {
        for (bars in listOf(8, 16, 32)) for (bass in listOf(true, false)) {
            val plan = plan(MixOptions(maxBars = bars, bassHandover = bass))
            assertTrue(plan.outStart >= outgoing.start + 2 && plan.outEnd <= 240.0)
            assertTrue(plan.inStart + plan.overlap * plan.incomingRate <= incoming.end)
            val first = plan.levels(0.0)
            val last = plan.levels(1.0)
            assertEquals(1f, first.outgoing, 0.001f)
            assertEquals(0f, first.incoming, 0.001f)
            assertEquals(0f, first.outgoingBassCut, 0.001f)
            assertEquals(0f, last.outgoing, 0.001f)
            assertEquals(1f, last.incoming, 0.001f)
            assertEquals(0f, last.incomingBassCut, 0.001f)
            // A block of the renderer (128 frames) at a time: volumes move by less than a hundredth.
            val blocks = (plan.overlap * 48_000 / 128).toInt()
            var before = first
            for (block in 1..blocks) {
                val now = plan.levels(block.toDouble() / blocks)
                assertTrue(abs(now.outgoing - before.outgoing) < 0.01f && abs(now.incoming - before.incoming) < 0.01f)
                assertTrue(abs(now.outgoingBassCut - before.outgoingBassCut) < 0.01f && abs(now.incomingBassCut - before.incomingBassCut) < 0.01f)
                assertEquals(1f, now.outgoing * now.outgoing + now.incoming * now.incoming, 0.01f)
                before = now
            }
        }
    }

    /**
     * The mix itself, made with two steady tones: from one sample to the next the sound never moves more
     * than the tones do on their own, whatever the length and with the bass passing over or not.
     */
    @Test
    fun theRenderedMixHasNoSteps() {
        val rate = 48_000
        val tone = 0.3
        val pitch = 220.0
        fun tones(seconds: Double, start: Double) = Pcm(
            FloatArray((seconds * rate).toInt() * 2) { (tone * sin(2 * PI * pitch * (it / 2) / rate)).toFloat() }, rate, start,
        )
        // The most two such tones move together in one sample, and a little for the 16-bit file.
        val most = (2 * tone * 2 * PI * pitch / rate + 2.0 / 32767) * 32767
        for (bars in listOf(8, 16)) for (bass in listOf(true, false)) {
            val plan = plan(MixOptions(maxBars = bars, bassHandover = bass)).copy(incomingRate = 1.0)
            val start = plan.outStart - MixRenderer.BEFORE
            val mix = MixRenderer.render(plan, tones(plan.outEnd - start + 0.2, start), tones(plan.overlap + MixRenderer.AFTER + 0.5, plan.inStart), 1f, 1f)
            var worst = 0
            var at = 0
            for (frame in 1 until mix.samples.size / 2) {
                val step = abs(mix.samples[frame * 2] - mix.samples[frame * 2 - 2])
                if (step > worst) { worst = step; at = frame }
            }
            println("   $bars bars, bass $bass: at most $worst of ${most.toInt()} in a sample, at ${"%.2f".format(at.toDouble() / rate)} s of ${mix.samples.size / 2 / rate}")
            assertTrue("a step of $worst at ${at.toDouble() / rate} s", worst <= most * 1.05)
        }
    }

    /** The beats stay together all through the longer mix too. */
    @Test
    fun aLongMixStaysInStep() {
        val plan = plan(MixOptions(maxBars = 16))
        val worst = outgoing.beats.filter { it in plan.outStart - 0.01..plan.outEnd + 0.01 }.maxOf { beat ->
            val inside: Double = plan.inStart + (beat - plan.outStart) * plan.incomingRate
            incoming.beats.minOf { abs(it - inside) } / plan.incomingRate
        }
        assertTrue("beats off by ${worst * 1000} ms", worst < 0.02)
    }

    @Test
    fun theTempoReachIsStillTheUsers() {
        val far: WindowAnalysis = PatternSongs.window(115.9, 0.0, soundFrom = 1.5)
        assertTrue(Planner.plan(outgoing, 240.0, far, MixOptions(maxRateChange = 0.04)).style != TransitionPlan.Style.BEAT_MATCHED)
        assertEquals(TransitionPlan.Style.BEAT_MATCHED, Planner.plan(outgoing, 240.0, far, MixOptions(maxRateChange = 0.08)).style)
    }
}
