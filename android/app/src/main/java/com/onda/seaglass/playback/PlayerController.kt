package com.onda.seaglass.playback

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.onda.seaglass.cast.GoogleCast
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.PartyOrder
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.uniqued
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.room.RoomAsk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

/** The player as the screens see it: the queue, what plays, and every action on it. */
object PlayerController {
    data class State(
        val queue: List<Track> = emptyList(),
        val index: Int = -1,
        val isPlaying: Boolean = false,
        val isBuffering: Boolean = false,
        val durationMs: Long = 0,
        val shuffle: Boolean = false,
        val repeatMode: Int = Player.REPEAT_MODE_OFF,
        /** The page the queue was started from ("Preferiti", an album's title), empty for a radio or a single song. */
        val source: String = "",
        /** The user's playlist the queue was started from. */
        val playlistId: String? = null,
    ) {
        val current: Track? get() = queue.getOrNull(index)
        val upNext: List<Track> get() = if (index < 0) emptyList() else queue.drop(index + 1)

        /** The songs playing were started from this playlist or, for what isn't one, this page. */
        fun plays(playlistId: String?, source: String): Boolean {
            if (current == null) return false
            if (playlistId != null || this.playlistId != null) return playlistId == this.playlistId
            return source.isNotEmpty() && source == this.source
        }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** The main colour of the playing song's artwork, for the backgrounds. */
    private val _artworkColor = MutableStateFlow<Color?>(null)
    val artworkColor: StateFlow<Color?> = _artworkColor

    /** That colour with the artwork's blurred copy, for the pages behind which the music shows. */
    private val _artworkTone = MutableStateFlow<CoverTone?>(null)
    val artworkTone: StateFlow<CoverTone?> = _artworkTone

    /** Minutes left on the sleep timer (-1: end of the song), or null when it is off. */
    val sleepTimer: StateFlow<Int?> = SleepTimer.left

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var colorFor: String? = null
    /**
     * How many songs added to the queue ("Riproduci dopo", "Aggiungi in coda") wait right after the
     * one playing: the next one added goes after them, before the rest of the album, playlist or
     * radio, as in Spotify's queue. Shuffle leaves them where they are.
     */
    private var queuedAhead = 0
    private var lastIndex = -1
    /**
     * Shuffle reorders the songs to come (rather than the player's own shuffle, which plays them in an
     * order the queue doesn't show and puts added songs anywhere in it); [unshuffled] is their order
     * before, to put back.
     */
    private var shuffled = false
    private var unshuffled: List<MediaItem> = emptyList()
    /** Where the queue was started from, for the page's own buttons (see [State.plays]) and the player's title. */
    private var source = ""
    private var playlistId: String? = null
    /** The songs of this queue that have played (or started): turning shuffle on brings back the others. */
    private val played = HashSet<String>()

    /** The service's own player, for what happens with no screen connected (a queue started from the car). */
    internal var service: (() -> Player?)? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Connects to [PlaybackService], starting it if needed; actions wait for the connection. */
    private fun withController(action: (MediaController) -> Unit) {
        controller?.takeIf { it.isConnected }?.let { action(it); return }
        pending += action
        if (future != null) return
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val building = MediaController.Builder(appContext, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    this@PlayerController.controller = null
                    future = null
                }
            })
            .buildAsync()
        future = building
        building.addListener({
            val connected = runCatching { building.get() }.getOrNull()
            if (connected == null) {
                future = null
                pending.clear()
                return@addListener
            }
            controller = connected
            connected.addListener(listener)
            sync()
            val actions = pending.toList()
            pending.clear()
            actions.forEach { it(connected) }
        }, ContextCompat.getMainExecutor(appContext))
    }

    /** Called when the app opens: shows a song still playing in the background. */
    fun connect() = withController { }

    /** Waits for the connection, so that [state] is the player's. */
    suspend fun connected() = suspendCancellableCoroutine { waiting ->
        withController { if (waiting.isActive) waiting.resume(Unit) }
    }

    /** Lets the service go, so it can end: connected to it, the app would keep it (and its notification). */
    fun release() {
        future?.let(MediaController::releaseFuture)
        controller = null
        future = null
        pending.clear()
        queuedAhead = 0
        lastIndex = -1
        // Where the queue came from stays: the service writes it down once more as it closes.
        _state.value = State(shuffle = shuffled, source = source, playlistId = playlistId)
        updateArtworkColor(null)
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sync()
        }
    }

    private fun sync() {
        val player = controller ?: return
        val queue = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).toTrack() }
        val index = if (queue.isEmpty()) -1 else player.currentMediaItemIndex
        // Moving on through the songs added to the queue uses them up; going back starts over.
        if (index != lastIndex) {
            queuedAhead = when {
                lastIndex < 0 || index < lastIndex -> 0
                else -> maxOf(0, lastIndex + queuedAhead - index)
            }
            lastIndex = index
        }
        queue.getOrNull(index)?.let { played += it.videoId }
        _state.value = State(
            queue = queue,
            index = index,
            isPlaying = elsewhere?.playing ?: (player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)),
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            durationMs = player.duration.takeIf { it > 0 } ?: queue.getOrNull(index)?.duration?.times(1000)?.toLong() ?: 0,
            shuffle = shuffled,
            repeatMode = player.repeatMode,
            source = source,
            playlistId = playlistId,
        )
        updateArtworkColor(queue.getOrNull(index))
    }

    /** A room's music heard from another device ([RoomDeck.show]): where it was at a moment, and whether it goes on. */
    private class Elsewhere(val positionMs: Long, val at: Long, val playing: Boolean)
    private var elsewhere: Elsewhere? = null

    internal fun playsElsewhere(position: Double, playing: Boolean) {
        val changed = elsewhere?.playing != playing
        elsewhere = Elsewhere((position * 1000).toLong(), SystemClock.elapsedRealtime(), playing)
        if (changed) sync()
    }

    internal fun playsHere() {
        if (elsewhere == null) return
        elsewhere = null
        sync()
    }

    val positionMs: Long get() = elsewhere?.let { it.positionMs + if (it.playing) SystemClock.elapsedRealtime() - it.at else 0 }
        ?: controller?.currentPosition ?: 0
    val bufferedMs: Long get() = controller?.bufferedPosition ?: 0

    // MARK: Playing

    /**
     * Plays [tracks] from [start]. With [shuffle] (the "Casuale" buttons) a random song first;
     * otherwise shuffle stays as it is: on, the song chosen first and all the others after it in a
     * random order (those before it in the list too). [source] and [playlistId] say which page or playlist
     * they are.
     */
    fun play(tracks: List<Track>, start: Int = 0, shuffle: Boolean? = null, source: String = "", playlistId: String? = null) {
        if (tracks.isEmpty()) return
        withController { player ->
            if (ListenTogether.takes(asked(tracks, start, shuffle))) return@withController
            player.shuffleModeEnabled = false
            val (items, index) = arranged(tracks, start, shuffle, source, playlistId)
            player.setMediaItems(items, index, 0)
            player.prepare()
            player.play()
            PartySession.queueStarted()
        }
    }

    /** The coming songs Modalità serata may put in order, with the song before them and how long until they play. */
    class PartyStretch(val start: Int, val tracks: List<Track>, val before: Track?, val ahead: Double)

    /**
     * At most [limit] songs, after the next one (which may already be on its way in) and after those added to the queue
     * ("Riproduci dopo", "Aggiungi in coda"), which stay where the listener put them; null when there are fewer than two.
     */
    fun partyStretch(limit: Int): PartyStretch? {
        val player = controller ?: service?.invoke() ?: return null
        val current = player.currentMediaItemIndex
        if (player.mediaItemCount == 0 || ListenTogether.inRoom) return null
        val start = partyStart(player)
        val end = min(player.mediaItemCount, start + limit)
        val tracks = (start until end).mapNotNull { player.getMediaItemAt(it).toTrack() }
        if (tracks.size < 2 || tracks.size != end - start) return null
        val between = (current until start).map { player.getMediaItemAt(it).toTrack() }
        val ahead = between.sumOf { it?.duration ?: PartyOrder.TYPICAL_LENGTH } - player.currentPosition / 1000.0
        return PartyStretch(start, tracks, between.lastOrNull(), max(0.0, ahead))
    }

    private fun partyStart(player: Player) = player.currentMediaItemIndex + 1 + max(1, queuedAhead)

    /** Puts the [stretch]'s songs in [order] (their places in it); false, with nothing moved, when the queue changed meanwhile. */
    fun reorderUpcoming(stretch: PartyStretch, order: List<Int>): Boolean {
        val player = controller ?: service?.invoke() ?: return false
        val end = stretch.start + stretch.tracks.size
        if (ListenTogether.inRoom || stretch.start < partyStart(player) || end > player.mediaItemCount) return false
        val items = (stretch.start until end).map { player.getMediaItemAt(it) }
        if (items.map { it.mediaId } != stretch.tracks.map { it.videoId } || order.sorted() != items.indices.toList()) return false
        if (order != items.indices.toList()) {
            PartySession.reordered = true
            player.replaceMediaItems(stretch.start, end, order.map { items[it] })
        }
        return true
    }

    /** [play]'s songs as asked of a room, in the order they'd play here: its queue has no shuffle of its own. */
    private fun asked(tracks: List<Track>, start: Int, shuffle: Boolean?): RoomAsk.Start {
        val first = if (shuffle == true) tracks.indices.random() else start.coerceIn(tracks.indices)
        if (!(shuffle ?: shuffled)) return RoomAsk.Start(tracks, first)
        return RoomAsk.Start(listOf(tracks[first]) + tracks.filterIndexed { i, _ -> i != first }.shuffled(), 0)
    }

    /** The queue gives way to another one, set by a room: nothing of it is remembered. */
    fun newQueue() {
        queuedAhead = 0
        lastIndex = -1
        played.clear()
        source = ""
        playlistId = null
        shuffled = false
        unshuffled = emptyList()
    }

    /**
     * [play]'s queue in the order it goes in, with the place it starts from, everything remembered of the
     * queue before it forgotten: also for a queue the service sets by itself, from the car. Not [adopt]:
     * only to show what would play.
     */
    fun arranged(
        tracks: List<Track>, start: Int, shuffle: Boolean?, source: String, playlistId: String?, adopt: Boolean = true,
    ): Pair<List<MediaItem>, Int> {
        val items = tracks.map { it.toMediaItem() }
        if (!adopt) return items to start.coerceIn(items.indices)
        queuedAhead = 0
        lastIndex = -1
        played.clear()
        this.source = source
        this.playlistId = playlistId
        if (playlistId != null) Prefs.lastPlaylist.set(playlistId)
        if (shuffle != null) shuffled = shuffle
        // Known at once also with no screen connected to the player (see `sync`).
        _state.value = _state.value.copy(source = source, playlistId = playlistId, shuffle = shuffled)
        if (!shuffled) {
            unshuffled = emptyList()
            return items to start.coerceIn(items.indices)
        }
        // The song first, then the rest in a random order (their own order kept to put back).
        val first = if (shuffle == true) items.indices.random() else start.coerceIn(items.indices)
        unshuffled = items.filterIndexed { i, _ -> i != first }
        return listOf(items[first]) + unshuffled.shuffled() to 0
    }

    /** A song and then a radio of similar ones (what a tap on a search result does). */
    fun playRadio(track: Track) {
        play(listOf(track))
        // In someone else's room theirs goes on from it.
        if (ListenTogether.follows) return
        // The phone's own songs aren't on YouTube: no radio after them.
        if (com.onda.seaglass.data.LocalMusic.isLocal(track.videoId) || track.isPodcastEpisode) return
        PlaybackEvents.radioLoading.value = true
        scope.launch {
            val radio = runCatching { InnerTube.radio(track.videoId) }.getOrDefault(emptyList())
            val similar = Recommendations.suitable(radio).filter { it.videoId != track.videoId }.uniqued()
            withController { player ->
                // Only if the song is still the one the radio is for.
                if (player.mediaItemCount >= 1 && player.getMediaItemAt(0).mediaId == track.videoId) {
                    val present = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
                    player.addMediaItems(similar.filter { it.videoId !in present }.map { it.toMediaItem() })
                }
            }
            PlaybackEvents.radioLoading.value = false
        }
    }

    /** Right after the song playing, before the songs added earlier. */
    fun playNext(track: Track) = withController { player ->
        when {
            ListenTogether.takes(RoomAsk.PlayNext(listOf(track))) -> Unit
            player.mediaItemCount == 0 -> play(listOf(track))
            else -> addNext(player, listOf(track))
        }
    }

    /** After the song playing and the songs added before it, ahead of the rest of the queue. */
    fun addToQueue(track: Track) = withController { player ->
        when {
            ListenTogether.takes(RoomAsk.Add(listOf(track))) -> Unit
            player.mediaItemCount == 0 -> play(listOf(track))
            else -> add(player, listOf(track))
        }
    }

    // What the buttons do to the queue, also when someone in a room asks for it (`RoomDeck`): there [player] is the
    // service's own.

    internal fun addNext(player: Player, tracks: List<Track>) {
        player.addMediaItems(player.currentMediaItemIndex + 1, tracks.map { it.toMediaItem() })
        queuedAhead += tracks.size
    }

    internal fun add(player: Player, tracks: List<Track>) {
        val position = (player.currentMediaItemIndex + 1 + queuedAhead).coerceAtMost(player.mediaItemCount)
        player.addMediaItems(position, tracks.map { it.toMediaItem() })
        queuedAhead += tracks.size
    }

    /** Songs that go exactly at [index] (a room says where). */
    internal fun insert(player: Player, index: Int, tracks: List<Track>) {
        val current = player.currentMediaItemIndex
        val at = index.coerceIn(0, player.mediaItemCount)
        player.addMediaItems(at, tracks.map { it.toMediaItem() })
        if (at in current + 1..current + 1 + queuedAhead) queuedAhead += tracks.size
    }

    internal fun skip(player: Player, index: Int) {
        if (index !in 0 until player.mediaItemCount) return
        player.seekToDefaultPosition(index)
        player.play()
    }

    internal fun remove(player: Player, index: Int) {
        val current = player.currentMediaItemIndex
        if (index !in 0 until player.mediaItemCount || index == current) return
        // One of the songs added to the queue, or one before the song playing (which moves up one).
        if (index > current && index <= current + queuedAhead) queuedAhead--
        if (index < current) lastIndex--
        player.removeMediaItem(index)
    }

    internal fun move(player: Player, from: Int, to: Int) {
        if (from in 0 until player.mediaItemCount && to in 0 until player.mediaItemCount) player.moveMediaItem(from, to)
    }

    fun toggle() = withController { player ->
        if (ListenTogether.takes(if (state.value.isPlaying) RoomAsk.Pause else RoomAsk.Play)) return@withController
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(0)
            player.play()
        }
    }

    /** Pauses what plays; nothing to do, and no service to start, when nothing does. */
    fun pause() {
        if (state.value.isPlaying && !ListenTogether.pausesHere(true)) withController { it.pause() }
    }

    fun next() = withController { if (!ListenTogether.takes(RoomAsk.Next)) it.seekToNextMediaItem() }

    /** Back to the start of the song, or to the previous one in its first seconds. */
    fun previous() = withController { if (!ListenTogether.takes(RoomAsk.Previous)) it.seekToPrevious() }

    fun seek(positionMs: Long) = withController { if (!ListenTogether.takes(RoomAsk.Seek(positionMs / 1000.0))) it.seekTo(positionMs) }

    /** Plays an episode from where it was left (see [EpisodePlayback]), without a radio after. */
    fun playEpisode(episode: PodcastEpisode) {
        // The exact length, once known: the lists round it to the minute.
        val length = PodcastLibrary.state.value.progress[episode.videoId]?.length
        PodcastLibrary.played(episode)
        play(listOf(episode.track.copy(duration = length)), source = episode.showTitle)
    }

    /** Back or forward within the episode. */
    fun skipBack() = seek((positionMs - EpisodePlayback.BACK_MS).coerceAtLeast(0))
    fun skipForward() {
        val end = state.value.durationMs
        val to = positionMs + EpisodePlayback.FORWARD_MS
        seek(if (end > 1_000) to.coerceAtMost(end - 1_000) else to)
    }

    fun setEpisodeSpeed(speed: Float) {
        if (!ListenTogether.forbids(always = true) && !GoogleCast.forbids()) Prefs.episodeSpeed.set(speed)
    }

    fun skipTo(index: Int) = withController { player ->
        if (!taken(player, index) { RoomAsk.Jump(index, it) }) skip(player, index)
    }

    fun removeFromQueue(index: Int) = withController { player ->
        if (!taken(player, index) { RoomAsk.Remove(index, it) }) remove(player, index)
    }

    fun moveInQueue(from: Int, to: Int) = withController { player ->
        if (!taken(player, from) { RoomAsk.Move(from, to, it) }) move(player, from, to)
    }

    /** What is asked of the song at [index], by its ID, when a room takes it. */
    private inline fun taken(player: Player, index: Int, ask: (String) -> RoomAsk): Boolean =
        ListenTogether.inRoom && index in 0 until player.mediaItemCount && ListenTogether.takes(ask(player.getMediaItemAt(index).mediaId))

    fun clearUpNext() = withController { player ->
        if (ListenTogether.forbids()) return@withController
        val count = player.mediaItemCount
        if (player.currentMediaItemIndex + 1 < count) player.removeMediaItems(player.currentMediaItemIndex + 1, count)
        queuedAhead = 0
        unshuffled = emptyList()
    }

    /**
     * Shuffles the songs to come, or puts them back in their order (songs added meanwhile at the
     * end); the songs added to the queue stay first, in their order.
     */
    fun toggleShuffle() = withController { player ->
        if (ListenTogether.forbids()) return@withController
        player.shuffleModeEnabled = false
        val count = player.mediaItemCount
        val current = player.currentMediaItemIndex
        val start = (current + 1 + queuedAhead).coerceIn(0, count)
        val upcoming = (start until count).map { player.getMediaItemAt(it) }
        if (!shuffled) {
            // Every song of the queue not played yet, those before the one playing too (a song chosen
            // near the end of a playlist doesn't leave only the few after it), as Spotify does.
            val earlier = (0 until current.coerceAtLeast(0)).map { player.getMediaItemAt(it) }
            val waiting = earlier.filter { it.mediaId !in played }
            val others = waiting + upcoming
            unshuffled = others
            if (waiting.isNotEmpty()) {
                // The songs before the one playing leave the history (it moves up), and join the rest.
                lastIndex -= waiting.size
                player.replaceMediaItems(0, current, earlier.filter { it.mediaId in played })
            }
            val from = start - waiting.size
            if (others.size > 1) player.replaceMediaItems(from, player.mediaItemCount, others.shuffled())
            else if (waiting.isNotEmpty()) player.replaceMediaItems(from, player.mediaItemCount, others)
        } else {
            if (upcoming.size > 1) player.replaceMediaItems(start, count, QueueOrder.restoring(unshuffled, upcoming) { it.mediaId })
            unshuffled = emptyList()
        }
        shuffled = !shuffled
        sync()
    }

    fun cycleRepeat() = withController { player ->
        if (ListenTogether.forbids(always = true)) return@withController
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    // MARK: Resume

    data class ResumePoint(
        val tracks: List<Track>, val index: Int, val positionMs: Long,
        val source: String = "", val playlistId: String? = null,
    ) {
        val track: Track? get() = tracks.getOrNull(index)
    }

    /** Where playback stood when the app was last closed, when nothing plays now. */
    fun resumePoint(): ResumePoint? {
        val json = Prefs.resumeState?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val tracks = Track.listFromJson(json.optJSONArray("tracks"))
        val index = json.optInt("index")
        if (index !in tracks.indices) return null
        // An episode's own place is written more often than the queue's: the newer one.
        val episode = tracks[index].takeIf { it.isPodcastEpisode && PodcastLibrary.state.value.progress[it.videoId] != null }
        val position = if (episode == null) json.optLong("position") else ((PodcastLibrary.state.value.startTime(episode.videoId) ?: 0.0) * 1000).toLong()
        return ResumePoint(
            tracks, index, position, json.optString("source"),
            json.optString("playlistId").takeIf { it.isNotEmpty() },
        )
    }

    fun resume(point: ResumePoint) {
        val items: List<MediaItem> = point.tracks.map { it.toMediaItem() }
        withController { player ->
            if (ListenTogether.takes(RoomAsk.Start(point.tracks, point.index))) return@withController
            source = point.source
            playlistId = point.playlistId
            player.setMediaItems(items, point.index, point.positionMs)
            player.prepare()
            player.play()
        }
    }

    // MARK: Sleep timer

    /** Pauses after [minutes], going down at the end; -1 pauses at the end of the song; null turns the timer off. */
    fun setSleepTimer(minutes: Int?) = SleepTimer.set(minutes)

    // MARK: Artwork colour

    private fun updateArtworkColor(track: Track?) {
        val url = track?.mediumArtwork
        if (url == colorFor) return
        colorFor = url
        if (url == null) {
            _artworkColor.value = null
            _artworkTone.value = null
            return
        }
        scope.launch {
            val tone = CoverTones.tone(appContext, url) ?: return@launch
            if (colorFor != url) return@launch
            _artworkColor.value = tone.tint
            _artworkTone.value = tone
        }
    }

    fun isLiked(track: Track) = Library.isLiked(track)
}

