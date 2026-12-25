package com.onda.seaglass.recognition

import com.onda.seaglass.playback.karaoke.Fft
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * The fingerprint of a few seconds of music: where in time and pitch its strongest sounds are. The iPhone
 * asks Apple's ShazamKit for it; here it is worked out by our own code, on the phone, and it is all that is
 * sent to recognise a song (see [RecognitionApi]): the sound can't be made again from it.
 *
 * The file's format is read off the public example in Tools/RecognitionCheck/reference.sig (from ShazamIO,
 * MIT): a header, then for each of four bands of pitch its peaks, five bytes each: how many passes after the
 * one before (a pass every 8 ms), how loud (1024 for each doubling of the energy) and where (64ths of an FFT
 * bin). Which sounds are peaks is a rule of our own: the loudest ones of the notes and the moments around
 * them, about as many as the example has.
 */
object AudioFingerprint {
    const val SAMPLE_RATE = 16_000
    /** One sound that stands out: its pass, how loud it is, its pitch in 64ths of a bin. */
    data class Peak(val pass: Int, val magnitude: Int, val bin: Int)

    private const val WINDOW = 2048
    private const val STEP = 128
    /** The bands' ends, in hertz. */
    private val BANDS = listOf(250, 520, 1450, 3500, 5500)
    /** A peak is the loudest of this many bins and passes on each side. */
    private const val NEAR_BINS = 10
    private const val NEAR_PASSES = 18
    private const val LAST_BIN = 5500 * WINDOW / SAMPLE_RATE + NEAR_BINS + 1
    /** Below this energy a bin is silence. */
    private const val FLOOR = 1.0 / 64

    /** [samples] (16 kHz, mono) as a fingerprint; null when there is nothing in them to recognise. */
    fun of(samples: ShortArray): ByteArray? {
        val bands = peaks(samples)
        return if (bands.sumOf { it.size } < 10) null else encode(bands, samples.size)
    }

    internal fun make(samples: ShortArray): ByteArray = encode(peaks(samples), samples.size)

    private fun peaks(samples: ShortArray): List<List<Peak>> {
        val bands = List(BANDS.size - 1) { ArrayList<Peak>() }
        val passes = (samples.size - WINDOW) / STEP + 1
        if (samples.size < WINDOW) return bands
        val levels = Array(passes) { FloatArray(LAST_BIN + 1) }
        val fft = Fft(WINDOW)
        val window = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * (it + 1) / (WINDOW + 1))).toFloat() }
        val re = FloatArray(WINDOW)
        val im = FloatArray(WINDOW)
        for (pass in 0 until passes) {
            val from = pass * STEP
            for (i in 0 until WINDOW) {
                re[i] = samples[from + i] * window[i]
                im[i] = 0f
            }
            fft.transform(re, im)
            val row = levels[pass]
            for (bin in 0..LAST_BIN) {
                val energy = (re[bin].toDouble() * re[bin] + im[bin].toDouble() * im[bin]) / (1 shl 17)
                row[bin] = (ln(maxOf(energy, FLOOR)) / ln(2.0) * 1024 + 6144).toFloat()
            }
        }
        val silence = (ln(FLOOR) / ln(2.0) * 1024 + 6144).toFloat()
        // The loudest of the bins around each one, pass by pass: then only the passes around are to compare.
        val loudest = Array(passes) { pass ->
            val row = levels[pass]
            FloatArray(LAST_BIN + 1) { bin ->
                var most = row[bin]
                for (near in maxOf(0, bin - NEAR_BINS)..minOf(LAST_BIN, bin + NEAR_BINS)) if (row[near] > most) most = row[near]
                most
            }
        }
        for (pass in 0 until passes) {
            val row = levels[pass]
            bins@ for (bin in 1 until LAST_BIN) {
                val level = row[bin]
                if (level <= silence || level < loudest[pass][bin]) continue
                for (near in maxOf(0, pass - NEAR_PASSES)..minOf(passes - 1, pass + NEAR_PASSES)) if (loudest[near][bin] > level) continue@bins
                // Between the bins: the top of the curve through this one and the two beside.
                val before = row[bin - 1]
                val after = row[bin + 1]
                val bend = before - 2 * level + after
                val offset = if (bend == 0f) 0f else 0.5f * (before - after) / bend
                val place = ((bin + offset) * 64).roundToInt()
                val hertz = place.toDouble() * SAMPLE_RATE / WINDOW / 64
                val band = (0 until BANDS.size - 1).firstOrNull { hertz >= BANDS[it] && hertz < BANDS[it + 1] } ?: continue
                bands[band] += Peak(pass, level.roundToInt().coerceIn(0, 0xffff), place)
            }
        }
        return bands
    }

    /** The file: [bands] of peaks in order of time, for a recording of [samples] samples. */
    internal fun encode(bands: List<List<Peak>>, samples: Int): ByteArray {
        val content = ByteArrayOutputStream()
        fun number(value: Int) = content.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array())
        for ((band, peaks) in bands.withIndex()) {
            if (peaks.isEmpty()) continue
            val bytes = ByteBuffer.allocate(peaks.size * 10).order(ByteOrder.LITTLE_ENDIAN)
            var pass = 0
            for (peak in peaks) {
                if (peak.pass - pass >= 0xff) {
                    // Too long after the last one for a byte: its own pass, whole.
                    bytes.put(0xff.toByte()).putInt(peak.pass)
                    pass = peak.pass
                }
                bytes.put((peak.pass - pass).toByte()).putShort(peak.magnitude.toShort()).putShort(peak.bin.toShort())
                pass = peak.pass
            }
            number(0x60030040 + band)
            number(bytes.position())
            content.write(bytes.array(), 0, bytes.position())
            repeat((4 - bytes.position() % 4) % 4) { content.write(0) }
        }
        val size = content.size() + 8
        val file = ByteBuffer.allocate(48 + size).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(0, 0xcafe2580.toInt())
        file.putInt(8, size)
        file.putInt(12, 0x94119c00.toInt())
        // 16 kHz, among the rates the format knows.
        file.putInt(28, 3 shl 27)
        file.putInt(40, samples + SAMPLE_RATE * 24 / 100)
        file.putInt(44, 0x7c0000)
        file.putInt(48, 0x40000000)
        file.putInt(52, size)
        file.position(56)
        file.put(content.toByteArray())
        val sum = CRC32().apply { update(file.array(), 8, file.capacity() - 8) }.value
        file.putInt(4, sum.toInt())
        return file.array()
    }
}
