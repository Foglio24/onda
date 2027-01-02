package com.onda.seaglass.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.onda.seaglass.BuildConfig
import com.onda.seaglass.R
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.nameKey
import com.onda.seaglass.model.uniqued
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The library as a car's screen shows it (Android Auto): four pages of rows, and the queue each row plays.
 * A row carries only its name and an ID ("song/<place in the list>/<song>/<list>"): the songs are found
 * again when it is touched, since Android Auto sends back nothing else.
 */
class CarLibrary(private val music: Music) {
    /** Where the songs come from: the app's library, or a check's. */
    interface Music {
        val liked: List<Track>
        val playlists: List<Playlist>
        val downloads: List<Track>
        val history: List<Track>
        val lastPlaylist: String?
        val playing: String?
        val resume: PlayerController.ResumePoint?
        suspend fun picks(): List<Track>
        suspend fun search(query: String): List<Track>
        suspend fun radio(videoId: String): List<Track>
    }

    /** What to play: see [PlayerController.play]. */
    data class Queue(
        val tracks: List<Track>, val start: Int = 0, val shuffle: Boolean? = null, val source: String = "",
        val playlistId: String? = null, val positionMs: Long = 0,
    )

    private class SongList(val tracks: List<Track>, val title: String, val playlistId: String? = null)

    /** The songs of the last search, for its rows. */
    private var found: List<Track> = emptyList()

    val root: MediaItem get() = folder(ROOT, "Seaglass", null, null)

    /** The rows of the page [id], or null when there is no such page. */
    suspend fun children(id: String): List<MediaItem>? = when (id) {
        ROOT -> listOf(
            folder(HOME, tr("Per te"), null, R.drawable.ic_car_home), folder(PLAYLISTS, tr("Playlist"), null, R.drawable.ic_car_playlists),
            folder(DOWNLOADS, tr("Scaricati"), null, R.drawable.ic_car_downloads), folder(RECENT, tr("Recenti"), null, R.drawable.ic_car_recent),
        )
        HOME -> home()
        PLAYLISTS -> playlists().map { list ->
            val key = list.playlistId?.let { "$PLAYLIST$it" } ?: LIKED
            folder(key, list.title, list.tracks.first().mediumArtwork, null)
        }
        // Rows of songs, the first one plays them all in a random order.
        else -> list(id)?.let { list ->
            if (list.tracks.isEmpty()) emptyList()
            else listOf(action("$SHUFFLE$id", tr("Riproduzione casuale"), null, R.drawable.ic_car_shuffle)) + songs(list.tracks, id)
        }
    }

    private suspend fun home(): List<MediaItem> {
        val quick = tr("Avvio rapido")
        return buildList {
            music.resume?.let { point -> point.track?.let { add(action(RESUME, tr("Riprendi %@", it.title), it.artist, R.drawable.ic_car_play, it.mediumArtwork, quick)) } }
            if (music.liked.isNotEmpty()) add(action(FAVOURITES, tr("Preferiti"), null, R.drawable.ic_car_heart, group = quick))
            QuickPlay.lastPlaylist(music.playlists, music.lastPlaylist)?.let {
                add(action(LAST_PLAYLIST, tr("Ultima playlist"), it.name, R.drawable.ic_car_playlists, group = quick))
            }
            if (QuickPlay.radioSeed(music.history, music.liked, null) != null) add(action(RADIO, tr("Radio"), null, R.drawable.ic_car_radio, group = quick))
            addAll(songs(music.picks(), PICKS, tr("Scelti per te")))
        }
    }

    private fun playlists(): List<SongList> =
        (listOf(SongList(music.liked, tr("Preferiti"))) + music.playlists.map { SongList(it.tracks, it.name, it.id) }).filter { it.tracks.isNotEmpty() }

