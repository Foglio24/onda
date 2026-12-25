package com.onda.seaglass.spotify

import com.onda.seaglass.core.tr
import com.onda.seaglass.data.PlaylistImport
import java.io.IOException

/**
 * Copies Spotify playlists into the library, one after the other: read from the user's account (private ones
 * too, and past the 100 songs of a public link), then looked up on YouTube Music by [PlaylistImport], as a link
 * or a file is: the same rules and the same summary. The same file on Android and Windows.
 */
object SpotifyPlaylists {
    /** What an import of several playlists did. */
    data class Report(
        val imports: List<PlaylistImport.Outcome>,
        /** Names of the playlists that had no songs: nothing to make. */
        val empty: List<String>,
        /** The playlists that couldn't be read, with the reason. */
        val failed: List<Pair<String, String>>,
    )

    /**
     * Reads every playlist, then makes them ([make]): one that is empty or can't be read doesn't stop the others.
     * They are all read first because looking songs up takes minutes, and the token lasts an hour: [wasRead] says
     * that Spotify isn't needed any more. [onMade] gets each playlist as soon as it's in the library, so that
     * what was made is known even when the import is stopped. Signing in cancelled stops it all.
     */
    suspend fun importAll(
        selected: List<SpotifyPlaylist>,
        read: suspend (SpotifyPlaylist) -> SpotifyPlaylistContent,
        wasRead: suspend () -> Unit,
        make: suspend (PlaylistImport.Source, (String) -> Unit) -> PlaylistImport.Outcome,
        status: (String) -> Unit,
        onMade: (PlaylistImport.Outcome) -> Unit = {},
    ): Report {
        val sources = ArrayList<PlaylistImport.Source>()
        val empty = ArrayList<String>()
        val failed = ArrayList<Pair<String, String>>()
        fun line(index: Int, count: Int, name: String) = tr("Playlist %lld di %lld: %@", index + 1, count, name)
        for ((index, playlist) in selected.withIndex()) {
            status(tr("Lettura delle playlist da Spotify…") + "\n" + line(index, selected.size, playlist.name))
            try {
                val source = source(playlist.name, read(playlist))
                if (source.rows.isEmpty()) empty += playlist.name else sources += source
            } catch (e: SpotifyLoginCancelled) {
                throw e
            } catch (e: IOException) {
                failed += playlist.name to (e.message ?: tr("Importazione non riuscita"))
            }
        }
        wasRead()
        val imports = ArrayList<PlaylistImport.Outcome>()
        for ((index, source) in sources.withIndex()) {
            val line = line(index, sources.size, source.name.orEmpty())
            status(line)
            val outcome = make(source) { status(line + "\n" + it) }
            imports += outcome
            onMade(outcome)
        }
        return Report(imports, empty, failed)
    }

    /** A playlist's songs as [PlaylistImport] reads them; a song Spotify can't play here is reported, not looked up. */
    fun source(name: String, content: SpotifyPlaylistContent): PlaylistImport.Source = PlaylistImport.Source(
        name = name.ifBlank { content.name?.takeIf { it.isNotBlank() } ?: tr("Playlist importata") },
        rows = content.songs.mapIndexed { index, song ->
            song?.let { PlaylistImport.Row(it.title, it.artists, it.album, it.durationSeconds) }
                ?: PlaylistImport.Row(tr("Brano non disponibile %lld", index + 1), emptyList(), issue = PlaylistImport.Issue.UNAVAILABLE)
        },
        service = "Spotify",
    )
}
