package com.onda.seaglass.spotify

import com.onda.seaglass.core.tr
import com.onda.seaglass.data.ImportPace
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.model.Playlist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Keeps the playlists imported from Spotify, from the user's account or with a link, in step with Spotify, as on the
 * iPhone (SpotifySync.swift; [SpotifyLink] says what changes and what never does). It reads Spotify the way the import
 * does: the public ones from their page when it has all the songs (up to 100), the others in Spotify's web player, signed
 * in once by the user. The same file on Android and Windows: only the web player differs ([Reader]).
 *
 * It runs while Seaglass is open: when it comes to the foreground, at most once every six hours (every hour for the
 * playlists a page is enough for), and when asked from a playlist. Never while an import uses the web player. Everything
 * here is on the main thread, as the library.
 */
object SpotifySync {
    /** Spotify's web player on this system. */
    interface Reader {
        /** Someone signed in to Spotify here (it may have expired since). */
        val isSignedIn: Boolean
        /** Nothing else is using the web player. */
        val isFree: Boolean
        val isOnline: Boolean
        /** The playlist's songs, without ever asking to sign in: [SpotifyLoginCancelled] when it takes that. */
        suspend fun read(uri: String): SpotifyPlaylistContent
        /** The page isn't needed any more. */
        suspend fun close()
    }

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var reader: Reader? = null
    private var file: File? = null
    /** The file was read. One that can't be isn't taken for links the user took away: the account gives them back. */
    private var wasRead = false

    private val _links = MutableStateFlow<Map<String, SpotifyLink>>(emptyMap())
    /** The links, by their playlist's ID. */
    val links: StateFlow<Map<String, SpotifyLink>> = _links

    private val _current = MutableStateFlow<String?>(null)
    /** The playlist being synced now. */
    val current: StateFlow<String?> = _current

    private var job: Job? = null
    private var later: Job? = null
    private var inFront = false
    private var usesPlayer = false
    private var held = 0
    /** When each link was last tried, since Seaglass was opened (milliseconds). */
    private val tried = HashMap<String, Long>()
    /** The links a sync hadn't finished when it was stopped: they go on later. */
    private val cut = HashSet<String>()

    private const val INTERVAL = 6 * 3600L
    private const val SHORT_INTERVAL = 3600L
    private const val RETRY = 30 * 60_000L
    /** The songs a playlist's public page lists at most. */
    const val PAGE = 100

    fun init(file: File, reader: Reader) {
        this.file = file
        this.reader = reader
        val saved = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        _links.value = SpotifyLink.mapFromJson(saved)
        wasRead = true
    }

