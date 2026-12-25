package com.onda.seaglass.data

import com.onda.seaglass.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * "Non consigliarmi più questo artista": the artists left out of what Seaglass picks (radios, the automatic
 * radio, the mixes, "Scelti per te", the moods, the new releases). An album, a playlist or a search the user
 * opens still plays them. By name, since not every song says its artist's page. The same file on Android and
 * Windows.
 */
object HiddenArtists {
    private val _names = MutableStateFlow<List<String>>(emptyList())
    /** As they were written when hidden, the last one first. */
    val names: StateFlow<List<String>> = _names
    @Volatile private var keys: Set<String> = emptySet()
    private var save: (String) -> Unit = {}

    /** [text] as it was given to [save] last time. */
    fun load(text: String?, save: (String) -> Unit) {
        this.save = save
        set(text.orEmpty().lines().filter { it.isNotBlank() })
    }

    fun hide(name: String) {
        val clean = name.trim().replace('\n', ' ')
        if (clean.isEmpty() || isHidden(clean)) return
        set(listOf(clean) + _names.value)
        save(_names.value.joinToString("\n"))
    }

    fun show(name: String) {
        set(_names.value.filterNot { key(it) == key(name) })
        save(_names.value.joinToString("\n"))
    }

    fun isHidden(name: String): Boolean = key(name) in keys

    /** Whether one of the song's artists is hidden, a guest too. */
    fun hides(track: Track): Boolean = keys.isNotEmpty() && track.artists.any(::isHidden)

    /** [tracks] without the hidden artists' songs. */
    fun keep(tracks: List<Track>): List<Track> = if (keys.isEmpty()) tracks else tracks.filterNot(::hides)

    private fun set(names: List<String>) {
        _names.value = names
        keys = names.mapTo(HashSet(), ::key)
    }

    private fun key(name: String): String = name.trim().lowercase()
}
