package com.onda.seaglass.audio

import com.onda.seaglass.account.Account
import com.onda.seaglass.audio.automix.AutoMix
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.data.MixFeatures
import com.onda.seaglass.data.PartyMode
import com.onda.seaglass.data.PartyOrder
import com.onda.seaglass.data.PartyPhase
import com.onda.seaglass.data.PartyStatus
import com.onda.seaglass.data.SongCache
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Modalità serata as it goes (see [PartyMode]), as the iPhone's and Android's: turned on and off, the moment the next mix is
 * planned for, and the coming songs put in order. The songs are looked at one by one, only those on this computer or already
 * analysed: nothing is downloaded for it, and nothing runs once they are in order. From the main thread.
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

    /** Whether the queue playing was put in the evening's order: an album's songs in it don't follow the album any more. */
    @Volatile
    var reordered = false

    val active: Boolean get() = Prefs.partyOn.value && Account.unlocks()

    /** "Passaggio tra i brani" as it plays: Modalità serata always mixes, whatever is chosen. */
    val transition: String get() = if (active) "automix" else Prefs.transition.value

    /** The moment to plan a mix for; null while Modalità serata is off. */
    fun phase(): PartyPhase? = if (active) PartyMode.phase(Prefs.party, System.currentTimeMillis()) else null

    fun setOn(on: Boolean) {
        if (Prefs.partyOn.value == on) return
        if (on) Prefs.partyStart.value = System.currentTimeMillis().toDouble()
        Prefs.partyOn.value = on
        job?.cancel()
        _status.value = PartyStatus.Idle
        if (on && Prefs.partyReorder.value) reorderNow()
    }

    /** The evening starts again, from Aperitivo. */
    fun restartArc() {
        Prefs.partyStart.value = System.currentTimeMillis().toDouble()
    }

    fun setHours(hours: Int) {
        if (Prefs.partyHours.value == hours) return
        Prefs.partyHours.value = hours
        restartArc()
    }

    /** A new queue plays: its songs are put in order too, when that is on. */
    fun queueStarted() {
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
            val stretch = Player.partyStretch(LIMIT)
            if (stretch == null) {
                _status.value = PartyStatus.NothingToOrder
                return@launch
            }
            val tracks = stretch.entries.map { it.track }
            val items = tracks.mapIndexed { index, track ->
                _status.value = PartyStatus.Analysing(index, tracks.size)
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
            _status.value = if (Player.reorderUpcoming(stretch, order)) PartyStatus.Ordered(placed, tracks.size) else PartyStatus.QueueChanged
        }
    }

    /** The song's file on this computer: one of the user's own, a download or the cache's. */
    fun file(track: Track): File? = LocalMusic.file(track) ?: Downloads.file(track.videoId) ?: SongCache.file(track.videoId)

    /** What AutoMix knows of a song on this computer, or from an earlier listen. */
    suspend fun features(track: Track): MixFeatures? =
        if (track.isPodcastEpisode) null else withContext(Dispatchers.IO) { AutoMix.features(track.videoId, file(track)) }
}
