package com.onda.seaglass.audio

import com.onda.seaglass.audio.karaoke.Karaoke
import com.onda.seaglass.audio.karaoke.KaraokeMode
import com.onda.seaglass.cast.Cast
import com.onda.seaglass.cast.CastBrain
import com.onda.seaglass.cast.CastEntry
import com.onda.seaglass.core.Log
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.data.SongCache
import com.onda.seaglass.data.Streams
import com.onda.seaglass.model.Track
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.room.RoomAsk
import com.onda.seaglass.room.RoomOutput
import com.onda.seaglass.room.RoomPlayback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/** A song in the queue: the same song can be in it twice, so each entry has its own ID. */
data class QueueEntry(val track: Track, val id: Long = nextEntryId.incrementAndGet(), val added: Boolean = false)

private val nextEntryId = AtomicLong()

/**
 * The player: the queue, what plays and how. It finds each song's sound (a download, the cache
 * of recent songs, a song of the user's own or YouTube's stream), hands it to the [Engine] and
 * opens the next one ahead, so songs follow without a gap or with a crossfade. As on the Mac,
 * the queue goes on by itself with a radio of the last song. State is for the interface: it
 * changes on these calls and on the engine's events, never per audio buffer.
 */
object Player {
    enum class Repeat(val key: String) { OFF("off"), ALL("all"), ONE("one") }

