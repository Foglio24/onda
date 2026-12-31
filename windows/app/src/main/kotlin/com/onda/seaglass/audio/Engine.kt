package com.onda.seaglass.audio

import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Where the mixed sound goes: Windows's audio output, or nowhere at real-time pace (tests, CI). */
interface AudioSink : Closeable {
    /** Blocks until there is room. [bytes] of 16-bit little-endian stereo at 48 kHz. */
    fun write(buffer: ByteArray, bytes: Int)
    /** Frames written but not heard yet: what the position subtracts. */
    val pendingFrames: Int
    fun pause()
    fun resume()
    /** Drops what is waiting to be heard (a seek, a new song). */
    fun flush()
}

/**
 * Windows's audio output through Java Sound (DirectSound): 48 kHz, 16-bit stereo, a fifth of a
 * second of buffer. [device] is a mixer's name from [devices]; null or unknown is Windows's default.
 */
class JavaSoundSink(device: String?) : AudioSink {
    companion object {
        val format = AudioFormat(Decoder.RATE.toFloat(), 16, Decoder.CHANNELS, true, false)

        /** The outputs that can play the engine's format, for Settings. */
        fun devices(): List<String> = runCatching {
            val info = DataLine.Info(SourceDataLine::class.java, format)
            AudioSystem.getMixerInfo().filter { AudioSystem.getMixer(it).isLineSupported(info) }.map { it.name }
                .filter { !it.startsWith("Port ") }
        }.getOrDefault(emptyList())
    }

    private val line: SourceDataLine = run {
        val info = DataLine.Info(SourceDataLine::class.java, format)
        val mixer = device?.let { name -> AudioSystem.getMixerInfo().firstOrNull { it.name == name } }
        val line = (mixer?.let { AudioSystem.getMixer(it).getLine(info) } ?: AudioSystem.getLine(info)) as SourceDataLine
        line.open(format, Decoder.RATE / 5 * 4)
        line.start()
        line
    }

    override fun write(buffer: ByteArray, bytes: Int) {
        var offset = 0
        while (offset < bytes) offset += line.write(buffer, offset, bytes - offset)
    }

    override val pendingFrames: Int get() = (line.bufferSize - line.available()) / 4
    override fun pause() = line.stop()
    override fun resume() = line.start()
    override fun flush() = line.flush()
    override fun close() {
        line.stop()
        line.close()
    }
}

/** Plays nothing, at real-time pace: for tests and machines without sound. */
class NullSink(private val speed: Double = 1.0) : AudioSink {
    private var started = System.nanoTime()
    private var written = 0L
    override fun write(buffer: ByteArray, bytes: Int) {
        written += bytes / 4
        val due = started + (written * 1_000_000_000.0 / Decoder.RATE / speed).toLong()
        val wait = due - System.nanoTime()
        if (wait > 0) LockSupport.parkNanos(wait)
    }
    override val pendingFrames = 0
    override fun pause() {}
    override fun resume() {
        started = System.nanoTime()
        written = 0
    }
    override fun flush() {}
    override fun close() {}
}

/**
 * One song being played: a thread decodes it ahead into a ring of [SECONDS] seconds, which the
 * audio thread reads. The two threads only share the ring's two counters (one writes each), so the
 * audio thread never waits on decoding or the network. A seek is a handshake: the audio thread
 * stops reading, the decoding thread empties the ring and refills it from the new place.
 */
