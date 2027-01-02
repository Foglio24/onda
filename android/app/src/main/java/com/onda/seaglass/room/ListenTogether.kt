package com.onda.seaglass.room

import android.content.Context
import android.os.SystemClock
import com.onda.seaglass.account.Account
import com.onda.seaglass.cast.GoogleCast
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Network
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.playback.RoomDeck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * "Ascolta insieme" in this app: the room, joined to the player of [com.onda.seaglass.playback.PlaybackService]
 * ([RoomDeck]). In a room the player's buttons go through here ([takes]), the app's as the notification's and the
 * headphones': on a guest's phone they ask the holder's app, which is the one everyone follows. On the main thread only.
 */
object ListenTogether {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val origin: String get() = Account.ORIGIN
    /** (The clock goes on while the phone sleeps.) */
    val room by lazy {
        Room(Http.client, origin, Output, scope) { SystemClock.elapsedRealtimeNanos() / 1e9 }.also { it.onRefused = ::refused }
    }
    val state: StateFlow<RoomState> get() = room.state

    val inRoom: Boolean get() = state.value.info != null
    /** Someone else holds the room: this player plays what theirs does. */
    val follows: Boolean get() = state.value.info?.let { !it.holds } == true

    /** The music is heard from the holder's device: this one only shows it. */
    val silent: Boolean get() = state.value.info?.listens == false

    /** The player, while its service lives. */
    private var deck: RoomDeck? = null

    fun attach(deck: RoomDeck) {
        this.deck = deck
    }

    /** The player ends, and with it the room: nobody would hear it. */
    fun detach() {
        atLaunch.playerEnded()
        leave()
        deck = null
    }

    private object Output : RoomOutput {
        private val nothing = RoomPlayback(emptyList(), 0, 0.0, playing = false, ready = false)
        override fun look() = deck?.look() ?: nothing
        override fun load(tracks: List<Track>, index: Int, position: Double, playing: Boolean) { deck?.load(tracks, index, position, playing) }
        override fun show(tracks: List<Track>, index: Int, position: Double, playing: Boolean) { deck?.show(tracks, index, position, playing) }
        override fun seek(position: Double) { deck?.seek(position) }
        override fun setPlaying(playing: Boolean) { deck?.setPlaying(playing) }
        override fun setRate(rate: Double) { deck?.setRate(rate) }
        override fun perform(ask: RoomAsk) { deck?.perform(ask) }
        override fun roomHostPlayback(allowed: Boolean) { deck?.roomHostPlayback(allowed) }
        override fun entered() { deck?.entered() }
        override fun left() { deck?.left() }
    }

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Short messages for whichever screen is open. */
    val notices: SharedFlow<String> = _notices

    /** A room to join, from a link or found next door ([nearby]): the app asks first. */
    data class Invitation(val code: String, val nearby: NearbyRoom? = null)

    private val _invitation = MutableStateFlow<Invitation?>(null)
    val invitation: StateFlow<Invitation?> = _invitation

    const val SCHEME = "seaglass"

    fun invite(link: String) {
        val code = RoomMessages.code(link) ?: return
        if (state.value.info?.code != code) _invitation.value = Invitation(code)
    }

    fun closeInvitation() {
        _invitation.value = null
    }

    // MARK: Nearby

    private var nearby: Nearby? = null
    private val _around = MutableStateFlow(NearbyState())
    /** The rooms next door ("Dispositivi vicini"). */
    val around: StateFlow<NearbyState> = _around

    /** From the app's first screen: found while holding a room, and looking around when it's opened, if the switch is on. */
    fun startNearby(context: Context) {
        if (nearby != null) return
        val nearby = Nearby(BluetoothRadio(context.applicationContext), { room.look(it) }, scope) { SystemClock.elapsedRealtimeNanos() / 1e9 }
        this.nearby = nearby
        scope.launch { nearby.state.collect { _around.value = it } }
        scope.launch {
            combine(state, Prefs.roomNearby.flow) { room, on -> Triple(on, room.info?.code, room.info?.holds == true) }.distinctUntilChanged()
                .collect { (on, code, holds) -> nearby.update(on, code, holds) }
        }
    }

    /** The app is on the screen, or not. */
    fun appInFront(inFront: Boolean) {
        if (inFront) nearby?.glance() else nearby?.away()
        room.appInFront(inFront)
        this.inFront = inFront
        if (inFront) openAtLaunch()
    }

    // MARK: At launch

    /** "Apri una stanza all'avvio". */
    private val atLaunch = RoomAtLaunch()
    private var inFront = false
    private var watching: Job? = null

    /** The app was opened, not only brought back to the screen. */
    fun appOpened() = atLaunch.appOpened()

