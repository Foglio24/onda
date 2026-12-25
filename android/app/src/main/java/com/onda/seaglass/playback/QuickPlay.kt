package com.onda.seaglass.playback

import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track

/**
 * Music at one touch, from the Home screen's widget and the car: the favourites, the last playlist and a
 * radio, by the iPhone's rules (WidgetPlayback.swift, QuickPlay.swift).
 */
object QuickPlay {
    /** How far back in the history the radio looks for its first song. */
    private const val RECENT_SONGS = 25

    /**
     * One of the last songs listened to, or a favourite when there is no history; not the one [playing]
     * unless it's the only one. The phone's own files have no radio. [pick] chooses among as many as it's given.
     */
    fun radioSeed(history: List<Track>, liked: List<Track>, playing: String?, pick: (Int) -> Int = { (0 until it).random() }): Track? {
        val recent = history.filterNot { LocalMusic.isLocal(it.videoId) }.take(RECENT_SONGS)
        val candidates = recent.ifEmpty { liked.filterNot { LocalMusic.isLocal(it.videoId) } }
        val songs = candidates.filter { it.videoId != playing }.ifEmpty { candidates }
        return if (songs.isEmpty()) null else songs[pick(songs.size)]
    }

    /** The playlist played last, or the first one with songs. */
    fun lastPlaylist(playlists: List<Playlist>, last: String?): Playlist? {
        val full = playlists.filter { it.tracks.isNotEmpty() }
        return full.firstOrNull { it.id == last } ?: full.firstOrNull()
    }

    /** In a random order: from the first one, it would be the same songs every time. */
    suspend fun favourites() {
        val liked = Library.liked.value
        if (liked.isEmpty()) radio() else PlayerController.play(liked, shuffle = true, source = tr("Preferiti"))
    }

    /** In its order, as its page's play button does; already in the queue, it goes on from where it is. */
    suspend fun playlist() {
        val playlist = lastPlaylist(Library.playlists.value, Prefs.lastPlaylist.value) ?: return favourites()
        val state = PlayerController.state.value
        if (state.playlistId == playlist.id && state.current != null) {
            if (!state.isPlaying) PlayerController.toggle()
        } else {
            PlayerController.play(playlist.tracks, shuffle = false, source = playlist.name, playlistId = playlist.id)
        }
    }

    suspend fun radio() {
        val seed = radioSeed(Library.history.value, Library.liked.value, PlayerController.state.value.current?.videoId)
        if (seed != null) return PlayerController.playRadio(seed)
        // Nothing listened to yet: songs for everyone, as the Home's.
        val songs = Recommendations.suitable(runCatching { InnerTube.searchSongs("feel good songs") }.getOrDefault(emptyList()))
        PlayerController.play(songs, source = tr("Radio"))
    }

    /** Play or pause; with nothing in the queue, what was playing when the app was last closed, or the favourites. */
    suspend fun toggle() {
        if (PlayerController.state.value.current != null) return PlayerController.toggle()
        PlayerController.resumePoint()?.let(PlayerController::resume) ?: favourites()
    }
}
