package com.onda.seaglass.data

/**
 * "Scrivi o correggi il testo": the words as they are typed, one line under the other, put back on the times the lyrics had, as
 * the iPhone's LyricsEditing. The same file on Android and Windows.
 */
object LyricsEditing {
    /** The seconds between lines added after the last one. */
    private const val STEP = 3.0

    /** What the editor starts from: the lines without their times. */
    fun text(state: LyricsState?): String = when (state) {
        is LyricsState.Synced -> state.lines.joinToString("\n") { it.text }
        is LyricsState.Plain -> state.text
        else -> ""
    }

    /**
     * [state] with its words written again as [text]. Text with times of its own (.lrc) keeps those; lyrics that followed the
     * voice keep following it, unless they are other words altogether; null when nothing was written.
     */
    fun corrected(state: LyricsState?, text: String): LyricsState? {
        val timed = Lyrics.parseLrc(text)
        if (timed.isNotEmpty()) return LyricsState.Synced(timed)
        val plain = text.replace("\r\n", "\n").trim().ifEmpty { return null }
        val kept = (state as? LyricsState.Synced)?.let { retimed(it.lines, plain.split('\n')) }
        return if (kept != null) LyricsState.Synced(kept) else LyricsState.Plain(plain)
    }

    private fun retimed(old: List<LyricLine>, rows: List<String>): List<LyricLine>? {
        val new = rows.map { it.trim() }
        val same = common(old.map { it.text }, new)
        val anchors = same.count { new[it.second].isNotEmpty() }
        val count = new.count { it.isNotEmpty() }
        // Other words with another number of lines: their times would be made up.
        if (old.count { it.text.isNotEmpty() } != count && (anchors == 0 || anchors * 3 < count)) return null

        val result = ArrayList<LyricLine>()
        fun add(time: Double, text: String, words: List<LyricWord> = emptyList()) {
            result += LyricLine(result.size, time, text, words)
        }
        var fromOld = 0
        var fromNew = 0
        for ((oldEnd, newEnd) in same + (old.size to new.size)) {
            // The lines that changed between two that didn't: one for one, then the added ones in the time that's left.
            val before = old.subList(fromOld, oldEnd).filter { it.text.isNotEmpty() }
            val after = new.subList(fromNew, newEnd).filter { it.isNotEmpty() }
            before.zip(after).forEach { (line, text) -> add(line.time, text, words(line, text)) }
            val added = after.drop(before.size)
            if (added.isNotEmpty()) {
                val start = result.lastOrNull()?.time ?: 0.0
                val gap = if (oldEnd < old.size) maxOf(0.0, old[oldEnd].time - start) / (added.size + 1) else STEP
                added.forEachIndexed { position, text -> add(start + gap * (position + 1), text) }
            }
            if (oldEnd < old.size) add(old[oldEnd].time, old[oldEnd].text, old[oldEnd].words)
            fromOld = oldEnd + 1
            fromNew = newEnd + 1
        }
        return result
    }

    /** The times of the line's words, for a line written again with as many words. */
    private fun words(line: LyricLine, text: String): List<LyricWord> {
        val new = text.split(' ').filter { it.isNotEmpty() }
        if (line.words.isEmpty() || new.size != line.words.size || new.joinToString(" ") != text) return emptyList()
        return line.words.zip(new).mapIndexed { index, (word, written) -> LyricWord(word.time, if (index == new.lastIndex) written else "$written ") }
    }

    /** The longest run of lines that are the same in both, in order: their places in each. */
    private fun common(old: List<String>, new: List<String>): List<Pair<Int, Int>> {
        val longest = Array(old.size + 1) { IntArray(new.size + 1) }
        for (i in old.indices.reversed()) for (j in new.indices.reversed()) {
            longest[i][j] = if (old[i] == new[j]) longest[i + 1][j + 1] + 1 else maxOf(longest[i + 1][j], longest[i][j + 1])
        }
        val result = ArrayList<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < old.size && j < new.size) {
            when {
                old[i] == new[j] -> result += i++ to j++
                longest[i + 1][j] >= longest[i][j + 1] -> i++
                else -> j++
            }
        }
        return result
    }
}
