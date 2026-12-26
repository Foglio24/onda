package com.onda.seaglass.cast

import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.CastStatusCodes
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.data.Streams
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.room.ListenTogether
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The music on a Google Cast device (a Chromecast, a television, a speaker), through Google's own library: the devices
 * on the network, the one it's heard from and its volume. The app stays the remote: [CastDeck] takes the place of the
 * phone's own player in [com.onda.seaglass.playback.PlaybackService]. Everything on the main thread.
 *
 * Google's library is started only once the list of devices is opened: it sends Google anonymous statistics about Cast
 * that can't be turned off, so whoever doesn't use Cast sends none.
 */
@OptIn(UnstableApi::class)
object GoogleCast {
    private const val TAG = "GoogleCast"

    data class Place(val id: String, val name: String, val kind: Kind = Kind.SCREEN, val volumeFixed: Boolean = false)

    enum class Kind { SCREEN, SPEAKER, GROUP }

    data class State(
        /** Those that answered since the list was opened. */
        val places: List<Place> = emptyList(),
        val connecting: Place? = null,
        /** Where the music is heard; null: here. */
        val place: Place? = null,
        /** Its own volume, once it has said it. */
        val volume: Double? = null,
    )

    /** The service with the phone's own player, which gives way to the device's and comes back. */
    interface Host {
        val playing: Boolean
        fun castTo(deck: CastDeck, playing: Boolean)
        /** [goesOn]: the music goes on from the phone; otherwise it waits, paused. */
        fun castBack(goesOn: Boolean)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Short messages for whichever screen is open. */
    val notices: SharedFlow<String> = _notices

    fun say(message: String) {
        _notices.tryEmit(message)
    }

    private var host: Host? = null
    private var deck: CastDeck? = null

    /** The music is heard from a device. */
    val inUse: Boolean get() = deck != null

    fun attach(host: Host) {
        this.host = host
    }

    /** The player ends, and with it what it plays on a device. */
    fun detach() {
        cancel()
        val wasThere = deck != null
        host = null
        deck = null
        leave()
        if (wasThere) google?.sessionManager?.endCurrentSession(true)
    }

    /** True, and says so, for what a device that only plays files can't do. */
    fun forbids(): Boolean {
        if (inUse) _notices.tryEmit(tr("Non disponibile su un dispositivo Google Cast."))
        return inUse
    }

    // MARK: The devices

    private var available: Boolean? = null

