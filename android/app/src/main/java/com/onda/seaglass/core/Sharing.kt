package com.onda.seaglass.core

import com.onda.seaglass.model.Track

/** What is shared from the app says where Seaglass is, as on the iPhone (PlaylistShare.swift). */
object Sharing {
    const val HOST = "seaglass.mystudioappweb.com"
    const val LINK = "https://$HOST"
    private const val LIMIT = 30

    /** "Consiglia Seaglass": what a friend receives. */
    fun invitation(): String = tr("Prova Seaglass: fa scorrere una playlist come un DJ, con testi e karaoke. %@", LINK)

    /** A playlist as a message: its songs, as many as a message can take. */
    fun playlist(name: String, tracks: List<Track>): String = buildList {
        add(name)
        tracks.take(LIMIT).forEachIndexed { index, track ->
            add("${index + 1}. ${track.title}" + if (track.primaryArtist.isEmpty()) "" else " – ${track.artist}")
        }
        if (tracks.size > LIMIT) add(tr("e altri %lld", tracks.size - LIMIT))
        add("")
        add(tr("Ascoltata con Seaglass: %@", LINK))
    }.joinToString("\n")
}
