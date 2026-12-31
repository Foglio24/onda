package com.onda.seaglass.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import com.onda.seaglass.model.Track
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.room.RoomAsk
import com.onda.seaglass.room.RoomOutput
import com.onda.seaglass.room.RoomPlayback
import kotlin.math.abs

/**
 * The service's player as a room moves it ([com.onda.seaglass.room.RoomBrain]). It works on the player itself, under
 * [RoomPlayer], which is what everyone else reaches.
 */
class RoomDeck(
    private val player: Player,
    /** Android stopped the music of this phone only, or gave it back: the others in the room go on meanwhile. */
    private val pausesHere: (Boolean) -> Unit = {},
    /** Stops any transition when joining or losing control of the room's playback. */
    private val onTransitionsStopped: () -> Unit = {},
    /** The queue index and position heard in the rendered mix while the main player catches up. */
    private val transitionPosition: () -> Pair<Int, Double>? = { null },
) : RoomOutput, Player.Listener {
    private companion object {
        /** Another app that plays, headphones pulled out, the sleep timer at the song's end. */
        val STOPS_ONLY_HERE = setOf(
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM, Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG,
        )
    }

    private var repeatBefore = Player.REPEAT_MODE_OFF
    private var inRoom = false
    private var hostPlayback = false
    internal val permitsTransitions: Boolean get() = !inRoom || hostPlayback

    init {
        player.addListener(this)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady && reason in STOPS_ONLY_HERE) pausesHere(true)
    }

    /** Another app has the sound for a moment (a phone call); after it the room is found again. */
    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        if (away) pausesHere(true) else if (player.playWhenReady) pausesHere(false)
    }

    // The queue as a room wants it: the same list as long as it doesn't change.
    private var timeline: Timeline? = null
    private var ids = listOf<String>()
    private var tracks = listOf<Track>()

    private fun queue(): List<Track> {
        val now = player.currentTimeline
        if (now !== timeline) {
            // (A new timeline also comes when a song's length becomes known.)
            timeline = now
            val items = (0 until player.mediaItemCount).map(player::getMediaItemAt)
            val names = items.map { it.mediaId }
            if (names != ids) {
                ids = names
                tracks = items.map { it.toTrack() ?: Track(it.mediaId, it.mediaMetadata.title?.toString().orEmpty(), emptyList()) }
            }
        }
        return tracks
    }

    override fun look(): RoomPlayback {
        val tracks = queue()
        heardMixPosition()?.let { (index, position) ->
            // The audible file keeps playing while the main player, muted, seeks or buffers.
            return RoomPlayback(tracks, index, position, playing = true, ready = true, duration = tracks.getOrNull(index)?.duration)
        }
        val ended = player.playbackState == Player.STATE_ENDED
        return RoomPlayback(
            tracks, player.currentMediaItemIndex, player.currentPosition / 1000.0,
            playing = player.playWhenReady && !ended, ready = (player.playbackState == Player.STATE_READY || ended) && !away,
            duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { it / 1000.0 }, failed = player.playerError != null,
        )
    }

    /** Another app has the sound for now: Android gives it back by itself. */
    private val away: Boolean get() = player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE

    private fun heardMixPosition(): Pair<Int, Double>? = if (hostPlayback && !away) transitionPosition() else null

    override fun load(tracks: List<Track>, index: Int, position: Double, playing: Boolean) {
        val items = tracks.map { it.toMediaItem() }
        val at = player.currentMediaItemIndex
        heardHere()
        val goesOn = player.playerError == null && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED &&
            player.currentMediaItem?.mediaId == items[index].mediaId && abs(player.currentPosition / 1000.0 - position) < 1.5
        PlayerController.newQueue()
        if (goesOn) {
            // Only what's different changes: the song playing and the next one, already on its way, stay.
            replace(at + 1, player.mediaItemCount, items.drop(index + 1))
            replace(0, at, items.take(index))
            setPlaying(playing)
        } else {
            player.setMediaItems(items, index, (position * 1000).toLong())
            player.prepare()
            player.playWhenReady = playing
        }
    }

    private var shown: List<Track>? = null

    /** The queue without its sound: not prepared, the player loads nothing, and there's no notification. */
    override fun show(tracks: List<Track>, index: Int, position: Double, playing: Boolean) {
        player.playWhenReady = false
        if (player.playbackState != Player.STATE_IDLE) player.stop()
        if (tracks !== shown) {
            shown = tracks
            val items = tracks.map { it.toMediaItem() }
            val at = player.currentMediaItemIndex
            PlayerController.newQueue()
            if (player.currentMediaItem?.mediaId == items[index].mediaId) {
                replace(at + 1, player.mediaItemCount, items.drop(index + 1))
                replace(0, at, items.take(index))
            } else {
                player.setMediaItems(items, index, 0)
            }
        } else if (player.currentMediaItemIndex != index) {
            player.seekToDefaultPosition(index)
        }
        PlayerController.playsElsewhere(position, playing)
    }

    /** What's heard is this player's again. */
    private fun heardHere() {
        shown = null
        PlayerController.playsHere()
    }

    /** The songs from [from] to [to] become [items], from the first that isn't the same. */
    private fun replace(from: Int, to: Int, items: List<MediaItem>) {
        var same = 0
        while (same < items.size && from + same < to && player.getMediaItemAt(from + same).mediaId == items[same].mediaId) same++
        if (from + same < to || same < items.size) player.replaceMediaItems(from + same, to, items.drop(same))
    }

    override fun seek(position: Double) {
        val ms = (position * 1000).toLong()
        val mixIndex = heardMixPosition()?.first
        if (mixIndex == null) player.seekTo(ms) else player.seekTo(mixIndex, ms)
    }

    /** During a mix the muted player may already be on the song after the one reported to the room. */
    private fun skip(next: Boolean) {
        val heard = heardMixPosition()
        if (heard == null) {
            if (next) player.seekToNextMediaItem() else player.seekToPrevious()
            return
        }
        val (index, position) = heard
        val timeline = player.currentTimeline
        val repeat = player.repeatMode
        val shuffled = player.shuffleModeEnabled
        if (next) {
            val after = timeline.getNextWindowIndex(index, repeat, shuffled)
            if (after != C.INDEX_UNSET) player.seekToDefaultPosition(after)
        } else {
            val before = timeline.getPreviousWindowIndex(index, repeat, shuffled)
            val target = if (before == C.INDEX_UNSET || position * 1000 > player.maxSeekToPreviousPosition) index else before
            player.seekToDefaultPosition(target)
        }
    }

    private fun pause() {
        val heard = heardMixPosition()
        setPlaying(false)
        if (heard == null || away) return
        val (index, position) = heard
        val ms = (position * 1000).toLong()
        if (index != player.currentMediaItemIndex || abs(ms - player.currentPosition) > 100) player.seekTo(index, ms)
    }

    override fun setPlaying(playing: Boolean) {
        // (Paused, it would no longer be given the sound back.)
        if (!playing && away) return
        if (playing && player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) player.prepare()
        player.playWhenReady = playing
    }

    override fun setRate(rate: Double) {
        if (abs(player.playbackParameters.speed - rate) > 0.0005) player.playbackParameters = PlaybackParameters(rate.toFloat(), 1f)
    }

    override fun perform(ask: RoomAsk) {
        when (ask) {
            RoomAsk.Play -> {
                if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(0)
                setPlaying(true)
            }
            RoomAsk.Pause -> pause()
            RoomAsk.Next -> skip(next = true)
            RoomAsk.Previous -> skip(next = false)
            is RoomAsk.Seek -> seek(ask.position)
            is RoomAsk.Jump -> PlayerController.skip(player, ask.index)
            is RoomAsk.Remove -> PlayerController.remove(player, ask.index)
            is RoomAsk.Move -> PlayerController.move(player, ask.from, ask.to)
            is RoomAsk.Insert -> PlayerController.insert(player, ask.index, ask.tracks)
            // (The room says where they go.)
            is RoomAsk.Add, is RoomAsk.PlayNext -> {}
            is RoomAsk.Start -> start(ask.tracks, ask.index)
        }
    }

    private fun start(tracks: List<Track>, index: Int) {
        PlayerController.newQueue()
        player.setMediaItems(tracks.map { it.toMediaItem() }, index.coerceIn(tracks.indices), 0)
        player.prepare()
        player.play()
    }

    override fun roomHostPlayback(allowed: Boolean) {
        if (hostPlayback == allowed) return
        hostPlayback = allowed
        if (!allowed) onTransitionsStopped()
    }

    override fun entered() {
        inRoom = true
        hostPlayback = false
        onTransitionsStopped()
        repeatBefore = player.repeatMode
        player.repeatMode = Player.REPEAT_MODE_OFF
    }

    override fun left() {
        inRoom = false
        hostPlayback = false
        heardHere()
        player.repeatMode = repeatBefore
    }
}

