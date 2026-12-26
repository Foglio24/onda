package com.onda.seaglass.cast

import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.SongCache
import com.onda.seaglass.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The app's real player on a made-up Chromecast: there, on its own from song to song, and back. */
class CastPlayerTest {
    private val length = 30.0
    private fun song(index: Int, seconds: Double = length) = Track("castsong%03d".format(index), "Song $index", listOf("Seaglass"), duration = seconds)

    private fun silence(seconds: Double): ByteArray {
        val rate = 48_000
        val frames = (seconds * rate).toInt()
        return ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(36 + frames * 4)
            .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(frames * 4).array()
    }

    private lateinit var device: FakeChromecast
    private val state get() = Player.state.value
    private fun <T> onMain(run: () -> T): T = runBlocking { withContext(Dispatchers.Main) { run() } }
    private fun until(what: String, seconds: Double = 8.0, met: () -> Boolean) {
        val end = System.nanoTime() + (seconds * 1e9).toLong()
        while (!met()) {
            assertTrue("$what: $state ${device.told}", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    @Before fun start() {
        device = FakeChromecast()
        Player.headless = true
        Player.init()
        Prefs.autoRadio.value = false
        Prefs.transition.value = "gapless"
        Prefs.volume.value = 0.9
        repeat(4) { SongCache.store(song(it).videoId, "wav", silence(length)) }
        onMain { Library.clearHistory() }
    }

    @After fun over() {
        onMain {
            Cast.disconnect()
            Player.pause()
            Player.setSleepTimer(0)
            if (state.repeat != Player.Repeat.OFF) while (state.repeat != Player.Repeat.OFF) Player.cycleRepeat()
        }
        device.close()
    }

    private fun connect() {
        onMain {
            Cast.connect(device.device, allowed = { it.isLoopbackAddress }, link = {
                check(!it.videoId.startsWith("local:")) { "own file" }
                CastLink("https://a.googlevideo.com/${it.videoId}", "audio/mp4", System.nanoTime() / 1e9 + 9999)
            })
        }
        until("connected") { Player.casting }
    }

    private fun history() = Library.history.value.map { it.title }

    @Test fun thereAndBack() {
        onMain { Player.play(List(4) { song(it) }, 0, shuffled = false) }
        until("playing here") { state.isPlaying && !state.isLoading && Player.heard > 0.5 }
        onMain { Player.seek(12.0) }
        connect()
        until("playing there") { device.playing == "Song 0" && state.isPlaying && !state.isLoading }
        assertNull("nothing is heard here", Player.engine.current)
        assertEquals("from where it was", 12.0, onMain { Player.heard }, 1.0)
        assertEquals("In ascolto su Salotto", state.format)
        until("the next one there too") { device.inQueue == 2 && "next Song 1" in device.told }
        assertEquals("the same play, not another", listOf("Song 0"), history())
        until("the device's volume") { Player.volume == 0.4 }

        // Its volume, never this computer's.
        onMain { for (step in 1..30) Player.setVolume(0.4 + step / 100.0) }
        until("the volume moved") { device.volume == 0.7 }
        assertTrue("a drag isn't thirty messages: ${device.told}", device.told.count { it.startsWith("volume") } <= 3)
        assertEquals(0.9, Prefs.volume.value, 0.0)

        // Other songs in the queue: what comes next there follows it.
        onMain { Player.playNext(song(3)) }
        until("another next") { "next Song 3" in device.told && "remove Song 1" in device.told && device.inQueue == 2 }
        onMain { Player.pause() }
        until("paused there") { device.playerState == "PAUSED" && !state.isPlaying }
        onMain { Player.seek(28.0) }
        onMain { Player.resume() }
        until("on by itself") { state.index == 1 && device.playing == "Song 3" && state.isPlaying && !state.isLoading }
        assertEquals("Song 3", state.current?.title)
        until("in the history") { history() == listOf("Song 3", "Song 0") }
        until("and the one after") { device.inQueue == 2 }
        onMain { Player.next() }
        until("skipped") { device.playing == "Song 1" && state.index == 2 && !state.isLoading }
        onMain { Player.previous() }
        until("back one") { device.playing == "Song 3" && state.index == 1 && !state.isLoading }
        onMain { Player.seek(9.0) }

        onMain { Cast.disconnect() }
        until("here again") { Player.engine.current != null && !state.isLoading && state.isPlaying }
        assertEquals("from where it was", 9.0, Player.heard, 1.0)
        assertEquals("Song 3", state.current?.title)
        until("and not there") { !device.hasApp }
        assertFalse(Player.casting)
        assertEquals(0.9, Player.volume, 0.0)
        assertEquals(listOf("Song 3", "Song 1", "Song 0"), history())
    }

    @Test fun aLostDeviceWaitsHere() {
        onMain { Player.play(List(3) { song(it) }, 1, shuffled = false) }
        connect()
        until("playing there") { device.playing == "Song 1" && !state.isLoading }
        onMain { Player.seek(15.0) }
        device.unplug()
        until("known") { !Player.casting }
        until("ready here") { Player.engine.current != null && !state.isLoading }
        assertFalse("it doesn't start from the computer by itself", state.isPlaying || Player.engine.playing)
        assertEquals(15.0, Player.heard, 1.0)
        assertEquals("Song 1", state.current?.title)
        assertNull(Cast.state.value.device)
        onMain { Player.resume() }
        until("and goes on when asked") { Player.engine.playing && Player.heard > 15.5 }
    }

    @Test fun theEndRepeatAndTheTimer() {
        val short = List(3) { song(it, 2.0) }
        onMain { Player.play(short, 0, shuffled = false) }
        connect()
        // "Ripeti brano": the same one again, on its own.
        onMain { Player.cycleRepeat(); Player.cycleRepeat() }
        assertEquals(Player.Repeat.ONE, state.repeat)
        until("again") { device.told.count { it == "next Song 0" } >= 2 }
        assertEquals(0, state.index)
        onMain { Player.cycleRepeat() }
        until("no more") { state.index == 1 }
        // "Fine del brano": what was next comes off the device.
        onMain { Player.setSleepTimer(-1) }
        until("the song's end") { !state.isPlaying }
        assertEquals(1, state.index)
        assertFalse(state.sleepAtEnd)
        assertEquals("IDLE", device.playerState)
        // On again: the same song from its start, then the last, then the end.
        onMain { Player.resume() }
        until("the last") { state.index == 2 && state.isPlaying && !state.isLoading }
        until("the end") { !state.isPlaying }
        assertEquals(2, state.index)
        onMain { Player.jump(0) }
        until("from the first") { state.index == 0 && device.playing == "Song 0" }
    }

    @Test fun ownFilesAreSkipped() {
        val own = Track("local:abc", "Mine", listOf("Me"), duration = 5.0)
        onMain { Player.play(listOf(song(0, 1.5), own, song(1)), 0, shuffled = false) }
        connect()
        until("its turn") { state.current?.title == "Mine" && state.error != null }
        until("past it") { state.current?.title == "Song 1" && device.playing == "Song 1" && state.error == null && !state.isLoading }
    }

    @Test fun whatItCantDo() {
        connect()
        // Nothing was playing: the first song asked for goes there.
        onMain { Player.play(listOf(song(0), song(1)), 0, shuffled = false) }
        until("there") { device.playing == "Song 0" && !state.isLoading }
        onMain { Player.setTempo(1.1) }
        assertEquals(1.0, Player.tempo.value, 0.0)
        Prefs.transition.value = "crossfade"
        Thread.sleep(400)
        assertNull(Player.engine.next)
        assertNull(Player.engine.current)
        until("still two") { device.inQueue == 2 }
    }
}
