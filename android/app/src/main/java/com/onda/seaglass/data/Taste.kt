package com.onda.seaglass.data

import com.onda.seaglass.model.Track
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/*
 * The iPhone app's recommendation rules (Recommender.swift, SmartCollections.swift, MonthlyRecap.swift),
 * in Kotlin: how much the user likes each song and artist, the day's mixes and how they and
 * "Scelti per te" are put together. Pure functions of what the app keeps, checked by TasteCheck.
 * Dates are milliseconds since 1970, lengths seconds.
 */

private const val DAY_MS = 86_400_000L

/** A play as the recommendations remember it (see `ListeningLog`). */
data class ListenEvent(
    val videoId: String,
    val artist: String,
    val date: Long,
    val listened: Double,
    val length: Double?,
    /** Left with "next" in its first 30 seconds (songs longer than a minute). */
    val skipped: Boolean,
    val title: String? = null,
)

/**
 * Random numbers that come out the same for the same day and salt (SplitMix64), so recommendations
 * change every day but stay put during it.
 */
class DailyRandom(day: Long, salt: String) {
    private var state: Long

    init {
        var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325, FNV-1a's offset
        for (byte in salt.toByteArray(Charsets.UTF_8)) hash = (hash xor (byte.toLong() and 0xff)) * 0x100000001b3L
        state = hash xor (day * -0x61c8864680b583ebL) // 0x9E3779B97F4A7C15
    }

    fun next(): Long {
        state += -0x61c8864680b583ebL
        var value = state
        value = (value xor (value ushr 30)) * -0x40a7b892e31b1a47L // 0xBF58476D1CE4E5B9
        value = (value xor (value ushr 27)) * -0x6b2fb644ecceee15L // 0x94D049BB133111EB
        return value xor (value ushr 31)
    }

    /** In [0, 1). */
    fun nextDouble(): Double = (next() ushr 11).toDouble() * (1.0 / (1L shl 53))

    fun nextInt(bound: Int): Int = min(bound - 1, (nextDouble() * bound).toInt())

    /** Picks up to [count] items, each with a chance proportional to its weight, none twice. */
    fun <T> sample(items: List<Pair<T, Double>>, count: Int): List<T> {
        val pool = items.filter { it.second > 0 && it.second.isFinite() }.toMutableList()
        val picked = mutableListOf<T>()
        while (picked.size < count && pool.isNotEmpty()) {
            val total = pool.sumOf { it.second }
            var target = nextDouble() * total
            var index = pool.size - 1
            for ((position, entry) in pool.withIndex()) {
                target -= entry.second
                if (target < 0) {
                    index = position
                    break
                }
            }
            picked += pool.removeAt(index).first
        }
        return picked
    }

    fun <T> shuffled(items: List<T>): List<T> {
        val list = items.toMutableList()
        for (i in list.size - 1 downTo 1) {
            val j = nextInt(i + 1)
            val swap = list[i]
            list[i] = list[j]
            list[j] = swap
        }
        return list
    }
}

/**
 * How much the user likes each song and artist, learned from what they play to the end, skip,
 * like, keep in playlists and download. Recent plays count most: a play's weight halves every
 * three weeks.
 */
