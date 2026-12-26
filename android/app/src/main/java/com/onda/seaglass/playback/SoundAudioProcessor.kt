package com.onda.seaglass.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Seaglass's own sound (Impostazioni › Audio › Suono) on a player's audio, after the equalizer: the
 * [SoundProcessor] shared with Windows, on 16-bit PCM turned into floats a block at a time in a buffer made
 * once per format. With every switch off, or with bit-perfect output, the samples pass through untouched.
 */
@OptIn(UnstableApi::class)
class SoundAudioProcessor : BaseAudioProcessor() {
    companion object {
        /** Frames per block: short enough for the compressors' per-block steps, long enough to be cheap. */
        private const val BLOCK = 1024

        /** Bit-perfect output is on: no processing, in every player (set from the main thread, read here). */
        @Volatile var bypass = false
    }

    private val processor = SoundProcessor()
    private var channels = 2
    private var block = FloatArray(BLOCK * 2)
    /** The processing ran on the last buffer: switched back on later, it starts from silence. */
    private var running = false
    private val continuity = StreamContinuity()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        // More channels than it keeps filters for: left as they are.
        if (inputAudioFormat.channelCount !in 1..SoundProcessor.MAX_CHANNELS) return AudioProcessor.AudioFormat.NOT_SET
        channels = inputAudioFormat.channelCount
        processor.configure(inputAudioFormat.sampleRate.toDouble(), channels)
        block = FloatArray(BLOCK * channels)
        continuity.configured(inputAudioFormat.sampleRate)
        running = false
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        continuity.passed(size / (2 * channels))
        val output = replaceOutputBuffer(size)
        if (bypass || !SoundParameters.state.anySwitchedOn) {
            running = false
            output.put(inputBuffer)
            output.flip()
            return
        }
        if (!running) {
            processor.reset()
            running = true
        }
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        output.order(ByteOrder.nativeOrder())
        var frames = size / (2 * channels)
        while (frames > 0) {
            val count = minOf(frames, BLOCK)
            val samples = count * channels
            for (index in 0 until samples) block[index] = input.getShort() / 32_768f
            processor.process(block, count)
            for (index in 0 until samples) {
                val value = block[index] * 32_767f
                output.putShort(value.coerceIn(-32_768f, 32_767f).toInt().toShort())
            }
            frames -= count
        }
        // A stray byte (never in whole frames) passes on as it came.
        while (input.hasRemaining()) output.put(input.get())
        output.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        if (!continuity.goesOn(streamMetadata)) processor.reset()
    }
}
