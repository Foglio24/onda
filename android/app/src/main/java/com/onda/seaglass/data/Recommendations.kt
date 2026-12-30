package com.onda.seaglass.data

import android.content.Context
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.uniqued
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** A mood of the Home: YouTube Music searches, one a day. */
data class Mood(val title: String, val queries: List<String>, val tint: Long)

/**
 * The Home's daily recommendations, as on the iPhone: the user's taste (TasteProfile) meets YouTube
 * Music's radios. Daily mixes, "Scelti per te" and moods change once a day and stay put during it;
 * pulling the Home down draws new picks.
 */
object Recommendations {
    private lateinit var picksFile: File

    fun init(context: Context) {
        picksFile = File(context.filesDir, "quick-picks.json")
    }

    val today: Long get() = LocalDate.now().toEpochDay()

    /** The iPhone's moods, with its colours (dark mode). */
    val moods: List<Mood>
        get() = listOf(
            Mood(tr("Relax"), listOf("chill relax songs", "acoustic chill", "chill pop", "soft rock chill", "lofi chill beats"), 0xFF66D4CF),
            Mood(tr("Concentrazione"), listOf("lofi focus study", "deep focus instrumental", "piano focus", "ambient study music", "chillhop study"), 0xFF5E5CE6),
            Mood(tr("Allenamento"), listOf("workout gym motivation songs", "running songs", "hip hop workout", "edm workout", "rock workout"), 0xFFFF9F0A),
            Mood(tr("Festa"), listOf("party dance hits", "dance pop party", "reggaeton party", "house party hits", "2000s party songs"), 0xFFFF375F),
            Mood(tr("Malinconia"), listOf("sad songs", "sad pop ballads", "heartbreak songs", "sad indie", "acoustic sad songs"), 0xFF0A84FF),
            Mood(tr("Energia"), listOf("upbeat energetic songs", "feel good songs", "happy upbeat pop", "good vibes songs", "summer hits"), 0xFFFFD60A),
            Mood(tr("Italiana"), listOf("hit italiane", "pop italiano", "rap italiano", "cantautori italiani", "indie italiano"), 0xFF30D158),
            Mood(tr("Anni '80"), listOf("80s hits", "80s synthpop", "80s rock anthems", "italo disco", "80s dance hits"), 0xFFBF5AF2),
        )

    private var cachedProfile: Pair<String, TasteProfile>? = null

    /** Worked out again only when the day, the log or the library changes. Main thread. */
    val profile: TasteProfile
        get() {
            val events = ListeningLog.events.value
            val history = Library.history.value
            val liked = Library.liked.value
            val playlists = Library.playlists.value
            val downloads = Downloads.items.value.values.filter { it.isComplete }.sortedByDescending { it.started }.map { it.track }
            val hidden = HiddenArtists.names.value
            // (A podcast's episodes say nothing of the music one likes.)
            fun songs(tracks: List<com.onda.seaglass.model.Track>) = HiddenArtists.keep(tracks.filterNot { it.isPodcastEpisode })
            val key = listOf(
                today, events.size, events.lastOrNull()?.let { "${it.videoId}${it.skipped}" }, history.firstOrNull()?.videoId, history.size,
                liked.firstOrNull()?.videoId, liked.size, downloads.size, playlists.sumOf { it.tracks.size },
                hidden.joinToString("\n"),
            ).joinToString("|")
            cachedProfile?.let { (cachedKey, profile) -> if (cachedKey == key) return profile }
            // Artists the user doesn't want suggested count for nothing: no mixes, seeds or favourites of theirs.
            val profile = TasteProfile(
                events.filterNot { HiddenArtists.isHidden(it.artist) }, songs(history), songs(liked), playlists.map { songs(it.tracks) }, songs(downloads),
            )
            cachedProfile = key to profile
            return profile
        }

    /** The day's mixes, one per artist the user likes (see DailyMixPlanner). Main thread. */
    fun dailyMixes(): List<DailyMix> = DailyMixPlanner.plan(profile, today)