class TasteProfile(
    events: List<ListenEvent>,
    history: List<Track>,
    liked: List<Track>,
    playlists: List<List<Track>>,
    downloads: List<Track>,
    /** Artists followed, with a few of their songs. */
    followed: List<Pair<String, List<Track>>> = emptyList(),
    /** The artists of the albums saved. */
    albumArtists: List<String> = emptyList(),
    now: Long = System.currentTimeMillis(),
) {
    class Artist(val name: String, val score: Double, val tracks: List<Track>)

    val artists: List<Artist>
    private val scores = HashMap<String, Double>()
    private val known = LinkedHashMap<String, Track>()
    private val recentSkips = HashMap<String, Int>()
    private val lastPlayed = HashMap<String, Long>()

    init {
        val artistNames = HashMap<String, String>()
        val artistScores = HashMap<String, Double>()
        fun key(name: String) = name.trim().lowercase()
        fun remember(track: Track) {
            if (track.videoId.isNotEmpty()) known.putIfAbsent(track.videoId, track)
        }
        fun add(videoId: String, artist: String, value: Double) {
            scores[videoId] = (scores[videoId] ?: 0.0) + value
            val artistKey = key(artist)
            if (artistKey.isEmpty()) return
            artistNames.putIfAbsent(artistKey, artist.trim())
            artistScores[artistKey] = (artistScores[artistKey] ?: 0.0) + value
        }

        for (event in events) {
            val age = max(0L, now - event.date)
            val decay = 0.5.pow(age.toDouble() / HALF_LIFE_MS)
            if (event.skipped) {
                add(event.videoId, event.artist, -0.6 * decay)
                if (age < 30 * DAY_MS) recentSkips[event.videoId] = (recentSkips[event.videoId] ?: 0) + 1
            } else {
                val completion = event.length?.let { if (it > 0) min(1.0, event.listened / it) else 1.0 } ?: 1.0
                // Half a point just for starting it, the rest for how much was heard.
                add(event.videoId, event.artist, (0.5 + 0.5 * completion) * decay)
            }
            val previous = lastPlayed[event.videoId]
            if (previous == null || previous < event.date) lastPlayed[event.videoId] = event.date
        }
        // Libraries from before the log: recent history, most recent first, as a weaker signal.
        val logged = events.mapTo(HashSet()) { it.videoId }
        for ((position, track) in history.withIndex()) {
            remember(track)
            if (track.videoId.isEmpty() || track.videoId in logged) continue
            add(track.videoId, track.primaryArtist, 0.5 * 0.5.pow(position / 50.0))
        }
        for (track in liked) {
            remember(track)
            if (track.videoId.isNotEmpty()) add(track.videoId, track.primaryArtist, 1.5)
        }
        for (track in playlists.flatten()) {
            remember(track)
            if (track.videoId.isNotEmpty()) add(track.videoId, track.primaryArtist, 0.6)
        }
        for (track in downloads) {
            remember(track)
            if (track.videoId.isNotEmpty()) add(track.videoId, track.primaryArtist, 0.6)
        }
        // An artist followed is a liking said once: their best-known songs count a little each, so an
        // artist never played yet can have a daily mix; an album saved counts for its artist.
        for ((name, tracks) in followed) {
            for (track in tracks) {
                remember(track)
                if (track.videoId.isNotEmpty()) add(track.videoId, name, 0.5)
            }
        }
        for (name in albumArtists) {
            val artistKey = key(name)
            if (artistKey.isEmpty()) continue
            artistNames.putIfAbsent(artistKey, name.trim())
            artistScores[artistKey] = (artistScores[artistKey] ?: 0.0) + 1
        }

        val tracksByArtist = known.values.groupBy { key(it.primaryArtist) }
        artists = artistScores.mapNotNull { (artistKey, score) ->
            val name = artistNames[artistKey] ?: return@mapNotNull null
            val tracks = (tracksByArtist[artistKey] ?: emptyList()).sortedWith(
                compareByDescending<Track> { scores[it.videoId] ?: 0.0 }.thenBy { it.videoId },
            )
            Artist(name, score, tracks)
        }.sortedWith(compareByDescending<Artist> { it.score }.thenBy { it.name })
    }

    fun score(track: Track): Double = scores[track.videoId] ?: 0.0

    /** Skipped at least twice in the last month: left out of recommendations. */
    fun isDisliked(track: Track): Boolean = (recentSkips[track.videoId] ?: 0) >= 2

    fun wasPlayed(track: Track, withinMs: Long, now: Long = System.currentTimeMillis()): Boolean {
        val date = lastPlayed[track.videoId] ?: return false
        return now - date < withinMs
    }

    /** Known songs with a positive score, best first. */
    val favourites: List<Track> by lazy {
        known.values.filter { score(it) > 0 }
            .sortedWith(compareByDescending<Track> { score(it) }.thenBy { it.videoId })
    }

    companion object {
        const val HALF_LIFE_MS = 21.0 * DAY_MS
    }
}

