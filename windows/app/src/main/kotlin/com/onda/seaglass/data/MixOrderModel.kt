package com.onda.seaglass.data

import com.onda.seaglass.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * "Ordina per il mix" on a playlist: its songs looked at one by one, and the order suggested so far. The playlist itself is
 * never touched: what is saved is a new one. The same file on Android and Windows.
 */
class MixOrderModel(
    val tracks: List<Track>,
    /** Whether the song's audio is here, to be analysed. */
    val onDevice: (Track) -> Boolean,
    private val features: suspend (Track) -> MixFeatures?,
) {
    data class State(
        val mode: MixOrderMode = MixOrderMode.SMOOTH,
        val features: Map<Int, MixFeatures> = emptyMap(),
        val result: MixOrder.Result,
        /** How many of the songs on the device were looked at, of how many. */
        val looked: Int = 0,
        val toLook: Int = 0,
        val running: Boolean = true,
    ) {
        val summary = MixOrder.summary(result.order, features)
        val before = MixOrder.summary(result.order.sorted(), features)
        private val energies = features.values.mapNotNull { it.energy }

        fun energyLevel(position: Int): Int? = features[position]?.energy?.let { MixOrder.energyLevel(it, energies) }
    }

    private val _state = MutableStateFlow(State(result = MixOrder.Result(emptyList(), tracks.indices.toList()), toLook = tracks.count(onDevice)))
    val state: StateFlow<State> = _state

    /** Looks at every song; stopped by cancelling it, and what was found stays. */
    suspend fun analyse() {
        for ((position, track) in tracks.withIndex()) {
            val found = features(track)
            val here = onDevice(track)
            if (found != null) refresh(_state.value.features + (position to found))
            if (here) _state.value = _state.value.let { it.copy(looked = minOf(it.toLook, it.looked + 1)) }
        }
        _state.value = _state.value.copy(running = false)
    }

    suspend fun choose(mode: MixOrderMode) {
        _state.value = _state.value.copy(mode = mode)
        refresh(_state.value.features)
    }

    private suspend fun refresh(features: Map<Int, MixFeatures>) {
        val mode = _state.value.mode
        val result = withContext(Dispatchers.Default) { MixOrder.suggest(tracks.indices.map { MixOrder.Item(it, features[it]) }, mode) }
        // (Another way of ordering may have been chosen meanwhile: that one's own order comes.)
        if (_state.value.mode == mode) _state.value = _state.value.copy(features = features, result = result)
        else refresh(features)
    }

    /** Every song of the playlist, in the order suggested. */
    fun ordered(): List<Track> = state.value.result.order.map { tracks[it] }

    /** The name of the new playlist. */
    fun title(playlist: String): String = "$playlist · ${state.value.mode.title}"
}
