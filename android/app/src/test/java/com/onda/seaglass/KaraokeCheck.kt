package com.onda.seaglass

import com.onda.seaglass.playback.karaoke.Fft
import com.onda.seaglass.playback.karaoke.KaraokeModel
import com.onda.seaglass.playback.karaoke.MdxSeparator
import com.onda.seaglass.playback.karaoke.MdxSpectrogram
import com.onda.seaglass.playback.karaoke.Resample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The AI karaoke's sums: the FFT, the model's spectrograms (there and back give the piece again), the
 * sample rate conversion, and the vocal model run by ONNX Runtime as on the phone. The reference uses generated speech and
 * tones so the presence of a voice is known and the check needs no external recording.
 */
class KaraokeCheck {
    @Test
    fun fftMatchesTheDft() {
        for (n in listOf(2048, 6144)) {
            val random = Random(n)
            val re = FloatArray(n) { random.nextFloat() - 0.5f }
            val im = FloatArray(n) { random.nextFloat() - 0.5f }
            val fr = re.copyOf()
            val fi = im.copyOf()
            Fft(n).transform(fr, fi)
            var worst = 0.0
            for (k in listOf(0, 1, 7, n / 3, n / 2, n - 1)) {
                var sr = 0.0
                var si = 0.0
                for (t in 0 until n) {
                    val angle = -2 * PI * k.toLong() * t / n
                    sr += re[t] * cos(angle) - im[t] * sin(angle)
                    si += re[t] * sin(angle) + im[t] * cos(angle)
                }
                worst = maxOf(worst, abs(sr - fr[k]), abs(si - fi[k]))
            }
            println("FFT $n: within ${"%.1e".format(worst)} of the DFT")
            assertTrue(worst < 2e-3)
            // And back: the inverse (divided by n) gives the input again.
            Fft(n).transform(fr, fi, inverse = true)
            for (t in 0 until n) assertEquals(re[t].toDouble(), fr[t] / n.toDouble(), 1e-4)
        }
    }

    @Test
    fun spectrogramGoesThereAndBack() {
        // A piece of tones and noise below 20 kHz: the model's spectrogram of it, inverted, is the piece.
        val count = MdxSpectrogram.MAX_PIECE
        val random = Random(1)
        val samples = FloatArray(count * 2) {
            val t = (it / 2).toDouble() / MdxSpectrogram.SAMPLE_RATE
            (0.3 * sin(2 * PI * 440 * t) + 0.2 * sin(2 * PI * 3170 * t + it % 2) + 0.05 * (random.nextDouble() - 0.5)).toFloat()
        }
        val spectrogram = MdxSpectrogram()
        val values = FloatArray(MdxSpectrogram.SIZE)
        spectrogram.analyze(samples, 0, 2, count, 0, values)
        spectrogram.analyze(samples, 1, 2, count, 1, values)
        val left = spectrogram.synthesize(values, 0, count)
        val right = spectrogram.synthesize(values, 1, count)
        var worst = 0.0
        for (i in 0 until count) worst = maxOf(worst, abs(left[i] - samples[i * 2]).toDouble(), abs(right[i] - samples[i * 2 + 1]).toDouble())
        println("Spectrogram there and back: within ${"%.1e".format(worst)}")
        assertTrue(worst < 0.01)
    }

    @Test
    fun resamplingKeepsTheSound() {
        fun tone(rate: Int, seconds: Double) = FloatArray((seconds * rate).toInt() * 2) {
            val t = (it / 2).toDouble() / rate
            (0.5 * sin(2 * PI * 1000 * t) + 0.25 * sin(2 * PI * 9000 * t)).toFloat()
        }
        val source = tone(48_000, 1.0)
        val down = Resample.stereo(source, 48_000, 44_100)
        val expected = tone(44_100, 1.0)
        val back = Resample.stereo(down, 44_100, 48_000)
        var worstDown = 0.0
        var worstBack = 0.0
        // Away from the edges, where the filter runs out of samples.
        for (i in 200 until down.size / 2 - 200) worstDown = maxOf(worstDown, abs(down[i * 2] - expected[i * 2]).toDouble())
        for (i in 200 until back.size / 2 - 200) worstBack = maxOf(worstBack, abs(back[i * 2] - source[i * 2]).toDouble())
        println("48 → 44.1 kHz within ${"%.1f".format(20 * log10(worstDown / 0.75))} dB, and back within ${"%.1f".format(20 * log10(worstBack / 0.75))} dB")
        assertTrue(worstDown < 0.0075 && worstBack < 0.0075)
    }

