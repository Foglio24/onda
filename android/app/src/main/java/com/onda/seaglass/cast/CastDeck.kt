package com.onda.seaglass.cast

import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.EpisodePlayback
import com.onda.seaglass.playback.toTrack
import kotlinx.coroutines.CoroutineScope
import kotlin.math.roundToInt

/**
 * The player that stands for a Google Cast device: it holds the whole queue, while the device has only the song playing
 * and the next one ([CastBrain]). It takes the phone's own player's place in the session and in the service, so the
 * screens, the notification, the car, the sleep timer and the radio go on as they are.
 */
@OptIn(UnstableApi::class)
class CastDeck(
    looper: Looper,
    device: CastReceiver,
    scope: CoroutineScope,
    link: suspend (Track) -> CastLink,
    /** Something else plays on the device now. */
    private val lost: () -> Unit,
    private val volume: Volume,
) : SimpleBasePlayer(looper) {
    /** The device's own volume, 0 to 1; null until it has said it. */
    interface Volume {
        val level: Double?
        val isFixed: Boolean
        fun set(level: Double)
    }

    companion object {
        /** The clock the links' ends are on too. */
        fun seconds(): Double = SystemClock.elapsedRealtime() / 1000.0

        /** The steps the phone's volume keys move it by. */
        private const val STEPS = 20
        private val COMMANDS = Player.Commands.Builder().addAll(
            COMMAND_PLAY_PAUSE, COMMAND_PREPARE, COMMAND_STOP, COMMAND_RELEASE, COMMAND_SEEK_TO_DEFAULT_POSITION,
            COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD,
            COMMAND_SET_REPEAT_MODE, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA, COMMAND_SET_MEDIA_ITEM,
            COMMAND_CHANGE_MEDIA_ITEMS, COMMAND_GET_DEVICE_VOLUME,
        ).build()
        private val VOLUME = intArrayOf(COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
        private val THERE: DeviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMaxVolume(STEPS).build()
    }

    /** A place in the queue: the same song can have several. */
    private class Entry(val uid: Long, val item: MediaItem) {
        val track: Track by lazy { item.toTrack() ?: Track(item.mediaId, item.mediaMetadata.title?.toString().orEmpty(), emptyList()) }
    }

    private var count = 0L
    private fun entry(item: MediaItem) = Entry(++count, item)

    private var entries = listOf<Entry>()
    private var index = 0
    private var repeat = REPEAT_MODE_OFF
    private var plays = false
    private var why = PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
    /** It has been told to play what the queue has: until then, and after an error, only the place is kept. */
    private var isPrepared = false
    private var isOver = false
    /** Paused where a song ended ("Fine del brano"): the one after it is next. */
    private var isBetween = false
    private var error: PlaybackException? = null
    /** Where the song is while the device has none; null: as the device says. */
    private var held: Long? = 0
    /** How the next state came about, when it's the songs that followed one another. */
    private var wentOn = false
    /** A command is being carried out: what the brain says meanwhile is part of it. */
    private var isBusy = false

    /** Pauses where the song playing ends, with nothing after it. */
    var pausesAtSongEnd = false
        set(value) {
            if (field == value) return
            field = value
            giveNext()
        }

    private val events = object : CastEvents {
        override fun advanced(key: Any) {
            val at = entries.indexOfFirst { it.uid == key }
            if (at < 0) {
                // Taken out of the queue as it began there.
                val next = nextIndex() ?: return stopThere(over = true)
                index = next
                begin(0)
            } else {
                index = at
                giveNext()
            }
            wentOn = true
            invalidateState()
        }

        override fun ended() {
            if (pausesAtSongEnd) {
                isBetween = true
                plays = false
                why = PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
            } else {
                isOver = true
            }
            invalidateState()
        }

        override fun failed(error: Exception) {
            held = position()
            isPrepared = false
            this@CastDeck.error = PlaybackException(error.message, error, PlaybackException.ERROR_CODE_REMOTE_ERROR)
            invalidateState()
        }

        override fun lost() {
            held = position()
            isPrepared = false
            invalidateState()
            this@CastDeck.lost()
        }

        override fun changed() {
            if (isBusy) return
            if (plays != brain.playing) {
                // From the television's remote, or someone else's phone.
                plays = brain.playing
                why = PLAY_WHEN_READY_CHANGE_REASON_REMOTE
            }
            invalidateState()
        }
    }
    private val brain: CastBrain = CastBrain(device, scope, link, events, ::seconds)

    fun heard(status: CastStatus) = brain.heard(status)

    fun volumeChanged() = invalidateState()

    /** The queue of the phone's own player, from where it is. */
    fun take(items: List<MediaItem>, index: Int, positionMs: Long, playing: Boolean, repeatMode: Int) {
        entries = items.map(::entry)
        this.index = index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        repeat = repeatMode
        plays = playing
        isPrepared = true
        begin(positionMs)
        invalidateState()
    }

    // MARK: What the device is told

    private fun position(): Long = held ?: (brain.position * 1000).toLong()

    private fun begin(positionMs: Long) {
        val entry = entries.getOrNull(index)
        error = null
        isBetween = false
        isOver = entry == null
        held = if (entry == null) 0 else null
        whole {
            if (entry == null) brain.stop() else brain.play(CastEntry(entry.uid, entry.track), positionMs / 1000.0, plays)
        }
        giveNext()
    }

    private fun nextIndex(): Int? = when {
        entries.isEmpty() -> null
        repeat == REPEAT_MODE_ONE -> index
        index + 1 < entries.size -> index + 1
        repeat == REPEAT_MODE_ALL -> 0
        else -> null
    }

    private fun giveNext() {
        if (!isPrepared || isOver || isBetween) return
        val next = if (pausesAtSongEnd) null else nextIndex()?.let(entries::get)
        brain.next(next?.let { CastEntry(it.uid, it.track) })
    }

    /** Nothing more is asked of the device: what it plays stops. */
    private fun stopThere(over: Boolean) {
        held = position()
        whole {
            if (brain.playing) brain.pause()
            brain.stop()
        }
        isOver = over
        isBetween = false
    }

    private inline fun whole(command: () -> Unit) {
        val before = isBusy
        isBusy = true
        try {
            command()
        } finally {
            isBusy = before
        }
    }

    private inline fun command(change: () -> Unit): ListenableFuture<*> {
        whole(change)
        return Futures.immediateVoidFuture()
    }

    // MARK: What the player is asked

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) = command {
        plays = playWhenReady
        why = PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
        when {
            !isPrepared || isOver -> Unit
            !playWhenReady -> brain.pause()
            isBetween -> {
                val next = nextIndex()
                if (next != null) {
                    index = next
                    wentOn = true
                    begin(0)
                } else {
                    isBetween = false
                    isOver = true
                }
            }
            else -> brain.resume()
        }
    }

    override fun handlePrepare() = command {
        if (!isPrepared) {
            isPrepared = true
            begin(position())
        }
    }

    override fun handleStop() = command {
        if (isPrepared) {
            stopThere(over = false)
            isPrepared = false
        }
    }

    override fun handleRelease() = command { brain.stop() }

    override fun handleSetRepeatMode(repeatMode: Int) = command {
        repeat = repeatMode
        giveNext()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = command {
        // (Without a place: there's no next song, or no previous one.)
        if (mediaItemIndex == C.INDEX_UNSET || entries.isEmpty()) return@command
        val to = if (positionMs == C.TIME_UNSET) 0 else positionMs
        val at = mediaItemIndex.coerceIn(entries.indices)
        val isSame = at == index
        index = at
        when {
            !isPrepared -> held = to
            isSame && !isOver && !isBetween -> brain.seek(to / 1000.0)
            else -> begin(to)
        }
    }

    // The queue.

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) = command {
        entries = mediaItems.map(::entry)
        index = if (startIndex == C.INDEX_UNSET || entries.isEmpty()) 0 else startIndex.coerceIn(entries.indices)
        val from = if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs
        if (isPrepared) begin(from) else held = from
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>) = command {
        change(entries.take(index) + mediaItems.map(::entry) + entries.drop(index))
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int) = command {
        change(entries.take(fromIndex) + entries.drop(toIndex))
    }

    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>) = command {
        change(entries.take(fromIndex) + mediaItems.map(::entry) + entries.drop(toIndex))
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) = command {
        change(entries.toMutableList().also { Util.moveItems(it, fromIndex, toIndex, newIndex) })
    }

    /** The queue rearranged around the song playing, which goes on as long as it's still in it. */
    private fun change(list: List<Entry>) {
        val before = entries
        val current = before.getOrNull(index)
        entries = list
        val at = list.indexOfFirst { it === current }
        if (at >= 0) {
            index = at
            return giveNext()
        }
        val after = before.drop(index + 1).firstOrNull { it in list }
        index = (if (after != null) list.indexOf(after) else list.lastIndex).coerceAtLeast(0)
        if (isPrepared) begin(0) else held = 0
    }

    // The device's volume.

    private val step: Int get() = ((volume.level ?: 0.0) * STEPS).roundToInt().coerceIn(0, STEPS)

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int) = command { volume.set(deviceVolume.toDouble() / STEPS) }
    override fun handleIncreaseDeviceVolume(flags: Int) = command { volume.set((step + 1).coerceAtMost(STEPS).toDouble() / STEPS) }
    override fun handleDecreaseDeviceVolume(flags: Int) = command { volume.set((step - 1).coerceAtLeast(0).toDouble() / STEPS) }

    // MARK: How it is

    private var shown: List<Entry>? = null
    private var shownAs = listOf<MediaItemData>()

    private fun described(entry: Entry, seconds: Double?): MediaItemData = MediaItemData.Builder(entry.uid).setMediaItem(entry.item).setIsSeekable(true)
        .setDurationUs(seconds?.takeIf { it > 0 }?.let { (it * C.MICROS_PER_SECOND).toLong() } ?: C.TIME_UNSET).build()

    override fun getState(): State {
        if (shown !== entries) {
            shown = entries
            shownAs = entries.map { described(it, it.track.duration) }
        }
        // The song playing has the length the device found.
        val length = brain.duration.takeIf { held == null && it > 0 && entries.getOrNull(index)?.uid == brain.key }
        if (length != null && shownAs[index].durationUs != (length * C.MICROS_PER_SECOND).toLong()) {
            shownAs = shownAs.toMutableList().also { it[index] = described(entries[index], length) }
        }
        val isEmpty = entries.isEmpty()
        val state = State.Builder()
            .setAvailableCommands(
                COMMANDS.buildUpon()
                    .addIf(COMMAND_SEEK_TO_NEXT, hasNext).addIf(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, hasNext)
                    .addIf(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, index > 0 || repeat == REPEAT_MODE_ALL && !isEmpty)
                    .apply { if (!volume.isFixed) addAll(*VOLUME) }.build(),
            )
            .setSeekBackIncrementMs(EpisodePlayback.BACK_MS).setSeekForwardIncrementMs(EpisodePlayback.FORWARD_MS)
            .setPlaylist(shownAs)
            .setCurrentMediaItemIndex(if (isEmpty) C.INDEX_UNSET else index)
            .setPlayWhenReady(plays, why)
            .setPlaybackState(
                when {
                    !isPrepared -> STATE_IDLE
                    isEmpty || isOver -> STATE_ENDED
                    brain.loading -> STATE_BUFFERING
                    else -> STATE_READY
                },
            )
            .setPlayerError(error)
            .setRepeatMode(repeat)
            .setDeviceInfo(THERE)
            .setDeviceVolume(step)
        if (!isEmpty) state.setContentPositionMs(placed(position(), runs = isPrepared && plays && !isOver && !isBetween && !brain.loading))
        if (wentOn) {
            wentOn = false
            state.setPositionDiscontinuity(DISCONTINUITY_REASON_AUTO_TRANSITION, 0)
        }
        return state.build()
    }

    /** Each state keeps the place it had, going on by itself while the song runs: it's compared with the state after it. */
    private fun placed(from: Long, runs: Boolean): PositionSupplier {
        if (!runs) return PositionSupplier.getConstant(from)
        val length = shownAs[index].durationUs.let { if (it == C.TIME_UNSET) Long.MAX_VALUE else it / 1000 }
        val since = SystemClock.elapsedRealtime()
        return PositionSupplier { minOf(from + SystemClock.elapsedRealtime() - since, maxOf(from, length)) }
    }

    /** ("Ripeti brano" is for songs that end: "next" goes on.) */
    private val hasNext: Boolean get() = index + 1 < entries.size || repeat == REPEAT_MODE_ALL && entries.isNotEmpty()
}
