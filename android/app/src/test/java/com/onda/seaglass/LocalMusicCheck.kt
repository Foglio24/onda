package com.onda.seaglass

import com.onda.seaglass.data.LocalMusic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "File locali": a row of Android's media library as a song, and the search among the phone's songs. */
class LocalMusicCheck {
    @Test
    fun readsTheMediaLibrarysRows() {
        val song = LocalMusic.song(42, "Sabbia", "Artista A", "Mare", albumId = 7, durationMs = 201_500, fileName = "01 Sabbia.mp3")
        assertEquals("local:42", song.videoId)
        assertTrue("its ID is never a YouTube video's", LocalMusic.isLocal(song.videoId))
        assertFalse(LocalMusic.isLocal("dQw4w9WgXcQ"))
        assertEquals(listOf("Artista A"), song.artists)
        assertEquals("Mare", song.album)
        assertEquals(201.5, song.duration ?: 0.0, 0.001)
        assertEquals("content://media/external/audio/albumart/7", song.artworkUrl)

        // What the library doesn't know is left empty, and a song without a title shows its file's name.
        val bare = LocalMusic.song(3, null, "<unknown>", "  ", albumId = 0, durationMs = 0, fileName = "registrazione.m4a")
        assertEquals("registrazione", bare.title)
        assertTrue(bare.artists.isEmpty())
        assertNull(bare.album)
        assertNull(bare.duration)
        assertNull("no album, no cover", bare.artworkUrl)
    }

    @Test
    fun findsSongsByEveryWordWithoutAccents() {
        val song = LocalMusic.song(1, "Perché sei qui", "Città Vuota", "Notti d'estate", albumId = 1, durationMs = 180_000, fileName = null)
        val text = LocalMusic.haystack(song)
        assertTrue(LocalMusic.matches(text, LocalMusic.words("perche CITTA")))
        assertTrue(LocalMusic.matches(text, LocalMusic.words("  estate ")))
        assertFalse("every word must be there", LocalMusic.matches(text, LocalMusic.words("perche inverno")))
        assertTrue(LocalMusic.words("   ").isEmpty())
    }
}
