package com.onda.seaglass.account

import android.content.Context
import com.onda.seaglass.data.Library
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * The playlists of the YouTube account linked on the account page, copied into the library, as on the
 * iPhone (YouTubeImport.swift). The account service reads them with YouTube's official Data API, read-only:
 * nothing is ever written to YouTube.
 *
 * Each import is remembered on this phone in youtube-links.json (the YouTube playlist, the Seaglass playlist
 * it went into and the songs it had). Imported again, a playlist gets only the songs added on YouTube since,
 * at the end: what was removed, moved or renamed in Seaglass stays as it is, and nothing is ever removed.
 * The record isn't synced: on another device the same playlist imported again is a new playlist.
 */
object YouTubeImport {
    /** The account's liked videos, as YouTube names that list. */
    const val LIKED = "LL"

    /** The service gives 200 songs a call: up to 5,000 from one playlist. */
    private const val MAX_CALLS = 25

    private val playlistId = Regex("^[A-Za-z0-9_-]{2,64}$")
    private val videoId = Regex("^[A-Za-z0-9_-]{11}$")

    data class Item(val id: String, val title: String, val count: Int?, val thumbnail: String?)
    data class Listing(val channel: String?, val playlists: List<Item>)

    /** Why the playlists can't be read, each with its own message and button in the dialog. */
    enum class Problem { NOT_SIGNED_IN, NOT_LINKED, RECONNECT, QUOTA, UNAVAILABLE }

    class Failure(val problem: Problem) : Exception(problem.name)

    /** A link from an earlier import: [playlist] in the library, [seen] the YouTube songs it had. */
    data class Link(val playlist: String, val seen: Set<String>)

    private var file: File? = null

    fun init(context: Context) {
        file = File(context.filesDir, "youtube-links.json")
    }

    // MARK: Reading the account

    fun problem(status: Int, code: String?): Problem = when {
        status == 401 -> Problem.NOT_SIGNED_IN
        code == "youtube_not_linked" -> Problem.NOT_LINKED
        code == "youtube_reconnect" -> Problem.RECONNECT
        code == "youtube_quota" -> Problem.QUOTA
        else -> Problem.UNAVAILABLE
    }

    /** The account's playlists (its liked videos aren't in them: the dialog lists those first, as [LIKED]). */
    suspend fun playlists(): Listing = parseListing(request("v1/youtube/playlists"))

    /** Every song of the playlist, 200 a call, up to 5,000. */
    suspend fun tracks(id: String): List<Track> {
        val songs = ArrayList<Track>()
        var page: String? = null
        for (call in 0 until MAX_CALLS) {
            val query = page?.let { "?page=" + URLEncoder.encode(it, "UTF-8") }.orEmpty()
            val (tracks, next) = parseTracks(request("v1/youtube/playlists/$id$query"))
            songs += tracks
            page = next ?: break
        }
        return songs
    }

    /**
     * A request to the account service. Its own limit (60 a minute for each account) is waited out, twice
     * at most; everything else that goes wrong is a [Failure].
     */
    private suspend fun request(path: String): JSONObject {
        var attempt = 0
        while (true) {
            try {
                return Account.get(path)
            } catch (e: Account.ServiceException) {
                if (e.code == "youtube_rate_limited" && attempt < 2) {
                    attempt += 1
                    delay(20_000)
                    continue
                }
                throw Failure(problem(e.status, e.code))
            } catch (e: org.json.JSONException) {
                throw Failure(Problem.UNAVAILABLE)
            } catch (e: java.io.IOException) {
                throw Failure(Problem.UNAVAILABLE)
            }
        }
    }

