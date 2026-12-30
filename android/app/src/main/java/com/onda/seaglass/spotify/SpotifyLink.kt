package com.onda.seaglass.spotify

import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.model.Track
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

// The same file on Android and Windows, and the same rules and format as the iPhone's (SpotifyLink.swift,
// SpotifyLinkSync.swift): the account carries the links from one to the other.

/**
 * A playlist kept in step with one on Spotify (see [SpotifySync]).
 *
 * The sync goes one way, from Spotify to Seaglass, and compares three things: what Spotify had at the last sync
 * ([rows]), what it has now, and the playlist here as it is. Songs added on Spotify since are looked up on YouTube Music
 * and added; songs removed there since are taken out, but only the ones the sync itself put here. What was done in
 * Seaglass stays: a song added here is never removed, one removed here isn't added again, an order changed here is kept.
 */
data class SpotifyLink(
    /** The Spotify playlist ("spotify:playlist:…") and its name when it was linked. */
    val uri: String,
    val name: String,
    /** Spotify's songs at the last sync, in its order, each with the YouTube Music song it became (null: none was found). */
    val rows: List<Row> = emptyList(),
    /** Seconds since 1970. */
    val lastSync: Long? = null,
    /** Why the last attempt didn't sync, shown on the playlist; null after a sync. */
    val lastError: String? = null,
    /** Imported with its address: a public playlist, read without the account. */
    val byLink: Boolean = false,
    /** YouTube Music refused some of the last sync's searches: to do again as soon as it answers. */
    val waits: Boolean = false,
) {
    /** [key]: the song's title and artists (see [key]), compared between syncs. */
    data class Row(val key: String, val videoId: String?)

    /** What the account keeps: not how the last try on this device went. */
    val shared: SpotifyLink get() = copy(lastError = null, waits = false)

    fun toJson(): JSONObject = shared().put("lastError", lastError).put("waits", waits.takeIf { it })

    private fun shared(rows: List<Row> = this.rows, name: String = this.name) = JSONObject().put("uri", uri).put("name", name)
        .put("byLink", byLink.takeIf { it }).put("lastSync", lastSync?.takeIf { it > 0 })
        .put("rows", JSONArray().apply { rows.forEach { put(JSONArray().put(it.key).put(it.videoId ?: JSONObject.NULL)) } })

    /** As the account's service takes it. A song it would refuse is left out: the next sync finds it on Spotify, and here already. */
    fun forAccount(): JSONObject = shared(
        rows.filter { it.key.length <= 1000 && (it.videoId == null || VIDEO.matches(it.videoId)) }.take(10_000),
        if (name.length <= 500) name else name.take(40),
    )

    /** A song of the import found by a later search: the sync takes it out when it goes from Spotify, as the others. */
    fun found(title: String, artists: List<String>, videoId: String): SpotifyLink {
        val key = key(title, artists)
        val at = rows.indexOfFirst { it.key == key && it.videoId == null }
        return copy(rows = if (at < 0) rows + Row(key, videoId) else rows.toMutableList().also { it[at] = Row(key, videoId) })
    }

    companion object {
        private val VIDEO = Regex("[A-Za-z0-9_-]{11}")
        private val ADDRESS = Regex("spotify:(playlist:[A-Za-z0-9]{1,64}|collection:tracks)")

        /** What the account's service takes at most, with some room. */
        const val ACCOUNT_BYTES = 1_800_000

        fun fromJson(json: JSONObject?): SpotifyLink? {
            val uri = json?.optString("uri")?.takeIf { it.isNotEmpty() } ?: return null
            val rows = json.optJSONArray("rows") ?: JSONArray()
            return SpotifyLink(
                uri, json.optString("name"),
                (0 until rows.length()).mapNotNull { index ->
                    val row = rows.optJSONArray(index) ?: return@mapNotNull null
                    val key = row.opt(0) as? String ?: return@mapNotNull null
                    Row(Normalizer.normalize(key, Normalizer.Form.NFC), row.opt(1) as? String)
                },
                json.optDouble("lastSync").takeIf { it > 0 }?.toLong(), (json.opt("lastError") as? String), json.optBoolean("byLink"), json.optBoolean("waits"),
            )
        }

        fun mapFromJson(json: JSONObject?): Map<String, SpotifyLink> = LinkedHashMap<String, SpotifyLink>().apply {
            json?.keys()?.forEach { id -> fromJson(json.optJSONObject(id))?.let { put(id.lowercase(), it) } }
        }

        /** The account's record: only links it takes, and not too much. Past it, the longest playlists go without their songs. */
        fun accountRecord(links: Map<String, SpotifyLink>, bytes: Int = ACCOUNT_BYTES): JSONObject {
            val record = links.filterValues { ADDRESS.matches(it.uri) }.mapValues { it.value.forAccount() }
            fun size(json: JSONObject) = json.toString().toByteArray().size + 60
            val sizes = record.mapValues { size(it.value) }.toMutableMap()
            for ((id, link) in record.entries.sortedByDescending { it.value.getJSONArray("rows").length() }) {
                if (sizes.values.sum() <= bytes) break
                link.put("rows", JSONArray())
                sizes[id] = size(link)
            }
            return JSONObject().put("links", JSONObject(record))
        }

        /** The playlist's ID in its Spotify address; null for the liked songs, which have no page of their own. */
        fun playlistId(uri: String): String? = uri.split(":").takeIf { it.size == 3 && it[0] == "spotify" && it[1] == "playlist" }?.get(2)

        // Letters that lose their mark on the iPhone too; in the other scripts a mark is part of the letter.
        private val MARKED = setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.GREEK, Character.UnicodeScript.CYRILLIC)
        private val MARKS = Regex("\\p{Mn}+")
        /** Letters the iPhone writes as others when it ignores case, and Java doesn't. */
        private val SAME = mapOf(
            0xB5 to "μ", 0xDF to "ss", 0x1E9E to "ss", 0x149 to "ʼn", 0x17F to "s", 0x1E9B to "s", 0x3C2 to "σ", 0x3D0 to "β", 0x3D1 to "θ",
            0x3D5 to "φ", 0x3D6 to "π", 0x3F0 to "κ", 0x3F1 to "ρ", 0x3F5 to "ε", 0xFB00 to "ff", 0xFB01 to "fi", 0xFB02 to "fl",
        )

        /** Without case, accents or extra spaces, letter by letter as the iPhone's `folding` does (checked against it: SpotifyLinkCheck). */
        fun fold(text: String): String {
            val out = StringBuilder()
            var marked = true
            Normalizer.normalize(text, Normalizer.Form.NFC).codePoints().forEach { point ->
                val own = String(Character.toChars(point))
                if (MARKS.matches(own)) {
                    if (!marked) out.append(own)
                    return@forEach
                }
                marked = Character.UnicodeScript.of(point).let { it in MARKED || it == Character.UnicodeScript.COMMON }
                val plain = SAME[point] ?: if (Character.UnicodeScript.of(point) in MARKED) Normalizer.normalize(own, Normalizer.Form.NFD).replace(MARKS, "") else own
                out.append(plain.lowercase(Locale.ROOT))
            }
            return Normalizer.normalize(out, Normalizer.Form.NFC).split(SPACES).filter { it.isNotEmpty() }.joinToString(" ")
        }

        // (Kotlin's \s leaves out the no-break space.)
        private val SPACES = Regex("[\\s\\u0085\\p{Z}]+")

        /** A song's identity between two readings of a playlist, on this device or another. */
        fun key(title: String, artists: List<String>): String =
            fold(title) + "|" + fold(artists.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", "))

        /** Letters and digits only: two keys written by different apps can differ in a sign, and it's still the same song. Null: too little to tell. */
        fun loose(key: String): String? {
            val (title, artists) = key.substringBeforeLast('|') to key.substringAfterLast('|')
            fun bare(text: String) = PlaylistImport.Matching.key(Normalizer.normalize(text, Normalizer.Form.NFKC))
            return bare(title).takeIf { it.isNotEmpty() }?.let { it + "|" + bare(artists) }
        }

        /**
         * The rows an import leaves, each with the song it became. The songs that got no answer have none: the next sync
         * takes them for new and looks them up. [out]: the songs Spotify lists but can't play, which another reading may not have.
         */
        fun rows(entries: List<PlaylistImport.Entry>, out: Set<String> = emptySet()): List<Row> = entries.mapNotNull { entry ->
            if (entry.issue in setOf(PlaylistImport.Issue.UNAVAILABLE, PlaylistImport.Issue.UNSUPPORTED, PlaylistImport.Issue.SEARCH_FAILED)) return@mapNotNull null
            Row(key(entry.row.title, entry.row.artists), entry.match?.videoId?.takeIf { entry.issue == null }).takeIf { it.key !in out }
        }

        /** The rows of a playlist that is here without its import's summary: one per song of Spotify's that is in it. */
        fun rows(songs: List<SpotifySong>, tracks: List<Track>): List<Row> {
            val byTitle = tracks.groupBy { title(it.title) }
            return songs.mapNotNull { song ->
                val row = PlaylistImport.Row(song.title, song.artists, song.album, song.durationSeconds)
                PlaylistImport.Matching.best(byTitle[title(song.title)].orEmpty(), row)?.let { Row(key(song.title, song.artists), it.videoId) }
            }
        }

        private fun title(text: String) = PlaylistImport.Matching.key(PlaylistImport.Matching.baseTitle(text))

        /** Whether these are a Spotify playlist's songs: at least half of the shorter of the two. The same name alone isn't enough. */
        fun isCopy(tracks: List<Track>, songs: List<SpotifySong>): Boolean {
            val known = rows(songs, tracks).size
            return known > 0 && known * 2 >= minOf(tracks.size, songs.size)
        }

        /**
         * Merges the links here with the account's, against the ones there were here when the two last agreed ([base]: each
         * one's address; null: they never did). A link is taken away only if its user took it away, here or on another
         * device. [exists]: the playlist is in the library here; an account's link to one that isn't stays in the account only.
         */
        fun merge(
            local: Map<String, SpotifyLink>, base: Map<String, String>?, remote: Map<String, SpotifyLink>, exists: (String) -> Boolean,
        ): Pair<Map<String, SpotifyLink>, Map<String, SpotifyLink>> {
            val here = LinkedHashMap<String, SpotifyLink>()
            val account = LinkedHashMap<String, SpotifyLink>()
            for (id in local.keys + remote.keys) {
                val before = base?.get(id)
                val mine = local[id]
                val theirs = remote[id]
                if (mine != null && theirs != null) {
                    val link = newer(mine, theirs, before)
                    here[id] = link
                    account[id] = link.shared
                } else if (mine != null) {
                    // Unlinked on another device; linked to something else here since, it stays.
                    if (before == mine.uri) continue
                    here[id] = mine
                    account[id] = mine.shared
                } else if (theirs != null) {
                    // Unlinked here, or its playlist deleted; linked to something else on another device since, it comes back.
                    if (before == theirs.uri) continue
                    // (The liked songs' link, which only the iPhone and the Mac follow, stays there too.)
                    account[id] = theirs
                    if (exists(id)) here[id] = theirs
                }
            }
            return here to account
        }

        private fun newer(mine: SpotifyLink, theirs: SpotifyLink, before: String?): SpotifyLink {
            if (mine.uri != theirs.uri) {
                // Linked again, on one of the two: that one. On both, or never compared: the last synced.
                if (before == theirs.uri) return mine
                if (before == mine.uri) return theirs
            }
            val synced = theirs.lastSync ?: return mine
            if (synced <= (mine.lastSync ?: 0)) return mine
            // Sent without its songs, being too long (see [accountRecord]).
            return if (theirs.rows.isEmpty() && theirs.uri == mine.uri) theirs.copy(rows = mine.rows) else theirs
        }
    }
}

