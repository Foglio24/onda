package com.onda.seaglass.audio

import com.onda.seaglass.audio.automix.Analyzer
import com.onda.seaglass.audio.automix.AutoMix
import com.onda.seaglass.audio.automix.MixOptions
import com.onda.seaglass.audio.automix.Planner
import com.onda.seaglass.audio.automix.SongAnalysis
import com.onda.seaglass.audio.automix.TransitionPlan
import com.onda.seaglass.data.MixFeatures
import com.onda.seaglass.data.SongEnd
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** AutoMix's beat tracking on patterns made here, where the right answer is known (Android's `AnalyzerCheck`). */
class AnalyzerTest {
    private val rate = Analyzer.SAMPLE_RATE

    /** [seconds] at [bpm]: a hi-hat on every beat, a kick on each bar's first, a little noise. */
    private fun pattern(bpm: Double, seconds: Double, firstBeat: Double = 0.37): FloatArray {
        val random = Random(4)
        val out = FloatArray((seconds * rate).toInt()) { (random.nextFloat() - 0.5f) * 0.01f }
        var beat = 0
        var t = firstBeat
        while (t < seconds) {
            val start = (t * rate).toInt()
            for (k in 0 until (0.12 * rate).toInt()) {
                if (start + k >= out.size) break
                val time = k.toDouble() / rate
                out[start + k] += (random.nextFloat() - 0.5f) * 0.6f * exp(-time * 60).toFloat()
                if (beat % 4 == 0) out[start + k] += (0.9 * sin(2 * PI * 60 * time) * exp(-time * 18)).toFloat()
            }
            beat++
            t += 60 / bpm
        }
        return out
    }