    /** The service's list, read defensively: an entry without an id or a title is skipped. */
    fun parseListing(json: JSONObject): Listing {
        val items = json.optJSONArray("playlists") ?: JSONArray()
        val playlists = ArrayList<Item>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = string(item, "id")?.takeIf { playlistId.matches(it) && it != LIKED } ?: continue
            val title = string(item, "title") ?: continue
            if (playlists.any { it.id == id }) continue
            val count = if (item.opt("count") is Number) item.optInt("count").takeIf { it >= 0 } else null
            playlists += Item(id, title, count, string(item, "thumbnail")?.takeIf { it.startsWith("https://") })
        }
        return Listing(string(json, "channel"), playlists)
    }

    /** One call's songs and the page to ask for next (null: there are no more). */
    fun parseTracks(json: JSONObject): Pair<List<Track>, String?> {
        val items = json.optJSONArray("tracks") ?: JSONArray()
        val tracks = ArrayList<Track>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = string(item, "videoId")?.takeIf { videoId.matches(it) } ?: continue
            val title = string(item, "title") ?: continue
            tracks += Track(
                videoId = id,
                title = title,
                artists = listOfNotNull(string(item, "artist")),
                artworkUrl = string(item, "thumbnail")?.takeIf { it.startsWith("https://") },
            )
        }
        return tracks to string(json, "next")
    }

    /** A non-empty string, trimmed; null for a missing value, JSON null or another type. */
    private fun string(json: JSONObject, name: String): String? =
        (json.opt(name) as? String)?.trim()?.takeIf { it.isNotEmpty() }

    // MARK: Importing

    /**
     * What an import adds to a playlist that has [existing]: the songs of [incoming] that weren't [seen] at
     * the last import and aren't in it already, once each, in YouTube's order.
     */
    fun additions(existing: List<Track>, incoming: List<Track>, seen: Set<String>): List<Track> {
        val have = existing.mapTo(HashSet()) { it.videoId }
        return incoming.filter { it.videoId !in seen && have.add(it.videoId) }
    }

    /**
     * Copies [item] into the library, as [title]: a new playlist the first time, the songs added on YouTube
     * since when it was imported before and its playlist is still in the library.
     */
    suspend fun import(item: Item, title: String): Playlist {
        val songs = tracks(item.id)
        val link = withContext(Dispatchers.IO) { links()[item.id] }
        // The library is changed on the main thread, as everywhere else.
        val (playlist, seen) = withContext(Dispatchers.Main) {
            val existing = link?.let { Library.playlist(it.playlist) }
            if (existing != null) {
                val added = additions(existing.tracks, songs, link.seen)
                if (added.isNotEmpty()) Library.appendTracks(added, existing.id)
                (Library.playlist(existing.id) ?: existing) to link.seen
            } else {
                Library.createPlaylist(title, songs.distinctBy { it.videoId }) to emptySet()
            }
        }
        withContext(Dispatchers.IO) { remember(item.id, Link(playlist.id, seen + songs.map { it.videoId })) }
        return playlist
    }

    /** The YouTube playlists imported before whose playlist is still in the library. */
    suspend fun imported(): Set<String> {
        val links = withContext(Dispatchers.IO) { links() }
        return withContext(Dispatchers.Main) { links.filterValues { Library.playlist(it.playlist) != null }.keys }
    }

    // MARK: The record of imports

    @Synchronized fun links(): Map<String, Link> {
        val text = runCatching { file?.readText() }.getOrNull() ?: return emptyMap()
        return parseLinks(text)
    }

    fun parseLinks(text: String): Map<String, Link> {
        val json = runCatching { JSONObject(text) }.getOrNull()?.optJSONObject("links") ?: return emptyMap()
        val links = HashMap<String, Link>()
        for (key in json.keys()) {
            val entry = json.optJSONObject(key) ?: continue
            val playlist = string(entry, "playlist") ?: continue
            val seen = entry.optJSONArray("seen") ?: JSONArray()
            links[key] = Link(playlist, (0 until seen.length()).mapNotNullTo(HashSet()) { seen.opt(it) as? String })
        }
        return links
    }

    fun linksJson(links: Map<String, Link>): String {
        val json = JSONObject()
        for ((key, link) in links) {
            json.put(key, JSONObject().put("playlist", link.playlist).put("seen", JSONArray(link.seen.sorted())))
        }
        return JSONObject().put("links", json).toString()
    }

    @Synchronized private fun remember(id: String, link: Link) {
        val target = file ?: return
        val links = links() + (id to link)
        runCatching {
            val temporary = File(target.parentFile, target.name + ".tmp")
            temporary.writeText(linksJson(links))
            java.nio.file.Files.move(temporary.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
