package com.onda.seaglass

import android.app.Application
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import android.media.AudioManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.MediaClock
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.onda.seaglass.account.Account
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.SongTransition
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.MixMaker
import com.onda.seaglass.playback.RoomDeck
import com.onda.seaglass.playback.TransitionInfo
import com.onda.seaglass.playback.Transitions
import com.onda.seaglass.playback.automix.MixFilter
import com.onda.seaglass.playback.automix.MixInfo
import com.onda.seaglass.playback.automix.MixRenderer
import com.onda.seaglass.playback.automix.TransitionPlan
import com.onda.seaglass.playback.songBuffer
import com.onda.seaglass.playback.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What is heard while one song passes into the next, on the app's own players: two ExoPlayers on Robolectric's clock,
 * songs whose samples say which song they are and where in it, a network that can be slow or stop, and loudspeakers
 * that write down, every hundredth of a second, what comes out of them and how loud.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(UnstableApi::class)
class TransitionsCheck {
    private companion object {
        const val RATE = 8_000
        /** Frames of a hundredth of a second: what a loudspeaker takes at a time. */
        const val CELL = RATE / 100
        const val SONG_SECONDS = 60
        /** The first mix made; the next ones follow. */
        const val MIX = 9
        /** A song's bytes per second, as they are here (a real one's are a tenth of these: so is this network's time). */
        const val BYTES = RATE * 4
        /** What an audio output holds ahead of what is heard. */
        const val HELD_MS = 250.0
        /** From a player's start (or jump) to its first sound. */
        const val WAKING_MS = 40L
        /** Quieter than this isn't heard next to the other song. */
        const val HEARD = 0.05f

        /** A WAV file whose samples say [song] and their own place in it. */
        fun wav(song: Int, seconds: Double): ByteArray {
            val frames = (seconds * RATE).roundToInt()
            val bytes = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
            bytes.put("RIFF".toByteArray()).putInt(36 + frames * 4).put("WAVE".toByteArray())
            bytes.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(RATE).putInt(RATE * 4).putShort(4).putShort(16)
            bytes.put("data".toByteArray()).putInt(frames * 4)
            for (frame in 0 until frames) bytes.putInt(song * (1 shl 24) + frame)
            return bytes.array()
        }

        val songs = (1..4).associateWith { wav(it, SONG_SECONDS.toDouble()) }
    }

    private val app = RuntimeEnvironment.getApplication() as Application
    private fun now() = SystemClock.elapsedRealtime()

    // MARK: The network

    /** How a song comes from the network, the [opening]th time (from 1) the main player, or the hidden one, asks for it. */
    private data class Line(
        /** Before the first byte. */
        val latency: Long = 80,
        /** Seconds of music a second. */
        val speed: Double = 20.0,
        /** Seconds of music after which nothing more comes. */
        val stopsAfter: Double = Double.MAX_VALUE,
        /** The same, with an error instead of waiting. */
        val breaksAfter: Double = Double.MAX_VALUE,
        val refused: Boolean = false,
    )

    private var network: (song: Int, hidden: Boolean, opening: Int) -> Line = { _, _, _ -> Line() }
    private val openings = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private inner class Net(private val hidden: Boolean) : BaseDataSource(true) {
        private var bytes = ByteArray(0)
        private var position = 0
        private var line = Line()
        private var began = 0L
        private var given = 0L
        private var uri: Uri? = null
        private var started = false

        override fun open(dataSpec: DataSpec): Long {
            uri = dataSpec.uri
            val song = dataSpec.uri.host!!.takeLast(1).toInt()
            line = network(song, hidden, openings.merge(if (hidden) "$song hidden" else "$song", 1, Int::plus)!!)
            transferInitializing(dataSpec)
            await(now() + line.latency)
            if (line.refused) throw IOException("refused")
            bytes = songs.getValue(song)
            position = dataSpec.position.toInt()
            began = now()
            given = 0
            transferStarted(dataSpec)
            started = true
            return (bytes.size - position).toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, bytes.size - position, 4096)
            if (given + count > line.stopsAfter * BYTES) await(Long.MAX_VALUE)
            if (given + count > line.breaksAfter * BYTES) throw IOException("broken off")
            await(began + ((given + count) * 1000 / (line.speed * BYTES)).toLong())
            System.arraycopy(bytes, position, buffer, offset, count)
            position += count
            given += count
            bytesTransferred(count)
            return count
        }

