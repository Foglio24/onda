package com.onda.seaglass

import com.onda.seaglass.account.YouTubeImport
import com.onda.seaglass.model.Track
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The import from the linked YouTube account: the service's answers, read defensively, and what a new import adds. */
class YouTubeImportCheck {
    private fun track(id: String) = Track(videoId = id, title = "Song $id", artists = listOf("Artist"))

    @Test
    fun readsThePlaylistsAndSkipsBrokenEntries() {
        val json = JSONObject(
            """{"channel":"A channel","liked":"LL","playlists":[
              {"id":"PLaaaaaaaaaaaaaaaa","title":" Road trip ","count":42,"privacy":"private","thumbnail":"https://i.ytimg.com/vi/x/mqdefault.jpg"},
              {"id":"PLaaaaaaaaaaaaaaaa","title":"The same again","count":1},
              {"id":"bad id!","title":"Not an id"},
              {"id":"PLbbbbbbbbbbbbbbbb","title":""},
              {"id":"PLcccccccccccccccc","title":"No count","count":null,"thumbnail":"http://insecure.example/x.jpg"},
              {"id":"LL","title":"Liked, listed by the dialog itself"},
              "not an object", null
            ]}""",
        )
        val listing = YouTubeImport.parseListing(json)
        assertEquals("A channel", listing.channel)
        assertEquals(listOf("PLaaaaaaaaaaaaaaaa", "PLcccccccccccccccc"), listing.playlists.map { it.id })
        val first = listing.playlists[0]
        assertEquals("Road trip", first.title)
        assertEquals(42, first.count)
        assertEquals("https://i.ytimg.com/vi/x/mqdefault.jpg", first.thumbnail)
        assertNull(listing.playlists[1].count)
        assertNull(listing.playlists[1].thumbnail)
        // A channel that YouTube didn't name, and an answer without playlists.
        val empty = YouTubeImport.parseListing(JSONObject("""{"channel":null}"""))
        assertNull(empty.channel)
        assertTrue(empty.playlists.isEmpty())
    }

    @Test
    fun readsTheSongsAndTheNextPage() {
        val json = JSONObject(
            """{"id":"PLaaaaaaaaaaaaaaaa","next":"CDIQAA","tracks":[
              {"videoId":"abcdefghijk","title":"First song","artist":"First artist","thumbnail":"https://i.ytimg.com/vi/abcdefghijk/mqdefault.jpg"},
              {"videoId":"short","title":"Not a video id"},
              {"videoId":"bcdefghijkl","title":"No artist"},
              {"videoId":"cdefghijklm"},
              {"title":"No id"}
            ]}""",
        )
        val (tracks, next) = YouTubeImport.parseTracks(json)
        assertEquals("CDIQAA", next)
        assertEquals(listOf("abcdefghijk", "bcdefghijkl"), tracks.map { it.videoId })
        assertEquals(listOf("First artist"), tracks[0].artists)
        assertTrue(tracks[1].artists.isEmpty())
        assertEquals("https://i.ytimg.com/vi/abcdefghijk/mqdefault.jpg", tracks[0].artworkUrl)
        // The last page.
        assertNull(YouTubeImport.parseTracks(JSONObject("""{"tracks":[],"next":null}""")).second)
    }

    @Test
    fun importedAgainOnlyTheNewSongsAreAdded() {
        // Imported before with a, b, c; then c was removed in Seaglass and x added by hand.
        val existing = listOf(track("aaaaaaaaaaa"), track("bbbbbbbbbbb"), track("xxxxxxxxxxx"))
        val seen = setOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc")
        // On YouTube now: c (removed here, so it stays out), d twice, x (already here) and e.
        val incoming = listOf("ccccccccccc", "ddddddddddd", "xxxxxxxxxxx", "ddddddddddd", "eeeeeeeeeee").map(::track)
        val added = YouTubeImport.additions(existing, incoming, seen)
        assertEquals(listOf("ddddddddddd", "eeeeeeeeeee"), added.map { it.videoId })
        // Nothing new: nothing added.
        assertTrue(YouTubeImport.additions(existing, existing, seen + "xxxxxxxxxxx").isEmpty())
    }

    @Test
    fun theRecordOfImportsSurvivesARoundTrip() {
        val links = mapOf(
            "PLaaaaaaaaaaaaaaaa" to YouTubeImport.Link("11111111-2222-3333-4444-555555555555", setOf("abcdefghijk", "bcdefghijkl")),
            "LL" to YouTubeImport.Link("66666666-7777-8888-9999-000000000000", emptySet()),
        )
        assertEquals(links, YouTubeImport.parseLinks(YouTubeImport.linksJson(links)))
        // A damaged file is no record, not a crash.
        assertTrue(YouTubeImport.parseLinks("{not json").isEmpty())
        assertTrue(YouTubeImport.parseLinks("""{"links":{"PL1":{"seen":["x"]},"PL2":"text"}}""").isEmpty())
    }

    @Test
    fun theServiceRefusalsHaveTheirOwnMessages() {
        assertEquals(YouTubeImport.Problem.NOT_SIGNED_IN, YouTubeImport.problem(401, null))
        assertEquals(YouTubeImport.Problem.NOT_LINKED, YouTubeImport.problem(409, "youtube_not_linked"))
        assertEquals(YouTubeImport.Problem.RECONNECT, YouTubeImport.problem(409, "youtube_reconnect"))
        assertEquals(YouTubeImport.Problem.QUOTA, YouTubeImport.problem(503, "youtube_quota"))
        assertEquals(YouTubeImport.Problem.UNAVAILABLE, YouTubeImport.problem(503, "youtube_unconfigured"))
        assertEquals(YouTubeImport.Problem.UNAVAILABLE, YouTubeImport.problem(502, null))
    }
}
