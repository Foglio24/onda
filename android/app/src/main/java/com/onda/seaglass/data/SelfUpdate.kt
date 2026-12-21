package com.onda.seaglass.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.IntentCompat
import com.onda.seaglass.BuildConfig
import com.onda.seaglass.MainActivity
import com.onda.seaglass.R
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.HttpException
import com.onda.seaglass.core.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Seaglass installs its own new versions, as the Mac app does: it downloads the release's APK from
 * GitHub, checks it (size and SHA-256 as GitHub lists them, Seaglass's package, a higher version, the
 * installed app's signing certificate) and hands it to Android's package installer.
 *
 * Android asks the user to confirm the first update installed this way; after that Seaglass is the
 * app's installer and, from Android 12, its updates go in without a question. With "Installa in
 * automatico" that happens in the background, on Wi-Fi, and never while music plays, a download runs
 * or the app is on screen: like the Mac, which installs when nothing plays or when you quit.
 *
 * A background job looks for a new version twice a day (and when the app opens, if it hasn't for a
 * few hours) and, with "Avvisami", only posts a notification.
 */
object SelfUpdate {
    sealed interface Status {
        data object Idle : Status
        data class Downloading(val fraction: Float) : Status
        data object Verifying : Status
        data object Installing : Status
        data class Failed(val message: String) : Status
    }

    /** Why an update was refused; the message is the user's. */
    class Refused(message: String) : Exception(message)

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status

    /** MainActivity on screen: an update never closes the app under the user's eyes. */
    @Volatile var appVisible = false

    /** Music playing or about to (PlaybackService): an update waits for it to stop. */
    @Volatile var playing = false

    const val CHANNEL = "updates"
    const val EXTRA_OPEN = "openUpdates"
    const val EXTRA_INSTALL = "installUpdate"
    private const val EXTRA_VERSION = "version"
    private const val CHECK_JOB = 7301
    private const val CHECK_NOW_JOB = 7302
    private const val INSTALL_JOB = 7303
    private const val NOTIFICATION = 7310
    private const val KEY_LAST_CHECK = "updates.lastCheck"
    private const val KEY_NOTIFIED = "updates.notified"
    private const val KEY_READY = "updates.ready"
    private const val KEY_INSTALLING = "updates.installing"
    private const val KEY_ASKED_NOTIFICATIONS = "updates.askedNotifications"

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var working: Job? = null
    /**
     * One at a time with the downloaded file: the check at launch downloads in the background while the
     * user may tap "Installa", and each deleted the other's half-written APK and called it invalid.
     */
    private val files = Mutex()
    /** Waiting for the user to allow "Installa app sconosciute" for Seaglass, to carry on when they're back. */
    private var waitingForPermission: Updates.Release? = null

    private val prefs get() = appContext.getSharedPreferences("seaglass", Context.MODE_PRIVATE)

    fun init(context: Context) {
        appContext = context.applicationContext
        appContext.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(NotificationChannel(CHANNEL, tr("Aggiornamenti"), NotificationManager.IMPORTANCE_DEFAULT))
        val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(CHECK_JOB) == null) {
            val job = JobInfo.Builder(CHECK_JOB, ComponentName(appContext, UpdateJobService::class.java))
                .setPeriodic(TimeUnit.HOURS.toMillis(12), TimeUnit.HOURS.toMillis(3))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(job) }
        }
    }

    // MARK: The app

    /** MainActivity's start: looks for a new version if it hasn't for six hours, as the iPhone app does at launch. */
    fun appOpened() {
        appVisible = true
        if (System.currentTimeMillis() - prefs.getLong(KEY_LAST_CHECK, 0) < TimeUnit.HOURS.toMillis(6)) return
        schedule(CHECK_NOW_JOB, delayMs = 0, network = true)
    }

    /** MainActivity's stop: an update that was waiting for the app to leave the screen goes in a minute later. */
    fun appClosed() {
        appVisible = false
        if (mode == Updates.Mode.INSTALL && readyVersion() != null) schedule(INSTALL_JOB, delayMs = 60_000, network = false)
    }

    /** PlaybackService going away: as [appClosed]. */
    fun playbackEnded() {
        playing = false
        if (mode == Updates.Mode.INSTALL && readyVersion() != null) schedule(INSTALL_JOB, delayMs = 60_000, network = false)
    }

    /** Android 13 asks before an app posts notifications: once, so the new versions can be announced. */
    fun shouldAskForNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < 33 || NotificationManagerCompat.from(appContext).areNotificationsEnabled()) return false
        if (prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)) return false
        prefs.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
        return true
    }

    val mode: Updates.Mode get() = Prefs.updateMode.value

    /** Whether Android lets Seaglass install apps (Impostazioni › App › Seaglass › Installa app sconosciute). */
    fun canInstall(): Boolean = appContext.packageManager.canRequestPackageInstalls()

    /** The system page where the user allows that; Seaglass carries on with [release] when they come back. */
    fun permissionPage(release: Updates.Release?): Intent {
        waitingForPermission = release
        return Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}"))
    }

    /** MainActivity's resume: back from allowing installs, the update the user asked for goes on. */
    fun resumed() {
        val release = waitingForPermission ?: return
        if (!canInstall()) return
        waitingForPermission = null
        installNow(release)
    }

    /**
     * "Installa", or the notification's tap: downloads [release] if needed (or the one already
     * downloaded, when [release] is null) and installs it with the app on screen, where Android can
     * ask for confirmation.
     */
    fun installNow(release: Updates.Release?) {
        if (working?.isActive == true) return
        working = scope.launch {
            try {
                val target = release ?: runCatching { Updates.latest() }.getOrNull()?.takeIf(Updates::isNewer)
                val file = when {
                    target != null -> prepare(target)
                    else -> readyFile() ?: run { _status.value = Status.Idle; return@launch }
                }
                val version = target?.version ?: readyVersion() ?: return@launch
                _status.value = Status.Installing
                install(file, version)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refused: Refused) {
                _status.value = Status.Failed(refused.message.orEmpty())
            } catch (error: Exception) {
                android.util.Log.w("SelfUpdate", "The update failed", error)
                _status.value = Status.Failed(tr("Installazione non riuscita."))
            }
        }
    }

    // MARK: Downloading and checking

    private fun folder() = File(appContext.cacheDir, "updates")
    private fun apkFile(version: String) = File(folder(), "Seaglass-$version.apk")

    /** The version downloaded and checked, waiting to be installed, if it's still newer than this one. */
    private fun readyVersion(): String? = runCatching { JSONObject(prefs.getString(KEY_READY, null) ?: return null) }.getOrNull()
        ?.optString("version")?.takeIf { it.isNotEmpty() && Updates.compare(it, BuildConfig.VERSION_NAME) > 0 && apkFile(it).isFile }

    /** That version's file, checked again before it's installed. */
    private suspend fun readyFile(): File? = files.withLock { checkedReadyFile() }

    /** [readyFile] for who already holds [files]. */
    private suspend fun checkedReadyFile(): File? = withContext(Dispatchers.IO) {
        val json = runCatching { JSONObject(prefs.getString(KEY_READY, null) ?: return@withContext null) }.getOrNull() ?: return@withContext null
        val version = readyVersion() ?: return@withContext null
        val file = apkFile(version)
        val digest = json.optString("digest")
        val checked = runCatching {
            if (sha256(file) != digest) throw Refused(tr("Questo aggiornamento non è valido: non è stato installato."))
            checkPackage(file, version)
        }
        if (checked.isFailure) {
            file.delete()
            prefs.edit().remove(KEY_READY).apply()
            return@withContext null
        }
        file
    }

    /** Downloads [release]'s APK (unless it's already here) and checks it. */
    private suspend fun prepare(release: Updates.Release): File = files.withLock { downloadAndCheck(release) }

    private suspend fun downloadAndCheck(release: Updates.Release): File = withContext(Dispatchers.IO) {
        val url = release.apkUrl
        val size = release.apkSize
        if (!release.installable || url == null || size == null) throw Refused(tr("Questo aggiornamento non è valido: non è stato installato."))
        val file = apkFile(release.version)
        if (file.isFile && readyVersion() == release.version) checkedReadyFile()?.let { return@withContext it }
        val folder = folder()
        folder.listFiles()?.forEach { it.delete() }
        folder.mkdirs()
        val partial = File(folder, "${file.name}.part")
        try {
            _status.value = Status.Downloading(0f)
            download(url, partial, size)
            _status.value = Status.Verifying
            if (partial.length() != size || sha256(partial) != release.apkDigest) {
                throw Refused(tr("Questo aggiornamento non è valido: non è stato installato."))
            }
            if (!partial.renameTo(file)) throw java.io.IOException("Couldn't keep the update")
            checkPackage(file, release.version)
        } catch (error: Throwable) {
            partial.delete()
            file.delete()
            throw error
        }
        prefs.edit().putString(KEY_READY, JSONObject().put("version", release.version).put("digest", release.apkDigest).toString()).apply()
        file
    }

    private suspend fun download(url: String, into: File, size: Long) {
        val job = currentCoroutineContext()[Job]
        val request = Request.Builder().url(url).build()
        Http.send(request) { response ->
            if (!response.isSuccessful) throw HttpException(response.code)
            response.body.byteStream().use { input ->
                into.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    var shown = -1
                    while (true) {
                        if (job?.isActive == false) throw CancellationException()
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        // A file bigger than GitHub said isn't the release's: stop before filling the disk.
                        if (total > size) throw Refused(tr("Questo aggiornamento non è valido: non è stato installato."))
                        output.write(buffer, 0, read)
                        val percent = (total * 100 / size).toInt()
                        if (percent != shown) {
                            shown = percent
                            _status.value = Status.Downloading(percent / 100f)
                        }
                    }
                }
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * The APK is Seaglass, of [version], newer than the installed app and signed with its certificate.
     * Android's installer refuses another signer anyway: this check is there to say why, before the download is used.
     */
    private fun checkPackage(file: File, version: String) {
        val manager = appContext.packageManager
        val archive = archiveInfo(manager, file) ?: throw Refused(tr("Questo aggiornamento non è valido: non è stato installato."))
        val installed = installedInfo(manager)
        if (archive.packageName != appContext.packageName || archive.versionName != version ||
            archive.longVersionCode <= installed.longVersionCode
        ) {
            throw Refused(tr("Questo aggiornamento non è valido: non è stato installato."))
        }
        val theirs = signers(archive) ?: return
        val ours = signers(installed) ?: return
        if (!Updates.signersMatch(ours, theirs)) throw Refused(SIGNATURE_MESSAGE)
    }

    private val SIGNATURE_MESSAGE get() = tr("Questa versione è firmata in modo diverso da quella installata. Disinstalla Seaglass una volta e installa la nuova versione dal browser: poi gli aggiornamenti si installeranno da soli.")

    @Suppress("DEPRECATION")
    private fun archiveInfo(manager: PackageManager, file: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= 33) {
            manager.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            manager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    @Suppress("DEPRECATION")
    private fun installedInfo(manager: PackageManager): PackageInfo =
        if (Build.VERSION.SDK_INT >= 33) {
            manager.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            manager.getPackageInfo(appContext.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    /** The SHA-256 of each certificate: the signers, with a rotated key's history when there's one signer. */
    private fun signers(info: PackageInfo): Set<String>? {
        val signing = info.signingInfo ?: return null
        val certificates = (if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory) ?: return null
        return certificates.map { certificate ->
            MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet().takeIf { it.isNotEmpty() }
    }

    // MARK: Installing

    private suspend fun install(file: File, version: String) = withContext(Dispatchers.IO) {
        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appContext.packageName)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            // Once Seaglass installed the app itself, Android 12 and later update it without asking.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("Seaglass.apk", 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output, 64 * 1024) }
                    session.fsync(output)
                }
                prefs.edit().putString(KEY_INSTALLING, version).commit()
                val status = Intent(appContext, UpdateStatusReceiver::class.java).setPackage(appContext.packageName).putExtra(EXTRA_VERSION, version)
                // Mutable: the installer adds the result to it. It's explicit, to this app's own receiver.
                val pending = PendingIntent.getBroadcast(appContext, id, status, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                session.commit(pending.intentSender)
            }
        } catch (error: Exception) {
            runCatching { installer.abandonSession(id) }
            throw error
        }
    }

    /** Whether Android will install without asking: Seaglass installed the app last, on Android 12 or later. */
    private fun installsQuietly(): Boolean {
        if (Build.VERSION.SDK_INT < 31 || !canInstall()) return false
        val source = runCatching { appContext.packageManager.getInstallSourceInfo(appContext.packageName) }.getOrNull() ?: return false
        val owner = if (Build.VERSION.SDK_INT >= 34) source.updateOwnerPackageName else null
        return source.installingPackageName == appContext.packageName && (owner == null || owner == appContext.packageName)
    }

    /** Music, a download or the app on screen: an automatic update waits. */
    private fun busy(): Boolean = appVisible || playing || Downloads.items.value.values.any { it.isActive }

    /** The installer's answer, from [UpdateStatusReceiver]. */
    internal fun installerAnswered(context: Context, intent: Intent) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
        val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                if (appVisible) {
                    _status.value = Status.Idle
                    runCatching { appContext.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { notify(version, tr("Pronta da installare: tocca per aggiornare."), confirmIntent = confirm) }
                } else {
                    notify(version, tr("Pronta da installare: tocca per aggiornare."), confirmIntent = confirm)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> _status.value = Status.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> _status.value = Status.Idle
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                prefs.edit().remove(KEY_INSTALLING).apply()
                _status.value = Status.Failed(SIGNATURE_MESSAGE)
            }
            else -> {
                prefs.edit().remove(KEY_INSTALLING).apply()
                _status.value = Status.Failed(tr("Installazione non riuscita."))
            }
        }
    }

    /** The new version's first start, after Android replaced the app ([UpdatedReceiver]). */
    internal fun replaced(context: Context) {
        if (!::appContext.isInitialized) appContext = context.applicationContext
        folder().listFiles()?.forEach { it.delete() }
        val installed = prefs.getString(KEY_INSTALLING, null)
        prefs.edit().remove(KEY_INSTALLING).remove(KEY_READY).apply()
        if (installed == BuildConfig.VERSION_NAME) {
            notify(installed, tr("Aggiornamento installato: tocca per aprire Seaglass."), open = false)
        } else {
            // Installed some other way (the browser): what said a new version was out no longer applies.
            dismissNotification()
        }
    }

    // MARK: In the background

    /** The background job: looks for a new version ([check]) and installs one that's ready, when nothing is in the way. */
    internal suspend fun background(check: Boolean) {
        if (check) {
            prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
            val release = Updates.latest()
            if (release == null || !Updates.isNewer(release)) {
                files.withLock {
                    withContext(Dispatchers.IO) { folder().listFiles()?.forEach { it.delete() } }
                    prefs.edit().remove(KEY_READY).apply()
                }
                return
            }
            // On mobile data the APK waits for the user's tap, as songs wait for the download settings.
            val metered = appContext.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
            if (mode == Updates.Mode.NOTIFY || !release.installable || metered) {
                if (readyVersion() != release.version) {
                    notifyOnce(release.version, tr("Tocca per vedere le novità e installarla."), install = false)
                    return
                }
            } else {
                try {
                    prepare(release)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.w("SelfUpdate", "The update couldn't be downloaded", error)
                    notifyOnce(release.version, tr("Tocca per vedere le novità e installarla."), install = false)
                    return
                } finally {
                    // Only its own progress: the user's tap may be installing by now.
                    if (_status.value is Status.Downloading || _status.value == Status.Verifying) _status.value = Status.Idle
                }
            }
        }
        if (mode != Updates.Mode.INSTALL) return
        val version = readyVersion() ?: return
        when {
            !installsQuietly() -> notifyOnce(version, tr("Pronta da installare: tocca per aggiornare."), install = true)
            busy() -> schedule(INSTALL_JOB, delayMs = TimeUnit.HOURS.toMillis(1), network = false)
            else -> {
                val file = readyFile() ?: return
                install(file, version)
            }
        }
    }

    private fun schedule(id: Int, delayMs: Long, network: Boolean) {
        val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return
        val job = JobInfo.Builder(id, ComponentName(appContext, UpdateJobService::class.java))
            .setMinimumLatency(delayMs)
            .apply { if (network) setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY) }
            .build()
        runCatching { scheduler.schedule(job) }
    }

    internal fun isCheck(jobId: Int) = jobId == CHECK_JOB || jobId == CHECK_NOW_JOB

    // MARK: Notifications

    /** A notification per version and kind, not again at every check. */
    private fun notifyOnce(version: String, text: String, install: Boolean) {
        val key = "$version/${if (install) "ready" else "available"}"
        if (prefs.getString(KEY_NOTIFIED, null) == key) return
        prefs.edit().putString(KEY_NOTIFIED, key).apply()
        notify(version, text, install = install)
    }

    private fun notify(version: String, text: String, install: Boolean = false, open: Boolean = true, confirmIntent: Intent? = null) {
        val tap = when {
            // Android's own "update this app?" page, started from the notification.
            confirmIntent != null -> PendingIntent.getActivity(
                appContext, 2, Intent(confirmIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            else -> PendingIntent.getActivity(
                appContext, if (install) 1 else 0,
                Intent(appContext, MainActivity::class.java)
                    .putExtra(EXTRA_OPEN, open)
                    .putExtra(EXTRA_INSTALL, install)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val notification = NotificationCompat.Builder(appContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(tr("Seaglass %@", version))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(appContext).notify(NOTIFICATION, notification) }
    }

    internal fun dismissNotification() {
        runCatching { NotificationManagerCompat.from(appContext).cancel(NOTIFICATION) }
    }
}

/** Runs [SelfUpdate.background]: the twice-daily check, the check at launch, and an install that waited. */
class UpdateJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                SelfUpdate.background(check = SelfUpdate.isCheck(params.jobId))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("SelfUpdate", "The update check failed", error)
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

/** The package installer's answer to an update Seaglass handed it. */
class UpdateStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = SelfUpdate.installerAnswered(context, intent)
}

/** Android's word that the app was just updated: the downloaded file goes, and the user hears it went in. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) SelfUpdate.replaced(context)
    }
}
