package com.onda.seaglass.update

/**
 * A release's notes (the Markdown GitHub keeps, written from windows/CHANGELOG.md), split into the blocks
 * "Novità della …" shows, as the iPhone's `ReleaseNoteBlock`: headings, bullets with their level, paragraphs.
 */
sealed interface ReleaseNoteBlock {
    data class Heading(val text: String) : ReleaseNoteBlock
    /** [level] 0 for top-level items, 1 for items nested under them, and so on (at most 3). */
    data class Bullet(val text: String, val level: Int) : ReleaseNoteBlock
    data class Paragraph(val text: String) : ReleaseNoteBlock

    companion object {
        fun parse(markdown: String): List<ReleaseNoteBlock> = markdown.lines().mapNotNull { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> null
                trimmed.startsWith("#") -> Heading(trimmed.trimStart('#').trim())
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    val indent = line.takeWhile { it == ' ' }.length
                    Bullet(trimmed.substring(2), minOf(indent / 2, 3))
                }
                else -> Paragraph(trimmed)
            }
        }

        /**
         * A block's text in parts, each bold or not (Markdown's `**…**`); the backticks around names are
         * dropped, the names kept.
         */
        fun spans(text: String): List<Pair<String, Boolean>> {
            val plain = text.replace("`", "")
            val parts = plain.split("**")
            return parts.mapIndexedNotNull { index, part -> part.takeIf { it.isNotEmpty() }?.let { it to (index % 2 == 1) } }
        }
    }
}
