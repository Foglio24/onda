package com.onda.seaglass.data

import com.onda.seaglass.core.Paths
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.max
import kotlin.math.min

/** One play in the listening log (the iPhone's and the Android app's format). */
data class ListenEvent(
    val videoId: String,
    val artist: String,
    /** When it started, in milliseconds. */
    val date: Long,
    /** Seconds actually listened. */
    val listened: Double,
    val length: Double?,
    /** Left with "next" in its first 30 seconds (songs longer than a minute). */
    val skipped: Boolean,
    val title: String? = null,
)

/** How the listening log's plays count. */
object ListenHistory {
    /**
     * A listen that counts: at least 30 seconds, or half of a song shorter than a minute. A song
     * started and left at once isn't listened to.
     */
    fun counts(event: ListenEvent): Boolean = event.listened >= min(30.0, max(1.0, (event.length ?: 60.0) / 2))
}

/**
 * The library's smart collections, as on the iPhone: lists that update by themselves, each from a
 * rule checked against data the app already keeps. Never stored or synced.
 */
object SmartCollections {
    /** How many of the history's songs "Ascoltati di recente" shows. */
    const val RECENT_LIMIT = 50
    /** A favourite listened to at most this many times counts as listened to little. */
    const val FEW_LISTENS = 1

    fun recent(history: List<Track>): List<Track> = history.take(RECENT_LIMIT)

    class Forgotten(
        val tracks: List<Track>,
        /** Since when the listening log covers this computer: null when it holds no play. */
        val since: Long?,
        /** Counted listens of each song shown, by video ID. */
        val listens: Map<String, Int>,
    )

    /**
     * Favourites listened to at most [FEW_LISTENS] times since the listening log began, the least
     * listened first and otherwise in the favourites' order. With nothing in the log, the favourites
     * that aren't among the history's songs.
     */
    fun forgottenFavourites(liked: List<Track>, events: List<ListenEvent>, history: List<Track>): Forgotten {
        val since = events.minOfOrNull { it.date }
            ?: return Forgotten(liked.filter { favourite -> history.none { it.videoId == favourite.videoId } }, null, emptyMap())
        val listens = HashMap<String, Int>()
        for (event in events) if (ListenHistory.counts(event)) listens[event.videoId] = (listens[event.videoId] ?: 0) + 1
        val few = liked.withIndex()
            .map { (position, track) -> Triple(position, track, listens[track.videoId] ?: 0) }
            .filter { it.third <= FEW_LISTENS }
            .sortedWith(compareBy<Triple<Int, Track, Int>> { it.third }.thenBy { it.first })
        return Forgotten(few.map { it.second }, since, few.associate { it.second.videoId to it.third })
    }
}

/**
 * What was played, for how long and what was skipped, as on the iPhone and Android: what the smart
 * collections and the recap count. Kept only on this computer, in %APPDATA%\Seaglass: the last 3000 plays in
 * listening.json, the ones before them in the [ListeningArchive]. One play per song started; a pause or a
 * seek adds to the same play, and the song taken up again where it was left at launch too.
 *
 * Fed by the player's ticker on the main thread: the seconds it hears go into [listened] and reach the
 * list when the song ends, pauses or the log is saved, so the screens that read [events] don't
 * redraw four times a second.
 */
object ListeningLog {
    private const val LIMIT = 3000
    /** The plays over the limit that go to the archive together. */
    private const val MARGIN = 200
    private var file: File? = null
    private var archive: ListeningArchive? = null
    @Volatile private var archiving = false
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
    /** The song of the open play, for "Salva i brani che ascolti". */
    private var current: Track? = null
    /** Seconds heard since they last went into the list. */
    private var pending = 0.0

    fun init() {
        val file = File(Paths.data, "listening.json").also { this.file = it }
        archive = ListeningArchive(File(Paths.data, "listening-archive.jsonl"))
        _events.value = runCatching { parse(JSONArray(file.readText())) }.getOrDefault(emptyList())
    }

