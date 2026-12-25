package com.onda.seaglass.data

import android.content.Context
import android.os.SystemClock
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * What was played, for how long and what was skipped, as on the iPhone: what the recommendations
 * learn from (see `TasteProfile`) and the smart collections count. Kept only on the phone: the last
 * 3000 plays here, the ones before them in the [ListeningArchive], for the recap. One play per song started; a pause or a seek adds to the same play, and a song taken
 * up again where it was left ("Riprendi") too.
 *
 * Fed by the playback service on the main thread. The time listened is counted from when playback
 * starts and stops, not with a timer.
 */
object ListeningLog {
    private const val LIMIT = 3000
    /** The plays over the limit that go to the archive together. */
    private const val MARGIN = 200
    private lateinit var file: File
    private var archive: ListeningArchive? = null
    private var archiving = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** One thing at a time, in order: the archive has the old plays before the log is written without them. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var saveJob: Job? = null

    private val _events = MutableStateFlow<List<ListenEvent>>(emptyList())
    val events: StateFlow<List<ListenEvent>> = _events

    /** The song playing now is the last event; true while it is. */
    private var isOpen = false
    private var skipRequested = false
    /** When playback last started (elapsed real time), while it plays. */
    private var playingSince: Long? = null
    /** The song of the open play, for Last.fm and ListenBrainz, and whether it has been scrobbled. */
    private var current: Track? = null
    private var scrobbled = false
    /** One wake-up per play, when it reaches Last.fm's mark; none while neither is connected. */
    private var scrobbleJob: Job? = null

    fun init(context: Context) {
        file = File(context.filesDir, "listening.json")
        archive = ListeningArchive(File(context.filesDir, "listening-archive.jsonl"))
        _events.value = runCatching { parse(JSONArray(file.readText())) }.getOrDefault(emptyList())
    }

    /**
     * A song starts: the previous one is closed. [resuming]: it is the song of the last play taken
     * up again where it was left, and the listening goes on in that play, so it counts once.
     */
    fun start(track: Track, resuming: Boolean) {
        close()
        if (track.videoId.isEmpty()) return
        current = track
        LastFM.nowPlaying(track)
        ListenBrainz.nowPlaying(track)
        val last = _events.value.lastOrNull()
        if (resuming && last != null && last.videoId == track.videoId && System.currentTimeMillis() - last.date < 12 * 3_600_000L) {
            isOpen = true
            // A play taken up again that had passed the mark was scrobbled then.
            scrobbled = scrobbleMark(last.length ?: track.duration)?.let { last.listened >= it } ?: true
            scheduleScrobble()
            return
        }
        val event = ListenEvent(track.videoId, track.primaryArtist, System.currentTimeMillis(), 0.0, track.duration, false, track.title)
        _events.value = _events.value + event
        makeRoom()
        isOpen = true
        scrobbled = false
        scheduleScrobble()
        changed()
    }

    /** Playback started or stopped: the time since it started goes to the song playing. */
    fun playing(isPlaying: Boolean) {
        flush()
        checkScrobble()
        playingSince = if (isPlaying) SystemClock.elapsedRealtime() else null
        scheduleScrobble()
    }

    /** "Next" was pressed: the song counts as skipped if it played less than 30 seconds. */
    fun noteSkip() {
        skipRequested = true
    }

    /** Closes the song that was playing, deciding whether it was skipped. */
    fun close() {
        flush()
        checkScrobble()
        scrobbleJob?.cancel()
        keepHeard()
        current = null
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

    /** "Salva i brani che ascolti": the song just heard, for real, is downloaded when the phone is on Wi-Fi. */
    private fun keepHeard() {
        val track = current ?: return
        if (!Prefs.saveWhatPlays.value || !isOpen) return
        val last = _events.value.lastOrNull()?.takeIf { it.videoId == track.videoId } ?: return
        if (heard(last.listened, last.length ?: track.duration)) Downloads.keepHeard(track)
    }

    /** Forgets songs removed from the history (all of them when null). */
    fun remove(videoIds: Set<String>? = null) {
        _events.value = if (videoIds == null) emptyList() else _events.value.filterNot { it.videoId in videoIds }
        isOpen = false
        changed()
        archive?.let { archive -> io.launch { archive.remove(videoIds) } }
    }

    /** The oldest plays, once the log is over its limit, move to the archive: out of the log only when they're there. */
    private fun makeRoom() {
        val archive = archive ?: return
        val old = ListeningArchive.overflow(_events.value, LIMIT, MARGIN)
        if (old.isEmpty() || archiving) return
        archiving = true
        scope.launch {
            if (withContext(io.coroutineContext.minusKey(Job)) { archive.append(old) }) {
                val gone = old.mapTo(HashSet()) { it.videoId to it.date }
                _events.value = _events.value.filterNot { (it.videoId to it.date) in gone }
                changed()
            }
            archiving = false
        }
    }

    /** Every play kept, for the recap: the archive's too, read away from the main thread. */
    suspend fun everything(): List<ListenEvent> {
        val old = withContext(io.coroutineContext.minusKey(Job)) { archive?.read().orEmpty() }
        return ListeningArchive.joined(old, _events.value)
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

    /** Whether [listened] seconds are a real listen of a song [length] long (Last.fm's rule, see [scrobbleMark]). */
    fun heard(listened: Double, length: Double?): Boolean = scrobbleMark(length)?.let { listened >= it } ?: false

    /** Last.fm's rule: half the song or 4 minutes, whichever comes first; songs of 30 seconds or less never count. */
    fun scrobbleMark(length: Double?): Double? = length?.takeIf { it > 30 }?.let { minOf(it / 2, 240.0) }

    /** The open play has reached Last.fm's mark: it goes to Last.fm and ListenBrainz, once. */
    private fun checkScrobble() {
        val track = current ?: return
        if (scrobbled || !isOpen) return
        val last = _events.value.lastOrNull()?.takeIf { it.videoId == track.videoId } ?: return
        val mark = scrobbleMark(last.length ?: track.duration) ?: return
        if (last.listened >= mark) {
            scrobbled = true
            LastFM.scrobble(track, last.date)
            ListenBrainz.listened(track, last.date)
        }
    }

    /** While it plays, wakes once when the play will reach the mark (the time is counted at start and stop). */
    private fun scheduleScrobble() {
        scrobbleJob?.cancel()
        val track = current ?: return
        if (scrobbled || playingSince == null || !isOpen || !(LastFM.canScrobble || ListenBrainz.canSend)) return
        val last = _events.value.lastOrNull()?.takeIf { it.videoId == track.videoId } ?: return
        val mark = scrobbleMark(last.length ?: track.duration) ?: return
        val wait = ((mark - last.listened).coerceAtLeast(0.0) * 1000).toLong() + 500
        scrobbleJob = scope.launch {
            delay(wait)
            flush()
            checkScrobble()
        }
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
                for (event in events) array.put(event.toJson())
                val temporary = File(file.parentFile, "${file.name}.tmp")
                runCatching {
                    temporary.writeText(array.toString())
                    Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                }
            }
        }
    }

    internal fun parse(array: JSONArray): List<ListenEvent> = (0 until array.length()).mapNotNull { listenEvent(array.optJSONObject(it)) }
}
