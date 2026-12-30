package com.onda.seaglass.spotify

import com.onda.seaglass.core.J
import com.onda.seaglass.core.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

// The same file on Android and Windows: only how a request reaches Spotify differs (see [SpotifyTransport]).

data class SpotifyPlaylist(val uri: String, val name: String, val owner: String?, val imageUrl: String?)

/** A song as Spotify describes it: only what's needed to find it on YouTube Music. */
data class SpotifySong(val title: String, val artists: List<String>, val album: String?, val durationSeconds: Double?)

/** A playlist's songs; null entries are rows Spotify can't play here (removed, local files, episodes). */
data class SpotifyPlaylistContent(
    val name: String?, val songs: List<SpotifySong?>,
    /** How many rows Spotify says there are (null: it didn't say). The sync only trusts a reading that has them all. */
    val total: Int? = null,
    /** Keys ([SpotifyLink.key]) of the songs Spotify lists but can't play. */
    val unplayable: Set<String> = emptySet(),
) {
    val isComplete: Boolean get() = total == songs.size
}

/** Spotify refused or garbled an answer: [detail] says which query, and how (shown, so a screenshot says where it failed). */
class SpotifyException(detail: String) : IOException(tr("Spotify non ha risposto correttamente (%@). Riprova più tardi.", detail))

/** The web player's token stopped working (it lasts about an hour): the player is opened again. */
class SpotifySessionExpired : IOException(tr("Spotify non ha risposto correttamente. Riprova più tardi."))

class SpotifyLoginCancelled : IOException(tr("Accesso a Spotify annullato."))

/**
 * One GraphQL query of Spotify's web player ("pathfinder"), as seen in the player's own traffic.
 * The hash identifies the query on Spotify's side and changes when the web player is updated,
 * which is why it is read from the live page every time instead of being written here.
 */
data class PathfinderOperation(val name: String, val hash: String, val url: String, val variables: JSONObject) {
    companion object {
        /** What the web player sent: its URL and a body (a POST) or the query in the URL (a GET). Null for anything else. */
        fun parse(url: String, body: String?): PathfinderOperation? = runCatching {
            val parsed = spotifyUrl(url) ?: return null
            val name: String
            val variables: JSONObject?
            val extensions: JSONObject?
            if (body != null) {
                val json = JSONObject(body)
                name = json.optString("operationName")
                variables = json.optJSONObject("variables")
                extensions = json.optJSONObject("extensions")
            } else {
                name = parsed.queryParameter("operationName").orEmpty()
                variables = parsed.queryParameter("variables")?.let(::JSONObject)
                extensions = parsed.queryParameter("extensions")?.let(::JSONObject)
            }
            val hash = extensions?.optJSONObject("persistedQuery")?.optString("sha256Hash").orEmpty()
            if (name.isEmpty() || hash.isEmpty()) null
            else PathfinderOperation(name, hash, url.substringBefore('?'), variables ?: JSONObject())
        }.getOrNull()

        /** A query is sent again with the player's token: only ever to Spotify. */
        private fun spotifyUrl(url: String): HttpUrl? =
            url.toHttpUrlOrNull()?.takeIf { it.isHttps && (it.host == "spotify.com" || it.host.endsWith(".spotify.com")) }
    }
}

/** What the web player sent since its page opened: the headers worth sending again (its token) and its queries. */
class PlayerTraffic {
    private val kept = LinkedHashMap<String, String>()
    private val operations = LinkedHashMap<String, PathfinderOperation>()

    val headers: Map<String, String> @Synchronized get() = HashMap(kept)

    /** The query behind the library's list, once the token is known too. */
    val library: PathfinderOperation?
        @Synchronized get() = operations.values.firstOrNull { isLibrary(it.name) }?.takeIf { "authorization" in kept }

    /** The query behind a playlist's songs, sent when a playlist opens. */
    val playlist: PathfinderOperation?
        @Synchronized get() = operations.values.filter { isPlaylist(it.name) }.minByOrNull { it.name.length }?.takeIf { "authorization" in kept }

    /**
     * The player opened as for someone who isn't signed in: it shows its Home and never asks for the library. A signed-in
     * one asks who they are, among its first queries (not always the very first).
     */
    val isForNobody: Boolean
        @Synchronized get() = operations.isNotEmpty() && operations.keys.none { it in WHO || isLibrary(it) }

    /** What the player was doing, for an error's text: whether it was signed in and its first queries, never its token. */
    val summary: String
        @Synchronized get() = when {
            operations.isEmpty() -> "nothing asked"
            else -> (if (isForNobody) "signed out: " else "signed in: ") + operations.keys.take(5).joinToString { it.take(22) }
        }

    @Synchronized
    fun note(url: String, headers: Map<String, String>, body: String?) {
        if (headers.keys.any { it.equals("authorization", ignoreCase = true) }) {
            for ((name, value) in headers) if (isWorthKeeping(name)) kept[name.lowercase()] = value
        }
        PathfinderOperation.parse(url, body)?.let { operations.putIfAbsent(it.name, it) }
    }

    private fun isLibrary(name: String) = Regex("^libraryV\\d+$").matches(name)

