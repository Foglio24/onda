package com.onda.seaglass.playback

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.onda.seaglass.MainActivity
import com.onda.seaglass.R
import com.onda.seaglass.cast.CastAwake
import com.onda.seaglass.cast.CastDeck
import com.onda.seaglass.cast.GoogleCast
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.data.SelfUpdate
import com.onda.seaglass.data.Streams
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.karaoke.Karaoke
import com.onda.seaglass.playback.karaoke.KaraokeMode
import com.onda.seaglass.playback.karaoke.KaraokeProcessor
import com.onda.seaglass.account.Account
import com.onda.seaglass.room.ListenTogether
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

private const val TRACK_KEY = "seaglass.track"

/** A song as the player knows it: its ID, the details for the notification, and the whole [Track]. */
fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(videoId)
    .setUri(streamUri(videoId))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(largeArtwork?.let(Uri::parse))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(if (isPodcastEpisode) MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE else MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(Bundle().apply { putString(TRACK_KEY, toJson().toString()) })
            .build(),
    )
    .build()

fun MediaItem.toTrack(): Track? =
    mediaMetadata.extras?.getString(TRACK_KEY)?.let { runCatching { Track.fromJson(JSONObject(it)) }.getOrNull() }

/** What the player tells the screens that isn't part of the player's own state. */
object PlaybackEvents {
    val error = MutableStateFlow<String?>(null)
    val radioLoading = MutableStateFlow(false)
}

