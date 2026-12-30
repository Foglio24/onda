package com.onda.seaglass

import com.onda.seaglass.data.KeptPlaylists
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What "Scarica i nuovi brani" downloads, and what it never brings back (the iPhone's KeptPlaylistsCheck). */
class KeptPlaylistsTest {
    private val device = mutableSetOf("a", "b", "x")
    private val library = mutableMapOf("one" to listOf("a", "b"), "two" to listOf("x", "y"), "single" to listOf("x"), KeptPlaylists.LIKED to listOf("a", "q"))
    private var kept = KeptPlaylists().start(library) { it in device }

    private fun due(): List<String> {
        val (now, wanted) = kept.due(library) { it in device }
        kept = now
        return wanted
    }

    @Test fun whatIsWholeAtFirstIsKept() {
        assertEquals(setOf("one"), kept.known.keys)
        assertEquals(emptyList<String>(), due())
        device += "y"
        assertEquals(setOf("one"), kept.start(library) { it in device }.known.keys)
    }

    @Test fun aNewSongIsDueUntilItIsHere() {
        library["one"] = listOf("n", "a", "b")
        assertEquals(listOf("n"), due())
        assertEquals(listOf("n"), due())
        device += "n"
        assertEquals(emptyList<String>(), due())
    }

    @Test fun whatTheUserDeletesOrStopsDoesNotComeBack() {
        library["one"] = listOf("a", "b", "n")
        kept = kept.left(listOf("n"), library)
        assertTrue(kept.keeps("one"))
        assertEquals(emptyList<String>(), due())
        library["one"] = listOf("a", "b")
        due()
        library["one"] = listOf("a", "b", "n")
        assertEquals("taken away and added again", listOf("n"), due())
    }

    @Test fun aWholePlaylistIsKeptFromItsDownloadToItsRemoval() {
        kept = kept.asked(listOf("y", "x"), library)
        assertEquals(listOf("y"), due())
        kept = kept.asked(listOf("x"), library)
        assertFalse(kept.keeps("single"))
        kept = kept.left(listOf("x", "y", "z"), library)
        assertEquals(setOf("one"), kept.known.keys)
        assertEquals(emptySet<String>(), kept.left(null, library).known.keys)
    }

    @Test fun theSwitchIsForTheSongsToCome() {
        kept = kept.keep("two", true, library.getValue("two"))
        assertEquals(emptyList<String>(), due())
        library["two"] = listOf("x", "y", "w")
        library["one"] = listOf("a", "w", "b")
        assertEquals("in two playlists, once", listOf("w"), due())
        assertEquals(kept, KeptPlaylists.of(JSONObject(kept.toJson().toString())))
        library -= "two"
        due()
        assertFalse(kept.keeps("two"))
    }
}
