package com.onda.seaglass.spotify

import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.PlaylistImport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** The import from the user's Spotify account, for its dialog: the sign-in in Edge ([SpotifyBrowser]) and [SpotifyPlaylists]'s work. */
object SpotifyImport {
    private val _status = MutableStateFlow<String?>(null)
    /** What the import is doing right now. */
    val status: StateFlow<String?> = _status

    private var web: SpotifyWeb? = null

    /** The user's playlists, signing in to Spotify first if needed. */
    suspend fun playlists(): List<SpotifyPlaylist> = try {
        SpotifySync.holding { connect().playlists() }
    } finally {
        _status.value = null
    }

    /** Copies [selected] into the library; [onMade] gets each playlist as soon as it's there, so that what was made is known even when the import is stopped. */
    suspend fun import(selected: List<SpotifyPlaylist>, onMade: (PlaylistImport.Outcome) -> Unit): SpotifyPlaylists.Report = try {
        SpotifySync.holding { importAll(selected, onMade) }
    } finally {
        _status.value = null
    }

    private suspend fun importAll(selected: List<SpotifyPlaylist>, onMade: (PlaylistImport.Outcome) -> Unit): SpotifyPlaylists.Report {
        val inSync = Prefs.spotifyKeepInSync.value
        return SpotifyPlaylists.importAll(
            selected,
            read = { playlist ->
                val line = _status.value
                try {
                    (web ?: connect()).content(playlist.uri)
                } catch (_: SpotifySessionExpired) {
                    // The token lasts about an hour: the player opened again (without a window) has a new one.
                    connect().also { _status.value = line }.content(playlist.uri)
                }
            },
            wasRead = {},
            make = PlaylistImport::importSource,
            status = { _status.value = it },
            onMade = onMade,
            refresh = { playlist, content, say -> if (inSync) SpotifySync.refresh(playlist.uri, playlist.name, content, byLink = false, say) else null },
            link = { playlist, content, outcome ->
                if (inSync) withContext(Dispatchers.Main) {
                    SpotifySync.link(outcome.playlist.id, playlist.uri, playlist.name, content, outcome.entries, byLink = false)
                }
            },
        )
    }

    suspend fun signOut() {
        web = null
        SpotifySync.holding { SpotifyBrowser.signOut() }
    }

    private suspend fun connect(): SpotifyWeb = SpotifyBrowser.connect { _status.value = it }.also { web = it }
}
