package com.onda.seaglass.cast

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

/**
 * A made-up Chromecast: a real TLS server on this computer, with a certificate of its own making, that speaks CASTV2 and
 * plays its queue in silence, on a real clock. As Google's plain player it echoes the media, unless [forgetful].
 */
class FakeChromecast(weakCertificate: Boolean = false, private val forgetful: Boolean = false) : AutoCloseable {
    private class Item(val id: Int, val media: JSONObject, val custom: JSONObject?) {
        val length: Double get() = media.optDouble("duration", 1000.0)
    }

    /** What was asked, in words. */
    val told = CopyOnWriteArrayList<String>()
    /** Addresses it can't play. */
    val broken = CopyOnWriteArrayList<String>()
    @Volatile var volume = 0.4
    private val clock = Executors.newSingleThreadScheduledExecutor { Thread(it, "chromecast").apply { isDaemon = true } }
    private val server: SSLServerSocket
    private val clients = CopyOnWriteArrayList<Client>()

    private var app: String? = null
    private var appId = ""
    private var apps = 0
    private var session = 0
    private var items = mutableListOf<Item>()
    private var nextItem = 0
    private var current = -1
    private var state = "IDLE"
    private var why: String? = null
    private var base = 0.0
    private var since = 0L
    private var turn = 0

    val device: CastDevice get() = CastDevice("fake", "Salotto", "Chromecast", InetAddress.getLoopbackAddress(), server.localPort)
    val playing: String? get() = items.getOrNull(current)?.media?.getJSONObject("metadata")?.getString("title")?.takeIf { state != "IDLE" }
    val playerState: String get() = state
    val inQueue: Int get() = items.size
    val hasApp: Boolean get() = app != null

