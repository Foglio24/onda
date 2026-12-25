package com.onda.seaglass.audio

import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.LocalMusic
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** "Dissolvenza incrociata" chosen while AutoMix has the next mix ready: the crossfade plays, for the seconds chosen. */
class CrossfadeChoiceTest {
    /** A minute of a kick on every beat over a chord, as a WAV file. */
    private fun song(folder: File, name: String, bpm: Double, note: Double): File {
        val rate = 48_000
        val seconds = 60
        val beat = 60 / bpm
        val data = ByteBuffer.allocate(44 + rate * seconds * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + rate * seconds * 4).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(rate * seconds * 4)
        for (i in 0 until rate * seconds) {
            val t = i.toDouble() / rate
            val since = t % beat
            val kick = 0.5 * sin(2 * PI * (55 + 90 * exp(-since * 40)) * since) * exp(-since * 18)
            val value = ((kick + 0.15 * sin(2 * PI * note * t)) * 32767).toInt().toShort()
            data.putShort(value).putShort(value)
        }
        return File(folder, "$name.wav").apply { writeBytes(data.array()) }
    }

    private fun until(seconds: Int, condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < end) {
            if (condition()) return true
            Thread.sleep(5)
        }
        return condition()
    }

    @Test
    fun theCrossfadeChosenReplacesAMixAlreadyPrepared() {
        val folder = Files.createTempDirectory("seaglass-crossfade").toFile()
        val before = Triple(Prefs.transition.value, Prefs.crossfadeSeconds.value, Prefs.autoRadio.value)
        try {
            song(folder, "a", 124.0, 220.0)
            song(folder, "b", 126.0, 261.6)
            Player.headless = true
            Player.headlessSpeed = 1.0
            Player.init()
            Prefs.autoRadio.value = false
            Prefs.transition.value = "automix"
            Prefs.crossfadeSeconds.value = 4.0
            runBlocking { LocalMusic.addFolder(folder) }
            val songs = LocalMusic.songs.value.filter { it.path.startsWith(folder.path) }.map { it.track }.sortedBy { it.title }
            assertEquals(listOf("a", "b"), songs.map { it.title })
            Player.play(songs)
            assertTrue(until(40) { Player.engine.nextTransition != null }, "AutoMix has its mix ready")

            Prefs.transition.value = "crossfade"
            assertTrue(until(1) { Player.engine.nextTransition == null }, "the mix is dropped as soon as the crossfade is chosen")
            assertTrue(until(1) { Player.mixMark.value == null }, "and its mark goes from the bar: ${Player.mixMark.value}")
            // A crossfade's song is opened in the last half minute.
            Player.seek(33.0)
            assertTrue(until(10) { Player.engine.next?.isReady == true && Player.mixMark.value == 56.0 }, "the crossfade is marked where it will be: ${Player.mixMark.value}")
            assertTrue(abs(assertNotNull(Player.engine.next).position) < 0.01, "the next song comes in from its start: ${Player.engine.next?.position}")

            Prefs.crossfadeSeconds.value = 9.0
            assertTrue(until(2) { Player.mixMark.value == 51.0 }, "other seconds: ${Player.mixMark.value}")
            Player.seek(49.0)
            assertTrue(until(6) { Player.engine.fading }, "the crossfade starts")
            val at = Player.engine.current!!.position
            assertTrue(abs(60 - at - 9) < 0.15, "nine seconds before the end: ${60 - at}")
            assertTrue(!Player.engine.mixing, "a plain crossfade, not a mix")
            assertTrue(until(12) { Player.state.value.current?.title == "b" }, "the next song takes over")
            assertTrue(abs(Player.engine.position - 9) < 0.4, "nine seconds into it: ${Player.engine.position}")
        } finally {
            Player.pause()
            runBlocking { LocalMusic.removeFolder(folder.absolutePath) }
            Prefs.transition.value = before.first
            Prefs.crossfadeSeconds.value = before.second
            Prefs.autoRadio.value = before.third
            folder.deleteRecursively()
        }
    }
}
