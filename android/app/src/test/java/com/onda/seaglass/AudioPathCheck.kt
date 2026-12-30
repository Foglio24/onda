package com.onda.seaglass

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.ProgressiveDownloader
import com.onda.seaglass.playback.audioDataSourceFactory
import com.onda.seaglass.playback.streamUri
import com.onda.seaglass.playback.youTubeDataSourceFactory
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.Random

/** An upstream that fails if it is ever opened. */
@UnstableApi
private object NoNetwork : DataSource {
    override fun addTransferListener(transferListener: TransferListener) = Unit
    override fun open(dataSpec: DataSpec): Long = throw AssertionError("network used for a downloaded song")
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = throw AssertionError("network used")
    override fun getUri(): Uri? = null
    override fun close() = Unit
}

/** Checks the real Media3 range and cache path with an in-process server response and generated PCM. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AudioPathCheck {
    private val videoId = "fixture0001"
    private val chunk = 1 shl 20
    private val audio = wav()
    private val url = "https://fixture.googlevideo.com/audio?clen=${audio.size}"
    private val requests = mutableListOf<IntRange>()

    private fun wav(): ByteArray {
        val sampleBytes = ByteArray(chunk * 2 + 4096).also { Random(23L).nextBytes(it) }
        return ByteBuffer.allocate(44 + sampleBytes.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(capacity() - 8)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1) // PCM
            putShort(1) // mono
            putInt(44_100)
            putInt(88_200)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(sampleBytes.size)
            put(sampleBytes)
        }.array()
    }

    private fun sourceFactory(): DataSource.Factory {
        // The interceptor answers every request itself, before DNS or a connection can be attempted.
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals(url, request.url.toString())
            val header = checkNotNull(request.header("Range"))
            val start = header.substringAfter("bytes=").substringBefore('-').toInt()
            val end = header.substringAfter('-').toIntOrNull() ?: audio.lastIndex
            assertTrue("out of range: $header", start in audio.indices && end in start..audio.lastIndex)
            requests += start..end
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
                .header("Content-Range", "bytes $start-$end/${audio.size}")
                .body(audio.copyOfRange(start, end + 1).toResponseBody("audio/wav".toMediaType()))
                .build()
        }.build()
        return youTubeDataSourceFactory(client, resolveUrl = { id, _ ->
            assertEquals(videoId, id)
            url
        }) { null }
    }

    private fun spec(position: Int = 0): DataSpec =
        DataSpec.Builder().setUri(streamUri(videoId)).setPosition(position.toLong()).build()

    private fun read(source: DataSource, dataSpec: DataSpec, length: Int): ByteArray = try {
        assertEquals(length.toLong(), source.open(dataSpec))
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = source.read(buffer, 0, buffer.size)
            if (count == C.RESULT_END_OF_INPUT) break
            assertTrue("the read didn't advance", count > 0)
            out.write(buffer, 0, count)
        }
        out.toByteArray()
    } finally {
        source.close()
    }

    @Test
    fun readsWholeSongInRanges() {
        val source = audioDataSourceFactory(sourceFactory()).createDataSource()
        assertArrayEquals(audio, read(source, spec(), audio.size))
        assertEquals(listOf(0 until chunk, chunk until 2 * chunk, 2 * chunk until audio.size), requests)

        // Seek to a point where the remainder still spans more than one HTTP range.
        val middle = chunk - 60
        requests.clear()
        assertArrayEquals(audio.copyOfRange(middle, audio.size), read(source, spec(middle), audio.size - middle))
        assertEquals(listOf(middle until middle + chunk, middle + chunk until audio.size), requests)
    }

    @Test
    fun downloadsAndPlaysOffline() {
        val context = RuntimeEnvironment.getApplication()
        val folder = Files.createTempDirectory(context.cacheDir.toPath(), "download-check").toFile()
        val cache = SimpleCache(folder, NoOpCacheEvictor(), StandaloneDatabaseProvider(context))
        try {
            val writing = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(sourceFactory())
            val item = MediaItem.Builder().setUri(streamUri(videoId)).setCustomCacheKey(videoId).build()
            ProgressiveDownloader(item, writing).download(null)
            assertEquals(audio.size.toLong(), cache.getCachedBytes(videoId, 0, C.LENGTH_UNSET.toLong()))
            assertEquals(listOf(0 until chunk, chunk until 2 * chunk, 2 * chunk until audio.size), requests)

            // Read back from the cache alone: the upstream fails if anything is missing.
            val reading = CacheDataSource.Factory().setCache(cache)
                .setCacheKeyFactory { spec -> spec.key ?: requireNotNull(spec.uri.host) }
                .setCacheWriteDataSinkFactory(null)
                .setUpstreamDataSourceFactory { NoNetwork }
                .createDataSource()
            assertArrayEquals(audio, read(reading, spec(), audio.size))
        } finally {
            cache.release()
            folder.deleteRecursively()
        }
    }
}
