package com.onda.seaglass.data

import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import org.json.JSONArray
import org.json.JSONObject

/**
 * Playlists written to a file, as on the iPhone, to keep or to take elsewhere: one as a CSV (the columns other
 * services and spreadsheets read), the whole library as JSON in the shape of Spotify's own data export. Seaglass
 * reads both back ([PlaylistImportFile]), and finds the very same recordings again by their YouTube ID, without
 * searching. The same file on Android and Windows.
 */
object PlaylistExport {
    val columns = listOf("Track Name", "Artist Name(s)", "Album Name", "Track Duration (ms)", "YouTube ID", "Cover")

    fun csv(tracks: List<Track>): ByteArray {
        val rows = tracks.map { track ->
            // "; " between artists: a comma can be part of a name.
            listOf(track.title, artists(track).joinToString("; "), track.album.orEmpty(), milliseconds(track)?.toString().orEmpty(),
                youTubeId(track.videoId).orEmpty(), picture(track.artworkUrl).orEmpty())
        }
        val text = (listOf(columns) + rows).joinToString("") { row -> row.joinToString(",", transform = ::quoted) + "\r\n" }
        // The mark tells spreadsheets that accents and other alphabets are UTF-8.
        return ("\uFEFF" + text).toByteArray()
    }

    /** Every playlist, the favourites first. */
    fun library(liked: List<Track>, likedName: String, playlists: List<Playlist>): ByteArray {
        val lists = (if (liked.isEmpty()) emptyList() else listOf(likedName to liked)) + playlists.map { it.name to it.tracks }
        val root = JSONObject().put("app", "Seaglass").put("playlists", JSONArray().apply {
            for ((name, tracks) in lists) {
                put(JSONObject().put("name", name).put("items", JSONArray().apply { tracks.forEach { put(JSONObject().put("track", item(it))) } }))
            }
        })
        return root.toString(2).toByteArray()
    }

    private fun item(track: Track) = JSONObject().put("trackName", track.title).put("artistName", track.primaryArtist)
        .put("albumName", track.album.orEmpty()).put("artists", JSONArray().apply { artists(track).forEach { put(it) } }).apply {
            milliseconds(track)?.let { put("durationMs", it) }
            youTubeId(track.videoId)?.let { put("youTubeId", it) }
            picture(track.artworkUrl)?.let { put("cover", it) }
        }

    private fun artists(track: Track) = track.artists.map { it.trim() }.filter { it.isNotEmpty() }

    private fun milliseconds(track: Track): Long? = track.duration?.let { Math.round(it * 1000) }

    private fun quoted(field: String): String =
        if (field.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) field else "\"" + field.replace("\"", "\"\"") + "\""

    /** A name every system takes for a file. */
    fun fileName(name: String): String =
        name.map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '-' else it }.joinToString("").trim('.', ' ').take(80).ifBlank { "Playlist" }

    // MARK: What a file can bring back

    /** Null for anything that isn't a YouTube video's: a song of the device has no meaning elsewhere. */
    fun youTubeId(text: String?): String? = text?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }

    /** Only YouTube's own pictures: a file made by someone else can't have Seaglass ask any other server for one. */
    fun picture(text: String?): String? = text?.takeIf {
        val uri = runCatching { java.net.URI(it) }.getOrNull()
        val host = uri?.host?.lowercase()
        uri?.scheme == "https" && host != null && listOf("googleusercontent.com", "ggpht.com", "ytimg.com").any { known -> host == known || host.endsWith(".$known") }
    }
}
