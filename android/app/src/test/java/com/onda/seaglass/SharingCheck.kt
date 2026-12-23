package com.onda.seaglass

import com.onda.seaglass.core.Sharing
import com.onda.seaglass.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a shared playlist says: its songs, as many as a message can take, and where Seaglass is. */
class SharingCheck {
    private fun songs(count: Int) = (1..count).map { Track(videoId = "v$it", title = "Song $it", artists = listOf("Artist $it")) }

    @Test
    fun aPlaylistListsItsSongsAndTheSite() {
        val lines = Sharing.playlist("Road trip", songs(2)).lines()
        assertEquals("Road trip", lines[0])
        assertEquals(listOf("1. Song 1 – Artist 1", "2. Song 2 – Artist 2"), lines.subList(1, 3))
        assertTrue(lines.last().endsWith("https://seaglass.mystudioappweb.com"))
    }

    @Test
    fun aLongPlaylistIsCutAndSaysSo() {
        val text = Sharing.playlist("Everything", songs(45))
        assertTrue(text.contains("30. Song 30 – Artist 30"))
        assertFalse(text.contains("Song 31"))
        assertTrue(text.lines().any { it.contains("15") && !it.contains("Song") })
    }

    @Test
    fun aSongWithoutArtistHasNoDash() {
        assertTrue(Sharing.playlist("Mix", listOf(Track(videoId = "v", title = "Alone", artists = emptyList()))).contains("1. Alone\n"))
    }
}
