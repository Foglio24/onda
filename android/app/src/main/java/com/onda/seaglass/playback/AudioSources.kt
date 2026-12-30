package com.onda.seaglass.playback

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.onda.seaglass.BuildConfig
import com.onda.seaglass.MainActivity
import com.onda.seaglass.R
import com.onda.seaglass.core.Http
import com.onda.seaglass.data.AudioQuality
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.Streams
import kotlinx.coroutines.runBlocking
import okhttp3.Call

/**
 * Songs play from `seaglass://<videoId>`: the link to the audio is looked up only when it's needed.
 * A song of the phone's own music (see [LocalMusic]) plays from its file in the media library.
 */
fun streamUri(videoId: String): Uri = LocalMusic.contentUri(videoId) ?: Uri.parse("seaglass://$videoId")

/** `seaglass://<videoId>` becomes the song's YouTube link at [quality] (on a loading thread), read in 1 MB ranges. */
@OptIn(UnstableApi::class)
internal fun youTubeDataSourceFactory(
    client: Call.Factory = Http.client,
    resolveUrl: suspend (String, AudioQuality?) -> String = { videoId, quality ->
        val stream = if (quality == null) Streams.resolve(videoId) else Streams.resolve(videoId, quality)
        stream.rendition.url
    },
    quality: () -> AudioQuality?,
): DataSource.Factory {
    val http = OkHttpDataSource.Factory(client).setUserAgent(Streams.USER_AGENT)
    val chunked = DataSource.Factory { ChunkedDataSource(http.createDataSource()) }
    return ResolvingDataSource.Factory(chunked) { spec: DataSpec ->
        val videoId = spec.uri.host
        if (spec.uri.scheme != "seaglass" || videoId == null) {
            spec
        } else {
            spec.withUri(Uri.parse(runBlocking { resolveUrl(videoId, quality()) }))
        }
    }
}

/** What downloads read: the song at the download quality. */
@OptIn(UnstableApi::class)
fun downloadDataSourceFactory(): DataSource.Factory = if (BuildConfig.SCREENSHOT_AUDIO) {
    ScreenshotAudio.source
} else youTubeDataSourceFactory {
    Prefs.downloadQuality.value.let { if (it == AudioQuality.MEDIUM) AudioQuality.LOW else it }
}

/**
 * Where the player reads audio: a downloaded song from the phone, any other from YouTube at the
 * streaming quality. A song still downloading streams, so two renditions never mix. The phone's own
 * music is read from its file.
 */
@OptIn(UnstableApi::class)
fun audioDataSourceFactory(): DataSource.Factory = audioDataSourceFactory(
    if (BuildConfig.SCREENSHOT_AUDIO) ScreenshotAudio.source else youTubeDataSourceFactory { null },
)

@OptIn(UnstableApi::class)
internal fun audioDataSourceFactory(streaming: DataSource.Factory): DataSource.Factory {
    val offline by lazy {
        CacheDataSource.Factory()
            .setCache(Downloads.cache)
            .setCacheKeyFactory { spec -> spec.key ?: spec.uri.host ?: spec.uri.toString() }
            .setCacheWriteDataSinkFactory(null)
            .setUpstreamDataSourceFactory(streaming)
    }
    return DataSource.Factory { SwitchingDataSource({ offline.createDataSource() }, streaming.createDataSource()) }
}

/** Opens each song from the phone when it's downloaded or the phone's own, otherwise from YouTube. */
@OptIn(UnstableApi::class)
private class SwitchingDataSource(makeOffline: () -> DataSource, private val streaming: DataSource) : DataSource {
    private val offline by lazy(makeOffline)
    /** The phone's own music: a file of the media library (`content://`). */
    private val phone by lazy { ContentDataSource(requireNotNull(LocalMusic.context) { "LocalMusic not initialised" }) }
    private val listeners = mutableListOf<TransferListener>()
    /** The phone's sources that have the listeners already (each is given them when first opened). */
    private val wired = mutableSetOf<DataSource>()
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        streaming.addTransferListener(transferListener)
        wired.forEach { it.addTransferListener(transferListener) }
    }

    override fun open(dataSpec: DataSpec): Long {
        val videoId = dataSpec.uri.host
        val downloaded = dataSpec.uri.scheme == "seaglass" && videoId != null && Downloads.isComplete(videoId)
        val source = when {
            dataSpec.uri.scheme == "content" -> wire(phone)
            downloaded -> wire(offline)
            else -> streaming
        }
        current = source
        return source.open(dataSpec)
    }

    private fun wire(source: DataSource): DataSource {
        if (wired.add(source)) listeners.forEach(source::addTransferListener)
        return source
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current!!.read(buffer, offset, length)

    override fun getUri(): Uri? = current?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

    override fun close() {
        current?.close()
        current = null
    }
}

