package com.onda.seaglass

import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.data.SongLink
import com.onda.seaglass.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** The link of one song, pasted in Search, as on the iPhone and Windows. */
class SongLinkCheck {
    private fun track(id: String, artist: String, duration: Double = 213.0) = Track(id, "Never Gonna Give You Up", listOf(artist), duration = duration)

    @Test
    fun recognisesASongsLink() {
        assertEquals(SongLink.Spotify("4uLU6hMCjMI75M1A2tKUQC"),
            SongLink.parse("Ascolta: https://open.spotify.com/intl-it/track/4uLU6hMCjMI75M1A2tKUQC?si=abc bella"))
        assertEquals(SongLink.Spotify("4uLU6hMCjMI75M1A2tKUQC"), SongLink.parse("spotify:track:4uLU6hMCjMI75M1A2tKUQC"))
        assertEquals(SongLink.AppleMusic("1559523359", "it"), SongLink.parse("https://music.apple.com/it/album/x/1559523357?i=1559523359"))
        assertEquals(SongLink.AppleMusic("1559523359", "us"), SongLink.parse("https://music.apple.com/us/song/x/1559523359"))
        for (link in listOf("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMx", "https://youtu.be/dQw4w9WgXcQ?si=a", "https://www.youtube.com/shorts/dQw4w9WgXcQ")) {
            assertEquals(SongLink.YouTube("dQw4w9WgXcQ"), SongLink.parse(link))
        }
        assertEquals(SongLink.Short("https://spotify.link/AbC"), SongLink.parse("https://spotify.link/AbC"))
    }

    @Test
    fun leavesTheRestAlone() {
        for (text in listOf("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", "https://open.spotify.com/track/", "https://open.spotify.com/track/../x",
            "https://music.apple.com/it/album/x/1559523357", "https://music.apple.com/it/album/x/1?i=1%26country=us", "https://music.youtube.com/playlist?list=PLx",
            "https://youtu.be/short", "https://notspotify.com/track/4uLU6hMCjMI75M1A2tKUQC", "https://spotify.com.evil.com/track/4uLU6hMCjMI75M1A2tKUQC",
            "never gonna give you up", "", "https://", "spotify:track:")) {
            assertNull(text, SongLink.parse(text))
        }
        assertNull("a song's page isn't a playlist", PlaylistImport.parseLink("https://music.apple.com/us/song/x/1559523359"))
    }

    @Test
    fun readsWhatTheServicesSay() {
        val page = """<script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{"type":"track",""" +
            """"title":"Never Gonna Give You Up","artists":[{"name":"Rick Astley"},{"name":" "}],"duration":213560}}}}}}</script>"""
        assertEquals(PlaylistImport.Row("Never Gonna Give You Up", listOf("Rick Astley"), duration = 213.56), SongLink.spotifySong(page))
        val answer = """{"resultCount":1,"results":[{"kind":"song","trackName":"Never Gonna Give You Up","artistName":"Rick Astley",""" +
            """"collectionName":"3 Originals","trackTimeMillis":213573}]}"""
        assertEquals(PlaylistImport.Row("Never Gonna Give You Up", listOf("Rick Astley"), "3 Originals", 213.573), SongLink.appleSong(answer))
        for (changed in listOf("", "<html>changed</html>", """{"results":[]}""", """{"results":[{"kind":"song"}]}""", """<script id="__NEXT_DATA__">{"props":3}</script>""")) {
            assertNull(SongLink.spotifySong(changed))
            assertNull(SongLink.appleSong(changed))
        }
    }

    @Test
    fun putsTheSongFirst() = runBlocking {
        val linked = SongLink.Song(PlaylistImport.Row("Never Gonna Give You Up", listOf("Rick Astley"), duration = 213.56))
        val cover = track("cover", "Somebody Else")
        val right = track("right", "Rick Astley", 214.0)
        assertEquals("Rick Astley Never Gonna Give You Up", linked.words)
        assertEquals(listOf("right", "cover"), SongLink.results(linked, listOf(cover, right)) { error("found already") }.map { it.videoId })
        assertEquals("asked as an import does", listOf("right", "cover"), SongLink.results(linked, listOf(cover)) { right }.map { it.videoId })
        assertEquals("without it the results stay", listOf("cover"), SongLink.results(linked, listOf(cover)) { null }.map { it.videoId })
        assertEquals("a refusal too", listOf("cover"), SongLink.results(linked, listOf(cover)) { throw IOException("429") }.map { it.videoId })
        val own = SongLink.Song(linked.row, right)
        assertEquals("a YouTube link's song isn't there twice", listOf("right", "cover"), SongLink.results(own, listOf(cover, right)) { null }.map { it.videoId })
    }
}
