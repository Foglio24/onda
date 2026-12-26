package com.onda.seaglass.cast

import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaStatus
import com.onda.seaglass.model.Track
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a Google Cast device is asked for, in Google's own terms, and what is read in its answers ([CastStation]). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CastStationCheck {
    private class Remote : CastStation.Remote {
        val told = mutableListOf<String>()
        var loaded: MediaLoadRequestData? = null
        var failed: () -> Unit = {}
        var added: MediaQueueItem? = null

        override fun load(request: MediaLoadRequestData, failed: () -> Unit) {
            told += "load"
            loaded = request
            this.failed = failed
        }
        override fun append(item: MediaQueueItem) { told += "append"; added = item }
        override fun remove(items: IntArray) { told += "remove ${items.toList()}" }
        override fun play() { told += "play" }
        override fun pause() { told += "pause" }
        override fun seek(positionMs: Long) { told += "seek $positionMs" }
        override fun refresh() { told += "refresh" }
    }

    private val remote = Remote()
    private val heard = mutableListOf<CastStatus>()
    private val station = CastStation(remote) { heard += it }

    private fun song(id: String) = CastSong(
        id, Track("video-$id", "Brano $id", listOf("Artista"), album = "Album", duration = 200.0, artworkUrl = "https://example.org/$id.jpg"),
        "https://example.org/$id", "audio/mp4",
    )

    /** What a device says of the songs it has, as it writes it. */
    private fun says(
        state: String, current: Int, items: Map<Int, String> = emptyMap(), idle: String? = null, position: Double = 0.0, media: JSONObject? = null,
    ) {
        val status = JSONObject().put("mediaSessionId", 1).put("playbackRate", 1).put("playerState", state).put("currentTime", position)
            .put("supportedMediaCommands", 12303).put("volume", JSONObject().put("level", 1).put("muted", false)).put("currentItemId", current)
        idle?.let { status.put("idleReason", it) }
        media?.let { status.put("media", it) }
        if (items.isNotEmpty()) {
            status.put("items", JSONArray(items.map { (place, id) -> JSONObject().put("itemId", place).put("autoplay", true).put("media", media(id)) }))
        }
        station.told(MediaStatus(status), (position * 1000).toLong())
    }

    private fun media(id: String, named: Boolean = true) = JSONObject().put("contentId", "https://example.org/$id").put("streamType", "BUFFERED")
        .put("contentType", "audio/mp4").put("duration", 201.5).apply { if (named) put("customData", JSONObject().put("id", id)) }

    @Test
    fun aSongAsItsGiven() {
        station.load(song("a"), 12.5, playing = true)
        val request = remote.loaded!!
        assertEquals(12_500, request.currentTime)
        assertEquals(true, request.autoplay)
        val media = request.mediaInfo!!
        assertEquals("https://example.org/a", media.contentId)
        assertEquals("audio/mp4", media.contentType)
        assertEquals(200_000, media.streamDuration)
        assertEquals("Brano a", media.metadata!!.getString(MediaMetadata.KEY_TITLE))
        assertEquals("Artista", media.metadata!!.getString(MediaMetadata.KEY_ARTIST))
        assertEquals("Album", media.metadata!!.getString(MediaMetadata.KEY_ALBUM_TITLE))
        assertEquals("https://example.org/a.jpg", media.metadata!!.images.single().url.toString())
        station.play(); station.pause(); station.seek(3.25); station.refresh()
        assertEquals(listOf("load", "play", "pause", "seek 3250", "refresh"), remote.told)
    }

    @Test
    fun whatItSaysItsDoing() {
        station.load(song("a"), 0.0, playing = true)
        says("BUFFERING", 1, mapOf(1 to "a"), media = media("a"))
        assertEquals(CastStatus("a", CastState.BUFFERING, null, 0.0, 201.5), heard.last())
        says("PLAYING", 1, mapOf(1 to "a"), position = 4.0, media = media("a"))
        assertEquals(CastStatus("a", CastState.PLAYING, null, 4.0, 201.5), heard.last())
        says("PAUSED", 1, mapOf(1 to "a"), position = 6.0, media = media("a"))
        assertEquals(CastState.PAUSED, heard.last().state)
        says("IDLE", 1, mapOf(1 to "a"), idle = "FINISHED", media = media("a"))
        assertEquals(CastStatus("a", CastState.IDLE, CastIdle.FINISHED, 0.0, 201.5), heard.last())
        says("IDLE", 1, mapOf(1 to "a"), idle = "ERROR", media = media("a"))
        assertEquals(CastIdle.ERROR, heard.last().idle)
        // Nothing there any more.
        station.told(null, 0)
        assertEquals(CastStatus("a", CastState.IDLE, CastIdle.CANCELLED, 0.0, null), heard.last())
    }

    @Test
    fun aSongIsKnownByItsAddressToo() {
        station.load(song("a"), 0.0, playing = true)
        says("PLAYING", 1, media = media("a", named = false))
        assertEquals("a", heard.last().id)
        says("PLAYING", 7, media = media("theirs", named = false))
        assertEquals("other", heard.last().id)
    }

    @Test
    fun onlyTheSongPlayingAndTheNextOneStay() {
        station.load(song("a"), 0.0, playing = true)
        says("PLAYING", 1, mapOf(1 to "a"), media = media("a"))
        station.follow(song("b"))
        assertEquals("https://example.org/b", remote.added!!.media!!.contentId)
        assertTrue(remote.added!!.autoplay)
        says("PLAYING", 1, mapOf(1 to "a", 2 to "b"), media = media("a"))
        // Another one comes next: the first is taken off.
        station.follow(song("c"))
        assertEquals(listOf("load", "append", "remove [2]", "append"), remote.told)
        says("PLAYING", 1, mapOf(1 to "a", 3 to "c"), media = media("a"))
        // It begins by itself, and the one that's over goes.
        says("PLAYING", 3, mapOf(1 to "a", 3 to "c"), position = 0.5, media = media("c"))
        assertEquals("c", heard.last().id)
        assertEquals("remove [1]", remote.told.last())
        says("PLAYING", 3, mapOf(3 to "c"), position = 1.0, media = media("c"))
        // The song playing never is, also when it's no longer the one after another.
        station.follow(null)
        assertEquals("remove [1]", remote.told.last())
    }

    @Test
    fun aSongTakenBackBeforeItsPlaceWasKnown() {
        station.load(song("a"), 0.0, playing = true)
        says("PLAYING", 1, mapOf(1 to "a"), media = media("a"))
        station.follow(song("b"))
        station.follow(null)
        assertEquals("append", remote.told.last())
        says("PLAYING", 1, mapOf(1 to "a", 2 to "b"), media = media("a"))
        assertEquals("remove [2]", remote.told.last())
        // Asked once: the device may say its songs again before it's done.
        says("PLAYING", 1, mapOf(1 to "a", 2 to "b"), media = media("a"))
        assertEquals(1, remote.told.count { it == "remove [2]" })
    }

    @Test
    fun aSongItCantLoad() {
        station.load(song("a"), 0.0, playing = true)
        assertNull(heard.lastOrNull())
        remote.failed()
        assertEquals(CastStatus("a", CastState.IDLE, CastIdle.ERROR, 0.0, null), heard.last())
    }
}