/**
 * Runs the downloads in the background, with their progress in a notification.
 *
 * Media3 is given no notification and no channel: with a channel it looks the channel's name up as
 * a string resource, and with none given (0) that lookup threw and closed the app the moment the
 * first download started, on every phone. The service comes to the foreground itself instead, so
 * it can survive Android's refusals: in the background (a restart after the system closed the app,
 * which Samsung's phones do often) or past Android 15's daily time for downloads, the downloads go
 * on while the app is open and the service tries again on the next start.
 */
@OptIn(UnstableApi::class)
class SeaglassDownloadService : DownloadService(FOREGROUND_NOTIFICATION_ID_NONE) {
    private val helper by lazy { DownloadNotificationHelper(this, Downloads.CHANNEL) }
    private val handler = Handler(Looper.getMainLooper())
    private var inForeground = false
    /** Android refused the foreground: not asked again until the next start. */
    private var refused = false
    private val tick = Runnable { updateForeground() }
    private val listener = object : DownloadManager.Listener {
        override fun onInitialized(downloadManager: DownloadManager) = updateForeground()
        override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) = updateForeground()
        override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) = updateForeground()
        override fun onIdle(downloadManager: DownloadManager) = updateForeground()
        override fun onDownloadsPausedChanged(downloadManager: DownloadManager, downloadsPaused: Boolean) = updateForeground()
        override fun onWaitingForRequirementsChanged(downloadManager: DownloadManager, waitingForRequirements: Boolean) = updateForeground()
    }

    override fun getDownloadManager(): DownloadManager = Downloads.manager

    override fun onCreate() {
        super.onCreate()
        Downloads.manager.addListener(listener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refused = false
        val result = try {
            super.onStartCommand(intent, flags, startId)
        } catch (failure: IllegalStateException) {
            Log.w("Downloads", "The download service couldn't start", failure)
            stopSelf()
            return START_NOT_STICKY
        }
        updateForeground()
        return result
    }

    /** Android 15's daily time for downloads is up: out of the foreground (Media3 then stops the service). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        refused = true
        leaveForeground()
        super.onTimeout(startId, fgsType)
    }

    override fun onDestroy() {
        Downloads.manager.removeListener(listener)
        leaveForeground()
        super.onDestroy()
    }

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return helper.buildProgressNotification(this, R.drawable.ic_download, open, null, downloads, notMetRequirements)
    }

    /**
     * In the foreground, with the progress, while songs are downloading; out of it when they're done
     * or wait for a connection, so the waiting doesn't use up Android's time for downloads.
     */
    private fun updateForeground() {
        handler.removeCallbacks(tick)
        val manager = Downloads.manager
        val downloads = manager.currentDownloads
        val working = manager.isInitialized && !manager.downloadsPaused && !manager.isWaitingForRequirements &&
            downloads.any { it.state == Download.STATE_QUEUED || it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_RESTARTING }
        if (!working) {
            leaveForeground()
            return
        }
        val notification = getForegroundNotification(downloads, manager.notMetRequirements)
        if (inForeground) {
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
        } else if (!refused) {
            try {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                inForeground = true
            } catch (refusal: RuntimeException) {
                // ForegroundServiceStartNotAllowedException, or a time limit: the downloads go on while the app is open.
                Log.w("Downloads", "Android didn't let the downloads come to the foreground", refusal)
                refused = true
            }
        }
        if (inForeground) handler.postDelayed(tick, PROGRESS_INTERVAL)
    }

    private fun leaveForeground() {
        handler.removeCallbacks(tick)
        if (!inForeground) return
        inForeground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private companion object {
        const val NOTIFICATION_ID = 2
        const val PROGRESS_INTERVAL = 1_000L
    }
}
