package com.onda.seaglass

import com.onda.seaglass.data.SongTransition
import com.onda.seaglass.playback.PlainCrossfade
import com.onda.seaglass.playback.PlainCrossfade.Choice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Dissolvenza incrociata": it plays when it is chosen, for the seconds chosen. */
class PlainCrossfadeCheck {
    @Test
    fun itLastsTheSecondsChosen() {
        for (seconds in 1..12) {
            val plan = PlainCrossfade.plan(duration = 200.0, position = 60.0, chosen = seconds.toDouble())
            assertEquals("$seconds s", seconds.toDouble(), plan.overlap, 1e-9)
            assertEquals("to the song's end", 200.0, plan.outEnd, 1e-9)
            // Equal power from the first moment to the last: both songs are heard for all of it.
            assertTrue("the next song comes in from the start", plan.levels(0.02).incoming > 0.02f)
            assertTrue("the song goes out to the end", plan.levels(0.98).outgoing > 0.02f)
            val middle = plan.levels(0.5)
            assertEquals("steady loudness", 1f, middle.incoming * middle.incoming + middle.outgoing * middle.outgoing, 0.001f)
        }
    }

    @Test
    fun withLessLeftItIsShorterInsteadOfMissed() {
        // A seek near the end, or the seconds raised there: until 0.14.0 there was no crossfade at all.
        val plan = PlainCrossfade.plan(duration = 200.0, position = 192.0, chosen = 12.0)
        assertEquals("to the song's end", 200.0, plan.outEnd, 1e-9)
        assertEquals("over what is left once the player is ready", 200.0 - 192.0 - PlainCrossfade.READY, plan.overlap, 1e-9)
        // Too little for one: as it is, already gone by.
        assertTrue(PlainCrossfade.plan(duration = 200.0, position = 197.0, chosen = 6.0).outStart < 197.0)
    }

    @Test
    fun aTransitionReadiedForAnotherChoiceStartsOver() {
        val automix = Choice(SongTransition.AUTOMIX, 6.0)
        val crossfade = Choice(SongTransition.CROSSFADE, 6.0)
        assertTrue("nothing readied yet", PlainCrossfade.keeps(null, crossfade))
        assertTrue("still what is chosen", PlainCrossfade.keeps(automix, automix))
        assertFalse("AutoMix's mix, once a crossfade is chosen", PlainCrossfade.keeps(automix, crossfade))
        assertFalse("other seconds", PlainCrossfade.keeps(crossfade, crossfade.copy(seconds = 10.0)))
        assertFalse("none chosen", PlainCrossfade.keeps(crossfade, crossfade.copy(mode = SongTransition.OFF)))
    }

    /** What the settings show is what plays: AutoMix without Premium is a crossfade, and nothing else changes. */
    @Test
    fun autoMixWithoutPremiumIsACrossfade() {
        assertEquals(SongTransition.CROSSFADE, SongTransition.playing(SongTransition.AUTOMIX, autoMixUnlocked = false))
        assertEquals(SongTransition.AUTOMIX, SongTransition.playing(SongTransition.AUTOMIX, autoMixUnlocked = true))
        for (unlocked in listOf(true, false)) for (chosen in listOf(SongTransition.CROSSFADE, SongTransition.OFF)) {
            assertEquals(chosen, SongTransition.playing(chosen, unlocked))
            // Modalità serata always mixes, where AutoMix may play.
            assertEquals(if (unlocked) SongTransition.AUTOMIX else chosen, SongTransition.playing(chosen, unlocked, partyOn = true))
        }
    }

    @Test
    fun anAlbumsSongsCrossfadeToo() {
        assertFalse("a crossfade plays between any two songs, as on the iPhone", PlainCrossfade.keepsAlbum(SongTransition.CROSSFADE, sameAlbum = true))
        assertTrue("AutoMix leaves an album as it is", PlainCrossfade.keepsAlbum(SongTransition.AUTOMIX, sameAlbum = true))
        assertFalse(PlainCrossfade.keepsAlbum(SongTransition.AUTOMIX, sameAlbum = false))
    }
}
