package com.onda.seaglass.cast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/** A Google Cast device on the network at home. */
data class CastDevice(val id: String, val name: String, val model: String, val address: InetAddress, val port: Int) {
    /** Several speakers that play together have an entry of their own. */
    val isGroup: Boolean get() = model == "Google Cast Group"
}

/**
 * Looks for Google Cast devices as Google's own apps do: a question to everyone on the network (mDNS), which those
 * devices answer with their name and address. Only while the list is open.
 */
object CastDiscovery {
    private const val SERVICE = "_googlecast._tcp.local"
    private val everyone = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 251.toByte())), 5353)
    /** Asked again a few times (a packet gets lost, a television wakes up), then now and then. */
    private val pauses = longArrayOf(400, 1_000, 2_000, 4_000)
    private const val PAUSE = 10_000L

    /** Tells of each device that answers, until cancelled. A device may answer more than once. */
    suspend fun look(ask: List<Pair<InetAddress?, InetSocketAddress>> = networks().map { it to everyone }, found: (CastDevice) -> Unit) = coroutineScope {
        val question = question()
        for ((from, to) in ask) launch(Dispatchers.IO) {
            // (A port of its own: the answers come straight to it, whoever else on this PC listens for mDNS.)
            val socket = runCatching { DatagramSocket(InetSocketAddress(from, 0)) }.getOrNull() ?: return@launch
            socket.use {
                socket.soTimeout = 250
                val asking = launch {
                    var turn = 0
                    while (isActive) {
                        runCatching { socket.send(DatagramPacket(question, question.size, to)) }
                        delay(pauses.getOrElse(turn++) { PAUSE })
                    }
                }
                val buffer = ByteArray(9_000)
                try {
                    while (true) {
                        ensureActive()
                        val packet = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        } catch (_: java.io.IOException) {
                            delay(1_000)
                            continue
                        }
                        // The device itself answers, from its own address: what it says of others isn't taken.
                        read(buffer, packet.length).filter { it.address == packet.address }.forEach(found)
                    }
                } finally {
                    asking.cancel()
                }
            }
        }
    }

    /** This PC's address on each network it's on. */
    private fun networks(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { runCatching { it.isUp && !it.isLoopback && it.supportsMulticast() }.getOrDefault(false) }
            .mapNotNull { network -> network.inetAddresses.asSequence().firstOrNull { it is Inet4Address && isHome(it) } }.toList()
    }.getOrDefault(emptyList())

    /** An address that only exists at home, never on the internet. */
    fun isHome(address: InetAddress): Boolean = when (address) {
        is Inet4Address -> address.isSiteLocalAddress || address.isLinkLocalAddress
        is Inet6Address -> address.isLinkLocalAddress || address.address[0].toInt() and 0xFE == 0xFC
        else -> false
    }

    // MARK: DNS

    private const val A = 1
    private const val PTR = 12
    private const val TXT = 16
    private const val SRV = 33

    /** "Who is a Google Cast device?", with the answer to come straight back. */
    internal fun question(): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in SERVICE.split('.')) {
            write(label.length)
            write(label.toByteArray())
        }
        write(0)
        write(byteArrayOf(0, PTR.toByte(), 0x80.toByte(), 1))
    }.toByteArray()

    private class Bad : Exception()

    /** The devices an answer speaks of; none when it's anything else. It's a stranger's: nothing in it is taken on trust. */
    internal fun read(data: ByteArray, length: Int): List<CastDevice> = try {
        Reader(data, length).devices()
    } catch (_: Bad) {
        emptyList()
    }

    private class Reader(private val data: ByteArray, private val length: Int) {
        private var at = 0

        private fun byte(at: Int): Int = if (at in 0 until length) data[at].toInt() and 0xFF else throw Bad()
        private fun byte(): Int = byte(at++)
        private fun short(): Int = byte() shl 8 or byte()

        private fun name(): String {
            val labels = mutableListOf<String>()
            var here = at
            var jumps = 0
            var end = -1
            while (true) {
                val size = byte(here)
                when {
                    size == 0 -> break
                    size and 0xC0 == 0xC0 -> {
                        // A name written before: only so many of them, or it would go round for ever.
                        if (++jumps > 8) throw Bad()
                        if (end < 0) end = here + 2
                        here = size and 0x3F shl 8 or byte(here + 1)
                    }
                    size > 63 || here + 1 + size > length || labels.size > 16 -> throw Bad()
                    else -> {
                        labels += String(data, here + 1, size)
                        here += 1 + size
                    }
                }
            }
            at = if (end >= 0) end else here + 1
            return labels.joinToString(".")
        }

        fun devices(): List<CastDevice> {
            at = 2
            if (short() and 0x8000 == 0) return emptyList()
            val questions = short()
            val records = short() + short() + short()
            if (questions > 8 || records > 200) throw Bad()
            repeat(questions) {
                name()
                at += 4
            }
            val names = linkedSetOf<String>()
            val places = mutableMapOf<String, Pair<String, Int>>()
            val texts = mutableMapOf<String, Map<String, String>>()
            val addresses = mutableMapOf<String, InetAddress>()
            repeat(records) {
                val name = name()
                val type = short()
                at += 6
                val size = short()
                val end = at + size
                if (end > length) throw Bad()
                when (type) {
                    PTR -> if (name.equals(SERVICE, ignoreCase = true)) names += name()
                    SRV -> {
                        at += 4
                        val port = short()
                        places[name] = name() to port
                    }
                    TXT -> {
                        val fields = mutableMapOf<String, String>()
                        while (at < end) {
                            val field = byte()
                            if (at + field > end) throw Bad()
                            val text = String(data, at, field)
                            if ('=' in text) fields.putIfAbsent(text.substringBefore('='), text.substringAfter('='))
                            at += field
                        }
                        texts[name] = fields
                    }
                    A -> if (size == 4) addresses[name] = InetAddress.getByAddress(data.copyOfRange(at, end))
                }
                at = end
            }
            return names.mapNotNull { name ->
                val (host, port) = places[name] ?: return@mapNotNull null
                val address = addresses[host] ?: return@mapNotNull null
                val text = texts[name].orEmpty()
                if (port == 0) return@mapNotNull null
                CastDevice(
                    clean(text["id"].orEmpty().ifEmpty { name }), clean(text["fn"].orEmpty().ifEmpty { name.substringBefore('.') }).ifEmpty { "Google Cast" },
                    clean(text["md"].orEmpty()), address, port,
                )
            }
        }

        /** One line, not too long. */
        private fun clean(text: String) = text.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }.trim().take(60)
    }
}
