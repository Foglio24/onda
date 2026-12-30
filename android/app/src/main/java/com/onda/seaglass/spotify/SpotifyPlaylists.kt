package com.onda.seaglass.spotify

import com.onda.seaglass.core.tr
import com.onda.seaglass.data.PlaylistImport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
     * [refresh]: one that is here already is brought up to date instead (null: it isn't); [link]: a new one follows Spotify.
     */
    suspend fun importAll(
        selected: List<SpotifyPlaylist>,
        read: suspend (SpotifyPlaylist) -> SpotifyPlaylistContent,
        wasRead: suspend () -> Unit,
        make: suspend (PlaylistImport.Source, (String) -> Unit) -> PlaylistImport.Outcome,
        status: (String) -> Unit,
        onMade: (PlaylistImport.Outcome) -> Unit = {},
        refresh: suspend (SpotifyPlaylist, SpotifyPlaylistContent, (String) -> Unit) -> PlaylistImport.Outcome? = { _, _, _ -> null },
        link: suspend (SpotifyPlaylist, SpotifyPlaylistContent, PlaylistImport.Outcome) -> Unit = { _, _, _ -> },
    ): Report {
        val sources = ArrayList<Triple<SpotifyPlaylist, SpotifyPlaylistContent, PlaylistImport.Source>>()
        val empty = ArrayList<String>()
        val failed = ArrayList<Pair<String, String>>()
        fun line(index: Int, count: Int, name: String) = tr("Playlist %lld di %lld: %@", index + 1, count, name)
        for ((index, playlist) in selected.withIndex()) {
            status(tr("Lettura delle playlist da Spotify…") + "\n" + line(index, selected.size, playlist.name))
            try {
                val content = read(playlist)
                val source = source(playlist.name, content)
                if (source.rows.isEmpty()) empty += playlist.name else sources += Triple(playlist, content, source)
            } catch (e: SpotifyLoginCancelled) {
                throw e
            } catch (e: IOException) {
                failed += playlist.name to (e.message ?: tr("Importazione non riuscita"))
            }
        }
        wasRead()
        val imports = ArrayList<PlaylistImport.Outcome>()
        for ((index, read) in sources.withIndex()) {
            val (playlist, content, source) = read
            val line = line(index, sources.size, source.name.orEmpty())
            status(line)
            val progress = { text: String -> status(line + "\n" + text) }
            val outcome = refresh(playlist, content, progress) ?: make(source, progress).also { link(playlist, content, it) }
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

    // Public playlists, with their address

    /** A public playlist as its page shows it, without an account: its first 100 songs, and how many there are when these are all. */
    suspend fun publicPage(id: String): SpotifyPlaylistContent {
        val source = PlaylistImport.parseSpotifyEmbed(PlaylistImport.fetch("https://open.spotify.com/embed/playlist/$id"))
        // Past the first 100 the count changes nothing: the web player reads them all. An empty list is left to it too.
        val total = if (source.rows.isEmpty() || source.rows.size >= SpotifySync.PAGE) null
        else runCatching { songCount(PlaylistImport.fetch("https://open.spotify.com/playlist/$id", PHONE)) }.getOrNull()
        return content(source, total)
    }

    internal fun content(source: PlaylistImport.Source, total: Int?) = SpotifyPlaylistContent(
        source.name, source.rows.map { row -> if (row.issue != null) null else SpotifySong(row.title, row.artists, row.album, row.duration) }, total,
        source.rows.filterNot { it.playable }.mapTo(HashSet()) { SpotifyLink.key(it.title, it.artists) },
    )

    /** How many songs a playlist's own page says it has. */
    internal fun songCount(html: String): Int? =
        Regex("<meta[^>]*music:song_count[^>]*>").find(html)?.value?.let { Regex("content=\"(\\d+)\"").find(it) }?.groupValues?.get(1)?.toIntOrNull()

    /** Imports it, linked to Spotify from then on; one that is here already is brought up to date instead of copied again. */
    suspend fun importPublic(id: String, progress: (String) -> Unit): PlaylistImport.Outcome {
        val uri = "spotify:playlist:$id"
        val content = publicPage(id)
        val source = source(content.name.orEmpty(), content)
        SpotifySync.refresh(uri, source.name.orEmpty(), content, byLink = true, progress)?.let { return it }
        val outcome = PlaylistImport.importSource(source.copy(mayBeTruncated = !content.isComplete && content.songs.size >= SpotifySync.PAGE), progress)
        withContext(Dispatchers.Main) { SpotifySync.link(outcome.playlist.id, uri, outcome.playlist.name, content, outcome.entries, byLink = true) }
        return outcome
    }

    /** The page says how many songs there are only to a phone's browser. */
    private const val PHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
}