    /** False on phones without Google Play services: there's no Cast there. */
    fun isAvailable(context: Context): Boolean = available ?: runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context.applicationContext) == ConnectionResult.SUCCESS
    }.getOrDefault(false).also { available = it }

    private var google: CastContext? = null
    private var router: MediaRouter? = null
    private var isLooking = false

    /** The list is open, or closed: only while it's open does the app look for devices. */
    fun look(context: Context, open: Boolean) {
        if (isLooking == open || !isAvailable(context)) return
        isLooking = open
        if (!open) {
            router?.removeCallback(Routes)
            return
        }
        google?.let { return watch(context, it) }
        CastContext.getSharedInstance(context.applicationContext, Dispatchers.IO.asExecutor())
            .addOnSuccessListener {
                if (google == null) {
                    google = it
                    it.sessionManager.addSessionManagerListener(Sessions, CastSession::class.java)
                }
                if (isLooking) watch(context, it)
            }
            .addOnFailureListener { Log.w(TAG, "Google's library didn't start (${it.javaClass.simpleName})") }
    }

    private fun watch(context: Context, cast: CastContext) {
        val selector = cast.mergedSelector ?: return
        val router = MediaRouter.getInstance(context.applicationContext).also { this.router = it }
        router.removeCallback(Routes)
        router.addCallback(selector, Routes, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
        list()
    }

    private object Routes : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = list()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = list()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = list()
    }

    private fun routes(): List<MediaRouter.RouteInfo> {
        val selector = google?.mergedSelector ?: return emptyList()
        return router?.routes.orEmpty().filter { !it.isDefaultOrBluetooth && it.isEnabled && it.matchesSelector(selector) }
    }

    private fun list() {
        val found = routes().map {
            Place(
                it.id, it.name,
                when (it.deviceType) {
                    MediaRouter.RouteInfo.DEVICE_TYPE_GROUP -> Kind.GROUP
                    MediaRouter.RouteInfo.DEVICE_TYPE_REMOTE_SPEAKER -> Kind.SPEAKER
                    else -> Kind.SCREEN
                },
                volumeFixed = it.volumeHandling == MediaRouter.RouteInfo.PLAYBACK_VOLUME_FIXED,
            )
        }
        // (The one in use stays in it, whether it answers or not.)
        _state.value = _state.value.run {
            val kept = listOfNotNull(place, connecting).filter { here -> found.none { it.id == here.id } }
            copy(places = (found + kept).distinctBy { it.id }.sortedBy { it.name.lowercase() })
        }
    }

    // MARK: The connection

    private var session: CastSession? = null
    private var station: CastStation? = null
    /** Going from one device to another: the music plays on once it's there. */
    private var goesOn = false
    private var starting: Job? = null

    fun connect(place: Place) {
        if (place.id == _state.value.place?.id || place.id == _state.value.connecting?.id) return
        // A room and a device exclude each other: the others would hear another moment of the song.
        if (ListenTogether.forbids(always = true)) return
        starting?.cancel()
        _state.value = _state.value.copy(connecting = place)
        starting = scope.launch {
            // What's playing is the service's to give.
            PlayerController.connected()
            val route = routes().firstOrNull { it.id == place.id } ?: return@launch refused()
            goesOn = inUse && host?.playing == true
            close(goesOn = false, ending = false)
            router?.selectRoute(route) ?: refused()
        }
    }

    private fun refused() {
        val place = _state.value.connecting ?: return
        _state.value = _state.value.copy(connecting = null)
        _notices.tryEmit(tr("Impossibile collegarsi a %@.", place.name))
    }

    private object Sessions : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionStarted(session: CastSession, id: String) = opened(session)
        override fun onSessionStartFailed(session: CastSession, error: Int) {
            Log.w(TAG, "Couldn't connect ($error)")
            refused()
        }
        override fun onSessionEnding(session: CastSession) = Unit
        override fun onSessionEnded(session: CastSession, error: Int) = ended(session)
        // (Out of the network's reach: what the device has goes on, and Google's library finds it again by itself.)
        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
        override fun onSessionResuming(session: CastSession, id: String) = Unit
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            if (session === this@GoogleCast.session) station?.refresh()
        }
        override fun onSessionResumeFailed(session: CastSession, error: Int) = ended(session)
    }

    private fun opened(session: CastSession) {
        val client = session.remoteMediaClient
        val place = _state.value.connecting
        // (Given up in the meantime.)
        if (place == null || client == null || host == null) {
            refused()
            google?.sessionManager?.endCurrentSession(true)
            return
        }
        this.session = session
        this.client = client
        val station = CastStation(Client(client)) { deck?.heard(it) }
        this.station = station
        client.registerCallback(Told)
        session.addCastListener(Volumes)
        begin(place, station, goesOn)
        volumeChanged()
        Log.i(TAG, "On a device")
    }

    /** The music goes to [device]. [link] is only for the tests. */
    internal fun begin(place: Place, device: CastReceiver, playing: Boolean = false, link: suspend (Track) -> CastLink = ::link) {
        val host = host ?: return
        val deck = CastDeck(Looper.getMainLooper(), device, scope, link, ::lost, Level)
        this.deck = deck
        _state.value = _state.value.copy(connecting = null, place = place, volume = null)
        host.castTo(deck, playing || host.playing)
    }

    private fun ended(session: CastSession) {
        if (session === this.session) lost()
    }

    /** The device went away, or plays something else: the music waits here, it doesn't start from the phone's speaker by itself. */
    internal fun lost() {
        val place = _state.value.place ?: return
        Log.i(TAG, "The device is gone")
        close(goesOn = false, ending = false)
        _notices.tryEmit(tr("%@ non è più collegato: la musica è in pausa qui.", place.name))
    }

    /** Back to the phone, going on from where the song is; also before a room, which moves the phone's own player. */
    fun disconnect() {
        cancel()
        close(goesOn = true, ending = true)
    }

    /** A connection on its way is given up. */
    private fun cancel() {
        starting?.cancel()
        starting = null
        if (_state.value.connecting == null) return
        _state.value = _state.value.copy(connecting = null)
        if (deck == null) google?.sessionManager?.endCurrentSession(true)
    }

    private fun close(goesOn: Boolean, ending: Boolean) {
        if (deck == null) return
        // (Read where it was first: the service takes the queue and the place back from the deck.)
        host?.castBack(goesOn)
        deck = null
        leave()
        if (ending) google?.sessionManager?.endCurrentSession(true)
    }

    private fun leave() {
        client?.unregisterCallback(Told)
        session?.removeCastListener(Volumes)
        client = null
        session = null
        station = null
        volumeJob?.cancel()
        _state.value = _state.value.copy(place = null, volume = null)
    }

    // MARK: What Google's library says and is asked

    private var client: RemoteMediaClient? = null

    private object Told : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val client = client ?: return
            station?.told(client.mediaStatus, client.approximateStreamPosition)
        }
    }

    private class Client(private val client: RemoteMediaClient) : CastStation.Remote {
        private companion object {
            /** Another song was asked for in the meantime. */
            val OVERTAKEN = setOf(CastStatusCodes.REPLACED, CastStatusCodes.CANCELED, CastStatusCodes.INTERRUPTED)
        }

        override fun load(request: MediaLoadRequestData, failed: () -> Unit) = client.load(request).setResultCallback {
            if (!it.status.isSuccess && it.status.statusCode !in OVERTAKEN) failed()
        }
        override fun append(item: MediaQueueItem) { client.queueAppendItem(item, null) }
        override fun remove(items: IntArray) { client.queueRemoveItems(items, null) }
        override fun play() { client.play() }
        override fun pause() { client.pause() }
        override fun seek(positionMs: Long) {
            client.seek(com.google.android.gms.cast.MediaSeekOptions.Builder().setPosition(positionMs).build())
        }
        override fun refresh() { client.requestStatus() }
    }

    // MARK: The device's volume

    private object Volumes : Cast.Listener() {
        override fun onVolumeChanged() = volumeChanged()
    }

    private object Level : CastDeck.Volume {
        override val level: Double? get() = _state.value.volume
        override val isFixed: Boolean get() = _state.value.place?.volumeFixed == true
        override fun set(level: Double) = setVolume(level)
    }

    private var volumeJob: Job? = null
    private var volumeAt = Double.NEGATIVE_INFINITY

    private fun volumeChanged() {
        // (While it's being moved here, the device is still telling where it was.)
        if (CastDeck.seconds() - volumeAt < 1.5) return
        val level = runCatching { session?.let { if (it.isMute) 0.0 else it.volume } }.getOrNull() ?: return
        show(level.coerceIn(0.0, 1.0))
    }

    private fun show(level: Double) {
        _state.value = _state.value.copy(volume = level)
        deck?.volumeChanged()
    }

    fun setVolume(level: Double) {
        if (deck == null || Level.isFixed) return
        show(level.coerceIn(0.0, 1.0))
        volumeAt = CastDeck.seconds()
        if (volumeJob?.isActive == true) return
        // A drag says it dozens of times a second: the device gets it a few times.
        volumeJob = scope.launch {
            var sent: Double? = null
            while (sent != _state.value.volume) {
                sent = _state.value.volume ?: return@launch
                runCatching { session?.volume = sent }
                delay(150)
            }
        }
    }

    // MARK: A song's address

    private suspend fun link(track: Track): CastLink {
        if (LocalMusic.isLocal(track.videoId)) throw IllegalStateException(tr("I file del dispositivo non si possono trasmettere."))
        val (rendition, lifetime) = withContext(Dispatchers.IO) { Streams.forCast(track.videoId) }
        return CastLink(rendition.url, rendition.mime.substringBefore(';').trim(), CastDeck.seconds() + lifetime)
    }
}