    private suspend fun list(id: String): SongList? = when {
        id == LIKED -> SongList(music.liked, tr("Preferiti"))
        id == DOWNLOADS -> SongList(music.downloads, tr("Scaricati"))
        id == RECENT -> SongList(music.history.uniqued(), tr("Recenti"))
        id == PICKS -> SongList(music.picks(), tr("Scelti per te"))
        id == SEARCH -> SongList(found, "")
        id.startsWith(PLAYLIST) -> music.playlists.firstOrNull { it.id == id.removePrefix(PLAYLIST) }?.let { SongList(it.tracks, it.name, it.id) }
        else -> null
    }

    /** What the row [id] plays, or null when it's gone. */
    suspend fun queue(id: String): Queue? = when {
        id == RESUME -> music.resume?.let { Queue(it.tracks, it.index, source = it.source, playlistId = it.playlistId, positionMs = it.positionMs) }
        id == FAVOURITES -> music.liked.takeIf { it.isNotEmpty() }?.let { Queue(it, shuffle = true, source = tr("Preferiti")) }
        id == LAST_PLAYLIST -> QuickPlay.lastPlaylist(music.playlists, music.lastPlaylist)?.let { Queue(it.tracks, shuffle = false, source = it.name, playlistId = it.id) }
        id == RADIO -> QuickPlay.radioSeed(music.history, music.liked, music.playing)?.let { radio(it) }
        id.startsWith(SHUFFLE) -> list(id.removePrefix(SHUFFLE))?.takeIf { it.tracks.isNotEmpty() }?.let { Queue(it.tracks, shuffle = true, source = it.title, playlistId = it.playlistId) }
        else -> chosen(id)?.let { (list, place) -> Queue(list.tracks, place, source = list.title, playlistId = list.playlistId) }
    }

    /** The song of the row [id] alone. */
    suspend fun song(id: String): Track? = chosen(id)?.let { (list, place) -> list.tracks[place] }

    private suspend fun chosen(id: String): Pair<SongList, Int>? {
        if (!id.startsWith(SONG)) return null
        val (place, videoId, key) = id.removePrefix(SONG).split('/', limit = 3).takeIf { it.size == 3 } ?: return null
        val list = list(key) ?: return null
        // The list may have changed since it was shown.
        val index = place.toIntOrNull()?.takeIf { list.tracks.getOrNull(it)?.videoId == videoId } ?: list.tracks.indexOfFirst { it.videoId == videoId }
        return if (index < 0) null else list to index
    }

    private suspend fun radio(seed: Track): Queue = Queue((listOf(seed) + music.radio(seed.videoId)).uniqued(), shuffle = false, source = tr("Radio"))

    /** Asked for by voice ("metti … su Seaglass"): one of the user's playlists, or a song and its radio. */
    suspend fun find(query: String): Queue? {
        val asked = nameKey(query)
        if (query.isBlank()) return queue(RESUME) ?: queue(FAVOURITES) ?: queue(RADIO)
        if (asked.isNotEmpty()) {
            playlists().firstOrNull { nameKey(it.title) == asked }?.let { return Queue(it.tracks, source = it.title, playlistId = it.playlistId) }
        }
        return music.search(query).firstOrNull()?.let { radio(it) }
    }

    /** The rows for a search on the car's keyboard or by voice. */
    suspend fun search(query: String): List<MediaItem> {
        found = music.search(query)
        return songs(found, SEARCH)
    }

    // MARK: Rows

    private fun songs(tracks: List<Track>, list: String, group: String? = null): List<MediaItem> = tracks.take(MOST_ROWS).mapIndexed { place, track ->
        item("$SONG$place/${track.videoId}/$list", track.title, track.artist, ArtworkProvider.uri(track.mediumArtwork), MediaMetadata.MEDIA_TYPE_MUSIC, plays = true, group)
    }

    private fun folder(id: String, title: String, artwork: String?, icon: Int?): MediaItem =
        item(id, title, null, ArtworkProvider.uri(artwork) ?: icon?.let(::drawable), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, plays = false)

