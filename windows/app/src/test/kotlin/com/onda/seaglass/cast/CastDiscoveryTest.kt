package com.onda.seaglass.cast

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** The Chromecasts' answers to "who's there?", written as a real one writes them. */
class CastDiscoveryTest {
    private class Answer {
        private val out = ByteArrayOutputStream()
        fun short(value: Int) = apply { out.write(value shr 8); out.write(value) }
        fun name(name: String) = apply {
            name.split('.').forEach { out.write(it.toByteArray().size); out.write(it.toByteArray()) }
            out.write(0)
        }
        fun raw(vararg bytes: Int) = apply { bytes.forEach(out::write) }
        fun record(type: Int, data: Answer) = apply { short(type).short(0x8001).short(0).short(120); val d = data.bytes(); short(d.size); out.write(d) }
        fun texts(vararg texts: String) = apply { texts.forEach { out.write(it.toByteArray().size); out.write(it.toByteArray()) } }
        val size get() = out.size()
        fun bytes(): ByteArray = out.toByteArray()
    }

    private fun answer(name: String = "Chromecast-abc", friendly: String = "Salotto TV", address: List<Int> = listOf(127, 0, 0, 1), port: Int = 8009): ByteArray {
        val a = Answer().short(0).short(0x8400).short(0).short(1).short(0).short(3)
        val service = a.size
        a.name("_googlecast._tcp.local")
        // The device's name, with the service's by reference (as real devices write it).
        val nameData = Answer().raw(name.length).texts().apply { raw(*name.toByteArray().map { it.toInt() }.toIntArray()) }.raw(0xC0, service)
        val instance = a.size + 10
        a.record(12, nameData)
        a.raw(0xC0, instance).record(16, Answer().texts("id=0123456789abcdef", "md=Chromecast", "fn=$friendly", "ca=201221", "novalue"))
        a.raw(0xC0, instance).record(33, Answer().short(0).short(0).short(port).name("host-1.local"))
        a.name("host-1.local").record(1, Answer().raw(*address.toIntArray()))
        return a.bytes()
    }

    @Test fun aDeviceSaysItsNameAndAddress() {
        val bytes = answer()
        assertEquals(
            listOf(CastDevice("0123456789abcdef", "Salotto TV", "Chromecast", InetAddress.getLoopbackAddress(), 8009)),
            CastDiscovery.read(bytes, bytes.size),
        )
    }

    @Test fun aStrangeNameIsOneLine() {
        val bytes = answer(friendly = "Cucina\n\u202E" + "x".repeat(150))
        assertEquals("Cucina" + "x".repeat(54), CastDiscovery.read(bytes, bytes.size).single().name)
    }

    @Test fun whatIsntAnAnswerIsNothing() {
        val bytes = answer()
        for (cut in bytes.indices) CastDiscovery.read(bytes, cut)
        val random = java.util.Random(1)
        repeat(50_000) {
            val spoiled = bytes.copyOf()
            repeat(1 + random.nextInt(4)) { spoiled[random.nextInt(spoiled.size)] = random.nextInt(256).toByte() }
            CastDiscovery.read(spoiled, spoiled.size)
        }
        // A name that refers to itself.
        assertEquals(emptyList<CastDevice>(), CastDiscovery.read(Answer().short(0).short(0x8400).short(0).short(1).short(0).short(0).raw(0xC0, 12).bytes(), 14))
        assertEquals(emptyList<CastDevice>(), CastDiscovery.read(CastDiscovery.question(), CastDiscovery.question().size))
    }

    @Test fun askedAndAnswered() {
        val home = InetAddress.getLoopbackAddress()
        DatagramSocket(InetSocketAddress(home, 0)).use { device ->
            val questions = CopyOnWriteArrayList<ByteArray>()
            Thread {
                runCatching {
                    while (true) {
                        val packet = DatagramPacket(ByteArray(500), 500)
                        device.receive(packet)
                        questions += packet.data.copyOf(packet.length)
                        // One that speaks for someone else's address, then its own (the first question gets lost).
                        if (questions.size > 1) for (bytes in listOf(answer(friendly = "Altro", address = listOf(192, 168, 1, 66)), answer()))
                            device.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
                    }
                }
            }.apply { isDaemon = true }.start()
            val found = CopyOnWriteArrayList<CastDevice>()
            runBlocking {
                val looking = launch { CastDiscovery.look(listOf(home to InetSocketAddress(home, device.localPort))) { found += it } }
                val end = System.nanoTime() + 5_000_000_000
                while (found.isEmpty() && System.nanoTime() < end) delay(10)
                looking.cancel()
            }
            assertEquals("Salotto TV", found.first().name)
            assertTrue(found.none { it.name == "Altro" })
            assertTrue(questions.first().contentEquals(CastDiscovery.question()))
        }
    }
}