class Deck(
    val decoder: Decoder,
    /** The song's own level for "Volume uniforme" (1 = as it is). */
    @Volatile var gain: Float,
    startAt: Double = 0.0,
    /** Seconds; the container's when it knows, else what the catalogue says. */
    val duration: Double = decoder.duration,
    /** Who this deck plays, for the player (a queue entry). */
    val tag: Any? = null,
) : Closeable {
    companion object {
        const val SECONDS = 8
        private const val BLOCK = 2048
        private const val SOURCE = 4096
    }

    private val capacity = Decoder.RATE * SECONDS
    private val ring = FloatArray(capacity * Decoder.CHANNELS)
    private val written = AtomicLong(0)
    private val read = AtomicLong(0)

    @Volatile private var seekTo = startAt
    @Volatile var seekGeneration = if (startAt > 0) 1 else 0
        private set
    /** The generation the audio thread stopped reading for. */
    @Volatile var acknowledged = 0
    /** The generation whose audio is in the ring. */
    @Volatile private var ready = 0
    /** Frames of the song before the ring's start (where the last seek landed). */
    @Volatile private var baseFrame = 0L

    @Volatile var ended = false
        private set
    @Volatile var failure: Exception? = null
        private set
    @Volatile private var closed = false

    private val thread = Thread(::decodeLoop, "seaglass-decoder").apply {
        isDaemon = true
        priority = Thread.NORM_PRIORITY + 1
        start()
    }

    /** The karaoke's tap in this deck's audio (see [com.onda.seaglass.audio.karaoke.KaraokeTap]); null for none. */
    @Volatile var karaoke: com.onda.seaglass.audio.karaoke.KaraokeTap? = null

    /** True while a seek is being served: the audio thread must not read. */
    val seeking: Boolean get() = seekGeneration != ready
    /** Where the seek being served goes; null when there is none. */
    val seekTarget: Double? get() = if (seeking) seekTo else null

    /** Seconds played, as handed to the mix (the sink's delay is the engine's to subtract). */
    val position: Double get() = (baseFrame + read.get() - pendingSource) / Decoder.RATE.toDouble()

    val buffered: Int get() = (written.get() - read.get()).toInt()

    /** Whether the audio thread may start it (a fade in or a gapless switch). */
    val isReady: Boolean get() = !seeking && (ended || buffered >= Decoder.RATE / 2)

    fun seek(seconds: Double) {
        seekTo = seconds.coerceIn(0.0, if (duration > 0) duration else Double.MAX_VALUE)
        ended = false
        seekGeneration += 1
    }

    /** On the audio thread: up to [frames] frames into [into]; 0 when there are none (yet). */
    fun read(into: FloatArray, frames: Int): Int = readInto(into, 0, frames)

    private fun readInto(into: FloatArray, offsetFrames: Int, frames: Int): Int {
        if (seeking) {
            acknowledged = seekGeneration
            // What was being resampled belongs to the old place.
            sourceFrames = 0
            sourcePosition = 1.0
            return 0
        }
        val start = read.get()
        val available = (written.get() - start).toInt()
        val count = minOf(frames, available)
        if (count <= 0) return 0
        val offset = (start % capacity).toInt()
        val first = minOf(count, capacity - offset)
        System.arraycopy(ring, offset * 2, into, offsetFrames * 2, first * 2)
        if (count > first) System.arraycopy(ring, 0, into, (offsetFrames + first) * 2, (count - first) * 2)
        // The song's frame of the first frame handed out: where the karaoke's stems are read.
        karaoke?.process(into, offsetFrames, count, baseFrame + start)
        read.set(start + count)
        return count
    }

    // Playing at another speed (AutoMix's tempo glide): the audio thread interpolates between the
    // song's samples (cubic Hermite), from a small buffer it owns. Allocates nothing.
    private val source = FloatArray(SOURCE * 2)
    /** Frames in [source], and where the reading is (index 0 is the frame before the first). */
    @Volatile private var sourceFrames = 0
    @Volatile private var sourcePosition = 1.0

    /**
     * On the audio thread: [frames] frames at [rate] times the song's speed (its pitch follows, as
     * a turntable's), or fewer when the song's samples aren't there yet. At 1 it ends up a plain
     * [read]: the reading is first brought onto a whole sample (at a speed off by a few
     * hundred-thousandths), then the buffer is played out as it is, so after a glide the song is
     * heard untouched, never through the interpolation (which would dull its highest sounds).
     */
    fun readAt(into: FloatArray, frames: Int, rate: Double): Int {
        if (seeking) return read(into, frames)
        if (sourceFrames == 0) {
            if (rate == 1.0) return read(into, frames)
            // Start: the first frame twice, so the interpolation has a frame before it.
            val got = readInto(source, 1, SOURCE / 2)
            if (got == 0) return 0
            source[0] = source[2]
            source[1] = source[3]
            sourceFrames = got + 1
            sourcePosition = 1.0
        }
        var position = sourcePosition
        var out = 0
        if (rate == 1.0 && position == Math.floor(position)) {
            // On a whole sample at the song's speed: what's buffered as it is, then the ring.
            val i = position.toInt()
            val count = minOf(frames, sourceFrames - i)
            if (count > 0) System.arraycopy(source, i * 2, into, 0, count * 2)
            out = maxOf(0, count)
            position += out
            if (position >= sourceFrames) {
                sourceFrames = 0
                sourcePosition = 1.0
                return out + readInto(into, out, frames - out)
            }
            sourcePosition = position
            return out
        }
        // Back at the song's speed between two samples: onto the next whole one over this block.
        val step = if (rate == 1.0) 1.0 + (Math.ceil(position) - position) / frames else rate
        while (out < frames) {
            var i = position.toInt()
            if (i + 2 >= sourceFrames) {
                // Keep the frame before the reading point, drop the rest, fill up again.
                val keep = i - 1
                if (keep > 0) {
                    System.arraycopy(source, keep * 2, source, 0, (sourceFrames - keep) * 2)
                    sourceFrames -= keep
                    position -= keep
                    i -= keep
                }
                sourceFrames += readInto(source, sourceFrames, SOURCE - sourceFrames)
                if (i + 2 >= sourceFrames) {
                    // The song's end (or the network's): the last frame as it is.
                    if (ended && buffered == 0 && i + 1 < sourceFrames) {
                        into[out * 2] = source[(i + 1) * 2]
                        into[out * 2 + 1] = source[(i + 1) * 2 + 1]
                        out++
                        position = (i + 2).toDouble()
                    }
                    break
                }
            }
            val t = (position - i).toFloat()
            for (channel in 0 until 2) {
                val y0 = source[(i - 1) * 2 + channel]
                val y1 = source[i * 2 + channel]
                val y2 = source[(i + 1) * 2 + channel]
                val y3 = source[(i + 2) * 2 + channel]
                val c1 = 0.5f * (y2 - y0)
                val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
                val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
                into[out * 2 + channel] = ((c3 * t + c2) * t + c1) * t + y1
            }
            out++
            position += step
        }
        // Rounding error aside, the settling lands on a whole sample.
        val whole = Math.rint(position)
        if (rate == 1.0 && Math.abs(position - whole) < 1e-6) position = whole
        sourcePosition = position
        return out
    }

    /**
     * On the audio thread: how many frames [readAt] can give at [rate] right now. A song that has
     * ended can give silence for as long as asked.
     */
    fun available(rate: Double): Int {
        if (seeking) return 0
        if (finished) return Int.MAX_VALUE
        val frames = buffered + (if (sourceFrames > 0) (sourceFrames - sourcePosition - 2).toInt() else 0)
        if (ended && buffered == 0) return Int.MAX_VALUE
        return if (rate == 1.0 && sourceFrames == 0) frames else maxOf(0, ((frames - 3) / rate).toInt())
    }

    /** Frames taken from the ring for interpolation but not heard yet. */
    private val pendingSource: Double get() = if (sourceFrames == 0) 0.0 else maxOf(0.0, sourceFrames - sourcePosition)

    /** Nothing left to hear: the decoder is done and the ring is empty. */
    val finished: Boolean get() = ended && !seeking && buffered == 0 && pendingSource < 1.0

    private fun decodeLoop() {
        val block = FloatArray(BLOCK * 2)
        var served = 0
        try {
            while (!closed) {
                val generation = seekGeneration
                if (generation != served) {
                    // Wait for the audio thread to stop reading, then start over from the new place.
                    // A deck that hasn't been heard yet (seeked before playing) needs no handshake.
                    while (!closed && acknowledged != generation && read.get() != 0L && seekGeneration == generation) {
                        LockSupport.parkNanos(1_000_000)
                    }
                    if (seekGeneration != generation) continue
                    val target = seekTo
                    decoder.seek(target)
                    baseFrame = (target * Decoder.RATE).toLong()
                    read.set(0)
                    written.set(0)
                    ended = false
                    served = generation
                    fill(block, Decoder.RATE / 4)
                    ready = generation
                    continue
                }
                if (ended || capacity - (written.get() - read.get()) < BLOCK) {
                    LockSupport.parkNanos(5_000_000)
                    continue
                }
                fill(block, BLOCK)
            }
        } catch (e: Exception) {
            failure = e
            ended = true
            ready = seekGeneration
        }
    }

    /** Decodes up to [frames] frames into the ring. */
    private fun fill(block: FloatArray, frames: Int) {
        var left = frames
        while (left > 0 && !closed) {
            val count = decoder.read(block, minOf(BLOCK, left, capacity - (written.get() - read.get()).toInt()))
            if (count == 0) {
                ended = true
                return
            }
            val start = written.get()
            val offset = (start % capacity).toInt()
            val first = minOf(count, capacity - offset)
            System.arraycopy(block, 0, ring, offset * 2, first * 2)
            if (count > first) System.arraycopy(block, first * 2, ring, 0, (count - first) * 2)
            written.set(start + count)
            left -= count
        }
    }

    override fun close() {
        closed = true
        thread.join(2_000)
        runCatching { decoder.close() }
    }
}