    /** "fetchPlaylist" and variants of it ("fetchPlaylistContents"), but not its metadata alone. */
    private fun isPlaylist(name: String) = name.startsWith("fetchPlaylist") && !name.contains("Metadata")

    /** Not the ones the connection itself sets. */
    private fun isWorthKeeping(name: String): Boolean {
        val lower = name.lowercase()
        return !lower.startsWith(":") && lower !in setOf("host", "content-length", "accept-encoding", "cookie", "connection", "content-type")
    }

    private companion object {
        val WHO = setOf("profileAttributes", "accountAttributes")
    }
}

/**
 * Has the library's page opened ([open]) and waits for the player to ask for it: null when it hasn't after [patience] ms.
 *
 * A page that doesn't come at all ([arrived]: its first answer is here) within [silent] ms is asked for again, three
 * times in all: on a poor connection a request can be lost, and nothing would ever say so.
 *
 * Right after a sign-in the player can open as for nobody, and then never asks: once that has lasted for [sure] ms, the
 * page is opened a second time. One that has asked nothing yet is still loading (a computer's page, on a phone): opened
 * again it would only start over.
 */
suspend fun awaitLibrary(
    traffic: () -> PlayerTraffic, patience: Long = 60_000, sure: Long = 5_000, every: Long = 250,
    silent: Long = 20_000, arrived: () -> Boolean = { true }, open: suspend () -> Unit,
): PathfinderOperation? {
    suspend fun reached(): Boolean {
        repeat(3) {
            open()
            val came = withTimeoutOrNull(silent) {
                while (!arrived()) {
                    traffic()
                    delay(every)
                }
                true
            }
            if (came == true) return true
        }
        return false
    }
    for (again in listOf(false, true)) {
        if (!reached()) return null
        var nobody = 0L
        val asked = withTimeoutOrNull(patience) {
            var asked = traffic().library
            while (asked == null && (again || nobody < sure)) {
                nobody = if (traffic().isForNobody) nobody + every else 0
                delay(every)
                asked = traffic().library
            }
            asked
        }
        if (asked != null || nobody < sure) return asked
    }
    return null
}

data class SpotifyRequest(val method: String, val url: String, val headers: Map<String, String>, val body: String?)
data class SpotifyResponse(val status: Int, val retryAfter: Double?, val body: String)

/** How a request reaches Spotify: from inside the signed-in page on Android, directly on Windows, canned answers in the checks. */
fun interface SpotifyTransport {
    suspend fun send(request: SpotifyRequest): SpotifyResponse
}

/**
 * Reads the signed-in user's playlists with the same queries and headers the web player sends.
 * The public Web API (api.spotify.com/v1) refuses the web player's token with 429, so this
 * talks to the player's own endpoint instead. It only ever reads.
 */
class SpotifyWeb(
    private val transport: SpotifyTransport,
    private val headers: Map<String, String>,
    private val library: PathfinderOperation?,
    private val playlist: PathfinderOperation?,
) {
    suspend fun playlists(): List<SpotifyPlaylist> {
        val operation = library ?: throw SpotifyException("libraryV3: not sent by the player")
        // Playlists inside folders only show up in a flattened list.
        val whole = JSONObject(operation.variables.toString()).put("limit", PAGE).apply { if (has("flatten")) put("flatten", true) }
        return try {
            playlists(operation, whole)
        } catch (refused: SpotifyException) {
            // Spotify refused the longer list: as the page itself asks for it, then.
            playlists(operation, JSONObject(operation.variables.toString()))
        }
    }

    private suspend fun playlists(operation: PathfinderOperation, wanted: JSONObject): List<SpotifyPlaylist> {
        val limit = wanted.optInt("limit").takeIf { it > 0 } ?: PAGE
        val found = LinkedHashMap<String, SpotifyPlaylist>()
        var offset = 0
        while (true) {
            val variables = JSONObject(wanted.toString()).put("offset", offset).put("limit", limit)
            val json = query(operation, variables)
            SpotifyParse.libraryPlaylists(json).forEach { found.putIfAbsent(it.uri, it) }
            val total = SpotifyParse.libraryTotal(json)
            offset += limit
            if (SpotifyParse.libraryItemCount(json) == 0 || total == null || offset >= total || offset >= MAX_ITEMS) break
        }
        return found.values.toList()
    }

    suspend fun content(uri: String): SpotifyPlaylistContent {
        val operation = playlist ?: throw SpotifyException("fetchPlaylist: not sent by the player")
        val songs = mutableListOf<SpotifySong?>()
        var name: String? = null
        var total: Int? = null
        var offset = 0
        while (true) {
            val variables = JSONObject(operation.variables.toString()).put("uri", uri).put("offset", offset).put("limit", PAGE)
            val page = SpotifyParse.playlistPage(query(operation, variables))
            name = name ?: page.name
            total = total ?: page.reported
            songs += page.songs
            offset += PAGE
            if (page.songs.isEmpty() || offset >= page.total || offset >= MAX_ITEMS) break
        }
        return SpotifyPlaylistContent(name, songs, total)
    }

    private suspend fun query(operation: PathfinderOperation, variables: JSONObject): JSONObject {
        val extensions = JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", operation.hash))
        val request = if (operation.url.contains("/v1/")) {
            // The older endpoint takes the query in the URL.
            val url = operation.url.toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("operationName", operation.name)
                ?.addQueryParameter("variables", variables.toString())
                ?.addQueryParameter("extensions", extensions.toString())
                ?.build() ?: throw SpotifyException("${operation.name}: address")
            SpotifyRequest("GET", url.toString(), headers, null)
        } else {
            val body = JSONObject().put("variables", variables).put("operationName", operation.name).put("extensions", extensions)
            SpotifyRequest("POST", operation.url, headers + ("content-type" to "application/json;charset=UTF-8"), body.toString())
        }
        repeat(4) { attempt ->
            val response = transport.send(request)
            when {
                response.status == 401 -> throw SpotifySessionExpired()
                response.status == 429 && attempt < 3 -> delay(((response.retryAfter ?: 2.0).coerceIn(1.0, 15.0) * 1000).toLong())
                response.status !in 200..299 -> throw SpotifyException("${operation.name}: HTTP ${response.status}")
                else -> {
                    val json = runCatching { JSONObject(response.body) }.getOrNull() ?: throw SpotifyException("${operation.name}: unreadable answer")
                    val errors = json.optJSONArray("errors")
                    if (errors != null && errors.length() > 0 && json.optJSONObject("data") == null) {
                        throw SpotifyException("${operation.name}: ${errors.optJSONObject(0)?.optString("message").orEmpty().ifEmpty { "error" }.take(80)}")
                    }
                    return json
                }
            }
        }
        throw SpotifyException("${operation.name}: HTTP 429")
    }

    private companion object {
        const val PAGE = 100
        /** Spotify playlists stop at 10,000 songs; a guard against a loop if a total is wrong. */
        const val MAX_ITEMS = 10_000
    }
}