/** The order of songs in the queue, as the iPhone app's `PlaybackQueueOrder`. */
object QueueOrder {
    /**
     * [upcoming] in [original]'s order, as many times as each is still to come; the songs that weren't
     * in [original] (added meanwhile) after them, in their order.
     */
    fun <T, K> restoring(original: List<T>, upcoming: List<T>, key: (T) -> K): List<T> {
        val remaining = HashMap<K, Int>()
        for (item in upcoming) remaining[key(item)] = (remaining[key(item)] ?: 0) + 1
        val restored = ArrayList<T>(upcoming.size)
        for (list in listOf(original, upcoming)) {
            for (item in list) {
                val left = remaining[key(item)] ?: 0
                if (left > 0) {
                    restored += item
                    remaining[key(item)] = left - 1
                }
            }
        }
        return restored
    }

    /**
     * "Mischia persistente": every song of [queue] again, each once, in a new random order that doesn't
     * open with [last], the song that comes just before it. Nothing for a queue of a single song.
     */
    fun <T, K> anotherRound(queue: List<T>, last: K, random: kotlin.random.Random = kotlin.random.Random, key: (T) -> K): List<T> {
        val round = queue.distinctBy(key).shuffled(random)
        if (round.size < 2) return emptyList()
        return if (key(round.first()) == last) round.drop(1) + round.first() else round
    }
}