/** What one sync changes, worked out from the last reading and the current one. */
data class SpotifySyncPlan(
    /** The rows in Spotify's order now: the ones known keep their song, the added ones have none yet. */
    val rows: List<SpotifyLink.Row>,
    /** Positions in [rows] of the songs added on Spotify since. */
    val added: List<Int>,
    /** Songs removed on Spotify since, unless another row still has the same one. */
    val removed: List<String>,
) {
    /**
     * [tracks] with the songs removed on Spotify taken out, and each one [found] (by its row's position) next to its Spotify
     * neighbours. A song that is here already isn't added twice, nor counted as the sync's: its row keeps no song.
     * [unanswered]: the added rows whose search got no answer. They aren't kept, so the next sync looks them up again.
     */
    fun apply(found: Map<Int, Track>, unanswered: Set<Int>, tracks: List<Track>): Pair<List<Track>, List<SpotifyLink.Row>> {
        val result = tracks.filterTo(ArrayList()) { it.videoId !in removed }
        val rows = rows.toMutableList()
        for (position in added) {
            val track = found[position] ?: continue
            if (result.any { it.videoId == track.videoId }) continue
            rows[position] = rows[position].copy(videoId = track.videoId)
            fun place(row: SpotifyLink.Row) = row.videoId?.let { id -> result.indexOfFirst { it.videoId == id } }?.takeIf { it >= 0 }
            val at = rows.subList(0, position).asReversed().firstNotNullOfOrNull(::place)?.let { it + 1 }
                ?: rows.subList(position + 1, rows.size).firstNotNullOfOrNull(::place) ?: result.size
            result.add(at, track)
        }
        return result to rows.filterIndexed { index, _ -> index !in unanswered }
    }

    companion object {
        /** [current]: the keys of the songs Spotify has now, in its order. A song twice in the playlist is two rows. */
        fun make(previous: List<SpotifyLink.Row>, current: List<String>): SpotifySyncPlan {
            val taken = arrayOfNulls<Int>(current.size)
            val left = previous.indices.toMutableSet()
            // The same key first; then the same letters, for a key another app wrote a little differently.
            for (same in listOf<(String) -> String?>({ it }, SpotifyLink::loose)) {
                val waiting = HashMap<String, ArrayDeque<Int>>()
                for (index in left.sorted()) same(previous[index].key)?.let { waiting.getOrPut(it) { ArrayDeque() }.add(index) }
                current.forEachIndexed { position, key ->
                    if (taken[position] != null) return@forEachIndexed
                    val index = same(key)?.let { waiting[it]?.removeFirstOrNull() } ?: return@forEachIndexed
                    taken[position] = index
                    left -= index
                }
            }
            val rows = current.mapIndexed { position, key -> taken[position]?.let { previous[it] } ?: SpotifyLink.Row(key, null) }
            val kept = rows.mapNotNullTo(HashSet()) { it.videoId }
            return SpotifySyncPlan(
                rows, current.indices.filter { taken[it] == null },
                left.sorted().mapNotNull { previous[it].videoId }.filter { it !in kept }.distinct(),
            )
        }
    }
}
