package com.onda.seaglass.cast

import android.net.Uri
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.common.images.WebImage
import org.json.JSONObject

/**
 * A Google Cast device as [CastBrain] speaks to it, in the terms of Google's library: its queue never has more than the
 * song playing and the next one, and every song goes there with an ID of its own that comes back in what it says.
 */
class CastStation(private val remote: Remote, private val heard: (CastStatus) -> Unit) : CastReceiver {
    /** Google's `RemoteMediaClient`, as far as it's used. */
    interface Remote {
        fun load(request: MediaLoadRequestData, failed: () -> Unit)
        /** After the songs it has. */
        fun append(item: MediaQueueItem)
        fun remove(items: IntArray)
        fun play()
        fun pause()
        fun seek(positionMs: Long)
        fun refresh()
    }

    private companion object {
        const val ID = "id"
        /** Something that plays and isn't a song of ours is another app's. */
        const val OTHER = "other"
        /** How long before its turn a song may be fetched. */
        const val PRELOAD = 20.0
    }

    /** The songs given, by their ID, with their address: some devices only give that back. */
    private val given = LinkedHashMap<String, String>()
    /** The places the songs have in the device's queue, and those already asked to be taken off. */
    private val places = mutableMapOf<Int, String>()
    private val removed = mutableSetOf<Int>()
    private var playing: String? = null
    private var next: String? = null

    // MARK: What it says

    private fun songOf(media: MediaInfo?): String? {
        media ?: return null
        return idIn(media.customData) ?: given.entries.firstOrNull { it.value == media.contentId }?.key
    }

    private fun idIn(data: JSONObject?): String? = data?.optString(ID)?.ifEmpty { null }

    /** [status] null: nothing is there any more. */
    fun told(status: MediaStatus?, positionMs: Long) {
        if (status == null) {
            playing?.let { heard(CastStatus(it, CastState.IDLE, CastIdle.CANCELLED, 0.0, null)) }
            return
        }
        for (item in status.queueItems.orEmpty()) {
            places[item.itemId] = idIn(item.customData) ?: songOf(item.media) ?: continue
        }
        val media = status.mediaInfo
        val song = places[status.currentItemId] ?: songOf(media) ?: if (media == null) playing else null
        val state = when (status.playerState) {
            MediaStatus.PLAYER_STATE_PLAYING -> CastState.PLAYING
            MediaStatus.PLAYER_STATE_PAUSED -> CastState.PAUSED
            MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> CastState.BUFFERING
            MediaStatus.PLAYER_STATE_IDLE -> CastState.IDLE
            else -> return
        }
        if (song != null && song in given && state != CastState.IDLE) {
            playing = song
            if (next == song) next = null
        }
        tidy()
        val idle = when (status.idleReason) {
            MediaStatus.IDLE_REASON_FINISHED -> CastIdle.FINISHED
            MediaStatus.IDLE_REASON_ERROR -> CastIdle.ERROR
            MediaStatus.IDLE_REASON_CANCELED -> CastIdle.CANCELLED
            MediaStatus.IDLE_REASON_INTERRUPTED -> CastIdle.INTERRUPTED
            else -> null
        }
        heard(
            CastStatus(
                song ?: if (media != null && state != CastState.IDLE) OTHER else null,
                state, idle.takeIf { state == CastState.IDLE }, positionMs.coerceAtLeast(0) / 1000.0,
                media?.streamDuration?.takeIf { it > 0 }?.let { it / 1000.0 },
            ),
        )
    }

    /** Only the song playing and the next one stay in the device's queue. */
    private fun tidy() {
        val gone = places.filter { (place, song) -> song != playing && song != next && song in given && place !in removed }.keys
        if (gone.isEmpty()) return
        removed += gone
        remote.remove(gone.toIntArray())
    }

    // MARK: What it's asked

    private fun described(song: CastSong): MediaInfo {
        given[song.id] = song.url
        if (given.size > 20) given.remove(given.keys.first())
        val track = song.track
        val about = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK)
        about.putString(MediaMetadata.KEY_TITLE, track.title)
        about.putString(MediaMetadata.KEY_ARTIST, track.artist)
        track.album?.let { about.putString(MediaMetadata.KEY_ALBUM_TITLE, it) }
        track.largeArtwork?.let { about.addImage(WebImage(Uri.parse(it))) }
        return MediaInfo.Builder(song.url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(song.mime)
            .setMetadata(about)
            .setCustomData(JSONObject().put(ID, song.id))
            .apply { track.duration?.takeIf { it > 0 }?.let { setStreamDuration((it * 1000).toLong()) } }
            .build()
    }

    override fun load(song: CastSong, position: Double, playing: Boolean) {
        places.clear()
        removed.clear()
        next = null
        this.playing = song.id
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(described(song))
            .setAutoplay(playing)
            .setCurrentTime((position * 1000).toLong())
            .setCustomData(JSONObject().put(ID, song.id))
            .build()
        remote.load(request) { heard(CastStatus(song.id, CastState.IDLE, CastIdle.ERROR, 0.0, null)) }
    }

    override fun follow(song: CastSong?) {
        next = song?.id
        tidy()
        song ?: return
        remote.append(
            MediaQueueItem.Builder(described(song)).setAutoplay(true).setPreloadTime(PRELOAD).setCustomData(JSONObject().put(ID, song.id)).build(),
        )
    }

    override fun play() = remote.play()
    override fun pause() = remote.pause()
    override fun seek(position: Double) = remote.seek((position * 1000).toLong())
    override fun refresh() = remote.refresh()
}
