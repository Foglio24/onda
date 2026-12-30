package com.onda.seaglass.data

import java.text.Normalizer

/** "Cerca nelle impostazioni": whether a setting is one of those looked for, as on the iPhone. The same file on Android and Windows. */
object SettingsSearch {
    /** Every word typed is somewhere in the [titles], whatever its case and accents. Nothing typed finds nothing. */
    fun matches(query: String, titles: List<String>): Boolean {
        val words = folded(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        val text = folded(titles.joinToString("\n"))
        return words.isNotEmpty() && words.all { it in text }
    }

    private val marks = Regex("\\p{Mn}+")

    private fun folded(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(marks, "").lowercase().replace('’', '\'')
}
