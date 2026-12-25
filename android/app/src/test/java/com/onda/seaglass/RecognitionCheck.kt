package com.onda.seaglass

import com.onda.seaglass.recognition.AudioFingerprint
import com.onda.seaglass.recognition.RecognitionApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Recognising a song: the fingerprint's file format against the reference one (Tools/RecognitionCheck), what
 * it finds in sounds made here, and the service's answers. Nothing is sent to the service, except by hand:
 * SEAGLASS_RECOGNITION_PROBE=<16 kHz mono 16-bit raw file> asks it once.
 */
class RecognitionCheck {
    private val reference = File("../../Tools/RecognitionCheck/reference.sig").readBytes()

    /** Reads a fingerprint back into its peaks: written apart from the app's code, from the format. */
    private fun peaks(data: ByteArray): Pair<Int, Map<Int, List<AudioFingerprint.Peak>>> {
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val samples = buffer.getInt(40) - 16_000 * 24 / 100
        val bands = HashMap<Int, List<AudioFingerprint.Peak>>()
        var at = 56
        while (at < data.size) {
            val band = buffer.getInt(at) - 0x60030040
            val size = buffer.getInt(at + 4)
            var from = at + 8
            val end = from + size
            var pass = 0
            val found = ArrayList<AudioFingerprint.Peak>()
            while (from < end) {
                val step = data[from].toInt() and 0xff
                if (step == 0xff) {
                    pass = buffer.getInt(from + 1)
                } else {
                    pass += step
                    found += AudioFingerprint.Peak(pass, buffer.getShort(from + 1).toInt() and 0xffff, buffer.getShort(from + 3).toInt() and 0xffff)
                }
                from += 5
            }
            bands[band] = found
            at += 8 + (size + 3) / 4 * 4
        }
        return samples to bands
    }

    @Test
    fun theReferenceIsWrittenBackByteForByte() {
        val (samples, bands) = peaks(reference)
        assertEquals(12 * 16_000, samples)
        assertArrayEquals(reference, AudioFingerprint.encode((0..3).map { bands[it].orEmpty() }, samples))
    }

    private fun sound(seconds: Double, value: (Double) -> Double) = ShortArray((seconds * 16_000).toInt()) { (value(it / 16_000.0) * 20_000).toInt().toShort() }

    @Test
    fun aNoteIsFoundAtItsPitchAndTime() {
        // Two notes: 440.5 Hz around 1 s and 2000 Hz around 2 s, each swelling and fading.
        fun swell(t: Double, centre: Double) = maxOf(0.0, 1 - abs(t - centre) / 0.3)
        val data = AudioFingerprint.make(sound(3.0) { t -> 0.5 * swell(t, 1.0) * sin(2 * PI * 440.5 * t) + 0.5 * swell(t, 2.0) * sin(2 * PI * 2000 * t) })
        val (samples, bands) = peaks(data)
        assertEquals(48_000, samples)
        fun strongest(band: Int) = bands.getValue(band).maxBy { it.magnitude }
        fun hertz(peak: AudioFingerprint.Peak) = peak.bin * 16_000.0 / 2048 / 64
        // A pass is 8 ms, and looks at the 128 ms from there: its middle is 8 passes on.
        assertEquals(440.5, hertz(strongest(0)), 1.0)
        assertEquals(1.0, (strongest(0).pass + 8) * 0.008, 0.05)
        assertEquals(2000.0, hertz(strongest(2)), 1.0)
        assertEquals(2.0, (strongest(2).pass + 8) * 0.008, 0.05)
    }

    @Test
    fun musicHasAboutAsManyPeaksAsTheReference() {
        val random = java.util.Random(7)
        val notes = List(60) { Triple(random.nextDouble() * 10, 100 + random.nextDouble() * 5000, 0.1 + random.nextDouble() * 0.6) }
        val (_, bands) = peaks(
            AudioFingerprint.make(
                sound(10.0) { t -> notes.sumOf { (start, pitch, length) -> if (t in start..start + length) 0.1 * sin(2 * PI * pitch * t) * sin(PI * (t - start) / length) else 0.0 } + random.nextGaussian() * 0.01 },
            ),
        )
        val count = bands.values.sumOf { it.size }
        assertTrue("$count peaks: neither empty nor swollen", count in 300..1600)
        assertTrue("in order", bands.values.all { band -> band.zipWithNext().all { (a, b) -> a.pass <= b.pass } })
    }

    @Test
    fun silenceHasNoFingerprint() {
        assertNull(AudioFingerprint.of(ShortArray(160_000)))
        assertNull("nor has a moment", AudioFingerprint.of(ShortArray(1000) { 9000 }))
    }

    @Test
    fun theAnswerIsReadAsOnTheIPhone() {
        val song = requireNotNull(RecognitionApi.parse(200, File("../../Tools/RecognitionCheck/fixtures/match.json").readText()))
        assertEquals("Test Song", song.title)
        assertEquals("Test Artist", song.artist)
        assertEquals("only the song's own section", "Test Album", song.album)
        assertEquals("https://is1-ssl.mzstatic.com/image/large.jpg", song.artwork)
        assertEquals("2026", song.released)
        assertEquals("Pop", song.genre)
        assertNull("no match", RecognitionApi.parse(200, """{"matches":[]}"""))
        for ((status, failure) in listOf(401 to "REFUSED", 403 to "REFUSED", 429 to "RATE_LIMITED", 503 to "SERVER", 302 to "INVALID_RESPONSE")) {
            assertEquals(failure, assertThrows(RecognitionApi.Failure::class.java) { RecognitionApi.parse(status, "{}") }.reason.name)
        }
        for (broken in listOf("", "no", "[]", "{}", """{"matches":[{"id":"x"}]}""", """{"matches":[{"id":"x"}],"track":{"title":"A"}}""")) {
            assertThrows(broken, RecognitionApi.Failure::class.java) { RecognitionApi.parse(200, broken) }
        }
        val odd = """{"matches":[{"id":"x"}],"track":{"title":"A","subtitle":"B","images":{"coverart":"http://a.b/c.jpg"},"sections":"?","genres":[]}}"""
        assertNull("only https pictures", RecognitionApi.parse(200, odd)!!.artwork)
    }

    @Test
    fun aSampleIsRecognisedForReal() {
        val file = System.getenv("SEAGLASS_RECOGNITION_PROBE")
        assumeTrue(file != null)
        val bytes = ByteBuffer.wrap(File(file!!).readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val samples = ShortArray(minOf(bytes.remaining(), 160_000)).also(bytes::get)
        val song = kotlinx.coroutines.runBlocking { RecognitionApi.recognize(requireNotNull(AudioFingerprint.of(samples)), samples.size / 16) }
        println("Recognised: ${song?.title} — ${song?.artist}")
        assertTrue(song != null)
    }
}
