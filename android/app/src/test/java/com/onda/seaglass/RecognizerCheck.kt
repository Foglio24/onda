package com.onda.seaglass

import com.onda.seaglass.recognition.AudioFingerprint
import com.onda.seaglass.recognition.MusicRecognizer
import com.onda.seaglass.recognition.MusicRecognizer.Phase
import com.onda.seaglass.recognition.RecognitionApi
import com.onda.seaglass.recognition.RecognizedList
import com.onda.seaglass.recognition.RecognizedSong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** The steps of one recognition: what is listened to, what is asked, and that stopping it stops everything. */
class RecognizerCheck {
    /** Ten seconds of notes that change, as a tune. */
    private val tune = ShortArray(10 * AudioFingerprint.SAMPLE_RATE) { index ->
        val note = 300.0 + 170 * (index / 4000 % 13)
        (9000 * sin(2 * PI * note * index / AudioFingerprint.SAMPLE_RATE) + 5000 * sin(2 * PI * note * 2.51 * index / AudioFingerprint.SAMPLE_RATE)).toInt().toShort()
    }
    private val song = RecognizedSong("Titolo", "Artista")

    private suspend fun MusicRecognizer.ends(): Phase = withTimeout(20_000) { phase.first { it != Phase.Listening && it != Phase.Matching } }

    @Test
    fun theSongsRecognisedBefore() {
        var list = RecognizedList().add(RecognizedSong("Uno", "Artista", artwork = "https://example.com/a"), 1).add(RecognizedSong("Due", "Artista"), 2)
        list = list.add(RecognizedSong("uno", "Artista"), 3)
        assertEquals("each song once, the last heard first", listOf("uno" to 3L, "Due" to 2L), list.entries.map { it.song.title to it.date })
        assertEquals("read back as it was written", list, RecognizedList.of(org.json.JSONArray(list.toJson().toString())))
        assertEquals(listOf("Due"), list.remove(list.entries[0].id).entries.map { it.song.title })
        repeat(RecognizedList.LIMIT + 5) { list = list.add(RecognizedSong("Brano $it", "Artista"), it.toLong()) }
        assertEquals("the oldest go", RecognizedList.LIMIT, list.entries.size)
    }

    @Test
    fun aSongIsFound() = runBlocking {
        var asked = 0
        var length = 0
        val recognizer = MusicRecognizer(CoroutineScope(Dispatchers.Default), { level -> level(0.7f); tune }) { _, milliseconds ->
            asked++
            length = milliseconds
            song
        }
        assertEquals("nothing is listened to before it's asked for", Phase.Idle, recognizer.phase.value)
        recognizer.listen()
        assertEquals(Phase.Found(song), recognizer.ends())
        assertEquals("asked once", 1, asked)
        assertEquals(10_000, length)
        recognizer.stop()
        assertEquals("closing doesn't lose the song found", Phase.Found(song), recognizer.phase.value)
        recognizer.reset()
        assertEquals(Phase.Idle, recognizer.phase.value)
    }

    @Test
    fun stoppedWhileListeningNothingIsSent() = runBlocking {
        val listening = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        var asked = false
        val recognizer = MusicRecognizer(CoroutineScope(Dispatchers.Default), {
            try {
                listening.complete(Unit)
                awaitCancellation()
            } finally {
                closed.complete(Unit)
            }
        }) { _, _ -> asked = true; song }
        recognizer.listen()
        withTimeout(5_000) { listening.await() }
        recognizer.stop()
        withTimeout(5_000) { closed.await() }
        assertEquals(Phase.Idle, recognizer.phase.value)
        assertTrue("nothing was sent", !asked)
    }

    @Test
    fun whatCanGoWrong() = runBlocking {
        suspend fun result(samples: ShortArray, ask: suspend () -> RecognizedSong?): Phase =
            MusicRecognizer(CoroutineScope(Dispatchers.Default), { samples }) { _, _ -> ask() }.apply { listen() }.ends()
        assertEquals("not known to the service", Phase.NoMatch, result(tune) { null })
        assertTrue("silence isn't asked about", result(ShortArray(tune.size)) { error("asked") } is Phase.Failed)
        val limited = RecognitionApi.Failure(RecognitionApi.Reason.RATE_LIMITED)
        assertEquals(Phase.Failed(limited.text), result(tune) { throw limited })
        val odd = result(tune) { throw IllegalStateException("inner words") } as Phase.Failed
        assertTrue("never the system's words", "inner words" !in odd.message && odd.message.isNotEmpty())
        val broken = MusicRecognizer(CoroutineScope(Dispatchers.Default), { throw MusicRecognizer.MicrophoneException("Il microfono") }) { _, _ -> song }
        broken.listen()
        assertEquals(Phase.Failed("Il microfono"), broken.ends())
    }
}