    private fun change(links: Map<String, SpotifyLink>) {
        if (links == _links.value) return
        _links.value = links
        val target = file ?: return
        io.launch {
            synchronized(this@SpotifySync) {
                runCatching {
                    // The newest, whichever write comes last.
                    val text = JSONObject(_links.value.mapValues { it.value.toJson() }).toString()
                    target.parentFile?.mkdirs()
                    val temporary = File(target.path + ".tmp").apply { writeText(text) }
                    Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }

    private fun change(id: String, link: SpotifyLink?) = change(if (link == null) _links.value - id else _links.value + (id to link))

    private fun now() = System.currentTimeMillis() / 1000

    // MARK: Links

    fun unlink(playlistId: String) = change(playlistId, null)

    /** A song of an import found by a later search (see [SpotifyLink.found]). */
    fun found(row: PlaylistImport.Row, videoId: String, playlistId: String) {
        _links.value[playlistId]?.let { change(playlistId, it.found(row.title, row.artists, videoId)) }
    }

    /** Links the playlist an import just made. Not read whole (a page stops at 100 songs), the next sync reads the rest. */
    fun link(playlistId: String, uri: String, name: String, content: SpotifyPlaylistContent, entries: List<PlaylistImport.Entry>, byLink: Boolean) {
        change(playlistId, SpotifyLink(uri, name, SpotifyLink.rows(entries, content.unplayable), if (content.isComplete || !byLink) now() else null, byLink = byLink))
        if (content.isComplete) tried[playlistId] = System.currentTimeMillis() else scope.launch {
            // Not now if a sync is under way: right after it.
            job?.join()
            syncIfDue()
        }
    }

    /** The playlist here that already is this one of Spotify's: linked to it, or imported before the sync existed or on another device. */
    fun existing(uri: String, name: String, content: SpotifyPlaylistContent): Playlist? =
        Library.playlists.value.let { all ->
            all.firstOrNull { _links.value[it.id]?.uri == uri }
                ?: all.firstOrNull { _links.value[it.id] == null && it.name.trim().equals(name.trim(), ignoreCase = true) && SpotifyLink.isCopy(it.tracks, content.songs.filterNotNull()) }
        }

    /** What the import's list says of a playlist that is, or may be, here already; before its songs on Spotify are read. */
    fun hint(playlist: SpotifyPlaylist): String? {
        val all = Library.playlists.value
        return when {
            all.any { _links.value[it.id]?.uri == playlist.uri } -> tr("Già in Seaglass: verrà collegata e aggiornata, senza copiarla di nuovo")
            all.any { _links.value[it.id] == null && it.tracks.isNotEmpty() && it.name.trim().equals(playlist.name.trim(), ignoreCase = true) } ->
                tr("In Seaglass c'è una playlist con questo nome: se ha gli stessi brani verrà collegata, senza copiarla di nuovo")
            else -> null
        }
    }

    /** One that is here already is brought up to date instead of copied again; null: it isn't here. */
    suspend fun refresh(uri: String, name: String, content: SpotifyPlaylistContent, byLink: Boolean, status: (String) -> Unit): PlaylistImport.Outcome? =
        withContext(Dispatchers.Main) {
            val playlist = existing(uri, name, content) ?: return@withContext null
            if (_links.value[playlist.id] == null) {
                change(playlist.id, SpotifyLink(uri, name, SpotifyLink.rows(content.songs.filterNotNull(), playlist.tracks), byLink = byLink))
            }
            update(playlist.id, content, status)
            val updated = Library.playlist(playlist.id) ?: return@withContext null
            PlaylistImport.Outcome(updated, entries(updated, content), !content.isComplete)
        }

    /** Spotify's songs and what they are here, for the import's summary. */
    private fun entries(playlist: Playlist, content: SpotifyPlaylistContent): List<PlaylistImport.Entry> {
        val tracks = playlist.tracks.associateBy { it.videoId }
        val rows = _links.value[playlist.id]?.rows.orEmpty().groupBy { it.key }
        val known = SpotifyLink.rows(content.songs.filterNotNull(), playlist.tracks).associate { it.key to it.videoId }
        return SpotifyPlaylists.source(playlist.name, content).rows.map { row ->
            if (row.issue != null) return@map PlaylistImport.Entry(row, null, row.issue)
            val key = SpotifyLink.key(row.title, row.artists)
            val track = rows[key]?.firstNotNullOfOrNull { it.videoId }?.let(tracks::get) ?: known[key]?.let(tracks::get)
            PlaylistImport.Entry(row, track, if (track != null) null else if (key in rows) PlaylistImport.Issue.NOT_FOUND else PlaylistImport.Issue.SEARCH_FAILED)
        }
    }

    // MARK: The account

    /** Brings the links in step with the account's ([remote]: its record's data, null when it has none), and says what it should have. */
    fun merge(remote: JSONObject?, base: Map<String, String>?): JSONObject {
        forgetDeleted()
        val theirs = SpotifyLink.mapFromJson(remote?.optJSONObject("links"))
        // An account without a record isn't one whose links were all taken away.
        val (here, account) = SpotifyLink.merge(_links.value, base.takeIf { remote != null && wasRead }, theirs) { Library.playlist(it) != null }
        wasRead = true
        change(here)
        return SpotifyLink.accountRecord(account)
    }

    /** The links as the account is told of them the next time (see [merge]). */
    val addresses: Map<String, String> get() = _links.value.mapValues { it.value.uri }

    /** (A library with no playlist at all may be one that couldn't be read.) */
    private fun forgetDeleted() {
        if (Library.playlists.value.isNotEmpty()) change(_links.value.filterKeys { Library.playlist(it) != null })
    }

    // MARK: Running

    /** Seaglass came to the front, or left it: a page can't be read well unseen, and the search for songs goes on. */
    fun appInFront(front: Boolean) {
        scope.launch {
            inFront = front
            if (front) syncIfDue() else if (usesPlayer) stop()
        }
    }

    fun syncIfDue() {
        if (!inFront) return
        forgetDeleted()
        val now = now()
        val due = _links.value.filter { (id, link) ->
            val last = link.lastSync
            val interval = if (link.byLink && link.rows.size < PAGE) SHORT_INTERVAL else INTERVAL
            // (A clock set back would put the next one off for ever.)
            val old = last == null || now - last >= interval || last - now > interval || (link.waits && ImportPace.shared.restLeft == null)
            id in cut || (old && (link.waits || (tried[id]?.let { System.currentTimeMillis() - it >= RETRY } ?: true)))
        }.keys
        if (due.isNotEmpty()) start(due.toList())
    }

    /** "Sincronizza ora" on a playlist's page. */
    fun syncNow(playlistId: String) = start(listOf(playlistId))

    private fun start(ids: List<String>) {
        val reader = reader ?: return
        if (job?.isActive == true || held > 0 || !reader.isFree || !reader.isOnline) return
        cut -= ids.toSet()
        job = scope.launch { run(ids, reader) }
    }

    /** An import needs the web player: the sync stops and lets it go. */
    suspend fun stop() = withContext(Dispatchers.Main) { job?.cancelAndJoin() }

    /** Runs an import with no sync under way, nor starting. */
    suspend fun <T> holding(block: suspend () -> T): T {
        var counted = false
        try {
            withContext(Dispatchers.Main) {
                held += 1
                counted = true
            }
            stop()
            return block()
        } finally {
            if (counted) scope.launch {
                held -= 1
                if (held == 0) syncIfDue()
            }
        }
    }

    private suspend fun run(ids: List<String>, reader: Reader) {
        val left = ids.toMutableSet()
        try {
            for (id in ids) {
                val link = _links.value[id]
                if (link == null || Library.playlist(id) == null) {
                    left -= id
                    continue
                }
                _current.value = id
                tried[id] = System.currentTimeMillis()
                try {
                    val content = read(link, reader)
                    update(id, content)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SpotifyLoginCancelled) {
                    fail(id, tr("Accedi di nuovo a Spotify da Libreria › Importa dal tuo account Spotify."))
                } catch (_: java.net.UnknownHostException) {
                    // No network: nothing to tell, it is tried again later.
                } catch (e: Exception) {
                    // The page closed under a sync that was stopped is no error to show.
                    kotlin.coroutines.coroutineContext.ensureActive()
                    fail(id, e.message?.takeIf { it.isNotBlank() } ?: tr("Sincronizzazione non riuscita."))
                }
                left -= id
            }
        } finally {
            // Stopped: the ones not done yet go on later, with no wait before trying again.
            cut += left
            left.forEach(tried::remove)
            _current.value = null
            usesPlayer = false
            withContext(kotlinx.coroutines.NonCancellable) { reader.close() }
            whenItAnswers()
        }
    }

    private fun fail(id: String, message: String) {
        _links.value[id]?.let { change(id, it.copy(lastError = message)) }
    }

    /** What YouTube Music refused is looked up again once its rest is over, if Seaglass is still open. */
    private fun whenItAnswers() {
        if (_links.value.values.none { it.waits }) return
        later?.cancel()
        later = scope.launch {
            delay(((ImportPace.shared.restLeft ?: 60.0) * 1000).toLong() + 5_000)
            syncIfDue()
        }
    }

    private suspend fun read(link: SpotifyLink, reader: Reader): SpotifyPlaylistContent {
        val id = SpotifyLink.playlistId(link.uri)
        val signedIn = reader.isSignedIn
        if (id != null && (link.byLink || !signedIn)) {
            try {
                val content = SpotifyPlaylists.publicPage(id)
                if (content.isComplete) return content
            } catch (e: PlaylistImport.ImportException) {
                // Private: the account may still see it.
                if (!signedIn) throw if (link.byLink) e else SpotifyLoginCancelled()
            }
        }
        usesPlayer = true
        return try {
            reader.read(link.uri)
        } finally {
            usesPlayer = false
        }
    }

    /**
     * Brings one playlist in step with what Spotify has now. A reading that isn't whole changes nothing once linked: a song
     * missing from it may only be missing from the reading. The first sync, with nothing to remove, takes it as it is.
     */
    internal suspend fun update(playlistId: String, content: SpotifyPlaylistContent, status: (String) -> Unit = {}) {
        val before = _links.value[playlistId] ?: return
        if (!content.isComplete && before.rows.isNotEmpty()) {
            fail(playlistId, tr("Spotify non ha dato tutta la playlist: riprovo più tardi."))
            return
        }
        val songs = playable(content, before)
        val keys = songs.map { SpotifyLink.key(it.title, it.artists) }
        val lookedUp = SpotifySyncPlan.make(before.rows, keys).added
        val matches = if (lookedUp.isEmpty()) emptyList()
        else PlaylistImport.lookUp(lookedUp.map { songs[it] }.map { PlaylistImport.Row(it.title, it.artists, it.album, it.durationSeconds) }, status)
        kotlin.coroutines.coroutineContext.ensureActive()
        val found = lookedUp.zip(matches).mapNotNull { (position, match) -> match.track?.let { position to it } }.toMap()
        val unanswered = lookedUp.zip(matches).filter { it.second.issue == PlaylistImport.Issue.SEARCH_FAILED }.map { it.first }.toMutableSet()
        val refused = if (unanswered.isEmpty()) null else ImportPace.shared.refusal?.message
        // Everything as it is now, as the search may have taken minutes: the user may have changed the songs, or unlinked the playlist.
        val link = _links.value[playlistId] ?: return
        val playlist = Library.playlist(playlistId) ?: return
        val plan = SpotifySyncPlan.make(link.rows, keys)
        unanswered += plan.added - lookedUp.toSet()
        val (tracks, rows) = plan.apply(found, unanswered, playlist.tracks)
        if (tracks != playlist.tracks) Library.setTracks(tracks, playlistId)
        change(playlistId, link.copy(rows = rows, lastSync = now(), lastError = refused, waits = refused != null))
    }

    /** A song Spotify lists but can't play isn't added; one that was here before it couldn't isn't removed either. */
    internal fun playable(content: SpotifyPlaylistContent, link: SpotifyLink): List<SpotifySong> {
        val had = link.rows.mapTo(HashSet()) { it.key }
        return content.songs.filterNotNull().filter { song -> SpotifyLink.key(song.title, song.artists).let { it !in content.unplayable || it in had } }
    }
}
