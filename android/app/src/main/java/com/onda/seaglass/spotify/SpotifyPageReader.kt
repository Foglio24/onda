package com.onda.seaglass.spotify

import android.content.Context
import com.onda.seaglass.data.Network
import java.io.IOException

/** What the sync reads Spotify with on Android: the import's web view, unseen behind the app (see AppRoot). */
class SpotifyPageReader(private val context: Context) : SpotifySync.Reader {
    /** The signed-in account's player. A public playlist's reads only that one. */
    private var web: SpotifyWeb? = null

    override val isSignedIn: Boolean get() = SpotifySession.isSignedIn
    override val isFree: Boolean get() = !SpotifyImport.isBusy
    override val isOnline: Boolean get() = Network.isOnline

    override suspend fun read(uri: String): SpotifyPlaylistContent {
        if (!isSignedIn) return SpotifySession.connectToPublic(context, SpotifyLink.playlistId(uri) ?: throw SpotifyLoginCancelled()).content(uri)
        web?.takeIf { SpotifySession.view.value != null }?.let {
            try {
                return it.content(uri)
            } catch (e: IOException) {
                // The token lasts about an hour, and Android may have closed the page: the player is opened again.
                if (e !is SpotifySessionExpired && SpotifySession.view.value != null) throw e
            }
        }
        return SpotifySession.connect(context, signIn = false) {}.also { web = it }.content(uri)
    }

    override suspend fun close() {
        web = null
        // (An import that has just taken the page keeps it.)
        if (!SpotifyImport.hasPage) SpotifySession.close()
    }
}
