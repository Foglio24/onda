package com.onda.seaglass

import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.LyricLine
import com.onda.seaglass.data.LyricWord
import com.onda.seaglass.data.Lyrics
import com.onda.seaglass.data.LyricsSource
import com.onda.seaglass.data.LyricsState
import com.onda.seaglass.data.LyricsTiming
import com.onda.seaglass.data.SavedLyrics
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Lyrics: LRCLIB's word timing, the best of several versions, the ones kept with downloads. Invented lines only. */
class LyricsCheck {
    /** As LRCLIB's `lyricsfile` (YAML), with every way it quotes a text. */
    private val wordFile = """
        version: '1.0'
        metadata:
          title: Placeholder
          duration_ms: 200000
        lines:
        - text: Paper boats
          start_ms: 13140
          end_ms: 14571
          words:
          - text: 'Paper '
            start_ms: 13179
          - text: boats
            start_ms: 13900
        - text: "it's a \"test\""
          start_ms: 27100
          words:
          - text: 'it''s '
            start_ms: 27139
          - text: "a "
            start_ms: 27528
          - text: '"test"'
            start_ms: 27819
        - text: ''
          start_ms: 30000
        - text: no words here
          start_ms: 31000
        plain: |-
          Paper boats
    """.trimIndent()

    private fun record(id: Int, duration: Double?, synced: String? = null, plain: String? = null, file: String? = null, words: Boolean = false) =
        JSONObject().put("id", id).put("duration", duration ?: JSONObject.NULL).put("instrumental", false)
            .put("plainLyrics", plain ?: JSONObject.NULL).put("syncedLyrics", synced ?: JSONObject.NULL)
            .put("lyricsfile", file ?: JSONObject.NULL).put("hasWordSync", words)

    @Test
    fun `LRCLIB's word timing is read, whatever its quotes`() {
        val lines = Lyrics.parseLyricsFile(wordFile)
        assertEquals(listOf("Paper boats", "it's a \"test\"", "", "no words here"), lines.map { it.text })
        assertEquals(listOf(13.14, 27.1, 30.0, 31.0), lines.map { it.time })
        assertEquals(listOf(LyricWord(13.179, "Paper "), LyricWord(13.9, "boats")), lines[0].words)
        assertEquals("it's a \"test\"", lines[1].words.joinToString("") { it.text })
        assertTrue(lines[2].words.isEmpty() && lines[3].words.isEmpty())
        assertEquals(listOf(0, 1, 2, 3), lines.map { it.index })
    }

    @Test
    fun `a broken lyrics file gives no lines rather than an error`() {
        assertTrue(Lyrics.parseLyricsFile("").isEmpty())
        assertTrue(Lyrics.parseLyricsFile("lines:\n- text: 'open\n  start_ms: abc\n- start_ms: 10\n").isEmpty())
        assertTrue(Lyrics.parseLyricsFile("lines:\n- text: \"\\").isEmpty())
    }

    @Test
    fun `word timing wins, then lines, when the length is the song's`() {
        val records = JSONArray()
            .put(record(1, 200.0, plain = "Paper boats"))
            .put(record(2, 200.0, synced = "[00:13.14] Paper boats"))
            .put(record(3, 201.0, synced = "[00:13.14] Paper boats", file = wordFile, words = true))
        val versions = Lyrics.ranked(records, 200.0)
        assertEquals(listOf("lrclib:3", "lrclib:2", "lrclib:1"), versions.map { it.id })
        assertEquals(listOf(LyricsTiming.WORDS, LyricsTiming.LINES, LyricsTiming.NONE), versions.map { it.timing })
        assertTrue(versions.all { it.source == LyricsSource.LRCLIB })
    }

    @Test
    fun `another edit's word timing doesn't beat this song's lines`() {
        val records = JSONArray()
            .put(record(1, 263.0, synced = "[00:20.00] Paper boats", file = wordFile, words = true))
            .put(record(2, 200.0, synced = "[00:13.14] Paper boats"))
        assertEquals("lrclib:2", Lyrics.ranked(records, 200.0).first().id)
        // With nothing timed for this length, the other edit's still beats plain text, as before.
        assertEquals("lrclib:1", Lyrics.ranked(JSONArray().put(record(1, 263.0, synced = "[00:20.00] Paper boats")).put(record(3, 200.0, plain = "x")), 200.0).first().id)
    }

