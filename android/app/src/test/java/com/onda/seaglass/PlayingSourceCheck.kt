package com.onda.seaglass

import com.onda.seaglass.model.Track
import com.onda.seaglass.model.resizedArtwork
import com.onda.seaglass.playback.CoverTones
import com.onda.seaglass.playback.PlayerController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which page the songs playing were started from (its shuffle lights up, its play pauses), and the covers' backdrops. */
class PlayingSourceCheck {
    private val song = Track("a", "Uno", listOf("Artista"))
    private fun playing(source: String, playlistId: String? = null) =
        PlayerController.State(queue = listOf(song), index = 0, isPlaying = true, source = source, playlistId = playlistId)

    @Test
    fun aPlaylistIsRecognisedByItsId() {
        val state = playing("Estate", "p1")
        assertTrue(state.plays("p1", "Estate"))
        // Renamed while it plays.
        assertTrue(state.plays("p1", "Estate 2026"))
        // Another one with the same name, and an album called the same.
        assertFalse(state.plays("p2", "Estate"))
        assertFalse(state.plays(null, "Estate"))
    }

    @Test
    fun otherPagesAreRecognisedByTheirName() {
        assertTrue(playing("Preferiti").plays(null, "Preferiti"))
        assertFalse(playing("Preferiti").plays(null, "Cronologia"))
        assertFalse(playing("Preferiti").plays("p1", "Preferiti"))
        // A radio has no page: nothing lights up.
        assertFalse(playing("").plays(null, ""))
        // And nothing does with nothing playing.
        assertFalse(PlayerController.State(source = "Preferiti").plays(null, "Preferiti"))
    }

    @Test
    fun artworkIsAskedAtTheRightSize() {
        assertEquals("https://x/a=w226-h226-l90", resizedArtwork("https://x/a=w60-h60-l90", 226))
        assertEquals("https://x/a.jpg", resizedArtwork("https://x/a.jpg", 226))
        assertNull(resizedArtwork(null, 226))
    }

    @Test
    fun theBackdropsBlurKeepsColoursAndSpreadsEdges() {
        val side = 8
        val flat = IntArray(side * side) { 0xFF336699.toInt() }
        CoverTones.boxBlur(flat, side, 3)
        assertTrue("one colour stays that colour", flat.all { it == 0xFF336699.toInt() })
        // Half black, half white: grey where they meet, in order from one to the other.
        val halves = IntArray(side * side) { if (it % side < side / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        CoverTones.boxBlur(halves, side, 2)
        val row = halves.take(side).map { it and 0xFF }
        assertEquals(row.sorted(), row)
        assertTrue(row[side / 2] in 100..200)
        assertTrue(halves.all { it ushr 24 == 0xFF })
    }
}
