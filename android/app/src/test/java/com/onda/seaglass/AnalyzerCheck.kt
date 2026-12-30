package com.onda.seaglass

import com.onda.seaglass.data.MixFeatures
import com.onda.seaglass.data.SongEnd
import com.onda.seaglass.playback.automix.Analyzer
import com.onda.seaglass.playback.automix.MixRenderer
import com.onda.seaglass.playback.automix.Pcm
import com.onda.seaglass.playback.automix.Planner
import com.onda.seaglass.playback.automix.TransitionPlan
import com.onda.seaglass.playback.automix.WindowAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertNull

/** AutoMix's beat tracking on a drum pattern made here, where the right answer is known. */
class AnalyzerCheck {
    /** A minute at [bpm]: a hi-hat on every beat, a kick on each bar's first, a little noise. */
    private fun pattern(bpm: Double, seconds: Double, firstBeat: Double = 0.37): FloatArray {
        val rate = Analyzer.SAMPLE_RATE
        val out = FloatArray((seconds * rate).toInt())
        val random = Random(4)
        for (i in out.indices) out[i] = (random.nextFloat() - 0.5f) * 0.01f
        val period = 60 / bpm
        var beat = 0
        var t = firstBeat
        while (t < seconds) {
            val start = (t * rate).toInt()
            val kick = beat % 4 == 0
            for (k in 0 until (0.12 * rate).toInt()) {
                val i = start + k
                if (i >= out.size) break
                val time = k.toDouble() / rate
                val hat = (random.nextFloat() - 0.5f) * 0.6f * exp(-time * 60).toFloat()
                val low = if (kick) (0.9 * sin(2 * PI * 60 * time) * exp(-time * 18)).toFloat() else 0f
                out[i] += hat + low
            }
            beat++
            t += period
        }
        return out
    }

    @Test
    fun findsTempoBeatsAndBars() {
        for (bpm in listOf(92.0, 124.0, 128.0, 140.0)) {
            val result = Analyzer.analyze(pattern(bpm, 60.0), offset = 100.0)
            println("$bpm BPM → ${"%.2f".format(result.tempo)} BPM, confidence ${"%.2f".format(result.confidence)}, ${result.beats.size} beats")
            assertEquals(bpm, result.tempo, 1.0)
            assertTrue(result.hasBeat)
            // Beats on the pattern's beats (100 s offset, first at 0.37 s), within 20 ms.
            val period = 60 / bpm
            val worst = result.beats.drop(2).dropLast(2).maxOf { b ->
                val phase = ((b - 100.37) / period)
                abs(phase - Math.round(phase)) * period
            }
            val mean = result.beats.drop(2).dropLast(2).map { b -> val ph = (b - 100.37) / period; (ph - Math.round(ph)) * period }.average()
            println("   beats within ${"%.1f".format(worst * 1000)} ms (mean ${"%.1f".format(mean * 1000)} ms)")
            assertTrue("beats off by ${worst * 1000} ms", worst < 0.02)
            // Downbeats on the kicks.
            val downbeatPhase = result.downbeats.drop(1).dropLast(1).map { d -> Math.round((d - 100.37) / period) % 4 }
            assertTrue("downbeats $downbeatPhase", downbeatPhase.all { it == 0L })
        }
    }

    @Test
    fun noBeatInNoise() {
        val random = Random(9)
        val noise = FloatArray(60 * Analyzer.SAMPLE_RATE) { (random.nextFloat() - 0.5f) * 0.3f }
        val result = Analyzer.analyze(noise, offset = 0.0)
        println("Noise → tempo ${result.tempo}, confidence ${result.confidence}")
        assertTrue(!result.hasBeat)
    }

    @Test
    fun findsWhereTheSoundIs() {
        val sound = pattern(120.0, 50.0)
        val withSilence = FloatArray(sound.size + 10 * Analyzer.SAMPLE_RATE)
        sound.copyInto(withSilence, destinationOffset = 4 * Analyzer.SAMPLE_RATE)
        val result = Analyzer.analyze(withSilence, offset = 0.0)
        println("Sound from ${result.soundStart} to ${result.soundEnd}")
        assertTrue(result.soundStart in 3.95..4.45)
        assertTrue(result.soundEnd in 53.5..54.2)
    }