    /** The end of a room nobody asked for isn't said, and another takes its place. */
    private fun watch() {
        if (watching != null) return
        watching = scope.launch {
            var last: RoomInfo? = null
            state.collect { now ->
                val before = last
                last = now.info
                // (Nobody pressed anything for this one: it says that it's there.)
                if (before == null && now.info != null && atLaunch.isOwn) _notices.tryEmit(tr("Stanza aperta: manda il link per ascoltare insieme."))
                val why = now.end ?: return@collect
                val alone = before?.people?.none { it.here && it.id != before.me } ?: true
                if (!atLaunch.ended(why, alone)) return@collect
                room.forget()
                // (Without a connection the next one waits for the app to come back to the screen.)
                if (why != RoomEnd.OFFLINE && inFront) openAtLaunch()
            }
        }
    }

    private fun openAtLaunch() {
        if (!Account.canUseApp || !atLaunch.isDue) return
        watch()
        scope.launch {
            PlayerController.connected()
            if (!Account.canUseApp) return@launch
            val busy = inRoom || state.value.entering || invitation.value != null
            val cast = GoogleCast.inUse || GoogleCast.state.value.connecting != null
            if (atLaunch.opens(Prefs.roomAtLaunch.value, busy, canOpen = Network.isOnline && !cast)) room.open(name.ifBlank { UNNAMED })
        }
    }

    /** Who the others see when no name was ever typed. */
    const val UNNAMED = "Android"

    /** The page with the list is open; also once a permission has been answered. */
    fun watchNearby(open: Boolean) {
        nearby?.watch(open)
    }

    /**
     * A room next door was chosen, or is offered for the first time: as with a link, the question comes first. It isn't
     * offered again by itself, whatever the answer; the page still lists it.
     */
    fun enter(room: NearbyRoom) {
        nearby?.dismiss(room.code)
        _invitation.value = Invitation(room.code, room)
    }

    /** The name the others see: the one typed last, or to begin with the account's first name. */
    val name: String get() = Prefs.roomName.value.ifBlank { Account.details.value?.name?.trim()?.substringBefore(' ').orEmpty() }

    fun open(name: String) = withPlayer(name) { room.open(name) }

    /** [listens]: the music is heard here too; otherwise only on the device of who holds the room. */
    fun join(code: String, name: String, listens: Boolean = true) = withPlayer(name) { room.join(code, name, listens) }

    fun setListens(listens: Boolean) = room.setListens(listens)

    /** A room moves the player, which starts with its service. */
    private fun withPlayer(name: String, enter: () -> Unit) {
        Prefs.roomName.set(name.trim())
        atLaunch.choseRoom()
        scope.launch {
            PlayerController.connected()
            // From a Google Cast device the music comes back to the phone: the room moves the phone's own player.
            GoogleCast.disconnect()
            enter()
        }
    }

    fun leave() = room.leave()

    fun close() = room.close()

    fun setOpen(open: Boolean) = room.setOpen(open)

    /** What's pressed in the room's own queue (its places, not the player's). */
    fun choose(ask: RoomAsk) {
        if (!room.choose(ask)) _notices.tryEmit(cantChoose(ask))
    }

    fun forget() = room.forget()

    // MARK: The player's buttons

    /** True when the room took [ask], so the player has nothing to do by itself. */
    fun takes(ask: RoomAsk): Boolean {
        val info = state.value.info ?: return false
        if (info.holds && ask is RoomAsk.Start) {
            // The holder plays something else: that's what the room plays now.
            room.takeOver()
            return false
        }
        if (!room.ask(ask)) _notices.tryEmit(cantChoose(ask))
        return true
    }

    /** True, and says so, when what was pressed would part the devices ([always]), or isn't a guest's to change. */
    fun forbids(always: Boolean = false): Boolean {
        val info = state.value.info ?: return false
        if (!always && info.holds) return false
        _notices.tryEmit(if (always) tr("Non disponibile in una stanza.") else tr("Lo sceglie chi tiene la stanza."))
        return true
    }

    /** A pause that is only this person's (a phone call, the sleep timer, the volume at zero): the others go on. False outside a room. */
    fun pausesHere(paused: Boolean): Boolean {
        if (!inRoom) return false
        room.pauseForMe(paused)
        return true
    }

    private fun cantChoose(ask: RoomAsk): String {
        val info = room.info ?: return ""
        val songs = when (ask) {
            is RoomAsk.Add -> ask.tracks
            is RoomAsk.PlayNext -> ask.tracks
            is RoomAsk.Start -> ask.tracks
            else -> null
        }
        return when {
            !info.connected -> tr("Connessione alla stanza persa: sto riprovando.")
            !info.mayChoose -> tr("In questa stanza la musica la sceglie solo %@.", info.hostName)
            songs != null -> tr("I file del dispositivo non si possono ascoltare insieme.")
            else -> tr("Non disponibile in una stanza.")
        }
    }

    private fun refused(code: String) {
        when (code) {
            "host_away" -> _notices.tryEmit(tr("%@ ha perso la connessione: riprova tra poco.", room.info?.hostName.orEmpty()))
            "not_open" -> _notices.tryEmit(cantChoose(RoomAsk.Play))
        }
    }
}