/**
 * One of the Home's daily mixes: an artist the user likes and similar music, started from a few
 * of their songs that change every day.
 */
data class DailyMix(
    val number: Int,
    val artist: String,
    /** Songs whose YouTube Music radios make up the mix. */
    val seeds: List<Track>,
    /** The artist's songs the user knows, for the cover mosaic. */
    val covers: List<Track>,
) {
    val id: String get() = "mix-$number"
}

/**
 * Picks the day's mixes. Each day draws a few of the user's artists at random, favourites more
 * often, the ones featured the day before less often, so the mixes rotate instead of always being
 * the most played artists.
 */
object DailyMixPlanner {
    const val CANDIDATES = 16

    fun plan(profile: TasteProfile, day: Long, count: Int = 6): List<DailyMix> {
        val pool = profile.artists.filter { it.tracks.size >= 2 && it.score > 0 }.take(CANDIDATES)
        val yesterday = pick(pool, day - 1, count, emptySet()).mapTo(HashSet()) { it.name }
        val chosen = pick(pool, day, count, yesterday).sortedByDescending { it.score }
        return chosen.mapIndexed { position, artist ->
            val random = DailyRandom(day, "seeds|${artist.name}")
            val seeds = random.sample(artist.tracks.map { it to max(0.05, profile.score(it)) }, 3)
            val covers = random.sample(artist.tracks.map { it to 1.0 }, 4)
            DailyMix(position + 1, artist.name, seeds, covers)
        }
    }

    private fun pick(pool: List<TasteProfile.Artist>, day: Long, count: Int, lessLikely: Set<String>): List<TasteProfile.Artist> {
        val random = DailyRandom(day, "mixes")
        return random.sample(pool.map { it to it.score.pow(0.75) * (if (it.name in lessLikely) 0.3 else 1.0) }, count)
    }
}

/** Puts together a list of songs from several YouTube Music radios. */
object RecommendationMixer {
    /** The radios taken in turn, one song from each, without repeats. */
    fun interleave(radios: List<List<Track>>): List<Track> {
        val result = mutableListOf<Track>()
        val seen = HashSet<String>()
        val longest = radios.maxOfOrNull { it.size } ?: 0
        for (position in 0 until longest) {
            for (radio in radios) {
                if (position < radio.size && seen.add(radio[position].videoId)) result += radio[position]
            }
        }
        return result
    }

    /**
     * A daily mix: the artist's favourite songs mixed into its radios, shuffled for the day, opening
     * with a favourite. Songs skipped twice lately and songs played in the last day are left out.
     */
    fun dailyMix(
        radios: List<List<Track>>, favourites: List<Track>, profile: TasteProfile, day: Long, salt: String,
        limit: Int = 50, now: Long = System.currentTimeMillis(),
    ): List<Track> {
        val random = DailyRandom(day, "mix|$salt")
        val fresh = { track: Track -> !profile.isDisliked(track) && !profile.wasPlayed(track, DAY_MS, now) }
        val familiar = random.shuffled(favourites.filter(fresh)).take(8)
        val familiarIds = familiar.mapTo(HashSet()) { it.videoId }
        val others = random.shuffled(interleave(radios).filter { fresh(it) && it.videoId !in familiarIds })
        // A familiar song every fourth place, starting with one.
        val result = mutableListOf<Track>()
        val familiarQueue = ArrayDeque(familiar)
        val otherQueue = ArrayDeque(others)
        while (result.size < limit && !(familiarQueue.isEmpty() && otherQueue.isEmpty())) {
            result += when {
                result.size % 4 == 0 && familiarQueue.isNotEmpty() -> familiarQueue.removeFirst()
                otherQueue.isNotEmpty() -> otherQueue.removeFirst()
                else -> familiarQueue.removeFirst()
            }
        }
        return result
    }

