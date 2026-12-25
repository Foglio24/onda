package com.onda.seaglass.recognition

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.onda.seaglass.core.tr
import com.onda.seaglass.recognition.MusicRecognizer.MicrophoneException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.log10
import kotlin.math.sqrt

/** The microphone, for [MusicRecognizer]: open only while [record] runs, its sound only in memory. */
object Microphone {
    private const val SECONDS = 10
    private const val PIECE = AudioFingerprint.SAMPLE_RATE / 10

    /** Ten seconds at 16 kHz, mono. [level] is told how loud each tenth of a second is, 0 to 1. The permission is the caller's to ask. */
    suspend fun record(level: (Float) -> Unit): ShortArray = withContext(Dispatchers.IO) {
        val recorder = open()
        try {
            val samples = ShortArray(SECONDS * AudioFingerprint.SAMPLE_RATE)
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw unavailable()
            var filled = 0
            while (filled < samples.size) {
                // Stopping is a cancellation: noticed within a tenth of a second.
                ensureActive()
                val read = recorder.read(samples, filled, minOf(PIECE, samples.size - filled))
                if (read <= 0) throw MicrophoneException(tr("Impossibile registrare il campione audio. Riprova."))
                level(loudness(samples, filled, read))
                filled += read
            }
            samples
        } catch (_: IllegalStateException) {
            throw unavailable()
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    @SuppressLint("MissingPermission")
    private fun open(): AudioRecord = try {
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(AudioFingerprint.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val least = AudioRecord.getMinBufferSize(AudioFingerprint.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC).setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(least, PIECE * 8)).build()
            .also { if (it.state != AudioRecord.STATE_INITIALIZED) { it.release(); throw unavailable() } }
    } catch (failure: MicrophoneException) {
        throw failure
    } catch (_: Exception) {
        // Refused, in use by a call, or none.
        throw unavailable()
    }

    private fun unavailable() = MicrophoneException(tr("Il microfono non è disponibile. Controlla l’ingresso audio e riprova."))

    /** From silence (−60 dB) to full. */
    private fun loudness(samples: ShortArray, from: Int, count: Int): Float {
        var sum = 0.0
        for (index in from until from + count) sum += samples[index].toDouble() * samples[index]
        val decibels = 20 * log10(sqrt(sum / count) / Short.MAX_VALUE + 1e-6)
        return ((decibels + 60) / 60).coerceIn(0.0, 1.0).toFloat()
    }
}
