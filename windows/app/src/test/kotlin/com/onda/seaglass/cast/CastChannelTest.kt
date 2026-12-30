package com.onda.seaglass.cast

import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** The channel to a Chromecast, whole: `CastBrain` on it, against a made-up device over a real TLS connection. */
class CastChannelTest {
    private val main = Executors.newSingleThreadExecutor { Thread(it, "main-ish").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val happened = CopyOnWriteArrayList<String>()
    private lateinit var brain: CastBrain
    private lateinit var channel: CastChannel
    @Volatile private var volume = -1.0
    private var links = 0

    @After fun over() {
        main.close()
    }

    private fun connect(device: FakeChromecast) = runBlocking(main) {
        channel = CastChannel.open(
            device.device, object : CastChannel.Listener {
                override fun heard(status: CastStatus) = brain.heard(status)
                override fun volume(level: Double, fixed: Boolean) { volume = level }
                override fun gone() { happened += "gone" }
            }, allowed = { it.isLoopbackAddress },
        ) { main.executor.execute(it) }
        brain = CastBrain(
            channel, scope, link = { CastLink("https://a.googlevideo.com/${it.videoId}/${++links}?x=${"y".repeat(1500)}", "audio/mp4", now() + 9999) },
            events = object : CastEvents {
                override fun advanced(key: Any) { happened += "advanced $key" }
                override fun ended() { happened += "ended" }
                override fun failed(error: Exception) { happened += "failed" }
                override fun lost() { happened += "lost" }
                override fun changed() {}
            }, now = ::now,
        )
    }

    private fun now() = System.nanoTime() / 1e9
    private fun <T> onMain(run: () -> T): T = runBlocking { withContext(main) { run() } }
    private fun song(id: String, length: Double) = CastEntry(id, Track(id, "Song $id", listOf("Artist"), album = "Album", duration = length))
    private fun until(what: String, seconds: Double = 6.0, met: () -> Boolean) {
        val end = System.nanoTime() + (seconds * 1e9).toLong()
        while (!met()) {
            assertTrue("$what: $happened", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun aQueue(device: FakeChromecast) {
        connect(device)
        until("the device's volume") { volume == 0.4 }
        onMain { brain.play(song("a", 2.0), 0.5, true); brain.next(song("b", 30.0)) }
        until("the first song") { device.playing == "Song a" && onMain { brain.playing && !brain.loading } }
        until("the next one") { device.inQueue == 2 }
        until("going on by itself") { "advanced b" in happened }
        until("its sound") { onMain { brain.playing && !brain.loading && brain.position > 0.2 } }
        // The song that is over leaves the device's queue: "back" on the television's remote can't bring it back.
        until("the first one gone") { device.inQueue == 1 }
        onMain { brain.pause() }
        until("paused") { device.playerState == "PAUSED" }
        onMain { brain.seek(20.0); brain.resume() }
        until("playing again") { device.playerState == "PLAYING" }
        Thread.sleep(300)
        assertEquals(20.3, onMain { brain.position }, 0.4)
        onMain { brain.next(song("c", 30.0)); }
        until("c") { device.inQueue == 2 }
        onMain { brain.next(song("d", 30.0)) }
        until("d in place of c") { "remove Song c" in device.told && "next Song d" in device.told && device.inQueue == 2 }
        onMain { brain.play(song("e", 0.6), 0.0, true) }
        until("the end") { "ended" in happened }
        val beforeReplacement = listOf(
            "launch CC1AD845", "load Song a 0", "next Song b", "remove Song a", "pause", "seek 20", "play", "next Song c",
        )
        val commands = device.told.toList()
        assertEquals(beforeReplacement, commands.take(beforeReplacement.size))
        // The channel removes c once it knows c's item ID. The status with that ID can arrive after inserting d.
        val replacement = commands.drop(beforeReplacement.size).dropLast(1)
        assertEquals(listOf("next Song d", "remove Song c"), replacement.sorted())
        assertEquals("load Song e 0", commands.last())
        assertEquals(listOf("advanced b", "ended"), happened.toList())
        onMain { channel.close(stopping = true) }
        until("stopped") { !device.hasApp }
        Thread.sleep(200)
        assertEquals(listOf("advanced b", "ended"), happened.toList())
    }

    @Test fun aQueueFromStartToEnd() = FakeChromecast().use(::aQueue)

    /** Older devices: a certificate Java wouldn't take from anyone else, and only the song's address given back. */
    @Test fun anOldDevice() = FakeChromecast(weakCertificate = true, forgetful = true).use(::aQueue)

    /** Someone else's phone has the same plain player open: it's joined, since opened again it would be another one. */
    @Test fun aPlayerAlreadyOpen() = FakeChromecast().use { device ->
        connect(device)
        val first = channel
        connect(device)
        assertEquals(1, device.told.count { it.startsWith("launch") })
        onMain { first.close(); brain.play(song("a", 50.0), 0.0, true) }
        until("playing") { onMain { !brain.loading } }
        assertEquals(emptyList<String>(), happened.toList())
    }

    @Test fun theVolumeIsTheDevices() = FakeChromecast().use { device ->
        connect(device)
        onMain { channel.setVolume(0.7) }
        until("the volume told") { volume == 0.7 }
        assertEquals(0.7, device.volume, 0.001)
    }

    @Test fun aSongItCantPlay() = FakeChromecast().use { device ->
        connect(device)
        device.broken += (1..2).map { "https://a.googlevideo.com/a/$it?x=${"y".repeat(1500)}" }
        onMain { brain.play(song("a", 5.0), 0.0, true) }
        until("the failure") { "failed" in happened }
        Thread.sleep(300)
        assertEquals(listOf("launch CC1AD845", "load Song a 0", "load Song a 0"), device.told.toList())
        assertEquals(listOf("failed"), happened.toList())
    }

    @Test fun anotherRemote() = FakeChromecast().use { device ->
        connect(device)
        onMain { brain.play(song("a", 50.0), 0.0, true) }
        until("playing") { onMain { !brain.loading } }
        Thread.sleep(1_600)
        device.otherPauses()
        until("paused here too") { onMain { !brain.playing } }
        device.otherApp()
        until("lost") { "gone" in happened }
    }

    @Test fun aLostConnectionIsSaidOnce() = FakeChromecast().use { device ->
        connect(device)
        onMain { brain.play(song("a", 50.0), 0.0, true) }
        until("playing") { onMain { !brain.loading } }
        device.unplug()
        until("lost") { "gone" in happened }
        Thread.sleep(200)
        assertEquals(listOf("gone"), happened.toList())
    }

    @Test fun whatIsNotAMessageEndsIt() = FakeChromecast().use { device ->
        connect(device)
        device.shout()
        until("closed") { "gone" in happened }
    }

    /** The certificate nobody vouches for is taken only from an address at home. */
    @Test fun onlyAtHome() {
        for (other in listOf("142.250.180.14", "8.8.8.8", "127.0.0.1", "0.0.0.0", "224.0.0.251", "2001:4860:4860::8888", "::1", "172.32.0.1", "11.0.0.1"))
            assertFalse(other, CastDiscovery.isHome(InetAddress.getByName(other)))
        for (home in listOf("192.168.1.20", "10.0.0.4", "172.16.3.9", "169.254.10.1", "fe80::1", "fd12:3456::1"))
            assertTrue(home, CastDiscovery.isHome(InetAddress.getByName(home)))
        FakeChromecast().use { device ->
            val refused = runCatching {
                runBlocking { CastChannel.open(device.device, object : CastChannel.Listener {
                    override fun heard(status: CastStatus) {}
                    override fun volume(level: Double, fixed: Boolean) {}
                    override fun gone() {}
                }) { it() } }
            }
            assertTrue(refused.isFailure)
            assertEquals(emptyList<String>(), device.told.toList())
        }
    }

    @Test fun messagesAreReadWhateverTheyHold() {
        val message = CastMessage("sender-0", "receiver-0", "urn:x", "{\"è\":\"${"x".repeat(300)}\"}")
        assertEquals(message, CastMessage.decoded(message.encoded()))
        val bytes = message.encoded()
        for (cut in 0 until bytes.size) CastMessage.decoded(bytes.copyOf(cut))
        val random = java.util.Random(1)
        repeat(20_000) { CastMessage.decoded(ByteArray(random.nextInt(60)).also(random::nextBytes)) }
        assertNull(CastMessage.decoded(byteArrayOf(0x12, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x7F)))
    }
}