        override fun getUri() = uri
        override fun close() { uri = null; if (started) { started = false; transferEnded() } }

        /** The loading threads live on the players' clock. (Interrupted when the player no longer wants the song.) */
        private fun await(time: Long) {
            while (now() < time) try { Thread.sleep(0, 200_000) } catch (stop: InterruptedException) { throw java.io.InterruptedIOException() }
        }
    }

    // MARK: A loudspeaker

    /** What comes out at one moment: [frame] of [song]. */
    private data class Sound(val song: Int, val frame: Int, val volume: Float)

    private class Cell(val code: Int, val timeUs: Long, val speed: Float)

    /** An audio output: it holds a quarter of a second ahead of what is heard, and tells the player's time by it. */
    private inner class Speaker(
        private val waking: () -> Long, private val mayOutput: () -> Boolean,
    ) : BaseRenderer(C.TRACK_TYPE_AUDIO), MediaClock {
        private val buffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
        private val held = ArrayDeque<Cell>()
        private var pending: DecoderInputBuffer? = null
        private var done = 0.0
        private var clock = 0L
        private var silentUntil = 0L
        private var playing = false
        private var ended = false
        private var positionUs = 0L
        private var from = 0L
        private var speed = PlaybackParameters.DEFAULT
        private var volume = 1f
        private var moved = false
        private val chance = kotlin.random.Random(speakers.size)
        private var said = 0L
        private var says = 0L
        @Volatile private var heard: Sound? = null

        /** What was heard since it was last asked; null when nothing. */
        fun heard(): Sound? = heard.also { heard = null }

        override fun getName() = "Speaker"
        override fun supportsFormat(format: Format) = RendererCapabilities.create(C.FORMAT_HANDLED)
        override fun getMediaClock() = this
        override fun isReady() = mayOutput() && held.isNotEmpty()
        override fun isEnded() = ended && held.isEmpty()
        override fun setPlaybackParameters(parameters: PlaybackParameters) { speed = parameters }
        override fun getPlaybackParameters() = speed
        override fun handleMessage(type: Int, message: Any?) { if (type == Renderer.MSG_SET_VOLUME) volume = message as Float }
        /** (A poor one says it in steps, the same for a while and then far on, each player's at moments of its own.) */
        override fun getPositionUs(): Long {
            advance()
            if (!poorClock) return positionUs
            if (now() >= says) {
                said = positionUs
                says = now() + chance.nextLong(20, 220)
            }
            return said
        }

        override fun onStarted() { playing = true; clock = now(); silentUntil = now() + waking() }
        override fun onStopped() { advance(); playing = false }
        override fun onDisabled() = held.clear()

        override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
            held.clear()
            pending = null
            done = 0.0
            ended = false
            this.positionUs = positionUs
            said = positionUs
            from = positionUs
            clock = now()
            silentUntil = now() + waking()
        }

        private fun advance() {
            val now = now()
            var left = if (playing && mayOutput()) (now - maxOf(clock, silentUntil)).toDouble() else 0.0
            clock = now
            while (left > 0) {
                val cell = held.firstOrNull() ?: return
                val length = 10.0 / cell.speed
                val take = minOf(left, length - done)
                done += take
                left -= take
                heard = Sound(cell.code ushr 24, (cell.code and 0xFFFFFF) + (done / length * CELL).toInt(), volume)
                positionUs = cell.timeUs + (done / length * 10_000).toLong()
                if (done >= length - 1e-9) {
                    held.removeFirst()
                    done = 0.0
                }
            }
        }

        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            advance()
            while (!ended && held.sumOf { 10.0 / it.speed } < HELD_MS) {
                val data = pending ?: run {
                    buffer.clear()
                    when (readSource(formatHolder, buffer, 0)) {
                        C.RESULT_FORMAT_READ -> return@run null
                        C.RESULT_NOTHING_READ -> return
                    }
                    if (buffer.isEndOfStream) {
                        ended = isCurrentStreamFinal
                        return
                    }
                    buffer.flip()
                    buffer.also { pending = it }
                } ?: continue
                val samples = data.data!!.order(ByteOrder.LITTLE_ENDIAN)
                val timeUs = data.timeUs + samples.position() / 4 * 1_000_000L / RATE
                if (samples.remaining() < 4) { pending = null; continue }
                val code = samples.getInt(samples.position())
                samples.position(minOf(samples.position() + CELL * 4, samples.limit()))
                if (timeUs >= from - 5_000) held.addLast(Cell(code, timeUs, speed.speed))
            }
        }

        override fun onStreamChanged(formats: Array<out Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) { ended = false }
    }

    // MARK: The stage

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var hiddenWaking = WAKING_MS
    @Volatile private var mainBlockedUntil = 0L
    private var poorClock = false
    private val speakers = mutableListOf<Speaker>()
    private val players = mutableListOf<ExoPlayer>()
    private lateinit var main: ExoPlayer
    private lateinit var transitions: Transitions

    private fun player(hidden: Boolean): ExoPlayer {
        val speaker = Speaker(
            waking = { if (hidden) hiddenWaking else WAKING_MS },
            mayOutput = { hidden || now() >= mainBlockedUntil },
        )
        speakers += speaker
        val sources = DefaultMediaSourceFactory(DefaultDataSource.Factory(app, DataSource.Factory { Net(hidden) }))
        return ExoPlayer.Builder(app, { _, _, _, _, _ -> arrayOf<Renderer>(speaker) }, sources)
            .setLoadControl(songBuffer()).setAudioAttributes(AudioAttributes.DEFAULT, !hidden).build().also { players += it }
    }

    private fun track(song: Int) = Track("canzone000$song", "Brano $song", listOf("Artista $song"), duration = SONG_SECONDS.toDouble())

    /** The first song from [at] seconds, three more after it, with the transition chosen. */
    private fun stage(
        mode: SongTransition, at: Int = 30, mixes: MixMaker = NoMixes, allowed: () -> Boolean = { true },
    ) {
        Prefs.transition.set(mode)
        Prefs.setCrossfadeSeconds(6f)
        main = player(hidden = false)
        transitions = Transitions(app, main, MixFilter(), scope, gainOf = { 1f }, allowed = allowed, hiddenPlayer = { player(hidden = true) }, mixes = mixes)
        transitions.start()
        // As the service does: a song that can't be played leaves its place to the next one.
        main.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (transitions.recover()) return
                main.seekToNextMediaItem()
                main.prepare()
            }
        })
        main.setMediaItems((1..4).map { track(it).toMediaItem() }, 0, at * 1000L)
        main.prepare()
        main.play()
    }

    private object NoMixes : MixMaker {
        override suspend fun plan(outgoing: String, incoming: String): TransitionPlan? = null
        override suspend fun render(plan: TransitionPlan, outgoing: String, incoming: String, gainOf: (String) -> Float): MixInfo? = null
    }

    /** Beat-matched mixes of ten seconds, as AutoMix makes them: each one's file says which mix it is, and where in it. */
    private inner class BeatMatched(val rate: Double = 1.02) : MixMaker {
        val plan = TransitionPlan(TransitionPlan.Style.BEAT_MATCHED, outStart = 45.0, outEnd = 55.0, inStart = 0.3, incomingRate = rate, bars = 8)
        /** The mixes made, each with the song it leads out of. */
        val made = mutableListOf<Pair<MixInfo, Int>>()

        override suspend fun plan(outgoing: String, incoming: String) = plan

        override suspend fun render(plan: TransitionPlan, outgoing: String, incoming: String, gainOf: (String) -> Float): MixInfo {
            delay(1_000)
            val length = MixRenderer.BEFORE + plan.overlap + MixRenderer.AFTER
            val file = File(app.cacheDir, "mix-${made.size}.wav").apply { writeBytes(wav(MIX + made.size, length)) }
            val end = MixRenderer.BEFORE + plan.overlap
            val info = MixInfo(
                plan, file, plan.outStart - MixRenderer.BEFORE, length, MixRenderer.BEFORE, takeover = plan.outStart - 1.2,
                quietMoments = generateSequence(end + 0.7) { it + 1.0 }.takeWhile { it < length - 1.0 }.toList(),
            )
            made += info to outgoing.takeLast(1).toInt()
            return info
        }
    }

    private var mixes: BeatMatched? = null

    /** What is heard at one moment, by song: its place in it (seconds). The two songs of a mix count each for itself. */
    private data class Moment(val at: Double, val songs: Map<Int, List<Double>>, val loudest: Float)

    private val moments = mutableListOf<Moment>()

    private fun songsOf(sound: Sound): List<Pair<Int, Double>> {
        val time = sound.frame.toDouble() / RATE
        if (sound.song < MIX) return listOf(sound.song to time)
        val (info, song) = mixes!!.made[sound.song - MIX]
        return buildList {
            if (time < info.mixEnd) add(song to info.start + time)
            if (time >= info.incomingAt) add(song + 1 to info.incomingTime(time))
        }
    }

    /** Lets [seconds] go by, the players' own threads keeping up, and writes down what is heard. */
    private fun run(seconds: Double) {
        val end = now() + (seconds * 1000).toLong()
        while (now() < end) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(10))
            shadowOf(Looper.getMainLooper()).idle()
            players.forEach { shadowOf(it.playbackLooper).idle() }
            // The loading threads run on their own: a moment for what has just come from the network.
            Thread.sleep(0, 300_000)
            val sounds = speakers.mapNotNull { it.heard() }.filter { it.volume > HEARD }
            moments += Moment(now() / 1000.0, sounds.flatMap(::songsOf).groupBy({ it.first }, { it.second }), sounds.maxOfOrNull { it.volume } ?: 0f)
        }
    }

    /** Longest silence, in seconds (the first song's own start aside). */
    private fun silence(): Double {
        var longest = 0.0
        var began: Double? = null
        for (moment in moments.dropWhile { it.songs.isEmpty() }) {
            if (moment.songs.isNotEmpty()) began = null else {
                val since = began ?: moment.at.also { began = it }
                longest = maxOf(longest, moment.at - since + 0.01)
            }
        }
        return longest
    }

    /** Where a song goes on from another place than where it was (how far, in seconds), or is heard twice at once, apart. */
    private fun jumps(tolerance: Double = 0.045): List<String> = buildList {
        val last = mutableMapOf<Int, Pair<Double, Double>>()
        for (moment in moments) for ((song, places) in moment.songs) {
            val place = places.first()
            if (places.any { abs(it - place) > tolerance }) add("%.2f: song %d heard at %s together".format(moment.at, song, places))
            last[song]?.let { (at, was) ->
                val expected = was + (moment.at - at)
                if (abs(place - expected) > tolerance) add("%.2f: song %d from %.2f to %.2f".format(moment.at, song, was, place))
            }
            last[song] = moment.at to place
        }
    }

    /** Both songs heard together, in seconds. */
    private fun together() = moments.count { it.songs.size > 1 } * 0.01

    private fun report() = "silence ${"%.2f".format(silence())} s, together ${"%.2f".format(together())} s, jumps ${jumps().size} ${jumps().take(3)}, " +
        "last «${TransitionInfo.last.value}», opened $openings"

    @Before
    fun unlocked() {
        Account.screenshots = true
        TransitionInfo.last.value = null
    }

    @After
    fun end() {
        transitions.release()
        players.forEach { it.release() }
        scope.cancel()
    }

    /** Whatever interrupts it in the middle of a transition: nothing is heard until it's over, then [song] goes on from where it was. */
    private fun interrupted(song: Int, pause: () -> Unit, resume: () -> Unit) {
        val was = lastHeard(song)
        pause()
        run(0.1)
        moments.clear()
        run(4.0)
        assertEquals("nothing is heard", 0, moments.count { it.songs.isNotEmpty() })
        resume()
        run(3.0)
        val first = moments.first { it.songs.isNotEmpty() }
        assertEquals("the same song", setOf(song), first.songs.keys)
        assertEquals("from where it was", was, first.songs.getValue(song).first(), 0.3)
        assertEquals(emptyList<String>(), jumps())
    }

    // MARK: Interrupted

    private fun pauses(mode: SongTransition, at: Double, song: Int) {
        if (mode == SongTransition.AUTOMIX) mixes = BeatMatched()
        stage(mode, 30, mixes ?: NoMixes)
        run(at)
        interrupted(song, main::pause, main::play)
    }

    /** The mix has begun and the next song isn't in it yet: the first one goes on. */
    @Test fun aPauseAtTheStartOfAMix() = pauses(SongTransition.AUTOMIX, 14.5, song = 1)
    @Test fun aPauseInTheMiddleOfAMix() = pauses(SongTransition.AUTOMIX, 20.0, song = 2)
    @Test fun aPauseInTheMiddleOfACrossfade() = pauses(SongTransition.CROSSFADE, 27.0, song = 2)

    /** A call takes the sound away without a pause: the hidden player must be silent too. */
    @Test
    fun aCallInTheMiddleOfAMix() {
        mixes = BeatMatched()
        stage(SongTransition.AUTOMIX, 30, mixes!!)
        run(20.0)
        val focus = shadowOf(app.getSystemService(AudioManager::class.java)).lastAudioFocusRequest.listener
        interrupted(2, { focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) }, { focus.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN) })
    }

    @Test
    fun aSkipInTheMiddleOfAMix() {
        mixes = BeatMatched()
        stage(SongTransition.AUTOMIX, 30, mixes!!)
        run(20.0)
        main.seekToNextMediaItem()
        run(0.2)
        moments.clear()
        run(3.0)
        assertEquals(setOf(3), moments.flatMap { it.songs.keys }.toSet())
        assertTrue("from its start", moments.first { it.songs.isNotEmpty() }.songs.getValue(3).first() < 0.5)
    }

    // MARK: An error of the network

    /** The next song breaks off, and nothing can be asked for a while: the mix goes on, and the same song after it. */
    @Test
    fun aMixWhoseNextSongBreaksOff() {
        mixes = BeatMatched()
        val back = now() + 27_000
        network = { song, _, opening -> if (song != 2) Line() else if (opening == 1) Line(breaksAfter = 8.0) else Line(refused = now() < back) }
        stage(SongTransition.AUTOMIX, 30, mixes!!)
        run(45.0)
        println("mix, the next song breaks off: ${report()}")
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), together() > 9)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    /** The same in a crossfade, with nothing left to hear when it's over: the song waits, and goes on from there. */
    @Test
    fun aCrossfadeWhoseNextSongBreaksOff() {
        val back = now() + 32_000
        network = { song, _, opening -> if (song != 2) Line() else if (opening == 1) Line(breaksAfter = 5.6) else Line(refused = now() < back) }
        stage(SongTransition.CROSSFADE)
        run(45.0)
        println("crossfade, the next song breaks off: ${report()}")
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), together() > 4.5)
        val places = moments.mapNotNull { it.songs[2]?.first() }
        assertTrue("never back", places.zipWithNext().all { (a, b) -> b - a in -0.045..0.2 })
    }

    // MARK: The crossfade

    @Test
    fun aCrossfadeOnAGoodNetwork() {
        stage(SongTransition.CROSSFADE)
        run(45.0)
        println("crossfade, good network: ${report()}")
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), together() in 5.0..6.5)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    /** AutoMix without the songs' analyses crossfades, and says that this is why. */
    @Test
    fun autoMixWithoutAnAnalysisSaysSo() {
        var attempts = 0
        val unavailable = object : MixMaker by NoMixes {
            override suspend fun plan(outgoing: String, incoming: String): TransitionPlan? {
                if (outgoing == track(1).videoId) attempts++
                return null
            }
        }
        stage(SongTransition.AUTOMIX, mixes = unavailable)
        run(45.0)
        println("AutoMix, no analysis: ${report()}")
        assertEquals("one retry for the first pair", 2, attempts)
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), TransitionInfo.last.value.orEmpty().contains("Analisi non riuscita"))
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    @Test
    fun autoMixRecoversFromAnAnalysisFailure() {
        val beatMatched = BeatMatched()
        mixes = beatMatched
        var attempts = 0
        val recoverable = object : MixMaker by beatMatched {
            override suspend fun plan(outgoing: String, incoming: String): TransitionPlan? {
                if (outgoing == track(1).videoId && ++attempts == 1) return null
                return beatMatched.plan
            }
        }
        stage(SongTransition.AUTOMIX, mixes = recoverable)
        run(32.0)
        assertEquals("one retry for the first pair", 2, attempts)
        assertEquals(1, main.currentMediaItemIndex)
        assertEquals("AutoMix · ${beatMatched.plan.description}", TransitionInfo.last.value)
        assertTrue(report(), together() > 9)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    @Test
    fun autoMixRetriesRenderingWithTheSamePlan() {
        val beatMatched = BeatMatched()
        mixes = beatMatched
        var plans = 0
        var renders = 0
        val recoverable = object : MixMaker {
            override suspend fun plan(outgoing: String, incoming: String): TransitionPlan {
                if (outgoing == track(1).videoId) plans++
                return beatMatched.plan
            }

            override suspend fun render(plan: TransitionPlan, outgoing: String, incoming: String, gainOf: (String) -> Float): MixInfo? {
                if (outgoing == track(1).videoId && ++renders == 1) return null
                return beatMatched.render(plan, outgoing, incoming, gainOf)
            }
        }
        stage(SongTransition.AUTOMIX, at = 0, mixes = recoverable)
        run(62.0)
        assertEquals(1, plans)
        assertEquals(2, renders)
        assertEquals(1, main.currentMediaItemIndex)
        assertEquals("AutoMix · ${beatMatched.plan.description}", TransitionInfo.last.value)
        assertTrue(report(), together() > 9)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    @Test
    fun autoMixUsesItsLatePlanEvenWhenItDoesNotNeedRendering() {
        val planned = TransitionPlan(TransitionPlan.Style.BLEND, outStart = 47.0, outEnd = 57.0, inStart = 0.0, incomingRate = 1.0)
        val late = object : MixMaker by NoMixes {
            override suspend fun plan(outgoing: String, incoming: String): TransitionPlan {
                delay(8_000)
                return planned
            }
        }
        stage(SongTransition.AUTOMIX, mixes = late)
        // The ordinary six-second crossfade prepares before the ten-second plan arrives.
        run(45.0)
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), together() > 8)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    /** Not only the first: until 0.18.2 the hidden player, once used, started by itself the next time, seconds ahead. */
    @Test
    fun theCrossfadesAfterTheFirst() {
        stage(SongTransition.CROSSFADE)
        run(145.0)
        println("three crossfades: ${report()}")
        assertEquals(3, main.currentMediaItemIndex)
        assertTrue(report(), together() in 15.0..19.0)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    /** The song's end, asked for a second time by the hidden player, stops coming in the middle of the crossfade. */
    @Test
    fun aCrossfadeWhoseSongStopsComing() {
        network = { _, hidden, _ -> if (hidden) Line(stopsAfter = 7.0) else Line() }
        stage(SongTransition.CROSSFADE)
        run(45.0)
        println("crossfade, the song's end stops coming: ${report()}")
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
        assertTrue("the song is heard to its end: ${lastHeard(1)}", lastHeard(1) > SONG_SECONDS - 0.5)
    }

    /** The next song is slow to arrive: this one isn't cut for a song that can't be heard yet. */
    @Test
    fun aCrossfadeIntoASongThatIsNotThereYet() {
        network = { song, _, _ -> if (song == 2) Line(latency = 27_000) else Line() }
        stage(SongTransition.CROSSFADE)
        run(45.0)
        println("crossfade, the next song late: ${report()}")
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
        assertTrue("the song is heard to its end: ${lastHeard(1)}", lastHeard(1) > SONG_SECONDS - 0.5)
    }

    /** The next song isn't there even when this one ends: this one doesn't go down for nothing. */
    @Test
    fun aCrossfadeIntoASongThatComesTooLate() {
        network = { song, _, _ -> if (song == 2) Line(latency = 33_000) else Line() }
        stage(SongTransition.CROSSFADE)
        run(45.0)
        println("crossfade, the next song too late: ${report()}")
        assertEquals(1, main.currentMediaItemIndex)
        assertEquals(emptyList<String>(), jumps())
        assertTrue("the song is heard to its end: ${lastHeard(1)}", lastHeard(1) > SONG_SECONDS - 0.1)
        assertEquals("as loud as it is", 1f, moments.last { 1 in it.songs }.loudest)
    }

    /** The hidden player takes most of a second to make a sound: the song doesn't jump when it takes over. */
    @Test
    fun aCrossfadeWithAPlayerSlowToStart() {
        hiddenWaking = 900
        stage(SongTransition.CROSSFADE)
        run(45.0)
        println("crossfade, a slow player: ${report()}")
        assertTrue(report(), together() > 4)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    /** Slow to sound the first time, not the second: it lands ahead, and coming back mustn't mean asking the network again. */
    @Test
    fun aPlayerThatIsSlowOnlyOnce() {
        hiddenWaking = 900
        stage(SongTransition.CROSSFADE)
        run(40.0)
        assertEquals(1, main.currentMediaItemIndex)
        hiddenWaking = WAKING_MS
        run(60.0)
        println("two crossfades, a player slow once: ${report()}")
        assertEquals(2, main.currentMediaItemIndex)
        assertTrue(report(), together() > 10)
        assertTrue(report(), openings["2 hidden"]!! <= 2)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    /** A phone that says where it is only now and then: in step as well as it can be told, and heard all the same. */
    @Test
    fun aCrossfadeWithAPoorClock() {
        poorClock = true
        stage(SongTransition.CROSSFADE)
        run(105.0)
        println("two crossfades, a poor clock: ${report()}")
        assertEquals(2, main.currentMediaItemIndex)
        assertTrue(report(), together() > 9.5)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps(tolerance = 0.1))
    }

    /** The hidden player's request is refused: the song ends as it is, and the next one follows it. */
    @Test
    fun aCrossfadeWhoseSongIsRefused() {
        network = { _, hidden, _ -> Line(refused = hidden) }
        stage(SongTransition.CROSSFADE)
        run(45.0)
        println("crossfade, refused: ${report()}")
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
        assertTrue("the song is heard to its end: ${lastHeard(1)}", lastHeard(1) > SONG_SECONDS - 0.5)
    }

    // MARK: AutoMix

    private fun lastHeard(song: Int) = moments.lastOrNull { song in it.songs }?.songs?.get(song)?.max() ?: 0.0

    private fun mixed(name: String, at: Int = 30, network: (Int, Boolean, Int) -> Line) {
        this.network = network
        mixes = BeatMatched()
        stage(SongTransition.AUTOMIX, at, mixes!!)
        run(75.0 - at)
        println("mix, $name: ${report()}")
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    @Test
    fun aMixOnAGoodNetwork() {
        mixed("good network") { _, _, _ -> Line() }
        assertTrue(report(), together() > 9)
    }

    @Test
    fun aRoomHostMixesAndReportsTheAudiblePosition() {
        val beats = BeatMatched()
        mixes = beats
        var room: RoomDeck? = null
        stage(SongTransition.AUTOMIX, mixes = beats) { room?.permitsTransitions == true }
        val deck = RoomDeck(main, onTransitionsStopped = transitions::resetForRoom, transitionPosition = transitions::roomPosition)
        room = deck
        deck.entered()
        run(2.0)
        assertFalse(deck.permitsTransitions)
        assertTrue("a guest did not prepare a mix", beats.made.isEmpty())

        deck.roomHostPlayback(true)
        run(20.0)
        assertTrue(deck.permitsTransitions)
        assertTrue("the holder's rendered mix is audible", together() > 5.0)
        val mixPosition = requireNotNull(transitions.roomPosition())
        val reported = deck.look()
        assertTrue(reported.playing && reported.ready)
        assertEquals(1, reported.index)
        assertEquals(mixPosition.second, reported.position, 0.05)
        val heard = moments.last().songs.getValue(2).first()
        assertEquals("the report follows the heard file", heard, reported.position, 0.25)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())

        deck.roomHostPlayback(false)
        assertFalse(transitions.fading)
        assertNull(transitions.roomPosition())
        assertFalse(deck.permitsTransitions)
        assertEquals(1f, main.playbackParameters.speed, 0f)
    }

    @Test
    fun aRoomFadeKeepsReportingTheOutgoingSongUntilTheNextSounds() {
        var room: RoomDeck? = null
        stage(SongTransition.AUTOMIX) { room?.permitsTransitions == true }
        val deck = RoomDeck(main, onTransitionsStopped = transitions::resetForRoom, transitionPosition = transitions::roomPosition)
        room = deck
        deck.entered()
        deck.roomHostPlayback(true)
        main.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (main.currentMediaItemIndex == 1) mainBlockedUntil = now() + 650
            }
        })

        val deadline = now() + 32_000L
        while (main.currentMediaItemIndex == 0 && now() < deadline) run(0.1)
        assertEquals(1, main.currentMediaItemIndex)
        run(0.2)
        assertFalse("the incoming player is still buffering", main.isPlaying)
        val held = deck.look()
        assertTrue("the outgoing song is still audible", held.playing && held.ready)
        assertEquals(0, held.index)
        assertTrue(held.position > 50)
        assertTrue(moments.takeLast(10).any { 1 in it.songs })

        run(6.0)
        val settled = deck.look()
        assertTrue(settled.playing && settled.ready)
        assertEquals(1, settled.index)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    @Test
    fun losingTheRoomCancelsAnUnfinishedPlan() {
        var started = false
        var cancelled = false
        val waiting = object : MixMaker {
            override suspend fun plan(outgoing: String, incoming: String): TransitionPlan? {
                started = true
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }

            override suspend fun render(plan: TransitionPlan, outgoing: String, incoming: String, gainOf: (String) -> Float) =
                error("the plan is still waiting")
        }
        var room: RoomDeck? = null
        stage(SongTransition.AUTOMIX, mixes = waiting) { room?.permitsTransitions == true }
        val deck = RoomDeck(main, onTransitionsStopped = transitions::resetForRoom)
        room = deck
        deck.entered()
        deck.roomHostPlayback(true)
        run(2.0)
        assertTrue(started)
        deck.roomHostPlayback(false)
        run(1.0)
        assertTrue(cancelled)
        assertNull(TransitionInfo.next.value)
    }

    @Test
    fun removingTheNextSongWhilePausedStopsPreparation() {
        var cancelled = false
        val waiting = object : MixMaker by NoMixes {
            override suspend fun plan(outgoing: String, incoming: String): TransitionPlan? {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
        }
        stage(SongTransition.AUTOMIX, mixes = waiting)
        run(2.0)
        assertEquals("Preparazione del mix…", TransitionInfo.next.value)

        main.pause()
        main.removeMediaItems(1, main.mediaItemCount)
        run(1.0)

        assertTrue(cancelled)
        assertNull(TransitionInfo.next.value)
        assertNull(TransitionInfo.mark.value)
    }

    @Test
    fun aSlowPlanStopsAtThePlaybackDeadlineAndTheCrossfadeStillPlays() {
        var cancelled = false
        val waiting = object : MixMaker by NoMixes {
            override suspend fun plan(outgoing: String, incoming: String): TransitionPlan? {
                if (outgoing != track(1).videoId) return null
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
        }
        stage(SongTransition.AUTOMIX, mixes = waiting)
        run(2.0)
        assertEquals("Preparazione del mix…", TransitionInfo.next.value)
        run(35.0)

        assertTrue(cancelled)
        assertEquals(1, main.currentMediaItemIndex)
        assertTrue(TransitionInfo.last.value.orEmpty().contains("Analisi non riuscita"))
        assertTrue(report(), together() > 4)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    @Test
    fun theMixesAfterTheFirst() {
        mixes = BeatMatched()
        stage(SongTransition.AUTOMIX, 30, mixes!!)
        run(130.0)
        println("three mixes: ${report()}")
        assertEquals(3, main.currentMediaItemIndex)
        assertTrue(report(), together() > 28)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps())
    }

    @Test
    fun theMixesWithAPoorClock() {
        poorClock = true
        mixes = BeatMatched()
        stage(SongTransition.AUTOMIX, 30, mixes!!)
        run(90.0)
        println("two mixes, a poor clock: ${report()}")
        assertEquals(2, main.currentMediaItemIndex)
        assertTrue(report(), together() > 18)
        assertTrue(report(), silence() < 0.1)
        assertEquals(emptyList<String>(), jumps(tolerance = 0.1))
    }

    /** Each time the next song is asked for again it takes three seconds. */
    @Test
    fun aMixOnASlowNetwork() {
        mixed("three seconds for each request") { _, _, opening -> Line(latency = if (opening > 1) 3_000 else 200, speed = 4.0) }
        assertTrue(report(), together() > 9)
    }

    /** What the main player asks for during the mix never comes. */
    @Test
    fun aMixWhoseNextSongStopsComing() {
        mixed("the next song doesn't come a second time") { song, _, opening -> if (song == 2 && opening > 1) Line(latency = 60_000) else Line() }
    }

    /** The next song hasn't begun to arrive when the mix is due. */
    @Test
    fun aMixIntoASongThatIsNotThereYet() {
        mixed("the next song late") { song, _, _ -> if (song == 2) Line(latency = 20_000) else Line() }
    }
}