/**
 * Plays in the background with a media notification and lock-screen controls (Media3). When the
 * queue is about to run out, "Radio automatica" adds similar songs, as on the iPhone.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    companion object {
        /**
         * The app isn't open: swiped away while the music went on ("Ferma la musica quando chiudi l'app" off), or
         * never opened, with the music started from a widget or the car. MainActivity says when it is.
         */
        @Volatile var appClosed = true
        /** How long a paused song stays in the notifications once the app is closed. */
        private const val SILENT_WITHOUT_APP_MS = 5 * 60_000L
        /** Songs that can fail in a row before the music stops. */
        private const val MOST_FAILURES = 3
    }

    private var session: MediaLibrarySession? = null
    /**
     * The player heard: the phone's [own], or the one that stands for a Google Cast device ([CastDeck]) while the music is
     * there. The session's passes through the room first ([RoomPlayer]).
     */
    private var player: Player? = null
    private var own: ExoPlayer? = null
    private var castAwake: CastAwake? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val episodes = EpisodePlayback(scope) { player }
    private var extending = false
    private var retried: String? = null
    /** Songs that failed in a row: after a few, playback stops instead of running through the queue. */
    private var failures = 0
    private var transitions: Transitions? = null
    private val volumePause = VolumePause()
    /** The service's end, once the music has stopped with the app closed. */
    private var closing: Job? = null
    /** The main player's AutoMix filters (the next song's bass while the two play together). */
    private val mainFilter = com.onda.seaglass.playback.automix.MixFilter()
    /** The karaoke in the main player's audio. */
    private val karaokeProcessor = KaraokeProcessor()
    private var detachBitPerfect: () -> Unit = {}

    override fun onCreate() {
        super.onCreate()
        val resolving = audioDataSourceFactory()
        val player = ExoPlayer.Builder(this, FilteredRenderers(this, mainFilter, karaokeProcessor))
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setLoadControl(songBuffer())
            .setAudioAttributes(SystemSound.attributes(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // The phone's volume, for "Pausa quando il volume è a zero".
            .setDeviceVolumeControlEnabled(true)
            .setSeekBackIncrementMs(EpisodePlayback.BACK_MS)
            .setSeekForwardIncrementMs(EpisodePlayback.FORWARD_MS)
            .build()
        this.player = player
        PlayerController.service = { this.player }
        own = player
        player.addListener(listener)
        GoogleCast.attach(casting)
        val roomDeck = RoomDeck(
            player,
            pausesHere = { ListenTogether.pausesHere(it) },
            onTransitionsStopped = { transitions?.resetForRoom() },
            transitionPosition = { transitions?.roomPosition() },
        )
        ListenTogether.attach(roomDeck)
        SystemSound.opened(this, player.audioSessionId)
        scope.launch {
            Prefs.systemEffects.flow.collect { SystemSound.apply(this@PlaybackService) }
        }
        scope.launch {
            Prefs.musicHaptics.flow.collect {
                // Setting them again, even the same, would start the sound's output over.
                val attributes = SystemSound.attributes()
                if (player.audioAttributes != attributes) player.setAudioAttributes(attributes, true)
                SystemSound.apply(this@PlaybackService)
            }
        }
        // Karaoke and manual tempo prevent transitions. In a room, only the host's own device makes them.
        transitions = Transitions(
            this, player, mainFilter, scope, gainOf = ::gainOf,
            allowed = {
                this@PlaybackService.player !is CastDeck && !BitPerfect.active && Karaoke.mode.value == KaraokeMode.OFF &&
                    PlaybackTempo.effective() == 0.0 && roomDeck.permitsTransitions && !player.involvesEpisode() &&
                    !SleepTimer.atSongEnd.value && transitions?.volumes?.quiet == 1f
            },
        ).also { it.start() }
        scope.launch {
            Account.signedIn.collect {
                if (!Account.canUseApp) {
                    if (ListenTogether.inRoom) ListenTogether.leave()
                    this@PlaybackService.player?.pause()
                    transitions?.stop()
                    if (GoogleCast.inUse) GoogleCast.disconnect()
                }
            }
        }
        Karaoke.attach(this, player, karaokeProcessor, scope)
        detachBitPerfect = BitPerfect.attach(this, player)
        // A song's loudness arrives with its link, on a loading thread.
        Streams.onLoudness = { videoId -> scope.launch { if (this@PlaybackService.player?.currentMediaItem?.mediaId == videoId) applyVolume() } }
        scope.launch {
            Prefs.normalizeVolume.flow.collect { applyVolume() }
        }
        scope.launch {
            Prefs.volumeLevel.flow.collect { applyVolume() }
        }
        // "Tempo": set on the player only when what plays changes (the tempo, the key lock, Premium or
        // bit-perfect output), never per tick. A mix under way stops first, so its own speed changes
        // don't take the tempo back.
        scope.launch {
            val premium = combine(Account.signedIn, Account.details, Account.premiumEnabled) { _, _, _ -> Account.unlocks() }
            val together = ListenTogether.state.map { it.info != null }.distinctUntilChanged()
            // An episode's speed is its own, and the voice keeps its pitch.
            val talk = combine(episodes.playing, Prefs.episodeSpeed.flow, BitPerfect.status, together) { isEpisode, speed, bitPerfect, inRoom ->
                if (!isEpisode) null else if (inRoom || bitPerfect is BitPerfect.Status.Active) 0.0 else speed - 1.0
            }
            combine(Prefs.tempo, Prefs.keyLock.flow, BitPerfect.status, premium, together) { tempo, keyLock, bitPerfect, unlocked, inRoom ->
                (if (unlocked && !inRoom && bitPerfect !is BitPerfect.Status.Active) tempo else 0.0) to (inRoom || keyLock)
            }.combine(talk) { song, episode -> if (episode != null) episode to true else song }.distinctUntilChanged().collect { (tempo, keyLock) ->
                if (tempo != 0.0) transitions?.stop()
                val speed = (1 + tempo).toFloat()
                player.playbackParameters = PlaybackParameters(speed, if (keyLock) 1f else speed)
            }
        }
        // An update of the app waits for the room to end too.
        scope.launch {
            ListenTogether.state.map { it.info != null }.distinctUntilChanged().collect { noteMusic() }
        }
        // The sleep timer: the music goes down over its last seconds, then pauses. "Fine del brano" pauses
        // where the song ends, with no mix into the next one.
        scope.launch {
            SleepTimer.endsAt.collectLatest { end ->
                end ?: return@collectLatest
                SleepFade.run(
                    end, now = SystemClock::elapsedRealtime, wait = { delay(it) },
                    fades = { player.isPlaying && !BitPerfect.active },
                    quiet = { transitions?.volumes?.quiet = it }, minutes = { SleepTimer.left.value = it },
                    pause = { if (!ListenTogether.pausesHere(true)) this@PlaybackService.player?.pause() },
                )
                SleepTimer.set(null)
            }
        }
        scope.launch {
            SleepTimer.atSongEnd.collect {
                player.pauseAtEndOfMediaItems = it
                (this@PlaybackService.player as? CastDeck)?.pausesAtSongEnd = it
            }
        }
        // Bit-perfect output passes the samples as they are: no equalizer or sound processing then.
        scope.launch {
            BitPerfect.status.collect {
                Equalizer.bypass = it is BitPerfect.Status.Active
                SoundAudioProcessor.bypass = it is BitPerfect.Status.Active
                karaokeProcessor.bypass = it is BitPerfect.Status.Active
            }
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val libraryCallback = LibraryCallback(scope, CarLibrary.app) { Account.canUseApp }
        session = MediaLibrarySession.Builder(this, RoomPlayer(player), libraryCallback)
            .setSessionActivity(open)
            .build()
        scope.launch {
            episodes.playing.collect { session?.setMediaButtonPreferences(if (it) EpisodePlayback.buttons() else emptyList()) }
        }
        // The car's pages follow the library (nobody is told when no car is looking).
        scope.launch {
            val downloaded = com.onda.seaglass.data.Downloads.items.map { items -> items.values.count { it.isComplete } }.distinctUntilChanged()
            combine(Library.liked, Library.playlists, Library.history, downloaded) { _, _, _, _ -> }.drop(1).collect {
                CarLibrary.changing.forEach { session?.notifyChildrenChanged(it, Int.MAX_VALUE, null) }
            }
        }
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) },
        )
    }

    /** The music goes to a Google Cast device and comes back: its player and the phone's own take each other's place. */
    private val casting = object : GoogleCast.Host {
        override val playing: Boolean
            get() = player?.let { it.playWhenReady && it.playbackState != Player.STATE_IDLE && it.playbackState != Player.STATE_ENDED } == true

        override fun castTo(deck: CastDeck, playing: Boolean) {
            val own = own ?: return
            transitions?.stop()
            val at = own.currentPosition
            hand(deck) {
                own.stop()
                deck.pausesAtSongEnd = SleepTimer.atSongEnd.value
                deck.take(queue(own), own.currentMediaItemIndex, at, playing, own.repeatMode)
            }
            castAwake = CastAwake(this@PlaybackService, deck)
        }

        override fun castBack(goesOn: Boolean) {
            val own = own ?: return
            val deck = player as? CastDeck ?: return
            val plays = goesOn && playing
            castAwake?.end()
            castAwake = null
            // What can't be played here right away (there may be no network) doesn't run through the queue by itself.
            if (!plays) failures = MOST_FAILURES
            hand(own) {
                own.setMediaItems(queue(deck), deck.currentMediaItemIndex, deck.currentPosition)
                own.repeatMode = deck.repeatMode
                own.playWhenReady = plays
                own.prepare()
            }
            deck.release()
            applyVolume()
        }

        private fun queue(player: Player) = (0 until player.mediaItemCount).map(player::getMediaItemAt)

        /** The listener hears only what happens from now on: the song playing is the same, and was already counted. */
        private fun hand(to: Player, moving: () -> Unit) {
            player?.removeListener(listener)
            ListeningLog.playing(false)
            episodes.playing(false)
            moving()
            player = to
            to.addListener(listener)
            session?.player = RoomPlayer(to)
            ListeningLog.playing(to.isPlaying)
            episodes.playing(to.isPlaying)
            noteMusic()
            saveResumeState()
            // (A song that can't be played there is refused at once, before anyone listens.)
            to.playerError?.let(listener::onPlayerError)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /**
     * The app swiped away from the recent apps: the music stops with it, as on the iPhone (where
     * closing the app from the switcher stops playback). Where it was stays for "Riprendi".
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        saveResumeState()
        val player = player
        // "Ferma la musica quando chiudi l'app" off: what plays goes on, from its notification.
        if (Prefs.stopWhenClosed.value || player == null || !player.playWhenReady || player.playbackState == Player.STATE_ENDED) {
            return end()
        }
        appClosed = true
    }

    /** The music stops and the service ends, with its notification (unless the car still holds it). */
    private fun end() {
        saveResumeState()
        // (Before the pause that comes with it, which would be everyone's.)
        ListenTogether.leave()
        PlayerController.release()
        pauseAllPlayersAndStopSelf()
    }

    /** With the app closed, music that stops takes the service and its notification away a few minutes later. */
    private fun stopWhenSilent() {
        closing?.cancel()
        val player = player ?: return
        if (!appClosed || (player.playWhenReady && player.playbackState != Player.STATE_ENDED)) return
        closing = scope.launch {
            delay(SILENT_WITHOUT_APP_MS)
            if (appClosed) end()
        }
    }

    /** "Pausa quando il volume è a zero". */
    private fun volumeChanged(level: Int) {
        val player = player ?: return
        // (There it's the device's volume.)
        if (!Prefs.pauseAtZeroVolume.value || player is CastDeck) return
        when (volumePause.changed(level, player.playWhenReady, SystemClock.elapsedRealtime())) {
            VolumePause.Action.PAUSE -> if (!ListenTogether.pausesHere(true)) player.pause()
            // Another app may have raised it, for its own sound.
            VolumePause.Action.RESUME -> if (getSystemService(AudioManager::class.java)?.isMusicActive != true) {
                if (!ListenTogether.pausesHere(false)) player.play()
            }
            VolumePause.Action.NONE -> Unit
        }
    }

    /** Music playing, or loading to play, or others listening too: an automatic update of the app waits for it to stop. */
    private fun noteMusic() {
        val player = player
        SelfUpdate.playing = ListenTogether.inRoom || player != null && player.playWhenReady &&
            player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
    }

    override fun onDestroy() {
        ListenTogether.detach()
        SelfUpdate.playbackEnded()
        Widgets.show(this, null, playing = false)
        SystemSound.closed(this)
        saveResumeState()
        GoogleCast.detach()
        castAwake?.end()
        castAwake = null
        ListeningLog.close()
        ListeningLog.save()
        episodes.playing(false)
        Streams.onLoudness = null
        transitions?.release()
        Karaoke.detach()
        detachBitPerfect()
        scope.cancel()
        (player as? CastDeck)?.release()
        own?.release()
        session?.release()
        session = null
        player = null
        own = null
        PlayerController.service = null
        super.onDestroy()
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) return
            val playing = player.playWhenReady && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            Widgets.show(this@PlaybackService, player.currentMediaItem?.toTrack(), playing)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            PlaybackEvents.error.value = null
            retried = null
            // A room's song that isn't heard here isn't one of this phone's listens.
            if (ListenTogether.silent) {
                ListeningLog.close()
                episodes.began(null)
                return saveResumeState()
            }
            episodes.began(mediaItem)
            // An episode isn't music: not in the history, the statistics, the recommendations or on Last.fm.
            val song = mediaItem?.toTrack()?.takeUnless { it.isPodcastEpisode }
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) song?.let(Library::recordPlay)
            // A queue set to start inside a song ("Riprendi", a session restored) takes up its last play.
            val resuming = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && (player?.currentPosition ?: 0) > 3_000
            song?.let { ListeningLog.start(it, resuming) } ?: ListeningLog.close()
            applyVolume()
            extendIfNeeded()
            saveResumeState()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) =
            episodes.moved(oldPosition, newPosition, reason)

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                episodes.ended()
                extendIfNeeded(resume = true)
            }
            noteMusic()
            stopWhenSilent()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            noteMusic()
            volumePause.playbackChanged(playWhenReady)
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) SleepTimer.set(null)
            stopWhenSilent()
        }

        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) = volumeChanged(if (muted) 0 else volume)

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            noteMusic()
            ListeningLog.playing(isPlaying)
            episodes.playing(isPlaying)
            if (isPlaying) failures = 0 else {
                saveResumeState()
                ListeningLog.save()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val player = player ?: return
            val videoId = player.currentMediaItem?.mediaId
            val status = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            // Links expire after a few hours: look the song up again once.
            if (videoId != null && retried != videoId && (status == 403 || status == 410 || status == 404)) {
                retried = videoId
                Streams.invalidate(videoId)
                player.prepare()
                return
            }
            // In the middle of a mix the next song would cut it, and lose this one.
            if (transitions?.recover() == true) return
            val message = error.cause?.message ?: error.message ?: tr("Impossibile riprodurre il brano.")
            PlaybackEvents.error.value = message
            // (The next song, which follows at once, would take the message away.)
            if (player is CastDeck) GoogleCast.say(message)
            // Silent here until the room goes on to a song this phone can play.
            if (ListenTogether.follows) return
            failures += 1
            if (failures < MOST_FAILURES && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
    }

    /**
     * "Volume uniforme": every song at the level of "Livello del volume" (the crossfade sets its own
     * volumes). The phone's own files play as they are: their loudness isn't YouTube's to tell.
     */
    private fun gainOf(videoId: String): Float =
        if (Prefs.normalizeVolume.value && !BitPerfect.active && !com.onda.seaglass.data.LocalMusic.isLocal(videoId)) {
            Streams.gain(Streams.loudness(videoId), Prefs.volumeLevel.value)
        } else {
            1f
        }

    private fun applyVolume() {
        val player = player ?: return
        val transitions = transitions ?: return
        if (transitions.fading || player is CastDeck) return
        transitions.volumes.main = player.currentMediaItem?.mediaId?.let(::gainOf) ?: 1f
    }

    /** Similar songs after the last one, when "Radio automatica" is on and the queue is about to end. */
    private fun extendIfNeeded(resume: Boolean = false) {
        val player = player ?: return
        // (In a room only its holder's queue grows: the others get it from there.)
        if (ListenTogether.follows) return
        // After an episode the queue simply ends: no radio of songs.
        if (player.currentMediaItem?.isEpisode == true) return
        if (shuffleAgain(player, resume)) return
        if (extending || !Prefs.autoRadio.value || player.repeatMode != Player.REPEAT_MODE_OFF) return
        val remaining = if (player.shuffleModeEnabled) {
            if (player.hasNextMediaItem()) 2 else 0
        } else {
            player.mediaItemCount - 1 - player.currentMediaItemIndex
        }
        if (remaining >= 2) return
        // The radio follows the last YouTube song of the queue (the phone's own songs aren't on YouTube).
        val seed = (player.currentMediaItemIndex downTo 0).asSequence()
            .map(player::getMediaItemAt).filterNot { it.isEpisode }.map { it.mediaId }
            .firstOrNull { !com.onda.seaglass.data.LocalMusic.isLocal(it) } ?: return
        extending = true
        PlaybackEvents.radioLoading.value = true
        scope.launch {
            val radio = runCatching { InnerTube.radio(seed) }.getOrDefault(emptyList())
            // (It may have gone to another device meanwhile.)
            val player = this@PlaybackService.player ?: return@launch
            val present = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            val history = Library.history.value.take(20).map { it.videoId }.toSet()
            val fresh = Recommendations.suitable(radio).filter { it.videoId !in present && it.videoId !in history }
                .ifEmpty { HiddenArtists.keep(radio).filter { it.videoId !in present } }
                .take(25)
            if (fresh.isNotEmpty() && !ListenTogether.follows) {
                player.addMediaItems(fresh.map { it.toMediaItem() })
                if (resume && player.playbackState == Player.STATE_ENDED) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
            extending = false
            PlaybackEvents.radioLoading.value = false
        }
    }

    /** "Mischia persistente": a shuffled queue about to end goes on with all its songs in a new order. */
    private fun shuffleAgain(player: Player, resume: Boolean): Boolean {
        if (!Prefs.persistentShuffle.value || !PlayerController.state.value.shuffle || player.repeatMode == Player.REPEAT_MODE_ONE) return false
        val count = player.mediaItemCount
        if (count - 1 - player.currentMediaItemIndex >= 2) return true
        val queue = (0 until count).map { player.getMediaItemAt(it) }
        val round = QueueOrder.anotherRound(queue, queue.lastOrNull()?.mediaId) { it.mediaId }
        if (round.isEmpty()) return false
        player.addMediaItems(round)
        if (resume && player.playbackState == Player.STATE_ENDED) {
            player.seekToNextMediaItem()
            player.prepare()
            player.play()
        }
        return true
    }

    /** The queue and where it stood, for "Riprendi da dove eri". */
    private fun saveResumeState() {
        val player = player ?: return
        if (player.mediaItemCount == 0) return
        val index = player.currentMediaItemIndex
        val start = maxOf(0, index - 20)
        val tracks = (start until minOf(player.mediaItemCount, index + 80)).mapNotNull { player.getMediaItemAt(it).toTrack() }
        Prefs.resumeState = JSONObject()
            .put("tracks", JSONArray().apply { tracks.forEach { put(it.toJson()) } })
            .put("index", index - start)
            .put("position", player.currentPosition)
            .put("source", PlayerController.state.value.source)
            .put("playlistId", PlayerController.state.value.playlistId.orEmpty())
            .toString()
    }
}
