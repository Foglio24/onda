package com.onda.seaglass

import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import com.onda.seaglass.spotify.PathfinderOperation
import com.onda.seaglass.spotify.PlayerTraffic
import com.onda.seaglass.spotify.SpotifyException
import com.onda.seaglass.spotify.SpotifyParse
import com.onda.seaglass.spotify.SpotifyPlaylist
import com.onda.seaglass.spotify.SpotifyPlaylistContent
import com.onda.seaglass.spotify.SpotifyPlaylists
import com.onda.seaglass.spotify.SpotifyRequest
import com.onda.seaglass.spotify.SpotifyResponse
import com.onda.seaglass.spotify.SpotifySessionExpired
import com.onda.seaglass.spotify.SpotifySong
import com.onda.seaglass.spotify.SpotifyWeb
import com.onda.seaglass.spotify.awaitLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder

/**
 * Importing from a Spotify account, as Tools/SpotifyImportCheck checks it on the iPhone: what the web player
 * sent, its answers (the shapes of "libraryV3" and "fetchPlaylist", trimmed to what is read) and an import of
 * several playlists. The script in the page is checked by Tools/SpotifyImportCheck/hook.mjs.
 */
class SpotifyImportCheck {
    private val library = """
        {"data":{"me":{"libraryV3":{"__typename":"LibraryPage","totalCount":3,"items":[
          {"item":{"data":{"__typename":"Playlist","uri":"spotify:playlist:AAA","name":"Estate",
            "ownerV2":{"data":{"name":"Luca"}},
            "images":{"items":[{"sources":[{"url":"https://i.scdn.co/image/a"}]}]}}}},
          {"item":{"data":{"__typename":"Album","uri":"spotify:album:BBB","name":"Un album"}}},
          {"item":{"data":{"__typename":"Folder","uri":"spotify:user:x:folder:1","name":"Cartella",
            "playlists":[{"data":{"__typename":"Playlist","uri":"spotify:playlist:CCC","name":"Dentro la cartella"}}]}}}
        ]}}}}
        """

    private fun page(from: Int, count: Int, total: Int): String {
        val items = (from until from + count).joinToString(",") { """{"itemV2":{"data":{"__typename":"Track","name":"Brano $it",
            "artists":{"items":[{"profile":{"name":"Artista"}}]},"albumOfTrack":{"name":"Album"},"trackDuration":{"totalMilliseconds":200500}}}}""" }
        return """{"data":{"playlistV2":{"__typename":"Playlist","name":"Estate","content":{"totalCount":$total,"items":[$items]}}}}"""
    }

    // What the player sent

    private val hash = "a".repeat(64)
    private fun body(name: String, variables: String = "{}") =
        """{"operationName":"$name","variables":$variables,"extensions":{"persistedQuery":{"version":1,"sha256Hash":"$hash"}}}"""