    init {
        val keys = File.createTempFile("cast", ".p12").apply { delete() }
        val made = ProcessBuilder(
            listOf(File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "cast", "-keyalg", "RSA", "-storetype", "PKCS12",
                "-keystore", keys.path, "-storepass", "chromecast", "-validity", "2", "-dname", "CN=made-up") +
                if (weakCertificate) listOf("-keysize", "1024", "-sigalg", "SHA1withRSA") else listOf("-keysize", "2048"),
        ).redirectErrorStream(true).start()
        val said = made.inputStream.bufferedReader().readText()
        check(made.waitFor() == 0) { said }
        val store = KeyStore.getInstance("PKCS12").apply { keys.inputStream().use { load(it, "chromecast".toCharArray()) } }
        keys.delete()
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "chromecast".toCharArray()) }
        val context = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        server = context.serverSocketFactory.createServerSocket(0, 5, InetAddress.getLoopbackAddress()) as SSLServerSocket
        Thread({ while (!server.isClosed) runCatching { clients += Client(server.accept() as SSLSocket).also { it.start() } } }, "chromecast-accept").apply { isDaemon = true }.start()
    }

    private inner class Client(val socket: SSLSocket) : Thread("chromecast-client") {
        init { isDaemon = true }
        private val output by lazy { DataOutputStream(socket.outputStream) }
        fun send(from: String, topic: String, json: JSONObject) = runCatching {
            synchronized(output) {
                val bytes = CastMessage(from, "*", topic, json.toString()).encoded()
                output.writeInt(bytes.size)
                output.write(bytes)
                output.flush()
            }
        }
        override fun run() {
            runCatching {
                val input = DataInputStream(socket.inputStream)
                while (true) {
                    val bytes = ByteArray(input.readInt()).also(input::readFully)
                    val message = CastMessage.decoded(bytes) ?: continue
                    clock.execute { heard(this, message, JSONObject(message.text)) }
                }
            }
            clients -= this
        }
    }

    private fun after(ms: Long, run: () -> Unit) { clock.schedule({ runCatching(run) }, ms, TimeUnit.MILLISECONDS) }
    private val position: Double get() = base + if (state == "PLAYING") (System.nanoTime() - since) / 1e9 else 0.0

    private fun heard(client: Client, message: CastMessage, json: JSONObject) {
        val request = json.optInt("requestId")
        when (val type = json.optString("type")) {
            "PING" -> client.send(message.destination, message.topic, JSONObject().put("type", "PONG"))
            "GET_STATUS" -> if ("receiver" in message.destination) tellReceiver(request) else tellMedia(request)
            "LAUNCH" -> after(50) {
                appId = json.getString("appId")
                app = "app-${++apps}"
                told += "launch $appId"
                tellReceiver(request)
            }
            "STOP" -> {
                told += "stop"
                app = null
                set("IDLE", "CANCELLED")
                tellReceiver(request)
            }
            "SET_VOLUME" -> {
                volume = json.getJSONObject("volume").getDouble("level")
                told += "volume $volume"
                tellReceiver(request)
            }
            "LOAD" -> {
                val media = json.getJSONObject("media")
                told += "load ${title(media)} ${json.optDouble("currentTime").toInt()}${if (json.optBoolean("autoplay")) "" else " paused"}"
                // The one before is told off first, as the real one does.
                if (state != "IDLE") {
                    set("IDLE", "INTERRUPTED")
                    tellMedia(0)
                }
                session++
                items = mutableListOf(Item(++nextItem, media, null))
                current = 0
                begin(json.optDouble("currentTime"), json.optBoolean("autoplay"), request)
            }
            "QUEUE_INSERT" -> if (json.optInt("mediaSessionId") == session) {
                val added = json.getJSONArray("items").getJSONObject(0)
                told += "next ${title(added.getJSONObject("media"))}"
                items += Item(++nextItem, added.getJSONObject("media"), added.optJSONObject("customData"))
                tellMedia(request)
            }
            "QUEUE_REMOVE" -> {
                val ids = json.getJSONArray("itemIds").map { (it as Number).toInt() }
                val here = items.getOrNull(current)
                for (item in items.filter { it.id in ids }) told += "remove ${title(item.media)}"
                items.removeAll { it.id in ids }
                current = items.indexOf(here)
                tellMedia(request)
            }
            "PLAY", "PAUSE", "SEEK" -> {
                told += type.lowercase() + if (type == "SEEK") " ${json.getDouble("currentTime").toInt()}" else ""
                if (json.optInt("mediaSessionId") != session || state == "IDLE") return
                when (type) {
                    "PLAY" -> set("PLAYING")
                    "PAUSE" -> set("PAUSED")
                    else -> set(state, at = json.getDouble("currentTime"))
                }
                tellMedia(request)
            }
        }
    }

    private fun title(media: JSONObject) = media.getJSONObject("metadata").getString("title")

    private fun set(new: String, reason: String? = null, at: Double = position) {
        base = at
        since = System.nanoTime()
        state = new
        why = reason
        val mine = ++turn
        if (new == "PLAYING") after(((items[current].length - at) * 1000).toLong()) { if (mine == turn) over() }
    }

    private fun begin(at: Double, plays: Boolean, request: Int = 0) {
        val item = items[current]
        if (item.media.getString("contentId") in broken) {
            if (request != 0) clients.forEach { it.send(app!!, MEDIA, JSONObject().put("type", "LOAD_FAILED").put("requestId", request)) }
            return over("ERROR")
        }
        set("BUFFERING", at = at)
        tellMedia(request)
        val mine = turn
        after(80) {
            if (mine != turn) return@after
            set(if (plays) "PLAYING" else "PAUSED", at = at)
            tellMedia(0)
        }
    }

    private fun over(reason: String = "FINISHED") {
        if (current + 1 < items.size) {
            current++
            begin(0.0, true)
        } else {
            set("IDLE", reason)
            tellMedia(0)
        }
    }

    private fun tellReceiver(request: Int) {
        val status = JSONObject().put("volume", JSONObject().put("level", volume).put("muted", false).put("controlType", "attenuation"))
        app?.let {
            status.put("applications", JSONArray().put(JSONObject().put("appId", appId).put("sessionId", it).put("transportId", it).put("displayName", "x")))
        }
        clients.forEach { it.send("receiver-0", RECEIVER, JSONObject().put("type", "RECEIVER_STATUS").put("requestId", request).put("status", status)) }
    }

    private fun tellMedia(request: Int) {
        val from = app ?: return
        val status = JSONArray()
        if (session > 0 && (state != "IDLE" || why != null)) {
            fun media(item: Item) = JSONObject(item.media.toString()).apply { if (forgetful) remove("customData") }
            val here = JSONObject().put("mediaSessionId", session).put("playerState", state).put("currentTime", position)
            why?.let { here.put("idleReason", it) }
            if (state != "IDLE") {
                here.put("currentItemId", items[current].id).put("media", media(items[current]))
                here.put("items", JSONArray(items.map { item -> JSONObject().put("itemId", item.id).put("media", media(item)).apply { if (!forgetful) put("customData", item.custom) } }))
            }
            status.put(here)
        }
        clients.forEach { it.send(from, MEDIA, JSONObject().put("type", "MEDIA_STATUS").put("requestId", request).put("status", status)) }
    }

    // MARK: What someone else does to it

    fun otherPauses() = clock.execute { set("PAUSED"); tellMedia(0) }
    /** Another app is opened on it, as YouTube from the television. */
    fun otherApp() = clock.execute { appId = "233637DE"; app = "app-${++apps}"; state = "IDLE"; turn++; tellReceiver(0) }
    fun unplug() { clients.forEach { runCatching { it.socket.close() } } }
    /** A message longer than the protocol allows. */
    fun shout() = clients.forEach { client -> runCatching { DataOutputStream(client.socket.outputStream).writeInt(Int.MAX_VALUE) } }

    override fun close() {
        runCatching { server.close() }
        unplug()
        clock.shutdownNow()
    }

    private companion object {
        const val RECEIVER = "urn:x-cast:com.google.cast.receiver"
        const val MEDIA = "urn:x-cast:com.google.cast.media"
    }
}
