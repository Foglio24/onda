package com.onda.seaglass.playback

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.SongTransition
import com.onda.seaglass.playback.automix.AutoMixLibrary
import com.onda.seaglass.playback.automix.MixFilter
import com.onda.seaglass.playback.automix.MixInfo
import com.onda.seaglass.playback.automix.MixOptions
import com.onda.seaglass.playback.automix.MixRenderer
import com.onda.seaglass.playback.automix.Planner
import com.onda.seaglass.playback.automix.TransitionPlan
import com.onda.seaglass.playback.karaoke.KaraokeProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * A player whose audio passes through the [karaoke] (the main player's only), the equalizer, Seaglass's
 * own sound and [filter] (AutoMix's bass and high-pass filters).
 */
@OptIn(UnstableApi::class)
class FilteredRenderers(
    context: Context,
    private val filter: MixFilter,
    private val karaoke: KaraokeProcessor? = null,
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context)
            // The karaoke first (it works on the song as decoded), then the equalizer and Seaglass's own sound
            // (Impostazioni › Audio › Suono), then AutoMix's filters.
            .setAudioProcessors(listOfNotNull(karaoke, EqualizerProcessor(), SoundAudioProcessor(), filter).toTypedArray())
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
}

/** The hidden player of [Transitions]: songs through the player's own data source, rendered mixes from their files. */
@OptIn(UnstableApi::class)
private fun hiddenPlayer(context: Context, filter: MixFilter): ExoPlayer = ExoPlayer.Builder(context, FilteredRenderers(context, filter))
    .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, audioDataSourceFactory())))
    .setLoadControl(songBuffer())
    // No audio focus of its own: it would pause the main player.
    .setAudioAttributes(SystemSound.attributes(), false)
    .setWakeMode(C.WAKE_MODE_NETWORK)
    .build()

/** How far ahead the songs load: enough for the next one to be there when a mix begins, up to a minute before this one's end. */
const val SONG_BUFFER_MS = 80_000

/**
 * What the two players keep in memory: [SONG_BUFFER_MS] ahead, and the last seconds played, so that falling in step
 * never asks the network for them again. (Without them a jump back takes the network's time to sound and one ahead
 * doesn't: the hidden player, learning from one how far to jump the next time, could go to and fro without end.)
 */
