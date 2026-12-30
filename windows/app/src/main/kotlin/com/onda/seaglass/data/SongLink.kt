package com.onda.seaglass.data

import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Track
import org.json.JSONObject

/**
 * A link to one song of Spotify, Apple Music or YouTube, pasted in Search, as on the iPhone. Spotify and Apple
 * Music only say which song it is (title, artists, length): it is then looked for on YouTube Music as an import
 * does. The same file on Android and Windows.
 */
sealed interface SongLink {
    data class Spotify(val id: String) : SongLink
    /** [country] is the store the link comes from: a song can be missing in the others. */
    data class AppleMusic(val id: String, val country: String) : SongLink
    data class YouTube(val id: String) : SongLink
    /** Spotify's short links (spotify.link, spoti.fi) say what they are only once followed. */
    data class Short(val url: String) : SongLink

    /** What the link says: the song to look for, or the very song when it is YouTube's own. */
    data class Song(val row: PlaylistImport.Row, val track: Track? = null) {
        /** What to search for, as an import does first. */
        val words: String get() = "${row.primaryArtist} ${PlaylistImport.Matching.baseTitle(row.title)}".trim()

        fun among(results: List<Track>): Track? = track ?: PlaylistImport.Matching.best(results, row)
    }

    companion object {
        /** Null for anything else, the links of a playlist or an album included. Shared links often come with words around them. */
        fun parse(text: String): SongLink? {
            val trimmed = text.trim()
            if (trimmed.startsWith("spotify:track:")) return trimmed.removePrefix("spotify:track:").takeIf(::isSpotifyId)?.let(::Spotify)
            val link = Regex("""https?://\S+""", RegexOption.IGNORE_CASE).find(trimmed)?.value ?: return null
            val uri = runCatching { java.net.URI(link) }.getOrNull() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val path = uri.path.orEmpty().split("/").filter { it.isNotEmpty() }
            fun value(name: String): String? = uri.rawQuery.orEmpty().split("&").firstOrNull { it.startsWith("$name=") }?.substringAfter("=")

            return when {
                host.belongsTo("spotify.com") -> path.getOrNull(path.indexOf("track").takeIf { it >= 0 }?.plus(1) ?: -1)?.takeIf(::isSpotifyId)?.let(::Spotify)
                host.belongsTo("spotify.link") || host.belongsTo("spoti.fi") -> Short(link)
                host.belongsTo("music.apple.com") || host.belongsTo("itunes.apple.com") -> {
                    // An album's link with "i" is one of its songs; the newer ones are /it/song/name/123.
                    val id = value("i") ?: path.lastOrNull()?.takeIf { "song" in path }
                    val country = path.firstOrNull()?.takeIf { it.matches(Regex("[A-Za-z]{2}")) }?.lowercase() ?: "us"
                    id?.takeIf { it.matches(Regex("[0-9]+")) }?.let { AppleMusic(it, country) }
                }
                host.belongsTo("youtu.be") -> youTube(path.firstOrNull())
                host.belongsTo("youtube.com") -> when (path.firstOrNull()) {
                    "watch" -> youTube(value("v"))
                    "shorts", "live", "embed" -> youTube(path.getOrNull(1))
                    else -> null
                }
                else -> null
            }
        }

        private fun String.belongsTo(domain: String) = this == domain || endsWith(".$domain")
        private fun isSpotifyId(id: String) = id.matches(Regex("[A-Za-z0-9]+"))
        private fun youTube(id: String?): SongLink? = id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }?.let(::YouTube)

        // MARK: What the services say

        /** The song in the page Spotify makes to show it inside other sites. */
        fun spotifySong(html: String): PlaylistImport.Row? {
            val entity = (PlaylistImport.scriptJson(html, "id=\"__NEXT_DATA__\"") as? JSONObject)?.optJSONObject("props")
                ?.optJSONObject("pageProps")?.optJSONObject("state")?.optJSONObject("data")?.optJSONObject("entity") ?: return null
            if (entity.optString("type") != "track") return null
            val people = entity.optJSONArray("artists")
            val artists = (0 until (people?.length() ?: 0)).mapNotNull { people?.optJSONObject(it)?.optString("name") }
            return song(entity.optString("title").ifBlank { entity.optString("name") }, artists, null, entity.optDouble("duration", Double.NaN))
        }

        /** The song in the answer of Apple's public search service. */
        fun appleSong(answer: String): PlaylistImport.Row? {
            val results = runCatching { JSONObject(answer) }.getOrNull()?.optJSONArray("results") ?: return null
            val found = (0 until results.length()).firstNotNullOfOrNull { index -> results.optJSONObject(index)?.takeIf { it.optString("kind") == "song" } }
                ?: return null
            return song(found.optString("trackName"), listOf(found.optString("artistName")), found.optString("collectionName"),
                found.optDouble("trackTimeMillis", Double.NaN))
        }

        private fun song(title: String, artists: List<String>, album: String?, milliseconds: Double): PlaylistImport.Row? {
            if (title.isBlank()) return null
            return PlaylistImport.Row(title.trim(), artists.map { it.trim() }.filter { it.isNotEmpty() }, album?.takeIf { it.isNotBlank() },
                if (milliseconds.isNaN() || milliseconds <= 0) null else milliseconds / 1000)
        }

        private fun unreadable() = PlaylistImport.ImportException(tr("Non riesco a leggere il brano di questo link."))

        /** The song [link] points at. */
        suspend fun song(link: SongLink): Song = when (link) {
            is Spotify -> spotifySong(page("https://open.spotify.com/embed/track/${link.id}"))?.let { Song(it) } ?: throw unreadable()
            is AppleMusic -> appleSong(page("https://itunes.apple.com/lookup?id=${link.id}&country=${link.country}"))?.let { Song(it) } ?: throw unreadable()
            // The radio of a song starts with the song itself.
            is YouTube -> InnerTube.radio(link.id).firstOrNull { it.videoId == link.id }
                ?.let { Song(PlaylistImport.Row(it.title, it.artists, it.album, it.duration), it) } ?: throw unreadable()
            // Followed once: a short link that leads to another one, or to a playlist, isn't a song's.
            is Short -> song(parse(PlaylistImport.followed(link.url))?.takeIf { it !is Short } ?: throw unreadable())
        }

        /** A page that answers with an error is a song that can't be read, not a playlist. */
        private suspend fun page(url: String): String = try {
            PlaylistImport.fetch(url)
        } catch (e: PlaylistImport.ImportException) {
            throw unreadable()
        }

        /** The song of the link before the other results, when it can be found. */
        fun first(song: Track?, results: List<Track>): List<Track> =
            if (song == null) results else listOf(song) + results.filter { it.videoId != song.videoId }

        /**
         * The songs for [linked], from the [results] of a search for its words. One that isn't among them is asked
         * as an import does; without it the results stay as they are.
         */
        suspend fun results(linked: Song, results: List<Track>, find: suspend (PlaylistImport.Row) -> Track? = { PlaylistImport.bestMatch(it) }): List<Track> {
            val song = linked.among(results) ?: try {
                find(linked.row)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
            return first(song, results)
        }
    }
}
