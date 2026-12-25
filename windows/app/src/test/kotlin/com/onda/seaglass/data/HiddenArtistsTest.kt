package com.onda.seaglass.data

import com.onda.seaglass.model.Track
import kotlin.test.AfterTest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.BeforeTest
import kotlin.test.Test

/** "Non consigliarmi più questo artista": who is hidden, and which songs go with them. */
class HiddenArtistsTest {
    private var saved: String? = null

    @BeforeTest
    fun fresh() = HiddenArtists.load(null) { saved = it }

    @AfterTest
    fun leaveNobodyHidden() = HiddenArtists.load(null) {}

    private fun song(vararg artists: String) = Track("id-${artists.joinToString()}", "Song", artists.toList())

    @Test
    fun aHiddenArtistsSongsAreLeftOut() {
        HiddenArtists.hide("Rosa Blu")
        val songs = listOf(song("Rosa Blu"), song("Verde"), song("Verde", " rosa blu "), song("Rosa Blu Orchestra"))
        assertEquals(listOf(songs[1], songs[3]), HiddenArtists.keep(songs), "also a duet's, whatever the case; not a longer name's")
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
        assertEquals(listOf("Verde", "Rosa Blu"), HiddenArtists.names.value, "once each, the last hidden first")
        val text = saved
        HiddenArtists.load(text) { saved = it }
        assertTrue(HiddenArtists.isHidden("ROSA BLU"))
        HiddenArtists.show("Rosa blu")
        assertEquals(listOf("Verde"), HiddenArtists.names.value)
        assertEquals("Verde", saved)
    }
}
