package com.onda.seaglass.audio

import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.PartyPhase
import com.onda.seaglass.data.PartyStatus
import com.onda.seaglass.data.SongCache
import com.onda.seaglass.model.Track
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Modalità serata in the player: AutoMix whatever is chosen, and the coming songs in order, the next and the added ones left alone. */
class PartySessionTest {
    /** Twenty seconds of a kick on every beat over a chord, as a WAV file. */
    private fun song(bpm: Double, level: Double): ByteArray {
        val rate = 48_000
        val seconds = 20
        val data = ByteBuffer.allocate(44 + rate * seconds * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + rate * seconds * 4).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(rate * seconds * 4)
        for (i in 0 until rate * seconds) {
            val t = i.toDouble() / rate
            val since = t % (60 / bpm)
            val kick = 0.6 * sin(2 * PI * (55 + 90 * exp(-since * 40)) * since) * exp(-since * 18)
            val value = ((kick + 0.2 * sin(2 * PI * 220 * t)) * level * 32767).toInt().toShort()
            data.putShort(value).putShort(value)
        }
        return data.array()
    }

    private fun until(seconds: Int, condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < end) {
            if (condition()) return true
            Thread.sleep(10)
        }
        return condition()
    }

    private val tracks = List(7) { Track("partysong0$it", "Brano $it", listOf("Artista"), duration = 20.0) }
    private val radio = Prefs.autoRadio.value

    @BeforeTest
    fun before() {
        Player.headless = true
        Player.headlessSpeed = 1.0
        Player.init()
        Prefs.autoRadio.value = false
        Prefs.transition.value = "none"
        // (Each a little louder than the one before; the last is on nobody's computer.)
        tracks.dropLast(1).forEachIndexed { i, track -> SongCache.store(track.videoId, "wav", song(120.0, 0.9 - i * 0.14)) }
    }

    @AfterTest
    fun after() {
        PartySession.setOn(false)
        Player.pause()
        Player.clearUpcoming()
        Prefs.partyAutomatic.value = true
        Prefs.autoRadio.value = radio
        Prefs.transition.value = "crossfade"
    }

    @Test
    fun theSongsKnownAreLookedAtWithoutTheNetwork() = runBlocking {
        val features = assertNotNull(PartySession.features(tracks[0]))
        assertEquals(120.0, assertNotNull(features.tempo), 1.0)
        assertTrue(assertNotNull(features.energy) > assertNotNull(PartySession.features(tracks[5])?.energy) + 6, "the quieter song has less energy")
        assertNull(PartySession.features(tracks[6]), "a song that isn't here")
        assertNull(PartySession.features(tracks[0].copy(podcastId = "")), "an episode")
    }

    @Test
    fun theComingSongsArePutInOrder() {
        Prefs.partyAutomatic.value = true
        Player.play(tracks.take(1) + tracks.drop(2), 0)
        Player.playNext(tracks[1])
        val before = Player.state.value.queue
        assertEquals("none", PartySession.transition)
        assertNull(PartySession.phase())

        PartySession.setOn(true)
        assertEquals("automix", PartySession.transition, "whatever is chosen")
        assertEquals(PartyPhase.WARM_UP, PartySession.phase(), "the evening starts from its beginning")
        assertTrue(until(60) { PartySession.status.value is PartyStatus.Ordered }, "in order: ${PartySession.status.value}")
        assertEquals(PartyStatus.Ordered(4, 5), PartySession.status.value, "all but the one that isn't here")
        val after = Player.state.value.queue
        assertEquals(before.take(2), after.take(2), "what plays and what was added to play next stay")
        assertEquals(before.toSet(), after.toSet(), "the same entries")
        assertTrue(PartySession.reordered, "an album's songs would be mixed now")
        assertEquals(tracks[6], after.last().track, "a song not analysed keeps its place")
        assertEquals(tracks[5], after[2].track, "Aperitivo starts from the calmest: ${after.map { it.track.title }}")

        PartySession.setOn(false)
        assertEquals("none", PartySession.transition, "off, what was chosen plays again")
        assertEquals(after, Player.state.value.queue)
    }

    @Test
    fun aQueueThatChangedIsLeftAlone() {
        Player.play(tracks.take(6), 0)
        val stretch = assertNotNull(Player.partyStretch(40))
        assertEquals(tracks.subList(2, 6), stretch.entries.map { it.track })
        assertEquals(tracks[1], stretch.before)
        Player.removeFromQueue(stretch.entries[1].id)
        val queue = Player.state.value.queue
        assertTrue(!Player.reorderUpcoming(stretch, listOf(3, 2, 1, 0)))
        assertEquals(queue, Player.state.value.queue)
        assertTrue(Player.reorderUpcoming(assertNotNull(Player.partyStretch(40)), listOf(2, 0, 1)))
        assertEquals(listOf(5, 2, 4).map { tracks[it] }, Player.state.value.queue.drop(2).map { it.track })
        Player.clearUpcoming()
        assertNull(Player.partyStretch(40), "nothing to put in order")
    }
}