/**
 * The player's sound: one thread that mixes the playing deck (and the next one, during a
 * crossfade), runs the equalizer and the volume, and writes to the [AudioSink]. Everything the
 * other threads change is a volatile value read once per block; the thread allocates nothing.
 * Events (a song ended, the next one took over) go to [listener] on another thread.
 */
class Engine(private val sinkFactory: () -> AudioSink) : Closeable {
    interface Listener {
        /** [next] has taken over from the deck that was playing (closed by then). */
        fun advanced(next: Deck)
        /** The playing deck reached its end with nothing after it. */
        fun ended(deck: Deck)
        /** The playing deck failed (network, file). */
        fun failed(deck: Deck, error: Exception)
    }

    companion object {
        const val BLOCK = 1024
    }

    @Volatile var listener: Listener? = null
    @Volatile var current: Deck? = null
        private set
    @Volatile var next: Deck? = null
        private set
    @Volatile var playing = false
        private set
    /** 0…1, the player's volume slider (applied with a ramp, so it never clicks). */
    @Volatile var volume = 0.8f
    /** 0…1, over the volume: the sleep timer brings the music down with it and the slider stays where it is. */
    @Volatile var quiet = 1f
    /** Seconds of the crossfade between songs; 0 = gapless. */
    @Volatile var crossfade = 0.0
    /**
     * Tempo (Premium, as on the iPhone): the speed, pitch kept, 0.85…1.15. Songs then follow one
     * another without a crossfade or a mix (both would change the speed while heard).
     */
    @Volatile var tempo = 1.0
    /**
     * A room's speed ("Ascolta insieme"): the song a few hundredths faster or slower, the pitch always kept, so that
     * this device gets back in step with the others. Counts only while [tempo] is 1.
     */
    @Volatile var trim = 1.0
    /** Tempo's key lock: on, the speed changes with the pitch kept (time-stretched); off, as a turntable. */
    @Volatile var keyLock = true

