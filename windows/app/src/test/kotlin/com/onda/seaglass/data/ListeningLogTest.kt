package com.onda.seaglass.data

import com.onda.seaglass.core.Paths
import com.onda.seaglass.model.Track
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The listening log as the iPhone and Android keep it: one play per song started, what counts as skipped,
 * the file format they share, and the smart collection built on it ("Preferiti che ascolti poco").
 */
class ListeningLogTest {
    private fun track(id: String, artist: String = "x", length: Double = 200.0) = Track(id, "Song $id", listOf(artist), duration = length)

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    @Test
    fun onePlayPerSongAndWhatCountsAsSkipped() {
        ListeningLog.remove()
        ListeningLog.start(track("a"), resuming = false)
        ListeningLog.listened(12.0)
        ListeningLog.paused()
        ListeningLog.listened(8.0)
        ListeningLog.noteSkip()
        ListeningLog.start(track("b"), resuming = false)
        ListeningLog.listened(45.0)
        ListeningLog.noteSkip()
        ListeningLog.start(track("c", length = 50.0), resuming = false)
        ListeningLog.listened(5.0)
        ListeningLog.noteSkip()
        ListeningLog.close()
        val events = ListeningLog.events.value
        assertEquals(listOf("a", "b", "c"), events.map { it.videoId })
        assertEquals(20.0, events[0].listened, 1e-9, "a pause adds to the same play")
        assertTrue(events[0].skipped, "left with Next before 30 seconds")
        assertFalse(events[1].skipped, "past 30 seconds: listened, not skipped")
        assertFalse(events[2].skipped, "a song of a minute or less is never skipped")
        assertEquals("Song a", events[0].title)
        ListeningLog.remove()
    }

    @Test
    fun theSongRestoredAtLaunchGoesOnInItsPlay() {
        ListeningLog.remove()
        ListeningLog.start(track("a"), resuming = false)
        ListeningLog.listened(40.0)
        ListeningLog.close()
        ListeningLog.start(track("a"), resuming = true)
        ListeningLog.listened(30.0)
        ListeningLog.close()
        assertEquals(1, ListeningLog.events.value.size, "taken up again: one play")
        assertEquals(70.0, ListeningLog.events.value[0].listened, 1e-9)
        ListeningLog.start(track("b"), resuming = true)
        assertEquals(2, ListeningLog.events.value.size, "another song at launch is a new play")
        ListeningLog.remove(setOf("a"))
        assertEquals(listOf("b"), ListeningLog.events.value.map { it.videoId }, "removed from the history: forgotten here too")
        ListeningLog.remove()
    }

    private fun until(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(condition())
    }

    /** A log grown full: its oldest plays move to the archive, and the recap still finds them all. */
    @Test
    fun nothingIsLostWhenTheLogIsFull() {
        val file = File(Paths.data, "listening.json")
        // As an earlier version left it: full.
        val before = (1..3200).map { ListenEvent("v$it", "Artista", it * 1000L, 100.0, 200.0, false, "Brano $it") }
        file.parentFile.mkdirs()
        file.writeText(JSONArray(before.map { it.toJson() }).toString())
        ListeningLog.init()
        assertEquals(before, ListeningLog.events.value, "read as it was")
        ListeningLog.start(track("nuovo"), resuming = false)
        ListeningLog.listened(33.0)
        until { ListeningLog.events.value.size == 3000 }
        ListeningLog.close()
        assertEquals("nuovo", ListeningLog.events.value.last().videoId)
        assertEquals(33.0, ListeningLog.events.value.last().listened, "the play going on isn't disturbed")
        val all = runBlocking { ListeningLog.everything() }
        assertEquals(before.map { it.videoId } + "nuovo", all.map { it.videoId }, "every play, once, in order")
        until { JSONArray(file.readText()).length() == 3000 }
        ListeningLog.remove(setOf("v1", "v3200"))
        assertEquals(3199, runBlocking { ListeningLog.everything() }.size, "removed from the history: from the archive too")
        ListeningLog.remove()
        assertEquals(0, runBlocking { ListeningLog.everything() }.size)
    }

    @Test
    fun forgottenFavourites() {
        val a = track("a")
        val b = track("b")
        val c = track("c")
        // No log: the favourites not in the history.
        assertEquals(listOf(b, c), SmartCollections.forgottenFavourites(listOf(a, b, c), emptyList(), listOf(a)).tracks)
        val log = listOf(
            ListenEvent("a", "x", now, 200.0, 200.0, false),
            ListenEvent("a", "x", now + day, 200.0, 200.0, false),
            ListenEvent("b", "x", now, 200.0, 200.0, false),
            // Started and left at once: not a listen.
            ListenEvent("c", "x", now, 3.0, 200.0, false),
        )
        val forgotten = SmartCollections.forgottenFavourites(listOf(a, b, c), log, emptyList())
        assertEquals(listOf(c, b), forgotten.tracks, "the least listened first")
        assertEquals(now, forgotten.since)
        assertEquals(mapOf("c" to 0, "b" to 1), forgotten.listens)
        assertEquals(SmartCollections.RECENT_LIMIT, SmartCollections.recent(List(80) { track("t$it") }).size)
    }

    @Test
    fun readsTheLogTheOtherAppsWrite() {
        val array = JSONArray("""[{"videoId":"a","artist":"x","date":5,"listened":12.5,"length":200,"skipped":true,"title":"T"},{"artist":"no id"},{"videoId":"b","date":6}]""")
        val parsed = ListeningLog.parse(array)
        assertEquals(2, parsed.size)
        assertEquals(ListenEvent("a", "x", 5, 12.5, 200.0, true, "T"), parsed[0])
        assertEquals(ListenEvent("b", "", 6, 0.0, null, false, null), parsed[1])
    }
}
