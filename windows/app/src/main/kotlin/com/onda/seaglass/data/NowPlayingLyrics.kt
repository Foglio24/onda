package com.onda.seaglass.data

import com.onda.seaglass.audio.Player
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The playing song's lyrics, fetched when the song changes: one request per song, none per tick. */
object NowPlayingLyrics {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<LyricsState>(LyricsState.Unavailable)
    /** What the screens show: the lyrics found, moved by the song's [delay]. */
    val state: StateFlow<LyricsState> = _state
    /** The lyrics as their source has them. */
    @Volatile private var found: LyricsState = LyricsState.Unavailable
    private val _delay = MutableStateFlow(0.0)
    /** How much later than written the song's lyrics come, in seconds. */
    val delay: StateFlow<Double> = _delay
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
        all?.firstOrNull { it.id == _chosen.value } ?: all?.firstOrNull { it.state == found }

    @Synchronized internal fun show(lyrics: LyricsState, delay: Double = _delay.value) {
        found = lyrics
        _delay.value = delay
        _state.value = lyrics.delayed(delay)
    }

    private suspend fun find(track: Track) {
        val lyrics = runCatching { Lyrics.lyrics(track) }.getOrDefault(LyricsState.Unavailable)
        // Stopped for another song in the meantime: that song's lyrics aren't to be touched.
        currentCoroutineContext().ensureActive()
        show(lyrics)
    }

    /** "Tempo del testo": the song's lyrics [seconds] later than written, now and whenever it plays. */
    fun moveTo(seconds: Double) {
        val track = Player.state.value.current ?: return
        LyricsDelays[track.videoId] = seconds
        show(found, LyricsDelays[track.videoId])
    }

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
        // Another version has times of its own.
        LyricsDelays[track.videoId] = 0.0
        show(version?.state ?: LyricsState.Loading, 0.0)
        job = scope.launch {
            Lyrics.choose(track, version)
            if (version == null) find(track)
        }
    }

    /** Keeps [text], typed over the lyrics of [track], as the user's own, and shows it if the song still plays. */
    fun write(track: Track, over: LyricsState, text: String) {
        val written = LyricsEditing.corrected(over, text) ?: return
        val shown = Player.state.value.current?.videoId == track.videoId
        if (shown) {
            job?.cancel()
            _chosen.value = LyricsVersion.OWN
            _versions.value = _versions.value?.let { all -> listOf(LyricsVersion.written(written)) + all.filterNot { it.id == LyricsVersion.OWN } }
            show(written)
        }
        scope.launch { Lyrics.write(track, written) }
    }

    /** Deletes the lyrics the user wrote for [track]: Seaglass chooses again. */
    fun removeOwn(track: Track) {
        scope.launch {
            Lyrics.write(track, null)
            if (Player.state.value.current?.videoId != track.videoId) return@launch
            _versions.value = _versions.value?.filterNot { it.id == LyricsVersion.OWN }
            choose(null)
        }
    }

    /** The lyrics as their source has them, for the editor. */
    val asWritten: LyricsState get() = found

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
                    show(LyricsState.Unavailable, 0.0)
                    return@collect
                }
                show(LyricsState.Loading, LyricsDelays[track.videoId])
                job = scope.launch { find(track) }
            }
        }
    }
}
