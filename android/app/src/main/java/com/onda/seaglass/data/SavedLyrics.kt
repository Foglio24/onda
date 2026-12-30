package com.onda.seaglass.data

import java.io.File
import java.util.Locale

/**
 * The lyrics kept with the downloaded songs ("Scarica anche i testi"), one .lrc file each: timed lines
 * as "[mm:ss.xxx]", timed words as "<mm:ss.xxx>word" (the extended LRC other players read), or the plain text.
 */
class SavedLyrics(private val folder: File) {
    fun load(videoId: String): LyricsState? =
        file(videoId)?.takeIf { it.exists() }?.let { file -> runCatching { decode(file.readText()) }.getOrNull() }

    /** Keeps [state], unless there is nothing in it: a miss would hide lyrics added later. */
    fun save(videoId: String, state: LyricsState) {
        val file = file(videoId) ?: return
        val text = encode(state).takeIf { it.isNotBlank() } ?: return
        runCatching {
            folder.mkdirs()
            val temporary = File(folder, "${file.name}.tmp")
            temporary.writeText(text)
            if (!temporary.renameTo(file)) {
                file.delete()
                temporary.renameTo(file)
            }
        }
    }

    fun remove(videoId: String) {
        file(videoId)?.delete()
    }

    fun removeAll() {
        folder.listFiles()?.filter { it.name.endsWith(".lrc") }?.forEach { it.delete() }
    }

    /** Only names made of an ID's characters: nothing outside the folder. The colon of the device's own songs isn't allowed in a name on Windows. */
    private fun file(videoId: String): File? = if (ID.matches(videoId)) File(folder, videoId.replace(':', '.') + ".lrc") else null

    companion object {
        private val ID = Regex("(local:)?[A-Za-z0-9_-]{1,64}")

        fun encode(state: LyricsState): String = when (state) {
            is LyricsState.Synced -> state.lines.joinToString("\n") { line ->
                "[${stamp(line.time)}]" + if (line.words.isEmpty()) line.text else line.words.joinToString("") { "<${stamp(it.time)}>${it.text}" }
            }
            is LyricsState.Plain -> state.text
            else -> ""
        }

        fun decode(text: String): LyricsState? {
            val lines = Lyrics.parseLrc(text)
            return if (lines.isNotEmpty()) LyricsState.Synced(lines) else text.takeIf { it.isNotBlank() }?.let { LyricsState.Plain(it) }
        }

        private fun stamp(seconds: Double): String {
            val milliseconds = Math.round(maxOf(0.0, seconds) * 1000)
            return String.format(Locale.ROOT, "%02d:%02d.%03d", milliseconds / 60_000, milliseconds / 1000 % 60, milliseconds % 1000)
        }
    }
}
