package com.onda.seaglass.data

import com.onda.seaglass.audio.QueueOrder
import com.onda.seaglass.audio.Player.Repeat
import com.onda.seaglass.audio.VolumePause
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules behind the settings' playback options. */
class PlaybackOptionsTest {
    // "Pausa quando il volume è a zero"

    @Test
    fun volumeAtZeroPausesAndRaisingItResumes() {
        val gate = VolumePause()
        assertEquals(VolumePause.Action.NONE, gate.changed(level = 5, playing = true))
        assertEquals(VolumePause.Action.PAUSE, gate.changed(level = 0, playing = true))
        assertEquals("still at zero", VolumePause.Action.NONE, gate.changed(level = 0, playing = false))
        assertEquals(VolumePause.Action.RESUME, gate.changed(level = 1, playing = false))
        assertEquals("only once", VolumePause.Action.NONE, gate.changed(level = 2, playing = true))
    }

    @Test
    fun musicTheUserPausedStaysPaused() {
        val gate = VolumePause()
        assertEquals(VolumePause.Action.NONE, gate.changed(level = 0, playing = false))
        assertEquals(VolumePause.Action.NONE, gate.changed(level = 4, playing = false))
        // Paused by the volume, then started and paused again by hand at zero: it's the user's pause.
        gate.changed(level = 0, playing = true)
        gate.playbackChanged(playing = false)
        gate.playbackChanged(playing = true)
        gate.playbackChanged(playing = false)
        assertEquals(VolumePause.Action.NONE, gate.changed(level = 3, playing = false))
    }

    @Test
    fun theVolumeRaisedMuchLaterStartsNothing() {
        val gate = VolumePause()
        gate.changed(level = 0, playing = true, now = 1_000)
        assertEquals(VolumePause.Action.RESUME, gate.changed(level = 3, playing = false, now = 60_000))
        gate.changed(level = 0, playing = true, now = 100_000)
        assertEquals(VolumePause.Action.NONE, gate.changed(level = 3, playing = false, now = 100_000 + 3_600_000))
    }

    // "Mischia persistente"

    @Test
    fun anotherShuffledRoundHasEverySongAndDoesntRepeatTheLast() {
        val songs = (1..8).toList()
        repeat(50) { seed ->
            val round = QueueOrder.anotherRound(songs, last = 8, random = kotlin.random.Random(seed)) { it }
            assertEquals(songs, round.sorted())
            assertTrue("the song just heard doesn't come straight back", round.first() != 8)
        }
        assertEquals("each once, however often it was queued", listOf(1, 2), QueueOrder.anotherRound(listOf(1, 2, 1, 2, 2), 9) { it }.sorted())
        assertEquals("a single song is the repeat button's business", emptyList<Int>(), QueueOrder.anotherRound(listOf(1), 1) { it })
    }

    @Test
    fun theRadioLeavesAShuffledQueueToItself() {
        fun more(left: Int, shuffleAgain: Boolean, repeat: Repeat = Repeat.OFF, radio: Boolean = true) =
            QueueOrder.more(left, repeat, shuffleAgain = shuffleAgain, autoRadio = radio)
        // Three songs from the end the radio is added, unless the queue starts over.
        assertEquals(QueueOrder.More.RADIO, more(left = 2, shuffleAgain = false))
        assertEquals(QueueOrder.More.NOTHING, more(left = 2, shuffleAgain = true))
        assertEquals(QueueOrder.More.SHUFFLE, more(left = 1, shuffleAgain = true))
        assertEquals(QueueOrder.More.SHUFFLE, more(left = 1, shuffleAgain = true, repeat = Repeat.ALL, radio = false))
        assertEquals("far from the end", QueueOrder.More.NOTHING, more(left = 9, shuffleAgain = false))
        assertEquals("one song on repeat", QueueOrder.More.NOTHING, more(left = 0, shuffleAgain = true, repeat = Repeat.ONE))
        assertEquals("the whole queue on repeat", QueueOrder.More.NOTHING, more(left = 0, shuffleAgain = false, repeat = Repeat.ALL))
        assertEquals("radio off", QueueOrder.More.NOTHING, more(left = 0, shuffleAgain = false, radio = false))
    }

    // "Salva i brani che ascolti"

    @Test
    fun onlyARealListenIsKept() {
        assertFalse(ListeningLog.heard(listened = 20.0, length = 200.0))
        assertTrue(ListeningLog.heard(listened = 100.0, length = 200.0))
        assertTrue("four minutes of a long one", ListeningLog.heard(listened = 240.0, length = 3000.0))
        assertFalse("a jingle", ListeningLog.heard(listened = 20.0, length = 20.0))
        assertFalse("of unknown length", ListeningLog.heard(listened = 100.0, length = null))
    }

    // "Nuove uscite"

    private fun release(id: String, artist: String = "a") = NewReleases.Release(id, "Titolo $id", artist, "Artista $artist")

    @Test
    fun theMostListenedArtistsAreLookedAt() {
        fun track(id: String, artist: String, artistId: String?) =
            com.onda.seaglass.model.Track(videoId = id, title = id, artists = listOf(artist), artistId = artistId)
        val history = listOf(track("1", "Uno", "UC1"), track("2", "Due", "UC2"), track("3", "Due", "UC2"), track("4", "Senza", null))
        val liked = listOf(track("5", "Tre", "UC3"), track("6", "Tre", "UC3"), track("7", "Tre", "UC3"))
        assertEquals(listOf("UC3" to "Tre", "UC2" to "Due"), NewReleases.artists(history, liked, limit = 2))
    }

    @Test
    fun theFirstLookOnlyRemembers() {
        val (news, known) = NewReleases.compare(known = emptyMap(), found = mapOf("a" to listOf(release("1"), release("2"))))
        assertEquals(emptyList<NewReleases.Release>(), news)
        assertEquals(setOf("1", "2"), known["a"])
    }

    @Test
    fun whatWasNotThereIsNew() {
        val before = mapOf("a" to setOf("1", "2"), "b" to setOf("7"))
        val (news, known) = NewReleases.compare(before, mapOf("a" to listOf(release("3"), release("1"))))
        assertEquals(listOf("3"), news.map { it.id })
        assertEquals("what fell off the page isn't new when it's back", setOf("1", "2", "3"), known["a"])
        assertEquals("an artist who couldn't be read is kept", setOf("7"), known["b"])
        // An empty page (YouTube refused, or it changed) isn't a first look.
        val (none, same) = NewReleases.compare(before, mapOf("a" to emptyList()))
        assertEquals(emptyList<NewReleases.Release>(), none)
        assertEquals(before, same)
    }
}