    // The real model.

    private fun model(): File? {
        System.getenv("KARAOKE_MODEL")?.let { path -> File(path).takeIf { it.exists() }?.let { return it } }
        val file = File(System.getProperty("java.io.tmpdir"), "seaglass-karaoke/${KaraokeModel.FILE_NAME}")
        if (file.length() != KaraokeModel.SIZE) {
            file.parentFile?.mkdirs()
            runCatching { URI(KaraokeModel.URL).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } } }
                .onFailure { println("Model download failed: $it") }
        }
        if (!file.exists()) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals("the model's checksum", KaraokeModel.SHA256, digest)
        return file
    }

    private fun ffmpeg(): Boolean = runCatching { ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 }.getOrDefault(false)

    private fun speech(count: Int): FloatArray {
        val phrase = "The voice in this test was generated locally. A clear sound comes through while the beat stays in the background."
        val process = ProcessBuilder(
            "ffmpeg", "-v", "error", "-f", "lavfi", "-i", "flite=text=$phrase:voice=slt",
            "-ar", "${MdxSpectrogram.SAMPLE_RATE}", "-ac", "1", "-t", "6", "-f", "f32le", "-",
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val bytes = process.inputStream.use { it.readBytes() }
        assertEquals("ffmpeg speech synthesis failed", 0, process.waitFor())
        val floats = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        assertTrue("speech synthesis returned no sound", floats.remaining() > 0)
        return FloatArray(count).also { floats.get(it, 0, minOf(count, floats.remaining())) }
    }

    private fun rms(samples: FloatArray): Double = sqrt(samples.sumOf { it.toDouble() * it } / samples.size)

    @Test
    fun separatesSpeechFromTones() {
        assumeTrue("ffmpeg not installed", ffmpeg())
        val modelFile = model()
        assumeTrue("model not available", modelFile != null)
        val count = MdxSpectrogram.MAX_PIECE
        val voice = speech(count)
        val speechLevel = rms(voice)
        assertTrue("speech is silent", speechLevel > 0.01)
        val rate = MdxSpectrogram.SAMPLE_RATE.toDouble()
        val bed = FloatArray(count) { frame ->
            val t = frame / rate
            ((sin(2 * PI * 130.8 * t) + sin(2 * PI * 164.8 * t) + sin(2 * PI * 196.0 * t)) / 3).toFloat()
        }
        val random = Random(7)
        val noise = FloatArray(count) { random.nextFloat() * 0.02f - 0.01f }

        MdxSeparator(modelFile!!, Runtime.getRuntime().availableProcessors().coerceAtMost(4)).use { separator ->
            for (voiced in listOf(false, true)) {
                val piece = FloatArray(count * 2) { sample ->
                    val frame = sample / 2
                    val vocal = if (voiced) (voice[frame] * (0.25 / speechLevel)).toFloat() else 0f
                    val backing = if (sample % 2 == 0) 0.20f * bed[frame] + noise[frame] else 0.15f * bed[frame] - noise[frame]
                    vocal + backing
                }
                val vocals = separator.vocals(piece, 0, count)
                val share = rms(vocals) / rms(piece)
                println("Speech=$voiced: extracted voice at ${"%.1f".format(20 * log10(share))} dB of the mix")
                if (voiced) {
                    assertTrue("voice not found over the tones", share > 0.25)
                    val remaining = FloatArray(piece.size) { piece[it] - vocals[it] }
                    assertTrue("subtracting the voice didn't reduce the energy", rms(remaining) < rms(piece))
                    val dot = voice.indices.sumOf { voice[it].toDouble() * vocals[it * 2] }
                    val alignment = dot / sqrt(voice.sumOf { it.toDouble() * it } *
                        voice.indices.sumOf { vocals[it * 2].toDouble() * vocals[it * 2] })
                    assertTrue("separated stem doesn't match the speech", alignment > 0.8)
                } else {
                    assertTrue("voice detected in the tones alone", share < 0.12)
                }
            }
        }
    }
}
