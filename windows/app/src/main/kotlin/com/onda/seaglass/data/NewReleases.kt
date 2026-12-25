package com.onda.seaglass.data

import com.onda.seaglass.core.Log
import com.onda.seaglass.core.Paths
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.ArtistPage
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * "Nuove uscite" (Settings › Windows, off until the user turns it on), as on the iPhone and Android: once a
 * day, while Seaglass runs, the pages of the artists listened to most are read from YouTube Music, and an
 * album or single that wasn't there the time before becomes a notification. Nothing about it leaves the
 * computer but those page requests.
 */
object NewReleases {
    data class Release(val id: String, val title: String, val artistId: String, val artist: String)

    private const val DAY = 24 * 3_600_000L
    /** The artists whose pages are read each day. */
    private const val MOST_ARTISTS = 12
    /** The most notifications of one day. */
    private const val MOST_NEWS = 4
    /** A click this long after a notification is about something else. */
    private const val CLICK_WITHIN = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val file by lazy { File(Paths.data, "known-releases.json") }

    /** Shows a notification (title, text); set by the notification area's icon while it's there. */
    @Volatile var notify: ((String, String) -> Unit)? = null
    @Volatile private var shown: Pair<Release, Long>? = null

    /** At launch, and when the setting changes: one look a day, a single wait in between. */
    fun start() {
        job?.cancel()
        if (!Prefs.newReleases.value) return
        job = scope.launch {
            // Launch has other things to load first.
            delay(60_000)
            while (true) {
                val last = Prefs.newReleasesChecked.value.toLong()
                val wait = last + DAY - System.currentTimeMillis()
                if (wait > 0) delay(minOf(wait, DAY))
                Prefs.newReleasesChecked.value = System.currentTimeMillis().toDouble()
                try {
                    check()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.warn("New releases: the daily look failed", error)
                }
            }
        }
    }

    private suspend fun check() {
        val found = LinkedHashMap<String, List<Release>>()
        // One page after the other: it isn't urgent, and YouTube isn't hurried.
        for ((id, name) in artists(HiddenArtists.keep(Library.history.value), HiddenArtists.keep(Library.liked.value), MOST_ARTISTS)) {
            found[id] = try {
                releases(InnerTube.artist(id), id, name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
        val (news, known) = compare(load(), found)
        save(known)
        for (release in news.take(MOST_NEWS)) {
            shown = release to System.currentTimeMillis()
            notify?.invoke(release.title, tr("Nuova uscita di %@", release.artist))
            // Windows shows one at a time.
            delay(8_000)
        }
    }

    /** The release a click on the notification just shown is about. */
    fun clicked(): Release? = shown?.takeIf { System.currentTimeMillis() - it.second < CLICK_WITHIN }?.first.also { shown = null }

    /** The artists of [history] and [liked] with the most songs there, by page ID with their names. */
    fun artists(history: List<Track>, liked: List<Track>, limit: Int): List<Pair<String, String>> {
        val counts = LinkedHashMap<String, Int>()
        val names = HashMap<String, String>()
        for (track in history + liked) {
            val id = track.artistId ?: continue
            counts[id] = (counts[id] ?: 0) + 1
            names.putIfAbsent(id, track.primaryArtist)
        }
        return counts.entries.sortedByDescending { it.value }.take(limit).map { it.key to names.getValue(it.key) }
    }

    /** The albums and singles on an artist's page. */
    fun releases(page: ArtistPage, artistId: String, artist: String): List<Release> =
        page.shelves.flatMap { it.items }.filter { it.kind == MusicItem.Kind.ALBUM && it.id.startsWith("MPREb") }
            .distinctBy { it.id }.map { Release(it.id, it.title, artistId, page.name.ifEmpty { artist }) }

    /**
     * What is new in [found] (releases by artist) against [known] (their IDs so far), and what is known
     * from now on. An artist looked at for the first time has nothing new: their whole page would be.
     */
    fun compare(known: Map<String, Set<String>>, found: Map<String, List<Release>>): Pair<List<Release>, Map<String, Set<String>>> {
        val news = mutableListOf<Release>()
        val after = LinkedHashMap(known)
        for ((artist, releases) in found) {
            if (releases.isEmpty()) continue
            val before = known[artist]
            if (before != null) news += releases.filter { it.id !in before }
            after[artist] = before.orEmpty() + releases.map { it.id }
        }
        // The same record on two artists' pages is one piece of news.
        return news.distinctBy { it.id } to after
    }

    private fun load(): Map<String, Set<String>> = runCatching {
        val json = JSONObject(file.readText())
        json.keys().asSequence().associateWith { artist ->
            val ids = json.getJSONArray(artist)
            (0 until ids.length()).mapTo(LinkedHashSet()) { ids.getString(it) } as Set<String>
        }
    }.getOrDefault(emptyMap())

    private fun save(known: Map<String, Set<String>>) {
        val json = JSONObject()
        known.forEach { (artist, ids) -> json.put(artist, JSONArray(ids)) }
        runCatching { file.writeText(json.toString()) }
    }
}