    private val stretch = TimeStretch()
    /** The deck the stretcher is reading (a new song starts it afresh), and the seek its frames come from. */
    @Volatile private var stretchDeck: Deck? = null
    private var stretchSeek = 0
    private val stretchScratch = FloatArray(BLOCK * 2)
    private val stretchSource = TimeStretch.Frames { into, offset, max ->
        val deck = stretchDeck ?: return@Frames 0
        val count = deck.readAt(stretchScratch, minOf(max, BLOCK), 1.0)
        System.arraycopy(stretchScratch, 0, into, offset * 2, count * 2)
        count
    }
    /** True while the next song is fading in. */
    @Volatile var fading = false
        private set

    private val events = Executors.newSingleThreadExecutor { Thread(it, "seaglass-engine-events").apply { isDaemon = true } }
    private val equalizer = EqualizerProcessor()
    /** Seaglass's own sound after the equalizer (Settings › Audio › Suono). */
    private val sound = SoundProcessor()
    @Volatile private var sink: AudioSink? = null
    @Volatile private var flushRequested = false
    @Volatile private var closed = false
    @Volatile private var sinkFailure: Exception? = null

    /** Frames the current deck has handed out of a fade's length, and that length. */
    private var fadeDone = 0
    private var fadeLength = 0
    private var appliedVolume = 0f

    private val thread = Thread(::renderLoop, "seaglass-audio").apply {
        isDaemon = true
        priority = Thread.MAX_PRIORITY
        start()
    }

    /** Plays [deck] now, dropping what was playing (and anything queued after it); not [playing]: it waits, ready. */
    fun play(deck: Deck, playing: Boolean = true) {
        val old = current
        val queued = next
        nextTransition = null
        mixRequest = 0.0
        next = null
        mixing = false
        mixProgress = -1.0
        current = deck
        fading = false
        flushRequested = true
        this.playing = playing
        if (old != null) events.execute { old.close() }
        if (queued != null && queued !== deck) events.execute { queued.close() }
    }

    /**
     * What plays after the current deck: gapless, faded in by [crossfade], or as an AutoMix
     * [transition] (the deck already at the plan's start). Replaces an earlier one.
     */
    fun queue(deck: Deck?, transition: com.onda.seaglass.audio.automix.Transition? = null) {
        val old = next
        if (fading && old != null) return
        nextTransition = if (deck == null) null else transition
        mixRequest = 0.0
        next = deck
        if (old != null && old !== deck) events.execute { old.close() }
    }

