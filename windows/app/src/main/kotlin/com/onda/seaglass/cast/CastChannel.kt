package com.onda.seaglass.cast

import com.onda.seaglass.core.J
import com.onda.seaglass.core.jsonOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedTrustManager

/** A message to or from a Cast device: who it's from and for, what it's about and its text (JSON). */
internal data class CastMessage(val source: String, val destination: String, val topic: String, val text: String) {
    /** As a protocol buffer: numbered fields, each a number or a run of bytes with its length. */
    fun encoded(): ByteArray = ByteArrayOutputStream().apply {
        fun number(value: Int) {
            var rest = value
            while (rest >= 0x80) {
                write(rest and 0x7F or 0x80)
                rest = rest ushr 7
            }
            write(rest)
        }
        fun field(id: Int, text: String) {
            val bytes = text.toByteArray()
            number(id shl 3 or 2)
            number(bytes.size)
            write(bytes)
        }
        write(byteArrayOf(8, 0)) // The protocol's version.
        field(2, source)
        field(3, destination)
        field(4, topic)
        write(byteArrayOf(40, 0)) // The payload is text.
        field(6, text)
    }.toByteArray()

    companion object {
        /** Null for what isn't one, or carries no text. */
        fun decoded(bytes: ByteArray): CastMessage? {
            var at = 0
            fun number(): Long? {
                var value = 0L
                for (shift in 0..63 step 7) {
                    val byte = bytes.getOrNull(at++)?.toInt() ?: return null
                    value = value or ((byte and 0x7F).toLong() shl shift)
                    if (byte and 0x80 == 0) return value
                }
                return null
            }
            val texts = mutableMapOf<Int, String>()
            while (at < bytes.size) {
                val tag = number()?.toInt() ?: return null
                when (tag and 7) {
                    0 -> number() ?: return null
                    1 -> at += 8
                    2 -> {
                        val size = number() ?: return null
                        if (size < 0 || size > bytes.size - at) return null
                        texts[tag ushr 3] = String(bytes, at, size.toInt())
                        at += size.toInt()
                    }
                    5 -> at += 4
                    else -> return null
                }
            }
            return CastMessage(texts[2] ?: return null, texts[3] ?: return null, texts[4] ?: return null, texts[6] ?: return null)
        }
    }
}

/**
 * A Cast device's own channel (Google's CASTV2): it opens Google's plain player on it and hands it songs. What travels
 * is what the television shows anyway and each song's address: never an account, a cookie or a token. (Those addresses
 * are personal all the same: what goes through here is never written to the log.)
 *
 * The device makes its certificate itself, so nobody can vouch for it by name. Here, and nowhere else in the app, such a
 * certificate is accepted: on this socket, and only for an address at home that discovery found (see SECURITY.md).
 *
 * Everything but the socket is on [post]'s thread.
 */
class CastChannel private constructor(private val socket: Socket, private val post: (() -> Unit) -> Unit) : CastReceiver {
    /** What the channel tells, on [post]'s thread. */
    interface Listener {
        fun heard(status: CastStatus)
        /** The device's own volume, 0 to 1; [fixed] when it can't be changed from here. */
        fun volume(level: Double, fixed: Boolean)
        /** The connection fell, or something else was opened on the device. */
        fun gone()
    }

