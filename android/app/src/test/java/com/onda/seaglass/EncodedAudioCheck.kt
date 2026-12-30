package com.onda.seaglass

import com.onda.seaglass.playback.automix.Analyzer
import com.onda.seaglass.playback.automix.Planner
import com.onda.seaglass.playback.automix.TransitionPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs

/** Checks that Opus encoding and decoding retain the beat grid the transition planner needs. */
class EncodedAudioCheck {
    @get:Rule
    val tmp = TemporaryFolder()

    private val rate = Analyzer.SAMPLE_RATE

    private fun encode(bpm: Double, length: Double): File {
        val samples = beatFixture(bpm, length)
        val pcm = ByteBuffer.allocate(samples.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        pcm.asFloatBuffer().put(samples)
        val file = File(tmp.root, "$bpm.webm")
        val process = ProcessBuilder(
            "ffmpeg", "-v", "error", "-f", "f32le", "-ar", "$rate", "-ac", "1",
            "-i", "pipe:0", "-c:a", "libopus", "-b:a", "64k", file.path,
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        process.outputStream.use { it.write(pcm.array()) }
        assertEquals("Opus encoding failed", 0, process.waitFor())
        return file
    }

    private fun decode(file: File, from: Double, seconds: Double): FloatArray {
        val process = ProcessBuilder(
            "ffmpeg", "-v", "error", "-ss", "%.3f".format(Locale.ROOT, from),
            "-i", file.path, "-t", "$seconds", "-ac", "1", "-ar", "$rate", "-f", "f32le", "-",
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val bytes = process.inputStream.use { it.readBytes() }
        assertEquals("Opus decoding failed", 0, process.waitFor())
        val floats = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(floats.remaining()).also { floats.get(it) }
    }

    @Test
    fun tempoAndMixOfEncodedRhythms() {
        assumeTrue(
            "ffmpeg not installed",
            runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false),
        )
        val length = 124.0
        val window = 60.0
        val tailStart = length - window
        for (bpm in listOf(92.0, 124.0, 140.0)) {
            val file = encode(bpm, length)
            val head = Analyzer.analyze(decode(file, 0.0, window), 0.0)
            val tail = Analyzer.analyze(decode(file, tailStart, window), tailStart)
            for (grid in listOf(head, tail)) {
                assertTrue("$bpm BPM: no beat after codec round trip", grid.hasBeat)
                assertEquals(bpm, grid.tempo, 1.0)
            }
            val plan = Planner.plan(tail, length, head)
            assertEquals(TransitionPlan.Style.BEAT_MATCHED, plan.style)
            val period = 60.0 / bpm
            val beats = generateSequence(0.37) { it + period }.dropWhile { it < plan.outStart }
                .takeWhile { it < plan.outEnd }.toList()
            assertTrue("the transition contains no beats", beats.isNotEmpty())
            for (beat in beats) {
                val incoming = plan.inStart + (beat - plan.outStart) * plan.incomingRate
                val phase = (incoming - 0.37) / period
                assertTrue("$bpm BPM: beat drift at $beat s", abs(phase - Math.round(phase)) * period < 0.04)
            }
        }
    }
}
