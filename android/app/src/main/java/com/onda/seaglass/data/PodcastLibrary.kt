package com.onda.seaglass.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The podcasts the user follows and where they are in each episode. The iPhone's rules (PodcastLibrary.swift); the same file
 * on Android and Windows.
 */
data class PodcastShelfState(
    val followed: List<PodcastShow> = emptyList(),
    /** Episodes played, the last first: "Continua ad ascoltare" and the player's chapters. */
    val recent: List<PodcastEpisode> = emptyList(),
    val progress: Map<String, Progress> = emptyMap(),
) {
    /** Seconds. [length] is the exact one, once the player knows it. */
    data class Progress(val position: Double = 0.0, val length: Double? = null, val finished: Boolean = false)

    fun isFollowing(id: String) = followed.any { it.id == id }

    fun toggleFollow(show: PodcastShow) =
        copy(followed = if (isFollowing(show.id)) followed.filterNot { it.id == show.id } else listOf(show) + followed)

    /** An episode starts playing: it goes first. A search result knows less than the show's page: what was known stays. */
    fun played(episode: PodcastEpisode): PodcastShelfState {
        val known = episode(episode.videoId)
        val merged = if (known == null) episode else episode.copy(
            showId = episode.showId ?: known.showId, notes = episode.notes ?: known.notes, listedLength = episode.listedLength ?: known.listedLength,
            date = episode.date ?: known.date, artworkUrl = episode.artworkUrl ?: known.artworkUrl,
            showArtworkUrl = episode.showArtworkUrl ?: known.showArtworkUrl,
        )
        return copy(recent = (listOf(merged) + recent.filterNot { it.videoId == episode.videoId }).take(RECENT))
    }

    fun episode(videoId: String?) = recent.firstOrNull { it.videoId == videoId }

    /** Episodes started and not finished, the last played first. */
    val inProgress: List<PodcastEpisode> get() = recent.filter { progress[it.videoId]?.let { saved -> !saved.finished && saved.position > 0 } == true }

    /** How far into an episode (0…1), null if never started. */
    fun fraction(episode: PodcastEpisode): Float? {
        val saved = progress[episode.videoId] ?: return null
        if (saved.finished) return 1f
        val length = (saved.length ?: episode.listedLength)?.takeIf { it > 0 } ?: return null
        return (saved.position / length).coerceIn(0.0, 1.0).toFloat()
    }

    fun isFinished(videoId: String) = progress[videoId]?.finished == true

    /** Where an episode starts again: where it was left, or the start (null) once finished, or nearly. */
    fun startTime(videoId: String?): Double? {
        val saved = progress[videoId]?.takeIf { !it.finished && it.position > 10 } ?: return null
        if (saved.length != null && saved.position > saved.length - ENDING) return null
        // A few seconds back, to pick up the thread.
        return (saved.position - 3).coerceAtLeast(0.0)
    }

    /** From the player, every few seconds and on pause. */
    fun note(videoId: String, position: Double, length: Double?): PodcastShelfState {
        var saved = progress[videoId] ?: Progress()
        if (length != null && length > 0) saved = saved.copy(length = length)
        // Back at the start after the end (the player rewinds): still finished. Listening again, further in, makes it unfinished.
        if (saved.finished && position <= 10) return this
        // Within the last half minute (the credits, the outro): finished.
        saved = saved.copy(position = position, finished = saved.length != null && position >= saved.length - ENDING)
        return copy(progress = progress + (videoId to saved))
    }

    fun finished(videoId: String, finished: Boolean): PodcastShelfState {
        val saved = progress[videoId] ?: Progress()
        return copy(progress = progress + (videoId to saved.copy(finished = finished, position = if (finished) saved.position else 0.0)))
    }

    fun toJson(): JSONObject = JSONObject()
        .put("followed", JSONArray().also { array -> followed.forEach { array.put(it.toJson()) } })
        .put("recent", JSONArray().also { array -> recent.forEach { array.put(it.toJson()) } })
        .put("progress", JSONObject().also { json ->
            for ((id, saved) in progress) json.put(id, JSONObject().put("position", saved.position).putOpt("length", saved.length).put("finished", saved.finished))
        })

    companion object {
        private const val RECENT = 100
        private const val ENDING = 30.0

        fun of(json: JSONObject): PodcastShelfState {
            fun <T : Any> list(key: String, read: (JSONObject?) -> T?): List<T> {
                val array = json.optJSONArray(key) ?: return emptyList()
                return (0 until array.length()).mapNotNull { read(array.optJSONObject(it)) }
            }
            val progress = json.optJSONObject("progress") ?: JSONObject()
            return PodcastShelfState(
                list("followed") { PodcastShow.of(it) }, list("recent") { PodcastEpisode.of(it) },
                buildMap {
                    for (id in progress.keys()) {
                        val saved = progress.optJSONObject(id) ?: continue
                        put(id, Progress(saved.optDouble("position", 0.0).takeIf { it.isFinite() } ?: 0.0, saved.optDouble("length").takeIf { it.isFinite() }, saved.optBoolean("finished")))
                    }
                },
            )
        }
    }
}

/** [PodcastShelfState], kept on this device. */
object PodcastLibrary {
    /** The position is noted every few seconds while playing; the file is written at most this often, and on pause. */
    private const val SAVE_INTERVAL = 30_000L

    private var file: File? = null
    private var savedAt = 0L
    private var unsaved = false
    private val _state = MutableStateFlow(PodcastShelfState())
    val state: StateFlow<PodcastShelfState> = _state

    fun init(file: File) {
        this.file = file
        file.parentFile?.mkdirs()
        runCatching { _state.value = PodcastShelfState.of(JSONObject(file.readText())) }
    }

    // (The player notes the place from its own thread on Windows: one change at a time.)
    @Synchronized fun toggleFollow(show: PodcastShow) = change(_state.value.toggleFollow(show))
    @Synchronized fun played(episode: PodcastEpisode) = change(_state.value.played(episode))
    @Synchronized fun setFinished(videoId: String, finished: Boolean) = change(_state.value.finished(videoId, finished))

    @Synchronized fun note(videoId: String, position: Double, length: Double?) {
        val now = _state.value.note(videoId, position, length)
        if (now == _state.value) return
        _state.value = now
        unsaved = true
        if (System.currentTimeMillis() - savedAt >= SAVE_INTERVAL) save()
    }

    /** On pause, and when the app leaves the screen or ends. */
    @Synchronized fun flush() {
        if (unsaved) save()
    }

    private fun change(state: PodcastShelfState) {
        _state.value = state
        save()
    }

    private fun save() {
        unsaved = false
        savedAt = System.currentTimeMillis()
        val file = file ?: return
        runCatching {
            val temporary = File(file.path + ".tmp")
            temporary.writeText(_state.value.toJson().toString())
            if (!temporary.renameTo(file)) {
                file.writeText(temporary.readText())
                temporary.delete()
            }
        }
    }
}
