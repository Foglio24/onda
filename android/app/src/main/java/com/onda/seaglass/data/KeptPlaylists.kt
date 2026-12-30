package com.onda.seaglass.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * The playlists whose new songs download by themselves, and the songs of each that have had their chance: downloaded, or
 * stopped or deleted by the user, who doesn't get them back. Only songs' IDs: [NewSongDownloads] does the rest. The iPhone's
 * rules (KeptPlaylists.swift); the same file on Android and Windows.
 */
data class KeptPlaylists(
    /** By playlist ([LIKED] for Preferiti). */
    val known: Map<String, Set<String>> = emptyMap(),
    /** The playlists already whole on the device when this came out have been looked for. */
    val isStarted: Boolean = false,
) {
    fun keeps(playlist: String) = playlist in known

    /** The first time: the playlists that are whole on the device go on being so. */
    fun start(playlists: Map<String, List<String>>, isDownloaded: (String) -> Boolean): KeptPlaylists {
        if (isStarted) return this
        return KeptPlaylists(known + playlists.filterValues { it.size > 1 && it.all(isDownloaded) }.mapValues { it.value.toSet() }, true)
    }

    /** The menu's switch: from now on, the songs that come. */
    fun keep(playlist: String, on: Boolean, songs: List<String>) = copy(known = if (on) known + (playlist to songs.toSet()) else known - playlist)

    /** The user downloads these songs: when they are a whole playlist, it's kept from now on. */
    fun asked(songs: List<String>, playlists: Map<String, List<String>>): KeptPlaylists {
        val set = songs.toSet()
        if (set.size < 2) return this
        return copy(known = known + playlists.filter { !keeps(it.key) && it.value.toSet() == set }.mapValues { emptySet() })
    }

    /** The user stops or deletes these downloads (null: all of them). A whole playlist isn't kept any more. */
    fun left(songs: List<String>?, playlists: Map<String, List<String>>): KeptPlaylists {
        val set = songs?.toSet() ?: return copy(known = emptyMap())
        return copy(known = buildMap {
            for ((playlist, seen) in known) {
                val all = playlists[playlist].orEmpty().toSet()
                if (all.isEmpty() || !set.containsAll(all)) put(playlist, seen + all.intersect(set))
            }
        })
    }

    /** What is known now, and the songs to download, in their playlists' order. */
    fun due(playlists: Map<String, List<String>>, isDownloaded: (String) -> Boolean): Pair<KeptPlaylists, List<String>> {
        val wanted = LinkedHashSet<String>()
        val now = buildMap {
            for (playlist in known.keys.sorted()) {
                // (One that was deleted is forgotten. A song taken away and added again is new.)
                val songs = playlists[playlist] ?: continue
                val seen = songs.filterTo(HashSet()) { it in known.getValue(playlist) }
                for (song in songs) if (song !in seen) { if (isDownloaded(song)) seen += song else wanted += song }
                put(playlist, seen as Set<String>)
            }
        }
        return copy(known = now) to wanted.toList()
    }

    fun toJson(): JSONObject = JSONObject().put("started", isStarted)
        .put("known", JSONObject().also { json -> known.forEach { (playlist, songs) -> json.put(playlist, JSONArray(songs.sorted())) } })

    companion object {
        const val LIKED = "liked"

        fun of(json: JSONObject): KeptPlaylists {
            val known = json.optJSONObject("known") ?: JSONObject()
            return KeptPlaylists(
                known.keys().asSequence().associateWith { key ->
                    val songs = known.optJSONArray(key) ?: JSONArray()
                    (0 until songs.length()).mapNotNull { songs.optString(it).takeIf(String::isNotEmpty) }.toSet()
                },
                json.optBoolean("started"),
            )
        }
    }
}