    private fun action(id: String, title: String, subtitle: String?, icon: Int, artwork: String? = null, group: String? = null): MediaItem =
        item(id, title, subtitle, ArtworkProvider.uri(artwork) ?: drawable(icon), MediaMetadata.MEDIA_TYPE_PLAYLIST, plays = true, group)

    private fun drawable(icon: Int): Uri = Uri.parse("android.resource://${BuildConfig.APPLICATION_ID}/$icon")

    @OptIn(UnstableApi::class)
    private fun item(id: String, title: String, subtitle: String?, artwork: Uri?, type: Int, plays: Boolean, group: String? = null): MediaItem =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(subtitle).setSubtitle(subtitle).setArtworkUri(artwork)
                .setIsPlayable(plays).setIsBrowsable(!plays).setMediaType(type)
                .setExtras(Bundle().apply { group?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) } })
                .build(),
        ).build()

    companion object {
        const val ROOT = "root"
        private const val HOME = "home"
        private const val PLAYLISTS = "playlists"
        private const val DOWNLOADS = "downloads"
        private const val RECENT = "recent"
        private const val LIKED = "liked"
        private const val PICKS = "picks"
        private const val SEARCH = "search"
        private const val PLAYLIST = "playlist/"
        private const val SONG = "song/"
        private const val SHUFFLE = "shuffle/"
        private const val RESUME = "start/resume"
        private const val FAVOURITES = "start/favourites"
        private const val LAST_PLAYLIST = "start/playlist"
        private const val RADIO = "start/radio"
        /** The most songs a page lists: who drives doesn't scroll further (the queue has them all). */
        private const val MOST_ROWS = 300
        /** Rows whose lists change while driving. */
        val changing = listOf(HOME, PLAYLISTS, DOWNLOADS, RECENT)

        /** The app's own library. */
        val app = CarLibrary(object : Music {
            override val liked get() = Library.liked.value
            override val playlists get() = Library.playlists.value
            override val downloads get() = Downloads.items.value.values.filter { it.isComplete }.sortedByDescending { it.started }.map { it.track }
            override val history get() = Library.history.value
            override val lastPlaylist get() = Prefs.lastPlaylist.value
            override val playing get() = PlayerController.state.value.current?.videoId
            override val resume get() = PlayerController.resumePoint()

            // Without a connection the page still opens, with the rest.
            override suspend fun picks() = orNothing { Recommendations.quickPicks(refresh = false) }
            override suspend fun search(query: String) = orNothing { InnerTube.searchSongs(query) }
            override suspend fun radio(videoId: String) = orNothing { Recommendations.suitable(InnerTube.radio(videoId)) }

            private suspend fun orNothing(ask: suspend () -> List<Track>): List<Track> = try {
                withTimeoutOrNull(10_000) { ask() }.orEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        })
    }
}

/**
 * What the playback service answers to who controls it: the app's own screens, the notification, headphones,
 * and Android Auto, which browses [library] too.
 */
