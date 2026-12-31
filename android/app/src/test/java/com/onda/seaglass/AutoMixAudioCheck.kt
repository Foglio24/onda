package com.onda.seaglass

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.onda.seaglass.playback.automix.AutoMixLibrary
import com.onda.seaglass.playback.automix.SongAnalysis
import com.onda.seaglass.playback.automix.WindowAnalysis
import com.onda.seaglass.playback.automix.copyAudio
import com.onda.seaglass.playback.automix.coversAudioWindow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.EOFException
import java.io.File

/** Analysis copies must not survive truncated reads or be used with incomplete decode windows. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoMixAudioCheck {
    @get:Rule
    val tmp = TemporaryFolder()

    private val spec = DataSpec(Uri.parse("seaglass://fixture0001"))
    private val bytes = ByteArray(150_000) { (it % 251).toByte() }

    private class ByteSource(
        private val bytes: ByteArray,
        private val reportedLength: Long,
        private val onRead: () -> Unit = {},
        private val onOpen: () -> Unit = {},
    ) : DataSource {
        private var position = 0
        var reads = 0
            private set
        var closed = false
            private set

        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun open(dataSpec: DataSpec): Long {
            onOpen()
            return reportedLength
        }
        override fun getUri(): Uri? = null

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            reads++
            onRead()
            if (position == bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, bytes.size - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun rejectsPrematureEofAndClosesTheStream() {
        val source = ByteSource(bytes, bytes.size.toLong() + 1_000)
        assertThrows(EOFException::class.java) {
            runBlocking { copyAudio(source, spec, tmp.newFile()) }
        }
        assertTrue(source.closed)
    }

    @Test
    fun acceptsCompleteReadsAndRejectsAnEmptyUnspecifiedLength() {
        val unknownLength = C.LENGTH_UNSET.toLong()
        for (length in listOf(bytes.size.toLong(), unknownLength)) {
            val file = tmp.newFile()
            val source = ByteSource(bytes, length)
            runBlocking { copyAudio(source, spec, file) }
            assertArrayEquals(bytes, file.readBytes())
            assertTrue(source.closed)
        }
        val empty = ByteSource(ByteArray(0), unknownLength)
        assertThrows(EOFException::class.java) {
            runBlocking { copyAudio(empty, spec, tmp.newFile()) }
        }
        assertTrue(empty.closed)
    }

    @Test
    fun cancelsBetweenReadsAndClosesTheStream() {
        lateinit var source: ByteSource
        runBlocking {
            val copying = launch {
                val job = coroutineContext.job
                source = ByteSource(bytes, bytes.size.toLong(), onRead = { job.cancel() })
                copyAudio(source, spec, tmp.newFile())
            }
            copying.join()
            assertTrue(copying.isCancelled)
        }
        assertEquals(1, source.reads)
        assertTrue(source.closed)
    }

    @Test
    fun cancelsEvenWhileTheAudioSourceIsOpening() = runBlocking {
        val opening = CompletableDeferred<Unit>()
        val source = ByteSource(bytes, bytes.size.toLong(), onOpen = {
            opening.complete(Unit)
            Thread.sleep(8_000)
        })
        val copying = launch(Dispatchers.IO) { copyAudio(source, spec, tmp.newFile()) }
        withTimeout(3_000) {
            opening.await()
            copying.cancelAndJoin()
        }
        assertTrue(source.closed)
        assertEquals(0, source.reads)
    }

    @Test
    fun acceptsCodecPaddingButRejectsMissingSamplesOrTimestamps() {
        assertTrue(coversAudioWindow(120.0, 60.0, 120.02, 179.94, 59.92))
        assertFalse(coversAudioWindow(120.0, 60.0, 120.0, 149.0, 29.0))
        assertFalse(coversAudioWindow(120.0, 60.0, 120.0, 180.0, 10.0))
        assertFalse(coversAudioWindow(120.0, 60.0, 142.0, 180.0, 60.0))
        assertFalse(coversAudioWindow(120.0, 60.0, Double.NaN, Double.NaN, 0.0))
    }

    @Test
    fun unreadableAnalysisCopyIsDiscarded() {
        val context = RuntimeEnvironment.getApplication()
        AutoMixLibrary.init(context)
        val audio = File(context.cacheDir, "automix")
        val id = "fixture0003"
        // A transfer with no declared length can produce a nonempty file that the decoder cannot use.
        val current = File(audio, "$id-v2.audio").apply { writeBytes(bytes) }
        val legacy = File(audio, "$id.audio").apply { writeBytes(bytes) }

        assertNull(runBlocking { AutoMixLibrary.analysis(id) })
        assertFalse(current.exists())
        assertArrayEquals(bytes, legacy.readBytes())
    }

    @Test
    fun keepsCompleteSavedAnalysesAndRejectsShortWindows() {
        fun window(from: Double, end: Double) = WindowAnalysis(
            start = from, end = end, tempo = 0.0, beats = emptyList(), downbeats = emptyList(),
            confidence = 0.0, soundStart = from, soundEnd = end, energy = emptyList(),
        )
        val full = SongAnalysis("fixture0001", 180.0, window(0.0, 60.0), window(120.0, 180.0))
        assertEquals(full, SongAnalysis.fromJson(full.toJson()))
        assertNull(SongAnalysis.fromJson(full.copy(tail = window(120.0, 121.0)).toJson()))
        assertNull(SongAnalysis.fromJson(full.copy(head = window(0.0, 20.0)).toJson()))
        val short = SongAnalysis("fixture0002", 40.0, window(0.0, 40.0), window(0.0, 40.0))
        assertEquals(short, SongAnalysis.fromJson(short.toJson()))
    }

    @Test
    fun servesEitherEndFromAnExistingAnalysisWithoutOpeningAudio() {
        val context = RuntimeEnvironment.getApplication()
        AutoMixLibrary.init(context)
        val head = WindowAnalysis(0.0, 60.0, 124.0, emptyList(), emptyList(), 0.9, 0.0, 60.0, emptyList())
        val tail = head.copy(start = 120.0, end = 180.0, soundStart = 120.0, soundEnd = 180.0, tempo = 128.0)
        val full = SongAnalysis("fixture0009", 180.0, head, tail)
        File(context.cacheDir, "automix/${full.videoId}.json").writeText(full.toJson().toString())

        assertEquals(head, runBlocking { AutoMixLibrary.window(full.videoId, tail = false)?.window })
        assertEquals(tail, runBlocking { AutoMixLibrary.window(full.videoId, tail = true)?.window })
    }
}