/**
 * Reading the web player's answers. The shapes follow what the web player received when this was
 * written; they are read loosely (by `__typename` and `uri` wherever they sit) so a moved field
 * doesn't break the import.
 */
object SpotifyParse {
    /** [reported]: the count Spotify gave, when it did. */
    data class Page(val name: String?, val total: Int, val songs: List<SpotifySong?>, val reported: Int? = null)

    fun libraryPlaylists(json: JSONObject): List<SpotifyPlaylist> {
        val found = LinkedHashMap<String, SpotifyPlaylist>()
        walk(J.value(json, "data")) { node ->
            val uri = J.string(node, "uri").orEmpty()
            val name = J.string(node, "name").orEmpty()
            if (uri.startsWith("spotify:playlist:") && name.isNotBlank() && uri !in found) {
                found[uri] = SpotifyPlaylist(
                    uri = uri,
                    name = name,
                    owner = J.string(node, "ownerV2", "data", "name"),
                    imageUrl = J.string(node, "images", "items", 0, "sources", 0, "url")?.takeIf { it.startsWith("https://") },
                )
            }
        }
        return found.values.toList()
    }

    fun libraryTotal(json: JSONObject): Int? =
        (J.value(json, "data", "me", "libraryV3", "totalCount") as? Number)?.toInt()

    fun libraryItemCount(json: JSONObject): Int = J.array(json, "data", "me", "libraryV3", "items").size

    fun playlistPage(json: JSONObject): Page {
        // A playlist deleted or made private since answers without one.
        val playlist = J.obj(json, "data", "playlistV2") ?: throw SpotifyException("fetchPlaylist: no playlist in the answer")
        val content = J.obj(playlist, "content")
        // Private, deleted or not given ("NotFound", "GenericError"): not a playlist without songs.
        val type = J.string(playlist, "__typename").orEmpty()
        if (content == null && type.isNotEmpty() && type != "Playlist") throw SpotifyException("playlistV2: $type")
        val items = J.objects(content, "items")
        val songs = items.map { item -> song(J.obj(item, "itemV2", "data") ?: J.obj(item, "item", "data")) }
        val reported = (content?.opt("totalCount") as? Number)?.toInt()
        return Page(J.string(playlist, "name"), reported ?: songs.size, songs, reported)
    }

    fun song(data: JSONObject?): SpotifySong? {
        if (data == null) return null
        val type = J.string(data, "__typename").orEmpty()
        if (type.isNotEmpty() && type != "Track") return null
        val title = J.string(data, "name").orEmpty().trim()
        if (title.isEmpty()) return null
        val artists = J.objects(data, "artists", "items").mapNotNull { J.string(it, "profile", "name")?.takeIf(String::isNotBlank) }
        val milliseconds = ((J.value(data, "trackDuration", "totalMilliseconds") ?: J.value(data, "duration", "totalMilliseconds")) as? Number)?.toDouble()
        return SpotifySong(title, artists, J.string(data, "albumOfTrack", "name"), milliseconds?.let { it / 1000 })
    }

    private fun walk(node: Any?, visit: (JSONObject) -> Unit) {
        when (node) {
            is JSONObject -> {
                visit(node)
                for (key in node.keys()) walk(node.opt(key), visit)
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), visit)
        }
    }
}
