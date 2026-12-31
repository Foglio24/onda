package com.onda.seaglass.data

import com.onda.seaglass.model.Playlist

/** The order in which saved playlists were opened on this device. */
internal object PlaylistUsage {
    val opened get() = Prefs.lastOpenedPlaylists.flow

    fun noteOpened(id: String) {
        val previous = Prefs.lastOpenedPlaylists.value
        if (previous.firstOrNull() == id) return
        val saved = Library.playlists.value.mapTo(hashSetOf()) { it.id }
        Prefs.lastOpenedPlaylists.set(listOf(id) + previous.filter { it != id && it in saved })
    }

    /** Most recently opened first, followed by unopened playlists in library order. */
    fun sorted(playlists: List<Playlist>, opened: List<String>): List<Playlist> {
        val rank = opened.withIndex().associate { it.value to it.index }
        return playlists.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    }
}
