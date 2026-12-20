package com.onda.seaglass.data

import com.onda.seaglass.core.L10n
import kotlin.test.Test
import kotlin.test.assertEquals

/** The player's "Riconoscimenti": the song's artists first, then each person in the credits once, with all of their roles. */
class SongPeopleTest {
    @Test
    fun artistsFirstEachPersonOnce() {
        L10n.load("it")
        val details = SongDetails(
            credits = listOf(
                "Compositore" to listOf("Anna Rossi", "Marco Bianchi"),
                "Produttore" to listOf("marco bianchi"),
                "Interprete" to listOf("Duo Esempio"),
            ),
        )
        val people = details.people(listOf("Duo Esempio", " "))
        assertEquals(listOf("Duo Esempio", "Anna Rossi", "Marco Bianchi"), people.map { it.first })
        assertEquals(listOf("Artista principale", "Interprete"), people[0].second, "the artist keeps their own roles too")
        assertEquals(listOf("Compositore", "Produttore"), people[2].second, "the same name in another case is the same person")
        assertEquals(listOf("Duo Esempio"), SongDetails().people(listOf("Duo Esempio")).map { it.first }, "no credits: the artists alone")
    }
}
