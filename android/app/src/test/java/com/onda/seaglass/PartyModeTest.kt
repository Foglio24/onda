package com.onda.seaglass

import com.onda.seaglass.data.MixFeatures
import com.onda.seaglass.data.MixOrder
import com.onda.seaglass.data.MixOrderMode
import com.onda.seaglass.data.MixOrderModel
import com.onda.seaglass.data.PartyMode
import com.onda.seaglass.data.PartyOrder
import com.onda.seaglass.data.PartyPhase
import com.onda.seaglass.model.Track
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln
import kotlin.random.Random

/** "Ordina per il mix" and Modalità serata's order and arc, as the iPhone's MixOrderCheck and PartyModeCheck. */
class PartyModeTest {
    private fun features(tempo: Double?, camelot: Int?, minor: Boolean, energy: Double?) = MixFeatures(tempo, camelot, minor, energy)

    @Test
    fun tempoAndKeyDistances() {
        assertEquals("half and double tempo are the same beat", 0.0, MixOrder.tempoDistance(70.0, 140.0) + MixOrder.tempoDistance(140.0, 70.0), 1e-12)
        assertEquals(ln(128.0 / 124), MixOrder.tempoDistance(124.0, 128.0), 1e-12)
        assertEquals("8A and 8B", 1, MixOrder.camelotDistance(8, true, 8, false))
        assertEquals("round the wheel", 1, MixOrder.camelotDistance(12, false, 1, false))
        assertEquals(5, MixOrder.camelotDistance(8, false, 3, false))
        // C major 8B, A minor 8A, G major 9B, F sharp minor 11A, E major 12B.
        assertEquals(listOf(8, 8, 9, 11, 12), listOf(0 to false, 9 to true, 7 to false, 6 to true, 4 to false).map { (key, minor) -> MixFeatures.camelot(key, minor) })
        val near = features(124.0, 8, false, -10.0)
        val far = features(90.0, 3, true, -10.0)
        val blank = features(null, null, false, -10.0)
        assertEquals("what isn't known costs the same beside any song", MixOrder.cost(near, blank), MixOrder.cost(far, blank), 1e-12)
        assertTrue(MixOrder.cost(near, near) < MixOrder.cost(near, far))
        assertNull(MixOrder.tempoClose(near, blank))
        assertNull(MixOrder.keysMatch(near, blank))
    }

    /** The iPhone check's playlist: six songs analysed (the last without a tempo), three that aren't. */
    private val playlist = listOf(
        features(128.0, 8, false, -9.0), features(100.0, 3, false, -15.0), features(126.0, 9, false, -8.0), null,
        features(102.0, 10, false, -16.0), null, features(124.0, 9, true, -10.0), null, features(null, 4, false, -19.0),
    ).mapIndexed { position, known -> MixOrder.Item(position, known) }

    private fun known(items: List<MixOrder.Item>) = items.mapNotNull { item -> item.features?.let { item.position to it } }.toMap()

    @Test
    fun aSmoothOrder() {
        val known = known(playlist)
        val smooth = MixOrder.suggest(playlist, MixOrderMode.SMOOTH)
        assertEquals("every song once", playlist.indices.toList(), smooth.order.sorted())
        assertEquals("those not analysed at the end", listOf(3, 5, 7), smooth.unplaced)
        assertEquals("from the playlist's first song", 0, smooth.placed.first())
        val own = playlist.map { it.position }.filter { it in known }
        assertTrue(MixOrder.totalCost(smooth.placed, known) <= MixOrder.totalCost(own, known))
        assertTrue(MixOrder.summary(smooth.order, known).tempoClose >= MixOrder.summary(playlist.indices.toList(), known).tempoClose)
        assertEquals("the same every time", smooth, MixOrder.suggest(playlist, MixOrderMode.SMOOTH))
        val fast = listOf(0, 2, 6).map(smooth.placed::indexOf)
        val slow = listOf(1, 4).map(smooth.placed::indexOf)
        assertTrue("close tempos together: ${smooth.placed}", fast.max() - fast.min() == 2 && slow.max() - slow.min() == 1)
    }

