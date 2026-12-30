package com.onda.seaglass.data

import com.onda.seaglass.ui.pages.settingsTopics
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Cerca nelle impostazioni", as on the iPhone. */
class SettingsSearchTest {
    @Test
    fun whatIsTypedFindsTheSettings() {
        fun finds(query: String, title: String) = SettingsSearch.matches(query, listOf(title))
        assertTrue(finds("bassi", "Passaggio dei bassi") && finds("  BASSI passaggio ", "Passaggio dei bassi"))
        assertTrue(finds("qualita", "Qualità") && finds("mélange", "Melange"))
        assertTrue(finds("dell’inter", "Stile dell'interfaccia"))
        assertTrue(finds("歌詞", "歌詞のソース") && finds("ＷＩ", "Wi-Fi"))
        assertTrue(!finds("bassi alti", "Passaggio dei bassi") && !finds("", "Audio") && !finds("  ", "Audio"))
        assertTrue(SettingsSearch.matches("audio zoom", listOf("Audio", "Zoom")))
    }

    /** Every switch and choice of the page is in the search's list, and the topics are the page's. */
    @Test
    fun noSettingIsMissing() {
        val source = File("src/main/kotlin/com/onda/seaglass/ui/pages/SettingsPages.kt").readText()
        val list = source.substringAfter("internal fun settingsTopics()").substringBefore("\n)\n")
        fun titles(pattern: String, text: String) = Regex(pattern).findAll(text).map { it.groupValues[1] }.toSet()
        val listed = titles("tr\\(\"([^\"]+)\"\\)", list)
        val page = source.replace(list, "").substringBefore("fun AccountPage()")
        val shown = titles("(?:Toggle|Choice)\\(\\s*tr\\(\"([^\"]+)\"\\)", page)
        assertTrue(shown.size > 20, "the page was read: $shown")
        assertEquals(emptySet(), shown - listed, "settings that the search doesn't know")
        val topics = titles("Topic\\((?:tr\\()?\"([^\"]+)\"", page)
        assertEquals(settingsTopics().size, topics.size, "the topics of the page: $topics")
    }
}