    data class State(
        val queue: List<QueueEntry> = emptyList(),
        val index: Int = -1,
        val isPlaying: Boolean = false,
        val isLoading: Boolean = false,
        /** Seconds, the song's length as the decoder or the catalogue says. */
        val duration: Double = 0.0,
        /** "Opus · 160 kbps", "FLAC", "Download". */
        val format: String? = null,
        val error: String? = null,
        val shuffle: Boolean = false,
        val repeat: Repeat = Repeat.OFF,
        /** Where the queue came from ("Brani preferiti", an album…). */
        val source: String? = null,
        /** The playlist of the user's they were started from, when it was one. */
        val playlistId: String? = null,
        /** When the sleep timer stops the music (epoch milliseconds), or 0. */
        val sleepAt: Long = 0,
        /** The sleep timer waits for the song to end. */
        val sleepAtEnd: Boolean = false,
        /** AutoMix's plan for the next song ("a tempo, 8 battute"), when there is one. */
        val nextMix: String? = null,
    ) {
        val current: Track? get() = queue.getOrNull(index)?.track
        val upcoming: List<QueueEntry> get() = if (index < 0) queue else queue.drop(index + 1)
        val history: List<QueueEntry> get() = if (index <= 0) emptyList() else queue.take(index)

        /** The songs playing were started from this playlist or, for what isn't one, this page. */
        fun plays(playlistId: String?, source: String): Boolean {
            if (current == null) return false
            if (playlistId != null || this.playlistId != null) return playlistId == this.playlistId
            return source.isNotEmpty() && source == this.source
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private val _position = MutableStateFlow(0.0)
    /** Seconds into the song, four times a second while it plays (for the scrubber and lyrics). */
    val position: StateFlow<Double> = _position

    /** A room's music heard from another device ([RoomDeck.show]): where it was at a moment, and whether it goes on. */
    private class Elsewhere(val position: Double, val at: Long, val playing: Boolean)
    @Volatile private var elsewhere: Elsewhere? = null
    /** Where the music is now, wherever it's heard ([position] is told four times a second). */
    val heard: Double get() = remote?.position ?: elsewhere?.let { it.position + if (it.playing) (System.nanoTime() - it.at) / 1e9 else 0.0 } ?: engine.position

    /**
     * The mix the player bar shows: an AutoMix mix coming ([startsIn] seconds, in its last 15) or a
     * mix or crossfade playing ([progress], 0 to 1); [beatMatched] when the beats are matched.
     */
    data class Mix(val startsIn: Int?, val progress: Float, val beatMatched: Boolean, val next: Track?, val description: String?)
    private val _mix = MutableStateFlow<Mix?>(null)
    val mix: StateFlow<Mix?> = _mix

    /** Where in the playing song the next mix or crossfade starts, in seconds, once planned (the progress bar's mark). */
    private val _mixMark = MutableStateFlow<Double?>(null)
    val mixMark: StateFlow<Double?> = _mixMark

    val engine = Engine { if (headless) NullSink(headlessSpeed) else JavaSoundSink(Prefs.outputDevice.value) }

    /** Tests and CI screenshots: no sound card. */
    @Volatile var headless = System.getProperty("seaglass.headless") == "true"
    /** Tests: how many times faster than real time the sound card-less output goes. */
    @Volatile var headlessSpeed = 1.0

    private var loadJob: Job? = null
    private var prepareJob: Job? = null
    private var ticker: Job? = null
    private var sleepJob: Job? = null
    /** The queue entry the engine's next deck plays. */
    @Volatile private var preparedFor: Long = -1
    /** The order before shuffling, to go back to it. */
    private var unshuffled: List<QueueEntry>? = null

    fun init() {
        engine.volume = Prefs.volume.value.toFloat()
        engine.keyLock = Prefs.tempoKeyLock.value
        _state.value = _state.value.copy(shuffle = Prefs.shuffle.value, repeat = Repeat.entries.firstOrNull { it.key == Prefs.repeat.value } ?: Repeat.OFF)
        engine.listener = object : Engine.Listener {
            override fun advanced(next: Deck) {
                scope.launch(Dispatchers.Main) { onAdvanced(next) }
            }
            override fun ended(deck: Deck) {
                scope.launch(Dispatchers.Main) { onEnded() }
            }
            override fun failed(deck: Deck, error: Exception) {
                scope.launch(Dispatchers.Main) { onFailed(error) }
            }
        }
        Karaoke.start(scope, { engine.position }, ::sourceFor)
        scope.launch {
            // "Volume uniforme" and "Livello del volume" change the song that is playing straight
            // away, as on the iPhone, not only the next one.
            combine(Prefs.normalizeVolume.state, Prefs.volumeLevel.state) { _, _ -> }.drop(1).collect { applyVolumeLevel() }
        }
        scope.launch {
            // (Modalità serata, turned on or off, is another choice of it too.)
            combine(Prefs.transition.state, Prefs.partyOn.state) { _, _ -> }.drop(1).collect { withContext(Dispatchers.Main) { transitionChosen() } }
        }
        scope.launch {
            Prefs.crossfadeSeconds.state.collect { applyCrossfade() }
        }
        scope.launch {
            Prefs.episodeSpeed.state.drop(1).collect { withContext(Dispatchers.Main) { applyTempo() } }
        }
        // A change of AutoMix's options plans the queued next mix again, so it lands on this song, not the one after.
        scope.launch {
            combine<Any, List<Any>>(
                listOf(
                    Prefs.liveMix.state, Prefs.mixStyle.state, Prefs.mixLength.state, Prefs.tempoBend.state, Prefs.autoEqualiser.state,
                    Prefs.keepAlbum.state, Prefs.labBass.state, Prefs.labBeatFade.state, Prefs.labEnergy.state,
                    Prefs.partyAutomatic.state, Prefs.partyHours.state, Prefs.partyPhase.state, Prefs.partyStart.state,
                ),
            ) { it.toList() }.drop(1).collect {
                withContext(Dispatchers.Main) {
                    if (autoMix && _state.value.current != null) {
                        preparedFor = -1
                        prepareNext()
                    }
                }
            }
        }
    }

    /** The crossfade's seconds, now and as they change; the bar's mark moves with them. */
    private fun applyCrossfade() {
        engine.crossfade = if (albumRun) 0.0 else crossfadeSeconds()
        val duration = _state.value.duration
        if (_mixMark.value != null && engine.nextTransition == null) {
            _mixMark.value = if (engine.crossfade > 0 && duration > 0) duration - engine.crossfade else null
        }
    }

    /**
     * "Passaggio tra i brani" chosen: it is what plays from this song on. AutoMix's mix, already made, goes
     * with the next song, opened where the mix takes it from: it is opened again. Until 1.15.0 it played all
     * the same. (A mix being heard plays on; the next one is what was chosen.)
     */
    private fun transitionChosen() {
        albumRun = false
        applyCrossfade()
        if (engine.fading) return
        _state.value = _state.value.copy(nextMix = null)
        if (_state.value.current == null) return
        if (engine.nextTransition != null || !localTransitions) engine.queue(null)
        _mixMark.value = null
        preparedFor = -1
        prepareNext()
    }

    /** The next song follows this one as their album has them (AutoMix's "Tieni l'album intero"): no crossfade. */
    @Volatile private var albumRun = false

    /** An episode of a podcast playing or next: no crossfade, no AutoMix (talk isn't mixed into music). */
    private val involvesEpisode: Boolean
        get() {
            val current = _state.value
            val next = current.queue.getOrNull(current.index + 1) ?: current.queue.firstOrNull().takeIf { repeat == Repeat.ALL }
            return current.current?.isPodcastEpisode == true || next?.track?.isPodcastEpisode == true
        }

    private fun crossfadeSeconds(): Double = if (!localTransitions || involvesEpisode) 0.0 else when (PartySession.transition) {
        "crossfade" -> Prefs.crossfadeSeconds.value.coerceIn(1.0, 12.0)
        // AutoMix without a plan (a song it couldn't analyse): a plain crossfade. Without Premium it is a crossfade, of the
        // seconds the settings show.
        "automix" -> if (com.onda.seaglass.account.Account.unlocks()) 6.0 else Prefs.crossfadeSeconds.value.coerceIn(1.0, 12.0)
        else -> 0.0
    }

    /** Two songs of one album (the same album page), as an album played in order has them. */
    private fun sameAlbum(a: Track, b: Track): Boolean {
        val id = a.albumId ?: return false
        return id == b.albumId && a.videoId != b.videoId
    }

    /** AutoMix is on (and unlocked: a Premium feature, as on the iPhone). */
    private val autoMix: Boolean
        get() = localTransitions && !casting && !involvesEpisode && PartySession.transition == "automix" &&
            com.onda.seaglass.account.Account.unlocks()

    // MARK: Playing

    /** Plays [tracks] from [startAt]; with shuffle on, that song first and the rest shuffled. */
    fun play(tracks: List<Track>, startAt: Int = 0, source: String? = null, shuffled: Boolean? = null, playlistId: String? = null) {
        if (tracks.isEmpty()) return
        val shuffle = shuffled ?: _state.value.shuffle
        if (ListenTogether.follows) {
            // (In the order they'd play here: a room's queue has no shuffle of its own.)
            val first = startAt.coerceIn(0, tracks.lastIndex)
            val ordered = if (shuffle) listOf(tracks[first]) + (tracks.filterIndexed { i, _ -> i != first }).shuffled() else tracks
            if (ListenTogether.takes(RoomAsk.Start(ordered, if (shuffle) 0 else first))) return
        } else ListenTogether.takes(RoomAsk.Start(tracks, startAt))
        var entries = tracks.map { QueueEntry(it) }
        var index = startAt.coerceIn(0, entries.lastIndex)
        unshuffled = null
        if (shuffle) {
            unshuffled = entries
            val first = entries[index]
            entries = listOf(first) + (entries - first).shuffled()
            index = 0
        }
        if (shuffled != null) setShuffleFlag(shuffled)
        _state.value = _state.value.copy(queue = entries, index = index, source = source, playlistId = playlistId, error = null)
        PartySession.reordered = false
        load(entries[index])
        PartySession.queueStarted()
    }

    /** The coming songs Modalità serata may put in order, with the song before them and how long until they play. */
    class PartyStretch(val entries: List<QueueEntry>, val before: Track?, val ahead: Double)

    /** Where the songs it may move begin: after the next one, which may already be on its way in, and those added with "Riproduci dopo". */
    private fun partyStart(state: State): Int {
        var at = state.index + 1
        while (at < state.queue.size && state.queue[at].added) at++
        return maxOf(at, state.index + 2)
    }

    /** At most [limit] of them; null when there are fewer than two, or in a room. */
    fun partyStretch(limit: Int): PartyStretch? {
        val current = _state.value
        if (current.current == null || inRoom) return null
        val start = partyStart(current)
        val entries = current.queue.drop(start).take(limit)
        if (entries.size < 2) return null
        val between = current.queue.subList(current.index, start).map { it.track }
        val ahead = between.sumOf { it.duration ?: com.onda.seaglass.data.PartyOrder.TYPICAL_LENGTH } - heard
        return PartyStretch(entries, between.lastOrNull(), ahead.coerceAtLeast(0.0))
    }

    /** Puts the [stretch]'s songs in [order] (their places in it); false, with nothing moved, when the queue changed meanwhile. */
    fun reorderUpcoming(stretch: PartyStretch, order: List<Int>): Boolean {
        val current = _state.value
        val start = current.queue.indexOfFirst { it.id == stretch.entries.first().id }
        if (inRoom || start < partyStart(current) || order.sorted() != stretch.entries.indices.toList()) return false
        val end = start + stretch.entries.size
        if (end > current.queue.size || current.queue.subList(start, end).map { it.id } != stretch.entries.map { it.id }) return false
        if (order != stretch.entries.indices.toList()) PartySession.reordered = true
        _state.value = current.copy(queue = current.queue.take(start) + order.map { stretch.entries[it] } + current.queue.drop(end))
        prepareNext()
        return true
    }

    fun toggle() {
        if (_state.value.isPlaying) pause() else resume()
    }

    fun pause() {
        if (!ListenTogether.takes(RoomAsk.Pause)) pausePlayer()
    }

    fun resume() {
        if (!ListenTogether.takes(RoomAsk.Play)) resumePlayer()
    }

    /** The sleep timer's pause and the volume's: in a room only for who set them. */
    private fun pauseHere() {
        if (!ListenTogether.pausesHere(true)) pausePlayer()
    }

    private fun pausePlayer() {
        remote?.pause() ?: engine.pause()
        com.onda.seaglass.data.ListeningLog.paused()
        EpisodePlace.keep()
        PodcastLibrary.flush()
        _state.value = _state.value.copy(isPlaying = false)
        _position.value = heard
        stopTicker()
    }

    private fun resumePlayer() {
        val current = _state.value
        if (current.current == null) return
        remote?.let { brain ->
            if (brain.key == null) return load(current.queue[current.index])
            _state.value = current.copy(error = null)
            brain.resume()
            // (After "Fine del brano" the device has nothing to go on to.)
            return prepareNext()
        }
        // Nothing loaded (the queue of the last time, a song that failed): it starts.
        if (engine.current == null && !current.isLoading) return load(current.queue[current.index])
        volumePause.playbackChanged(playing = true)
        engine.resume()
        _state.value = _state.value.copy(isPlaying = true)
        startTicker()
    }

    fun seek(seconds: Double) {
        if (ListenTogether.takes(RoomAsk.Seek(seconds))) return
        remote?.seek(seconds) ?: engine.seek(seconds)
        _position.value = seconds
        if (!_state.value.isLoading) EpisodePlace.moved(seconds)
    }

    // MARK: Podcasts

    /** Plays an episode from where it was left, without a radio after. */
    fun playEpisode(episode: PodcastEpisode) {
        // The exact length, once known: the lists round it to the minute.
        val length = PodcastLibrary.state.value.progress[episode.videoId]?.length
        PodcastLibrary.played(episode)
        play(listOf(episode.track.copy(duration = length)), source = episode.showTitle)
    }

    /** Back or forward within the episode. */
    fun skipBack() = seek((heard - 15).coerceAtLeast(0.0))
    fun skipForward() {
        val end = _state.value.duration
        val to = heard + 30
        seek(if (end > 1) to.coerceAtMost(end - 1) else to)
    }

    fun setEpisodeSpeed(speed: Double) {
        if (ListenTogether.forbids(always = true) || forbidsThere()) return
        Prefs.episodeSpeed.value = speed
    }

    /**
     * Where the episode playing is, kept as on the iPhone: every few seconds, on a pause or a move, and when something
     * else starts. Told by the ticker's thread and the main one.
     */
    private object EpisodePlace {
        private const val EVERY = 5_000_000_000L
        private var playing: String? = null
        private var position = 0.0
        private var length = 0.0
        private var kept = 0L

        @Synchronized fun at(track: Track, seconds: Double, duration: Double) {
            val id = track.videoId.takeIf { track.isPodcastEpisode }
            if (id != playing) {
                keep()
                playing = id
                if (id != null) (PodcastLibrary.state.value.episode(id) ?: PodcastEpisode.of(track))?.let(PodcastLibrary::played)
            }
            if (id == null) return
            position = seconds
            length = duration
            if (System.nanoTime() - kept >= EVERY) keep()
        }

        @Synchronized fun moved(seconds: Double) {
            if (playing == null || playing != _state.value.current?.videoId) return
            position = seconds
            keep()
        }

        @Synchronized fun keep() {
            kept = System.nanoTime()
            playing?.let { PodcastLibrary.note(it, position, length) }
        }

        /** [track] played to its end. */
        @Synchronized fun ended(track: Track?) {
            if (track?.isPodcastEpisode != true) return
            playing = null
            PodcastLibrary.setFinished(track.videoId, true)
        }
    }

    /** Where [track] starts: an episode from where it was left; in a room, where everyone's does. */
    private fun startOf(track: Track): Double =
        if (track.isPodcastEpisode && !inRoom) PodcastLibrary.state.value.startTime(track.videoId) ?: 0.0 else 0.0

    /** Its play goes in the history; an episode isn't music, nor are the computer's own songs YouTube's. */
    private fun record(track: Track) {
        if (!track.isLocal && !track.isPodcastEpisode) Library.recordPlay(track)
    }

    /** Next: the following song now (cutting a crossfade short). */
    fun next() {
        if (ListenTogether.takes(RoomAsk.Next)) return
        val current = _state.value
        com.onda.seaglass.data.ListeningLog.noteSkip()
        if (skipWithMix()) return
        val target = current.index + 1
        when {
            target < current.queue.size -> jump(target)
            repeat == Repeat.ALL && current.queue.isNotEmpty() -> jump(0)
            shuffleAgain() -> jump(target)
            else -> if (Prefs.autoRadio.value) extendWithRadio(andPlay = true)
        }
    }

    private var skipJob: Job? = null

    /**
     * "Avanti" with AutoMix on (Settings): Mix veloce brings the next song in over three seconds, Mix
     * a tempo over one bar from the playing song's next downbeat. False when the next song isn't
     * ready (or Taglio is chosen): Next then cuts to it, as without AutoMix.
     */
    private fun skipWithMix(): Boolean {
        val mode = Prefs.skipMix.value
        val current = _state.value
        if (!autoMix || mode == "cut" || !current.isPlaying || repeat == Repeat.ONE || engine.fading) return false
        val targetIndex = current.index + 1
        val target = current.queue.getOrNull(targetIndex) ?: return false
        val playing = current.queue.getOrNull(current.index) ?: return false
        skipJob?.cancel()
        if (preparedFor == target.id && engine.next?.isReady == true) {
            startSkipMix(playing, mode)
            return true
        }
        // Early in the song the next one isn't open yet: open it now and give it up to three seconds, else cut.
        prepareJob?.cancel()
        skipJob = scope.launch {
            val opened = runCatching { withContext(Dispatchers.IO) { open(target, 0.0) } }.getOrNull()
            if (!isActive) {
                opened?.first?.close()
                return@launch
            }
            if (opened == null) {
                withContext(Dispatchers.Main) { jump(targetIndex) }
                return@launch
            }
            withContext(Dispatchers.Main) {
                preparedFor = target.id
                preparedFormat = opened.second
                engine.queue(opened.first, null)
            }
            val until = System.nanoTime() + 3_000_000_000
            while (isActive && !opened.first.isReady && System.nanoTime() < until) delay(20)
            if (!isActive) return@launch
            withContext(Dispatchers.Main) {
                if (opened.first.isReady) startSkipMix(playing, mode) else jump(targetIndex)
            }
        }
        return true
    }

    /** The mix itself: at once over three seconds, or over one bar from the playing song's next downbeat. */
    private fun startSkipMix(playing: QueueEntry, mode: String) {
        // The next downbeat of the playing song, when its end has been analysed and a beat found.
        val tail = com.onda.seaglass.audio.automix.AutoMix.known(playing.track.videoId)?.tail
        val position = engine.position
        val downbeat = tail?.takeIf { mode == "onBeat" && it.hasBeat }?.downbeats?.firstOrNull { it > position + 0.15 }
        if (tail == null || downbeat == null || downbeat - position > 4) {
            engine.mixNow(3.0)
            return
        }
        // The deck is ahead of what is heard by the output's delay: the mix starts when the deck reaches the downbeat plus it.
        val delay = (engine.current?.position ?: position) - position
        engine.mixNow((60 / tail.tempo * 4).coerceIn(1.0, 4.0), at = downbeat + delay)
    }

    /** Previous: back to the song's start after three seconds, otherwise the song before. */
    fun previous() {
        if (ListenTogether.takes(RoomAsk.Previous)) return
        val current = _state.value
        if (heard > 3 || current.index <= 0) {
            seek(0.0)
            if (!current.isPlaying) resume()
        } else {
            jump(current.index - 1)
        }
    }

    /** Plays the queue's [index] now. */
    fun jump(index: Int) {
        val current = _state.value
        val entry = current.queue.getOrNull(index) ?: return
        if (ListenTogether.takes(RoomAsk.Jump(index, entry.track.videoId))) return
        _state.value = current.copy(index = index, error = null)
        load(entry)
    }

    // MARK: The queue

    /** "Riproduci dopo": after the songs added with it before, as on the iPhone. */
    fun playNext(track: Track) {
        val current = _state.value
        if (current.current == null) return play(listOf(track))
        if (ListenTogether.takes(RoomAsk.PlayNext(listOf(track)))) return
        var at = current.index + 1
        while (at < current.queue.size && current.queue[at].added) at++
        val queue = current.queue.toMutableList().apply { add(at, QueueEntry(track, added = true)) }
        _state.value = current.copy(queue = queue)
        prepareNext()
    }

    fun addToQueue(tracks: List<Track>) {
        val current = _state.value
        if (current.current == null) return play(tracks)
        if (ListenTogether.takes(RoomAsk.Add(tracks))) return
        _state.value = current.copy(queue = current.queue + tracks.map { QueueEntry(it) })
        prepareNext()
    }

    fun removeFromQueue(entryId: Long) {
        val current = _state.value
        val at = current.queue.indexOfFirst { it.id == entryId }
        if (at < 0 || at == current.index || ListenTogether.takes(RoomAsk.Remove(at, current.queue[at].track.videoId))) return
        val queue = current.queue.filterNot { it.id == entryId }
        _state.value = current.copy(queue = queue, index = if (at < current.index) current.index - 1 else current.index)
        prepareNext()
    }

    /** Moves an upcoming song (positions in the whole queue). */
    fun move(from: Int, to: Int) {
        val current = _state.value
        if (from == current.index || to <= current.index || from !in current.queue.indices || to !in current.queue.indices) return
        if (ListenTogether.takes(RoomAsk.Move(from, to, current.queue[from].track.videoId))) return
        val queue = current.queue.toMutableList()
        queue.add(to, queue.removeAt(from))
        _state.value = current.copy(queue = queue)
        prepareNext()
    }

    fun clearUpcoming() {
        if (ListenTogether.forbids()) return
        val current = _state.value
        _state.value = current.copy(queue = current.queue.take(current.index + 1))
        prepareNext()
    }

    fun setShuffle(on: Boolean) {
        if (ListenTogether.forbids()) return
        val current = _state.value
        setShuffleFlag(on)
        val playing = current.queue.getOrNull(current.index) ?: return
        if (on) {
            unshuffled = current.queue
            val rest = current.upcoming.shuffled()
            _state.value = _state.value.copy(queue = current.history + playing + rest)
        } else {
            val original = unshuffled ?: return
            // (A song of a later round, "Mischia persistente", has an entry of its own.)
            val at = original.indexOfFirst { it.id == playing.id }.takeIf { it >= 0 }
                ?: original.indexOfFirst { it.track.videoId == playing.track.videoId }
            if (at >= 0) _state.value = _state.value.copy(queue = original, index = at)
            unshuffled = null
        }
        prepareNext()
    }

    private fun setShuffleFlag(on: Boolean) {
        Prefs.shuffle.value = on
        _state.value = _state.value.copy(shuffle = on)
    }

    /** The queue's repeat; none in a room, where the devices go on together. */
    private val repeat: Repeat get() = if (inRoom) Repeat.OFF else _state.value.repeat

    fun cycleRepeat() {
        if (ListenTogether.forbids(always = true)) return
        val next = when (_state.value.repeat) {
            Repeat.OFF -> Repeat.ALL
            Repeat.ALL -> Repeat.ONE
            Repeat.ONE -> Repeat.OFF
        }
        Prefs.repeat.value = next.key
        _state.value = _state.value.copy(repeat = next)
        prepareNext()
    }

    private val _tempo = MutableStateFlow(1.0)
    /**
     * Tempo (Premium), as a DJ app's fader: 1 ± the range set (15 % unless chosen otherwise), to
     * the nearest 0.1 %, values close to 1 back on 1; back to 1 at each launch, as on the iPhone.
     */
    val tempo: StateFlow<Double> = _tempo

    fun setTempo(value: Double) {
        if (value != 1.0 && (ListenTogether.forbids(always = true) || forbidsThere())) return
        val range = Prefs.tempoRange.value.takeIf { it in listOf(0.08, 0.15, 0.25, 0.5) } ?: 0.15
        val change = Math.round((value - 1).coerceIn(-range, range) * 1000) / 1000.0
        val snapped = if (Math.abs(change) < 0.003) 1.0 else 1 + change
        _tempo.value = snapped
        applyTempo()
    }

    /** The songs' tempo, or the episodes' own speed: the voice always keeps its pitch. */
    private fun applyTempo() {
        val talk = _state.value.current?.isPodcastEpisode == true
        engine.keyLock = talk || Prefs.tempoKeyLock.value
        engine.tempo = if (!talk) _tempo.value else if (inRoom || casting) 1.0 else Prefs.episodeSpeed.value
    }

    fun setKeyLock(on: Boolean) {
        Prefs.tempoKeyLock.value = on
        applyTempo()
    }

    /** A narrower range brings the tempo inside it. */
    fun setTempoRange(range: Double) {
        Prefs.tempoRange.value = range
        setTempo(_tempo.value)
    }

    private val _songBpm = MutableStateFlow<Pair<String, Double>?>(null)
    /** The playing song's own tempo (its ID and BPM), once AutoMix's analysis has measured it. */
    val songBpm: StateFlow<Pair<String, Double>?> = _songBpm
    private var bpmJob: Job? = null

    /** Measures the playing song's BPM (Tempo's display), from the analysis AutoMix keeps. */
    fun measureBpm() {
        val track = _state.value.current ?: return
        if (_songBpm.value?.first == track.videoId || bpmJob?.isActive == true) return
        bpmJob = scope.launch(Dispatchers.IO) {
            val analysis = runCatching { com.onda.seaglass.audio.automix.AutoMix.analyze(track.videoId, sourceFor(track)) }.getOrNull()
            val bpm = analysis?.head?.takeIf { it.hasBeat }?.tempo ?: analysis?.tail?.takeIf { it.hasBeat }?.tempo
            if (bpm != null && _state.value.current?.videoId == track.videoId) _songBpm.value = track.videoId to bpm
        }
    }

    /** This player's volume, or that of the device it's heard from. */
    val volume: Double get() = if (casting) Cast.state.value.volume ?: 0.0 else Prefs.volume.value

    fun setVolume(value: Double) {
        if (casting) return Cast.setVolume(value)
        val clamped = value.coerceIn(0.0, 1.0)
        engine.volume = clamped.toFloat()
        Prefs.volume.value = clamped
        if (!Prefs.pauseAtZeroVolume.value) return
        when (volumePause.changed(if (clamped <= 0.0) 0 else 1, _state.value.isPlaying, System.nanoTime() / 1_000_000)) {
            VolumePause.Action.PAUSE -> pauseHere()
            VolumePause.Action.RESUME -> if (!ListenTogether.pausesHere(false)) resumePlayer()
            VolumePause.Action.NONE -> Unit
        }
    }

    private val volumePause = VolumePause()

    // MARK: Sleep timer

    /** Stops the music in [minutes], going down little by little at the end (0: off; -1: at the end of the song). */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        // (What comes next is already on the device: with "Fine del brano" it is taken off it.)
        if (casting) scope.launch(Dispatchers.Main) { prepareNext() }
        when {
            minutes == 0 -> _state.value = _state.value.copy(sleepAt = 0, sleepAtEnd = false)
            minutes < 0 -> _state.value = _state.value.copy(sleepAt = 0, sleepAtEnd = true)
            else -> {
                val at = System.currentTimeMillis() + minutes * 60_000L
                _state.value = _state.value.copy(sleepAt = at, sleepAtEnd = false)
                val clock = { System.nanoTime() / 1_000_000 }
                sleepJob = scope.launch(Dispatchers.Main) {
                    SleepFade.run(
                        end = clock() + minutes * 60_000L, now = clock, wait = { delay(it) }, fades = { !casting },
                        quiet = { engine.quiet = it }, minutes = {},
                        pause = {
                            pauseHere()
                            _state.value = _state.value.copy(sleepAt = 0)
                        },
                    )
                }
            }
        }
    }

    // MARK: In a room ("Ascolta insieme")

    @Volatile private var inRoom = false
    @Volatile private var roomMayMix = false
    private val localTransitions: Boolean get() = !inRoom || roomMayMix

    /** This player as a room moves it ([com.onda.seaglass.room.RoomBrain]). All on the main thread. */
    object RoomDeck : RoomOutput {
        private var entries: List<QueueEntry> = emptyList()
        private var tracks: List<Track> = emptyList()

        override fun look(): RoomPlayback {
            val current = _state.value
            if (entries !== current.queue) {
                entries = current.queue
                tracks = entries.map { it.track }
            }
            val deck = engine.current
            // The engine hands the sound to the new deck before its event updates the UI's index.
            // Tell the room the track and position from the same deck throughout the handoff.
            val deckEntry = (deck?.tag as? QueueEntry)?.takeUnless { current.isLoading }
            val index = if (deckEntry == null || entries.getOrNull(current.index)?.id == deckEntry.id) {
                current.index
            } else {
                entries.indexOfFirst { it.id == deckEntry.id }.takeIf { it >= 0 } ?: current.index
            }
            val position = if (current.isLoading) loadingAt else deck?.let(engine::positionOf) ?: heard
            val duration = if (index == current.index) current.duration else deck?.duration ?: 0.0
            return RoomPlayback(
                tracks, index, position, current.isPlaying,
                ready = !current.isLoading && deck != null && !deck.seeking && (deck.ended || deck.buffered > 0) && engine.playing == current.isPlaying,
                duration = duration.takeIf { it > 0 }, failed = current.error != null && !current.isPlaying,
            )
        }

        override fun load(tracks: List<Track>, index: Int, position: Double, playing: Boolean) = ListenTogether.perform {
            elsewhere = null
            val before = _state.value
            val here = if (before.isLoading) loadingAt else engine.position
            val goesOn = before.current?.videoId == tracks[index].videoId && before.error == null &&
                (!engine.fading || roomMayMix) &&
                (before.isLoading || engine.current != null) && Math.abs(here - position) < 1.5
            // Entries of the same songs stay: what is playing, and the next one already opened.
            val queue = tracks.mapIndexed { at, track ->
                before.queue.getOrNull(before.index + at - index)?.takeIf { goesOn && it.track.videoId == track.videoId } ?: QueueEntry(track)
            }
            unshuffled = null
            _state.value = before.copy(queue = queue, index = index, source = null, playlistId = null, shuffle = false, error = null)
            if (goesOn) {
                setPlaying(playing)
                prepareNext()
            } else {
                Player.load(queue[index], position, playing)
            }
        }

        /** The queue without its sound: nothing is opened, and what was playing here is closed. */
        override fun show(tracks: List<Track>, index: Int, position: Double, playing: Boolean) {
            val before = _state.value
            if (elsewhere == null) {
                loadJob?.cancel()
                skipJob?.cancel()
                prepareJob?.cancel()
                preparedFor = -1
                albumRun = false
                _mixMark.value = null
                _mix.value = null
                engine.stop()
                com.onda.seaglass.data.ListeningLog.paused()
                stopTicker()
                unshuffled = null
            }
            elsewhere = Elsewhere(position, System.nanoTime(), playing)
            val same = before.queue.size == tracks.size && before.queue.indices.all { before.queue[it].track.videoId == tracks[it].videoId }
            _state.value = before.copy(
                queue = if (same) before.queue else tracks.map { QueueEntry(it) }, index = index, isPlaying = playing, isLoading = false,
                duration = tracks[index].duration ?: 0.0, format = null, error = null, source = null, playlistId = null, shuffle = false,
            )
            _position.value = position
        }

        override fun seek(position: Double) = ListenTogether.perform { Player.seek(position) }

        override fun setPlaying(playing: Boolean) {
            if (elsewhere != null || playing == _state.value.isPlaying) return
            if (playing) resumePlayer() else pausePlayer()
        }

        override fun setRate(rate: Double) {
            engine.trim = rate
        }

        override fun perform(ask: RoomAsk) = ListenTogether.perform {
            val current = _state.value
            when (ask) {
                RoomAsk.Play -> setPlaying(true)
                RoomAsk.Pause -> setPlaying(false)
                RoomAsk.Next -> next()
                RoomAsk.Previous -> previous()
                is RoomAsk.Seek -> Player.seek(ask.position)
                is RoomAsk.Jump -> jump(ask.index)
                is RoomAsk.Remove -> current.queue.getOrNull(ask.index)?.let { removeFromQueue(it.id) }
                is RoomAsk.Move -> move(ask.from, ask.to)
                is RoomAsk.Insert -> {
                    if (ask.index in current.index + 1..current.queue.size) {
                        val queue = current.queue.toMutableList().apply { addAll(ask.index, ask.tracks.map { QueueEntry(it, added = true) }) }
                        _state.value = current.copy(queue = queue)
                        prepareNext()
                    }
                }
                // (The room says where they go.)
                is RoomAsk.Add, is RoomAsk.PlayNext -> Unit
                is RoomAsk.Start -> play(ask.tracks, ask.index, shuffled = false)
            }
        }

        override fun entered() {
            inRoom = true
            setTempo(1.0)
            transitionChosen()
        }

        override fun roomHostPlayback(allowed: Boolean) {
            if (roomMayMix == allowed) return
            roomMayMix = allowed
            if (!allowed) {
                skipJob?.cancel()
                skipJob = null
            }
            transitionChosen()
        }

        override fun left() {
            inRoom = false
            roomMayMix = false
            if (elsewhere != null) {
                // What was only shown isn't playing here.
                elsewhere = null
                _state.value = _state.value.copy(isPlaying = false)
            }
            engine.trim = 1.0
            applyTempo()
            _state.value = _state.value.copy(shuffle = Prefs.shuffle.value)
            transitionChosen()
        }
    }

    // MARK: On a Google Cast device

    /** What plays on the device the music is heard from; null: it's heard here. */
    @Volatile private var remote: CastBrain? = null
    val casting: Boolean get() = remote != null
    private var remoteName = ""
    /** The song whose play is in the history already (its place in the queue). */
    private var recorded: Any? = null

    /** The music goes on from [brain]'s device, called [name], from where it is. All of this on the main thread. */
    internal fun castTo(brain: CastBrain, name: String) {
        val before = _state.value
        val at = if (before.isLoading) loadingAt else heard
        loadJob?.cancel()
        skipJob?.cancel()
        prepareJob?.cancel()
        preparedFor = -1
        albumRun = false
        _mixMark.value = null
        _mix.value = null
        setTempo(1.0)
        engine.stop()
        engine.queue(null)
        stopTicker()
        // (Nothing is heard here to take the voice out of.)
        Karaoke.setMode(KaraokeMode.OFF)
        remoteName = name
        remote = brain
        val entry = before.queue.getOrNull(before.index) ?: return
        recorded = entry.id.takeIf { !before.isLoading && before.error == null }
        _state.value = before.copy(nextMix = null)
        load(entry, if (before.duration > 0 && at >= before.duration - 0.5) 0.0 else at, before.isPlaying)
    }

    /** The music is heard here again: it goes on ([goesOn]), or waits where it was. */
    internal fun castBack(goesOn: Boolean) {
        val brain = remote ?: return
        val before = _state.value
        val at = if (brain.key == null) _position.value else brain.position
        val playing = goesOn && before.isPlaying
        brain.stop()
        remote = null
        stopTicker()
        if (!playing) com.onda.seaglass.data.ListeningLog.paused()
        val entry = before.queue.getOrNull(before.index) ?: return
        load(entry, if (before.duration > 0 && at >= before.duration - 0.5) 0.0 else at, playing, counts = false)
    }

    private fun loadThere(brain: CastBrain, entry: QueueEntry, startAt: Double, playing: Boolean) {
        _state.value = _state.value.copy(format = tr("In ascolto su %@", remoteName))
        brain.play(CastEntry(entry.id, entry.track), startAt, playing)
        prepareNext()
    }

    /** True, and says so, for what a device that only plays files can't do. */
    fun forbidsThere(): Boolean {
        if (casting) com.onda.seaglass.ui.Nav.toast(tr("Non disponibile su un dispositivo Google Cast."))
        return casting
    }

    internal object CastEvents : com.onda.seaglass.cast.CastEvents {
        override fun advanced(key: Any) {
            val current = _state.value
            // ("Ripeti brano": the same place again.)
            val index = if (key == AGAIN) current.index else current.queue.indexOfFirst { it.id == key }.takeIf { it >= 0 } ?: (current.index + 1)
            recorded = null
            wentOn(index, current.queue.getOrNull(index)?.track?.duration ?: 0.0, current.format)
        }

        override fun ended() = onEnded()
        override fun failed(error: Exception) = onFailed(error)
        override fun lost() = Cast.lost()

        override fun changed() {
            val brain = remote ?: return
            val current = _state.value
            _state.value = current.copy(
                isPlaying = brain.playing, isLoading = brain.loading, duration = brain.duration.takeIf { it > 0 } ?: current.duration,
                error = if (brain.playing && !brain.loading) null else current.error,
            )
            _position.value = brain.position
            if (brain.loading) return
            if (recorded != brain.key) {
                recorded = brain.key
                current.current?.let(::record)
            }
            if (brain.playing) startTicker() else if (current.isPlaying) {
                stopTicker()
                com.onda.seaglass.data.ListeningLog.paused()
            }
        }
    }

    private const val AGAIN = "again"

    // MARK: Loading

    /** Where the song being loaded starts. */
    @Volatile private var loadingAt = 0.0

    /** Plays [entry] from [startAt], or gets it ready there when it isn't [playing]; [counts] unless its play is in the history already. */
    private fun load(entry: QueueEntry, startAt: Double = 0.0, playing: Boolean = true, counts: Boolean = true) {
        loadJob?.cancel()
        skipJob?.cancel()
        prepareJob?.cancel()
        preparedFor = -1
        albumRun = false
        _mixMark.value = null
        val track = entry.track
        _state.value = _state.value.copy(isLoading = true, isPlaying = playing, error = null, duration = track.duration ?: 0.0, format = null)
        val from = if (startAt > 0) startAt else startOf(track)
        _position.value = from
        loadingAt = from
        remote?.let { return loadThere(it, entry, from, playing) }
        loadJob = scope.launch {
            try {
                val (deck, format) = withContext(Dispatchers.IO) { open(entry, from) }
                if (!isActive) {
                    deck.close()
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    // (Paused while it was loading: it stays paused.)
                    applyTempo()
                    engine.play(deck, _state.value.isPlaying)
                    _state.value = _state.value.copy(isLoading = false, duration = deck.duration.takeIf { it > 0 } ?: (track.duration ?: 0.0), format = format)
                    if (_state.value.isPlaying) startTicker()
                    if (counts) record(track)
                    prepareNext()
                }
            } catch (e: Exception) {
                if (!isActive) return@launch
                withContext(Dispatchers.Main) { onFailed(e) }
            }
        }
    }

    /** The song's sound and how the player names its format. */
    private suspend fun open(entry: QueueEntry, startAt: Double = 0.0): Pair<Deck, String> =
        openDeck(entry, startAt).also { Karaoke.attach(it.first, entry.track) }

    private suspend fun openDeck(entry: QueueEntry, startAt: Double): Pair<Deck, String> {
        val track = entry.track
        val normalize = Prefs.normalizeVolume.value
        LocalMusic.file(track)?.let { file ->
            val decoder = Decoder(FileSource(file))
            return Deck(decoder, 1f, startAt, decoder.duration.takeIf { it > 0 } ?: (track.duration ?: 0.0), entry) to decoder.codecName
        }
        val local = Downloads.file(track.videoId) ?: SongCache.file(track.videoId)
        if (local != null) {
            val decoder = Decoder(FileSource(local))
            val gain = if (normalize) Streams.gain(Streams.loudness(track.videoId), Prefs.volumeLevel.value) else 1f
            val label = if (Downloads.isComplete(track.videoId)) tr("Scaricato") + " · " + decoder.codecName else decoder.codecName
            return Deck(decoder, gain, startAt, duration(decoder, track), entry) to label
        }
        val resolved = Streams.resolve(track.videoId)
        val rendition = resolved.rendition
        val extension = if (rendition.isOpus) "webm" else "m4a"
        val source = if (rendition.size > 0) {
            StreamSource(rendition.url, rendition.size) { bytes -> SongCache.store(track.videoId, extension, bytes) }
        } else {
            throw java.io.IOException(tr("Nessuno stream audio riproducibile per questo brano."))
        }
        val decoder = try {
            Decoder(source)
        } catch (e: Exception) {
            source.close()
            // An expired or refused link: ask YouTube again next time.
            Streams.invalidate(track.videoId)
            throw e
        }
        val gain = if (normalize) Streams.gain(resolved.loudness, Prefs.volumeLevel.value) else 1f
        return Deck(decoder, gain, startAt, duration(decoder, track), entry) to rendition.label
    }

    /** Sets the playing and the prepared song to the level the settings ask for now. */
    private fun applyVolumeLevel() {
        for (deck in listOfNotNull(engine.current, engine.next)) {
            val track = (deck.tag as? QueueEntry)?.track ?: continue
            // Local files play as they are, whatever the settings.
            if (track.videoId.startsWith("local:")) continue
            deck.gain = if (Prefs.normalizeVolume.value) Streams.gain(Streams.loudness(track.videoId), Prefs.volumeLevel.value) else 1f
        }
    }

    private fun duration(decoder: Decoder, track: Track) = decoder.duration.takeIf { it > 0 } ?: (track.duration ?: 0.0)

    /** The entry that plays after the current one, if any (repeat and shuffle included). */
    private fun following(): QueueEntry? {
        val current = _state.value
        return when {
            repeat == Repeat.ONE -> current.queue.getOrNull(current.index)?.let { it.copy(id = nextEntryId.incrementAndGet()) }
                ?.also { repeatOneEntry = it }
            current.index + 1 < current.queue.size -> current.queue[current.index + 1]
            repeat == Repeat.ALL -> current.queue.firstOrNull()
            else -> null
        }
    }

    /** "Ripeti brano" plays the same song again as a fresh deck: this is its stand-in entry. */
    private var repeatOneEntry: QueueEntry? = null

    /** Opens the next song ahead of time, so it follows without a gap (or fades in). */
    private fun prepareNext() {
        prepareJob?.cancel()
        if (_state.value.current == null) return
        val left = _state.value.run { queue.size - 1 - index }
        val shuffles = Prefs.persistentShuffle.value && _state.value.shuffle
        // (In a room only its holder's queue grows: the others get it from there.)
        if (!ListenTogether.follows && _state.value.current?.isPodcastEpisode != true) when (QueueOrder.more(left, repeat, shuffles, Prefs.autoRadio.value)) {
            QueueOrder.More.NOTHING -> Unit
            // A single song can't be shuffled: the radio follows it.
            QueueOrder.More.SHUFFLE -> if (!shuffleAgain() && Prefs.autoRadio.value && repeat == Repeat.OFF) extendWithRadio(andPlay = false)
            QueueOrder.More.RADIO -> extendWithRadio(andPlay = false)
        }
        val current = _state.value
        val entry = following()
        remote?.let { brain ->
            // The device is given the next song's address, and goes on to it by itself.
            return brain.next(entry?.takeIf { !_state.value.sleepAtEnd }?.let { CastEntry(if (repeat == Repeat.ONE) AGAIN else it.id, it.track) })
        }
        // The karaoke separates the playing song and the next one. (Talk has no music to take away.)
        Karaoke.songs(current.current?.takeUnless { it.isPodcastEpisode }, entry?.track?.takeUnless { it.isPodcastEpisode })
        // Between songs and talk there is no crossfade: said now, the last seconds may be near.
        applyCrossfade()
        if (entry == null || _state.value.sleepAtEnd) {
            preparedFor = -1
            _mixMark.value = null
            engine.queue(null)
            return
        }
        if (entry.id == preparedFor && engine.next != null) return
        val playing = _state.value.queue.getOrNull(_state.value.index)
        prepareJob = scope.launch {
            // Opened in the last half minute of the song (AutoMix: 75 s, to analyse both ends first).
            val lead = if (autoMix) 75 else 30
            while (isActive) {
                val left = _state.value.duration - engine.position
                if (_state.value.duration > 0 && left <= lead) break
                delay(1_000)
            }
            var transition: com.onda.seaglass.audio.automix.Transition? = null
            // (Repeated, an episode starts over.)
            var startAt = if (entry.track.videoId == playing?.track?.videoId) 0.0 else startOf(entry.track)
            // An album's songs played in order run into each other as the album has them, not mixed.
            albumRun = autoMix && (Prefs.liveMix.value || PartySession.active) && Prefs.keepAlbum.value && !_state.value.shuffle && playing != null && sameAlbum(playing.track, entry.track) &&
                (!PartySession.active || com.onda.seaglass.data.PartyMode.playsAlbum(_state.value.playlistId != null, _state.value.shuffle, PartySession.reordered))
            if (albumRun) Log.info("AutoMix: an album's songs in order: no mix")
            if (autoMix && !albumRun && playing != null && entry.track.videoId != playing.track.videoId) {
                _state.value = _state.value.copy(nextMix = tr("Analisi dei brani…"))
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val outgoingSource = sourceFor(playing.track)
                        val incomingSource = sourceFor(entry.track)
                        val outgoing = com.onda.seaglass.audio.automix.AutoMix.analyze(playing.track.videoId, outgoingSource)
                        val incoming = com.onda.seaglass.audio.automix.AutoMix.analyze(entry.track.videoId, incomingSource)
                        if (outgoing == null || incoming == null) {
                            Log.warn("AutoMix: couldn't analyse ${if (outgoing == null) "the playing song" else "the next song"}; a crossfade instead")
                            return@withContext
                        }
                        // The next song still has to be opened: a mix that starts within three seconds would come too late.
                        val plan = com.onda.seaglass.audio.automix.AutoMix.plan(
                            outgoing, incoming, PartySession.phase()?.let(com.onda.seaglass.audio.automix.MixOptions::of) ?: com.onda.seaglass.audio.automix.MixOptions.fromPrefs(),
                            notBefore = engine.position + 3,
                        )
                        Log.info(
                            "AutoMix: ${plan.style} %.1f–%.1f s, next from %.1f s at %.3f×, tempos %.1f → %.1f BPM"
                                .format(plan.outStart, plan.outEnd, plan.inStart, plan.incomingRate, outgoing.tail.tempo, incoming.head.tempo),
                        )
                        // A plan for where the song already is: too late for this one.
                        if (plan.outStart > engine.position + 1) {
                            transition = com.onda.seaglass.audio.automix.Transition(plan, outgoing.tail.tempo)
                            startAt = plan.inStart
                        } else {
                            Log.info("AutoMix: the song is already past where the mix would start; a crossfade instead")
                        }
                    }
                }
                if (!isActive) return@launch
                result.exceptionOrNull()?.let { Log.warn("AutoMix: analysis failed", it) }
                _state.value = _state.value.copy(nextMix = transition?.plan?.description ?: tr("dissolvenza di %lld s", 6))
            }
            val opened = runCatching { withContext(Dispatchers.IO) { open(entry, startAt) } }.getOrNull() ?: return@launch
            if (!isActive) {
                opened.first.close()
                return@launch
            }
            withContext(Dispatchers.Main) {
                preparedFor = entry.id
                preparedFormat = opened.second
                engine.queue(opened.first, transition)
                // No mix and no crossfade into the next song of an album run: the songs run on, gapless.
                applyCrossfade()
                val planned = transition
                val duration = _state.value.duration
                _mixMark.value = when {
                    planned != null -> planned.plan.outStart
                    engine.crossfade > 0 && duration > 0 -> duration - engine.crossfade
                    else -> null
                }
            }
        }
    }

    /** Opens the song's bytes for AutoMix's analysis: its file when it has one, else its stream. */
    private suspend fun sourceFor(track: Track): () -> ByteSource {
        val file = LocalMusic.file(track) ?: Downloads.file(track.videoId) ?: SongCache.file(track.videoId)
        if (file != null) return { FileSource(file) }
        val rendition = Streams.resolve(track.videoId).rendition
        return { StreamSource(rendition.url, rendition.size) }
    }

    @Volatile private var preparedFormat: String? = null

    /** "Mischia persistente": a shuffled queue about to end goes on with all its songs in a new order. True when it did. */
    private fun shuffleAgain(): Boolean {
        val current = _state.value
        if (!Prefs.persistentShuffle.value || !current.shuffle || current.current?.isPodcastEpisode == true) return false
        val round = QueueOrder.anotherRound(current.queue, current.queue.lastOrNull()?.track?.videoId) { it.track.videoId }
        if (round.isEmpty()) return false
        _state.value = current.copy(queue = current.queue + round.map { QueueEntry(it.track) })
        return true
    }

    private var radioJob: Job? = null

    private fun extendWithRadio(andPlay: Boolean) {
        if (radioJob?.isActive == true) return
        // After an episode the queue simply ends: no radio of songs.
        if (_state.value.current?.isPodcastEpisode == true) return
        val seed = _state.value.queue.lastOrNull { !it.track.isPodcastEpisode }?.track ?: return
        if (seed.isLocal) return
        radioJob = scope.launch {
            val radio = runCatching { InnerTube.radio(seed.videoId) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                val current = _state.value
                val known = current.queue.map { it.track.videoId }.toSet()
                val fresh = Recommendations.suitable(radio).filter { it.videoId !in known }
                    .ifEmpty { HiddenArtists.keep(radio).filter { it.videoId !in known } }.take(25)
                if (fresh.isEmpty()) return@withContext
                _state.value = current.copy(queue = current.queue + fresh.map { QueueEntry(it) })
                if (andPlay) jump(current.queue.size) else prepareNext()
            }
        }
    }

    // MARK: The engine's events

    private var reportedMisses = 0

    private fun onAdvanced(next: Deck) {
        if (engine.missedMixes != reportedMisses) {
            reportedMisses = engine.missedMixes
            Log.warn("AutoMix: the next song wasn't ready when the mix was due; it came in with a crossfade")
        }
        val current = _state.value
        val entry = next.tag as? QueueEntry
        val index = when {
            entry == null -> current.index + 1
            entry.id == repeatOneEntry?.id -> current.index
            else -> current.queue.indexOfFirst { it.id == entry.id }.takeIf { it >= 0 } ?: (current.index + 1)
        }
        wentOn(index, next.duration, preparedFormat)
        _state.value.current?.let(::record)
    }

    /** The song at [index] plays now, by itself after the one before. */
    private fun wentOn(index: Int, duration: Double, format: String?) {
        val current = _state.value
        EpisodePlace.ended(current.current)
        albumRun = false
        _state.value = current.copy(
            index = index.coerceAtMost(current.queue.lastIndex),
            duration = duration,
            format = format,
            isLoading = false,
            nextMix = null,
        )
        applyTempo()
        preparedFor = -1
        _mixMark.value = null
        if (_state.value.sleepAtEnd) {
            pauseHere()
            _state.value = _state.value.copy(sleepAtEnd = false)
        }
        prepareNext()
    }

    private fun onEnded() {
        stopTicker()
        EpisodePlace.ended(_state.value.current)
        com.onda.seaglass.data.ListeningLog.paused()
        _state.value = _state.value.copy(isPlaying = false)
        _position.value = _state.value.duration
        if (_state.value.sleepAtEnd) {
            _state.value = _state.value.copy(sleepAtEnd = false)
            return
        }
        // The radio didn't come in time: try it now. (A room's guest waits for the holder.)
        if (!ListenTogether.follows && _state.value.index + 1 >= _state.value.queue.size) extendWithRadio(andPlay = true)
    }

    private fun onFailed(error: Exception) {
        Log.warn("Couldn't play ${_state.value.current?.videoId ?: "a song"}", error)
        val message = error.message?.takeIf { error !is java.io.IOException || "HTTP" !in it } ?: tr("Impossibile riprodurre il brano.")
        _state.value = _state.value.copy(isLoading = false, isPlaying = false, error = message)
        stopTicker()
        // In a room it is only silent here: this player goes on with the others.
        if (ListenTogether.follows) return
        // As on the iPhone, a song that can't play is skipped after a moment.
        scope.launch(Dispatchers.Main) {
            val failedIndex = _state.value.index
            delay(2_500)
            val current = _state.value
            if (current.index == failedIndex && current.error != null && failedIndex + 1 < current.queue.size) jump(failedIndex + 1)
        }
    }

    // Last.fm and ListenBrainz: the song goes there once it has been listened to for half its length or 4 minutes.
    private var listeningTo: String? = null
    private var listened = 0.0
    private var startedAt = 0L
    private var scrobbled = false

    private fun listening(position: Double) {
        val track = _state.value.current ?: return
        // (While another one loads the place is still the last one's.)
        val heardHere = (engine.current?.tag as? QueueEntry)?.track?.videoId == track.videoId
        if (!_state.value.isLoading && (casting || heardHere)) EpisodePlace.at(track, position, _state.value.duration)
        // An episode isn't music: not in the statistics nor on Last.fm.
        if (track.isPodcastEpisode) {
            if (track.videoId != listeningTo) com.onda.seaglass.data.ListeningLog.close()
            listeningTo = track.videoId
            return
        }
        if (track.videoId != listeningTo) {
            // The first song since launch is the restored queue's: its play goes on in the log.
            com.onda.seaglass.data.ListeningLog.start(track, resuming = listeningTo == null)
            listeningTo = track.videoId
            listened = 0.0
            startedAt = System.currentTimeMillis()
            scrobbled = false
            com.onda.seaglass.data.LastFM.nowPlaying(track)
            com.onda.seaglass.data.ListenBrainz.nowPlaying(track)
        }
        val step = position - _position.value
        if (_state.value.isPlaying && step > 0 && step < 1.5) {
            listened += step
            com.onda.seaglass.data.ListeningLog.listened(step)
        }
        val length = _state.value.duration
        if (!scrobbled && length > 30 && listened >= minOf(length / 2, 240.0)) {
            scrobbled = true
            com.onda.seaglass.data.LastFM.scrobble(track, startedAt)
            com.onda.seaglass.data.ListenBrainz.listened(track, startedAt)
        }
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        // (A device's place is the main thread's.)
        ticker = scope.launch(if (casting) Dispatchers.Main else Dispatchers.Default) {
            while (isActive) {
                val now = remote?.position ?: engine.position
                listening(now)
                _position.value = now
                _mix.value = mixNow(now)
                if (!casting && engine.outputFailure != null && _state.value.error == null) {
                    _state.value = _state.value.copy(error = tr("Nessuna uscita audio disponibile."))
                }
                delay(250)
            }
        }
    }

    private fun mixNow(position: Double): Mix? {
        if (casting) return null
        val next = _state.value.upcoming.firstOrNull()?.track
        val playing = engine.mixProgress
        val planned = engine.nextTransition
        val beatMatched = planned?.plan?.style == com.onda.seaglass.audio.automix.TransitionPlan.Style.BEAT_MATCHED
        if (playing >= 0) return Mix(null, playing.toFloat(), engine.mixing && beatMatched, next, planned?.plan?.description)
        if (planned == null || engine.next == null || !_state.value.isPlaying) return null
        val left = planned.outStart - position
        if (left <= 0 || left > 15) return null
        return Mix(kotlin.math.ceil(left).toInt(), 0f, beatMatched, next, planned.plan.description)
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    fun shutdown() {
        runCatching {
            com.onda.seaglass.data.ListeningLog.close()
            com.onda.seaglass.data.ListeningLog.save()
            EpisodePlace.keep()
            PodcastLibrary.flush()
        }
        engine.close()
    }
}

/** Songs of the user's own have a "local:" ID; YouTube's are 11 characters. */
val Track.isLocal: Boolean get() = videoId.startsWith("local:")
