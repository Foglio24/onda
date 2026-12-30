package com.onda.seaglass.data

import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * "Scarica i nuovi brani": a song added to a playlist that is on the device (by hand, from another device, by Spotify's sync)
 * downloads by itself, while the connection and the room allow it (see [KeptPlaylists]). It looks when the library or the
 * downloads change and when Seaglass comes to the front, never on a timer. The same file on Android and Windows.
 */
object NewSongDownloads {
    /** This system's downloads. */
    interface Store {
        /** The IDs of the songs on the device; null until they are known. */
        val downloaded: Flow<Set<String>?>
        /** Some songs are downloading, or wait to. */
        val busy: Flow<Boolean>
        /** A song nobody asked for now may download. */
        val mayDownload: Boolean
        fun isLocal(track: Track): Boolean
        /** On the main thread. */
        fun queue(tracks: List<Track>)
    }

    private const val PAUSE = 6 * 3600_000L
    /** Songs at a time: the connection and the room are looked at again before the next ones. */
    private const val FEW = 3
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var store: Store? = null
    private var file: File? = null
    private var here: Set<String>? = null
    private var busy = false
    /** When each song was last tried: one that fails isn't asked for again and again. */
    private val tried = HashMap<String, Long>()

    private val _kept = MutableStateFlow(KeptPlaylists())
    val kept: StateFlow<KeptPlaylists> = _kept

    fun init(file: File, store: Store) {
        this.file = file
        this.store = store
        runCatching { _kept.value = KeptPlaylists.of(JSONObject(file.readText())) }
        scope.launch {
            combine(
                Library.playlists, Library.liked, store.downloaded.distinctUntilChanged(), store.busy.distinctUntilChanged(),
            ) { _, _, downloaded, busy -> downloaded to busy }.collectLatest { (downloaded, busy) ->
                delay(3_000)
                here = downloaded
                this@NewSongDownloads.busy = busy
                look()
            }
        }
    }

    /** Seaglass came to the front: new songs that found no Wi-Fi when they were added. */
    fun appInFront() {
        if (store != null) scope.launch { look() }
    }

    fun setKept(playlist: String, on: Boolean) = change { it.keep(playlist, on, songs()[playlist].orEmpty()) }

    /** The user asked for these songs, stopped them or deleted them (null: all). */
    fun asked(tracks: List<Track>) = change { it.asked(ids(tracks), songs()) }
    fun left(tracks: List<Track>?) = change { it.left(tracks?.let(::ids), songs()) }

    @Synchronized
    private fun change(how: (KeptPlaylists) -> KeptPlaylists) {
        val before = _kept.value
        val after = how(before)
        if (after == before) return
        _kept.value = after
        val file = file ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.writeText(after.toJson().toString())
            if (!temporary.renameTo(file)) {
                // (Windows doesn't rename over a file.)
                file.delete()
                temporary.renameTo(file)
            }
        }
    }

    private suspend fun look() {
        val store = store ?: return
        val here = here ?: return
        val songs = songs()
        var due = emptyList<String>()
        change { kept ->
            val (now, wanted) = kept.start(songs) { it in here }.due(songs) { it in here }
            due = wanted
            now
        }
        // (When the downloads under way end, well or not, it looks again.)
        if (due.isEmpty() || busy || !store.mayDownload) return
        val now = System.currentTimeMillis()
        val next = synchronized(tried) { due.filter { now - (tried[it] ?: 0) > PAUSE }.take(FEW).onEach { tried[it] = now } }.toSet()
        if (next.isEmpty()) return
        val tracks = (Library.liked.value + Library.playlists.value.flatMap { it.tracks }).filter { it.videoId in next }.distinctBy { it.videoId }
        withContext(Dispatchers.Main) { store.queue(tracks) }
    }

    private fun songs() = Library.playlists.value.associate { it.id to ids(it.tracks) } + (KeptPlaylists.LIKED to ids(Library.liked.value))

    /** The user's own files are on the device already, and aren't on YouTube. */
    private fun ids(tracks: List<Track>) = tracks.filterNot { store?.isLocal(it) ?: false }.map { it.videoId }
}
