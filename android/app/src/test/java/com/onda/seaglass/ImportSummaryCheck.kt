package com.onda.seaglass

import android.os.Looper
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.data.PlaylistImport.Issue
import com.onda.seaglass.model.Track
import com.onda.seaglass.spotify.desktopAgent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.IOException

/** What can be done from an import's summary: choosing a song that wasn't found, and looking the missing ones up again. */
@RunWith(RobolectricTestRunner::class)
class ImportSummaryCheck {
    @Before fun setUp() = Library.init(RuntimeEnvironment.getApplication())

    /** Runs [block] with the main thread (this one) free for the library's changes. */
    private fun <T> run(block: suspend () -> T): T {
        val done = CoroutineScope(Dispatchers.IO).async { block() }
        while (!done.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        return runBlocking { done.await() }
    }

    private fun row(title: String) = PlaylistImport.Row(title, listOf("Artist"))
    private fun track(title: String) = Track("v-$title", title, listOf("Artist"))

    /** An import of [titles] in which the songs in [issues] weren't found. */
    private fun outcome(titles: List<String>, issues: Map<Int, Issue>): PlaylistImport.Outcome {
        val rows = titles.map(::row)
        val matches = rows.mapIndexed { index, row -> issues[index]?.let { PlaylistImport.Match(null, it) } ?: PlaylistImport.Match(track(row.title), null) }
        val entries = PlaylistImport.assemble(rows, matches)
        return PlaylistImport.Outcome(Library.createPlaylist("Import", entries.filter { it.inPlaylist }.map { it.match!! }), entries, false)
    }

    private fun titles(outcome: PlaylistImport.Outcome) = Library.playlist(outcome.playlist.id)!!.tracks.map { it.title }

    @Test
    fun theMissingSongsGoWhereTheyStood() {
        val first = outcome(listOf("A", "B", "C", "D", "E"), mapOf(1 to Issue.SEARCH_FAILED, 2 to Issue.NOT_FOUND, 4 to Issue.SEARCH_FAILED))
        assertTrue(first.unanswered)
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val second = run { PlaylistImport.searchAgain(first, {}) { row -> asked += row.title; if (row.title == "C") null else track(row.title) } }
        assertEquals(listOf("B", "C", "E"), asked.sorted())
        assertEquals(listOf("A", "B", "D", "E"), titles(second))
        assertEquals(4, second.found)
        assertEquals(1, second.toCheck)
        assertFalse(second.unanswered)
    }

    @Test
    fun stillWithoutAnAnswerNothingIsLost() {
        val first = outcome(listOf("A", "B", "C"), mapOf(1 to Issue.SEARCH_FAILED, 2 to Issue.SEARCH_FAILED))
        val second = run { PlaylistImport.searchAgain(first, {}) { row -> if (row.title == "B") throw IOException("network") else track(row.title) } }
        assertEquals(listOf("A", "C"), titles(second))
        assertTrue(second.unanswered)
        val third = run { PlaylistImport.searchAgain(second, {}) { track(it.title) } }
        assertEquals(listOf("A", "B", "C"), titles(third))
        assertEquals(0, third.toCheck)
    }

    @Test
    fun aSongFoundAgainThatIsAlreadyThereIsARepeat() {
        val first = outcome(listOf("A", "A (Remastered)"), mapOf(1 to Issue.SEARCH_FAILED))
        val second = run { PlaylistImport.searchAgain(first, {}) { track("A") } }
        assertEquals(listOf("A"), titles(second))
        assertEquals(Issue.DUPLICATE, second.entries[1].issue)
    }

    @Test
    fun aChosenSongTakesItsRowsPlaceEvenAmongTwinRows() {
        val first = outcome(listOf("X", "A", "X", "B"), mapOf(0 to Issue.NOT_FOUND, 2 to Issue.NOT_FOUND))
        val second = PlaylistImport.resolve(first, 2, track("X live"))!!
        assertEquals(listOf("A", "X live", "B"), titles(second))
        assertTrue("only the row chosen for is settled", second.entries[2].resolved && !second.entries[0].resolved)
        assertNull("a song that is there already", PlaylistImport.resolve(second, 0, track("A")))
    }

    @Test
    fun spotifysPageIsAskedForAsAComputerWould() {
        val phone = "Mozilla/5.0 (Linux; Android 15; Pixel 8 Build/AP31; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/143.0.7499.52 Mobile Safari/537.36"
        assertEquals("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.7499.52 Safari/537.36", desktopAgent(phone))
    }
}
