package com.onda.seaglass

import com.onda.seaglass.data.ListenEvent
import com.onda.seaglass.data.ListeningStats
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/** The listening statistics, with the iPhone's cases (Tools/MonthlyRecapCheck). */
class ListeningStatsTest {
    private val zone = ZoneId.of("Europe/Rome")

    private fun day(month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(2026, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun play(id: String, date: Long, listened: Double, length: Double, title: String?) = ListenEvent(id, "A", date, listened, length, false, title)

    private val heard = listOf(
        play("s1", day(11, 2, 8), 600.0, 600.0, "One"), play("s1", day(11, 2, 23, 50), 600.0, 600.0, "One"),
        play("s2", day(11, 3, 8), 300.0, 300.0, "Two"), play("s3", day(11, 4, 8), 10.0, 300.0, "Three"),
        play("s2", day(10, 31), 120.0, 300.0, "Two"), play("s4", day(11, 1), 120.0, 300.0, null),
    )

    @Test
    fun aMonth() {
        val stats = ListeningStats.make(heard.shuffled(), YearMonth.of(2026, 11), day(11, 4, 20), zone)
        assertEquals(listOf(27, 4, 3, 9), listOf(stats.minutes, stats.listens, stats.activeDays, stats.minutesADay))
        assertEquals("the hour a play started in", 15, stats.minutesByHour[8])
        assertEquals(10, stats.minutesByHour[23])
        assertEquals(30, stats.minutesByDay.size)
        assertEquals(listOf(2, 20, 5, 0), stats.minutesByDay.take(4))
        assertEquals("2 November 2026 is a Monday", 20, stats.minutesByWeekday[0])
        assertEquals("over the month's end; today isn't over", 4 to 4, stats.streak to stats.bestStreak)
    }

    @Test
    fun everythingAndNothing() {
        val whole = ListeningStats.make(heard, null, day(11, 9), zone)
        assertEquals(29, whole.minutes)
        assertEquals(emptyList<Int>(), whole.minutesByDay)
        assertEquals("a streak that ended is only the record", 0 to 4, whole.streak to whole.bestStreak)
        val none = ListeningStats.make(emptyList(), YearMonth.of(2026, 2), day(2, 1), zone)
        assertEquals(listOf(0, 0, 0, 28), listOf(none.minutes, none.minutesADay, none.streak, none.minutesByDay.size))
    }

    @Test
    fun aDaysSongs() {
        assertEquals(listOf("s1" to 2), ListeningStats.songs(heard, LocalDate.of(2026, 11, 2), zone).map { it.videoId to it.listens })
        assertEquals(emptyList<ListeningStats.Song>(), ListeningStats.songs(heard, LocalDate.of(2026, 11, 1), zone))
        assertEquals(listOf("Four"), ListeningStats.songs(heard, LocalDate.of(2026, 11, 1), zone) { "Four" }.map { it.title })
    }
}
