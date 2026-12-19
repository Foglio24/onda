package com.onda.seaglass.data

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * A month of listening as the listening log recorded it on this computer, as the iPhone's MonthlyRecap: only
 * what the log holds (plays with their artist, length listened and title), nothing estimated.
 */
data class MonthlyRecap(
    /** The month and the part of it the log covers: from its start, or from the log's first play inside it. */
    val month: YearMonth,
    /** Milliseconds; null when the log holds nothing up to the month's end. */
    val coveredFrom: Long?,
    /** The log's first play on this computer (null: it holds none). */
    val logStart: Long?,
    val listens: Int,
    val minutes: Int,
    val artistCount: Int,
    val topArtists: List<Artist>,
    /** The most listened songs whose title is known. */
    val topSongs: List<Song>,
    /** Artists listened to this month and never before in the log; null when the log doesn't reach back before the month. */
    val discoveries: List<String>?,
) {
    data class Artist(val name: String, val listens: Int, val minutes: Int)

    data class Song(val videoId: String, val title: String, val artist: String, val listens: Int)

    val hasFewListens: Boolean get() = listens < FEW_LISTENS

    companion object {
        /** Fewer listens than this make a month with few listens: no ranking is shown for it. */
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

        /** The recap of [month]. [title] finds a song's title for a play recorded without one (from the library). */
        fun make(
            events: List<ListenEvent>,
            month: YearMonth,
            zone: ZoneId = ZoneId.systemDefault(),
            title: (String) -> String? = { null },
        ): MonthlyRecap {
            val start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val plays = merged(events.sortedBy { it.date })
            val logStart = plays.firstOrNull()?.date
            val inMonth = plays.filter { it.date in start until end }
            val counted = inMonth.filter(ListenHistory::counts)
            val seconds = inMonth.sumOf { maxOf(0.0, it.listened) }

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
            return MonthlyRecap(
                month = month, coveredFrom = coveredFrom, logStart = logStart, listens = counted.size,
                minutes = Math.round(seconds / 60).toInt(), artistCount = byArtist.size,
                topArtists = artists.take(5), topSongs = songs.take(3), discoveries = discoveries,
            )
        }

        /** The months with plays in the log, the most recent first (the current one always first). */
        fun months(events: List<ListenEvent>, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<YearMonth> {
            val months = HashSet<YearMonth>()
            months += YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
            for (event in events) months += YearMonth.from(Instant.ofEpochMilli(event.date).atZone(zone))
            return months.sortedDescending()
        }

        /** Artists as one whatever their case and spacing. */
        private fun key(name: String): String = name.trim().lowercase()
    }
}
