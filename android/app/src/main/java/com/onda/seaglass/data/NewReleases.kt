package com.onda.seaglass.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.onda.seaglass.MainActivity
import com.onda.seaglass.R
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.ArtistPage
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * "Nuove uscite" (Impostazioni › Riproduzione, off until the user turns it on): once a day the pages of
 * the artists listened to most are read from YouTube Music, and an album or single that wasn't there the
 * time before becomes a notification. Nothing about it leaves the phone but those page requests.
 */
object NewReleases {
    data class Release(val id: String, val title: String, val artistId: String, val artist: String)

    private const val CHANNEL = "releases"
    private const val JOB = 7301
    /** The artists whose pages are read each day. */
    private const val MOST_ARTISTS = 12
    /** The most notifications of one day. */
    private const val MOST_NEWS = 4

    private lateinit var appContext: Context
    private val file get() = File(appContext.filesDir, "known-releases.json")

    fun init(context: Context) {
        appContext = context.applicationContext
        appContext.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(NotificationChannel(CHANNEL, tr("Nuove uscite"), NotificationManager.IMPORTANCE_DEFAULT))
        schedule()
    }

    /** Turned on or off in the settings. */
    fun set(on: Boolean) {
        Prefs.newReleases.set(on)
        schedule()
    }

    private fun schedule() {
        val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return
        if (!Prefs.newReleases.value) return scheduler.cancel(JOB)
        if (scheduler.getPendingJob(JOB) != null) return
        val job = JobInfo.Builder(JOB, ComponentName(appContext, NewReleasesJobService::class.java))
            .setPeriodic(TimeUnit.HOURS.toMillis(24), TimeUnit.HOURS.toMillis(6))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build()
        runCatching { scheduler.schedule(job) }
    }

    // MARK: The daily look

    suspend fun check() {
        if (!Prefs.newReleases.value) return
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
        news.take(MOST_NEWS).forEach(::notify)
    }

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

    private fun notify(release: Release) {
        val manager = NotificationManagerCompat.from(appContext)
        if (!manager.areNotificationsEnabled()) return
        // The album's own page, by its YouTube Music link, as if it had been tapped.
        val open = Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/browse/${release.id}"), appContext, MainActivity::class.java)
        val notification = NotificationCompat.Builder(appContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(release.title)
            .setContentText(tr("Nuova uscita di %@", release.artist))
            .setContentIntent(
                PendingIntent.getActivity(appContext, release.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(release.id, JOB, notification)
        } catch (refused: SecurityException) {
            android.util.Log.w("NewReleases", "Notifications aren't allowed", refused)
        }
    }
}

/** Runs [NewReleases.check] once a day. */
class NewReleasesJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                NewReleases.check()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("NewReleases", "The daily look failed", error)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.coroutineContext.cancelChildren()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
