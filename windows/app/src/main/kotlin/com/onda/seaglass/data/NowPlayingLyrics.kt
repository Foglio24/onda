package com.onda.seaglass.data

import com.onda.seaglass.audio.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The playing song's lyrics, fetched when the song changes: one request per song, none per tick. */
object NowPlayingLyrics {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<LyricsState>(LyricsState.Unavailable)
    val state: StateFlow<LyricsState> = _state
    private var job: Job? = null

    private val _versions = MutableStateFlow<List<LyricsVersion>?>(null)
    /** Every version of the song's lyrics that was found ("Fonte del testo"); null until they've been looked for. */
    val versions: StateFlow<List<LyricsVersion>?> = _versions
    private val _chosen = MutableStateFlow<String?>(null)
    /** The version picked for this song; null when Seaglass chooses. */
    val chosen: StateFlow<String?> = _chosen
    private var searching: Job? = null

    /** The version shown, among [all]. */
    fun current(all: List<LyricsVersion>?): LyricsVersion? =
        all?.firstOrNull { it.id == _chosen.value } ?: all?.firstOrNull { it.state == _state.value }

    /** Looks for the song's other versions, the first time they're asked for. */
    fun findVersions() {
        val track = Player.state.value.current ?: return
        // None found is looked for again: the connection may have been missing.
        if (!_versions.value.isNullOrEmpty() || searching?.isActive == true) return
        searching = scope.launch {
            val found = runCatching { Lyrics.versions(track) }.getOrDefault(emptyList())
            if (Player.state.value.current?.videoId == track.videoId) _versions.value = found
        }
    }

    /** Shows [version] now and whenever the song plays; null: Seaglass chooses again. */
    fun choose(version: LyricsVersion?) {
        val track = Player.state.value.current ?: return
        job?.cancel()
        _chosen.value = version?.id
        _state.value = version?.state ?: LyricsState.Loading
        job = scope.launch {
            Lyrics.choose(track, version)
            if (version == null) _state.value = runCatching { Lyrics.lyrics(track) }.getOrDefault(LyricsState.Unavailable)
        }
    }

    /** "Prova un'altra fonte": the version after the one shown, round and round. */
    fun tryAnother() {
        val all = _versions.value?.takeIf { it.isNotEmpty() } ?: return
        choose(all[(all.indexOf(current(all)) + 1) % all.size])
    }

    fun init() {
        scope.launch {
            Player.state.map { it.current }.distinctUntilChanged { a, b -> a?.videoId == b?.videoId }.collect { track ->
                job?.cancel()
                searching?.cancel()
                _versions.value = null
                _chosen.value = track?.let { com.onda.seaglass.core.Prefs.lyricsChoice(it.videoId) }
                if (track == null) {
                    _state.value = LyricsState.Unavailable
                    return@collect
                }
                _state.value = LyricsState.Loading
                job = scope.launch {
                    _state.value = runCatching { Lyrics.lyrics(track) }.getOrDefault(LyricsState.Unavailable)
                }
            }
        }
    }
}
