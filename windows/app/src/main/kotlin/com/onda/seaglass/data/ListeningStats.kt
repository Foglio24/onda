package com.onda.seaglass.data

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * "Statistiche di ascolto": when the music plays, from the listening log, as the iPhone's ListeningStats. A month or
 * everything: the minutes by the hour of the day and by the day of the week, a month's days, and the days in a row with music.
 * It counts as [MonthlyRecap] does: a play belongs to the hour and the day it started in. The same file on Android and Windows.
 */
data class ListeningStats(
    val minutes: Int,
    val listens: Int,
    /** The days with at least one listen. */
    val activeDays: Int,
    /** 24, from midnight. */
    val minutesByHour: List<Int>,
    /** 7, from Monday (as [java.time.DayOfWeek]). */
    val minutesByWeekday: List<Int>,
    /** Each day of the month, from the 1st; empty for everything. */
    val minutesByDay: List<Int>,
    /** The days in a row with music up to today (or yesterday: today isn't over), and the most ever. */
    val streak: Int,
    val bestStreak: Int,
) {
    data class Song(val videoId: String, val title: String, val artist: String, val listens: Int)

    /** The minutes of a day with music. */
    val minutesADay: Int get() = if (activeDays == 0) 0 else Math.round(minutes.toDouble() / activeDays).toInt()

    companion object {
        /** [month] null: everything. */
        fun make(events: List<ListenEvent>, month: YearMonth?, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): ListeningStats {
            fun day(play: ListenEvent): LocalDate = Instant.ofEpochMilli(play.date).atZone(zone).toLocalDate()
            val plays = MonthlyRecap.merged(events.sortedBy { it.date })
            val chosen = if (month == null) plays else plays.filter { YearMonth.from(day(it)) == month }
            val hours = DoubleArray(24)
            val weekdays = DoubleArray(7)
            val days = DoubleArray(month?.lengthOfMonth() ?: 0)
            for (play in chosen) {
                val at = Instant.ofEpochMilli(play.date).atZone(zone)
                val seconds = maxOf(0.0, play.listened)
                hours[at.hour] += seconds
                weekdays[at.dayOfWeek.value - 1] += seconds
                if (month != null) days[at.dayOfMonth - 1] += seconds
            }
            val counted = chosen.filter(ListenHistory::counts)
            val (streak, best) = streaks(plays.filter(ListenHistory::counts).mapTo(HashSet(), ::day), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
            fun rounded(seconds: Double) = Math.round(seconds / 60).toInt()
            return ListeningStats(
                rounded(chosen.sumOf { maxOf(0.0, it.listened) }), counted.size, counted.mapTo(HashSet(), ::day).size,
                hours.map(::rounded), weekdays.map(::rounded), days.map(::rounded), streak, best,
            )
        }

        /** The songs listened to on [date], the most listened first. [title] finds the title of a play recorded without one; a song without a title is left out. */
        fun songs(events: List<ListenEvent>, date: LocalDate, zone: ZoneId = ZoneId.systemDefault(), title: (String) -> String? = { null }): List<Song> =
            MonthlyRecap.merged(events.sortedBy { it.date })
                .filter { Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() == date && ListenHistory.counts(it) }
                .groupBy { it.videoId }
                .mapNotNull { (id, plays) ->
                    val name = (plays.firstNotNullOfOrNull { it.title } ?: title(id))?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    Song(id, name, plays.first().artist, plays.size)
                }
                .sortedByDescending { it.listens }

        private fun streaks(days: Set<LocalDate>, today: LocalDate): Pair<Int, Int> {
            var best = 0
            for (day in days) {
                if (day.minusDays(1) in days) continue
                var length = 1
                while (day.plusDays(length.toLong()) in days) length += 1
                best = maxOf(best, length)
            }
            var day = if (today in days) today else today.minusDays(1)
            var streak = 0
            while (day in days) {
                streak += 1
                day = day.minusDays(1)
            }
            return streak to best
        }
    }
}
