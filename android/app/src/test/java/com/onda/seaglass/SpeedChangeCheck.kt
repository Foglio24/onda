package com.onda.seaglass

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.onda.seaglass.playback.Equalizer
import com.onda.seaglass.playback.EqualizerPreset
import com.onda.seaglass.playback.EqualizerProcessor
import com.onda.seaglass.playback.SoundAudioProcessor
import com.onda.seaglass.playback.SoundParameters
import com.onda.seaglass.playback.SoundState
import com.onda.seaglass.playback.automix.MixFilter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * A change of speed (Tempo's fader, the end of a mix, a room that keeps its devices together) makes Media3 start its
 * audio processors over in the middle of the music: the app's filters must go on as if nothing had happened, where
 * starting from silence would make a click.
 */
@OptIn(UnstableApi::class)
class SpeedChangeCheck {
    private val rate = 48_000
    private val input = ShortArray(rate * 2) { (12_000 * sin(2 * PI * 70 * (it / 2) / rate)).toInt().toShort() }

    @After
    fun switchOff() {
        SoundParameters.update { SoundState() }
        Equalizer.select(EqualizerPreset.FLAT)
    }

    /** A second of a low tone through [processor], started over in the middle, where it's at [offsetUs] from there. */
    private fun run(processor: AudioProcessor, restarts: Boolean, offsetUs: Long = 0): ShortArray {
        fun at(frame: Int) = AudioProcessor.StreamMetadata.Builder().setPositionOffsetUs(30_000_000L + frame * 1_000_000L / rate + if (frame > 0) offsetUs else 0).build()
        processor.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        processor.flush(at(0))
        val output = ShortArray(input.size)
        var written = 0
        var sent = 0
        while (sent < input.size) {
            // (The middle falls inside a buffer of the usual size, and at the tone's loudest.)
            if (restarts && sent / 2 == MIDDLE) {
                processor.queueEndOfStream()
                processor.flush(at(MIDDLE))
            }
            val count = minOf(2_048, input.size - sent, if (sent / 2 < MIDDLE) MIDDLE * 2 - sent else Int.MAX_VALUE)
            val buffer = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder())
            for (index in 0 until count) buffer.putShort(input[sent + index])
            buffer.flip()
            processor.queueInput(buffer)
            val out = processor.output.order(ByteOrder.nativeOrder())
            while (out.remaining() >= 2) output[written++] = out.getShort()
            sent += count
        }
        assertEquals("not a sample is lost", input.size, written)
        return output
    }

    private companion object {
        const val MIDDLE = 24_172
    }

    private fun difference(a: ShortArray, b: ShortArray) = a.indices.maxOf { abs(a[it] - b[it]) }

    private fun goesOn(name: String, make: () -> AudioProcessor) {
        val whole = run(make(), restarts = false)
        assertTrue("$name works on the sound", difference(whole, input) > 500)
        assertEquals("$name goes on after a change of speed", 0, difference(whole, run(make(), restarts = true)))
        // A decoder's times are a little off from its samples: still the same place.
        assertEquals("$name goes on with rounded times", 0, difference(whole, run(make(), restarts = true, offsetUs = 48_000)))
        // Another place in the music starts from silence.
        assertTrue("$name starts over after a jump", difference(whole, run(make(), restarts = true, offsetUs = 5_000_000)) > 0)
    }

    @Test
    fun theEqualizerGoesOn() {
        Equalizer.select(EqualizerPreset.BASS_BOOSTER)
        goesOn("The equalizer") { EqualizerProcessor() }
    }

    @Test
    fun theSoundOptionsGoOn() {
        SoundParameters.update { it.copy(nightMode = true) }
        goesOn("Night mode") { SoundAudioProcessor() }
    }

    @Test
    fun theMixesFilterGoesOn() = goesOn("The mix's filter") { MixFilter().apply { bassCut = 0.5f; highPass = 0.2f } }
}