    companion object {
        private const val PLAYER = "CC1AD845"
        private const val ME = "sender-0"
        private const val DEVICE = "receiver-0"
        private const val CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        private const val HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        private const val RECEIVER = "urn:x-cast:com.google.cast.receiver"
        private const val MEDIA = "urn:x-cast:com.google.cast.media"
        /** The protocol's own limit. */
        private const val LONGEST = 64 * 1024
        private const val BEAT_MS = 5_000L
        /** Alive, it answers each beat: silent this long, it's gone. */
        private const val SILENCE_MS = 16_000

        /** Connects and opens the player. Throws when it can't. [allowed] is only for the tests. */
        suspend fun open(
            device: CastDevice, listener: Listener, allowed: (InetAddress) -> Boolean = CastDiscovery::isHome, post: (() -> Unit) -> Unit,
        ): CastChannel {
            if (!allowed(device.address)) throw IOException("Not an address at home")
            val channel = CastChannel(withContext(Dispatchers.IO) { connect(device) }, post)
            channel.listener = listener
            channel.begin()
            try {
                withTimeout(15_000) { channel.ready.await() }
            } catch (e: Throwable) {
                channel.listener = null
                channel.close()
                throw if (e is kotlinx.coroutines.TimeoutCancellationException) IOException("No answer") else e
            }
            return channel
        }

        private fun connect(device: CastDevice): Socket {
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf(ItsOwnCertificate), SecureRandom())
            val plain = Socket()
            try {
                plain.connect(InetSocketAddress(device.address, device.port), 5_000)
                plain.soTimeout = 10_000
                plain.tcpNoDelay = true
                val secure = context.socketFactory.createSocket(plain, device.address.hostAddress, device.port, true) as SSLSocket
                secure.startHandshake()
                secure.soTimeout = SILENCE_MS
                return secure
            } catch (e: Exception) {
                runCatching { plain.close() }
                throw e
            }
        }

