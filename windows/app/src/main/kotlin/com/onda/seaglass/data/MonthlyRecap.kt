package com.onda.seaglass.data

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** What a recap is of: a month, or a whole year. */
sealed interface RecapPeriod {
    val start: LocalDate
    /** The day after its last. */
    val end: LocalDate

    data class Month(val month: YearMonth) : RecapPeriod {
        override val start: LocalDate get() = month.atDay(1)
        override val end: LocalDate get() = month.plusMonths(1).atDay(1)
    }

    data class Year(val year: Int) : RecapPeriod {
        override val start: LocalDate get() = LocalDate.of(year, 1, 1)
        override val end: LocalDate get() = LocalDate.of(year + 1, 1, 1)
    }
}

/**
 * A month or a year of listening as the listening log recorded it on this device, as the iPhone's
 * MonthlyRecap: only what the log and its archive hold (plays with their artist, length listened and title),
 * nothing estimated. The same file on Android and Windows.
 */
data class MonthlyRecap(
    val period: RecapPeriod,
    /** The part of the period the log covers, from its start or from the log's first play inside it: milliseconds; null when the log holds nothing up to its end. */
    val coveredFrom: Long?,
    /** The log's first play on this device (null: it holds none). */
    val logStart: Long?,
    val listens: Int,
    val minutes: Int,
    val artistCount: Int,
    val topArtists: List<Artist>,
    /** The most listened songs whose title is known. */
    val topSongs: List<Song>,
    /** Artists listened to in the period and never before in the log; null when the log doesn't reach back before it. */
    val discoveries: List<String>?,
    /** A year's minutes in each of its months; empty for a month. */
    val minutesByMonth: List<Int> = emptyList(),
) {
    data class Artist(val name: String, val listens: Int, val minutes: Int)

    data class Song(val videoId: String, val title: String, val artist: String, val listens: Int)

    val hasFewListens: Boolean get() = listens < FEW_LISTENS

    /** The year's month with the most minutes, from 1; null for a month, and for a year without listening. */
    val busiestMonth: Int? get() = minutesByMonth.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }?.let { it.index + 1 }

    companion object {
        /** Fewer listens than this are few: no ranking is shown for them. */
        const val FEW_LISTENS = 10

        /**
         * The log's plays with a song taken up again where it was left joined into one listen, as on the iPhone:
         * plays recorded with a title are taken as they are (the player joins those as it records); two untitled
         * ones of the same song in a row, the second within 12 hours of the first, together no longer than the
         * song (and 15 seconds), are one.
         */
        fun merged(events: List<ListenEvent>): List<ListenEvent> {
            val result = ArrayList<ListenEvent>(events.size)
            for (event in events) {
                val last = result.lastOrNull()
                val limit = (last?.length ?: event.length)?.plus(15) ?: Double.POSITIVE_INFINITY
                if (last != null && last.title == null && event.title == null && last.videoId == event.videoId &&
                    event.date >= last.date && event.date - last.date < 12 * 3_600_000L && last.listened + event.listened <= limit
                ) {
                    result[result.size - 1] = last.copy(listened = last.listened + event.listened, skipped = last.skipped && event.skipped)
                } else {
                    result += event
                }
            }
            return result
        }

        fun make(events: List<ListenEvent>, month: YearMonth, zone: ZoneId = ZoneId.systemDefault(), title: (String) -> String? = { null }): MonthlyRecap =
            make(events, RecapPeriod.Month(month), zone, title)

        /** The recap of [period]. [title] finds a song's title for a play recorded without one (from the library). */
        fun make(
            events: List<ListenEvent>,
            period: RecapPeriod,
            zone: ZoneId = ZoneId.systemDefault(),
            title: (String) -> String? = { null },
        ): MonthlyRecap {
            val start = period.start.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = period.end.atStartOfDay(zone).toInstant().toEpochMilli()
            val plays = merged(events.sortedBy { it.date })
            val logStart = plays.firstOrNull()?.date
            val inPeriod = plays.filter { it.date in start until end }
            val counted = inPeriod.filter(ListenHistory::counts)
            val seconds = inPeriod.sumOf { maxOf(0.0, it.listened) }

            class ArtistEntry(val name: String, var listens: Int = 0, var seconds: Double = 0.0)
            val byArtist = LinkedHashMap<String, ArtistEntry>()
            for (play in counted) {
                val key = key(play.artist)
                if (key.isEmpty()) continue
                val entry = byArtist.getOrPut(key) { ArtistEntry(play.artist.trim()) }
                entry.listens += 1
                entry.seconds += play.listened
            }
            val artists = byArtist.values
                .sortedWith(compareByDescending<ArtistEntry> { it.listens }.thenByDescending { it.seconds }.thenBy { it.name })
                .map { Artist(it.name, it.listens, Math.round(it.seconds / 60).toInt()) }

            class SongEntry(var title: String?, val artist: String, var listens: Int, val first: Long)
            val bySong = LinkedHashMap<String, SongEntry>()
            for (play in counted) {
                val entry = bySong.getOrPut(play.videoId) { SongEntry(play.title, play.artist, 0, play.date) }
                entry.listens += 1
                if (entry.title == null) entry.title = play.title
            }
            val songs = bySong.mapNotNull { (id, entry) ->
                val name = (entry.title ?: title(id))?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Song(id, name, entry.artist, entry.listens) to entry.first
            }
                .sortedWith(compareByDescending<Pair<Song, Long>> { it.first.listens }.thenBy { it.second })
                .map { it.first }

            val discoveries = if (logStart != null && logStart < start) {
                val before = plays.filter { it.date < start }.mapTo(HashSet()) { key(it.artist) }
                artists.filter { key(it.name) !in before }.map { it.name }
            } else {
                null
            }
            val coveredFrom = logStart?.let { maxOf(it, start) }?.takeIf { it < end }
            val byMonth = if (period is RecapPeriod.Year) {
                val totals = DoubleArray(12)
                for (play in inPeriod) totals[Instant.ofEpochMilli(play.date).atZone(zone).monthValue - 1] += maxOf(0.0, play.listened)
                totals.map { Math.round(it / 60).toInt() }
            } else {
                emptyList()
            }
            return MonthlyRecap(
                period = period, coveredFrom = coveredFrom, logStart = logStart, listens = counted.size,
                minutes = Math.round(seconds / 60).toInt(), artistCount = byArtist.size,
                topArtists = artists.take(5), topSongs = songs.take(if (period is RecapPeriod.Year) 5 else 3), discoveries = discoveries,
                minutesByMonth = byMonth,
            )
        }

        /** The months with plays in the log, the most recent first (the current one always first). */
        fun months(events: List<ListenEvent>, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<YearMonth> {
            val months = HashSet<YearMonth>()
            months += YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
            for (event in events) months += YearMonth.from(Instant.ofEpochMilli(event.date).atZone(zone))
            return months.sortedDescending()
        }

        /** The years with plays, the most recent first (the current one always first). */
        fun years(events: List<ListenEvent>, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<Int> =
            months(events, now, zone).map { it.year }.distinct()

        /** Artists as one whatever their case and spacing. */
        private fun key(name: String): String = name.trim().lowercase()
    }
}