    /** A mix into [next] asked for now ("Avanti": Mix veloce, Mix a tempo), its length in seconds; 0 for none. */
    @Volatile private var mixRequest = 0.0
    /** Where in the playing song the asked-for mix starts (its time in the song); 0 for at once. */
    @Volatile private var mixRequestAt = 0.0

    /**
     * Mixes into the queued song over [seconds], as a plain crossfade (a planned mix is dropped): at
     * once, or from [at] (the playing song's time), to the very frame.
     */
    fun mixNow(seconds: Double, at: Double = 0.0) {
        if (next != null && !fading) {
            mixRequestAt = at
            mixRequest = seconds.coerceIn(0.2, 12.0)
        }
    }

    /** The AutoMix plan for [next], if it has one. */
    @Volatile var nextTransition: com.onda.seaglass.audio.automix.Transition? = null
        private set
    /** AutoMix plans dropped because the next song wasn't ready in time (for the log). */
    @Volatile var missedMixes = 0
        private set
    /** True while a planned (AutoMix) mix plays, for the player. */
    @Volatile var mixing = false
        private set
    /** How far the mix or crossfade playing has gone, 0 to 1; -1 when none is (the player's mix bar). */
    @Volatile var mixProgress = -1.0
        private set

    // AutoMix's tempo around a mix, on the audio thread only (see Transition): the deck these are
    // for, the rate a dropped plan's glide had reached (kept, never a jump back), and the incoming
    // song's glide back to its own tempo after a mix (the plan, the deck, where the glide began).
    private var rateDeck: Deck? = null
    private var heldRate = 1.0
    private var plannedRate = Double.NaN
    private var ratePlan: com.onda.seaglass.audio.automix.Transition? = null
    private var glideFrom = 0.0
    private var settlePlan: com.onda.seaglass.audio.automix.Transition? = null
    private var settleDeck: Deck? = null
    private var settleStart = 0.0

    /** The rate [deck] plays at alone, at the song's own speed setting: AutoMix's glides around a mix, otherwise 1. */
    private fun soloRate(deck: Deck, planned: com.onda.seaglass.audio.automix.Transition?): Double {
        if (deck !== rateDeck) {
            rateDeck = deck
            heldRate = 1.0
            plannedRate = Double.NaN
            ratePlan = null
        }
        val settle = settlePlan
        if (settle != null && settleDeck === deck) {
            val rate = settle.rateAfter(deck.position - settleStart)
            if (rate != 1.0) return rate
            settlePlan = null
            settleDeck = null
        }
        if (planned != null) {
            // A plan first seen here glides from here (never a jump to the middle of its glide).
            if (planned !== ratePlan) {
                ratePlan = planned
                glideFrom = deck.position
            }
            plannedRate = planned.rateBefore(deck.position, glideFrom)
            return plannedRate
        }
        // The plan dropped (the next song late, the queue changed): the song keeps the speed it had reached.
        if (!plannedRate.isNaN()) {
            heldRate = plannedRate
            plannedRate = Double.NaN
        }
        ratePlan = null
        return heldRate
    }

    fun pause() {
        playing = false
    }

    fun resume() {
        if (current != null) playing = true
    }

    fun seek(seconds: Double) {
        val deck = current ?: return
        // A seek during a crossfade lands on the song coming in, which takes over at once.
        deck.seek(seconds)
        flushRequested = true
    }

    /** Stops and drops everything. */
    fun stop() {
        playing = false
        val old = current
        val queued = next
        current = null
        next = null
        fading = false
        flushRequested = true
        events.execute {
            old?.close()
            queued?.close()
        }
    }

    /** Where the listener is in the playing song, in seconds (the output's delay subtracted). */
    val position: Double
        get() = current?.let(::positionOf) ?: 0.0

    /** The clock of the very deck the room identified, even during a handoff. */
    internal fun positionOf(deck: Deck): Double {
        // While a move is being served, where it goes: two quick skips are two, and the bar doesn't jump back.
        deck.seekTarget?.let { return it }
        val delay = (sink?.pendingFrames ?: 0) / Decoder.RATE.toDouble()
        // What the stretcher has read ahead isn't heard yet either.
        val ahead = if (stretchDeck === deck) stretch.ahead / Decoder.RATE.toDouble() else 0.0
        return maxOf(0.0, deck.position - ahead - if (playing) delay else 0.0)
    }

    /** The output can't be opened (no device): the player says so. */
    val outputFailure: Exception? get() = sinkFailure

