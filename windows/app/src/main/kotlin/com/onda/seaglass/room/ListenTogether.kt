package com.onda.seaglass.room

import com.onda.seaglass.account.Account
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.ui.Nav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * "Ascolta insieme" in this app: the room, joined to [Player]. In a room the player's buttons go through here
 * ([takes]): on a guest's computer they ask the holder's app, which is the one everyone follows.
 */
object ListenTogether {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** (`seaglass.rooms`: the checks' local copy of the service.) */
    val origin: String = System.getProperty("seaglass.rooms") ?: Account.ORIGIN
    val room = Room(Http.client, origin, Player.RoomDeck, scope) { System.nanoTime() / 1e9 }
        .also { it.onRefused = ::refused }
    val state: StateFlow<RoomState> get() = room.state

    val inRoom: Boolean get() = state.value.info != null
    /** Someone else holds the room: this player plays what theirs does. */
    val follows: Boolean get() = state.value.info?.let { !it.holds } == true

    /** A room to join, from a link: the app asks first ([com.onda.seaglass.ui.RoomInvitation]). */
    private val _invitation = MutableStateFlow<String?>(null)
    val invitation: StateFlow<String?> = _invitation

    const val LINK = "seaglass://r/"

    fun invite(link: String) {
        val code = RoomMessages.code(link) ?: return
        if (state.value.info?.code != code) _invitation.value = code
    }

    fun closeInvitation() {
        _invitation.value = null
    }

    /** The name the others see: the one typed last, or to begin with the account's first name. */
    val name: String get() = Prefs.roomName.value.ifBlank { Account.details.value?.name?.trim()?.substringBefore(' ').orEmpty() }

    fun open(name: String) {
        Prefs.roomName.value = name.trim()
        scope.launch { room.open(name) }
    }

    fun join(code: String, name: String) {
        Prefs.roomName.value = name.trim()
        scope.launch { room.join(code, name) }
    }

    fun leave() {
        scope.launch { room.leave() }
    }

    fun close() {
        scope.launch { room.close() }
    }

    fun setOpen(open: Boolean) {
        scope.launch { room.setOpen(open) }
    }

    fun forget() {
        scope.launch { room.forget() }
    }

    /** Back with the others after a pause of one's own. */
    fun resumeHere() {
        scope.launch { room.pauseForMe(false) }
    }

    /** The app is closing: the others see it at once, not when the room notices. */
    fun shutdown() = room.leave()

    // MARK: The player's buttons

    /** The room is moving this app's player: what it calls isn't the user's doing. (Only on the main thread.) */
    private var performing = false

    fun perform(action: () -> Unit) {
        performing = true
        try {
            action()
        } finally {
            performing = false
        }
    }

    private val mine: Boolean get() = performing && java.awt.EventQueue.isDispatchThread()

    /** True when the room took [ask], so the player has nothing to do by itself. */
    fun takes(ask: RoomAsk): Boolean {
        val info = state.value.info ?: return false
        if (mine) return false
        if (info.holds && ask is RoomAsk.Start) {
            // The holder plays something else: that's what the room plays now.
            scope.launch { room.takeOver() }
            return false
        }
        scope.launch {
            if (!room.ask(ask)) Nav.toast(cantChoose(ask))
        }
        return true
    }

    /** True, and says so, when what was pressed would part the devices, or isn't a guest's to change. */
    fun forbids(always: Boolean = false): Boolean {
        val info = state.value.info ?: return false
        if (mine || !always && info.holds) return false
        Nav.toast(if (always) tr("Non disponibile in una stanza.") else tr("Lo sceglie chi tiene la stanza."))
        return true
    }

    /** A pause that is only this person's (the sleep timer, the volume at zero): the others go on. False outside a room. */
    fun pausesHere(paused: Boolean): Boolean {
        if (!inRoom || mine) return false
        scope.launch { room.pauseForMe(paused) }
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
            "host_away" -> Nav.toast(tr("%@ ha perso la connessione: riprova tra poco.", room.info?.hostName.orEmpty()))
            "not_open" -> Nav.toast(cantChoose(RoomAsk.Play))
        }
    }
}
