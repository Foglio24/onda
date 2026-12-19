package com.onda.seaglass

import com.onda.seaglass.core.L10n
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every text the app shows has a translation in every language, as the iPhone app's
 * check_localization.py checks: in the iPhone's tables or in assets/l10n-android, with the same
 * format specifiers as its Italian key.
 */
class L10nCheck {
    private val languages = listOf("en", "fr", "es", "de", "pt", "zh-Hans", "ja", "ru", "tr", "ar")
    private val specifier = Regex("""%(\d+\$)?(@|lld|ld|d|s)""")

    private fun keysInCode(): Set<String> {
        val keys = HashSet<String>()
        val call = Regex("""\btr\(\s*"((?:[^"\\]|\\.)*)"""")
        val conditional = Regex("""\btr\(if \([^)]*\) "((?:[^"\\]|\\.)*)" else "((?:[^"\\]|\\.)*)"\)""")
        File("src/main/java").walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            call.findAll(text).forEach { keys += it.groupValues[1] }
            conditional.findAll(text).forEach { keys += it.groupValues[1]; keys += it.groupValues[2] }
        }
        return keys.map { key ->
            key.replace("\\\"", "\"").replace("\\n", "\n")
                .replace(Regex("""\\u([0-9a-fA-F]{4})""")) { m -> m.groupValues[1].toInt(16).toChar().toString() }
        }
            // Keys built at run time ("%@" alone, string templates) aren't text to translate.
            .filter { key -> key.any(Char::isLetter) && '$' !in key }.toSet()
    }

    @Test
    fun everyTextIsTranslated() {
        val keys = keysInCode()
        assertTrue("found the app's texts: ${keys.size}", keys.size > 100)
        val problems = mutableListOf<String>()
        for (language in languages) {
            val table = L10n.parse(File("../../Seaglass/Resources/$language.lproj/Localizable.strings").readText()) +
                L10n.parse(File("src/main/assets/l10n-android/$language.strings").readText())
            for (key in keys.sorted()) {
                val value = table[key]
                if (value == null) {
                    problems += "$language: \"$key\" has no translation"
                } else if (specifier.findAll(key).map { it.value }.toList() != specifier.findAll(value).map { it.value }.toList()) {
                    problems += "$language: \"$key\" → \"$value\" has other format specifiers"
                }
            }
        }
        assertTrue(problems.take(40).joinToString("\n"), problems.isEmpty())
    }
}
