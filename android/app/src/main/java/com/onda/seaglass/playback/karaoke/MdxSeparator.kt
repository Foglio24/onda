package com.onda.seaglass.playback.karaoke

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtProvider
import ai.onnxruntime.OrtSession
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos

/**
 * The spectrograms of the UVR MDX-Net "Voc_FT" vocal model, as the iPhone app's `MDXSeparator`
 * computes them (and UVR and sherpa-onnx before it): a centred STFT (reflect padding) with a periodic
 * Hann window of 6144 points every 1024, of which the model takes the 3072 bins below Nyquist and 256
 * frames, real and imaginary parts per channel; the inverse divides by the windows' overlap, as
 * torch.istft does. A piece of at most [MAX_PIECE] frames sits in the middle of the segment, away from
 * its edges. Not thread-safe.
 */
class MdxSpectrogram {
    companion object {
        const val SAMPLE_RATE = 44_100
        const val FFT = 6144
        const val HOP = 1024
        const val BINS = 3072
        const val FRAMES = 256
        /** Song frames that make up the model's input. */
        const val SEGMENT = HOP * (FRAMES - 1)
        /** Frames left at both ends of the segment, where the STFT has too little context. */
        const val TRIM = FFT / 2
        /** The longest piece separated in one go (about 5.8 s). */
        const val MAX_PIECE = SEGMENT - 2 * TRIM
        private const val PLANE_SIZE = BINS * FRAMES
        /** The real and imaginary planes of one audio channel, in the model's layout. */
        const val CHANNEL_SIZE = 2 * PLANE_SIZE
    }

    private val fft = Fft(FFT)
    private val window = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / FFT)).toFloat() }
    private val synthesisWindow = FloatArray(FFT) { window[it] / FFT }
    private val outputLength = FFT + HOP * (FRAMES - 1)
    private val inverseEnvelope: FloatArray
    private val segment = FloatArray(SEGMENT)
    private val padded = FloatArray(SEGMENT + FFT)
    private val re = FloatArray(FFT)
    private val im = FloatArray(FFT)
    private val overlapAdd = FloatArray(outputLength)

    init {
        val envelope = FloatArray(outputLength)
        for (frame in 0 until FRAMES) for (i in 0 until FFT) envelope[frame * HOP + i] += window[i] * window[i]
        inverseEnvelope = FloatArray(outputLength) { if (envelope[it] > 1e-11f) 1 / envelope[it] else 1f }
    }

    /**
     * Writes the spectrogram of one channel of a piece ([count] frames of [samples] from [offset],
     * every [stride]th value) into [into] in the model's layout (real/imaginary, bin, frame).
     */
    fun analyze(samples: FloatArray, offset: Int, stride: Int, count: Int, into: FloatArray) {
        require(count in 1..MAX_PIECE)
        segment.fill(0f)
        for (i in 0 until count) segment[TRIM + i] = samples[offset + i * stride]
        val half = FFT / 2
        // Reflect padding (as torch.stft with center=True): the edge sample isn't repeated.
        for (i in 0 until half) {
            padded[i] = segment[half - i]
            padded[half + SEGMENT + i] = segment[SEGMENT - 2 - i]
        }
        System.arraycopy(segment, 0, padded, half, SEGMENT)
        for (frame in 0 until FRAMES) {
            val start = frame * HOP
            for (i in 0 until FFT) {
                re[i] = padded[start + i] * window[i]
                im[i] = 0f
            }
            fft.transform(re, im)
            for (bin in 0 until BINS) {
                val index = bin * FRAMES + frame
                into[index] = re[bin]
                into[PLANE_SIZE + index] = im[bin]
            }
        }
    }

    /** Inverts a channel directly into its interleaved destination, cut back to the piece. */
    fun synthesize(spectrogram: FloatArray, count: Int, into: FloatArray, channel: Int) {
        overlapAdd.fill(0f)
        for (frame in 0 until FRAMES) {
            // Bins 0..<3072 from the model, Nyquist zero, the rest mirrored (conjugate): a real result.
            for (bin in 0 until BINS) {
                val index = bin * FRAMES + frame
                re[bin] = spectrogram[index]
                im[bin] = spectrogram[PLANE_SIZE + index]
            }
            re[FFT / 2] = 0f
            im[FFT / 2] = 0f
            im[0] = 0f
            for (bin in 1 until FFT / 2) {
                re[FFT - bin] = re[bin]
                im[FFT - bin] = -im[bin]
            }
            fft.transform(re, im, inverse = true)
            val target = frame * HOP
            for (i in 0 until FFT) overlapAdd[target + i] += re[i] * synthesisWindow[i]
        }
        val start = FFT / 2 + TRIM
        for (frame in 0 until count) {
            val index = start + frame
            into[frame * 2 + channel] = overlapAdd[index] * inverseEnvelope[index]
        }
    }
}

