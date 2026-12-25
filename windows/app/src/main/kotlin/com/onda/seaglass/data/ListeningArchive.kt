package com.onda.seaglass.data

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A play as the log and the archive write it. */
fun ListenEvent.toJson(): JSONObject = JSONObject().put("videoId", videoId).put("artist", artist).put("date", date)
    .put("listened", listened).put("skipped", skipped)
    .apply {
        length?.let { put("length", it) }
        title?.let { put("title", it) }
    }

/** A play read back, or null when it isn't one. */
fun listenEvent(json: JSONObject?): ListenEvent? {
    val videoId = json?.optString("videoId")?.takeIf { it.isNotEmpty() } ?: return null
    return ListenEvent(
        videoId = videoId,
        artist = json.optString("artist"),
        date = json.optLong("date"),
        listened = json.optDouble("listened", 0.0).takeIf { it.isFinite() } ?: 0.0,
        length = if (json.has("length")) json.optDouble("length").takeIf { it.isFinite() } else null,
        skipped = json.optBoolean("skipped"),
        title = json.optString("title").takeIf { it.isNotEmpty() },
    )
}

/**
 * The plays the listening log made room for (it keeps the last 3000, since it is written again after every
 * song): a line of JSON each, only added to, so that the year's recap has the whole year. Read only for the
 * recap, away from the main thread. The same file on Android and Windows.
 */
class ListeningArchive(private val file: File) {
    /**
     * Adds [events] at the end; false when they couldn't be written, and the log keeps them. Adding a play
     * twice is harmless (the app may close between this and the log's own writing): it is read once.
     */
    @Synchronized
    fun append(events: List<ListenEvent>): Boolean = events.isEmpty() || runCatching {
        file.parentFile?.mkdirs()
        // From a new line: the last one may have been cut short.
        val text = events.joinToString("\n", prefix = if (file.length() > 0) "\n" else "", postfix = "\n") { it.toJson().toString() }
        FileOutputStream(file, true).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
    }.isSuccess

    /** Every play archived, once each, from the oldest. A line that can't be read is skipped. */
    @Synchronized
    fun read(): List<ListenEvent> {
        if (!file.exists()) return emptyList()
        val events = ArrayList<ListenEvent>()
        runCatching {
            file.useLines { lines ->
                lines.filter { it.isNotBlank() }.forEach { line -> runCatching { JSONObject(line) }.getOrNull()?.let(::listenEvent)?.let(events::add) }
            }
        }
        return joined(events, emptyList())
    }

    /** Forgets songs removed from the history (all of them when null); false when the file couldn't be changed. */
    @Synchronized
    fun remove(videoIds: Set<String>?): Boolean = !file.exists() || runCatching {
        if (videoIds == null) {
            Files.deleteIfExists(file.toPath())
            return@runCatching
        }
        val all = read()
        val kept = all.filterNot { it.videoId in videoIds }
        if (kept.size == all.size) return@runCatching
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(kept.joinToString("") { it.toJson().toString() + "\n" })
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }.isSuccess

    companion object {
        /** The oldest plays of a log grown past [limit] by [margin] (so the archive isn't written after every song), or none. */
        fun overflow(events: List<ListenEvent>, limit: Int, margin: Int): List<ListenEvent> =
            if (events.size <= limit + margin) emptyList() else events.take(events.size - limit)

        /** The archive's plays and the log's, once each, from the oldest. */
        fun joined(archive: List<ListenEvent>, log: List<ListenEvent>): List<ListenEvent> =
            (archive + log).distinctBy { it.videoId to it.date }.sortedBy { it.date }
    }
}
