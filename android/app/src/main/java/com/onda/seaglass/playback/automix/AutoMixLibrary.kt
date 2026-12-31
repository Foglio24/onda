package com.onda.seaglass.playback.automix

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.MixFeatures
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.SongEnd
import com.onda.seaglass.data.Streams
import com.onda.seaglass.playback.audioDataSourceFactory
import com.onda.seaglass.playback.streamUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

private const val WINDOW = 60.0
private const val MIN_LENGTH = 30.0
private const val LENGTH_LIMIT = 15 * 60.0
/** The container's duration and decoded timestamps can differ a little at codec boundaries. */
private const val WINDOW_TOLERANCE = 1.0

/** Whether the decoder delivered the requested time range as well as enough samples within it. */
internal fun coversAudioWindow(
    from: Double, seconds: Double, first: Double, end: Double, sampledSeconds: Double,
): Boolean = (first - from) in -WINDOW_TOLERANCE..WINDOW_TOLERANCE &&
    end >= from + seconds - WINDOW_TOLERANCE && sampledSeconds >= seconds - WINDOW_TOLERANCE

/** A song's two ends as AutoMix needs them: its first and last minute. */
data class SongAnalysis(val videoId: String, val duration: Double, val head: WindowAnalysis, val tail: WindowAnalysis) {
    /** Whether the key was looked for: not in analyses made before 0.21. */
    val hasNotes: Boolean get() = head.chroma.isNotEmpty() || tail.chroma.isNotEmpty()
    /** What "Ordina per il mix" and Modalità serata put songs in order by. */
    val features: MixFeatures by lazy { MixFeatures.of(listOf(head, tail).map { SongEnd(it.tempo, if (it.hasBeat) it.gridFit else 0.0, it.energy, it.chroma) }) }

    fun toJson(): JSONObject = JSONObject()
        .put("version", VERSION).put("videoId", videoId).put("duration", duration)
        .put("head", head.toJson()).put("tail", tail.toJson())

    companion object {
        // 2: steady songs' beats on a straight grid. 3: the grid checked against the onsets and
        // placed on the bass, with how sure each beat is (analyses made before are made again).
        const val VERSION = 3

        fun fromJson(json: JSONObject): SongAnalysis? = runCatching {
            if (json.getInt("version") != VERSION) return null
            SongAnalysis(
                json.getString("videoId"), json.getDouble("duration"),
                WindowAnalysis.fromJson(json.getJSONObject("head")), WindowAnalysis.fromJson(json.getJSONObject("tail")),
            ).takeIf { analysis ->
                val length = analysis.duration
                if (length !in MIN_LENGTH..LENGTH_LIMIT) return@takeIf false
                val seconds = minOf(WINDOW, length)
                fun covers(window: WindowAnalysis, from: Double) =
                    coversAudioWindow(from, seconds, window.start, window.end, window.end - window.start)
                covers(analysis.head, 0.0) && covers(analysis.tail, length - seconds)
            }
        }.getOrNull()
    }
}

/**
 * AutoMix's analyses, made once per song and kept on disk. The song's audio is read through the
 * player's own data source (from the phone when downloaded, otherwise the same YouTube rendition the
 * player streams, so the beats fall where the player plays them), decoded with MediaCodec only
 * around its first and last minute.
 */
@OptIn(UnstableApi::class)
object AutoMixLibrary {
    private const val TAG = "AutoMix"
    /** How many songs' analyses stay, a few kilobytes each. */
    private const val KEPT = 5_000
    /** Legacy .audio files could have been kept after a premature end of the stream. */
    private const val AUDIO_CACHE_VERSION = 2

    internal data class AnalyzedEnd(val duration: Double, val window: WindowAnalysis)

    private data class Ends(val duration: Double, val head: WindowAnalysis?, val tail: WindowAnalysis?) {
        fun complete(id: String): SongAnalysis? = if (head != null && tail != null) SongAnalysis(id, duration, head, tail) else null
    }

