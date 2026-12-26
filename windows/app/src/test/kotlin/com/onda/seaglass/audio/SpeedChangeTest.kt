package com.onda.seaglass.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The song's speed changed while it plays, as Tempo does and as a room ("Ascolta insieme") does all the time:
 * the sound never breaks, no part of the song is skipped, and the place in it stays right.
 */
class SpeedChangeTest {
    /** A song whose every frame tells its place: a slow saw, far below what an ear or the stretcher's search minds. */
    private class Song(val frames: Int) : TimeStretch.Frames {
        var read = 0
        fun at(frame: Int) = (0.4 * sin(2 * PI * 220 * frame / Decoder.RATE)).toFloat()
        override fun read(into: FloatArray, offset: Int, max: Int): Int {
            val count = minOf(max, 1024, frames - read)
            for (i in 0 until count) {
                into[(offset + i) * 2] = at(read + i)
                into[(offset + i) * 2 + 1] = at(read + i)
            }
            read += count
            return count
        }
    }

    private fun largestStep(sound: List<Float>) = sound.zipWithNext { a, b -> abs(b - a) }.max()

    @Test
    fun theStretcherStartsAndStopsWithoutABreak() {
        val song = Song(Decoder.RATE * 4)
        val stretch = TimeStretch()
        val sound = mutableListOf<Float>()
        val block = FloatArray(1024 * 2)
        fun hear(count: Int) = (0 until count).forEach { sound += block[it * 2] }
        repeat(40) { hear(stretch.process(block, 1024, 1.04, song)) }
        // The first frames are the song's own, not a rise from silence.
        for (i in 0 until TimeStretch.HOP) assertEquals(song.at(i), sound[i], 1e-3f, "frame $i")
        val heard = song.read - stretch.ahead
        assertTrue(abs(heard - 40 * 1024 * 1.04) < TimeStretch.TOLERANCE + 100, "heard up to $heard")
        // Back at the song's own speed: what was read ahead comes out, frame by frame, from there on.
        val from = sound.size
        while (true) {
            val count = stretch.drain(block, 700)
            hear(count)
            if (count < 700) break
        }
        assertEquals(0, stretch.ahead)
        assertEquals(song.read - heard, sound.size - from, "nothing skipped, nothing twice")
        for (i in 0 until 200) assertEquals(song.at(heard + 500 + i), sound[from + 500 + i], 1e-3f, "frame $i after the change")
        val largest = largestStep(sound)
        assertTrue(largest < 0.4 * 2 * PI * 220 / Decoder.RATE * 1.3, "no break: $largest")
    }

    /** Keeps everything the engine writes, at three times real time. */
    private class Capture : AudioSink {
        val sound = ArrayList<Float>(Decoder.RATE * 12)
        private val pace = NullSink(speed = 3.0)
        override fun write(buffer: ByteArray, bytes: Int) {
            pace.write(buffer, bytes)
            synchronized(sound) {
                for (i in 0 until bytes / 4) sound += ((buffer[i * 4].toInt() and 0xFF) or (buffer[i * 4 + 1].toInt() shl 8)).toShort() / 32768f
            }
        }
        override val pendingFrames = 0
        override fun pause() {}
        override fun resume() {}
        override fun flush() {}
        override fun close() {}
    }

    private fun tone(seconds: Int): File {
        val file = File.createTempFile("seaglass-speed", ".wav").apply { deleteOnExit() }
        val frames = seconds * Decoder.RATE
        val data = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + frames * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
            .putInt(Decoder.RATE).putInt(Decoder.RATE * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(frames * 4)
        for (i in 0 until frames) {
            val value = (0.4 * sin(2 * PI * 220 * i / Decoder.RATE) * 32767).toInt().toShort()
            data.putShort(value).putShort(value)
        }
        file.writeBytes(data.array())
        return file
    }

    @Test
    fun theEngineFollowsARoomsSpeedWithoutABreakOrASkip() {
        val capture = Capture()
        Engine { capture }.use { engine ->
            engine.volume = 1f
            engine.play(Deck(Decoder(FileSource(tone(30))), 1f))
            fun written() = synchronized(capture.sound) { capture.sound.size }
            fun wait(until: () -> Boolean) {
                val end = System.nanoTime() + 20_000_000_000
                while (!until() && System.nanoTime() < end) Thread.sleep(2)
                assertTrue(until())
            }
            wait { written() > Decoder.RATE }
            var expected = 0.0
            var last = 0
            // Position and sound written, at the same moment (asked again when a block came in between).
            fun place(): Pair<Double, Int> {
                while (true) {
                    val before = written()
                    val position = engine.position
                    if (written() == before) return position to before
                }
            }
            val (start, startFrames) = place()
            expected = start; last = startFrames
            for (rate in listOf(1.04, 1.0, 0.96, 1.02, 1.0)) {
                engine.trim = rate
                val target = last + Decoder.RATE
                wait { written() >= target }
                val (position, frames) = place()
                expected += (frames - last) / Decoder.RATE.toDouble() * rate
                last = frames
                assertTrue(abs(position - expected) < 0.045, "at $rate the song is at $position, not at $expected")
                expected = position
            }
            val sound = synchronized(capture.sound) { capture.sound.drop(Decoder.RATE / 2) }
            val largest = largestStep(sound)
            assertTrue(largest < 0.4 * 2 * PI * 220 / Decoder.RATE * 1.3, "no break: $largest")
        }
    }

    @Test
    fun aJumpInASongPlayedFasterDropsWhatWasReadAhead() {
        val capture = Capture()
        Engine { capture }.use { engine ->
            engine.volume = 1f
            engine.trim = 1.04
            engine.play(Deck(Decoder(FileSource(tone(30))), 1f))
            Thread.sleep(700)
            engine.seek(20.0)
            val end = System.nanoTime() + 5_000_000_000
            while (engine.position !in 20.0..21.0 && System.nanoTime() < end) Thread.sleep(2)
            assertTrue(engine.position in 20.0..21.0, "at ${engine.position}")
        }
    }
}
