package com.onda.seaglass

import com.onda.seaglass.data.ListenBrainz
import com.onda.seaglass.model.Track
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** ListenBrainz against a service of our own: what is sent, and what happens to a listen that can't go. */
class ListenBrainzCheck {
    private class Memory : ListenBrainz.Store {
        val values = HashMap<String, String>()
        override fun get(key: String) = values[key]
        override fun set(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    }

    private val asked = CopyOnWriteArrayList<Triple<String, String?, JSONObject?>>()
    /** What the service answers to the next submissions, in order; 200 once they're over. */
    private val answers = ArrayDeque<Int>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val file = File.createTempFile("listenbrainz", ".json").apply { delete() }
    private val preferences = Memory()
    private val secrets = Memory()

    private fun song(title: String = "Brano", artist: String = "Artista", id: String = "abc") = Track(id, title, listOf(artist), "Album", 200.4)

    private fun open() = ListenBrainz.init(file, preferences, secrets, "Seaglass (test)", "1.2.3", "http://127.0.0.1:${server.address.port}")

    @Before
    fun serve() {
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            asked += Triple(exchange.requestURI.path, exchange.requestHeaders.getFirst("Authorization"), body.takeIf { it.isNotEmpty() }?.let(::JSONObject))
            val token = exchange.requestHeaders.getFirst("Authorization")
            val (status, answer) = if (exchange.requestURI.path == "/1/validate-token") {
                200 to if (token == "Token buono") """{"code":200,"valid":true,"user_name":"ascoltatore"}""" else """{"code":200,"valid":false}"""
            } else {
                val code = answers.removeFirstOrNull() ?: 200
                code to """{"status":"$code"}"""
            }
            val bytes = answer.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        open()
    }

    @After
    fun stop() {
        ListenBrainz.disconnect()
        server.stop(0)
        file.delete()
    }

    private fun submissions() = asked.filter { it.first == "/1/submit-listens" }.map { it.third!! }

    @Test
    fun theTokenIsCheckedBeforeItIsKept() = runBlocking {
        assertThrows(IOException::class.java) { runBlocking { ListenBrainz.connect("sbagliato") } }
        assertNull(ListenBrainz.username.value)
        assertTrue("a refused token isn't kept", secrets.values.isEmpty())
        ListenBrainz.connect("  buono ")
        assertEquals("ascoltatore", ListenBrainz.username.value)
        assertEquals("buono", secrets.values.values.single())
        assertFalse("nor is it in the preferences", preferences.values.values.any { "buono" in it })
        assertTrue(ListenBrainz.canSend)
    }

    @Test
    fun aListenSaysWhatPlayedAndWhen() = runBlocking {
        ListenBrainz.connect("buono")
        ListenBrainz.submit(song(), 1_700_000_000_123)
        val sent = submissions().single()
        assertEquals("single", sent.getString("listen_type"))
        val listen = sent.getJSONArray("payload").getJSONObject(0)
        assertEquals(1_700_000_000, listen.getLong("listened_at"))
        val about = listen.getJSONObject("track_metadata")
        assertEquals("Brano", about.getString("track_name"))
        assertEquals("Artista", about.getString("artist_name"))
        assertEquals("Album", about.getString("release_name"))
        val more = about.getJSONObject("additional_info")
        assertEquals("Seaglass", more.getString("media_player"))
        assertEquals("1.2.3", more.getString("submission_client_version"))
        assertEquals(200_400, more.getInt("duration_ms"))
        assertEquals("Token buono", asked.last().second)
        assertEquals(0, ListenBrainz.pending.value)
    }

    @Test
    fun whatIsPlayingNowHasNoTime() = runBlocking {
        ListenBrainz.connect("buono")
        ListenBrainz.announce(song())
        val sent = submissions().single()
        assertEquals("playing_now", sent.getString("listen_type"))
        assertFalse(sent.getJSONArray("payload").getJSONObject(0).has("listened_at"))
    }

    @Test
    fun aListenThatCantGoWaitsAndGoesLater() = runBlocking {
        ListenBrainz.connect("buono")
        answers.addAll(listOf(503, 429))
        ListenBrainz.submit(song("Uno"), 1000)
        assertEquals(1, ListenBrainz.pending.value)
        ListenBrainz.submit(song("Due"), 2000)
        assertEquals("one attempt a listen: the service isn't pressed", 2, submissions().size)
        open()
        assertEquals("also after the app is opened again", 2, ListenBrainz.pending.value)
        ListenBrainz.submit(song("Tre"), 3000)
        val last = submissions().last()
        assertEquals("import", last.getString("listen_type"))
        assertEquals(
            listOf("Uno", "Due", "Tre"),
            last.getJSONArray("payload").let { all -> (0 until all.length()).map { all.getJSONObject(it).getJSONObject("track_metadata").getString("track_name") } },
        )
        assertEquals(0, ListenBrainz.pending.value)
    }

    @Test
    fun aListenItRefusesDoesntHoldBackTheOthers() = runBlocking {
        ListenBrainz.connect("buono")
        answers.addAll(listOf(500))
        ListenBrainz.submit(song("Uno"), 1000)
        answers.addAll(listOf(400, 400))
        ListenBrainz.submit(song("Due"), 2000)
        assertEquals("both together, refused; then one by one, the first refused again and left out", 4, submissions().size)
        assertEquals("Due", submissions().last().getJSONArray("payload").getJSONObject(0).getJSONObject("track_metadata").getString("track_name"))
        assertEquals(0, ListenBrainz.pending.value)
    }

    @Test
    fun aTokenNoLongerGoodDisconnectsAndKeepsTheListens() = runBlocking {
        ListenBrainz.connect("buono")
        answers.add(401)
        ListenBrainz.submit(song(), 1000)
        assertNull(ListenBrainz.username.value)
        assertFalse(ListenBrainz.canSend)
        assertEquals(1, ListenBrainz.pending.value)
        ListenBrainz.connect("buono")
        assertEquals("they go once the same person is back", 0, ListenBrainz.pending.value)
    }

    @Test
    fun whoDisconnectsLeavesNothingBehind() = runBlocking {
        ListenBrainz.connect("buono")
        answers.add(500)
        ListenBrainz.submit(song(), 1000)
        ListenBrainz.disconnect()
        assertEquals(0, ListenBrainz.pending.value)
        assertFalse(file.exists())
        assertTrue(secrets.values.isEmpty())
        val before = asked.size
        ListenBrainz.submit(song(), 2000)
        ListenBrainz.announce(song())
        assertEquals("and nothing is sent any more", before, asked.size)
    }

    @Test
    fun sendingCanBePausedAndASongWithoutAnArtistIsntSent() = runBlocking {
        ListenBrainz.connect("buono")
        ListenBrainz.submit(song(artist = " "), 1000)
        ListenBrainz.setSending(false)
        ListenBrainz.submit(song(), 2000)
        assertEquals(0, submissions().size)
        open()
        assertFalse("remembered", ListenBrainz.sending.value)
        ListenBrainz.setSending(true)
    }
}
