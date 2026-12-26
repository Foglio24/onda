package com.onda.seaglass

import com.onda.seaglass.data.BadResponse
import com.onda.seaglass.data.ImportPace
import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * How an import asks YouTube Music for its songs, as Tools/PlaylistImportCheck checks it on the iPhone: at an
 * even pace after the first ones, and nothing more once it refuses.
 */
class ImportPaceCheck {
    /** A YouTube Music that answers [patience] searches and then refuses, with a clock that only moves when somebody waits. */
    private class FakeYouTube(var patience: Int, val lost: String? = null) {
        var time = 0.0
        var asked = 0
        var refused = 0
        val pace = ImportPace(now = { time }, wait = { seconds -> synchronized(this) { time += seconds } })

        fun search(query: String): List<Track> = synchronized(this) {
            asked++
            if (lost != null && query.endsWith(lost)) throw IOException("network")
            if (patience <= 0) {
                refused++
                throw BadResponse(403)
            }
            patience--
            val title = query.removePrefix("Artist ")
            listOf(Track("v-$title", title, listOf("Artist")))
        }

        suspend fun lookUp(rows: List<PlaylistImport.Row>) =
            PlaylistImport.lookUp(rows, {}) { row -> PlaylistImport.bestMatch(row, pace) { search(it) } }
    }

    private fun rows(count: Int) = (1..count).map { PlaylistImport.Row("Song $it", listOf("Artist")) }

    @Test
    fun aRefusalStopsTheSearchesAndKeepsWhatWasFound() = runBlocking {
        val tube = FakeYouTube(patience = 133)
        val matches = tube.lookUp(rows(241))
        assertEquals(133, matches.count { it.track != null })
        assertEquals(108, matches.count { it.issue == PlaylistImport.Issue.SEARCH_FAILED })
        assertTrue("searches refused: ${tube.refused}", tube.refused in 1..4)
        assertEquals(403, tube.pace.refusal?.status)

        // At once, nothing is asked; after a rest, only the songs left are.
        val asked = tube.asked
        val left = rows(241).filterIndexed { index, _ -> matches[index].track == null }
        assertTrue(tube.lookUp(left).all { it.issue == PlaylistImport.Issue.SEARCH_FAILED })
        assertEquals(asked, tube.asked)
        tube.time += ImportPace.REST + 1
        tube.patience = 1_000
        assertNull(tube.pace.refusal)
        assertTrue(tube.lookUp(left).all { it.track != null })
        assertEquals(108, tube.asked - asked)
    }

    @Test
    fun aSearchLostWithTheNetworkCostsThatSongOnly() = runBlocking {
        val tube = FakeYouTube(patience = 1_000, lost = "Song 3")
        val matches = tube.lookUp(rows(20))
        assertEquals(listOf(2), matches.indices.filter { matches[it].track == null })
        assertNull(tube.pace.refusal)
    }

    @Test
    fun aLongListGoesOnAtAnEvenPace() = runBlocking {
        val tube = FakeYouTube(patience = 1_000)
        repeat(ImportPace.BURST) { tube.pace.ask { tube.search("Artist Song $it") } }
        assertEquals("the first ones don't wait", 0.0, tube.time, 0.001)
        repeat(60) { tube.pace.ask { tube.search("Artist Song $it") } }
        assertEquals("then one every ${ImportPace.INTERVAL} s", 60 * ImportPace.INTERVAL, tube.time, 2.0)
    }

    /** What is kept of a refusal when Seaglass is closed, and what it costs. */
    @Test
    fun aRefusalIsRememberedAndRestsLongerEachTime() = runBlocking {
        val tube = FakeYouTube(patience = 0)
        var kept: String? = null
        fun open() = ImportPace(now = { tube.time }, wait = { seconds -> tube.time += seconds }).also { pace -> pace.remember(kept) { kept = it } }
        suspend fun ask(pace: ImportPace) = runCatching { pace.ask { tube.search("Artist Song") } }.isSuccess

        // Closed and opened again: the same rest, and nothing asked.
        var pace = open()
        ask(pace)
        assertEquals(ImportPace.REST, pace.restLeft ?: 0.0, 0.001)
        pace = open()
        tube.time += 60
        val asked = tube.asked
        assertTrue(!ask(pace))
        assertEquals("a refusal outlives Seaglass being closed", asked, tube.asked)
        assertEquals(ImportPace.REST - 60, pace.restLeft ?: 0.0, 0.001)

        // Refused again as soon as it asks: twice the rest, then twice again, never more than an hour.
        val rests = (1..5).map {
            tube.time += (pace.restLeft ?: 0.0) + 1
            ask(pace)
            pace.restLeft
        }
        assertEquals(listOf(600.0, 1200.0, 2400.0, 3600.0, 3600.0), rests)

        // Answered again after a rest: an even and slower pace, not all at once.
        tube.time += (pace.restLeft ?: 0.0) + 1
        tube.patience = 10_000
        var start = tube.time
        repeat(61) { ask(pace) }
        assertEquals("one at a time after a refusal", 60 * ImportPace.SLOW_INTERVAL, tube.time - start, 2.0)
        // Long after, as if it had never happened.
        tube.time += ImportPace.CAUTION + ImportPace.BURST * ImportPace.INTERVAL
        start = tube.time
        repeat(ImportPace.BURST) { ask(pace) }
        assertEquals(start, tube.time, 0.001)
        tube.patience = 0
        ask(pace)
        assertEquals("a new refusal starts from the short rest", ImportPace.REST, pace.restLeft ?: 0.0, 0.001)

        // A clock set back doesn't make the rest last for ever; what can't be read is as nothing.
        tube.time -= 100_000
        assertNull(pace.restLeft)
        assertNull(ImportPace(now = { 0.0 }).also { it.remember("???;x") {} }.restLeft)
    }

    @Test
    fun theSearchesRefusedTogetherAreOneRefusal() = runBlocking {
        val tube = FakeYouTube(patience = 0)
        tube.lookUp(rows(4))
        assertEquals(ImportPace.REST, tube.pace.restLeft ?: 0.0, 0.001)
    }

    @Test
    fun theAlternativesAreAskedAtTheSamePace() = runBlocking {
        val tube = FakeYouTube(patience = 0)
        tube.lookUp(rows(1))
        val asked = tube.asked
        val refused = runCatching { PlaylistImport.suggestions(rows(1).first(), tube.pace) { tube.search(it) } }.exceptionOrNull()
        assertTrue("$refused", refused is BadResponse)
        assertEquals("nothing is asked while YouTube Music is refusing", asked, tube.asked)
    }

    @Test
    fun aRefusalIsSaidToBeOne() {
        assertTrue(BadResponse(403).isRefusal && BadResponse(429).isRefusal)
        assertTrue(!BadResponse(500).isRefusal)
        assertNotNull(BadResponse(429).message)
        assertTrue(BadResponse(429).message != BadResponse(500).message)
    }

    @Test
    fun aRecordingFoundTwiceIsKeptOnce() {
        val same = Track("same", "Song 1", listOf("Artist"))
        val entries = PlaylistImport.assemble(rows(3), listOf(
            PlaylistImport.Match(same, null), PlaylistImport.Match(same, null), PlaylistImport.Match(null, PlaylistImport.Issue.NOT_FOUND),
        ))
        assertEquals(listOf(null, PlaylistImport.Issue.DUPLICATE, PlaylistImport.Issue.NOT_FOUND), entries.map { it.issue })
    }
}