    private lateinit var folder: File
    private val memory = ConcurrentHashMap<String, SongAnalysis>()
    // The following transition can finish the next song's analysis without decoding its head again.
    private val partial = Collections.synchronizedMap(object : LinkedHashMap<String, Ends>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ends>?) = size > 32
    })
    private val locks = ConcurrentHashMap<String, Mutex>()

    fun init(context: Context) {
        folder = File(context.cacheDir, "automix").apply { mkdirs() }
        // Mixes are made for the songs about to play: none from before is any use.
        folder.listFiles { f -> f.name.startsWith("mix-") || f.name.endsWith(".part") }?.forEach { it.delete() }
    }

    fun known(videoId: String): SongAnalysis? =
        if (!isVideoId(videoId)) null else memory[videoId] ?: load(videoId)?.also { memory[videoId] = it }

    private fun load(videoId: String): SongAnalysis? =
        runCatching {
            val file = File(folder, "$videoId.json")
            // (Used again: see `prune`.)
            SongAnalysis.fromJson(JSONObject(file.readText()))?.also { file.setLastModified(System.currentTimeMillis()) }
        }.getOrNull()

    /** Only the end the next transition uses. A full cached analysis can supply either end. */
    internal suspend fun window(videoId: String, tail: Boolean): AnalyzedEnd? {
        val ends = analyzeStream(videoId, head = !tail, tail = tail) ?: return null
        val window = (if (tail) ends.tail else ends.head) ?: return null
        return AnalyzedEnd(ends.duration, window)
    }

    /** The song's two ends, made now unless they were before; null when they can't be. */
    suspend fun analysis(videoId: String): SongAnalysis? =
        analyzeStream(videoId, head = true, tail = true)?.complete(videoId)

    private suspend fun analyzeStream(videoId: String, head: Boolean, tail: Boolean): Ends? {
        if (!isVideoId(videoId)) return null
        return withContext(Dispatchers.IO) {
            locks.getOrPut(videoId) { Mutex() }.withLock {
                known(videoId)?.let { return@withLock Ends(it.duration, it.head, it.tail) }
                val previous = partial[videoId]
                if (previous != null && (!head || previous.head != null) && (!tail || previous.tail != null)) {
                    return@withLock previous
                }
                try {
                    val file = audio(videoId)
                    val ends = try {
                        analyze(videoId, file, head, tail, previous)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        // This copy could be unreadable even if the transfer had the expected length.
                        file.delete()
                        partial.remove(videoId)
                        throw failure
                    }
                    currentCoroutineContext().ensureActive()
                    if (ends != null) {
                        val complete = ends.complete(videoId)
                        if (complete != null) keep(complete) else partial[videoId] = ends
                    }
                    ends
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w(TAG, "Analysis of $videoId failed", failure)
                    null
                }
            }
        }
    }

    /**
     * What is known of a song to put it in order: from the analysis kept, or made now from its download. Nothing is ever
     * asked of the network here (a whole queue would be downloaded): null for a song that is neither.
     */
    suspend fun features(videoId: String): MixFeatures? {
        if (!isVideoId(videoId)) return null
        val before = known(videoId)
        if (before?.hasNotes == true || !Downloads.isComplete(videoId)) return before?.features
        val made = locks.getOrPut(videoId) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                // Its own copy, thrown away after: the audio kept for the mixes stays that of the songs about to play.
                val copy = File(folder, "$videoId.own.part")
                try {
                    fetch(videoId, copy)
                    analyze(videoId, copy, head = true, tail = true)?.complete(videoId)?.also { keep(it) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w(TAG, "Analysis of the download of $videoId failed", failure)
                    null
                } finally {
                    copy.delete()
                }
            }
        }
        return (made ?: before)?.features
    }

    private fun keep(analysis: SongAnalysis) {
        memory[analysis.videoId] = analysis
        partial.remove(analysis.videoId)
        runCatching { File(folder, "${analysis.videoId}.json").writeText(analysis.toJson().toString()) }
        prune()
    }

    /**
     * The [plan]'s mix between two songs, rendered into a file (see [MixRenderer]) with each song at
     * the volume [gainOf] gives it; null when it can't be made.
     */
    suspend fun render(plan: TransitionPlan, outgoingId: String, incomingId: String, gainOf: (String) -> Float): MixInfo? {
        if (!isVideoId(outgoingId) || !isVideoId(incomingId)) return null
        return withContext(Dispatchers.IO) {
            try {
                val context = currentCoroutineContext()
                val started = SystemClock.elapsedRealtime()
                val outgoingFile = locks.getOrPut(outgoingId) { Mutex() }.withLock { audio(outgoingId) }
                val incomingFile = locks.getOrPut(incomingId) { Mutex() }.withLock { audio(incomingId) }
                // When normalizing, the file and either player need the same gain at handovers.
                if (Prefs.normalizeVolume.value) {
                    for (id in setOf(outgoingId, incomingId)) {
                        // An offline player uses the saved loudness, or its normal fallback.
                        if (Streams.loudness(id) != null || Downloads.isComplete(id)) continue
                        try {
                            Streams.resolve(id)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // The normal player uses the same gain fallback while loudness is unknown.
                        }
                    }
                }
                val from = maxOf(0.0, plan.outStart - MixRenderer.BEFORE)
                val outgoing = PcmDecoder.stereo(outgoingFile, from, plan.outEnd - from + 0.2, context::ensureActive)
                val incomingSeconds = (plan.outEnd - plan.outStart + MixRenderer.AFTER) * plan.incomingRate + 0.5
                val incoming = PcmDecoder.stereo(incomingFile, plan.inStart, incomingSeconds, context::ensureActive)
                val mix = withContext(Dispatchers.Default) {
                    MixRenderer.render(plan, outgoing, incoming, gainOf(outgoingId), gainOf(incomingId), context::ensureActive)
                }
                context.ensureActive()
                val file = File(folder, "mix-${System.currentTimeMillis()}.wav")
                val info = mix.write(file)
                pruneMixes(keep = file)
                Log.i(TAG, "Mix $outgoingId → $incomingId rendered in ${SystemClock.elapsedRealtime() - started} ms: " +
                    "${"%.1f".format(info.length)} s, the next song at ${"%.2f".format(info.incomingAt)} s")
                info
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "Mix of $outgoingId → $incomingId failed", failure)
                null
            }
        }
    }

    private suspend fun analyze(
        videoId: String, file: File, head: Boolean, tail: Boolean, previous: Ends? = null,
    ): Ends? {
        val duration = durationOf(file) ?: throw IOException("The audio has no duration")
        // Hour-long mixes and very short tracks aren't analysed.
        if (duration !in MIN_LENGTH..LENGTH_LIMIT) return null
        val cached = previous?.takeIf { it.duration == duration }
        val seconds = minOf(WINDOW, duration)
        val tailStart = duration - seconds
        suspend fun end(from: Double): WindowAnalysis = withContext(Dispatchers.Default) {
            val context = currentCoroutineContext()
            Analyzer.analyze(decode(file, from, seconds), from, context::ensureActive).also {
                Log.i(TAG, "$videoId at ${"%.1f".format(from)} s: ${"%.1f".format(it.tempo)} BPM, confidence ${"%.2f".format(it.confidence)}")
            }
        }
        if (tailStart == 0.0) {
            val only = cached?.head ?: cached?.tail ?: end(0.0)
            return Ends(duration, only, only)
        }
        val first = cached?.head ?: if (head) end(0.0) else null
        val last = cached?.tail ?: if (tail) end(tailStart) else null
        return Ends(duration, first, last)
    }

    /** The song's audio file, as the player plays it (for the karaoke too); null for what isn't a YouTube song. */
    suspend fun songAudio(videoId: String): File? {
        if (!isVideoId(videoId)) return null
        return withContext(Dispatchers.IO) { locks.getOrPut(videoId) { Mutex() }.withLock { audio(videoId) } }
    }

    /**
     * The song's audio, as the player plays it: kept for the newest few songs (the mix is made from
     * it), otherwise read again. Call with the song's lock held.
     */
    private suspend fun audio(videoId: String): File {
        val file = File(folder, "$videoId-v$AUDIO_CACHE_VERSION.audio")
        if (file.length() > 0) {
            file.setLastModified(System.currentTimeMillis())
            return file
        }
        val part = File(folder, "$videoId-v$AUDIO_CACHE_VERSION.part")
        try {
            fetch(videoId, part)
            currentCoroutineContext().ensureActive()
            if (!part.renameTo(file)) error("Couldn't keep the audio of $videoId")
        } finally {
            part.delete()
        }
        // The newest four songs' audio stays.
        folder.listFiles { f -> f.name.endsWith(".audio") }
            ?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
        return file
    }

    /** The newest two mixes stay: the one playing and the next. */
    private fun pruneMixes(keep: File) {
        folder.listFiles { f -> f.name.startsWith("mix-") && f != keep }
            ?.sortedByDescending { it.lastModified() }?.drop(1)?.forEach { it.delete() }
    }

    /** A YouTube video ID: these name files here, so nothing else is let through. */
    private fun isVideoId(id: String) = id.length == 11 && id.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }

    /** The whole file, through the player's data source (1 MB ranges, or the phone's copy). */
    private suspend fun fetch(videoId: String, file: File) =
        copyAudio(audioDataSourceFactory().createDataSource(), DataSpec(streamUri(videoId)), file)

    private fun durationOf(file: File): Double? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            val format = extractor.getTrackFormat(track)
            if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1_000_000.0 else null
        } finally {
            extractor.release()
        }
    }

    /** [seconds] of the file from [from], as mono samples at the analyser's rate. */
    private suspend fun decode(file: File, from: Double, seconds: Double): FloatArray {
        val context = currentCoroutineContext()
        val out = Resampler(Analyzer.SAMPLE_RATE, (seconds * Analyzer.SAMPLE_RATE).toInt() + 1)
        var first = Double.NaN
        var end = Double.NaN
        PcmDecoder.decode(file, from, seconds, context::ensureActive) { time, samples, offset, channels, rate ->
            if (first.isNaN()) first = time
            end = time + 1.0 / rate
            var sum = 0f
            for (c in 0 until channels) sum += samples[offset + c]
            out.add(sum / channels / 32768f, rate)
        }
        val samples = out.samples()
        if (!coversAudioWindow(from, seconds, first, end, samples.size.toDouble() / Analyzer.SAMPLE_RATE)) {
            throw EOFException("Audio did not cover the analysis window at $from s for $seconds s")
        }
        return samples
    }

    /** Keeps the analyses used last: many more than a playlist put in order has songs, or each visit would make them again. */
    private fun prune() {
        val files = folder.listFiles { f -> f.name.endsWith(".json") } ?: return
        if (files.size <= KEPT) return
        // (The dates read once: they change while others are read.)
        files.map { it to it.lastModified() }.sortedBy { it.second }.take(files.size - KEPT).forEach { it.first.delete() }
    }

    /** Averages samples down to the analyser's rate (a box filter is enough for finding beats). */
    private class Resampler(private val target: Int, expected: Int) {
        private var data = FloatArray(expected)
        private var size = 0
        private var position = 0.0
        private var sum = 0f
        private var count = 0

        fun add(sample: Float, rate: Int) {
            sum += sample
            count++
            position += target.toDouble() / rate
            if (position >= 1) {
                position -= 1
                if (size == data.size) data = data.copyOf(size * 2)
                data[size++] = sum / count
                sum = 0f
                count = 0
            }
        }

        fun samples(): FloatArray = data.copyOf(size)
    }
}

/** Writes an analysis copy to a temporary file. The caller promotes it only after this succeeds. */
@OptIn(UnstableApi::class)
internal suspend fun copyAudio(source: DataSource, spec: DataSpec, file: File) {
    val context = currentCoroutineContext()
    try {
        // The resolver can be waiting in runBlocking inside open(), before the first read.
        runInterruptible {
            context.ensureActive()
            val expected = source.open(spec)
            var copied = 0L
            file.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    context.ensureActive()
                    val read = source.read(buffer, 0, buffer.size)
                    if (read == C.RESULT_END_OF_INPUT) break
                    if (read <= 0) throw IOException("The audio transfer stopped making progress")
                    out.write(buffer, 0, read)
                    copied += read
                }
            }
            context.ensureActive()
            if (copied == 0L || expected != C.LENGTH_UNSET.toLong() && copied != expected) {
                throw EOFException("Incomplete audio copy: read $copied bytes, expected $expected")
            }
        }
    } finally {
        source.close()
    }
}
