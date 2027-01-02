package com.onda.seaglass

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.SessionError
import com.google.common.util.concurrent.ListenableFuture
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.ArtworkProvider
import com.onda.seaglass.playback.CarLibrary
import com.onda.seaglass.playback.LibraryCallback
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.playback.QuickPlay
import com.onda.seaglass.playback.toTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The library on the car's screen (Android Auto): what it lists, what plays when one of its rows is touched
 * or a song is asked for by voice, and the same through a real Media3 browser, as Android Auto has it.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CarLibraryCheck {
    private fun song(id: String, title: String = "Brano $id") =
        Track(id, title, listOf("Artista $id"), "Album", 200.0, "https://lh3.googleusercontent.com/$id=w60-h60")

    private open class Songs : CarLibrary.Music {
        override var liked = listOf<Track>()
        override var playlists = listOf<Playlist>()
        override var downloads = listOf<Track>()
        override var history = listOf<Track>()
        override var lastPlaylist: String? = null
        override var playing: String? = null
        override var resume: PlayerController.ResumePoint? = null
        override suspend fun picks() = listOf<Track>()
        override suspend fun search(query: String) = listOf<Track>()
        override suspend fun radio(videoId: String) = listOf<Track>()
    }

    private val a = song("a")
    private val b = song("b")
    private val c = song("c")
    private val music = object : Songs() {
        override suspend fun picks() = listOf(c, a)
        override suspend fun search(query: String) = if (query == "niente") emptyList() else listOf(song("s1", query), song("s2"))
        override suspend fun radio(videoId: String) = listOf(song(videoId), song("r1"), song("r2"))
    }.apply {
        liked = listOf(a, b)
        playlists = listOf(Playlist("vuota", "Vuota"), Playlist("p/1", "In viaggio", listOf(b, c, a)))
        downloads = listOf(c)
        history = listOf(b, a)
    }
    private val library = CarLibrary(music)

    private fun List<MediaItem>.titles() = map { it.mediaMetadata.title.toString() }
    private fun rows(id: String) = runBlocking { requireNotNull(library.children(id)) }
    private fun queue(id: String) = runBlocking { library.queue(id) }

    @Test
    fun theFourTabs() {
        val tabs = rows(CarLibrary.ROOT)
        assertEquals(listOf("Per te", "Playlist", "Scaricati", "Recenti"), tabs.titles())
        assertTrue(tabs.all { it.mediaMetadata.isBrowsable == true && it.mediaMetadata.isPlayable == false && it.mediaMetadata.artworkUri != null })
        assertNull("an unknown page isn't an empty one", runBlocking { library.children("altro") })
        for (tab in tabs) assertTrue(tab.mediaId, rows(tab.mediaId).isNotEmpty())
    }

    @Test
    fun aRowPlaysItsListFromThere() {
        val playlists = rows(rows(CarLibrary.ROOT)[1].mediaId)
        assertEquals("empty ones aren't shown", listOf("Preferiti", "In viaggio"), playlists.titles())
        val songs = rows(playlists[1].mediaId)
        assertEquals(listOf("Riproduzione casuale", "Brano b", "Brano c", "Brano a"), songs.titles())
        val chosen = requireNotNull(queue(songs[2].mediaId))
        assertEquals(listOf(b, c, a), chosen.tracks)
        assertEquals(1, chosen.start)
        assertEquals("In viaggio", chosen.source)
        assertEquals("p/1", chosen.playlistId)
        val shuffled = requireNotNull(queue(songs[0].mediaId))
        assertEquals(true, shuffled.shuffle)
        assertEquals(3, shuffled.tracks.size)
        assertNull("a light row: the song's whole data isn't sent to the car", songs[2].toTrack())
    }

    @Test
    fun aListChangedMeanwhileStillPlaysTheSongChosen() {
        val row = rows(rows(CarLibrary.ROOT)[3].mediaId).last()
        assertEquals("Brano a", row.mediaMetadata.title.toString())
        music.history = listOf(c, b, a)
        assertEquals("a", queue(row.mediaId)?.let { it.tracks[it.start].videoId })
        music.history = listOf(c)
        assertNull("gone: nothing rather than another song", queue(row.mediaId))
        assertNull(queue("song/x"))
        assertNull(queue(""))
    }

    @Test
    fun quickPlay() {
        val home = rows(rows(CarLibrary.ROOT)[0].mediaId)
        assertEquals(listOf("Preferiti", "Ultima playlist", "Radio", "Brano c", "Brano a"), home.titles())
        assertEquals(true, queue(home[0].mediaId)?.shuffle)
        assertEquals("the first one with songs, until one is played", "p/1", queue(home[1].mediaId)?.playlistId)
        val radio = requireNotNull(queue(home[2].mediaId))
        assertEquals("the song it starts from, once", listOf(radio.tracks[0].videoId, "r1", "r2"), radio.tracks.map { it.videoId })
        music.resume = PlayerController.ResumePoint(listOf(a, b), 1, 42_000, "Album", null)
        val again = rows(rows(CarLibrary.ROOT)[0].mediaId).first()
        assertEquals("Riprendi Brano b", again.mediaMetadata.title.toString())
        assertEquals(42_000L, queue(again.mediaId)?.positionMs)
    }

    @Test
    fun aNewLibraryHasOnlyWhatWorks() {
        val empty = CarLibrary(Songs())
        val home = runBlocking { empty.children(empty.children(CarLibrary.ROOT)!![0].mediaId) }!!
        assertEquals(emptyList<String>(), home.titles())
        assertNull(runBlocking { empty.queue("start/favourites") })
        assertNull(runBlocking { empty.find("") })
    }

    @Test
    fun askedForByVoice() = runBlocking {
        assertEquals("p/1", library.find("in viaggio")?.playlistId)
        assertEquals(listOf("s1", "r1", "r2"), library.find("Una canzone")?.tracks?.map { it.videoId })
        assertNull(library.find("niente"))
        assertNotNull("\"metti della musica\": what there is", library.find(""))
    }

    @Test
    fun theRadioDoesntStartFromWhatPlaysOrFromTheDevicesSongs() {
        val local = song("local:1")
        assertEquals("a", QuickPlay.radioSeed(listOf(b, local, a), emptyList(), playing = "b") { 0 }?.videoId)
        assertEquals("the only one", "b", QuickPlay.radioSeed(listOf(b), emptyList(), playing = "b") { 0 }?.videoId)
        assertEquals("no history: a favourite", "c", QuickPlay.radioSeed(emptyList(), listOf(local, c), playing = null) { it - 1 }?.videoId)
        assertNull(QuickPlay.radioSeed(listOf(local), emptyList(), null) { 0 })
    }

    @Test
    fun coversComeOnlyFromYouTubesHosts() {
        val url = "https://lh3.googleusercontent.com/abc=w226-h226"
        assertEquals(url, ArtworkProvider.address(ArtworkProvider.uri(url)!!))
        assertNull(ArtworkProvider.uri(null))
        for (other in listOf("http://lh3.googleusercontent.com/a", "https://example.com/a", "https://googleusercontent.com.example.com/a", "file:///data/a", "https://a@example.com/lh3.googleusercontent.com")) {
            assertNull(other, ArtworkProvider.uri(other))
            val forged = ArtworkProvider.uri(url)!!.buildUpon().path(android.util.Base64.encodeToString(other.toByteArray(), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP)).build()
            assertNull(other, ArtworkProvider.address(forged))
        }
    }

    // MARK: Through Media3, as Android Auto

    private fun <T> ListenableFuture<T>.wait(): T {
        val end = System.currentTimeMillis() + 10_000
        while (!isDone && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        return get(1, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun until(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertTrue(condition())
    }

    @Test
    fun aBrowserFindsAListAndPlaysFromIt() {
        val context = RuntimeEnvironment.getApplication()
        val player = ExoPlayer.Builder(context).build()
        var signedIn = false
        val callback = LibraryCallback(CoroutineScope(Dispatchers.Main), library) { signedIn }
        val session = MediaLibrarySession.Builder(context, player, callback).setId("check").build()
        val browser = MediaBrowser.Builder(context, session.token).buildAsync().wait()
        assertEquals(SessionError.ERROR_PERMISSION_DENIED, browser.getLibraryRoot(null).wait().resultCode)
        signedIn = true
        val root = requireNotNull(browser.getLibraryRoot(null).wait().value)
        val tabs = requireNotNull(browser.getChildren(root.mediaId, 0, 50, null).wait().value)
        assertEquals(4, tabs.size)
        val playlists = requireNotNull(browser.getChildren(tabs[1].mediaId, 0, 50, null).wait().value)
        val songs = requireNotNull(browser.getChildren(playlists[1].mediaId, 0, 50, null).wait().value)
        assertEquals("page by page", 2, browser.getChildren(playlists[1].mediaId, 1, 2, null).wait().value?.size)
        assertFalse(browser.getChildren("altro", 0, 50, null).wait().resultCode == LibraryResult.RESULT_SUCCESS)
        // Only its ID, as the older protocol Android Auto speaks has it.
        browser.setMediaItem(MediaItem.Builder().setMediaId(songs[2].mediaId).build())
        until { player.mediaItemCount == 3 }
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals("whole songs, with their link", listOf(b, c, a), (0 until 3).map { player.getMediaItemAt(it).toTrack() })
        assertTrue((0 until 3).all { player.getMediaItemAt(it).localConfiguration != null })
        assertEquals("the app knows what plays", "In viaggio", PlayerController.state.value.source)
        assertEquals("p/1", PlayerController.state.value.playlistId)
        // By voice.
        browser.setMediaItem(MediaItem.Builder().setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery("Una canzone").build()).build())
        until { player.getMediaItemAt(0).mediaId == "s1" }
        assertNull(PlayerController.state.value.playlistId)
        signedIn = false
        assertEquals(SessionError.ERROR_PERMISSION_DENIED, browser.getChildren(root.mediaId, 0, 50, null).wait().resultCode)
        browser.release()
        session.release()
        player.release()
    }
}
