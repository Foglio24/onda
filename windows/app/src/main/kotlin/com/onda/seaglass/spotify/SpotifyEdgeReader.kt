package com.onda.seaglass.spotify

/** What the sync reads Spotify with on Windows: Edge without a window ([SpotifyBrowser]), closed as soon as the player's queries are known. */
object SpotifyEdgeReader : SpotifySync.Reader {
    private var web: SpotifyWeb? = null

    override val isSignedIn: Boolean get() = SpotifyBrowser.hasProfile
    /** (The import holds the sync while it works, and leaves no Edge open after.) */
    override val isFree: Boolean get() = true
    override val isOnline: Boolean get() = true

    override suspend fun read(uri: String): SpotifyPlaylistContent {
        val id = SpotifyLink.playlistId(uri)
        web?.let {
            try {
                return it.content(uri)
            } catch (_: SpotifySessionExpired) {
                // The token lasts about an hour: the player opened again has a new one.
            }
        }
        return SpotifyBrowser.quietly(id).also { web = it }.content(uri)
    }

    override suspend fun close() {
        web = null
    }
}
