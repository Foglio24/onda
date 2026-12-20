package com.onda.seaglass.update

import kotlin.test.Test
import kotlin.test.assertEquals

/** "Novità della …": the notes split as the iPhone's ReleaseNoteBlock does. */
class ReleaseNotesTest {
    @Test
    fun headingsBulletsAndParagraphs() {
        val notes = """
            ### Added
            - **Anteprima del testo** in the panel.
              - Nested detail.

            A closing paragraph with `listening.json`.
        """.trimIndent()
        assertEquals(
            listOf(
                ReleaseNoteBlock.Heading("Added"),
                ReleaseNoteBlock.Bullet("**Anteprima del testo** in the panel.", 0),
                ReleaseNoteBlock.Bullet("Nested detail.", 1),
                ReleaseNoteBlock.Paragraph("A closing paragraph with `listening.json`."),
            ),
            ReleaseNoteBlock.parse(notes),
        )
    }

    @Test
    fun boldPartsAndNamesWithoutBackticks() {
        assertEquals(listOf("Anteprima del testo" to true, " in the panel" to false), ReleaseNoteBlock.spans("**Anteprima del testo** in the panel"))
        assertEquals(listOf("Saved in listening.json." to false), ReleaseNoteBlock.spans("Saved in `listening.json`."))
    }
}
