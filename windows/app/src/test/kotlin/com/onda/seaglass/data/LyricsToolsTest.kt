package com.onda.seaglass.data

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.Test

/** The lyrics moved earlier or later for a song, and the lines picked for an image. */
class LyricsToolsTest {
    private val lyrics = LyricsState.Synced(
        listOf(
            LyricLine(0, 0.4, "uno due", listOf(LyricWord(0.4, "uno "), LyricWord(0.9, "due"))),
            LyricLine(1, 3.0, "tre"),
        ),
    )

    @Test
    fun linesAndWordsMoveTogether() {
        val later = lyrics.delayed(1.5) as LyricsState.Synced
        assertEquals(listOf(1.9, 4.5), later.lines.map { it.time })
        assertEquals(listOf(1.9, 2.4), later.lines[0].words.map { it.time })
        assertEquals(4, later.lines[0].sungLength(2.0), "the word being sung follows")
        val earlier = lyrics.delayed(-1.0) as LyricsState.Synced
        assertEquals(listOf(-0.6, 2.0), earlier.lines.map { Math.round(it.time * 10) / 10.0 }, "a line may start before the song: the order stays")
    }

    @Test
    fun withoutADelayTheyAreTheSame() {
        assertSame(lyrics, lyrics.delayed(0.0))
        val plain = LyricsState.Plain("uno")
        assertSame(plain, plain.delayed(2.0))
    }

    @Test
    fun theDelayIsKeptForTheSong() {
        var saved: String? = null
        LyricsDelays.load(null) { saved = it }
        assertEquals(0.0, LyricsDelays["a"], 0.0)
        LyricsDelays["a"] = 0.5
        LyricsDelays["b"] = -42.0
        assertEquals(-10.0, LyricsDelays["b"], 0.0, "ten seconds at most")
        LyricsDelays.load(saved) { saved = it }
        assertEquals(0.5, LyricsDelays["a"], 0.0)
        LyricsDelays["a"] = 0.0
        assertEquals("b\t-10.0", saved, "no delay is nothing to keep")
        repeat(600) { LyricsDelays["s$it"] = 1.0 }
        assertEquals(500, saved!!.lines().size, "the last 500 songs")
        assertEquals(0.0, LyricsDelays["b"], 0.0)
        LyricsDelays.load("rotto\nx\tNaN\ny\t2.0") {}
        assertEquals(0.0, LyricsDelays["x"], 0.0, "what can't be read is no delay")
        assertEquals(2.0, LyricsDelays["y"], 0.0)
        LyricsDelays.load(null) {}
    }

    @Test
    fun aVerseIsAFewLinesInARow() {
        val lines = listOf("a", "b", "", "c", "d", "e", "f", "g")
        var verse = Verse.toggled(null, 1, lines)
        assertEquals(1..1, verse)
        verse = Verse.toggled(verse, 3, lines)
        assertEquals(1..3, verse, "up to the line tapped, the empty one between them included")
        verse = Verse.toggled(verse, 5, lines)
        assertEquals(1..5, verse)
        assertEquals(7..7, Verse.toggled(verse, 7, lines), "five lines at most: one too far starts again from there")
        assertEquals(1..1, Verse.toggled(1..3, 3, lines), "an end tapped again is left out, with the empty line beside it")
        assertEquals(3..5, Verse.toggled(1..5, 1, lines))
        assertEquals(4..4, Verse.toggled(1..5, 4, lines), "one in the middle: from there")
        assertNull(Verse.toggled(1..1, 1, lines))
        assertEquals(1..1, Verse.toggled(1..1, 2, lines), "an empty line can't be picked")
        assertEquals(listOf("a", "b", "c"), Verse.text(0..3, lines))
        assertEquals(emptyList<String>(), Verse.text(6..12, listOf("a")))
    }

    /** The user's own words, on the times the lyrics had: the iPhone's cases (Tools/LyricsCheck). */
    @Test
    fun correctedLyricsKeepTheirTimes() {
        val verse = LyricsState.Synced(listOf(1.0 to "uno", 2.0 to "due", 3.0 to "", 4.0 to "tre", 8.0 to "quattro").mapIndexed { index, (time, text) -> LyricLine(index, time, text) })
        fun edited(text: String) = when (val state = LyricsEditing.corrected(verse, text)) {
            is LyricsState.Synced -> state.lines.map { "${it.time} ${it.text}" }
            is LyricsState.Plain -> listOf("plain " + state.text)
            else -> emptyList()
        }
        assertEquals(listOf("1.0 uno", "2.0 due!", "3.0 ", "4.0 tre", "8.0 quattro"), edited("uno\ndue!\n\ntre\nquattro"))
        assertEquals(listOf("1.0 uno", "2.0 due", "3.0 ", "4.0 tre", "6.0 tre e mezzo", "8.0 quattro"), edited("uno\ndue\n\ntre\ntre e mezzo\nquattro"))
        assertEquals(listOf("1.0 uno", "3.0 ", "4.0 tre", "8.0 quattro", "11.0 cinque"), edited("uno\n\ntre\nquattro\ncinque"))
        assertEquals(listOf("1.0 a", "2.0 b", "4.0 c", "8.0 d"), edited("a\nb\nc\nd"))
        assertEquals(listOf("plain altre\nparole"), edited("altre\nparole"))
        assertEquals(listOf("5.0 ciao"), edited("[00:05.00]ciao"))
        assertEquals(emptyList<String>(), edited(" \n "))
        val sung = LyricsState.Synced(listOf(LyricLine(0, 1.0, "ciao mare", listOf(LyricWord(1.0, "ciao "), LyricWord(1.5, "mare")))))
        val kept = LyricsEditing.corrected(sung, "caro mare") as LyricsState.Synced
        assertEquals(listOf(LyricWord(1.0, "caro "), LyricWord(1.5, "mare")), kept.lines[0].words)
        assertEquals(LyricsState.Plain("ciao\nmare"), LyricsEditing.corrected(LyricsState.Unavailable, "ciao\nmare\n"))
    }
}
