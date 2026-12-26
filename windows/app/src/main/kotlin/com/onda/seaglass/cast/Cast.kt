package com.onda.seaglass.cast

import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.Log
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Streams
import com.onda.seaglass.model.Track
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.ui.Nav
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetAddress

/**
 * The music on a Google Cast device (a Chromecast, a television, a speaker): the devices on the network, the one it's
 * heard from and its volume. The app stays the remote: [Player] keeps the queue and hands its songs to [CastBrain] in
 * place of its own engine. Everything on the main thread.
 */
object Cast {
    data class State(
        /** Those that answered since the list was opened. */
        val devices: List<CastDevice> = emptyList(),
        val connecting: CastDevice? = null,
        /** Where the music is heard; null: here. */
        val device: CastDevice? = null,
        /** Its own volume, once it has said it. */
        val volume: Double? = null,
        val volumeFixed: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var channel: CastChannel? = null
    private var looking: Job? = null
    private var connecting: Job? = null

    /** The list is open, or closed: only while it's open is anyone looked for. */
    fun look(open: Boolean) {
        looking?.cancel()
        looking = null
        if (!open) return
        // (The one in use stays in it, whether it answers or not.)
        _state.value = _state.value.run { copy(devices = listOfNotNull(device ?: connecting)) }
        looking = scope.launch {
            CastDiscovery.look { found -> scope.launch { if (looking != null) add(found) } }
        }
    }

    private fun add(found: CastDevice) {
        _state.value = _state.value.run { copy(devices = (devices.filter { it.id != found.id } + found).sortedBy { it.name.lowercase() }) }
    }

    fun connect(device: CastDevice) = connect(device, CastDiscovery::isHome, ::link)

    /** [allowed] and [link] are only for the tests. */
    internal fun connect(device: CastDevice, allowed: (InetAddress) -> Boolean, link: suspend (Track) -> CastLink) {
        if (device.id == _state.value.device?.id || device.id == _state.value.connecting?.id) return
        // A room and a device exclude each other: the others would hear another moment of the song.
        if (ListenTogether.forbids(always = true)) return
        connecting?.cancel()
        _state.value = _state.value.copy(connecting = device)
        connecting = scope.launch {
            try {
                val listener = Told()
                val opened = CastChannel.open(device, listener, allowed) { scope.launch { it() } }
                // (From one device to another: the music comes back here only to go there.)
                close(goesOn = true, stopping = true)
                channel = opened
                listener.of = opened
                val brain = CastBrain(opened, scope, link, Player.CastEvents, ::seconds)
                listener.brain = brain
                _state.value = _state.value.copy(connecting = null, device = device, volume = listener.volume, volumeFixed = listener.fixed)
                Log.info("Google Cast: on a ${device.model.ifEmpty { "device" }}")
                Player.castTo(brain, device.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.warn("Google Cast: couldn't connect (${e.javaClass.simpleName})")
                _state.value = _state.value.copy(connecting = null)
                Nav.toast(tr("Impossibile collegarsi a %@.", device.name))
            }
        }
    }

    /** What the channel tells, once it's the one in use. */
    private class Told : CastChannel.Listener {
        var of: CastChannel? = null
        var brain: CastBrain? = null
        var volume: Double? = null
        var fixed = false

        override fun heard(status: CastStatus) {
            brain?.heard(status)
        }

        override fun volume(level: Double, fixed: Boolean) {
            volume = level
            this.fixed = fixed
            // (While it's being moved here, the device is still telling where it was.)
            if (of != null && of === channel && seconds() - volumeAt > 1.5) _state.value = _state.value.copy(volume = level, volumeFixed = fixed)
        }

        override fun gone() {
            if (of != null && of === channel) lost()
        }
    }

    /** The device went away, or plays something else: the music waits here, it doesn't start from this computer by itself. */
    internal fun lost() {
        val device = _state.value.device ?: return
        Log.info("Google Cast: the device is gone")
        close(goesOn = false, stopping = false)
        Nav.toast(tr("%@ non è più collegato: la musica è in pausa qui.", device.name))
    }

    /** Back to this computer, going on from where the song is. */
    fun disconnect() {
        connecting?.cancel()
        connecting = null
        _state.value = _state.value.copy(connecting = null)
        close(goesOn = true, stopping = true)
    }

    private fun close(goesOn: Boolean, stopping: Boolean) {
        val old = channel ?: return
        channel = null
        volumeJob?.cancel()
        _state.value = _state.value.copy(device = null, volume = null, volumeFixed = false)
        old.close(stopping)
        Player.castBack(goesOn)
    }

    /** The app closes: so does what it plays there. */
    fun shutdown() {
        val old = channel ?: return
        channel = null
        old.close(stopping = true)
        old.flush(1_000)
    }

    // MARK: The device's volume

    private var volumeJob: Job? = null
    private var volumeAt = Double.NEGATIVE_INFINITY

    fun setVolume(level: Double) {
        if (channel == null || _state.value.volumeFixed) return
        _state.value = _state.value.copy(volume = level.coerceIn(0.0, 1.0))
        volumeAt = seconds()
        if (volumeJob?.isActive == true) return
        // A drag says it dozens of times a second: the device gets it a few times.
        volumeJob = scope.launch {
            var sent: Double? = null
            while (sent != _state.value.volume) {
                sent = _state.value.volume ?: return@launch
                channel?.setVolume(sent)
                delay(150)
            }
        }
    }

    // MARK: A song's address

    private fun seconds() = System.nanoTime() / 1e9

    private suspend fun link(track: Track): CastLink {
        if (track.videoId.startsWith("local:")) throw IllegalStateException(tr("I file del dispositivo non si possono trasmettere."))
        val (rendition, lifetime) = withContext(Dispatchers.IO) { Streams.forCast(track.videoId) }
        return CastLink(rendition.url, rendition.mime.substringBefore(';').trim(), seconds() + lifetime)
    }
}
