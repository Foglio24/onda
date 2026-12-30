package com.onda.seaglass.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.room.ListenTogether
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** An episode of a podcast, said by the item's own type: asked many times a second while songs play, so not from the whole song. */
val MediaItem.isEpisode: Boolean get() = mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE

/** An episode playing or next: no crossfade, no AutoMix (talk isn't mixed into music). */
fun Player.involvesEpisode(): Boolean =
    currentMediaItem?.isEpisode == true || hasNextMediaItem() && getMediaItemAt(nextMediaItemIndex).isEpisode

/**
 * What the service does for the episodes it plays, as on the iPhone: each starts from where it was left, its place is kept
 * while it plays (also with the app closed), and reaching the end marks it as played. Main thread.
 */
@OptIn(UnstableApi::class)
internal class EpisodePlayback(private val scope: CoroutineScope, private val player: () -> Player?) {
    companion object {
        const val BACK_MS = 15_000L
        const val FORWARD_MS = 30_000L
        private const val NOTE_EVERY_MS = 5_000L

        /** In the notification and on the lock screen: back and forward within the episode, in the place of the other songs. */
        fun buttons(): List<CommandButton> = listOf(
            CommandButton.Builder(CommandButton.ICON_SKIP_BACK_15).setPlayerCommand(Player.COMMAND_SEEK_BACK)
                .setDisplayName(tr("Indietro di 15 secondi")).setSlots(CommandButton.SLOT_BACK).build(),
            CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                .setDisplayName(tr("Avanti di 30 secondi")).setSlots(CommandButton.SLOT_FORWARD).build(),
        )
    }

    private val _playing = MutableStateFlow(false)
    /** Whether what plays is an episode: it has its own speed and buttons. */
    val playing: StateFlow<Boolean> = _playing
    private var noting: Job? = null

    /** [item] starts, or nothing any more. */
    fun began(item: MediaItem?) {
        val player = player() ?: return
        val episode = item?.takeIf { it.isEpisode }?.toTrack()?.let { PodcastLibrary.state.value.episode(it.videoId) ?: PodcastEpisode.of(it) }
        _playing.value = episode != null
        if (episode != null) {
            PodcastLibrary.played(episode)
            // A queue set to start inside it ("Riprendi") says where; a room's starts where everyone's does.
            if (player.currentPosition < 1_000 && !ListenTogether.inRoom) {
                PodcastLibrary.state.value.startTime(episode.videoId)?.let { player.seekTo((it * 1000).toLong()) }
            }
        }
        playing(player.isPlaying)
    }

    /** The place in the queue changed: by then the player only knows the new one. */
    fun moved(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        val left = old.mediaItem?.takeIf { it.isEpisode }?.mediaId ?: return
        when {
            reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> PodcastLibrary.setFinished(left, true)
            // Moved within the episode; anything else leaves it, even to start it again.
            reason == Player.DISCONTINUITY_REASON_SEEK && old.mediaItemIndex == new.mediaItemIndex -> PodcastLibrary.note(left, new.positionMs / 1000.0, null)
            else -> PodcastLibrary.note(left, old.positionMs / 1000.0, null)
        }
    }

    fun playing(isPlaying: Boolean) {
        noting?.cancel()
        noting = null
        note()
        if (!isPlaying) return PodcastLibrary.flush()
        if (_playing.value) noting = scope.launch {
            while (true) {
                delay(NOTE_EVERY_MS)
                note()
            }
        }
    }

    /** The queue is over. */
    fun ended() {
        player()?.currentMediaItem?.takeIf { it.isEpisode }?.let { PodcastLibrary.setFinished(it.mediaId, true) }
    }

    private fun note() {
        val player = player() ?: return
        val item = player.currentMediaItem?.takeIf { it.isEpisode } ?: return
        // Not begun yet, or failed before it could: where it was left stays.
        if (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING) return
        PodcastLibrary.note(item.mediaId, player.currentPosition / 1000.0, player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { it / 1000.0 })
    }
}