    /**
     * A song starts: the previous one is closed. [resuming]: the first song since launch, which is the
     * song of the last play when the queue was restored; then the listening goes on in that play, so it
     * counts once.
     */
    fun start(track: Track, resuming: Boolean) {
        close()
        if (track.videoId.isEmpty()) return
        current = track
        val last = _events.value.lastOrNull()
        if (resuming && last != null && last.videoId == track.videoId && System.currentTimeMillis() - last.date < 12 * 3_600_000L) {
            isOpen = true
            return
        }
        val event = ListenEvent(track.videoId, track.primaryArtist, System.currentTimeMillis(), 0.0, track.duration, false, track.title)
        _events.update { it + event }
        makeRoom()
        isOpen = true
        changed()
    }

    /**
     * Whether [listened] seconds are a real listen of a song [length] long: half of it or 4 minutes, as
     * Last.fm counts them; songs of 30 seconds or less never are.
     */
    fun heard(listened: Double, length: Double?): Boolean = length != null && length > 30 && listened >= min(length / 2, 240.0)

    /** The player heard [seconds] more of the song playing. */
    fun listened(seconds: Double) {
        if (isOpen && seconds > 0) pending += seconds
    }

    /** Playback stopped: what was heard goes into the play now. */
    fun paused() {
        if (flush()) changed()
    }

    /** "Next" was pressed: the song counts as skipped if it played less than 30 seconds. */
    fun noteSkip() {
        skipRequested = true
    }

    /** Closes the song that was playing, deciding whether it was skipped. */
    fun close() {
        val flushed = flush()
        val skip = skipRequested
        skipRequested = false
        if (!isOpen) return
        isOpen = false
        val last = _events.value.lastOrNull() ?: return
        current?.takeIf { Prefs.saveWhatPlays.value && it.videoId == last.videoId && heard(last.listened, last.length) }?.let(Downloads::keepHeard)
        if (skip && last.listened < 30 && (last.length ?: 0.0) > 60) {
            replaceLast(last.copy(skipped = true))
            changed()
        } else if (flushed) {
            changed()
        }
    }

    /** Forgets songs removed from the history (all of them when null). */
    fun remove(videoIds: Set<String>? = null) {
        _events.update { list -> if (videoIds == null) emptyList() else list.filterNot { it.videoId in videoIds } }
        isOpen = false
        pending = 0.0
        changed()
        archive?.let { archive -> io.launch { archive.remove(videoIds) } }
    }

    /** The oldest plays, once the log is over its limit, move to the archive: out of the log only when they're there. */
    private fun makeRoom() {
        val archive = archive ?: return
        if (archiving) return
        val old = ListeningArchive.overflow(_events.value, LIMIT, MARGIN)
        if (old.isEmpty()) return
        archiving = true
        io.launch {
            if (archive.append(old)) {
                val gone = old.mapTo(HashSet()) { it.videoId to it.date }
                _events.update { list -> list.filterNot { (it.videoId to it.date) in gone } }
                changed()
            }
            archiving = false
        }
    }

    /** Every play kept, for the recap: the archive's too. */
    suspend fun everything(): List<ListenEvent> {
        val old = withContext(io.coroutineContext.minusKey(Job)) { archive?.read().orEmpty() }
        return ListeningArchive.joined(old, _events.value)
    }

    /** Writes the log now (the app is going away), on this thread so it is on disk before the process ends. */
    fun save() {
        flush()
        saveJob?.cancel()
        write(_events.value)
    }

    /** Puts the seconds heard into the open play; true when there were any. */
    private fun flush(): Boolean {
        val seconds = pending
        pending = 0.0
        if (!isOpen || seconds <= 0) return false
        val last = _events.value.lastOrNull() ?: return false
        replaceLast(last.copy(listened = last.listened + seconds))
        return true
    }

    private fun replaceLast(event: ListenEvent) = _events.update { list -> if (list.isEmpty()) list else list.dropLast(1) + event }

    private fun changed() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(2_000)
            val events = _events.value
            io.launch { write(events) }
        }
    }

    private fun write(events: List<ListenEvent>) {
        val file = file ?: return
        synchronized(this) {
            val array = JSONArray()
            for (event in events) array.put(event.toJson())
            val temporary = File(file.parentFile, "${file.name}.tmp")
            runCatching {
                file.parentFile?.mkdirs()
                temporary.writeText(array.toString())
                // Replaces the old file in one step: a crash never leaves half a log.
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            }
        }
    }

    internal fun parse(array: JSONArray): List<ListenEvent> = (0 until array.length()).mapNotNull { listenEvent(array.optJSONObject(it)) }
}
