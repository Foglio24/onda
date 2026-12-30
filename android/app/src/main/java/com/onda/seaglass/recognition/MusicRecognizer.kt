package com.onda.seaglass.recognition

import com.onda.seaglass.core.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * One recognition, as the iPhone's MusicRecognizer: ten seconds of the microphone, their fingerprint, one
 * question to the service. It listens only between [listen] and the sample's end or [stop]; the sample is
 * never written anywhere, and is gone once its fingerprint is made. Used from the main thread.
 *
 * [capture] records ([Microphone]), calling back with how loud the sound is, 0 to 1; [ask] says what song a
 * fingerprint of so many milliseconds is.
 */
class MusicRecognizer(
    private val scope: CoroutineScope,
    private val capture: suspend (level: (Float) -> Unit) -> ShortArray,
    private val ask: suspend (fingerprint: ByteArray, milliseconds: Int) -> RecognizedSong?,
) {
    sealed interface Phase {
        data object Idle : Phase
        data object Listening : Phase
        data object Matching : Phase
        data object NoMatch : Phase
        data class Found(val song: RecognizedSong) : Phase
        data class Failed(val message: String) : Phase
    }

    /** The microphone couldn't be used; what to say is in the message. */
    class MicrophoneException(message: String) : IOException(message)

    private val _phase = MutableStateFlow<Phase>(Phase.Idle)
    val phase: StateFlow<Phase> = _phase
    private val _level = MutableStateFlow(0f)
    /** How loud what the microphone hears is, 0 to 1, while listening. */
    val level: StateFlow<Float> = _level
    private var job: Job? = null

    fun listen() {
        if (job?.isActive == true) return
        _phase.value = Phase.Listening
        job = scope.launch {
            _phase.value = try {
                val samples = capture { _level.value = it }
                _phase.value = Phase.Matching
                val fingerprint = withContext(Dispatchers.Default) { AudioFingerprint.of(samples) }
                    ?: throw RecognitionApi.Failure(RecognitionApi.Reason.INVALID_SAMPLE)
                ask(fingerprint, (samples.size * 1000L / AudioFingerprint.SAMPLE_RATE).toInt())?.let { Phase.Found(it) } ?: Phase.NoMatch
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: RecognitionApi.Failure) {
                Phase.Failed(failure.text)
            } catch (failure: MicrophoneException) {
                Phase.Failed(failure.message.orEmpty())
            } catch (_: Exception) {
                // Never the system's or the service's own words.
                Phase.Failed(tr("Il servizio di riconoscimento non è disponibile. Riprova più tardi."))
            } finally {
                _level.value = 0f
            }
        }
    }

    /** Stops listening and asking at once: nothing more is sent. A song found stays until [reset]. */
    fun stop() {
        if (_phase.value != Phase.Listening && _phase.value != Phase.Matching) return
        job?.cancel()
        _phase.value = Phase.Idle
    }

    /** A song recognised before, from the list. */
    fun show(song: RecognizedSong) {
        if (job?.isActive != true) _phase.value = Phase.Found(song)
    }

    /** Back to the beginning, for another song. */
    fun reset() {
        job?.cancel()
        _phase.value = Phase.Idle
    }

    /** The permission was refused: [listen] can't be asked for. */
    fun refused() {
        _phase.value = Phase.Failed(tr("Consenti l’accesso al microfono nelle impostazioni per riconoscere un brano."))
    }
}
