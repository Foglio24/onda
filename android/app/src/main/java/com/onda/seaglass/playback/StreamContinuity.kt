package com.onda.seaglass.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs

/**
 * Media3 starts its audio processors over (`onFlush`) both when the music jumps and when only its speed changes, in
 * the middle of the sound. A filter counts here the frames it was given, and is told whether the music goes on from
 * them: then it keeps its memory, because from silence it would click. On the audio thread only.
 */
@OptIn(UnstableApi::class)
internal class StreamContinuity {
    private companion object {
        /** A decoder's times are off from its samples: rounded, or with an encoder's first samples taken away. */
        const val TOLERANCE_US = 100_000L
    }

    private var rate = 0
    private var startUs = C.TIME_UNSET
    private var frames = 0L

    fun configured(sampleRate: Int) {
        rate = sampleRate
        startUs = C.TIME_UNSET
    }

    fun passed(count: Int) {
        frames += count
    }

    fun goesOn(metadata: AudioProcessor.StreamMetadata): Boolean {
        val position = metadata.positionOffsetUs
        val expected = if (startUs == C.TIME_UNSET || frames == 0L) C.TIME_UNSET else startUs + frames * 1_000_000 / rate
        startUs = position
        frames = 0
        return expected != C.TIME_UNSET && position != C.TIME_UNSET && abs(position - expected) < TOLERANCE_US
    }
}