@OptIn(UnstableApi::class)
class LibraryCallback(
    private val scope: CoroutineScope,
    private val library: CarLibrary,
    private val hasAccountAccess: () -> Boolean,
) : MediaLibrarySession.Callback {
    /** Who may read the library's names: the app itself, the system, cars and Google's assistant; not any app installed. */
    private fun mayBrowse(session: MediaSession, browser: MediaSession.ControllerInfo): Boolean =
        hasAccountAccess() &&
            (browser.uid == android.os.Process.myUid() || browser.isTrusted || session.isAutoCompanionController(browser) ||
                session.isAutomotiveController(browser) || (browser.isPackageNameVerified && browser.packageName in assistants))

    private fun <T : Any> answer(session: MediaSession, browser: MediaSession.ControllerInfo, ask: suspend () -> LibraryResult<T>): ListenableFuture<LibraryResult<T>> {
        if (!mayBrowse(session, browser)) return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        return later(ask)
    }

    private fun <T> later(ask: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        val job = scope.launch {
            try {
                future.set(ask())
            } catch (cancelled: CancellationException) {
                future.cancel(false)
                throw cancelled
            } catch (error: Exception) {
                future.setException(error)
            }
        }
        // The service going away with the question open.
        job.invokeOnCompletion { if (it != null) future.cancel(false) }
        return future
    }

    override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
        answer(session, browser) {
            // Playlists as a grid of covers, songs as a list.
            val style = Bundle().apply {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
            }
            LibraryResult.ofItem(library.root, LibraryParams.Builder().setExtras(style).build())
        }

    override fun onGetChildren(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer(session, browser) {
        val rows = library.children(parentId) ?: return@answer LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        LibraryResult.ofItemList(rows.page(page, pageSize), params)
    }

    override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> {
        if (!mayBrowse(session, browser)) return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        scope.launch { session.notifySearchResultChanged(browser, query, library.search(query).size, params) }
        return Futures.immediateFuture(LibraryResult.ofVoid())
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer(session, browser) {
        LibraryResult.ofItemList(library.search(query).page(page, pageSize), params)
    }

    private fun List<MediaItem>.page(page: Int, size: Int): List<MediaItem> = asSequence().drop((page.toLong() * size).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()).take(size).toList()

    /** "Next" from the app, the notification or headphones: a song left early counts as skipped. */
    @Deprecated("Still called by Media3 1.11 for every player command")
    override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int {
        if (!hasAccountAccess()) return SessionError.ERROR_PERMISSION_DENIED
        if (playerCommand == androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT || playerCommand == androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) ListeningLog.noteSkip()
        return androidx.media3.session.SessionResult.RESULT_SUCCESS
    }

    /** Items from controllers arrive without their link: it is rebuilt from the song's ID. */
    override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> {
        if (!hasAccountAccess()) return Futures.immediateFuture(emptyList())
        if (mediaItems.all { it.toTrack() != null }) return Futures.immediateFuture(mediaItems.map(::linked))
        return later { mediaItems.mapNotNull { item -> if (item.toTrack() != null) linked(item) else library.song(item.mediaId)?.toMediaItem() } }
    }

    private fun linked(item: MediaItem) = item.buildUpon().setUri(streamUri(item.mediaId)).build()

    /** The app sets whole queues; the car says only which row was touched, or what was asked for by voice. */
    override fun onSetMediaItems(
        mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long,
    ): ListenableFuture<MediaItemsWithStartPosition> {
        if (!hasAccountAccess()) return Futures.immediateFailedFuture(IllegalStateException("Sign-in required"))
        val asked = mediaItems.singleOrNull()?.takeIf { it.toTrack() == null }
            ?: return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
        return later {
            val query = asked.requestMetadata.searchQuery
            val queue = if (query != null) library.find(query) else library.queue(asked.mediaId)
            start(queue ?: throw UnsupportedOperationException("Nothing to play for ${asked.mediaId}"))
        }
    }

    /** Play with nothing in the queue (the car's or the headphones' button): what was playing last. */
    override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaItemsWithStartPosition> = later {
        check(hasAccountAccess()) { "Sign-in required" }
        start(library.find("") ?: throw UnsupportedOperationException("Nothing to resume"), adopt = isForPlayback)
    }

    private fun start(queue: CarLibrary.Queue, adopt: Boolean = true): MediaItemsWithStartPosition {
        check(hasAccountAccess()) { "Sign-in required" }
        val (items, index) = PlayerController.arranged(queue.tracks, queue.start, queue.shuffle, queue.source, queue.playlistId, adopt)
        if (adopt) PartySession.queueStarted()
        return MediaItemsWithStartPosition(items, index, if (queue.positionMs > 0) queue.positionMs else C.TIME_UNSET)
    }

    private companion object {
        val assistants = setOf("com.google.android.googlequicksearchbox", "com.google.android.carassistant")
    }
}
