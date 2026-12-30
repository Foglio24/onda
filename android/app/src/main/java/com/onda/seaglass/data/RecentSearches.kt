package com.onda.seaglass.data

import android.content.Context
import android.content.SharedPreferences
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * The search's history, newest first, as on the iPhone ("Ricerche recenti"): the searches sent and what
 * was picked from the results (a song, an artist, an album, a playlist, with its cover), at most [LIMIT].
 * It stays on this phone (not synced); the user removes an entry or clears it all.
 *
 * Stored under `search.recentItems`. Versions before 0.8.0 kept only the searches sent, as a list of texts
 * under `search.recent`: they are read once into this history, and that key keeps being written with the
 * searches sent, so an older version installed over this one still finds them.
 */
object RecentSearches {
    enum class Kind(val key: String) { QUERY("query"), SONG("song"), ARTIST("artist"), ALBUM("album"), PLAYLIST("playlist"), PODCAST("podcast") }

    data class Entry(
        val kind: Kind,
        /** The text searched, the song's video ID or the page's browse ID. */
        val key: String,
        val title: String,
        val subtitle: String = "",
        val artworkUrl: String? = null,
        val track: Track? = null,
    ) {
        val id: String get() = "${kind.key}:$key"

        /** The page it opens (an artist, an album, a playlist, a podcast). */
        val item: MusicItem?
            get() = when (kind) {
                Kind.ARTIST -> MusicItem(MusicItem.Kind.ARTIST, key, title, subtitle, artworkUrl)
                Kind.ALBUM -> MusicItem(MusicItem.Kind.ALBUM, key, title, subtitle, artworkUrl)
                Kind.PLAYLIST -> MusicItem(MusicItem.Kind.PLAYLIST, key, title, subtitle, artworkUrl)
                Kind.PODCAST -> MusicItem(MusicItem.Kind.PODCAST, key, title, subtitle, artworkUrl)
                Kind.QUERY, Kind.SONG -> null
            }

        fun toJson(): JSONObject = JSONObject().put("kind", kind.key).put("key", key).put("title", title).put("subtitle", subtitle)
            .put("artwork", artworkUrl ?: JSONObject.NULL).put("track", track?.toJson() ?: JSONObject.NULL)

        companion object {
            /** An entry as saved; null when it can't be read (it is skipped, not a crash). */
            fun fromJson(json: JSONObject?): Entry? {
                json ?: return null
                val kind = Kind.entries.firstOrNull { it.key == json.optString("kind") } ?: return null
                val key = json.optString("key").takeIf { it.isNotBlank() } ?: return null
                val track = if (kind == Kind.SONG) Track.fromJson(json.optJSONObject("track")) ?: return null else null
                val artwork = json.optString("artwork").takeIf { it.isNotBlank() && it != "null" }
                return Entry(kind, key, json.optString("title", key), json.optString("subtitle"), artwork, track)
            }

            fun query(text: String) = Entry(Kind.QUERY, text, text)

            fun song(track: Track) = Entry(Kind.SONG, track.videoId, track.title, track.artist, track.resized(120), track)

            /** An artist, album, playlist or podcast from the results; a song card is its song. */
            fun item(item: MusicItem): Entry? = when (item.kind) {
                MusicItem.Kind.SONG -> item.track?.let(::song)
                MusicItem.Kind.ARTIST -> Entry(Kind.ARTIST, item.id, item.title, item.subtitle, item.artworkUrl)
                MusicItem.Kind.ALBUM -> Entry(Kind.ALBUM, item.id, item.title, item.subtitle, item.artworkUrl)
                MusicItem.Kind.PLAYLIST -> Entry(Kind.PLAYLIST, item.id, item.title, item.subtitle, item.artworkUrl)
                MusicItem.Kind.PODCAST -> Entry(Kind.PODCAST, item.id, item.title, item.subtitle, item.artworkUrl)
            }
        }
    }

    const val LIMIT = 20
    private const val KEY = "search.recentItems"
    private const val LEGACY_KEY = "search.recent"

    /** [entry] first, without its earlier place, at most [LIMIT]. */
    fun adding(entries: List<Entry>, entry: Entry): List<Entry> = (listOf(entry) + entries.filter { it.id != entry.id }).take(LIMIT)

    /** The saved history, or the searches an earlier version saved when there is none yet. */
    fun decode(stored: String?, legacy: String?): List<Entry> {
        if (stored != null) {
            return runCatching {
                val array = JSONArray(stored)
                (0 until array.length()).mapNotNull { Entry.fromJson(array.optJSONObject(it)) }.distinctBy { it.id }.take(LIMIT)
            }.getOrDefault(emptyList())
        }
        return runCatching {
            val array = JSONArray(legacy ?: "[]")
            (0 until array.length()).mapNotNull { array.optString(it).trim().takeIf(String::isNotEmpty) }
                .distinctBy { it.lowercase() }.map(Entry::query).take(LIMIT)
        }.getOrDefault(emptyList())
    }

    fun encode(entries: List<Entry>): String = JSONArray().apply { entries.forEach { put(it.toJson()) } }.toString()

    /** What versions before 0.8.0 read: the searches sent, as texts. */
    fun encodeLegacy(entries: List<Entry>): String = JSONArray(entries.filter { it.kind == Kind.QUERY }.map { it.title }).toString()

    private var prefs: SharedPreferences? = null
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries

    fun init(context: Context) {
        val prefs = context.getSharedPreferences("seaglass", Context.MODE_PRIVATE)
        this.prefs = prefs
        _entries.value = decode(prefs.getString(KEY, null), prefs.getString(LEGACY_KEY, null))
    }

    fun remember(query: String) {
        val text = query.trim()
        // A link says nothing in a list of searches: the song picked from its results is remembered.
        if (text.isNotEmpty() && SongLink.parse(text) == null) remember(Entry.query(text))
    }

    fun remember(track: Track) = remember(Entry.song(track))

    fun remember(item: MusicItem) {
        Entry.item(item)?.let(::remember)
    }

    fun remember(entry: Entry) = change(adding(_entries.value, entry))

    fun remove(entry: Entry) = change(_entries.value.filter { it.id != entry.id })

    fun clear() = change(emptyList())

    private fun change(entries: List<Entry>) {
        _entries.value = entries
        prefs?.edit()?.putString(KEY, encode(entries))?.putString(LEGACY_KEY, encodeLegacy(entries))?.apply()
    }
}
