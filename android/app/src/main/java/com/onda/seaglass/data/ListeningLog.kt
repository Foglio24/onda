package com.onda.seaglass.data

import android.content.Context
import android.os.SystemClock
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * What was played, for how long and what was skipped, as on the iPhone: what the recommendations
 * learn from (see `TasteProfile`) and the smart collections count. Kept only on the phone, the last
 * 3000 plays. One play per song started; a pause or a seek adds to the same play, and a song taken
 * up again where it was left ("Riprendi") too.
 *
 * Fed by the playback service on the main thread. The time listened is counted from when playback
 * starts and stops, not with a timer.
 */
object ListeningLog {
    private const val LIMIT = 3000
    private lateinit var file: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    private val _events = MutableStateFlow<List<ListenEvent>>(emptyList())
    val events: StateFlow<List<ListenEvent>> = _events

    /** The song playing now is the last event; true while it is. */
    private var isOpen = false
    private var skipRequested = false
    /** When playback last started (elapsed real time), while it plays. */
    private var playingSince: Long? = null

    fun init(context: Context) {
        file = File(context.filesDir, "listening.json")
        _events.value = runCatching { parse(JSONArray(file.readText())) }.getOrDefault(emptyList())
    }

    /**
     * A song starts: the previous one is closed. [resuming]: it is the song of the last play taken
     * up again where it was left, and the listening goes on in that play, so it counts once.
     */
    fun start(track: Track, resuming: Boolean) {
        close()
        if (track.videoId.isEmpty()) return
        val last = _events.value.lastOrNull()
        if (resuming && last != null && last.videoId == track.videoId && System.currentTimeMillis() - last.date < 12 * 3_600_000L) {
            isOpen = true
            return
        }
        val event = ListenEvent(track.videoId, track.primaryArtist, System.currentTimeMillis(), 0.0, track.duration, false, track.title)
        _events.value = (_events.value + event).takeLast(LIMIT)
        isOpen = true
        changed()
    }

    /** Playback started or stopped: the time since it started goes to the song playing. */
    fun playing(isPlaying: Boolean) {
        flush()
        playingSince = if (isPlaying) SystemClock.elapsedRealtime() else null
    }

    /** "Next" was pressed: the song counts as skipped if it played less than 30 seconds. */
    fun noteSkip() {
        skipRequested = true
    }

    /** Closes the song that was playing, deciding whether it was skipped. */
    fun close() {
        flush()
        val skip = skipRequested
        skipRequested = false
        if (!isOpen) return
        isOpen = false
        val last = _events.value.lastOrNull() ?: return
        if (skip && last.listened < 30 && (last.length ?: 0.0) > 60) {
            replaceLast(last.copy(skipped = true))
            changed()
        }
    }

    /** Forgets songs removed from the history (all of them when null). */
    fun remove(videoIds: Set<String>? = null) {
        _events.value = if (videoIds == null) emptyList() else _events.value.filterNot { it.videoId in videoIds }
        isOpen = false
        changed()
    }

    /** Writes the log now (the app is going away). */
    fun save() {
        flush()
        saveJob?.cancel()
        write(_events.value)
    }

    private fun flush() {
        val since = playingSince ?: return
        val now = SystemClock.elapsedRealtime()
        playingSince = now
        val last = _events.value.lastOrNull() ?: return
        if (!isOpen) return
        replaceLast(last.copy(listened = last.listened + (now - since) / 1000.0))
    }

    private fun replaceLast(event: ListenEvent) {
        val list = _events.value
        if (list.isNotEmpty()) _events.value = list.dropLast(1) + event
    }

    private fun changed() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(2_000)
            write(_events.value)
        }
    }

    private fun write(events: List<ListenEvent>) {
        if (!::file.isInitialized) return
        io.launch {
            synchronized(this@ListeningLog) {
                val array = JSONArray()
                for (event in events) {
                    array.put(
                        JSONObject().put("videoId", event.videoId).put("artist", event.artist).put("date", event.date)
                            .put("listened", event.listened).put("skipped", event.skipped)
                            .apply {
                                event.length?.let { put("length", it) }
                                event.title?.let { put("title", it) }
                            },
                    )
                }
                val temporary = File(file.parentFile, "${file.name}.tmp")
                runCatching {
                    temporary.writeText(array.toString())
                    Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                }
            }
        }
    }

    internal fun parse(array: JSONArray): List<ListenEvent> = (0 until array.length()).mapNotNull { index ->
        val item = array.optJSONObject(index) ?: return@mapNotNull null
        val videoId = item.optString("videoId").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        ListenEvent(
            videoId = videoId,
            artist = item.optString("artist"),
            date = item.optLong("date"),
            listened = item.optDouble("listened", 0.0).takeIf { it.isFinite() } ?: 0.0,
            length = if (item.has("length")) item.optDouble("length").takeIf { it.isFinite() } else null,
            skipped = item.optBoolean("skipped"),
            title = item.optString("title").takeIf { it.isNotEmpty() },
        )
    }
}