@OptIn(UnstableApi::class)
fun songBuffer(): LoadControl = DefaultLoadControl.Builder()
    .setBufferDurationsMs(SONG_BUFFER_MS, SONG_BUFFER_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
    .setBackBuffer(15_000, true)
    .build()

/**
 * How far one player is from another, in milliseconds: the middle of the last measures, because a player's place is known
 * by the phone's sound output, which says it now and then, some tens of milliseconds wrong.
 */
internal class Drift {
    private val last = ArrayDeque<Long>()
    private var before = Long.MAX_VALUE

    /** Null until there are enough measures. */
    val value: Long? get() = if (last.size < 3) null else last.sorted()[last.size / 2]

    /** A new measure, taken [since] milliseconds after the last jump. The value then, if there is one. */
    fun add(measure: Long, since: Long): Long? {
        // After a jump a player's time stands still until its sound comes out: how far it is can't be told before.
        val steady = before != Long.MAX_VALUE && abs(measure - before) <= 20
        before = measure
        if (since < 200 || last.isEmpty() && !steady && since < 1_000) return null
        last += measure
        while (last.size > 5) last.removeFirst()
        return value
    }

    fun clear() {
        last.clear()
        before = Long.MAX_VALUE
    }
}

/** AutoMix's work on two songs, apart from the players that play it (so that they can be checked without the songs). */
interface MixMaker {
    /** The transition from one song to the other; null when the songs can't be read. */
    suspend fun plan(outgoing: String, incoming: String): TransitionPlan?
    /** The plan's mix in a file; null when it can't be made. */
    suspend fun render(plan: TransitionPlan, outgoing: String, incoming: String, gainOf: (String) -> Float): MixInfo?
}

private object AutoMixes : MixMaker {
    override suspend fun plan(outgoing: String, incoming: String): TransitionPlan? {
        val out = AutoMixLibrary.window(outgoing, tail = true) ?: return null
        val into = AutoMixLibrary.window(incoming, tail = false) ?: return null
        val options = PartySession.phase()?.let(MixOptions::of)
            ?: MixOptions(Prefs.autoMixTempoBend.value.maxRateChange, Prefs.autoMixLength.value.maxBars, Prefs.autoMixBass.value)
        return Planner.plan(out.window, out.duration, into.window, options).also {
            Log.i("Transitions", "Plan $outgoing → $incoming: ${it.style} ${it.description}, out ${"%.2f".format(it.outStart)}–" +
                "${"%.2f".format(it.outEnd)}, in ${"%.2f".format(it.inStart)}, rate ${"%.4f".format(it.incomingRate)}")
        }
    }

    override suspend fun render(plan: TransitionPlan, outgoing: String, incoming: String, gainOf: (String) -> Float): MixInfo? =
        AutoMixLibrary.render(plan, outgoing, incoming, gainOf)
}

/** What the screens show of the transitions: the next one planned, and the last made. */
object TransitionInfo {
    val next = MutableStateFlow<String?>(null)
    val last = MutableStateFlow<String?>(null)
    /** Where the playing song's transition will happen, for the player's bar (see [Mark]). */
    val mark = MutableStateFlow<Mark?>(null)

    /** The stretch of the song [key] (its place in the queue and ID) that the transition takes, in seconds. */
    data class Mark(val key: String, val start: Double, val end: Double)
}

/**
 * The transitions between songs: AutoMix (beats matched like a DJ, or a blend or fade chosen from
 * the two songs, see [Planner]) and the plain crossfade.
 *
 * The queue stays in the main player (the one the notification and the screens control). A hidden
 * second player plays, muted and kept in step with the main one, the same music: the playing song
 * itself, or, for AutoMix's beat-matched mixes and cuts on the beat, the mix rendered ahead of time into a file (which
 * starts with the song alone, see [MixRenderer]). Shortly before the transition it takes over,
 * audibly, while the main player moves to the next song:
 * - for a crossfade or a blend, the two players cross: the next song comes in as the hidden player's
 *   song fades (and, for AutoMix, is filtered);
 * - for a beat-matched mix (or a cut on the beat), the file plays the mix with its beats matched (or
 *   its downbeat placed) sample for sample, while
 *   the main player plays the next song muted, at the mix's tempo, falling in step with the file;
 *   once the file has only the next song left, the main player takes it back. Afterwards the next
 *   song glides back to its own tempo.
 *
 * With AutoMix, songs of the same album follow each other as on the album, with no transition.
 */
@OptIn(UnstableApi::class)
class Transitions(
    private val context: Context,
    private val main: ExoPlayer,
    private val mainFilter: MixFilter,
    private val scope: CoroutineScope,
    /** The volume a song plays at ("Volume uniforme"), by video ID. */
    private val gainOf: (String) -> Float,
    /** Whether a transition may begin: not in bit-perfect output, which can't change the samples, nor as the sleep timer ends. */
    private val allowed: () -> Boolean,
    /** The hidden player, whose sound passes through the filter given. */
    private val hiddenPlayer: (MixFilter) -> ExoPlayer = { hiddenPlayer(context, it) },
    /** AutoMix's work on the two songs. */
    private val mixes: MixMaker = AutoMixes,
) {
    private enum class Phase { IDLE, PREPARED, SYNCING, FADING, MIXING, GLIDING }

    private val faderFilter = MixFilter()
    private var fader: ExoPlayer? = null
    /** Both players' volumes: every change goes through here, so the sleep timer's fade covers mixes too. */
    val volumes = MixVolumes({ main.volume = it }, { fader?.volume = it })
    private var loop: Job? = null
    private var phase = Phase.IDLE
    /** "index:videoId" of the song being taken out. */
    private var preparedFor: String? = null
    private var gaveUp: String? = null
    private var plan: TransitionPlan? = null
    private var planFor: String? = null
    private var analysing: Job? = null
    private var planExpiresAt = 0L
    /** A failed attempt can be tried once more while there is time for it. */
    private var retryPlanAt: Long? = null
    /** The beat-matched (or cut) plan's mix, once rendered. */
    private var mix: MixInfo? = null
    /** The transition the hidden player was readied for, kept from then on, and its mix. */
    private var locked: TransitionPlan? = null
    private var lockedMix: MixInfo? = null
    /** What was chosen in the settings when it was, and the song it leads to. */
    private var lockedChoice: PlainCrossfade.Choice? = null
    private var lockedNext = ""
    /** A mix that couldn't be played in time: this song's end crossfades instead, if it still can. */
    private var missed: TransitionPlan? = null
    /** The outgoing song's time at the hidden player's 0 (the mix's start, or 0 for the song itself). */
    private var faderOffset = 0.0
    private var active: TransitionPlan? = null
    private var incomingId = ""
    private var outgoingId = ""
    /** A room has already switched to the incoming song in a plain fade. Do not send it back on a later stall. */
    private var roomFadeAdvanced = false
    private var glideFrom = 1f
    private var glideStarted = 0L
    private var switching = false
    /** The second half of a handover between the players, made on the next step (40 ms later). */
    private var crossing: (() -> Unit)? = null
    private var seeks = 0
    private var lastSeek = 0L
    /** How long the main player takes to sound after a seek, learnt from its seeks. */
    private var seekLatency = 0.15
    private var inStep = 0
    /** During a mix: the main player has moved to the next song, and waits for it where the file ends. */
    private var moved = false
    private var parked = false
    /** How far the hidden player is from the main one, and during a mix the main one from the file (milliseconds). */
    private val hiddenDrift = Drift()
    private val mainDrift = Drift()
    /** How far ahead the hidden player jumps so as to land in step, learnt from its jumps; and when it last did. */
    private var hiddenLead = 120L
    private var hiddenSeek = 0L
    private var hiddenSeeks = 0
    /** How many times the main player has asked again for its song in this transition (see [recover]). */
    private var recoveries = 0

    /** True while the transition sets the main player's volume (so nothing else should). */
    val fading: Boolean
        get() = switching || crossing != null || phase == Phase.FADING || phase == Phase.MIXING

    /**
     * The main player couldn't load its song any further while a transition plays: it isn't heard alone yet, so it asks
     * again from where it is instead of leaving its place to the next song (which would cut what is heard). False when
     * there's no transition, or it has asked often enough.
     */
    fun recover(): Boolean {
        if (!fading || recoveries >= 6) return false
        recoveries++
        Log.i(TAG, "The main player asks again ($recoveries): ${main.playerError?.errorCodeName}")
        main.prepare()
        return true
    }

    fun start() {
        main.addListener(listener)
        loop = scope.launch {
            while (isActive) {
                runCatching { tick() }.onFailure { Log.w(TAG, "Transition step failed", it) }
                delay(if (phase == Phase.IDLE || phase == Phase.PREPARED) 120 else 40)
            }
        }
    }

    fun release() {
        loop?.cancel()
        clearUpcoming()
        main.removeListener(listener)
        fader?.release()
        fader = null
    }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) stop()
        }

        /** A call, or a navigator's voice: the main player falls silent without a pause, and the hidden one has to as well. */
        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) stop()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            // A seek or a skip by the user (not the transition's own moves) ends it.
            if (!switching && reason == Player.DISCONTINUITY_REASON_SEEK) stop()
        }

        override fun onRepeatModeChanged(repeatMode: Int) = stop()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // (During a mix the main player, silent, may reach its song's end by itself: the next song is where it was going.)
            if (phase == Phase.MIXING && !switching && !moved && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mediaItem?.mediaId == lockedNext) {
                moved = true
                incomingId = lockedNext
            } else if (!switching && phase != Phase.GLIDING) stop()
            clearUpcoming()
        }
    }

    private fun mode(): SongTransition {
        if (!allowed()) return SongTransition.OFF
        return SongTransition.playing(Prefs.transition.value, com.onda.seaglass.account.Account.unlocks(), Prefs.partyOn.value)
    }

    private fun createFader(): ExoPlayer = fader ?: hiddenPlayer(faderFilter).also {
        fader = it
        SystemSound.opened(context, it.audioSessionId)
    }

    private fun tick() {
        crossing?.let {
            crossing = null
            it()
            return
        }
        when (phase) {
            Phase.FADING -> return fade()
            Phase.MIXING -> return followMix()
            Phase.GLIDING -> return glide()
            else -> Unit
        }
        val current = main.currentMediaItem
        val key = current?.let { "${main.currentMediaItemIndex}:${it.mediaId}" }
        if (preparedFor != null && preparedFor != key) stop()
        val mode = mode()
        val choice = PlainCrossfade.Choice(mode, Prefs.crossfadeSeconds.value.toDouble())
        // Another transition (or other seconds) chosen after the hidden player was readied: readied again for it.
        if (!PlainCrossfade.keeps(lockedChoice, choice)) stop()
        // Check the queue and settings even while paused: the old pair may have gone away.
        if (mode == SongTransition.OFF || current == null || key == null || key == gaveUp) return clearUpcoming()
        if (main.repeatMode == Player.REPEAT_MODE_ONE || !main.hasNextMediaItem()) return clearUpcoming()
        val duration = main.duration
        if (duration == C.TIME_UNSET || duration < 45_000) return clearUpcoming()
        val nextIndex = main.nextMediaItemIndex
        val next = main.getMediaItemAt(nextIndex)
        if (PlainCrossfade.keepsAlbum(mode, sameAlbum(current, next)) && PartySession.leavesAlbums()) {
            clearUpcoming(tr("come nell'album"))
            return
        }
        val target = if (mode == SongTransition.AUTOMIX) planTarget(key, next.mediaId) else null
        if (planFor != null && planFor != target) clearUpcoming()
        if (analysing?.isActive == true && SystemClock.elapsedRealtime() >= planExpiresAt) cancelPreparation()
        if (!main.isPlaying) {
            if (TransitionInfo.next.value == tr("Preparazione del mix…")) TransitionInfo.next.value = null
            return
        }
        val position = main.currentPosition / 1000.0
        val seconds = duration / 1000.0
        val simple = PlainCrossfade.plan(seconds, position, choice.seconds)

        // The plan: AutoMix's from the two songs' analyses (asked for well ahead), else a crossfade.
        if (target != null) {
            val needBy = minOf(simple.outStart, plan?.outStart ?: simple.outStart)
            if (position + PlainCrossfade.READY >= needBy) {
                cancelPreparation()
            } else if (planFor == null) {
                requestPlan(target, current.mediaId, next.mediaId)
            } else {
                retryPlanAt?.let { retryAt ->
                    if (position + PlainCrossfade.LEAD >= needBy) retryPlanAt = null
                    else if (SystemClock.elapsedRealtime() >= retryAt) requestPlan(target, current.mediaId, next.mediaId, retry = true)
                }
            }
        }
        val ready = choose(mode, simple, position)
        // Readied for another song than the one that comes now (the queue changed), or for a crossfade while the mix
        // was being made, and it's ready after all: readied again. Restarting a fade needs time to load and fall in step.
        val replaceFade = lockedMix == null && ready !== simple && ready != locked &&
            (ready.rendered || position <= ready.outStart - SYNC)
        if (locked != null && (lockedNext != next.mediaId || replaceFade)) stop()
        // Once the hidden player is readied for a transition, that's the one made.
        val chosen = locked ?: ready
        val rendered = if (locked != null) lockedMix else mix?.takeIf { it.plan == chosen }
        val handover = handoverTime(chosen, rendered)
        val preparingMix = mode == SongTransition.AUTOMIX && chosen != plan &&
            (analysing?.isActive == true || retryPlanAt != null) && position < handover - SYNC
        TransitionInfo.next.value = when {
            preparingMix -> tr("Preparazione del mix…")
            mode == SongTransition.AUTOMIX -> "${tr("AutoMix")} · ${chosen.description}"
            else -> chosen.description
        }
        // (An equal mark changes nothing, so the bar isn't redrawn at every tick.)
        TransitionInfo.mark.value = TransitionInfo.Mark(key, chosen.outStart, chosen.outEnd)
        if (handover < position + 0.2 && phase == Phase.IDLE) {
            // Too late for this one (a seek near the end): the song ends as it is.
            if (position > handover + 1) gaveUp = key
            return
        }
        when {
            position < handover - PlainCrossfade.LEAD -> return
            preparedFor != key -> prepare(current, next, key, chosen, rendered, handover, choice)
            position >= handover -> takeOver(chosen, rendered, handover, position, nextIndex, current.mediaId, key)
            position >= syncFrom(handover, rendered) -> keepInStep()
        }
    }

    private fun cancelPreparation() {
        analysing?.cancel()
        analysing = null
        retryPlanAt = null
    }

    private fun clearUpcoming(description: String? = null) {
        cancelPreparation()
        plan = null
        planFor = null
        mix = null
        missed = null
        TransitionInfo.next.value = description
        TransitionInfo.mark.value = null
    }

    /** AutoMix's plan when it can be made in time (a rendered one once its mix is), else [simple]. */
    private fun choose(mode: SongTransition, simple: TransitionPlan, position: Double): TransitionPlan {
        val automix = plan?.takeIf { mode == SongTransition.AUTOMIX && it !== missed } ?: return simple
        if (automix.rendered && mix?.plan != automix) return simple
        // Too close to get the hidden player ready for it (the plan came late): the plain blend.
        return if (position > handoverTime(automix, mix) - PlainCrossfade.READY) simple else automix
    }

    /** When the hidden player takes over: for a beat-matched mix, at a quiet moment just before it. */
    private fun handoverTime(plan: TransitionPlan, rendered: MixInfo?): Double =
        if (rendered != null) maxOf(rendered.takeover, rendered.start + 3.0) else plan.outStart

    /** When the hidden player starts playing, muted, to fall in step: from the mix's start, or [SYNC] ahead. */
    private fun syncFrom(handover: Double, rendered: MixInfo?): Double =
        if (rendered != null) minOf(rendered.start + 0.3, handover - 2.0) else handover - SYNC

    private fun prepare(
        current: MediaItem, next: MediaItem, key: String, chosen: TransitionPlan, rendered: MixInfo?, handover: Double, choice: PlainCrossfade.Choice,
    ) {
        val player = createFader()
        faderFilter.bassCut = 0f
        faderFilter.highPass = 0f
        volumes.hidden = 0f
        player.setPlaybackSpeed(1f)
        if (rendered != null) {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(rendered.file)))
            faderOffset = rendered.start
        } else {
            player.setMediaItem(current, ((handover - SYNC) * 1000).toLong().coerceAtLeast(0))
            faderOffset = 0.0
        }
        player.prepare()
        preparedFor = key
        locked = chosen
        lockedMix = rendered
        lockedChoice = choice
        lockedNext = next.mediaId
        hiddenDrift.clear()
        hiddenSeek = 0
        hiddenSeeks = 0
        recoveries = 0
        phase = Phase.PREPARED
    }

    /** What a plan is for: the two songs, and Modalità serata as it was set then (another moment is another plan). */
    private fun planTarget(key: String, incoming: String) = "$key>$incoming#${PartySession.settingsVersion}"

    /** Asks for both songs' analyses (in the background), plans the transition and renders a beat-matched one or a cut. */
    private fun requestPlan(target: String, outgoing: String, incoming: String, retry: Boolean = false) {
        if (!retry) {
            planFor = target
            plan = null
            mix = null
        }
        cancelPreparation()
        planExpiresAt = SystemClock.elapsedRealtime() + PLAN_LIMIT_MS
        analysing = scope.launch {
            val made = plan ?: mixes.plan(outgoing, incoming)
            if (!isActive || planFor != target) return@launch
            if (made == null) {
                if (!retry) retryPlanAt = SystemClock.elapsedRealtime() + PLAN_RETRY_DELAY_MS
                return@launch
            }
            plan = made
            if (made.rendered) {
                val rendered = mixes.render(made, outgoing, incoming, gainOf)
                if (!isActive || planFor != target) return@launch
                mix = rendered
                if (rendered == null && !retry) retryPlanAt = SystemClock.elapsedRealtime() + PLAN_RETRY_DELAY_MS
            }
        }
    }

    /** The hidden player plays muted where the main one is: far off it jumps there, close it changes speed a little. */
    private fun keepInStep() {
        val player = fader ?: return
        val offset = (faderOffset * 1000).toLong()
        if (!player.isPlaying) {
            hiddenDrift.clear()
            if (player.playbackState != Player.STATE_READY || player.playWhenReady) return
            player.seekTo((main.currentPosition - offset + hiddenLead).coerceAtLeast(0))
            hiddenSeek = SystemClock.elapsedRealtime()
            player.play()
            phase = Phase.SYNCING
            return
        }
        val drift = hiddenDrift.add(player.currentPosition + offset - main.currentPosition, SystemClock.elapsedRealtime() - hiddenSeek) ?: return
        if (abs(drift) > 150 && hiddenSeeks < 5) {
            hiddenSeeks++
            hiddenDrift.clear()
            hiddenLead = (hiddenLead - drift).coerceIn(-300, 2_000)
            player.setPlaybackSpeed(1f)
            player.seekTo((main.currentPosition - offset + hiddenLead).coerceAtLeast(0))
            hiddenSeek = SystemClock.elapsedRealtime()
            return
        }
        val speed = if (abs(drift) <= 12) 1f else (1f - drift / 1000f).coerceIn(0.85f, 1.15f)
        if (abs(player.playbackParameters.speed - speed) > 0.001f) player.setPlaybackSpeed(speed)
    }

    /**
     * It's time: the hidden player takes over once everything the transition plays is there. Until then the song goes
     * on: a crossfade begins a little later, and shorter; a mix can't wait, and leaves its place to a crossfade at the
     * song's end. With nothing of it possible, the song ends as it is and the next one follows it.
     */
    private fun takeOver(
        chosen: TransitionPlan, rendered: MixInfo?, handover: Double, position: Double, nextIndex: Int, outgoing: String, key: String,
    ) {
        keepInStep()
        val missing = missing(chosen, rendered, late = position - handover)
        if (missing == null) {
            val begun = if (rendered == null && position > handover + 0.1 && chosen.overlap > 0) chosen.copy(outStart = minOf(position, chosen.outEnd)) else chosen
            return handOver(begun, rendered, nextIndex, outgoing)
        }
        val until = if (rendered != null) rendered.start + rendered.incomingAt - 0.15 else maxOf(handover + 0.5, chosen.outEnd - SHORTEST)
        if (position < until) return
        Log.i(TAG, "No ${chosen.style}: $missing")
        TransitionInfo.last.value = tr("Transizione saltata (%@)", missing)
        stop()
        if (rendered != null) missed = chosen else gaveUp = key
    }

    /** What isn't ready for the transition, in words for a report; null when nothing. */
    private fun missing(chosen: TransitionPlan, rendered: MixInfo?, late: Double): String? {
        val player = fader ?: return "no player"
        player.playerError?.let { error ->
            val status = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            return "this song's end: " + (status?.let { "HTTP $it" } ?: error.errorCodeName)
        }
        // The next song, from where it comes in.
        val left = (main.duration - main.currentPosition) / 1000.0
        val there = main.totalBufferedDuration / 1000.0 - left
        if (there < chosen.inStart + NEXT && main.totalBufferedDuration < SONG_BUFFER_MS - 5_000) return "next song: ${"%.1f".format(maxOf(0.0, there))} s loaded"
        // This one to its end: it can't stop halfway, once it's the hidden player's.
        val end = minOf(player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE, (chosen.outEnd * 1000).toLong())
        if (rendered == null && player.bufferedPosition < end - 400) return "this song's end: loaded to ${player.bufferedPosition / 1000} s of ${end / 1000}"
        if (!player.isPlaying) return "player not ready (${player.playbackState})"
        // As close as can be; with a phone that tells its place badly, as close as it can be told, rather than not at all.
        val close = (25 + late * 70).coerceIn(25.0, 100.0)
        val drift = hiddenDrift.value ?: return "not in step"
        if (abs(drift) > close) return "not in step: $drift ms"
        return null
    }

    /**
     * The hidden player takes over, audibly: half and half for a moment (the two play the same music,
     * a few milliseconds apart at most), then all its own; the main player moves to the next song: at once for a
     * crossfade, when the file has it for a mix (see [followMix]).
     */
    private fun handOver(plan: TransitionPlan, rendered: MixInfo?, nextIndex: Int, outgoing: String) {
        val player = fader ?: return stop()
        Log.i(TAG, "Taking over within ${player.currentPosition + (faderOffset * 1000).toLong() - main.currentPosition} ms")
        active = plan
        outgoingId = outgoing
        roomFadeAdvanced = false
        val gain = gainOf(outgoing)
        // The mix has the songs' volumes in it; the song itself plays at its volume.
        val full = if (rendered != null) 1f else gain
        player.setPlaybackSpeed(1f)
        volumes.hidden = full * 0.5f
        volumes.main = gain * 0.5f
        val automix = mode() == SongTransition.AUTOMIX
        val fallback = automix && this.plan?.rendered == true && rendered == null
        // No plan at all: a crossfade too, but not one AutoMix chose for these songs.
        val unplanned = automix && this.plan == null
        if (unplanned) Log.w(TAG, "No plan for $outgoing: ${if (analysing?.isActive == true) "the analysis is still going" else "the analysis failed"}")
        TransitionInfo.last.value = when {
            unplanned -> "${tr("AutoMix")} · ${tr("Analisi non riuscita: dissolvenza semplice")}"
            fallback -> "${tr("AutoMix")} · ${tr("Mix non riuscito: dissolvenza semplice")}"
            automix -> "${tr("AutoMix")} · ${plan.description}"
            else -> plan.description
        }
        phase = if (rendered != null) Phase.MIXING else Phase.FADING
        crossing = {
            volumes.hidden = full
            volumes.main = 0f
            seeks = 0
            inStep = 0
            moved = false
            parked = false
            if (rendered == null) moveOn(nextIndex, if (plan.inStart > 0.5) plan.inStart else null)
        }
    }

    /** The main player goes to the next song, at [time] of it (null: where it starts). */
    private fun moveOn(nextIndex: Int, time: Double?) {
        switching = true
        if (time != null) main.seekTo(nextIndex, (time * 1000).toLong()) else main.seekToDefaultPosition(nextIndex)
        switching = false
        incomingId = main.currentMediaItem?.mediaId.orEmpty()
        lastSeek = SystemClock.elapsedRealtime()
        moved = true
    }

    /**
     * While the file plays the mix: the main player, muted, moves to the next song as the file reaches it (sooner it
     * would have to come back), and plays it where the file has it: far off it jumps there, allowing for the time a
     * jump takes to sound; close, it changes speed a little. Once the file has only the next song left and the two are
     * in step, it takes it back.
     */
    private fun followMix() {
        val player = fader ?: return stop()
        val mix = lockedMix ?: return stop()
        val mixTime = player.currentPosition / 1000.0
        val rate = mix.plan.incomingRate
        val ended = player.playbackState == Player.STATE_ENDED || !player.isPlaying
        if (!moved) {
            // (The queue changed under the mix, or its file can't be played: the song goes on, where it is.)
            val next = main.nextMediaItemIndex
            if (ended || next == C.INDEX_UNSET || main.getMediaItemAt(next).mediaId != lockedNext) return stop()
            val time = mix.incomingTime(mixTime + seekLatency)
            if (time < 0) return
            mainDrift.clear()
            moveOn(next, time)
            main.setPlaybackSpeed(rate.toFloat())
            return
        }
        val target = mix.incomingTime(mixTime)
        var drift: Double? = null
        val far = if (main.isPlaying) mainDrift.add(main.currentPosition - (target * 1000).toLong(), SystemClock.elapsedRealtime() - lastSeek) else null
        if (far != null) {
            val off = far / 1000.0
            drift = off
            // (Closer than that its speed does it, unheard: every jump has the song after this one asked for again.)
            if (abs(off) > 0.15 && seeks < 8 && mixTime < mix.length - 1.5) {
                // (Negative when the player reports a seek's position before it sounds.)
                seekLatency = (seekLatency - off / rate).coerceIn(-0.5, 1.5)
                switching = true
                main.seekTo((mix.incomingTime(mixTime + seekLatency).coerceAtLeast(0.0) * 1000).toLong())
                switching = false
                mainDrift.clear()
                main.setPlaybackSpeed(rate.toFloat())
                seeks++
                parked = false
                lastSeek = SystemClock.elapsedRealtime()
            } else {
                val correction = (off * 1.5).coerceIn(-0.1, 0.1)
                val speed = (rate * (1 - correction)).toFloat()
                if (abs(main.playbackParameters.speed - speed) > 0.002f) main.setPlaybackSpeed(speed)
            }
            inStep = if (mixTime >= mix.mixEnd && abs(off) <= 0.02) inStep + 1 else 0
        }
        // The next song stopped coming: it waits where the file leaves it, not where it had got to.
        if (!main.isPlaying && !parked && (ended || mixTime >= mix.length - 1.5)) {
            switching = true
            main.seekTo((mix.incomingTime(mix.length) * 1000).toLong())
            switching = false
            parked = true
        }
        if (ended) return finishMix()
        // In step: back at the next quiet moment (the crossing lands on it on the next step).
        val quiet = mix.quietMoments.firstOrNull { it >= mixTime }
        val atQuiet = quiet == null || quiet - mixTime <= 0.045
        if (inStep >= 3 && atQuiet || mixTime >= mix.length - 1.0 && main.isPlaying && !parked) handBack(mix, drift)
    }

    /** The main player takes the next song back from the file: half and half for a moment, then all its own. */
    private fun handBack(mix: MixInfo, drift: Double?) {
        val player = fader
        Log.i(TAG, "Handing back " + (drift?.let { "within ${"%.0f".format(it * 1000)} ms" } ?: "out of step") +
            " after $seeks jumps (seek latency ${"%.0f".format(seekLatency * 1000)} ms)")
        val gain = gainOf(incomingId)
        main.setPlaybackSpeed(mix.plan.incomingRate.toFloat())
        volumes.hidden = 0.5f
        volumes.main = gain * 0.5f
        crossing = { finishMix() }
    }

    /** The mix itself: volumes, the bass passing over and the outgoing song's filter, by its progress. */
    private fun fade() {
        val plan = active ?: return stop()
        val player = fader ?: return stop()
        // The crossfade's clock is the outgoing song; if it stops early, the mix ends.
        val outTime = player.currentPosition / 1000.0
        val levels = plan.levels(plan.progress(outTime))
        volumes.hidden = gainOf(outgoingId) * levels.outgoing
        volumes.main = gainOf(incomingId) * levels.incoming
        faderFilter.bassCut = levels.outgoingBassCut
        faderFilter.highPass = levels.outgoingHighPass
        mainFilter.bassCut = levels.incomingBassCut
        if (outTime >= plan.outEnd || player.playbackState == Player.STATE_ENDED || !player.isPlaying && outTime > plan.outStart) {
            finishMix()
        }
    }

    private fun finishMix() {
        restHidden()
        faderFilter.bassCut = 0f
        faderFilter.highPass = 0f
        mainFilter.bassCut = 0f
        mainFilter.highPass = 0f
        volumes.main = gainOf(incomingId)
        preparedFor = null
        active = null
        locked = null
        lockedMix = null
        lockedChoice = null
        lockedNext = ""
        if (abs(main.playbackParameters.speed - 1f) > 0.001f) {
            // The next song glides back to its own tempo over about eight bars.
            glideFrom = main.playbackParameters.speed
            glideStarted = SystemClock.elapsedRealtime()
            phase = Phase.GLIDING
        } else {
            phase = Phase.IDLE
        }
    }

    /**
     * The hidden player as it was made. Paused too: left to play, it would start by itself as soon as the next song is
     * loaded into it, seconds before its time (until 0.18.2 only the first transition was right).
     */
    private fun restHidden() {
        val player = fader ?: return
        player.pause()
        player.stop()
        player.clearMediaItems()
        player.setPlaybackSpeed(1f)
    }

    private fun glide() {
        val t = ((SystemClock.elapsedRealtime() - glideStarted) / 12_000f).coerceIn(0f, 1f)
        val speed = glideFrom + (1f - glideFrom) * t
        // Small steps, not every frame: each change of speed passes through the audio pipeline.
        if (t >= 1f || abs(main.playbackParameters.speed - speed) > 0.0015f) main.setPlaybackSpeed(if (t >= 1f) 1f else speed)
        if (t >= 1f) phase = Phase.IDLE
    }

    /** Ends any transition: the hidden player stops, the main one plays at its volume and speed. */
    fun stop() {
        val wasMixing = phase == Phase.FADING || phase == Phase.MIXING || phase == Phase.GLIDING || crossing != null
        crossing = null
        preparedFor = null
        active = null
        locked = null
        lockedMix = null
        lockedChoice = null
        lockedNext = ""
        restHidden()
        faderFilter.bassCut = 0f
        faderFilter.highPass = 0f
        mainFilter.bassCut = 0f
        mainFilter.highPass = 0f
        if (wasMixing) {
            main.setPlaybackSpeed(1f)
            volumes.main = main.currentMediaItem?.mediaId?.let(gainOf) ?: 1f
        }
        phase = Phase.IDLE
    }

    /** A room has one current song. Give it the position that is heard, even while the main player loads. */
    internal fun roomPosition(): Pair<Int, Double>? {
        if (crossing != null || phase != Phase.MIXING && phase != Phase.FADING) return null
        val player = fader?.takeIf { it.isPlaying } ?: return null
        val hiddenTime = player.currentPosition / 1000.0
        val incoming: Boolean
        val position: Double
        if (phase == Phase.MIXING) {
            val mix = lockedMix ?: return null
            incoming = hiddenTime >= mix.incomingAt
            position = if (incoming) mix.incomingTime(hiddenTime) else mix.start + hiddenTime
        } else {
            // The outgoing song is still heard while the muted player loads the next one.
            if (moved && main.isPlaying && volumes.main > 0) roomFadeAdvanced = true
            if (roomFadeAdvanced) return null
            incoming = false
            position = hiddenTime
        }
        val index = if (incoming) {
            if (moved) main.currentMediaItemIndex else main.nextMediaItemIndex
        } else {
            if (moved) main.previousMediaItemIndex else main.currentMediaItemIndex
        }
        val videoId = if (incoming) lockedNext else outgoingId
        if (index !in 0 until main.mediaItemCount || main.getMediaItemAt(index).mediaId != videoId) return null
        return index to position
    }

    /** Room authority changed. A plan prepared for the previous authority cannot take over later. */
    internal fun resetForRoom() {
        stop()
        clearUpcoming()
        gaveUp = null
    }

    private fun sameAlbum(a: MediaItem, b: MediaItem): Boolean {
        val first = a.toTrack()?.albumId ?: return false
        return first == b.toTrack()?.albumId
    }

    private companion object {
        const val TAG = "Transitions"
        /** Give the source a moment to recover before asking it for the same mix. */
        const val PLAN_RETRY_DELAY_MS = 3_000L
        /** Backstop for a stalled source, even when the playback clock isn't moving. */
        const val PLAN_LIMIT_MS = 150_000L
        /** Seconds the hidden player plays a song silently, to fall in step, before it takes it over. */
        const val SYNC = 5.0
        /** The shortest crossfade, when it has to wait for what it plays. */
        const val SHORTEST = 1.5
        /** Seconds of the next song that must be there before this one leaves it the place. */
        const val NEXT = 5.0
    }
}