    /** A mix's songs: the radios of its seeds, with the artist's favourites mixed in. Main thread. */
    suspend fun tracks(mix: DailyMix): List<Track> {
        val profile = this.profile
        val radios = radios(mix.seeds)
        if (radios.none { it.isNotEmpty() }) throw NotFoundException()
        val favourites = profile.artists.firstOrNull { it.name == mix.artist }?.tracks ?: mix.seeds
        return RecommendationMixer.dailyMix(radios, suitable(favourites.take(20)), profile, today, mix.artist)
    }

    /** Today's "Scelti per te", worked out once a day and kept; [refresh] draws new ones. Main thread. */
    suspend fun quickPicks(refresh: Boolean): List<Track> {
        val day = today
        val profile = this.profile
        val saved = withContext(Dispatchers.IO) { runCatching { JSONObject(picksFile.readText()) }.getOrNull() }
        val savedTracks = HiddenArtists.keep(Track.listFromJson(saved?.optJSONArray("tracks")))
        if (!refresh && saved?.optLong("day") == day && savedTracks.isNotEmpty() &&
            (saved.optBoolean("personal") || profile.favourites.isEmpty())
        ) {
            return savedTracks
        }
        val salt = if (refresh) java.util.UUID.randomUUID().toString() else "daily"
        val seeds = RecommendationMixer.pickSeeds(profile, day, salt)
        val tracks = if (seeds.isEmpty()) {
            // Nothing to go on yet: the day's hits.
            val queries = listOf("top hits", "hit del momento", "viral hits", "new music friday", "top 50 italia")
            val query = queries[DailyRandom(day, "hits|$salt").nextInt(queries.size)]
            suitable(runCatching { InnerTube.searchSongs(query) }.getOrDefault(emptyList())).take(20)
        } else {
            RecommendationMixer.quickPicks(radios(seeds), seeds, profile, day, salt)
        }
        if (tracks.isEmpty()) return savedTracks
        withContext(Dispatchers.IO) {
            runCatching {
                picksFile.writeText(
                    JSONObject().put("day", day).put("personal", seeds.isNotEmpty()).put("tracks", Track.listToJson(tracks)).toString(),
                )
            }
        }
        return tracks
    }

    /**
     * A mood's songs: one of its searches (a different one each day), with the radios of the top
     * results, without songs skipped twice lately, shuffled for the day. Main thread.
     */
    suspend fun moodTracks(mood: Mood): List<Track> {
        val random = DailyRandom(today, "mood|${mood.queries.first()}")
        val query = mood.queries[random.nextInt(mood.queries.size)]
        val found = suitable(InnerTube.searchSongs(query))
        if (found.isEmpty()) throw NotFoundException()
        val radios = radios(found.take(3))
        val profile = this.profile
        return random.shuffled((listOf(found) + radios).flatten().uniqued().filter { !profile.isDisliked(it) }).take(60)
    }

    /** The seeds' radios, fetched at the same time; a radio that fails is left out. */
    private suspend fun radios(seeds: List<Track>): List<List<Track>> = coroutineScope {
        // The phone's own songs aren't on YouTube: they have no radio.
        seeds.filterNot { LocalMusic.isLocal(it.videoId) }
            .map { seed -> async { runCatching { InnerTube.radio(seed.videoId) }.getOrDefault(emptyList()) } }
            .awaitAll().map(::suitable)
    }

    /** What of [tracks] may be suggested: no artist the user hid, no hour-long compilations. */
    fun suitable(tracks: List<Track>): List<Track> = HiddenArtists.keep(withoutLongMixes(tracks))

    /** Drops hour-long compilations uploaded as "songs", unless the user turned the filter off. */
    private fun withoutLongMixes(tracks: List<Track>): List<Track> =
        if (!Prefs.skipLongMixes.value) tracks else tracks.filter { (it.duration ?: 0.0) <= Prefs.LONG_MIX_THRESHOLD }
}