/**
 * The karaoke's vocal model, run by ONNX Runtime on the phone's processor: the vocals of a stereo
 * piece at 44.1 kHz. Not thread-safe: one piece at a time.
 */
class MdxSeparator(model: File, threads: Int, conserveMemory: Boolean = false) : AutoCloseable {
    // No usage data to Microsoft (its starter is also left out of the app's manifest).
    private val environment = OrtEnvironment.getEnvironment().apply { runCatching { setTelemetry(false) } }
    private val spectrogram = MdxSpectrogram()
    // The model reads and writes these tensors in place. Copy a channel at a time through the same
    // scratch array instead of keeping second copies of both four-plane tensors on the Java heap.
    private val channel = FloatArray(MdxSpectrogram.CHANNEL_SIZE)
    private val inputBuffer = tensorBuffer()
    private val outputBuffer = tensorBuffer()
    private val shape = longArrayOf(1, 4, MdxSpectrogram.BINS.toLong(), MdxSpectrogram.FRAMES.toLong())
    private val session = openSession(model, threads, conserveMemory)

    private fun openSession(model: File, threads: Int, conserveMemory: Boolean): OrtSession {
        if (OrtProvider.XNNPACK in OrtEnvironment.getAvailableProviders()) {
            try {
                val session = createSession(model, threads, conserveMemory, xnnpack = true)
                Log.i("Karaoke", "Karaoke execution provider: XNNPACK")
                return session
            } catch (e: OrtException) {
                Log.w("Karaoke", "XNNPACK could not open the model", e)
            }
        } else {
            Log.i("Karaoke", "Installed ONNX providers: ${OrtEnvironment.getAvailableProviders()}")
        }
        Log.i("Karaoke", "Karaoke execution provider: CPU")
        return createSession(model, threads, conserveMemory, xnnpack = false)
    }

    private fun createSession(model: File, threads: Int, conserveMemory: Boolean, xnnpack: Boolean): OrtSession =
        OrtSession.SessionOptions().use { options ->
            with(options) {
                setIntraOpNumThreads(threads)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                addConfigEntry("session.intra_op.allow_spinning", "0")
                if (conserveMemory) {
                    setCPUArenaAllocator(false)
                    setMemoryPatternOptimization(false)
                }
                if (xnnpack) addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
            }
            environment.createSession(model.path, options)
        }

    private val inputs: Map<String, OnnxTensor>
    private val outputs: Map<String, OnnxTensor>

    init {
        var input: OnnxTensor? = null
        var output: OnnxTensor? = null
        try {
            input = OnnxTensor.createTensor(environment, inputBuffer, shape)
            output = OnnxTensor.createTensor(environment, outputBuffer, shape)
            inputs = mapOf(session.inputNames.single() to input)
            outputs = mapOf(session.outputNames.single() to output)
        } catch (e: Throwable) {
            output?.close()
            input?.close()
            session.close()
            throw e
        }
    }

    /** The vocals of [count] interleaved stereo frames of [samples] from frame [from], as interleaved stereo. */
    fun vocals(samples: FloatArray, from: Int, count: Int): FloatArray {
        inputBuffer.clear()
        for (side in 0..1) {
            spectrogram.analyze(samples, from * 2 + side, 2, count, channel)
            inputBuffer.put(channel)
        }
        inputBuffer.flip()
        session.run(inputs, outputs).close()
        outputBuffer.rewind()
        val vocals = FloatArray(count * 2)
        for (side in 0..1) {
            outputBuffer.get(channel)
            spectrogram.synthesize(channel, count, vocals, side)
        }
        return vocals
    }

    override fun close() {
        outputs.values.single().close()
        inputs.values.single().close()
        session.close()
    }

    private fun tensorBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(2 * MdxSpectrogram.CHANNEL_SIZE * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
}
