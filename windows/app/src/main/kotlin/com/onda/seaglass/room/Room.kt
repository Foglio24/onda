package com.onda.seaglass.room

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException

/** What is known of a room before joining it. */
data class RoomGlimpse(val people: Int, val host: String, val full: Boolean)

data class RoomState(
    /** The room, once in it. */
    val info: RoomInfo? = null,
    /** On the way in: opening one, or connecting for the first time. */
    val entering: Boolean = false,
    /** Why the last one ended, until the next (or [Room.forget]). */
    val end: RoomEnd? = null,
)

/**
 * "Ascolta insieme" with a real connection: [RoomBrain] decides, this connects it to the account service and gives it
 * the time. Everything runs on [scope]'s thread, the player's; nothing runs outside a room.
 *
 * [here] is the device's steady clock in seconds, one that also counts while the device sleeps.
 */
class Room(
    private val client: OkHttpClient,
    private val origin: String,
    output: RoomOutput,
    private val scope: CoroutineScope,
    private val here: () -> Double,
) {
    private companion object {
        const val PLAYING = 250L
        const val RESTING = 1_000L
    }

    private val _state = MutableStateFlow(RoomState())
    val state: StateFlow<RoomState> = _state
    /** Something asked that couldn't be done (`host_away`, `not_open`…). */
    var onRefused: ((String) -> Unit)? = null

    private val wire = Wire()
    private val brain = RoomBrain(output, wire).apply { onRefused = { this@Room.onRefused?.invoke(it) } }
    private var opening: Job? = null
    private var ticker: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    fun link(code: String) = "$origin/r/$code"

    // MARK: In and out

    /** Opens a room and goes in: this device holds it. */
    fun open(name: String) {
        leave()
        forgotten = true
        _state.value = RoomState(entering = true)
        opening = scope.launch {
            val opened = try {
                withContext(Dispatchers.IO) {
                    client.newCall(Request.Builder().url("$origin/v1/rooms").post(ByteArray(0).toRequestBody()).build()).execute().use { answer ->
                        if (answer.code != 201) return@use answer.code to null
                        val json = JSONObject(answer.body.string())
                        answer.code to (json.getString("code") to json.getString("key"))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                null
            } catch (_: Exception) {
                500 to null
            }
            val room = opened?.second
            if (room == null) {
                _state.value = RoomState(end = when (opened?.first) { null -> RoomEnd.OFFLINE; 429 -> RoomEnd.BUSY; else -> RoomEnd.UNAVAILABLE })
                return@launch
            }
            brain.enter(room.first, name, room.second, here())
            run()
        }
    }

    /** Joins the room of [code] ([RoomMessages.code] finds it in a link). */
    fun join(code: String, name: String, listens: Boolean = true) {
        leave()
        brain.enter(code, name, null, here(), listens)
        run()
    }

    fun leave() {
        if (opening?.isActive == true) _state.value = RoomState()
        opening?.cancel()
        opening = null
        brain.leave(here())
        publish()
    }

    /** Ends the room for everyone; a guest only leaves it. */
    fun close() {
        brain.close(here())
        publish()
    }

    /** The reason the last room ended has been read. */
    fun forget() {
        if (brain.active || _state.value.entering) return
        forgotten = true
        _state.value = RoomState()
    }

    /** What a room is like before joining it; null when there isn't one. */
    @Throws(IOException::class)
    suspend fun look(code: String): RoomGlimpse? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url("$origin/v1/rooms/$code").build()).execute().use { answer ->
            if (answer.code == 404) return@use null
            if (!answer.isSuccessful) throw IOException("HTTP ${answer.code}")
            val json = runCatching { JSONObject(answer.body.string()) }.getOrElse { throw IOException("unreadable") }
            RoomGlimpse(json.optInt("people"), RoomMessages.line(json.opt("host"), 40), json.optBoolean("full"))
        }
    }

    // MARK: The music

    val info: RoomInfo? get() = brain.info

    /** See [RoomBrain.ask]. */
    fun ask(ask: RoomAsk): Boolean = brain.ask(ask).also { changed() }

    /** See [RoomBrain.pauseForMe]. */
    fun pauseForMe(paused: Boolean) {
        brain.pauseForMe(paused, here())
        changed()
    }

    /** See [RoomBrain.takeOver]. */
    fun takeOver() {
        brain.takeOver()
        changed()
    }

    fun appInFront(inFront: Boolean) {
        brain.inFront = inFront
        changed()
    }

    /** See [RoomBrain.setListens]. */
    fun setListens(listens: Boolean) {
        brain.setListens(listens, here())
        changed()
    }

    /** What's pressed on the room's page: see [RoomBrain.choose]. */
    fun choose(ask: RoomAsk): Boolean = brain.choose(ask).also { changed() }

    fun setOpen(open: Boolean) {
        brain.setOpen(open)
        publish()
    }

    /** The player changed: the room looks at it now, not at the next turn. */
    fun changed() {
        publish()
        wake.trySend(Unit)
    }

    // MARK: Time

    private fun run() {
        publish()
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (brain.active) {
                brain.tick(here())
                publish()
                withTimeoutOrNull(if (brain.resting) RESTING else PLAYING) { wake.receive() }
            }
        }
    }

    /** The brain has nothing to show: the last room's end was read, or a new one is being opened. */
    private var forgotten = true

    private fun publish() {
        if (brain.active) forgotten = false
        if (forgotten) return
        _state.value = RoomState(brain.info, brain.entering, brain.end)
    }

    // MARK: The connection

    private inner class Wire : RoomWire {
        private var socket: WebSocket? = null

        override fun connect(code: String) {
            socket?.cancel()
            socket = client.newWebSocket(Request.Builder().url("$origin/v1/rooms/$code/socket").build(), Listener())
        }

        override fun send(text: String) {
            socket?.send(text)
        }

        override fun drop() {
            // What was sent before it still goes out.
            socket?.let { if (!it.close(1000, null)) it.cancel() }
            socket = null
        }

        private inner class Listener : WebSocketListener() {
            private fun then(webSocket: WebSocket, run: () -> Unit) {
                scope.launch {
                    if (socket !== webSocket) return@launch
                    run()
                    publish()
                }
            }

            override fun onOpen(webSocket: WebSocket, response: Response) = then(webSocket) { brain.opened(here()) }

            override fun onMessage(webSocket: WebSocket, text: String) = then(webSocket) { brain.heard(text, here()) }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = then(webSocket) {
                webSocket.close(1000, null)
                socket = null
                brain.closed(code, null, here())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val status = response?.code?.takeIf { it != 101 }
                then(webSocket) {
                    socket = null
                    brain.closed(null, status, here())
                }
            }
        }
    }
}
