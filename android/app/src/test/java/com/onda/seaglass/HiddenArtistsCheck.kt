package com.onda.seaglass

import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.model.Track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** "Non consigliarmi più questo artista": who is hidden, and which songs go with them. */
class HiddenArtistsCheck {
    private var saved: String? = null

    @Before
    fun fresh() = HiddenArtists.load(null) { saved = it }

    @After
    fun leaveNobodyHidden() = HiddenArtists.load(null) {}

    private fun song(vararg artists: String) = Track("id-${artists.joinToString()}", "Song", artists.toList())

    @Test
    fun aHiddenArtistsSongsAreLeftOut() {
        HiddenArtists.hide("Rosa Blu")
        val songs = listOf(song("Rosa Blu"), song("Verde"), song("Verde", " rosa blu "), song("Rosa Blu Orchestra"))
        assertEquals("also a duet's, whatever the case; not a longer name's", listOf(songs[1], songs[3]), HiddenArtists.keep(songs))
    }

    @Test
    fun withNobodyHiddenNothingChanges() {
        val songs = listOf(song("Rosa Blu"), song())
        assertEquals(songs, HiddenArtists.keep(songs))
        assertFalse(HiddenArtists.isHidden(""))
    }

    @Test
    fun theChoiceIsKeptAndCanBeUndone() {
        HiddenArtists.hide("Rosa Blu")
        HiddenArtists.hide("Verde")
        HiddenArtists.hide("rosa blu")
        HiddenArtists.hide("  ")
        assertEquals("once each, the last hidden first", listOf("Verde", "Rosa Blu"), HiddenArtists.names.value)
        val text = saved
        HiddenArtists.load(text) { saved = it }
        assertTrue(HiddenArtists.isHidden("ROSA BLU"))
        HiddenArtists.show("Rosa blu")
        assertEquals(listOf("Verde"), HiddenArtists.names.value)
        assertEquals("Verde", saved)
    }
}