    /** Opens the output again, on another device (Settings). */
    fun reopenOutput() {
        val old = sink
        sink = null
        runCatching { old?.close() }
    }

    private fun renderLoop() {
        val mix = FloatArray(BLOCK * 2)
        val scratch = FloatArray(BLOCK * 2)
        val scratch2 = FloatArray(BLOCK * 2)
        val bytes = ByteArray(BLOCK * 4)
        var wasPlaying = false
        while (!closed) {
            val deck = current
            if (!playing || deck == null) {
                if (wasPlaying) sink?.pause()
                wasPlaying = false
                // A seek asked while paused still needs the audio thread's acknowledgement.
                deck?.let { if (it.seeking) it.acknowledged = it.seekGeneration }
                LockSupport.parkNanos(10_000_000)
                continue
            }
            val output = sink ?: openSink() ?: run {
                LockSupport.parkNanos(500_000_000)
                null
            } ?: continue
            if (flushRequested) {
                flushRequested = false
                output.flush()
            }
            if (!wasPlaying) {
                output.resume()
                wasPlaying = true
            }
            val frames = render(deck, mix, scratch, scratch2)
            if (frames == 0) {
                // Waiting for the network or a seek: nothing to write yet.
                LockSupport.parkNanos(2_000_000)
                continue
            }
            equalizer.process(mix, frames)
            if (SoundParameters.state.anySwitchedOn) sound.process(mix, frames)
            // The volume moves to its new value across the block, so a change never clicks.
            val target = volume * volume * quiet
            val start = appliedVolume
            for (frame in 0 until frames) {
                val level = start + (target - start) * (frame + 1) / frames
                for (channel in 0 until 2) {
                    val value = (mix[frame * 2 + channel] * level).coerceIn(-1f, 1f)
                    val sample = (value * 32767f).toInt()
                    val index = (frame * 2 + channel) * 2
                    bytes[index] = sample.toByte()
                    bytes[index + 1] = (sample shr 8).toByte()
                }
            }
            appliedVolume = target
            try {
                output.write(bytes, frames * 4)
            } catch (e: Exception) {
                sinkFailure = e
                runCatching { output.close() }
                sink = null
            }
        }
        runCatching { sink?.close() }
    }

    private fun openSink(): AudioSink? = try {
        sinkFactory().also {
            sink = it
            sinkFailure = null
        }
    } catch (e: Exception) {
        // No output device (LineUnavailableException, IllegalArgumentException): the player says so.
        sinkFailure = e
        null
    }