    @Test
    fun `the same lyrics uploaded twice are one version`() {
        val records = JSONArray()
            .put(record(1, 200.0, synced = "[00:13.14] Paper boats"))
            .put(record(2, 200.0, synced = "[00:13.14] Paper boats\n"))
            .put(record(3, 200.0, synced = "[00:15.00] Paper boats"))
            .put(record(4, 200.0))
        assertEquals(listOf("lrclib:1", "lrclib:3"), Lyrics.ranked(records, 200.0).map { it.id })
    }

    @Test
    fun `an instrumental says so`() {
        val record = record(9, 200.0).put("instrumental", true)
        val version = Lyrics.ranked(JSONArray().put(record), 200.0).single()
        assertTrue((version.state as LyricsState.Plain).text.startsWith("♪"))
    }

    @Test
    fun `lyrics kept with a download read back the same`() {
        val synced = LyricsState.Synced(Lyrics.parseLyricsFile(wordFile))
        val text = SavedLyrics.encode(synced)
        assertTrue(text.startsWith("[00:13.140]"))
        assertEquals(synced, SavedLyrics.decode(text))
        val lines = LyricsState.Synced(listOf(LyricLine(0, 1.5, "one"), LyricLine(1, 65.25, "two")))
        assertEquals(lines, SavedLyrics.decode(SavedLyrics.encode(lines)))
        val plain = LyricsState.Plain("one\n\ntwo")
        assertEquals(plain, SavedLyrics.decode(SavedLyrics.encode(plain)))
        assertNull(SavedLyrics.decode("  \n"))
    }

    @Test
    fun `kept lyrics follow the download`() {
        val folder = Files.createTempDirectory("lyrics").toFile()
        val saved = SavedLyrics(folder)
        val state = LyricsState.Synced(listOf(LyricLine(0, 1.5, "one")))
        saved.save("abc_-123", state)
        assertEquals(state, saved.load("abc_-123"))
        // Nothing found isn't kept: it would hide lyrics added later.
        saved.save("abc_-123", LyricsState.Unavailable)
        assertEquals(state, saved.load("abc_-123"))
        saved.remove("abc_-123")
        assertNull(saved.load("abc_-123"))
        // The device's own songs too.
        saved.save("local:12-ab", state)
        assertEquals(state, saved.load("local:12-ab"))
        assertTrue(folder.list().orEmpty().none { ':' in it })
        saved.remove("local:12-ab")
        assertNull(saved.load("local:12-ab"))
        // An ID can't lead out of the folder.
        saved.save("../../escape", state)
        assertTrue(folder.parentFile.resolve("../escape.lrc").exists().not())
        assertNull(saved.load("../../escape"))
        folder.deleteRecursively()
    }

    @Test
    fun `a karaoke lrc's word stamps are read`() {
        val lines = Lyrics.parseLrc("[ar:Nobody]\n[00:01.00]<00:01.00>one <00:01.50>two\n[00:03.00] three")
        assertEquals(listOf("one two", "three"), lines.map { it.text })
        assertEquals(listOf(LyricWord(1.0, "one "), LyricWord(1.5, "two")), lines[0].words)
        assertTrue(lines[1].words.isEmpty())
    }

    @Test
    fun `how far into its words a line is`() {
        val line = Lyrics.parseLyricsFile(wordFile)[0]
        assertEquals(0, line.sungLength(13.1))
        assertEquals("Paper ".length, line.sungLength(13.2))
        assertEquals("Paper boats".length, line.sungLength(14.0))
        // Without word timing the whole line is the one being sung.
        assertEquals(3, LyricLine(0, 1.0, "one").sungLength(1.0))
    }

    @Test
    fun `YouTube Music's lyrics tab and text are found, and anything else isn't`() {
        fun tab(id: String) = JSONObject().put("tabRenderer", JSONObject().put("endpoint", JSONObject().put("browseEndpoint", JSONObject().put("browseId", id))))
        val next = JSONObject().put("contents", JSONObject().put("tabs", JSONArray().put(JSONObject().put("tabRenderer", JSONObject())).put(tab("MPLYt_x")).put(tab("MPTRt_x"))))
        assertEquals("MPLYt_x", InnerTube.lyricsPage(next))
        assertNull(InnerTube.lyricsPage(JSONObject().put("contents", JSONObject().put("tabs", JSONArray().put(tab("MPTRt_x"))))))
        val runs = JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Paper boats\r\non a lake")))
        val page = JSONObject().put("contents", JSONObject().put("musicDescriptionShelfRenderer", JSONObject().put("description", runs)))
        assertEquals("Paper boats\non a lake", InnerTube.lyricsText(page))
        assertNull(InnerTube.lyricsText(JSONObject().put("contents", JSONObject().put("messageRenderer", JSONObject()))))
    }
}