/**
 * The player the session shows: the app's own screens, the notification, the headphones' buttons, a watch and the
 * car all reach it. In a room what they press goes through the room, for everyone; outside it's the player as it is.
 */
@OptIn(UnstableApi::class)
class RoomPlayer(player: Player) : ForwardingPlayer(player) {
    override fun play() {
        if (!ListenTogether.takes(RoomAsk.Play)) super.play()
    }

    override fun pause() {
        if (!ListenTogether.takes(RoomAsk.Pause)) super.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) play() else pause()

    override fun stop() {
        if (!ListenTogether.pausesHere(true)) super.stop()
    }

    // MARK: Moving about

    override fun seekTo(positionMs: Long) {
        if (!ListenTogether.takes(RoomAsk.Seek(positionMs / 1000.0))) super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (!ListenTogether.inRoom) return super.seekTo(mediaItemIndex, positionMs)
        if (mediaItemIndex == currentMediaItemIndex) seekTo(if (positionMs == C.TIME_UNSET) 0 else positionMs) else jump(mediaItemIndex)
    }

    override fun seekToDefaultPosition() = seekTo(0)

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        if (ListenTogether.inRoom) jump(mediaItemIndex) else super.seekToDefaultPosition(mediaItemIndex)
    }

    private fun jump(index: Int) {
        if (index in 0 until mediaItemCount) ListenTogether.takes(RoomAsk.Jump(index, getMediaItemAt(index).mediaId))
    }

    override fun seekToNext() {
        if (!ListenTogether.takes(RoomAsk.Next)) super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        if (!ListenTogether.takes(RoomAsk.Next)) super.seekToNextMediaItem()
    }

    override fun seekToPrevious() {
        if (!ListenTogether.takes(RoomAsk.Previous)) super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() {
        if (!ListenTogether.takes(RoomAsk.Previous)) super.seekToPreviousMediaItem()
    }

    override fun seekForward() = by(seekForwardIncrement) { super.seekForward() }

    override fun seekBack() = by(-seekBackIncrement) { super.seekBack() }

    private inline fun by(ms: Long, otherwise: () -> Unit) {
        if (ListenTogether.inRoom) seekTo((currentPosition + ms).coerceAtLeast(0)) else otherwise()
    }

    // MARK: The queue. Whoever holds the room changes theirs, and the others get it; a guest asks.

    /** A new queue: true when it was asked of the holder. */
    private fun starts(items: List<MediaItem>, index: Int): Boolean {
        if (!ListenTogether.inRoom) return false
        val tracks = items.mapNotNull { it.toTrack() }
        return tracks.isNotEmpty() && ListenTogether.takes(RoomAsk.Start(tracks, index.coerceIn(tracks.indices)))
    }

    override fun setMediaItem(mediaItem: MediaItem) = setMediaItems(listOf(mediaItem))

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) = setMediaItems(listOf(mediaItem), 0, startPositionMs)

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) = setMediaItems(listOf(mediaItem), resetPosition)

    override fun setMediaItems(mediaItems: List<MediaItem>) {
        if (!starts(mediaItems, 0)) super.setMediaItems(mediaItems)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
        if (!starts(mediaItems, 0)) super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (!starts(mediaItems, startIndex)) super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun addMediaItem(mediaItem: MediaItem) = addMediaItems(listOf(mediaItem))

    override fun addMediaItem(index: Int, mediaItem: MediaItem) = addMediaItems(index, listOf(mediaItem))

    override fun addMediaItems(mediaItems: List<MediaItem>) = addMediaItems(mediaItemCount, mediaItems)

    override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
        if (!ListenTogether.follows) return super.addMediaItems(index, mediaItems)
        val tracks = mediaItems.mapNotNull { it.toTrack() }
        if (tracks.isNotEmpty()) ListenTogether.takes(if (index == currentMediaItemIndex + 1) RoomAsk.PlayNext(tracks) else RoomAsk.Add(tracks))
    }

    override fun removeMediaItem(index: Int) {
        if (ListenTogether.follows) ListenTogether.takes(RoomAsk.Remove(index, getMediaItemAt(index).mediaId)) else super.removeMediaItem(index)
    }

    override fun moveMediaItem(currentIndex: Int, newIndex: Int) {
        if (ListenTogether.follows) ListenTogether.takes(RoomAsk.Move(currentIndex, newIndex, getMediaItemAt(currentIndex).mediaId))
        else super.moveMediaItem(currentIndex, newIndex)
    }

    // What the app never asks of a guest's queue through here is left to who holds the room.

    override fun removeMediaItems(fromIndex: Int, toIndex: Int) {
        if (!ListenTogether.follows) super.removeMediaItems(fromIndex, toIndex)
    }

    override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) {
        if (!ListenTogether.follows) super.moveMediaItems(fromIndex, toIndex, newIndex)
    }

    override fun replaceMediaItem(index: Int, mediaItem: MediaItem) = replaceMediaItems(index, index + 1, listOf(mediaItem))

    override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>) {
        if (!ListenTogether.follows) super.replaceMediaItems(fromIndex, toIndex, mediaItems)
    }

    override fun clearMediaItems() {
        if (!ListenTogether.follows) super.clearMediaItems()
    }

    override fun setRepeatMode(repeatMode: Int) {
        if (!ListenTogether.inRoom) super.setRepeatMode(repeatMode)
    }

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (!ListenTogether.inRoom) super.setShuffleModeEnabled(shuffleModeEnabled)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        if (!ListenTogether.inRoom) super.setPlaybackParameters(playbackParameters)
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (!ListenTogether.inRoom) super.setPlaybackSpeed(speed)
    }
}
