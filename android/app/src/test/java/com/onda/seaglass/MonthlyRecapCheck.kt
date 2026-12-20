package com.onda.seaglass

import com.onda.seaglass.data.ListenEvent
import com.onda.seaglass.data.ListenHistory
import com.onda.seaglass.data.MonthlyRecap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * The monthly recap, with the iPhone's cases (Tools/MonthlyRecapCheck): what is one listen, what a month
 * counts, its top artists and songs, its discoveries and the period it covers.
 */
class MonthlyRecapCheck {
    private val zone = ZoneId.of("Europe/Rome")

    private fun day(month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(2026, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun play(id: String, artist: String, date: Long, listened: Double, length: Double = 200.0, title: String? = null) =
        ListenEvent(id, artist, date, listened, length, false, title)

    @Test
    fun oneListenOrTwo() {
        val resumed = MonthlyRecap.merged(listOf(play("s", "A", day(11, 3, 20), 90.0), play("s", "A", day(11, 4, 7), 80.0)))
        assertEquals("taken up again the next morning where it was left: one listen", 1, resumed.size)
        assertEquals(170.0, resumed[0].listened, 0.0)
        assertEquals("played whole twice: two", 2, MonthlyRecap.merged(listOf(play("s", "A", day(11, 3, 20), 200.0), play("s", "A", day(11, 3, 20, 4), 195.0))).size)
        assertEquals("more than 12 hours apart: two", 2, MonthlyRecap.merged(listOf(play("s", "A", day(11, 3, 8), 60.0), play("s", "A", day(11, 3, 21), 60.0))).size)
        val between = listOf(play("s", "A", day(11, 3, 8), 60.0), play("t", "B", day(11, 3, 8, 5), 60.0), play("s", "A", day(11, 3, 8, 10), 60.0))
        assertEquals("another song between: three", 3, MonthlyRecap.merged(between).size)
        val recorded = listOf(play("s", "A", day(11, 3, 20), 45.0, title = "S"), play("s", "A", day(11, 3, 20, 2), 45.0, title = "S"))
        assertEquals("plays with a title are taken as they are", 2, MonthlyRecap.merged(recorded).size)
        assertTrue(ListenHistory.counts(play("x", "A", day(11, 1), 30.0)))
        assertFalse(ListenHistory.counts(play("x", "A", day(11, 1), 29.0)))
    }

    private val events: List<ListenEvent> = buildList {
        // October: Alpha and Beta.
        add(play("a1", "Alpha", day(10, 20), 180.0, title = "Alpha One"))
        add(play("b1", "Beta", day(10, 25), 180.0))
        // November: Alpha ×5, beta ×3 (another case), Gamma ×2 (new), Delta ×1 (new, its title only in the library),
        // a play left at once, and a song taken up again (one listen).
        for (d in 1..5) add(play("a1", "Alpha", day(11, d), 200.0, title = "Alpha One"))
        for (d in 6..8) add(play("b1", "beta ", day(11, d), 150.0))
        add(play("g1", "Gamma", day(11, 9), 120.0, title = "Gamma Ray"))
        add(play("g1", "Gamma", day(11, 10), 120.0, title = "Gamma Ray"))
        add(play("d1", "Delta", day(11, 11), 100.0))
        add(play("e1", "Epsilon", day(11, 12), 5.0, title = "Gone"))
        add(play("g2", "Gamma", day(11, 13, 22), 60.0))
        add(play("g2", "Gamma", day(11, 14, 9), 70.0))
        // December: one play, not November's.
        add(play("a1", "Alpha", day(12, 1, 10), 200.0, title = "Alpha One"))
    }

    @Test
    fun aMonth() {
        val november = MonthlyRecap.make(events.shuffled(), YearMonth.of(2026, 11), zone) { if (it == "d1") "Delta Song" else null }
        assertEquals("5 + 3 + 2 + 1 + the one taken up again; the play left at once doesn't count", 12, november.listens)
        val seconds = 5 * 200 + 3 * 150 + 2 * 120 + 100 + 5 + 60 + 70
        assertEquals("all the time listened", Math.round(seconds / 60.0).toInt(), november.minutes)
        assertEquals("Beta once whatever its case", 4, november.artistCount)
        assertEquals(listOf("Alpha", "beta", "Gamma", "Delta"), november.topArtists.map { it.name })
        assertEquals(5, november.topArtists.first().listens)
        assertEquals("Alpha One", november.topSongs.first().title)
        assertTrue(november.topSongs.any { it.title == "Gamma Ray" })
        assertFalse("no title anywhere: not shown", november.topSongs.any { it.videoId == "b1" })
        assertEquals(3, november.topSongs.size)
        assertEquals(listOf("Gamma", "Delta"), november.discoveries)
        assertEquals("a month the log covers whole starts on its first day", day(11, 1, 0), november.coveredFrom)
        assertFalse(november.hasFewListens)
    }

    @Test
    fun theLogsFirstMonthAndEmptyOnes() {
        val october = MonthlyRecap.make(events, YearMonth.of(2026, 10), zone)
        assertEquals("starts with the log's first play", day(10, 20), october.coveredFrom)
        assertNull("first times can't be told", october.discoveries)
        assertTrue(october.hasFewListens)
        assertEquals(2, october.listens)

        val september = MonthlyRecap.make(events, YearMonth.of(2026, 9), zone)
        assertEquals(0, september.listens)
        assertEquals(0, september.minutes)
        assertTrue(september.topArtists.isEmpty())
        assertNull(september.coveredFrom)
        val none = MonthlyRecap.make(emptyList(), YearMonth.of(2026, 11), zone)
        assertEquals(0, none.listens)
        assertNull(none.logStart)
        assertNull(none.discoveries)

        assertEquals(
            listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11), YearMonth.of(2026, 10)),
            MonthlyRecap.months(events, now = day(12, 5), zone = zone),
        )
        assertEquals(listOf(YearMonth.of(2026, 12)), MonthlyRecap.months(emptyList(), now = day(12, 5), zone = zone))
    }
}