    @Test
    fun readsThePlayersQueries() {
        val post = PathfinderOperation.parse("https://api-partner.spotify.com/pathfinder/v2/query", body("libraryV3", """{"limit":50}"""))!!
        assertEquals("libraryV3", post.name)
        assertEquals(hash, post.hash)
        assertEquals(50, post.variables.getInt("limit"))
        fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
        val get = PathfinderOperation.parse(
            "https://api-partner.spotify.com/pathfinder/v1/query?operationName=fetchPlaylist&variables=${encode("""{"uri":"x"}""")}" +
                "&extensions=${encode("""{"persistedQuery":{"version":1,"sha256Hash":"$hash"}}""")}", null,
        )!!
        assertEquals("https://api-partner.spotify.com/pathfinder/v1/query", get.url)
        assertEquals("x", get.variables.getString("uri"))
        assertNull(PathfinderOperation.parse("https://api-partner.spotify.com/pathfinder/v2/query", "not json"))
        assertNull(PathfinderOperation.parse("https://api-partner.spotify.com/pathfinder/v2/query", """{"operationName":"x"}"""))
        // The token is replayed to Spotify and to nobody else.
        assertNull(PathfinderOperation.parse("https://spotify.com.example.org/pathfinder/v2/query", body("libraryV3")))
        assertNull(PathfinderOperation.parse("http://api-partner.spotify.com/pathfinder/v2/query", body("libraryV3")))
    }

    @Test
    fun keepsTheTokenAndTheTwoQueries() {
        val url = "https://api-partner.spotify.com/pathfinder/v2/query"
        val traffic = PlayerTraffic()
        traffic.note(url, mapOf("app-platform" to "WebPlayer"), body("profileAttributes"))
        assertNull("no token yet", traffic.library)
        traffic.note(url, mapOf("Authorization" to "Bearer t", "client-token" to "c", "Cookie" to "sp_dc=1", "Content-Length" to "3"), body("libraryV3"))
        assertEquals("libraryV3", traffic.library?.name)
        assertEquals(mapOf("authorization" to "Bearer t", "client-token" to "c"), traffic.headers)
        assertNull(traffic.playlist)
        traffic.note(url, mapOf("authorization" to "Bearer t"), body("fetchPlaylistMetadata"))
        assertNull("the metadata alone has no songs", traffic.playlist)
        traffic.note(url, mapOf("authorization" to "Bearer t"), body("fetchPlaylistContents"))
        traffic.note(url, mapOf("authorization" to "Bearer t"), body("fetchPlaylist"))
        assertEquals("fetchPlaylist", traffic.playlist?.name)
    }

    @Test
    fun saysWhatThePlayerWasDoingInstead() {
        val url = "https://api-partner.spotify.com/pathfinder/v2/query"
        // The player opened as for nobody: its Home, and never the library.
        val nobody = PlayerTraffic()
        assertEquals("nothing asked", nobody.summary)
        assertFalse("not known yet", nobody.isForNobody)
        nobody.note(url, mapOf("authorization" to "Bearer t"), body("home"))
        nobody.note(url, mapOf("authorization" to "Bearer t"), body("fetchPlaylistMetadata"))
        assertTrue(nobody.isForNobody)
        assertEquals("signed out: home, fetchPlaylistMetadata", nobody.summary)
        // Someone's: it asks who they are first.
        val someone = PlayerTraffic()
        someone.note(url, mapOf("authorization" to "Bearer t"), body("profileAttributes"))
        someone.note(url, mapOf("authorization" to "Bearer t"), body("home"))
        assertFalse(someone.isForNobody)
        assertEquals("signed in: profileAttributes, home", someone.summary)
        // A screenshot has room for a few names, and never for a token.
        repeat(20) { someone.note(url, mapOf("authorization" to "Bearer t"), body("query$it")) }
        assertTrue(someone.summary, someone.summary.length < 140 && "Bearer" !in someone.summary)
    }

    /**
     * A player that says, at each opening, the queries given with their milliseconds; how many times it was opened.
     * Its page doesn't come at all at the openings before [comesAt].
     */
    private class FakePlayer(vararg val openings: List<Pair<Long, String>>, private val comesAt: Int = 1) {
        var opened = 0
        private var traffic = PlayerTraffic()
        private var at = 0L

        fun library(patience: Long = 1500, sure: Long = 200) = runBlocking {
            awaitLibrary({ hear(); traffic }, patience, sure, every = 10, silent = 150, arrived = { opened >= comesAt }) {
                traffic = PlayerTraffic()
                at = System.nanoTime()
                opened++
            }
        }

        private fun hear() {
            if (opened < comesAt) return
            val gone = (System.nanoTime() - at) / 1_000_000
            for ((time, name) in openings[minOf(opened, openings.size) - 1]) {
                if (time <= gone) traffic.note("https://api-partner.spotify.com/pathfinder/v2/query", mapOf("authorization" to "Bearer t"),
                    """{"operationName":"$name","variables":{},"extensions":{"persistedQuery":{"version":1,"sha256Hash":"${"a".repeat(64)}"}}}""")
            }
        }
    }

    @Test
    fun opensTheLibraryAgainOnlyForNobody() {
        // Signed in: once.
        val someone = FakePlayer(listOf(20L to "profileAttributes", 60L to "libraryV3"))
        assertEquals("libraryV3", someone.library()?.name)
        assertEquals(1, someone.opened)
        // Right after the sign-in the player can open as for nobody: the second time it is signed in.
        val late = FakePlayer(listOf(20L to "home", 40L to "fetchPlaylistMetadata"), listOf(20L to "profileAttributes", 60L to "libraryV3"))
        assertEquals("libraryV3", late.library()?.name)
        assertEquals(2, late.opened)
        // The Home asked for a moment before who they are is no reason.
        val quick = FakePlayer(listOf(20L to "home", 100L to "profileAttributes", 400L to "libraryV3"))
        assertEquals("libraryV3", quick.library()?.name)
        assertEquals(1, quick.opened)
        // A slow page, still loading, has asked nothing: opened again it would start over.
        val slow = FakePlayer(listOf(900L to "profileAttributes", 950L to "libraryV3"))
        assertEquals("libraryV3", slow.library()?.name)
        assertEquals(1, slow.opened)
    }

    @Test
    fun givesUpOnAPlayerThatStaysSignedOut() {
        val nobody = FakePlayer(listOf(20L to "home"))
        assertNull(nobody.library(patience = 800))
        assertEquals("opened again only once", 2, nobody.opened)
        val nothing = FakePlayer(emptyList())
        assertNull(nothing.library(patience = 400))
        assertEquals(1, nothing.opened)
    }

    /** A request can be lost on a poor connection: without an answer for a while the page is asked for again. */
    @Test
    fun asksAgainForAPageThatDoesNotCome() {
        val lost = FakePlayer(emptyList(), listOf(20L to "profileAttributes", 60L to "libraryV3"), comesAt = 2)
        assertEquals("libraryV3", lost.library()?.name)
        assertEquals(2, lost.opened)
        // Then the whole time to load, from when it came.
        val late = FakePlayer(emptyList(), emptyList(), listOf(500L to "profileAttributes", 550L to "libraryV3"), comesAt = 3)
        assertEquals("libraryV3", late.library(patience = 700)?.name)
        assertEquals(3, late.opened)
        // Three times, and no more.
        val never = FakePlayer(emptyList(), comesAt = 99)
        assertNull(never.library())
        assertEquals(3, never.opened)
    }

    // Asking Spotify

    /** Answers each query from [answers], noting what was asked. */
    private class FakeSpotify(own: List<Pair<String, Int>> = emptyList(), val answers: (JSONObject) -> SpotifyResponse) {
        val asked = ArrayList<SpotifyRequest>()
        val web = SpotifyWeb(
            { request -> asked += request; answers(JSONObject(request.body!!)) },
            mapOf("authorization" to "Bearer t"),
            PathfinderOperation("libraryV3", "h1", "https://api-partner.spotify.com/pathfinder/v2/query", JSONObject("""{"flatten":false,"filters":["Playlists"]}""").apply { own.forEach { (name, value) -> put(name, value) } }),
            PathfinderOperation("fetchPlaylist", "h2", "https://api-partner.spotify.com/pathfinder/v2/query", JSONObject("""{"uri":"spotify:playlist:first"}""")),
        )
    }

    @Test
    fun readsPlaylistsInFoldersToo() = runBlocking {
        val spotify = FakeSpotify { SpotifyResponse(200, null, library) }
        val playlists = spotify.web.playlists()
        assertEquals(listOf("spotify:playlist:AAA", "spotify:playlist:CCC"), playlists.map { it.uri })
        assertEquals("Luca", playlists[0].owner)
        assertEquals("https://i.scdn.co/image/a", playlists[0].imageUrl)
        val sent = JSONObject(spotify.asked.single().body!!)
        assertTrue("folders opened", sent.getJSONObject("variables").getBoolean("flatten"))
        assertEquals("h1", sent.getJSONObject("extensions").getJSONObject("persistedQuery").getString("sha256Hash"))
        assertEquals("Bearer t", spotify.asked.single().headers["authorization"])
    }

    @Test
    fun aListSpotifyRefusesIsAskedForAsThePageDoes() = runBlocking {
        // The page asks for 50 at a time and with folders closed: more than that may be refused.
        val spotify = FakeSpotify(listOf("limit" to 50, "offset" to 0)) { asked ->
            if (asked.getJSONObject("variables").getInt("limit") > 50 || asked.getJSONObject("variables").getBoolean("flatten")) SpotifyResponse(400, null, "")
            else SpotifyResponse(200, null, library.replace("\"totalCount\":3", "\"totalCount\":70"))
        }
        assertEquals(listOf("spotify:playlist:AAA", "spotify:playlist:CCC"), spotify.web.playlists().map { it.uri })
        assertEquals(listOf(0, 0, 50), spotify.asked.map { JSONObject(it.body!!).getJSONObject("variables").getInt("offset") })
    }

    @Test
    fun readsAPlaylistPastItsFirstHundredSongs() = runBlocking {
        val spotify = FakeSpotify { asked ->
            val from = asked.getJSONObject("variables").getInt("offset")
            SpotifyResponse(200, null, page(from, minOf(100, 250 - from), 250))
        }
        val content = spotify.web.content("spotify:playlist:AAA")
        assertEquals(250, content.songs.size)
        assertEquals("Brano 249", content.songs.last()?.title)
        assertEquals(200.5, content.songs[0]!!.durationSeconds!!, 0.001)
        assertEquals(listOf(0, 100, 200), spotify.asked.map { JSONObject(it.body!!).getJSONObject("variables").getInt("offset") })
        assertTrue(spotify.asked.all { JSONObject(it.body!!).getJSONObject("variables").getString("uri") == "spotify:playlist:AAA" })
    }

    @Test
    fun saysWhichQueryFailedAndHow() {
        fun failure(response: SpotifyResponse) = assertThrows(SpotifyException::class.java) {
            runBlocking { FakeSpotify { response }.web.playlists() }
        }
        assertTrue(failure(SpotifyResponse(500, null, "")).message!!.contains("libraryV3: HTTP 500"))
        assertTrue(failure(SpotifyResponse(200, null, "<html>")).message!!.contains("libraryV3: unreadable answer"))
        assertTrue(failure(SpotifyResponse(200, null, """{"errors":[{"message":"PersistedQueryNotFound"}],"data":null}""")).message!!.contains("PersistedQueryNotFound"))
        assertThrows(SpotifySessionExpired::class.java) { runBlocking { FakeSpotify { SpotifyResponse(401, null, "") }.web.playlists() } }
    }

    // Answers

    @Test
    fun keepsWhatSpotifyCantPlayAsGaps() {
        val page = SpotifyParse.playlistPage(JSONObject("""
            {"data":{"playlistV2":{"__typename":"Playlist","name":"Estate","content":{"totalCount":250,"items":[
              {"itemV2":{"data":{"__typename":"Track","name":"Bohemian Rhapsody - Remastered 2011",
                "artists":{"items":[{"profile":{"name":"Queen"}}]},"trackDuration":{"totalMilliseconds":354320}}}},
              {"itemV2":{"data":{"__typename":"NotFound"}}},
              {"itemV2":{"data":{"__typename":"Episode","name":"Un podcast"}}}
            ]}}}}"""))
        assertEquals("Estate", page.name)
        assertEquals(250, page.total)
        assertEquals("Bohemian Rhapsody - Remastered 2011", page.songs[0]?.title)
        assertEquals(listOf(null, null), page.songs.drop(1))
        assertThrows(SpotifyException::class.java) { SpotifyParse.playlistPage(JSONObject("""{"data":{}}""")) }
        val source = SpotifyPlaylists.source("", SpotifyPlaylistContent("Estate", page.songs))
        assertEquals("Estate", source.name)
        assertEquals("Spotify", source.service)
        assertEquals(PlaylistImport.Row("Bohemian Rhapsody - Remastered 2011", listOf("Queen"), null, 354.32), source.rows[0])
        assertEquals(PlaylistImport.Issue.UNAVAILABLE, source.rows[1].issue)
    }

    // Several playlists

    private fun playlist(name: String) = SpotifyPlaylist("spotify:playlist:$name", name, null, null)
    private fun content(vararg titles: String) = SpotifyPlaylistContent(null, titles.map { SpotifySong(it, listOf("A"), null, null) })
    private fun outcome(source: PlaylistImport.Source) = PlaylistImport.Outcome(
        Playlist(name = source.name!!, tracks = source.rows.map { Track("v" + it.title, it.title, it.artists) }),
        source.rows.map { PlaylistImport.Entry(it, Track("v" + it.title, it.title, it.artists), null) }, false,
    )

    @Test
    fun anEmptyPlaylistOrOneThatFailsDoesntStopTheOthers() = runBlocking {
        val log = ArrayList<String>()
        val report = SpotifyPlaylists.importAll(
            listOf("Uno", "Vuota", "Rotta", "Due").map(::playlist),
            read = { log += "read ${it.name}"; when (it.name) {
                "Vuota" -> content()
                "Rotta" -> throw SpotifyException("fetchPlaylist: HTTP 500")
                else -> content("a", "b")
            } },
            wasRead = { log += "all read" },
            make = { source, _ -> log += "make ${source.name}"; outcome(source) },
            status = {},
        )
        assertEquals(listOf("Uno", "Due"), report.imports.map { it.playlist.name })
        assertEquals(listOf("Vuota"), report.empty)
        assertEquals("Rotta", report.failed.single().first)
        assertTrue(report.failed.single().second.contains("HTTP 500"))
        // Everything is read before the long search, so Spotify's page can be closed.
        assertEquals(listOf("read Uno", "read Vuota", "read Rotta", "read Due", "all read", "make Uno", "make Due"), log)
    }

    @Test
    fun stoppedHalfwayItKeepsWhatWasMade() {
        val made = ArrayList<String>()
        assertThrows(CancellationException::class.java) {
            runBlocking {
                SpotifyPlaylists.importAll(
                    listOf("Uno", "Due").map(::playlist), read = { content("a") }, wasRead = {},
                    make = { source, _ -> if (source.name == "Due") throw CancellationException() else outcome(source) },
                    status = {}, onMade = { made += it.playlist.name },
                )
            }
        }
        assertEquals(listOf("Uno"), made)
    }
}
