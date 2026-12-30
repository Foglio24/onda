package com.onda.seaglass.spotify

import android.content.Context
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * An import from the user's Spotify account, step by step. It lives here and not in its screen because looking
 * hundreds of songs up takes minutes: a rotation doesn't stop it, and once the songs are being looked up the
 * screen can be closed too (see [leave]).
 */
object SpotifyImport {
    sealed interface Step {
        data object Idle : Step
        /** Signing in, or reading the list of playlists. */
        data class Connecting(val status: String) : Step
        data class Choosing(val playlists: List<SpotifyPlaylist>) : Step
        /** [made]: how many playlists are in the library already. */
        data class Importing(val status: String, val made: Int) : Step
        data class Done(val report: SpotifyPlaylists.Report) : Step
        data class Failed(val message: String) : Step
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var web: SpotifyWeb? = null
    /** The account's playlists as last read, to go back to when an import is stopped. */
    private var listed: List<SpotifyPlaylist> = emptyList()

    private val _step = MutableStateFlow<Step>(Step.Idle)
    val step: StateFlow<Step> = _step

    private val _finished = Channel<Int>(Channel.CONFLATED)
    /** How many playlists an import made, once per import: said to the user when its screen is closed. */
    val finished: ReceiveChannel<Int> = _finished

    /** Signs in if needed and reads the user's playlists; nothing when there is something to show already (a rotation, an import that went on). */
    fun start(context: Context) {
        if (_step.value != Step.Idle) return
        val app = context.applicationContext
        run(Step.Connecting(tr("Lettura delle playlist da Spotify…"))) {
            val reader = SpotifySession.connect(app) { _step.value = Step.Connecting(it) }
            web = reader
            val playlists = reader.playlists()
            listed = playlists
            _step.value = if (playlists.isEmpty()) Step.Failed(tr("Non ci sono playlist nel tuo account Spotify.")) else Step.Choosing(playlists)
        }
    }

    fun import(context: Context, selected: List<SpotifyPlaylist>) {
        if (job?.isActive == true || selected.isEmpty()) return
        val app = context.applicationContext
        run(Step.Importing(tr("Lettura delle playlist da Spotify…"), 0)) {
            importAll(selected, Prefs.spotifyKeepInSync.value) { SpotifySession.connect(app, status = it) }
        }
    }

    /** Imports the public playlist [id] without signing in: the emulator's check of everything after the sign-in. */
    fun importPublic(context: Context, id: String) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        run(Step.Importing(tr("Lettura delle playlist da Spotify…"), 0)) {
            importAll(listOf(SpotifyPlaylist("spotify:playlist:$id", "", null, null))) { SpotifySession.connectToPublic(app, id) }
        }
    }

    /** An account's playlists, made up: the list is only seen after a sign-in, which the emulator's pictures can't do. */
    fun showSample() {
        _step.value = Step.Choosing(List(12) { SpotifyPlaylist("spotify:playlist:sample$it", "Playlist ${it + 1}", "Seaglass", null) })
    }

    /** What was chosen in the summary of the playlist at [index]: kept here, so that it stays when the summary is opened again, or after a rotation. */
    fun changed(index: Int, outcome: PlaylistImport.Outcome) {
        val done = _step.value as? Step.Done ?: return
        if (index !in done.report.imports.indices) return
        _step.value = Step.Done(done.report.copy(imports = done.report.imports.toMutableList().also { it[index] = outcome }))
    }

    private suspend fun importAll(selected: List<SpotifyPlaylist>, inSync: Boolean = false, connect: suspend ((String) -> Unit) -> SpotifyWeb) {
        val made = ArrayList<PlaylistImport.Outcome>()
        var line = ""
        fun say(text: String) {
            line = text
            _step.value = Step.Importing(text, made.size)
        }
        try {
            val report = SpotifyPlaylists.importAll(
                selected,
                read = { playlist ->
                    val before = line
                    // Android may have closed the page meanwhile, for its memory.
                    val reader = web?.takeIf { pageIsOpen } ?: connect(::say).also { web = it }
                    say(before)
                    try {
                        reader.content(playlist.uri)
                    } catch (e: IOException) {
                        // The token lasts about an hour: the player opened again has a new one.
                        if (e !is SpotifySessionExpired && pageIsOpen) throw e
                        val fresh = connect(::say).also { web = it }
                        say(before)
                        fresh.content(playlist.uri)
                    }
                },
                wasRead = { closePage() },
                make = PlaylistImport::importSource,
                status = ::say,
                onMade = { made += it },
                refresh = { playlist, content, say -> if (inSync) SpotifySync.refresh(playlist.uri, playlist.name, content, byLink = false, say) else null },
                link = { playlist, content, outcome ->
                    if (inSync) SpotifySync.link(outcome.playlist.id, playlist.uri, playlist.name, content, outcome.entries, byLink = false)
                },
            )
            if (report.imports.isNotEmpty()) _finished.trySend(report.imports.size)
            // Nothing at all came through: an error like the others, to try again.
            _step.value = report.failed.firstOrNull()?.takeIf { report.imports.isEmpty() }?.let { Step.Failed(it.second) } ?: Step.Done(report)
        } catch (e: CancellationException) {
            // Stopped halfway: the playlists already in the library stay, and are shown.
            _step.value = when {
                made.isNotEmpty() -> Step.Done(SpotifyPlaylists.Report(made, emptyList(), emptyList()))
                listed.isNotEmpty() -> Step.Choosing(listed)
                else -> Step.Idle
            }
            throw e
        }
    }

    /** Runs one step at a time; whatever goes wrong is shown, with "Riprova". */
    private fun run(first: Step, block: suspend () -> Unit) {
        _step.value = first
        // One that was just cancelled still says where it stopped.
        val before = job
        job = scope.launch {
            before?.join()
            _step.value = first
            try {
                // The sync of the playlists that are here already uses the same page.
                SpotifySync.holding { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The page closed under a step that was stopped is no error to show.
                ensureActive()
                closePage()
                _step.value = Step.Failed(e.message?.takeIf { it.isNotBlank() } ?: tr("Importazione non riuscita"))
            }
        }
    }

    /** The import has the page, or is about to. */
    internal val isBusy: Boolean get() = job?.isActive == true || pageIsOpen

    /** The page is the import's own, not the sync's. */
    internal val hasPage: Boolean get() = web != null

    private val pageIsOpen: Boolean get() = SpotifySession.view.value != null

    private fun closePage() {
        web = null
        SpotifySession.close()
    }

    /** "Annulla" while songs are looked up: the playlists made so far stay, and are shown. */
    fun stop() {
        job?.cancel()
        closePage()
    }

    /** The screen was closed. Only the songs' search goes on without it: reading Spotify stops, and what was shown is over. */
    fun leave() {
        if (_step.value is Step.Importing && !pageIsOpen) return
        job?.cancel()
        closePage()
        listed = emptyList()
        _step.value = Step.Idle
    }

    /** Another go after an error. */
    fun retry(context: Context) {
        _step.value = Step.Idle
        start(context)
    }

    /** "Esci da Spotify", then its sign-in page again, for another account. */
    fun signOut(context: Context) {
        closePage()
        listed = emptyList()
        val app = context.applicationContext
        run(Step.Connecting("")) {
            SpotifySession.signOut()
            job = null
            _step.value = Step.Idle
            start(app)
        }
    }
}