    /**
     * A reggaeton song in the manner of "Despacito": at [bpm], a kick on every beat, a snare on the
     * dembow's off-beats (3-3-2), a hi-hat on the eighths, and until [grooveFrom] only plucks played
     * freely. Beat n is at 0.37 s + n beats all along. The beats used to be found on the off-beat.
     */
    private fun dembow(bpm: Double, seconds: Double, grooveFrom: Double): FloatArray {
        val rate = Analyzer.SAMPLE_RATE
        val out = FloatArray((seconds * rate).toInt())
        val random = Random(11)
        for (i in out.indices) out[i] = (random.nextFloat() - 0.5f) * 0.005f
        fun add(at: Double, length: Double, sound: (Double) -> Double) {
            val start = (at * rate).toInt()
            for (k in 0 until (length * rate).toInt()) if (start + k in out.indices) out[start + k] += sound(k.toDouble() / rate).toFloat()
        }
        val beat = 60 / bpm
        var t = 0.05
        while (t < grooveFrom) {
            val pitch = 220 * Math.pow(2.0, random.nextInt(12) / 12.0)
            add(t, 0.5) { x -> 0.3 * exp(-x * 7) * (sin(2 * PI * pitch * x) + 0.5 * sin(4 * PI * pitch * x)) }
            t += beat * (0.3 + 0.5 * random.nextDouble())
        }
        var n = 0
        while (0.37 + n * beat < seconds) {
            val at = 0.37 + n * beat
            if (at >= grooveFrom) {
                add(at, 0.15) { x -> 0.7 * exp(-x * 18) * sin(2 * PI * 55 * x) }
                add(at + (if (n % 2 == 0) 0.75 else 0.5) * beat, 0.1) { x -> (random.nextDouble() - 0.5) * 0.45 * exp(-x * 40) }
                for (eighth in 0..1) add(at + eighth * beat / 2, 0.04) { x -> (random.nextDouble() - 0.5) * 0.3 * exp(-x * 120) }
            }
            n++
        }
        return out
    }

    /** How far a time falls from the nearest of the song's own beats, in seconds. */
    private fun offBeat(time: Double, bpm: Double): Double {
        val n = (time - 0.37) / (60 / bpm)
        return abs(n - Math.round(n)) * 60 / bpm
    }

    @Test
    fun syncopatedSongsMixOnTheirOwnBeat() {
        for ((bpm, grooveFrom) in listOf(89.0 to 6.0, 89.0 to 14.0, 89.0 to 29.0, 95.0 to 10.0, 100.0 to 0.0)) {
            val length = 200.0
            val song = dembow(bpm, length, grooveFrom)
            val rate = Analyzer.SAMPLE_RATE
            val head = Analyzer.analyze(song.copyOfRange(0, 60 * rate), 0.0)
            val tail = Analyzer.analyze(song.copyOfRange(((length - 60) * rate).toInt(), song.size), length - 60)
            val plan = Planner.plan(tail, length, head)
            assertEquals("$bpm BPM", TransitionPlan.Style.BEAT_MATCHED, plan.style)
            // Against the song's true beats, not the analysis's own: a wrong grid agrees with itself.
            val beat = 60 / bpm
            val worst = generateSequence(0.37) { it + beat }.takeWhile { it <= plan.outEnd }.filter { it >= plan.outStart }
                .maxOf { offBeat(plan.inStart + (it - plan.outStart) * plan.incomingRate, bpm) }
            println("Dembow at $bpm BPM, groove from $grooveFrom s: fit ${"%.2f".format(head.gridFit)}/${"%.2f".format(tail.gridFit)}, " +
                "out ${"%.2f".format(plan.outStart)}, in ${"%.2f".format(plan.inStart)}, true beats within ${"%.0f".format(worst * 1000)} ms")
            assertTrue("$bpm BPM: true beats off by ${worst * 1000} ms", worst < 0.02)
            assertTrue("$bpm BPM: starts off the beat", offBeat(plan.outStart, bpm) < 0.02 && offBeat(plan.inStart, bpm) < 0.02)
            assertTrue(plan.inStart >= 0)
            assertNoJump(song, plan)
        }
    }

    /**
     * The song's own mix into itself never jumps: before the mix it is the song sample for sample, and
     * from one sample to the next it never moves more than the two songs together do.
     */
    private fun assertNoJump(song: FloatArray, plan: TransitionPlan) {
        val rate = Analyzer.SAMPLE_RATE
        fun part(from: Double, seconds: Double): Pcm {
            val first = Math.round(from * rate).toInt()
            val frames = minOf((seconds * rate).toInt(), song.size - first)
            return Pcm(FloatArray(frames * 2) { song[first + it / 2] }, rate, first.toDouble() / rate)
        }
        val from = plan.outStart - MixRenderer.BEFORE
        val outgoing = part(from, plan.outEnd - from + 0.2)
        val incoming = part(plan.inStart, (plan.overlap + MixRenderer.AFTER) * plan.incomingRate + 0.5)
        val mix = MixRenderer.render(plan, outgoing, incoming, 0.5f, 0.5f)
        val before = (mix.incomingAt * rate).toInt() - 10
        for (i in 0 until before * 2) assertTrue("differs before the mix", abs(mix.samples[i] - Math.round(outgoing.samples[i] * 0.5f * 32767)) <= 1)
        fun step(samples: FloatArray) = (2 until samples.size).maxOf { abs(samples[it] - samples[it - 2]) }
        val most = 0.5 * (step(outgoing.samples) + step(incoming.samples)) * 32767
        val worst = (2 until mix.samples.size).maxOf { abs(mix.samples[it] - mix.samples[it - 2]) }
        println("   largest step ${worst} of ${most.toInt()}, ${plan.description}")
        assertTrue("a step of $worst, the songs' own reach ${most.toInt()}", worst <= most)
    }

