package com.onda.seaglass.playback

import com.onda.seaglass.account.Account
import com.onda.seaglass.data.MixFeatures
import com.onda.seaglass.data.PartyMode
import com.onda.seaglass.data.PartyOrder
import com.onda.seaglass.data.PartyPhase
import com.onda.seaglass.data.PartyStatus
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.automix.AutoMixLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Modalità serata as it goes (see [PartyMode]), as the iPhone's: turned on and off, the moment the next mix is planned for,
 * and the coming songs put in order. The songs are looked at one by one, only those downloaded or already analysed: nothing
 * is downloaded for it, and nothing runs once they are in order. From the main thread.
 */
object PartySession {
    /** How many coming songs are looked at, at most. */
    private const val LIMIT = 40
    /** A queue that has just started loads its first song before its others are looked at. */
    private const val SETTLE = 3_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private val _status = MutableStateFlow<PartyStatus>(PartyStatus.Idle)
    val status: StateFlow<PartyStatus> = _status

    /** Goes up when a setting that changes the mixes does, so that the next one is planned again. */
    @Volatile
    var settingsVersion = 0
        private set

    /** Whether the queue playing was put in the evening's order: an album's songs in it don't follow the album any more. */
    @Volatile
    var reordered = false

    /** Whether an album's songs one after the other stay as the album has them: always while Modalità serata is off. */
    fun leavesAlbums(): Boolean =
        !active || PlayerController.state.value.let { PartyMode.playsAlbum(it.playlistId != null, it.shuffle, reordered) }

    val active: Boolean get() = Prefs.partyOn.value && Account.unlocks()

    /** The moment to plan a mix for; null while Modalità serata is off. */
    fun phase(): PartyPhase? = if (active) PartyMode.phase(Prefs.party, System.currentTimeMillis()) else null

    fun setOn(on: Boolean) {
        if (Prefs.partyOn.value == on) return
        if (on) Prefs.partyStart.set(System.currentTimeMillis())
        Prefs.partyOn.set(on)
        settingsVersion++
        job?.cancel()
        _status.value = PartyStatus.Idle
        if (on && Prefs.partyReorder.value) reorderNow()
    }

    /** The evening starts again, from Aperitivo. */
    fun restartArc() {
        Prefs.partyStart.set(System.currentTimeMillis())
        settingsVersion++
    }

    fun setHours(hours: Int) {
        Prefs.partyHours.set(hours)
        restartArc()
    }

    fun setAutomatic(on: Boolean) {
        Prefs.partyAutomatic.set(on)
        settingsVersion++
    }

    fun setPhase(phase: PartyPhase) {
        Prefs.partyPhase.set(phase)
        settingsVersion++
    }

    /** A new queue plays: its songs are put in order too, when that is on. */
    fun queueStarted() {
        reordered = false
        // (Whatever was being looked at was the queue before.)
        job?.cancel()
        _status.value = PartyStatus.Idle
        if (active && Prefs.partyReorder.value) order(after = SETTLE)
    }

    fun reorderNow() = order(after = 0)

    private fun order(after: Long) {
        if (!active) return
        job?.cancel()
        job = scope.launch {
            delay(after)
            val stretch = PlayerController.partyStretch(LIMIT)
            if (stretch == null) {
                _status.value = PartyStatus.NothingToOrder
                return@launch
            }
            val total = stretch.tracks.size
            val items = stretch.tracks.mapIndexed { index, track ->
                _status.value = PartyStatus.Analysing(index, total)
                PartyOrder.Item(index, features(track), track.duration)
            }
            val placed = items.count { it.features?.energy != null }
            if (placed < 2) {
                _status.value = PartyStatus.NoneAnalysed
                return@launch
            }
            val before = stretch.before?.let { features(it) }
            val arc = PartyOrder.arc(Prefs.party, System.currentTimeMillis(), stretch.ahead)
            val order = withContext(Dispatchers.Default) { PartyOrder.arrange(items, arc, before) }
            _status.value = if (PlayerController.reorderUpcoming(stretch, order)) PartyStatus.Ordered(placed, total) else PartyStatus.QueueChanged
        }
    }

    /** What AutoMix knows of a song on the phone, or from an earlier listen. */
    suspend fun features(track: Track): MixFeatures? = if (track.isPodcastEpisode) null else AutoMixLibrary.features(track.videoId)
}