    /** Mixes one block into [mix]; returns its frames (0: nothing to play right now). */
    private fun render(deck: Deck, mix: FloatArray, scratch: FloatArray, scratch2: FloatArray): Int {
        val failure = deck.failure
        if (failure != null && deck.buffered == 0) {
            playing = false
            current = null
            events.execute { listener?.failed(deck, failure) }
            return 0
        }
        val following = next
        var planned = nextTransition
        val speed = tempo.takeIf { it != 1.0 } ?: trim
        // Frames this block may take before the mix has to start (so it starts on its very frame).
        var limit = BLOCK
        if (!fading && following != null && speed == 1.0 && planned != null) {
            // AutoMix: the mix starts on the downbeat the plan says, to the frame, so the two songs'
            // beats land together. The next song not ready by then (the network): a plain crossfade
            // instead, never a mix out of step.
            val late = deck.position - planned.outStart
            if (late >= -0.5 / Decoder.RATE) {
                if (following.isReady && late < 0.1) {
                    fading = true
                    mixing = true
                    filterState.fill(0.0)
                } else if (late >= 0.1 || deck.finished) {
                    nextTransition = null
                    planned = null
                    missedMixes++
                }
            } else if (following.isReady) {
                // The song may be gliding to the mix's tempo: frames at that rate.
                val rate = if (planned === ratePlan) planned.rateBefore(deck.position, glideFrom) else 1.0
                limit = minOf(BLOCK, Math.ceil(-late * Decoder.RATE / rate).toInt().coerceAtLeast(1))
            }
        }
        val request = mixRequest
        val requestAt = mixRequestAt
        if (request > 0 && !fading && following != null && following.isReady && speed == 1.0 && requestAt > deck.position) {
            // Asked for from a moment on: this block ends on it, so the mix starts on its very frame.
            limit = minOf(limit, Math.ceil((requestAt - deck.position) * Decoder.RATE).toInt().coerceAtLeast(1))
        }
        if (request > 0 && !fading && following != null && following.isReady && speed == 1.0 && requestAt <= deck.position) {
            mixRequest = 0.0
            nextTransition = null
            planned = null
            fading = true
            fadeDone = 0
            fadeLength = (request * Decoder.RATE).toInt().coerceAtLeast(BLOCK)
        }
        if (!fading && following != null && following.isReady && speed == 1.0) {
            if (planned == null && crossfade > 0 && deck.duration > 0) {
                // The crossfade starts when the song has that long left and the next one is ready.
                val left = deck.duration - deck.position
                if (left <= crossfade && left > 0.05) {
                    fading = true
                    fadeDone = 0
                    fadeLength = (left * Decoder.RATE).toInt().coerceAtLeast(BLOCK)
                }
            }
        }
        if (fading && following != null && planned != null) return renderPlanned(deck, following, planned, mix, scratch, scratch2)
        val rate = if (speed == 1.0) soloRate(deck, planned) else 1.0
        // During a crossfade, as much of each as both have (see renderPlanned).
        val want = if (fading && following != null) minOf(BLOCK, deck.available(rate), following.available(1.0)) else limit
        if (want <= 0) return 0
        if (stretchDeck != null && (stretchDeck !== deck || stretchSeek != deck.seekGeneration)) {
            // Another song, or another place in it: what was read ahead belongs to neither.
            stretch.reset()
            stretchDeck = null
        }
        val stretches = speed != 1.0 && !fading && (keyLock || tempo == 1.0)
        val frames = if (stretches) {
            if (stretchDeck == null) {
                stretch.reset()
                stretchSeek = deck.seekGeneration
                stretchDeck = deck
            }
            val got = stretch.process(scratch, want, speed, stretchSource)
            // The song's last frames, too few for a window.
            if (got == 0 && deck.finished) stretch.drain(scratch, want) else got
        } else if (stretchDeck != null && !fading) {
            // Back at the song's own speed: first what the stretcher had read ahead, so nothing is skipped.
            val got = stretch.drain(scratch, want)
            if (got < want) stretchDeck = null
            if (got > 0) got else deck.readAt(scratch, want, if (speed != 1.0) speed else rate)
        } else if (speed != 1.0 && !fading) {
            // Without the key lock: faster is higher, slower is lower, as on a turntable.
            deck.readAt(scratch, want, speed)
        } else {
            stretchDeck = null
            deck.readAt(scratch, want, rate)
        }
        if (fading && following != null) {
            // The song going out: cos²+sin² = 1, so the two together keep the loudness.
            for (frame in 0 until frames) {
                val x = ((fadeDone + frame).toFloat() / fadeLength).coerceIn(0f, 1f)
                val out = cos(x * PI / 2).toFloat() * deck.gain
                mix[frame * 2] = scratch[frame * 2] * out
                mix[frame * 2 + 1] = scratch[frame * 2 + 1] * out
            }
            for (i in frames * 2 until BLOCK * 2) mix[i] = 0f
            val incoming = following.readAt(scratch2, want, 1.0)
            for (frame in 0 until incoming) {
                val x = ((fadeDone + frame).toFloat() / fadeLength).coerceIn(0f, 1f)
                val gain = sin(x * PI / 2).toFloat() * following.gain
                mix[frame * 2] += scratch2[frame * 2] * gain
                mix[frame * 2 + 1] += scratch2[frame * 2 + 1] * gain
            }
            fadeDone += maxOf(frames, incoming)
            mixProgress = (fadeDone.toDouble() / fadeLength).coerceIn(0.0, 1.0)
            if (deck.finished || fadeDone >= fadeLength) takeOver(deck, following)
            return maxOf(frames, incoming)
        }
        for (frame in 0 until frames) {
            mix[frame * 2] = scratch[frame * 2] * deck.gain
            mix[frame * 2 + 1] = scratch[frame * 2 + 1] * deck.gain
        }
        if (frames < BLOCK && deck.finished && (stretchDeck == null || stretch.ahead == 0)) {
            if (following != null && following.isReady) {
                // Gapless: the next song goes on in the same block.
                val more = following.readAt(scratch2, BLOCK - frames, 1.0)
                for (frame in 0 until more) {
                    mix[(frames + frame) * 2] = scratch2[frame * 2] * following.gain
                    mix[(frames + frame) * 2 + 1] = scratch2[frame * 2 + 1] * following.gain
                }
                takeOver(deck, following)
                return frames + more
            }
            if (following == null) {
                playing = false
                events.execute { listener?.ended(deck) }
            }
        }
        return frames
    }