    @Test
    fun aRisingOrder() {
        val rising = MixOrder.suggest(playlist, MixOrderMode.RISING)
        val energies = rising.placed.map { playlist[it].features!!.energy!! }
        assertEquals(energies.sorted(), energies)
        assertEquals(listOf(3, 5, 7), rising.unplaced)
        val twice = listOf(features(120.0, 1, false, -10.0), features(120.0, 1, false, -10.0), features(118.0, 2, false, -12.0))
            .mapIndexed { position, known -> MixOrder.Item(position, known) }
        assertEquals("between equals, the playlist's order", listOf(2, 0, 1), MixOrder.suggest(twice, MixOrderMode.RISING).placed)
        assertEquals("a song listed twice is kept twice", listOf(0, 1, 2), MixOrder.suggest(twice, MixOrderMode.SMOOTH).order.sorted())
        val none = List(5) { MixOrder.Item(it, null) }
        assertEquals(listOf(0, 1, 2, 3, 4), MixOrder.suggest(none, MixOrderMode.SMOOTH).order)
        assertTrue(MixOrder.suggest(emptyList(), MixOrderMode.RISING).order.isEmpty())
        assertEquals(listOf(1, 3, 5), listOf(-20.0, -15.0, -10.0).map { MixOrder.energyLevel(it, listOf(-20.0, -15.0, -10.0)) })
        assertEquals("all alike", 3, MixOrder.energyLevel(-10.0, listOf(-10.0, -10.2)))
    }

    @Test
    fun aLongPlaylist() {
        val random = Random(7)
        val long = List(400) { position ->
            MixOrder.Item(
                position,
                if (random.nextInt(10) == 0) null else features(
                    if (random.nextBoolean()) random.nextDouble(80.0, 175.0) else null, if (random.nextBoolean()) random.nextInt(1, 13) else null,
                    random.nextBoolean(), random.nextDouble(-20.0, -6.0),
                ),
            )
        }
        val started = System.nanoTime()
        val order = MixOrder.suggest(long, MixOrderMode.SMOOTH)
        assertTrue("quickly", System.nanoTime() - started < 5_000_000_000)
        assertEquals(long.indices.toList(), order.order.sorted())
        val known = known(long)
        assertTrue(MixOrder.totalCost(order.placed, known) <= MixOrder.totalCost(known.keys.sorted(), known))
    }

    /** Thirty songs of one tempo and key, their energies spread and shuffled: only the evening orders them. */
    private val spread = List(30) { PartyOrder.Item(it, features(124.0, 8, false, -20 + (it * 7) % 30 * 0.5), 210.0) }
    private fun energies(order: List<Int>) = order.map { spread[it].features!!.energy!! }

    @Test
    fun theComingSongsFollowTheEvening() {
        val arc = PartyOrder.Arc.Evening(0.0, 2 * 3600.0)
        val evening = PartyOrder.arrange(spread, arc, null)
        assertEquals("every song once", spread.indices.toList(), evening.sorted())
        val energies = energies(evening)
        assertTrue("the energy rises: $energies", energies.takeLast(10).average() - energies.take(10).average() > 5)
        assertEquals("the same every time", evening, PartyOrder.arrange(spread, arc, null))
        val peak = energies(PartyOrder.arrange(spread, PartyOrder.Arc.Moment(PartyPhase.PEAK), null))
        val warm = energies(PartyOrder.arrange(spread, PartyOrder.Arc.Moment(PartyPhase.WARM_UP), null))
        assertTrue("high from the start at the peak", peak.take(6).average() > warm.take(6).average() + 5)
    }

    @Test
    fun songsNotAnalysedKeepTheirPlaces() {
        val mixed = spread.toMutableList()
        mixed[3] = PartyOrder.Item(3, null, null)
        mixed[10] = PartyOrder.Item(10, features(124.0, null, false, null), 200.0)
        mixed[29] = PartyOrder.Item(29, null, 180.0)
        val order = PartyOrder.arrange(mixed, PartyOrder.Arc.Evening(0.4, 3600.0), features(124.0, 8, false, -12.0))
        assertEquals(mixed.indices.toList(), order.sorted())
        assertEquals(listOf(3, 10, 29), listOf(order[3], order[10], order[29]))
        val neighbours = listOf(features(90.0, 3, true, -10.0), features(125.0, 8, false, -10.0), features(100.0, 1, true, -10.0))
            .mapIndexed { position, known -> PartyOrder.Item(position, known, 200.0) }
        assertEquals("125 BPM in 8B after 124 in 8B", 1, PartyOrder.arrange(neighbours, PartyOrder.Arc.Moment(PartyPhase.WARM_UP), features(124.0, 8, false, -10.0)).first())
    }