    /**
     * The day's seeds for "Scelti per te": a few liked or recently enjoyed songs, drawn at random
     * with the better liked more likely, from the 60 best.
     */
    fun pickSeeds(profile: TasteProfile, day: Long, salt: String, count: Int = 4): List<Track> =
        DailyRandom(day, "picks|$salt").sample(profile.favourites.take(60).map { it to profile.score(it) }, count)

    /**
     * "Scelti per te": mostly songs not played in the last week, from the seeds' radios, with a few
     * favourites not heard for two weeks.
     */
    fun quickPicks(
        radios: List<List<Track>>, seeds: List<Track>, profile: TasteProfile, day: Long, salt: String,
        limit: Int = 20, now: Long = System.currentTimeMillis(),
    ): List<Track> {
        val random = DailyRandom(day, "picks-order|$salt")
        val seedIds = seeds.mapTo(HashSet()) { it.videoId }
        val discoveries = interleave(radios).filter {
            it.videoId !in seedIds && !profile.isDisliked(it) && !profile.wasPlayed(it, 7 * DAY_MS, now)
        }
        val rediscoveries = random.shuffled(
            profile.favourites.take(40).filter { it.videoId !in seedIds && !profile.wasPlayed(it, 14 * DAY_MS, now) },
        ).take(limit / 4)
        return random.shuffled(discoveries.take(limit - rediscoveries.size) + rediscoveries).take(limit)
    }
}

/** How the listening log's plays count. */
object ListenHistory {
    /**
     * A listen that counts: at least 30 seconds, or half of a song shorter than a minute. A song
     * started and left at once isn't listened to.
     */
    fun counts(event: ListenEvent): Boolean = event.listened >= min(30.0, max(1.0, (event.length ?: 60.0) / 2))
}

/**
 * The library's smart collections, as on the iPhone: lists that update by themselves, each from a
 * rule checked against data the app already keeps. Never stored or synced.
 */
object SmartCollections {
    /** How many of the history's songs "Ascoltati di recente" shows. */
    const val RECENT_LIMIT = 50
    /** A favourite listened to at most this many times counts as listened to little. */
    const val FEW_LISTENS = 1

    fun recent(history: List<Track>): List<Track> = history.take(RECENT_LIMIT)

    class Forgotten(
        val tracks: List<Track>,
        /** Since when the listening log covers this phone: null when it holds no play. */
        val since: Long?,
        /** Counted listens of each song shown, by video ID. */
        val listens: Map<String, Int>,
    )

    /**
     * Favourites listened to at most [FEW_LISTENS] times since the listening log began, the least
     * listened first and otherwise in the favourites' order. With nothing in the log, the favourites
     * that aren't among the history's songs.
     */
    fun forgottenFavourites(liked: List<Track>, events: List<ListenEvent>, history: List<Track>): Forgotten {
        val since = events.minOfOrNull { it.date }
            ?: return Forgotten(liked.filter { favourite -> history.none { it.videoId == favourite.videoId } }, null, emptyMap())
        val listens = HashMap<String, Int>()
        for (event in events) if (ListenHistory.counts(event)) listens[event.videoId] = (listens[event.videoId] ?: 0) + 1
        val few = liked.withIndex()
            .map { (position, track) -> Triple(position, track, listens[track.videoId] ?: 0) }
            .filter { it.third <= FEW_LISTENS }
            .sortedWith(compareBy<Triple<Int, Track, Int>> { it.third }.thenBy { it.first })
        return Forgotten(few.map { it.second }, since, few.associate { it.second.videoId to it.third })
    }
}
