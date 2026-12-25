package com.onda.seaglass

import com.onda.seaglass.data.LyricsRomanizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Lyrics written in Latin letters: how each alphabet is read, and when there's nothing to write. */
class LyricsRomanizerCheck {
    private fun one(line: String, vararg others: String): String? = LyricsRomanizer.romanize(listOf(line) + others)?.first()

    private fun check(vararg words: Pair<String, String>) = words.forEach { (word, latin) -> assertEquals(word, latin, one(word)) }

    @Test
    fun russian() = check(
        "Привет, мир!" to "Privet, mir!", "ещё" to "yeshchyo", "Ещё" to "Yeshchyo", "моё" to "moyo", "съешь" to "syesh", "объявление" to "obyavleniye",
        "ЩИ" to "SHCHI", "Щука" to "Shchuka", "мы это" to "my eto", "хочу" to "khochu", "жизнь" to "zhizn",
    )

    @Test
    fun otherCyrillic() {
        assertEquals("Kyiv", one("Київ"))
        assertEquals("Yizhak i gudzyk", one("Їжак і ґудзик"))
        assertEquals("holos", one("голос", "є"))
        assertEquals("shtarkel", one("щъркел"))
        assertEquals("agal", one("ъгъл"))
        assertEquals("Ljubav, džep, čovek, život", one("Љубав, џеп, човек, живот"))
        assertEquals("the song's other lines say which language it is", "h", one("г", "її"))
    }

    @Test
    fun greek() = check(
        "Καλημέρα" to "Kalimera", "ευχαριστώ" to "efcharisto", "αύριο" to "avrio", "αυτό" to "afto", "ουρανός" to "ouranos",
        "Μάιος" to "Maios", "άγγελος" to "angelos", "Μπαμπάς" to "Bampas", "ψυχή" to "psychi", "Θάλασσα" to "Thalassa", "ντύσου" to "dysou",
    )

    @Test
    fun korean() = check(
        "사랑해" to "saranghae", "안녕하세요" to "annyeonghaseyo", "같이" to "gachi", "좋아" to "joa", "좋고" to "joko", "신라" to "silla",
        "한국말" to "hangungmal", "음악" to "eumak", "독립" to "dongnip", "없어" to "eopseo", "읽어" to "ilgeo", "밖에" to "bakke",
        "있어" to "isseo", "값" to "gap", "노래" to "norae", "별빛" to "byeolbit", "많이" to "mani", "싫어" to "sireo", "못해" to "motae",
        "축하" to "chuka", "십리" to "simni", "너의 꿈" to "neoui kkum", "좋네" to "jonne",
    )

    @Test
    fun onlyTheLinesThatNeedIt() {
        assertEquals(listOf("saranghae baby", "", ""), LyricsRomanizer.romanize(listOf("사랑해 baby", "oh oh", "")))
        assertNull("nothing to write", LyricsRomanizer.romanize(listOf("una riga", "déjà vu", "")))
        assertNull("nor for vowels nobody writes", LyricsRomanizer.romanize(listOf("سلام", "שלום")))
    }

    @Test
    fun chineseOnlyWhereTheSystemReadsIt() {
        assertNull(LyricsRomanizer.romanize(listOf("你好")))
        assertEquals(listOf("[你好]"), LyricsRomanizer.romanize(listOf("你好")) { "[$it]" })
        assertNull("Japanese isn't read as Chinese", LyricsRomanizer.romanize(listOf("世界", "あなたの")) { "[$it]" })
    }
}
