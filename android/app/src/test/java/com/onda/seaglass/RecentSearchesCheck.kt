package com.onda.seaglass

import com.onda.seaglass.data.RecentSearches
import com.onda.seaglass.data.RecentSearches.Entry
import com.onda.seaglass.data.RecentSearches.Kind
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.Track
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Ricerche recenti" as on the iPhone: what was picked, with its cover, and the searches of earlier versions kept. */
class RecentSearchesCheck {
    private val song = Track("abc123", "Instant Crush", listOf("Daft Punk", "Julian Casablancas"), artworkUrl = "https://lh3.example/x=w60-h60")
    private val artist = MusicItem(MusicItem.Kind.ARTIST, "UCdaft", "Daft Punk", "Artista", "https://lh3.example/a")

    @Test
    fun earlierVersionsSearchesAreKept() {
        // Before 0.8.0 only the texts were saved, under search.recent.
        val entries = RecentSearches.decode(null, """["daft punk"," Daft Punk ","queen",""]""")
        assertEquals(listOf("daft punk", "queen"), entries.map { it.title })
        assertTrue(entries.all { it.kind == Kind.QUERY })
        // Once the new history exists, the old list isn't read again.
        assertEquals(emptyList<Entry>(), RecentSearches.decode("[]", """["queen"]"""))
    }

    @Test
    fun picksComeFirstWithTheirCover() {
        var entries = RecentSearches.adding(emptyList(), Entry.query("daft punk"))
        entries = RecentSearches.adding(entries, Entry.song(song))
        entries = RecentSearches.adding(entries, requireNotNull(Entry.item(artist)))
        entries = RecentSearches.adding(entries, Entry.song(song))
        assertEquals(listOf("song:abc123", "artist:UCdaft", "query:daft punk"), entries.map { it.id })
        assertEquals("https://lh3.example/x=w120-h120", entries[0].artworkUrl)
        assertEquals("UCdaft", entries[1].item?.id)
        assertNull(entries[2].item)
        // At most 20.
        val many = (1..30).fold(emptyList<Entry>()) { list, n -> RecentSearches.adding(list, Entry.query("q$n")) }
        assertEquals(RecentSearches.LIMIT, many.size)
        assertEquals("q30", many.first().title)
    }

    @Test
    fun savedAndReadBack() {
        val entries = listOf(Entry.song(song), requireNotNull(Entry.item(artist)), Entry.query("queen"))
        val read = RecentSearches.decode(RecentSearches.encode(entries), null)
        assertEquals(entries, read)
        // Older versions find the searches sent, as texts.
        val legacy = JSONArray(RecentSearches.encodeLegacy(entries))
        assertEquals(1, legacy.length())
        assertEquals("queen", legacy.getString(0))
        // A broken or unknown entry is skipped, not a crash.
        val mixed = """[{"kind":"song","key":"x"},{"kind":"radio","key":"y"},{"kind":"query","key":"ok","title":"ok"}]"""
        assertEquals(listOf("query:ok"), RecentSearches.decode(mixed, null).map { it.id })
        assertEquals(emptyList<Entry>(), RecentSearches.decode("not json", null))
    }
}