    @Test
    fun theEveningsArc() {
        assertEquals(
            listOf(PartyPhase.WARM_UP, PartyPhase.WARM_UP, PartyPhase.FLOOR, PartyPhase.FLOOR, PartyPhase.PEAK, PartyPhase.PEAK),
            listOf(0.0, 0.29, 0.3, 0.74, 0.75, 1.0).map(PartyMode::phase),
        )
        val now = 2_000_000_000_000
        val hour = 3_600_000L
        val settings = PartyMode.Settings(on = true)
        assertEquals("not started", 0.0, PartyMode.progress(settings, now), 0.0)
        assertEquals("an hour into two", 0.5, PartyMode.progress(settings.copy(start = now - hour), now), 1e-9)
        assertEquals("past its hours", 1.0, PartyMode.progress(settings.copy(start = now - 5 * hour), now), 0.0)
        assertEquals("a clock changed", 0.0, PartyMode.progress(settings.copy(start = now + hour), now), 0.0)
        val chosen = settings.copy(automatic = false, phase = PartyPhase.PEAK, start = now - 60_000)
        assertEquals("by hand, whatever the time", PartyPhase.PEAK, PartyMode.phase(chosen, now))
        assertEquals(PartyPhase.WARM_UP, PartyMode.phase(chosen.copy(automatic = true), now))
        assertEquals(PartyOrder.Arc.Moment(PartyPhase.PEAK), PartyOrder.arc(chosen, now, 100.0))
        assertEquals(0.55, (PartyOrder.arc(settings.copy(start = now - hour), now, 360.0) as PartyOrder.Arc.Evening).progress, 1e-9)
        for (song in 0 until 12) {
            for (progress in listOf(0.0, 0.5, 1.0)) assertTrue(PartyMode.targetEnergy(progress, song) in 0.0..1.0)
            for (phase in PartyPhase.entries) assertTrue(PartyMode.targetEnergy(phase, song) in 0.0..1.0)
        }
    }

    /** Another way chosen while the songs are looked at: none of what was found is lost. */
    @Test
    fun choosingWhileLooking() = runBlocking {
        val tracks = List(24) { Track("canzone00${it + 10}", "Brano $it", listOf("Artista")) }
        val known = tracks.withIndex().associate { (at, track) -> track to features(100.0 + at, at % 12 + 1, false, -20.0 + at % 7) }
        val model = MixOrderModel(tracks, { true }) { track -> known[track].also { yield() } }
        val looking = launch { model.analyse() }
        repeat(30) {
            model.choose(if (it % 2 == 0) MixOrderMode.RISING else MixOrderMode.SMOOTH)
            yield()
        }
        looking.join()
        assertEquals("every song found", 24, model.state.value.features.size)
        assertEquals(MixOrder.suggest(tracks.indices.map { MixOrder.Item(it, known[tracks[it]]) }, MixOrderMode.SMOOTH), model.state.value.result)
    }

    @Test
    fun anAlbumInTheEvening() {
        assertTrue(PartyMode.playsAlbum(inPlaylist = false, shuffled = false, reordered = false))
        for ((playlist, shuffled, reordered) in listOf(Triple(true, false, false), Triple(false, true, false), Triple(false, false, true))) {
            assertTrue(!PartyMode.playsAlbum(playlist, shuffled, reordered))
        }
    }

    @Test
    fun aPlaylistPutInOrder() = runBlocking {
        val tracks = List(4) { Track("canzone000$it", "Brano $it", listOf("Artista")) }
        val known = mapOf(tracks[0] to features(128.0, 8, false, -9.0), tracks[1] to features(100.0, 3, false, -15.0), tracks[3] to features(126.0, 9, false, -8.0))
        val model = MixOrderModel(tracks, { it != tracks[2] }) { known[it] }
        assertEquals("before anything is known, the playlist's order", tracks, model.ordered())
        model.analyse()
        assertEquals(listOf(tracks[0], tracks[3], tracks[1], tracks[2]), model.ordered())
        val state = model.state.value
        assertEquals(listOf(3, 3, 3), listOf(state.looked, state.toLook, state.features.size))
        assertTrue(!state.running && state.summary.tempoClose == 1 && state.before.tempoClose == 0)
        model.choose(MixOrderMode.RISING)
        assertEquals(listOf(tracks[1], tracks[0], tracks[3], tracks[2]), model.ordered())
        assertEquals(listOf(1, 5, null), listOf(1, 3, 2).map(model.state.value::energyLevel))
    }
}
