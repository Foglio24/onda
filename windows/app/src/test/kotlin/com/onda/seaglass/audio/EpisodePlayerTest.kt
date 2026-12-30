package com.onda.seaglass.audio

import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.data.SongCache
import com.onda.seaglass.model.Track
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The app's real player with a podcast's episode: from where it was left, at its own speed, and nothing of it among the music. */
class EpisodePlayerTest {
    private val length = 100.0
    private val episode = PodcastEpisode("podepisode1", "Puntata di prova", "Il podcast", "MPSPprova", notes = "Ciao")
    private val song = Track("podthesong1", "Un brano", listOf("Seaglass"), duration = length)
    private val state get() = Player.state.value
    private val place get() = PodcastLibrary.state.value

    private fun silence(seconds: Double): ByteArray {
        val rate = 48_000
        val frames = (seconds * rate).toInt()
        return ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(36 + frames * 4)
            .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(frames * 4).array()
    }

    private fun <T> onMain(run: () -> T): T = runBlocking { withContext(Dispatchers.Main) { run() } }
    private fun until(what: String, met: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!met()) {
            assertTrue(System.nanoTime() < end, "$what: $state at ${Player.heard}")
            Thread.sleep(10)
        }
    }

    @BeforeTest
    fun start() {
        Player.headless = true
        Player.init()
        Prefs.transition.value = "crossfade"
        Prefs.autoRadio.value = true
        Prefs.episodeSpeed.value = 1.0
        for (id in listOf(episode.videoId, song.videoId)) SongCache.store(id, "wav", silence(length))
        onMain { Library.clearHistory() }
    }

    @AfterTest
    fun over() {
        onMain { Player.pause() }
        Prefs.episodeSpeed.value = 1.0
        Prefs.transition.value = "gapless"
        Prefs.autoRadio.value = false
    }

    @Test
    fun fromWhereItWasLeftAndAtItsSpeed() {
        onMain { Player.playEpisode(episode) }
        until("playing") { state.isPlaying && !state.isLoading && Player.heard > 0.3 }
        assertEquals("Il podcast", state.source)
        until("known to the ticker") { place.progress[episode.videoId] != null }
        onMain { Player.seek(50.0) }
        assertEquals(50.0, place.progress[episode.videoId]!!.position, 0.01, "a move is kept at once")
        onMain { Player.setEpisodeSpeed(1.5) }
        until("faster") { Player.engine.tempo == 1.5 }
        onMain { Player.pause() }
        val left = place.progress[episode.videoId]!!.position
        assertTrue(left in 49.9..60.0, "and so is a pause: $left")

        onMain { Player.play(listOf(song, episode.track), 0, "Prova", shuffled = false) }
        until("a song") { state.current == song && !state.isLoading && Player.heard > 0.3 }
        assertEquals(1.0, Player.engine.tempo, "the song at its own")
        assertEquals(0.0, Player.engine.crossfade, "no crossfade between music and talk")
        assertEquals(listOf(song.title), Library.history.value.map { it.title }, "only the song in the history")

        onMain { Player.next() }
        until("the episode again") { state.current?.videoId == episode.videoId && !state.isLoading && state.isPlaying }
        assertEquals(left - 3, Player.heard, 1.5, "a few seconds before where it was left")
        assertEquals(1.5, Player.engine.tempo)
        onMain { Player.skipForward() }
        assertEquals(left + 27, Player.heard, 2.0)
        onMain { Player.skipBack() }
        assertEquals(left + 12, Player.heard, 2.0)
        onMain { repeat(2) { Player.skipBack() } }
        assertEquals(left - 18, Player.heard, 2.0, "two quick skips are two")
    }

    @Test
    fun itsEnd() {
        onMain { Player.playEpisode(episode) }
        until("playing") { state.isPlaying && !state.isLoading && Player.heard > 0.3 }
        onMain { Player.seek(length - 1) }
        until("over") { !state.isPlaying }
        assertTrue(place.isFinished(episode.videoId))
        assertNull(place.startTime(episode.videoId), "it starts over the next time")
        Thread.sleep(300)
        assertEquals(1, state.queue.size, "and no radio follows it")
        assertFalse(Library.history.value.any { it.videoId == episode.videoId })
    }

    @Test
    fun aLongFileIsNotKeptWhole() {
        val size = StreamSource.LONG + 3 * StreamSource.CHUNK + 17
        fun byteAt(position: Long) = (position * 31 + position / 4096).toByte()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        server.createContext("/") { exchange ->
            val (from, to) = exchange.requestURI.query.substringAfter("range=").split('-').map { it.toLong() }
            val bytes = ByteArray((to - from + 1).toInt()) { byteAt(from + it) }
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        var cached = false
        val source = StreamSource("http://127.0.0.1:${server.address.port}/?a=b", size) { cached = true }
        try {
            val piece = ByteArray(StreamSource.CHUNK)
            var position = 0L
            var most = 0
            while (position < size) {
                val read = source.read(position, piece, 0, piece.size)
                assertEquals(byteAt(position), piece[0])
                assertEquals(byteAt(position + read - 1), piece[read - 1])
                position += read
                most = maxOf(most, source.held)
            }
            assertEquals(size, position)
            assertTrue(most <= 30, "$most pieces at once")
            source.read(0, piece, 0, 100)
            assertEquals(byteAt(99), piece[99], "back at the start")
            assertFalse(cached)
        } finally {
            source.close()
            server.stop(0)
        }
    }
}
