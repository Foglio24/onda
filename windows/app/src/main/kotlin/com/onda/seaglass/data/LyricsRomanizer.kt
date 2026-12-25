package com.onda.seaglass.data

import java.text.Normalizer

/**
 * "Testo in lettere latine": Cyrillic, Greek and Korean lyrics as they sound, by tables of our own, so they
 * read the same on every device; Chinese in pinyin where the system can write it. Japanese isn't offered here:
 * its kanji need a dictionary. Nor are Arabic and Hebrew, which don't write their short vowels. The same file
 * on Android and Windows.
 */
object LyricsRomanizer {
    /**
     * Each of [lines] in Latin letters, empty where the line already is; null when no line needs it. [pinyin]
     * writes Chinese; without it Chinese isn't offered.
     */
    fun romanize(lines: List<String>, pinyin: ((String) -> String)? = null): List<String>? {
        val all = lines.joinToString("\n")
        val han = all.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        // A song with any kana is Japanese, whichever its other characters are.
        if (all.any { it in '\u3040'..'\u30ff' }) return null
        val cyrillic = cyrillicTable(all)
        val result = lines.map { line ->
            var text = line
            if (text.any(::isHangul)) text = korean(text)
            if (text.any(::isCyrillic)) text = cyrillic(text, cyrillic)
            if (text.any(::isGreek)) text = greek(text)
            if (han && pinyin != null && text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }) text = pinyin(text)
            if (text == line) "" else text
        }
        return result.takeIf { all -> all.any { it.isNotEmpty() } }
    }

    // MARK: Cyrillic

    private fun isCyrillic(char: Char) = char in '\u0400'..'\u04ff'

    private class Cyrillic(val letters: Map<Char, String>, val russian: Boolean = false)

    private val common = letters(
        "а a б b в v г g д d е e ж zh з z и i й y к k л l м m н n о o п p р r с s т t у u ф f х kh ц ts ч ch ш sh щ shch ъ - ы y ь - э e ю yu я ya ё yo " +
            "і i ї yi є ye ґ g ў u ј j љ lj њ nj ћ ć ђ đ џ dž ѓ gj ќ kj ѕ dz",
    )
    private val russian = Cyrillic(common, russian = true)
    private val ukrainian = Cyrillic(common + letters("г h и y х kh"))
    private val bulgarian = Cyrillic(common + letters("щ sht ъ a ь y х h"))
    private val serbian = Cyrillic(common + letters("ж ž ч č ш š ц c х h"))

    private fun letters(pairs: String): Map<Char, String> =
        pairs.split(' ').chunked(2).associate { (letter, latin) -> letter[0] to if (latin == "-") "" else latin }

    /** The language, by the letters only it uses; Russian otherwise. */
    private fun cyrillicTable(text: String): Cyrillic {
        val lower = text.lowercase()
        return when {
            lower.any { it in "їєґ" } || (lower.any { it == 'і' } && lower.none { it in "ыэё" }) -> ukrainian
            lower.any { it in "јљњћђџѓќѕ" } -> serbian
            lower.none { it in "ыэё" } && Regex("ъ(?![еёюя])").containsMatchIn(lower) -> bulgarian
            else -> russian
        }
    }

    private fun cyrillic(text: String, table: Cyrillic): String = buildString {
        for ((index, char) in text.withIndex()) {
            val lower = char.lowercaseChar()
            var latin = table.letters[lower]
            if (latin == null) {
                append(char)
                continue
            }
            val before = text.getOrNull(index - 1)?.lowercaseChar()
            // Russian е is "ye" at the start of a word and after a vowel or a sign; Ukrainian ї is "i" after и (Kyiv).
            if (table.russian && lower == 'е' && (before == null || !isCyrillic(before) || before in "аеёиоуыэюяъь")) latin = "ye"
            if (lower == 'ї' && before == 'и') latin = "i"
            append(cased(latin, char, text.getOrNull(index + 1), text.getOrNull(index - 1)))
        }
    }

    /** [latin] with [source]'s case: all of it when the letters beside are capitals too. */
    private fun cased(latin: String, source: Char, next: Char?, before: Char?): String = when {
        !source.isUpperCase() || latin.isEmpty() -> latin
        next?.isUpperCase() == true || (next?.isLetter() != true && before?.isUpperCase() == true) -> latin.uppercase()
        else -> latin.replaceFirstChar { it.uppercaseChar() }
    }

    // MARK: Greek

    private fun isGreek(char: Char) = char in '\u0370'..'\u03ff' || char in '\u1f00'..'\u1fff'

    private val greekLetters = letters(
        "α a β v γ g δ d ε e ζ z η i θ th ι i κ k λ l μ m ν n ξ x ο o π p ρ r σ s ς s τ t υ y φ f χ ch ψ ps ω o",
    )
    private const val VOICELESS = "θκξπσςτφχψ"
    private const val ACUTE = '\u0301'

    private fun greek(text: String): String {
        // Apart from its accents, which say where a pair of vowels isn't one sound (άυ, αϊ).
        class Letter(val base: Char, val marks: String)
        val letters = ArrayList<Letter>()
        for (char in Normalizer.normalize(text, Normalizer.Form.NFD)) {
            if (Character.getType(char) == Character.NON_SPACING_MARK.toInt() && letters.isNotEmpty()) {
                letters[letters.size - 1] = letters.last().let { Letter(it.base, it.marks + char) }
            } else {
                letters += Letter(char, "")
            }
        }
        val result = StringBuilder()
        var index = 0
        while (index < letters.size) {
            val letter = letters[index]
            val char = letter.base.lowercaseChar()
            val next = letters.getOrNull(index + 1)
            val following = next?.base?.lowercaseChar()
            val starts = index == 0 || !isGreek(letters[index - 1].base)
            val pair = if (next == null || ACUTE in letter.marks || '\u0308' in next.marks) null else when ("$char$following") {
                "ου" -> "ou"
                "αυ", "ευ", "ηυ" -> {
                    val after = letters.getOrNull(index + 2)?.base?.lowercaseChar()
                    greekLetters.getValue(char) + if (after == null || !isGreek(after) || after in VOICELESS) "f" else "v"
                }
                "γγ" -> "ng"
                "γξ" -> "nx"
                "γχ" -> "nch"
                "μπ" -> if (starts) "b" else "mp"
                "ντ" -> if (starts) "d" else "nt"
                "γκ" -> if (starts) "g" else "gk"
                else -> null
            }
            val latin = pair ?: greekLetters[char]
            if (latin == null) {
                result.append(letter.base).append(letter.marks)
            } else {
                result.append(cased(latin, letter.base, letters.getOrNull(index + if (pair == null) 1 else 2)?.base, letters.getOrNull(index - 1)?.base))
            }
            index += if (pair == null) 1 else 2
        }
        return Normalizer.normalize(result, Normalizer.Form.NFC)
    }

    // MARK: Korean (the Revised Romanization, as it is spoken)

    private fun isHangul(char: Char) = char in '\uac00'..'\ud7a3'

    private val initials = "g kk n d tt r m b pp s ss - j jj ch k t p h".split(' ').map { if (it == "-") "" else it }
    private val vowels = "a ae ya yae eo e yeo ye o wa wae oe yo u wo we wi yu eu ui i".split(' ')

    /** A syllable's last consonants: how they close it, and what is left to close it and what moves on before a vowel. */
    private class Final(val closed: String, val stays: String, val moves: String, val h: Boolean = false)

    private val finals = listOf(
        Final("", "", ""), Final("k", "", "g"), Final("k", "", "kk"), Final("k", "k", "s"), Final("n", "", "n"), Final("n", "n", "j"),
        Final("n", "", "n", h = true), Final("t", "", "d"), Final("l", "", "r"), Final("k", "l", "g"), Final("m", "l", "m"), Final("l", "l", "b"),
        Final("l", "l", "s"), Final("l", "l", "t"), Final("p", "l", "p"), Final("l", "", "r", h = true), Final("m", "", "m"), Final("p", "", "b"),
        Final("p", "p", "s"), Final("t", "", "s"), Final("t", "", "ss"), Final("ng", "ng", ""), Final("t", "", "j"), Final("t", "", "ch"),
        Final("k", "", "k"), Final("t", "", "t"), Final("p", "", "p"), Final("", "", "", h = true),
    )

    private fun korean(text: String): String = buildString {
        /** What the next syllable starts with, when the one before changed it. */
        var carried: String? = null
        for ((index, char) in text.withIndex()) {
            if (!isHangul(char)) {
                append(char)
                carried = null
                continue
            }
            val code = char.code - 0xac00
            append(carried ?: initials[code / 588])
            carried = null
            append(vowels[code % 588 / 28])
            val final = finals[code % 28]
            val next = text.getOrNull(index + 1)?.takeIf(::isHangul)?.let { it.code - 0xac00 }
            if (next == null) {
                append(final.closed)
                continue
            }
            val start = initials[next / 588]
            val (close, open) = joined(final, start, beforeI = next % 588 / 28 == 20)
            append(close)
            carried = open
        }
    }

    /** How [final] and the next syllable's [start] sound together: what closes the first, what opens the second. */
    private fun joined(final: Final, start: String, beforeI: Boolean): Pair<String, String> {
        if (start.isEmpty()) {
            // 같이 is "gachi": t and d soften before "i".
            val moves = if (beforeI && final.stays != "l") mapOf("d" to "ji", "t" to "chi")[final.moves]?.dropLast(1) ?: final.moves else final.moves
            return final.stays to moves
        }
        if (final.h) {
            val closed = final.closed
            return when (start) {
                "g" -> closed to "k"
                "d" -> closed to "t"
                "j" -> closed to "ch"
                "s" -> closed to "ss"
                "n" -> if (closed == "l") "l" to "l" else "n" to "n"
                else -> closed to start
            }
        }
        val closed = final.closed
        return when {
            start == "h" && final.moves == "j" -> final.stays to "ch"
            start == "h" && closed in setOf("k", "t", "p") -> (if (final.stays == "l") "l" else "") to closed
            start == "n" || start == "m" -> when {
                closed == "k" -> "ng" to start
                closed == "t" -> "n" to start
                closed == "p" -> "m" to start
                closed == "l" && start == "n" -> "l" to "l"
                else -> closed to start
            }
            start == "r" -> when (closed) {
                "" -> "" to "r"
                "k" -> "ng" to "n"
                "t" -> "n" to "n"
                "p" -> "m" to "n"
                "n", "l" -> "l" to "l"
                else -> closed to "n"
            }
            else -> closed to start
        }
    }
}