    /**
     * A reggaeton song: at [bpm], a kick on every beat, a snare on the dembow's off-beats (3-3-2), a
     * hi-hat on the eighths, and until [grooveFrom] only plucks played freely. Beat n is at 0.37 s + n
     * beats all along. The beats used to be found on the off-beat.
     */
    private fun dembow(bpm: Double, seconds: Double, grooveFrom: Double): FloatArray {
        val random = Random(11)
        val out = FloatArray((seconds * rate).toInt()) { (random.nextFloat() - 0.5f) * 0.005f }
        fun add(at: Double, length: Double, sound: (Double) -> Double) {
            val start = (at * rate).toInt()
            for (k in 0 until (length * rate).toInt()) if (start + k in out.indices) out[start + k] += sound(k.toDouble() / rate).toFloat()
        }
        val beat = 60 / bpm
        var t = 0.05
        while (t < grooveFrom) {
            val pitch = 220 * 2.0.pow(random.nextInt(12) / 12.0)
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
    fun findsTempoBeatsAndBars() {
        for (bpm in listOf(92.0, 124.0, 128.0, 140.0)) {
            val result = Analyzer.analyze(pattern(bpm, 80.0), offset = 100.0)
            assertEquals(bpm, result.tempo, 1.0)
            assertTrue(result.hasBeat)
            val period = 60 / bpm
            val worst = result.beats.drop(2).dropLast(2).maxOf { offBeat(it - 100, bpm) }
            assertTrue(worst < 0.02, "$bpm BPM: beats off by ${worst * 1000} ms")
            // Downbeats on the kicks.
            assertTrue(result.downbeats.drop(1).dropLast(1).all { Math.round((it - 100.37) / period) % 4 == 0L }, "$bpm BPM: bars")
        }
    }

    @Test
    fun noBeatInNoise() {
        val random = Random(9)
        assertTrue(!Analyzer.analyze(FloatArray(80 * rate) { (random.nextFloat() - 0.5f) * 0.3f }, offset = 0.0).hasBeat)
    }

    @Test
    fun syncopatedSongsMixOnTheirOwnBeat() {
        val length = 200.0
        for ((bpm, grooveFrom) in listOf(89.0 to 6.0, 89.0 to 14.0, 89.0 to 29.0, 95.0 to 10.0, 100.0 to 0.0)) {
            val song = dembow(bpm, length, grooveFrom)
            // The two ends as AutoMix cuts them here: 80 seconds each.
            val head = Analyzer.analyze(song.copyOfRange(0, 80 * rate), 0.0)
            val tail = Analyzer.analyze(song.copyOfRange(((length - 80) * rate).toInt(), song.size), length - 80)
            for (options in listOf(MixOptions.LEGACY, MixOptions(), MixOptions(maxBars = 32))) {
                val plan = Planner.plan(tail, length, head, options)
                assertEquals(TransitionPlan.Style.BEAT_MATCHED, plan.style, "$bpm BPM, groove from $grooveFrom s")
                // Against the song's true beats, not the analysis's own: a wrong grid agrees with itself.
                val beat = 60 / bpm
                val worst = generateSequence(0.37) { it + beat }.takeWhile { it <= plan.outEnd }.filter { it >= plan.outStart }
                    .maxOf { offBeat(plan.inStart + (it - plan.outStart) * plan.incomingRate, bpm) }
                println("Dembow at $bpm BPM, groove from $grooveFrom s, ${plan.bars} bars: true beats within ${"%.0f".format(worst * 1000)} ms")
                assertTrue(worst < 0.02, "$bpm BPM, groove from $grooveFrom s: true beats off by ${worst * 1000} ms")
                assertTrue(offBeat(plan.outStart, bpm) < 0.02 && offBeat(plan.inStart, bpm) < 0.02, "$bpm BPM: starts off the beat")
            }
        }
    }

    @Test
    fun analysesOfEarlierVersionsAreMadeAgain() {
        // What 1.12.0 kept: no version, and beats that can be half a beat off.
        fun end(start: Double) = JSONObject().put("start", start).put("end", start + 80).put("tempo", 120.0).put("confidence", 0.9)
            .put("soundStart", start).put("soundEnd", start + 80).put("energy", JSONArray(List(320) { -14 }))
            .put("beats", JSONArray((0 until 160).map { ((start + it * 0.5) * 1000).toInt() }))
            .put("downbeats", JSONArray((0 until 40).map { ((start + it * 2.0) * 1000).toInt() }))
        val old = JSONObject().put("id", "local:old").put("duration", 240.0).put("head", end(0.0)).put("tail", end(160.0))
        assertNull(SongAnalysis.fromJson(old))
        // One made now is read back.
        val song = pattern(124.0, 80.0)
        val now = SongAnalysis("local:now", 80.0, Analyzer.analyze(song, 0.0), Analyzer.analyze(song, 0.0))
        assertEquals(124.0, SongAnalysis.fromJson(JSONObject(now.toJson().toString()))?.head?.tempo ?: 0.0, 1.0)
        assertTrue(AutoMix.plan(now, now).overlap >= 0)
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
            assertEquals(code, features.camelotCode, "tonic $tonic, minor $minor: ${window.chroma}")
        }
        val noise = Random(3).let { random -> FloatArray(60 * Analyzer.SAMPLE_RATE) { (random.nextFloat() - 0.5f) * 0.3f } }
        val window = Analyzer.analyze(noise, 0.0)
        assertNull(MixFeatures.of(listOf(SongEnd(window.tempo, window.gridFit, window.energy, window.chroma))).tempo, "no tempo is made up")
    }

    @Test
    fun whatASongIsPutInOrderBy() {
        fun end(tempo: Double, fit: Double, level: Float) = SongEnd(tempo, fit, List(100) { level }, emptyList())
        val steady = MixFeatures.of(listOf(end(124.0, 0.9, -10f), end(124.3, 0.8, -10f)))
        assertEquals(124.3, steady.tempo!!, 1e-9)
        assertEquals(-10.0, steady.energy!!, 1e-6)
        assertNull(steady.camelot, "measured before the key was")
        assertEquals(124.0, MixFeatures.of(listOf(end(124.0, 0.9, -10f), end(97.0, 0.3, -10f))).tempo!!, 1e-9, "the end that doesn't hold a beat is left out")
        assertNull(MixFeatures.of(listOf(end(124.0, 0.9, -10f), end(97.0, 0.9, -10f))).tempo, "two tempos: none")
        assertEquals(62.0, MixFeatures.of(listOf(end(124.0, 0.9, -10f), end(62.0, 0.9, -10f))).tempo!!, 1e-9, "half time is the same beat")
    }

    @Test
    fun analysesWithoutTheKeyAreStillRead() {
        val json = Analyzer.analyze(pattern(124.0, 60.0), 0.0).toJson()
        assertEquals(12, com.onda.seaglass.audio.automix.WindowAnalysis.fromJson(json).chroma.size)
        json.remove("chroma")
        assertTrue(com.onda.seaglass.audio.automix.WindowAnalysis.fromJson(json).chroma.isEmpty())
    }
}
