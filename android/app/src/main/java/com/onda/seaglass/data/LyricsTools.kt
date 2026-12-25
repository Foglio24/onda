package com.onda.seaglass.data

/** The lyrics, with every line and word [seconds] later (earlier when negative). */
fun LyricsState.delayed(seconds: Double): LyricsState = when {
    seconds == 0.0 || this !is LyricsState.Synced -> this
    else -> LyricsState.Synced(
        lines.map { line -> line.copy(time = line.time + seconds, words = line.words.map { it.copy(time = it.time + seconds) }) },
    )
}

/**
 * "Tempo del testo": how much later a song's lyrics come than they were written, in seconds, for those that
 * run early or late on YouTube Music's recording. Kept for the last [MOST] songs changed. The same file on
 * Android and Windows.
 */
object LyricsDelays {
    const val STEP = 0.5
    const val LIMIT = 10.0
    private const val MOST = 500
    private val delays = LinkedHashMap<String, Double>()
    private var save: (String) -> Unit = {}

    /** [text] as it was given to [save] last time. */
    fun load(text: String?, save: (String) -> Unit) = synchronized(delays) {
        this.save = save
        delays.clear()
        text.orEmpty().lines().map { it.split('\t') }.filter { it.size == 2 }.forEach { (id, value) ->
            value.toDoubleOrNull()?.takeIf { it.isFinite() && it != 0.0 }?.let { delays[id] = it.coerceIn(-LIMIT, LIMIT) }
        }
    }

    operator fun get(videoId: String): Double = synchronized(delays) { delays[videoId] ?: 0.0 }

    operator fun set(videoId: String, seconds: Double) = save(
        synchronized(delays) {
            delays.remove(videoId)
            if (seconds.isFinite() && seconds != 0.0) delays[videoId] = seconds.coerceIn(-LIMIT, LIMIT)
            while (delays.size > MOST) delays.remove(delays.keys.first())
            delays.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        },
    )
}

/** The verse picked to share as an image: a few lines in a row. */
object Verse {
    const val MOST_LINES = 5

    /**
     * What is picked after tapping the line [index]: it stretches to it while no more than [MOST_LINES] lines
     * with words are in it, or starts again from there; tapping an end leaves it out.
     */
    fun toggled(verse: IntRange?, index: Int, lines: List<String>): IntRange? {
        if (lines.getOrNull(index).isNullOrBlank()) return verse
        if (verse == null) return index..index
        return when {
            verse.first == index && verse.last == index -> null
            index == verse.first -> (index + 1..verse.last).first { lines[it].isNotBlank() }..verse.last
            index == verse.last -> verse.first..(index - 1 downTo verse.first).first { lines[it].isNotBlank() }
            index in verse -> index..index
            else -> (minOf(index, verse.first)..maxOf(index, verse.last)).takeIf { text(it, lines).size <= MOST_LINES } ?: (index..index)
        }
    }

    /** Its lines, without the empty ones. */
    fun text(verse: IntRange, lines: List<String>): List<String> = verse.mapNotNull { lines.getOrNull(it)?.trim()?.takeIf(String::isNotEmpty) }
}
