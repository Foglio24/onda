package com.onda.seaglass.playback.karaoke

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.onda.seaglass.playback.StreamContinuity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The karaoke in the main player's audio, before the equalizer: the song's separated vocals
 * ([stems]) taken away from it, or all but they, by [vocalsGain] and [instrumentalGain] (1 and 1:
 * the song as it is). The player's samples are matched to the vocals' by their time in the song
 * (from the position each stream starts at, given when the player starts or jumps) and the offset
 * between the player's decoding and the separation's, which [Karaoke] measures from a moment of the
 * playing song this captures ([check]); until it has, after any jump or song change, the song plays
 * as it is. Where the vocals aren't separated yet, too. Changes of level are ramped over 20 ms.
 */
@OptIn(UnstableApi::class)
class KaraokeProcessor : BaseAudioProcessor() {
    @Volatile var stems: KaraokeStems? = null
    @Volatile var vocalsGain = 1f
    @Volatile var instrumentalGain = 1f
    /** Set while the samples mustn't change (bit-perfect output). */
    @Volatile var bypass = false
    /**
     * Set by [Karaoke] once the separation is far enough ahead of where the song plays to stay ahead
     * to the end: the karaoke then doesn't come and go with the pieces separated.
     */
    @Volatile var enabled = false

    /** A moment of the playing song for [Karaoke] to find the offset of. */
    class Check {
        val samples = ShortArray(FRAMES * 2)
        var frames = 0
        /** The song's frame (as the player counts) of its first sample, and the vocals it's for. */
        var frame = 0L
        var stems: KaraokeStems? = null
        internal var version = 0
        /** Set by [Karaoke]: the offset to add to the player's frames, or null when they don't match. */
        var offset: Int? = null
        /** Set by [Karaoke] when the song couldn't be read to compare: tried again a little later. */
        var inconclusive = false
        /** IDLE → CAPTURED (here) → MEASURED (by [Karaoke]) → IDLE (here, once read). */
        @Volatile var state = IDLE

        companion object {
            const val FRAMES = 8192
            const val IDLE = 0
            const val CAPTURED = 1
            const val MEASURED = 2
        }
    }

    val check = Check()

    /** Raised when the player's frames didn't match the song's vocals (a song changed without a jump). */
    @Volatile var mismatches = 0
        private set

    private var channels = 0
    private var rate = 0
    /** The song's frame (as the player counts) of the next input frame; -1 unknown. */
    private var frame = -1L
    private var matched: KaraokeStems? = null
    private var offset = 0
    private var verified = false
    private var nextCheck = 0L
    private var checkingFrom = 0L
    private var checkingFrames = 0
    private var checkingLevel = 0L
    private var alignmentVersion = 0
    private var level = 0f
    private val continuity = StreamContinuity()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        channels = inputAudioFormat.channelCount
        rate = inputAudioFormat.sampleRate
        continuity.configured(rate)
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        // Only the speed changed: the vocals stay as they are, already found in step.
        if (continuity.goesOn(streamMetadata) && frame >= 0) return
        val position = streamMetadata.positionOffsetUs
        frame = if (position == C.TIME_UNSET || position < 0) -1 else (position * rate / 1_000_000.0).roundToLong()
        // After a jump the offset is checked again before the vocals are used.
        verified = false
        nextCheck = 0
        checkingFrames = 0
        alignmentVersion++
        level = 0f
    }

    override fun onReset() {
        frame = -1
        matched = null
        verified = false
        checkingFrames = 0
        alignmentVersion++
        level = 0f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        val frames = size / (2 * channels)
        val start = frame
        if (frame >= 0) frame += frames
        continuity.passed(frames)

        val song = stems
        if (song !== matched) {
            matched = song
            verified = false
            nextCheck = 0
            checkingFrames = 0
            alignmentVersion++
        }
        val vocals = vocalsGain
        val instrumental = instrumentalGain
        if (song == null || bypass || channels !in 1..2 || song.rate != rate || start < 0 ||
            vocals == 1f && instrumental == 1f
        ) {
            passThrough(inputBuffer, output)
            return
        }
        readCheck(song)
        // A moment to check the offset against: after a jump or a change of song, then every 5 s.
        if (check.state == Check.IDLE && start >= nextCheck) capture(inputBuffer, start, frames, song)
        val revision = song.revision
        val apply = enabled && verified && revision >= 0 && song.isReady(start + offset, frames)
        if (!apply && level == 0f) {
            passThrough(inputBuffer, output)
            return
        }
        val target = if (apply) 1f else 0f
        val step = 1f / (0.02f * rate)
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        output.order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            level = if (level < target) minOf(target, level + step) else maxOf(target, level - step)
            val at = (start + offset + i).toInt()
            val inside = at in 0 until song.frames
            for (c in 0 until channels) {
                val x = input.getShort() / 32768f
                val v = when {
                    !inside -> 0f
                    channels == 1 -> (song.left(at) + song.right(at)) * 0.5f
                    c == 0 -> song.left(at)
                    else -> song.right(at)
                }
                // The song is vocals and the rest: each at its own volume.
                val changed = instrumental * (x - v) + vocals * v
                val y = x + (changed - x) * level
                output.putShort((y.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort())
            }
        }
        output.flip()
    }

    private fun passThrough(input: ByteBuffer, output: ByteBuffer) {
        output.put(input)
        output.flip()
    }

    /** Copies a loud enough moment of the input for [Karaoke] to compare with the song. */
    private fun capture(input: ByteBuffer, start: Long, frames: Int, song: KaraokeStems) {
        // A decoded Opus or AAC buffer can be less than half the frames the check needs.
        // Gather consecutive buffers without allocating or moving the playback buffer's position.
        if (checkingFrames == 0 || start != checkingFrom + checkingFrames) {
            checkingFrom = start
            checkingFrames = 0
            checkingLevel = 0
        }
        val count = minOf(frames, Check.FRAMES - checkingFrames)
        val position = input.position()
        input.order(ByteOrder.nativeOrder())
        for (i in 0 until count) {
            val byteIndex = position + i * channels * Short.SIZE_BYTES
            val left = input.getShort(byteIndex)
            // The decoder gives the separation two identical channels for a mono song.
            val right = if (channels == 1) left else input.getShort(byteIndex + Short.SIZE_BYTES)
            val sample = (checkingFrames + i) * 2
            check.samples[sample] = left
            check.samples[sample + 1] = right
            checkingLevel += abs(left.toInt()) + abs(right.toInt())
        }
        checkingFrames += count
        if (checkingFrames < 2048) return
        // Quiet moments say nothing about the offset.
        if (checkingLevel / (checkingFrames * 2) < 300) {
            if (checkingFrames == Check.FRAMES) checkingFrames = 0
            return
        }
        check.frames = checkingFrames
        check.frame = checkingFrom
        check.stems = song
        check.version = alignmentVersion
        checkingFrames = 0
        check.state = Check.CAPTURED
        nextCheck = checkingFrom + rate * 5L
    }

    private fun readCheck(song: KaraokeStems) {
        if (check.state != Check.MEASURED) return
        val measured = check.offset
        if (check.stems === song && check.version == alignmentVersion) {
            if (check.inconclusive) {
                nextCheck = check.frame + rate * 2L
            } else if (measured != null) {
                offset = measured
                verified = true
            } else {
                // Not the song the vocals are for at that point (or not at that time): stop until a jump.
                verified = false
                nextCheck = Long.MAX_VALUE
                mismatches++
            }
        }
        check.state = Check.IDLE
    }
}