        /** (The extended kind: around a simple one Java adds checks of its own, which older devices' certificates fail.) */
        private object ItsOwnCertificate : X509ExtendedTrustManager() {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?) = throw java.security.cert.CertificateException()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?, socket: Socket?) = throw java.security.cert.CertificateException()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?, engine: SSLEngine?) = throw java.security.cert.CertificateException()
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?, socket: Socket?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?, engine: SSLEngine?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
    }

    private var listener: Listener? = null
    private val ready = CompletableDeferred<Unit>()
    /** What's to be sent; an empty message ends it. */
    private val outgoing = LinkedBlockingQueue<CastMessage>()
    private val last = CastMessage("", "", "", "")
    private var writer: Thread? = null
    private var request = 0

    /** The player on the device: its session, and where messages for it go. */
    private var appSession: String? = null
    private var transport: String? = null
    private var launched = false

    // MARK: The socket

    private fun begin() {
        Thread({ read() }, "cast-read").apply { isDaemon = true }.start()
        writer = Thread({ write() }, "cast-write").apply { isDaemon = true }.also { it.start() }
        send(DEVICE, CONNECTION, jsonOf("type" to "CONNECT", "origin" to JSONObject()))
        ask(DEVICE, RECEIVER, "GET_STATUS")
    }

    private fun read() {
        try {
            val input = DataInputStream(socket.getInputStream().buffered())
            while (true) {
                val size = input.readInt()
                if (size !in 1..LONGEST) break
                val bytes = ByteArray(size)
                input.readFully(bytes)
                val message = CastMessage.decoded(bytes) ?: continue
                val json = runCatching { JSONObject(message.text) }.getOrNull() ?: continue
                if (message.topic == HEARTBEAT) {
                    if (json.optString("type") == "PING") outgoing += CastMessage(message.destination.takeIf { it != "*" } ?: ME, message.source, HEARTBEAT, """{"type":"PONG"}""")
                    continue
                }
                post { heard(message, json) }
            }
        } catch (_: Exception) {
        }
        post { gone() }
    }

    private fun write() {
        try {
            val output = DataOutputStream(socket.getOutputStream().buffered())
            while (true) {
                val message = outgoing.poll(BEAT_MS, TimeUnit.MILLISECONDS) ?: CastMessage(ME, DEVICE, HEARTBEAT, """{"type":"PING"}""")
                if (message === last) break
                val bytes = message.encoded()
                output.writeInt(bytes.size)
                output.write(bytes)
                output.flush()
            }
        } catch (_: Exception) {
        }
        // (The reader ends with it.)
        runCatching { socket.close() }
    }

    private fun send(to: String, topic: String, json: JSONObject) {
        outgoing += CastMessage(ME, to, topic, json.toString())
    }

    private fun ask(to: String, topic: String, type: String, more: JSONObject.() -> Unit = {}): Int {
        val id = ++request
        send(to, topic, JSONObject().put("type", type).put("requestId", id).apply(more))
        return id
    }

    private fun gone() {
        ready.completeExceptionally(IOException("Closed"))
        listener?.gone()
        listener = null
        close()
    }

    /** Lets the device go; with [stopping], what plays there ends. */
    fun close(stopping: Boolean = false) {
        listener = null
        appSession?.takeIf { stopping }?.let { session -> ask(DEVICE, RECEIVER, "STOP") { put("sessionId", session) } }
        transport?.let { send(it, CONNECTION, jsonOf("type" to "CLOSE")) }
        send(DEVICE, CONNECTION, jsonOf("type" to "CLOSE"))
        appSession = null
        transport = null
        outgoing += last
    }

    /** After [close], waits for what was still to be sent. */
    fun flush(ms: Long) {
        writer?.join(ms)
    }

    // MARK: What the device says

    private fun heard(message: CastMessage, json: JSONObject) {
        if (listener == null) return
        val type = json.optString("type")
        when (message.topic) {
            CONNECTION -> if (type == "CLOSE" && (message.source == transport || message.source == DEVICE)) gone()
            RECEIVER -> when (type) {
                "RECEIVER_STATUS" -> receiverStatus(json)
                "LAUNCH_ERROR" -> gone()
            }
            MEDIA -> if (message.source == transport) when (type) {
                "MEDIA_STATUS" -> mediaStatus(J.objects(json, "status"))
                "LOAD_FAILED", "LOAD_CANCELLED" -> loads.remove(json.optInt("requestId"))?.let { song ->
                    listener?.heard(CastStatus(song, CastState.IDLE, if (type == "LOAD_FAILED") CastIdle.ERROR else CastIdle.INTERRUPTED, 0.0, null))
                }
            }
        }
    }

    private fun receiverStatus(json: JSONObject) {
        J.obj(json, "status", "volume")?.let { volume ->
            volume.optDouble("level").takeIf { !it.isNaN() }?.let { level ->
                listener?.volume(if (volume.optBoolean("muted")) 0.0 else level.coerceIn(0.0, 1.0), volume.optString("controlType") == "fixed")
            }
        }
        val app = J.objects(json, "status", "applications").firstOrNull { it.optString("appId") == PLAYER }
        if (appSession != null) {
            // Something else was opened, or the player was closed from the television.
            if (app?.optString("sessionId") != appSession) gone()
            return
        }
        if (app == null) {
            // (One already open is joined: opened twice, it would close the first.)
            if (!launched) ask(DEVICE, RECEIVER, "LAUNCH") { put("appId", PLAYER) }
            launched = true
            return
        }
        appSession = app.optString("sessionId").ifEmpty { null } ?: return
        val to = app.optString("transportId").ifEmpty { return gone() }
        transport = to
        send(to, CONNECTION, jsonOf("type" to "CONNECT", "origin" to JSONObject()))
        ready.complete(Unit)
    }

    /** The songs given, by their ID, with their address: some devices only give that back. */
    private val given = LinkedHashMap<String, String>()
    /** The songs on their way, by the request that loads them. */
    private val loads = mutableMapOf<Int, String>()
    /** The playing queue on the device, and the places the songs have in it. */
    private var mediaSession: Int? = null
    private val places = mutableMapOf<Int, String>()
    private var playing: String? = null
    private var next: String? = null
    /** Songs no longer wanted there whose place wasn't known yet. */
    private val unwanted = mutableSetOf<String>()

    private fun songOf(media: JSONObject?): String? =
        J.string(media, "customData", "id") ?: J.string(media, "contentId")?.let { address -> given.entries.firstOrNull { it.value == address }?.key }

    private fun mediaStatus(all: List<JSONObject>) {
        if (all.isEmpty()) {
            // Nothing there any more.
            if (mediaSession != null) playing?.let { listener?.heard(CastStatus(it, CastState.IDLE, CastIdle.CANCELLED, 0.0, null)) }
            return
        }
        for (status in all) {
            val session = status.optInt("mediaSessionId")
            val here = mutableMapOf<Int, String>()
            for (item in J.objects(status, "items")) {
                here[item.optInt("itemId")] = J.string(item, "customData", "id") ?: songOf(J.obj(item, "media")) ?: continue
            }
            val media = J.obj(status, "media")
            var song = here[status.optInt("currentItemId")] ?: songOf(media)
            if (song == null && session == mediaSession) song = places[status.optInt("currentItemId")] ?: if (media == null) playing else null
            val state = when (status.optString("playerState")) {
                "PLAYING" -> CastState.PLAYING
                "PAUSED" -> CastState.PAUSED
                "BUFFERING", "LOADING" -> CastState.BUFFERING
                else -> if (J.string(status, "extendedStatus", "playerState") == "LOADING") CastState.BUFFERING else CastState.IDLE
            }
            if (song != null && song in given && state != CastState.IDLE) {
                if (session != mediaSession) {
                    mediaSession = session
                    places.clear()
                    loads.clear()
                }
                playing = song
                if (next == song) next = null
            }
            if (session == mediaSession) {
                places += here
                tidy()
            }
            val idle = when (status.optString("idleReason")) {
                "FINISHED" -> CastIdle.FINISHED
                "ERROR" -> CastIdle.ERROR
                "CANCELLED" -> CastIdle.CANCELLED
                "INTERRUPTED" -> CastIdle.INTERRUPTED
                else -> null
            }
            listener?.heard(
                CastStatus(
                    // Something that plays and isn't a song of ours is another app's.
                    song ?: if (media != null && state != CastState.IDLE) "other" else null,
                    state, idle.takeIf { state == CastState.IDLE }, status.optDouble("currentTime", 0.0).takeIf { it.isFinite() } ?: 0.0,
                    J.value(media, "duration")?.toString()?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 },
                ),
            )
        }
    }

    /** Only the song playing and the next one stay in the device's queue. */
    private fun tidy() {
        val gone = places.filterValues { it in unwanted || it != playing && it != next && it in given }.keys
        if (gone.isEmpty()) return
        unwanted -= gone.mapNotNull(places::get).toSet()
        gone.forEach(places::remove)
        media("QUEUE_REMOVE") { put("itemIds", JSONArray(gone.toList())) }
    }

    // MARK: CastReceiver

    private fun describe(song: CastSong): JSONObject {
        val track = song.track
        given[song.id] = song.url
        if (given.size > 20) given.remove(given.keys.first())
        return jsonOf(
            "contentId" to song.url, "contentType" to song.mime, "streamType" to "BUFFERED", "duration" to track.duration,
            "customData" to jsonOf("id" to song.id),
            "metadata" to jsonOf(
                "metadataType" to 3, "title" to track.title, "artist" to track.artist, "albumName" to track.album,
                "images" to track.largeArtwork?.let { JSONArray().put(jsonOf("url" to it)) },
            ),
        )
    }

    override fun load(song: CastSong, position: Double, playing: Boolean) {
        val to = transport ?: return
        mediaSession = null
        places.clear()
        unwanted.clear()
        next = null
        this.playing = song.id
        loads[ask(to, MEDIA, "LOAD") {
            put("sessionId", appSession)
            put("media", describe(song))
            put("autoplay", playing)
            put("currentTime", position)
            put("customData", jsonOf("id" to song.id))
        }] = song.id
    }

    override fun follow(song: CastSong?) {
        next?.let { unwanted += it }
        next = song?.id
        tidy()
        if (song != null) media("QUEUE_INSERT") {
            put("items", JSONArray().put(jsonOf("media" to describe(song), "autoplay" to true, "preloadTime" to 20, "customData" to jsonOf("id" to song.id))))
        }
    }

    private fun media(type: String, more: JSONObject.() -> Unit = {}) {
        val session = mediaSession ?: return
        ask(transport ?: return, MEDIA, type) {
            put("mediaSessionId", session)
            more()
        }
    }

    override fun play() = media("PLAY")
    override fun pause() = media("PAUSE")
    override fun seek(position: Double) = media("SEEK") { put("currentTime", position) }

    override fun refresh() {
        if (mediaSession != null) transport?.let { ask(it, MEDIA, "GET_STATUS") }
    }

    fun setVolume(level: Double) {
        ask(DEVICE, RECEIVER, "SET_VOLUME") { put("volume", jsonOf("level" to level.coerceIn(0.0, 1.0))) }
    }
}
