package com.onda.seaglass

import com.onda.seaglass.data.SettingsSearch
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Cerca nelle impostazioni", as on the iPhone (Tools/SettingsSearchCheck). Its list of settings: Tools/check_settings_search.py. */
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
}
