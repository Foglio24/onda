package com.onda.seaglass

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.onda.seaglass.playback.SoundAudioProcessor
import com.onda.seaglass.playback.SoundParameters
import com.onda.seaglass.playback.SoundState
import com.onda.seaglass.playback.UserEqualizerPreset
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** The sound processing inside Media3's pipeline (16-bit PCM in and out), and the saved equalizer curves as stored. */
class SoundPathCheck {
    @After
    fun switchOff() = SoundParameters.update { SoundState() }

    /** A second of a stereo tone at [amplitude] through a fresh processor, in buffers of 4096 bytes as a player sends them. */
    private fun run(amplitude: Double): ShortArray {
        val processor = SoundAudioProcessor()
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        val input = ShortArray(48_000 * 2) { (amplitude * 32_767 * sin(2 * PI * 440 * (it / 2) / 48_000.0)).toInt().toShort() }
        val output = ShortArray(input.size)
        var written = 0
        var offset = 0
        while (offset < input.size) {
            val count = minOf(2_048, input.size - offset)
            val buffer = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder())
            for (index in 0 until count) buffer.putShort(input[offset + index])
            buffer.flip()
            processor.queueInput(buffer)
            val out = processor.output.order(ByteOrder.nativeOrder())
            while (out.remaining() >= 2) output[written++] = out.getShort()
            offset += count
        }
        assertEquals(input.size, written)
        return if (SoundParameters.state.anySwitchedOn) output else output.also { assertArrayEquals(input, it) }
    }

    private fun rms(samples: ShortArray, from: Int): Double {
        var sum = 0.0
        for (index in from until samples.size) sum += samples[index].toDouble() * samples[index]
        return sqrt(sum / (samples.size - from)) / 32_768
    }

    @Test
    fun nothingSwitchedOnPassesTheSamplesUntouched() {
        run(0.5)
    }

    @Test
    fun nightModeRunsOnThePlayersSamples() {
        SoundParameters.update { it.copy(nightMode = true) }
        // A quiet passage comes up by the makeup (10 dB), a loud one never clips.
        val quiet = run(0.01)
        val gain = 20 * kotlin.math.log10(rms(quiet, 48_000) / (0.01 / sqrt(2.0)))
        assertTrue("quiet passage raised by $gain dB", gain in 9.0..11.0)
        val loud = run(0.9)
        assertTrue(rms(loud, 48_000) < 0.9 / sqrt(2.0))
    }

    @Test
    fun bitPerfectLeavesTheSamplesAlone() {
        SoundParameters.update { it.copy(nightMode = true) }
        SoundAudioProcessor.bypass = true
        try {
            val processor = SoundAudioProcessor()
            processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
            processor.flush()
            val buffer = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
            shortArrayOf(100, -100, 200, -200).forEach { buffer.putShort(it) }
            buffer.flip()
            processor.queueInput(buffer)
            val out = processor.output.order(ByteOrder.nativeOrder())
            assertArrayEquals(shortArrayOf(100, -100, 200, -200), ShortArray(4) { out.getShort() })
        } finally {
            SoundAudioProcessor.bypass = false
        }
    }

    @Test
    fun savedCurvesAreReadAsTheIphoneWritesThem() {
        val stored = """[{"id":"A","name":"  Sera  ","gains":[3,1.24,99,-40,0]},{"id":"A","name":"copy","gains":[]},{"name":"no id"},
            |{"id":"B","name":"","gains":[]},"junk",{"id":"C","name":"Bassi","gains":[6,4,0,0,0,0]}]""".trimMargin()
        val presets = UserEqualizerPreset.decode(stored)
        assertEquals(listOf("A", "C"), presets.map { it.id })
        assertEquals("Sera", presets[0].name)
        // Within ±12 dB, in half decibels, six bands whatever was stored.
        assertArrayEquals(floatArrayOf(3f, 1f, 12f, -12f, 0f, 0f), presets[0].gains, 0f)
        assertEquals(presets, UserEqualizerPreset.decode(UserEqualizerPreset.encode(presets)).let { decoded ->
            decoded.map { it.copy(gains = presets.first { p -> p.id == it.id }.gains) }
        })
        assertTrue(UserEqualizerPreset.decode("not json").isEmpty())
        assertTrue(UserEqualizerPreset.decode(null).isEmpty())
        assertEquals(UserEqualizerPreset.MAX_NAME_LENGTH, UserEqualizerPreset.cleaned("x".repeat(80))?.length)
    }
}