    @Test
    fun keepsWhatItKnows() {
        val result = Analyzer.analyze(pattern(124.0, 60.0), offset = 100.0)
        assertTrue("fit ${result.gridFit}", result.gridFit >= WindowAnalysis.LOCKED_FIT)
        val read = WindowAnalysis.fromJson(result.toJson())
        assertEquals(result.gridFit, read.gridFit, 1e-9)
        assertEquals(result.beats.size, read.beatPulse.size)
        assertEquals(result.beatOffset, read.beatOffset)
        assertEquals(result.beats.size, read.beatBass.size)
        assertEquals(result.gridFrom, read.gridFrom, 1e-9)
        assertEquals(result.gridTo, read.gridTo, 1e-9)
        assertEquals(result.isSteady(110.0, 125.0), read.isSteady(110.0, 125.0))
        assertEquals(12, read.chroma.size)
        // Analyses made before the key was measured are still read, without one.
        val old = WindowAnalysis.fromJson(result.toJson().apply { remove("chroma") })
        assertEquals(result.beats, old.beats.map { beat -> result.beats.minBy { abs(it - beat) } })
        assertTrue(old.chroma.isEmpty())
    }

    /** A minute of the chords I, IV, V, I of a key (MIDI note of its tonic), each two seconds long. */
    private fun chords(tonic: Int, minor: Boolean): FloatArray {
        val rate = Analyzer.SAMPLE_RATE
        val third = if (minor) 3 else 4
        val chords = listOf(0 to third, 5 to third, 7 to 4, 0 to third)
        return FloatArray(60 * rate) { i ->
            val time = i.toDouble() / rate
            val (root, step) = chords[(time / 2).toInt() % 4]
            listOf(0, step, 7, 12).sumOf { note ->
                val frequency = 440 * Math.pow(2.0, (tonic + root + note - 69) / 12.0)
                sin(2 * PI * frequency * time) + 0.4 * sin(4 * PI * frequency * time)
            }.toFloat() * 0.08f
        }
    }

    @Test
    fun hearsTheKey() {
        for ((tonic, minor, code) in listOf(Triple(60, false, "8B"), Triple(57, true, "8A"), Triple(55, false, "9B"), Triple(64, true, "9A"))) {
            val window = Analyzer.analyze(chords(tonic, minor), 0.0)
            val features = MixFeatures.of(listOf(window, window).map { SongEnd(it.tempo, it.gridFit, it.energy, it.chroma) })
            assertEquals("tonic $tonic, minor $minor: ${window.chroma}", code, features.camelotCode)
        }
        val noise = Random(3).let { random -> FloatArray(60 * Analyzer.SAMPLE_RATE) { (random.nextFloat() - 0.5f) * 0.3f } }
        val window = Analyzer.analyze(noise, 0.0)
        assertNull("no tempo is made up", MixFeatures.of(listOf(SongEnd(window.tempo, window.gridFit, window.energy, window.chroma))).tempo)
    }

    @Test
    fun whatASongIsPutInOrderBy() {
        fun end(tempo: Double, fit: Double, level: Float) = SongEnd(tempo, fit, List(100) { level }, emptyList())
        val steady = MixFeatures.of(listOf(end(124.0, 0.9, -10f), end(124.3, 0.8, -10f)))
        assertEquals(124.3, steady.tempo!!, 1e-9)
        assertEquals(-10.0, steady.energy!!, 1e-6)
        assertNull("measured before the key was", steady.camelot)
        assertEquals("the end that doesn't hold a beat is left out", 124.0, MixFeatures.of(listOf(end(124.0, 0.9, -10f), end(97.0, 0.3, -10f))).tempo!!, 1e-9)
        assertNull("two tempos: none", MixFeatures.of(listOf(end(124.0, 0.9, -10f), end(97.0, 0.9, -10f))).tempo)
        assertEquals("half time is the same beat", 62.0, MixFeatures.of(listOf(end(124.0, 0.9, -10f), end(62.0, 0.9, -10f))).tempo!!, 1e-9)
    }
}