    // AutoMix's filters: per song, a 150 Hz low-pass whose output is taken away to cut the bass,
    // and for the song going out a low-pass with a rising cutoff, taken away as a high-pass sweep.
    // Two values of memory per filter and channel; coefficients worked out per block.
    private val filterState = DoubleArray(3 * 2 * 2)
    private val bass = lowPass(150.0)
    private val sweep = DoubleArray(5)
    private val levelsStart = FloatArray(5)
    private val levelsEnd = FloatArray(5)

    private fun lowPass(frequency: Double, into: DoubleArray = DoubleArray(5)): DoubleArray {
        val w = 2 * PI * frequency / Decoder.RATE
        val alpha = sin(w) / (2 * 0.7071)
        val c = cos(w)
        val a0 = 1 + alpha
        into[0] = (1 - c) / 2 / a0
        into[1] = (1 - c) / a0
        into[2] = (1 - c) / 2 / a0
        into[3] = -2 * c / a0
        into[4] = (1 - alpha) / a0
        return into
    }

    /** One sample through a biquad ([k] coefficients) with its memory at [m] in [filterState]. */
    private fun biquad(k: DoubleArray, m: Int, x: Double): Double {
        val y = k[0] * x + filterState[m]
        filterState[m] = k[1] * x - k[3] * y + filterState[m + 1]
        filterState[m + 1] = k[2] * x - k[4] * y
        return y
    }

    /** One block of an AutoMix mix: both songs at the plan's tempo, levels and filters. */
    private fun renderPlanned(
        deck: Deck, following: Deck, plan: com.onda.seaglass.audio.automix.Transition,
        mix: FloatArray, scratch: FloatArray, scratch2: FloatArray,
    ): Int {
        val p0 = plan.progress(deck.position)
        val outgoingRate = plan.outgoingRate(p0)
        val incomingRate = plan.incomingRate(p0)
        // As much of each as both have: one waiting for the network never leaves a gap in the other.
        val want = minOf(BLOCK, deck.available(outgoingRate), following.available(incomingRate))
        if (want <= 0) return 0
        val outgoing = deck.readAt(scratch, want, outgoingRate)
        val incoming = following.readAt(scratch2, want, incomingRate)
        val frames = maxOf(outgoing, incoming)
        if (frames == 0) return 0
        val p1 = plan.progress(deck.position)
        plan.levels(p0, levelsStart)
        plan.levels(p1, levelsEnd)
        val highPass = levelsEnd[4]
        if (highPass > 0f) lowPass(40.0 * Math.pow(40.0, highPass.toDouble()), sweep)
        for (frame in 0 until frames) {
            val f = (frame + 1).toFloat() / frames
            val outGain = (levelsStart[0] + (levelsEnd[0] - levelsStart[0]) * f) * deck.gain
            val inGain = (levelsStart[1] + (levelsEnd[1] - levelsStart[1]) * f) * following.gain
            val outCut = levelsStart[2] + (levelsEnd[2] - levelsStart[2]) * f
            val inCut = levelsStart[3] + (levelsEnd[3] - levelsStart[3]) * f
            val sweepAmount = levelsStart[4] + (levelsEnd[4] - levelsStart[4]) * f
            for (channel in 0 until 2) {
                val i = frame * 2 + channel
                var outSample = if (frame < outgoing) scratch[i].toDouble() else 0.0
                outSample -= outCut * biquad(bass, channel * 2, outSample)
                if (highPass > 0f) outSample -= sweepAmount * biquad(sweep, 8 + channel * 2, outSample)
                var inSample = if (frame < incoming) scratch2[i].toDouble() else 0.0
                inSample -= inCut * biquad(bass, 4 + channel * 2, inSample)
                mix[i] = (outSample * outGain + inSample * inGain).toFloat()
            }
        }
        mixProgress = p1.coerceIn(0.0, 1.0)
        if (p1 >= 1.0 || deck.finished) {
            // The next song glides back to its own tempo from here (see soloRate).
            if (plan.settleLength > 0) {
                settlePlan = plan
                settleDeck = following
                settleStart = following.position
            }
            takeOver(deck, following)
        }
        return frames
    }

    private fun takeOver(old: Deck, new: Deck) {
        current = new
        nextTransition = null
        next = null
        fading = false
        mixing = false
        mixProgress = -1.0
        events.execute {
            old.close()
            listener?.advanced(new)
        }
    }

    override fun close() {
        closed = true
        thread.join(1_000)
        current?.close()
        next?.close()
        events.shutdown()
    }
}