/**
 * How Google's library is set up (it finds this class by its name in the manifest): Google's own player on the device,
 * closed with the connection. The app has its own notification, media session and connection: the library's are off.
 */
class CastSetup : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setStopReceiverApplicationWhenEndingSession(true)
        .setResumeSavedSession(false)
        .setEnableReconnectionService(false)
        .setCastMediaOptions(CastMediaOptions.Builder().setNotificationOptions(null).setMediaSessionEnabled(false).build())
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** Keeps the phone's processor and Wi-Fi awake while a device plays: the next song is handed over as each one begins. */
@OptIn(UnstableApi::class)
class CastAwake(context: Context, private val deck: Player) : Player.Listener {
    private val processor = context.getSystemService(android.os.PowerManager::class.java)
        ?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Seaglass:cast")?.apply { setReferenceCounted(false) }

    @Suppress("DEPRECATION")
    private val network = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        ?.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Seaglass:cast")?.apply { setReferenceCounted(false) }

    init {
        deck.addListener(this)
        hold()
    }

    override fun onEvents(player: Player, events: Player.Events) = hold()

    @android.annotation.SuppressLint("WakelockTimeout")
    private fun hold() {
        if (deck.playWhenReady && (deck.playbackState == Player.STATE_READY || deck.playbackState == Player.STATE_BUFFERING)) {
            if (processor?.isHeld == false) processor.acquire()
            if (network?.isHeld == false) network.acquire()
        } else {
            release()
        }
    }

    private fun release() {
        if (processor?.isHeld == true) processor.release()
        if (network?.isHeld == true) network.release()
    }

    fun end() {
        deck.removeListener(this)
        release()
    }
}
