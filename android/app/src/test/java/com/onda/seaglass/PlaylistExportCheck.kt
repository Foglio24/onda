package com.onda.seaglass

import com.onda.seaglass.data.PlaylistExport
import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.data.PlaylistImportFile
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Playlists written to a file and read back, as on the iPhone and Windows. */
class PlaylistExportCheck {
    private val first = Track("dQw4w9WgXcQ", "One, \"Two\"", listOf("Tyler, The Creator", "Kali Uchis"), "A\nB", 213.5, "https://lh3.googleusercontent.com/abc=w120-h120")
    private val second = Track("abcdefghi_-", "Città 日本", listOf("Björk"))
    private val own = Track("local-0123456789abcdef", "Registrazione", listOf("Io"))

    @Test
    fun aPlaylistComesBackTheSame() {
        val file = PlaylistExport.csv(listOf(first, second, own))
        val source = PlaylistImportFile.read(file, "Estate 2026.csv").single()
        assertEquals("Estate 2026", source.name)
        assertEquals(listOf(first, second, null), source.rows.map { it.known })
        assertEquals("Registrazione", source.rows[2].title)
        assertFalse(String(file).contains("local-"))
    }

    @Test
    fun theLibraryComesBackTheSame() {
        val file = PlaylistExport.library(listOf(second), "Preferiti", listOf(Playlist(name = "Estate", tracks = listOf(first, own)), Playlist(name = "Vuota", tracks = emptyList())))
        val lists = PlaylistImportFile.read(file, "Seaglass.json")
        assertEquals(listOf("Preferiti", "Estate", "Vuota"), lists.map { it.name })
        assertEquals(listOf(listOf(second), listOf(first, null), emptyList()), lists.map { list -> list.rows.map { it.known } })
    }

    @Test
    fun nothingIsSearchedForAKnownRecording() = runBlocking {
        val rows = PlaylistImportFile.read(PlaylistExport.csv(listOf(first, own)), "x.csv").single().rows
        val asked = ArrayList<String>()
        val found = PlaylistImport.lookUp(rows, progress = {}) { row -> synchronized(asked) { asked += row.title }; null }
        assertEquals(listOf(first, null), found.map { it.track })
        assertEquals(listOf("Registrazione"), asked)
    }

    @Test
    fun aForeignFileBringsNothingElse() {
        val text = "Track Name,Artist Name(s),YouTube ID,Cover\r\nX,Y,../../../etc,http://evil.example/a.png\r\nZ,Y,dQw4w9WgXcQ,https://evil.example/ytimg.com\r\n"
        val rows = PlaylistImportFile.read(text.toByteArray(), "x.csv").single().rows
        assertNull(rows[0].known)
        assertEquals("dQw4w9WgXcQ", rows[1].known?.videoId)
        assertNull(rows[1].known?.artworkUrl)
    }

    @Test
    fun aNameBecomesAFiles() {
        assertEquals("AC-DC- -live--", PlaylistExport.fileName("AC/DC: \"live\"?"))
        assertEquals("Playlist", PlaylistExport.fileName(" .. "))
        assertEquals("Estate 2026", PlaylistExport.fileName("Estate 2026"))
    }
}
