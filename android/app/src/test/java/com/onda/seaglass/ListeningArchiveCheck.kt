package com.onda.seaglass

import com.onda.seaglass.data.ListenEvent
import com.onda.seaglass.data.ListeningArchive
import com.onda.seaglass.data.MonthlyRecap
import com.onda.seaglass.data.RecapPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The plays the log makes room for go to an archive, whole and once, so the year's recap has them all; the
 * recap of a year counts as a month's does.
 */
class ListeningArchiveCheck {
    private val zone = ZoneId.of("Europe/Rome")
    private val file = File.createTempFile("listening", ".jsonl").apply { delete(); deleteOnExit() }
    private val archive = ListeningArchive(file)

    private fun at(month: Int, day: Int, year: Int = 2026): Long = LocalDateTime.of(year, month, day, 12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun play(id: String, date: Long, artist: String = "A", listened: Double = 120.0) = ListenEvent(id, artist, date, listened, 200.0, false, "Song $id")

    @Test
    fun theOldestPlaysLeaveTheLogInGroups() {
        val events = (0 until 3199).map { play("s$it", it.toLong()) }
        assertEquals("a log a little over its size keeps everything", 0, ListeningArchive.overflow(events, 3000, 200).size)
        val overflow = ListeningArchive.overflow(events + play("s3199", 3199) + play("s3200", 3200), 3000, 200)
        assertEquals(201, overflow.size)
        assertEquals("s0", overflow.first().videoId)
    }

    @Test
    fun whatIsArchivedComesBackWhole() {
        val odd = ListenEvent("x", "Artista \"virgolette\"\n", at(3, 1), 12.5, null, true, null)
        assertTrue(archive.append(listOf(play("a", at(1, 1)), odd)))
        assertTrue(archive.append(listOf(play("b", at(4, 1)))))
        assertEquals(listOf(play("a", at(1, 1)), odd, play("b", at(4, 1))), archive.read())
    }

    /** The app closed between writing the archive and writing the log: the same plays are archived again. */
    @Test
    fun aPlayArchivedTwiceCountsOnce() {
        val plays = listOf(play("a", at(1, 1)), play("a", at(1, 2)))
        archive.append(plays)
        archive.append(plays)
        assertEquals(2, archive.read().size)
        assertEquals("nor once more when the log still has it", 3, ListeningArchive.joined(archive.read(), plays + play("c", at(2, 1))).size)
    }

    @Test
    fun aLineCutShortLosesOnlyItself() {
        archive.append(listOf(play("a", at(1, 1))))
        file.appendText("{\"videoId\":\"cut")
        archive.append(listOf(play("b", at(1, 2))))
        assertEquals(listOf("a", "b"), archive.read().map { it.videoId })
    }

    @Test
    fun songsForgottenLeaveTheArchiveToo() {
        archive.append(listOf(play("a", at(1, 1)), play("b", at(1, 2)), play("a", at(1, 3))))
        assertTrue(archive.remove(setOf("a")))
        assertEquals(listOf("b"), archive.read().map { it.videoId })
        assertTrue(archive.remove(null))
        assertEquals(emptyList<ListenEvent>(), archive.read())
        assertTrue("nothing to forget is fine", archive.remove(setOf("a")))
    }

    @Test
    fun aYearCountsAllItsMonths() {
        val events = buildList {
            add(play("old", at(12, 31, 2025), artist = "Prima"))
            repeat(8) { add(play("m", at(3, it + 1), artist = "Marzo")) }
            repeat(12) { add(play("l", at(7, it + 1), artist = "Luglio", listened = 180.0)) }
            add(play("n", at(1, 1, 2027), artist = "Dopo"))
        }
        val recap = MonthlyRecap.make(events, RecapPeriod.Year(2026), zone)
        assertEquals(20, recap.listens)
        assertEquals(8 * 2 + 12 * 3, recap.minutes)
        assertEquals(listOf("Luglio", "Marzo"), recap.topArtists.map { it.name })
        assertEquals(listOf("Song l", "Song m"), recap.topSongs.map { it.title })
        assertEquals(12, recap.minutesByMonth.size)
        assertEquals(16, recap.minutesByMonth[2])
        assertEquals(36, recap.minutesByMonth[6])
        assertEquals("the busiest month, from 1", 7, recap.busiestMonth)
        assertEquals(listOf("Luglio", "Marzo"), recap.discoveries)
        assertEquals(at(1, 1) - 12 * 3_600_000L, recap.coveredFrom)
    }

    @Test
    fun aYearWithoutListensHasNoBusiestMonth() {
        val recap = MonthlyRecap.make(emptyList(), RecapPeriod.Year(2026), zone)
        assertEquals(0, recap.listens)
        assertNull(recap.busiestMonth)
        assertNull(recap.coveredFrom)
    }

    @Test
    fun theYearsWithPlaysAreOffered() {
        val events = listOf(play("a", at(5, 1, 2024)), play("b", at(1, 1)))
        assertEquals(listOf(2027, 2026, 2024), MonthlyRecap.years(events, at(1, 2, 2027), zone))
    }
}
