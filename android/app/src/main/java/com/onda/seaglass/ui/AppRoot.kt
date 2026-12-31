package com.onda.seaglass.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.onda.seaglass.account.Account
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.Podcasts
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.SongTransition
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlaybackEvents
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.playback.ScreenshotAudio
import com.onda.seaglass.room.ListenTogether
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

private data class MenuRequest(val track: Track, val playlistId: String?, val playlistIndex: Int?)
private data class Toast(val text: String, val id: Long = System.nanoTime())

private data class Tab(val route: String, val title: String, val icon: ImageVector)

@Composable
fun AppRoot(launch: State<Launch?>) {
    SeaglassTheme {
        val nav = rememberNavController()
        val hazeState = rememberHazeState()
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var playerOpen by rememberSaveable { mutableStateOf(false) }
        var lyricsFirst by remember { mutableStateOf(false) }
        var tab by rememberSaveable { mutableStateOf("home") }
        var menu by remember { mutableStateOf<MenuRequest?>(null) }
        var picker by remember { mutableStateOf<Track?>(null) }
        var toast by remember { mutableStateOf<Toast?>(null) }
        var profileOpen by remember { mutableStateOf(false) }
        // Saved: Android may close the app while the browser is open for the sign-up.
        var welcomeOpen by rememberSaveable { mutableStateOf(false) }
        // Saved, as the welcome screen: Spotify may ask for a code sent by email.
        var spotifyOpen by rememberSaveable { mutableStateOf(false) }
        fun closeSpotify() {
            if (!spotifyOpen) return
            // Its page would go on unseen.
            com.onda.seaglass.spotify.SpotifyImport.leave()
            spotifyOpen = false
        }
        var roomOpen by rememberSaveable { mutableStateOf(false) }
        val welcomeDue by Account.welcome.collectAsStateWithLifecycle()
        val signedIn by Account.signedIn.collectAsStateWithLifecycle()
        val style = LocalStyle.current
        val state by PlayerController.state.collectAsStateWithLifecycle()
        val error by PlaybackEvents.error.collectAsStateWithLifecycle()

        val switchTab: (String) -> Unit = remember(nav) {
            { route ->
                if (route == tab) {
                    nav.popBackStack(route, inclusive = false)
                } else {
                    tab = route
                    nav.navigate(route) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        }

        val actions = remember(nav) {
            object : AppActions {
                override fun open(route: String) {
                    playerOpen = false
                    welcomeOpen = false
                    closeSpotify()
                    nav.navigate(route)
                }
                override fun back() {
                    nav.popBackStack()
                }
                override fun openPlayer() {
                    welcomeOpen = false
                    closeSpotify()
                    playerOpen = true
                }
                override fun showMenu(track: Track, playlistId: String?, playlistIndex: Int?) {
                    menu = MenuRequest(track, playlistId, playlistIndex)
                }
                override fun toast(text: String) {
                    toast = Toast(text)
                }
                override fun addToPlaylist(track: Track) {
                    picker = track
                }
                override fun openProfile() {
                    profileOpen = true
                }
                override fun importFromSpotify() {
                    spotifyOpen = true
                }
                override fun openRoom() {
                    roomOpen = true
                }
                override fun selectTab(route: String) {
                    playerOpen = false
                    switchTab(route)
                }
            }
        }

        LaunchedEffect(error) { error?.let { actions.toast(it) } }
        LaunchedEffect(toast?.id) {
            if (toast != null) {
                delay(2_200)
                toast = null
            }
        }
        LaunchedEffect(welcomeDue) {
            if (!welcomeDue) return@LaunchedEffect
            // Never over the player, a menu or a dialog.
            val free = !playerOpen && menu == null && picker == null && !profileOpen && !spotifyOpen && !roomOpen &&
                ListenTogether.invitation.value == null && Account.premiumPrompt.value == null &&
                com.onda.seaglass.core.CrashLog.pending() == null
            if (free) welcomeOpen = true
            Account.welcomeOffered(shown = free)
        }
        LaunchedEffect(signedIn) { if (signedIn) welcomeOpen = false }
        // Closed while it went on: its end is said wherever the user is; opened again, its screen shows what it did.
        LaunchedEffect(Unit) {
            for (made in com.onda.seaglass.spotify.SpotifyImport.finished) if (!spotifyOpen) actions.toast(tr("Playlist importate: %lld", made))
        }
        LaunchedEffect(Unit) { ListenTogether.notices.collect(actions::toast) }
        LaunchedEffect(Unit) { com.onda.seaglass.cast.GoogleCast.notices.collect(actions::toast) }
        val roomEnd = ListenTogether.state.collectAsStateWithLifecycle().value.end
        LaunchedEffect(roomEnd) {
            // Why a room ended is said once, wherever the user is; the room's own sheet shows it itself.
            val message = roomEnd?.message() ?: return@LaunchedEffect
            if (roomOpen) return@LaunchedEffect
            actions.toast(message)
            ListenTogether.forget()
        }
        LaunchedEffect(launch.value?.id) {
            val request = launch.value ?: return@LaunchedEffect
            handleLaunch(request, context, nav, actions, onTab = { tab = it }, onLyrics = { lyricsFirst = it }, onWelcome = { welcomeOpen = true })
        }

        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val hasPlayer = state.current != null
        // Room at the bottom of the pages for the bar and the mini player: Seaglass's floating glass,
        // or the flat styles' bars (the iPhone's reserved heights).
        val bottomPadding = if (style.isFlat) navBottom + flatReserved(style, hasPlayer) + 12.dp
        else navBottom + 8.dp + 64.dp + (if (hasPlayer) 72.dp else 0.dp) + 16.dp
        // The flat styles have no Settings tab: it is behind the profile, so a page opened there
        // belongs to whatever tab is showing.
        LaunchedEffect(style.isFlat) {
            if (style.isFlat && tab == "settings") {
                tab = "home"
                nav.navigate("home") {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }

        CompositionLocalProvider(
            LocalApp provides actions,
            LocalHazeState provides hazeState,
            LocalBottomPadding provides bottomPadding,
        ) {
            Box(Modifier.fillMaxSize().background(Background)) {
                if (!spotifyOpen) SpotifySyncPage()
                // Seaglass's player is always dark; the flat styles' follows the mode.
                SystemBarsFor(dark = if (playerOpen && hasPlayer && !style.isFlat) true else LocalPalette.current.dark)
                // Two layers for the glass: the background, and the pages over it. The bars refract
                // both; glass inside a page (the search field, buttons) refracts the background.
                PageBackground(Modifier.hazeSource(hazeState, zIndex = -1f))
                Box(Modifier.fillMaxSize().hazeSource(hazeState, zIndex = 0f)) {
                    NavHost(
                        navController = nav,
                        startDestination = "home",
                        enterTransition = { fadeIn(tween(220)) },
                        exitTransition = { fadeOut(tween(160)) },
                        popEnterTransition = { fadeIn(tween(220)) },
                        popExitTransition = { fadeOut(tween(160)) },
                    ) {
                        composable("home") { HomeScreen() }
                        composable("search") { SearchScreen() }
                        composable("library") { LibraryScreen() }
                        composable("settings") { SettingsScreen() }
                        composable("settings/{page}", listOf(navArgument("page") { type = NavType.StringType })) {
                            SettingsPage(it.arguments?.getString("page").orEmpty())
                        }
                        composable("downloads") { DownloadsScreen() }
                        composable("account") { AccountScreen() }
                        composable("equalizer") { EqualizerScreen() }
                        composable("liked") { LikedScreen() }
                        composable("history") { HistoryScreen() }
                        composable("device-music") { LocalFilesScreen() }
                        composable("recap") { MonthlyRecapScreen() }
                        composable("recap-year") { MonthlyRecapScreen(year = true) }
                        composable("listening-stats") { ListeningStatsScreen() }
                        composable("recognize") { RecognitionScreen() }
                        composable("podcasts") { PodcastsScreen() }
                        composable("podcast/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            PodcastScreen(it.arguments?.getString("id").orEmpty())
                        }
                        composable("smart/{kind}", listOf(navArgument("kind") { type = NavType.StringType })) {
                            SmartCollectionScreen(it.arguments?.getString("kind").orEmpty())
                        }
                        composable("local/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            LocalPlaylistScreen(it.arguments?.getString("id").orEmpty())
                        }
                        composable("mix-order/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            MixOrderScreen(it.arguments?.getString("id").orEmpty())
                        }
                        composable("artist/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            ArtistScreen(it.arguments?.getString("id").orEmpty())
                        }
                        composable("album/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            AlbumScreen(it.arguments?.getString("id").orEmpty())
                        }
                        composable("playlist/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            PlaylistScreen(it.arguments?.getString("id").orEmpty())
                        }
                        composable("song/{id}", listOf(navArgument("id") { type = NavType.StringType })) {
                            SongInfoScreen(it.arguments?.getString("id").orEmpty())
                        }
                    }
                }

                if (style.isFlat) {
                    Box(Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).fillMaxWidth()) {
                        if (style == InterfaceStyle.ONDA) {
                            MaterialYouBottomBar(tab, navBottom, switchTab) { lyricsFirst = false; playerOpen = true }
                        } else {
                            ClassicBottomBar(tab, navBottom, switchTab) { lyricsFirst = false; playerOpen = true }
                        }
                    }
                } else {
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = 640.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = navBottom + 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AnimatedVisibility(hasPlayer, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
                            MiniPlayer(onOpen = { lyricsFirst = false; playerOpen = true })
                        }
                        TabBar(tab, switchTab)
                    }
                }

                // A room next door ("Dispositivi vicini") is offered once, while the user isn't doing something else.
                val near = ListenTogether.around.collectAsStateWithLifecycle().value.offered
                val asking = ListenTogether.invitation.collectAsStateWithLifecycle().value != null
                val free = !asking && !roomOpen && !playerOpen && !spotifyOpen && !welcomeOpen && menu == null && picker == null && !profileOpen
                LaunchedEffect(near?.code, free) { if (near != null && free) ListenTogether.enter(near) }

                // Over the tabs and the mini player too, as the common streaming apps' profile menu.
                if (style.isFlat) ProfileDrawer(profileOpen) { profileOpen = false }

                AnimatedVisibility(
                    playerOpen && hasPlayer,
                    enter = slideInVertically(tween(320)) { it },
                    exit = slideOutVertically(tween(260)) { it },
                ) {
                    NowPlayingScreen(startWithLyrics = lyricsFirst, onClose = { playerOpen = false })
                }

                AnimatedVisibility(welcomeOpen, enter = fadeIn(tween(260)), exit = fadeOut(tween(200))) {
                    AccountWelcomeScreen(onClose = { welcomeOpen = false })
                }

                AnimatedVisibility(spotifyOpen, enter = slideInVertically(tween(320)) { it }, exit = slideOutVertically(tween(260)) { it }) {
                    SpotifyImportScreen(onClose = ::closeSpotify)
                }

                ListenTogetherScreen(roomOpen, onDismiss = { roomOpen = false })

                // Over every page, the player's and the room's too.
                AnimatedVisibility(
                    toast != null,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPadding),
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut(),
                ) {
                    GlassSurface(corner = 22.dp, tint = if (LocalPalette.current.dark) Color.Black.copy(alpha = 0.25f) else null) {
                        Text(
                            toast?.text.orEmpty(), color = Ink, fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        )
                    }
                }

                menu?.let { request ->
                    TrackMenu(
                        track = request.track,
                        playlistId = request.playlistId,
                        playlistIndex = request.playlistIndex,
                        onDismiss = { menu = null },
                        onShare = { track -> shareTrack(context, track) },
                        onArtist = { track -> scope.launch { openArtist(actions, track) } },
                    )
                }
                picker?.let { track -> PlaylistPicker(track, onDismiss = { picker = null }) }
                RoomInvitation(onJoined = { roomOpen = true })
                PremiumDialog()
                CrashReportDialog()
            }
        }
    }
}

private suspend fun handleLaunch(
    request: Launch,
    context: android.content.Context,
    nav: NavHostController,
    app: AppActions,
    onTab: (String) -> Unit,
    onLyrics: (Boolean) -> Unit,
    onWelcome: () -> Unit,
) {
    request.style?.let { key -> InterfaceStyle.entries.firstOrNull { it.key == key } }?.let(Prefs.interfaceStyle::set)
    request.mode?.let { key -> com.onda.seaglass.data.AppearanceMode.entries.firstOrNull { it.key == key } }?.let(Prefs.appearanceMode::set)
    request.route?.let { app.open(it) }
    request.videoId?.takeIf { request.scene == null }?.let { videoId ->
        runCatching { InnerTube.radio(videoId) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { radio ->
            PlayerController.play(radio)
            app.openPlayer()
        }
        return
    }
    if (request.openPlayer) app.openPlayer()
    val scene = request.scene ?: return
    // Screens for the screenshots in CI.
    fun tab(route: String) {
        onTab(route)
        nav.navigate(route) { launchSingleTop = true }
    }
    if (scene.startsWith("metrolist-preview-") && com.onda.seaglass.BuildConfig.SCREENSHOT_AUDIO) {
        val page = scene.removePrefix("metrolist-preview-")
        val tracks = listOf(
            Track(ScreenshotAudio.firstMixId, "Luce sulle rive", listOf("Studio di prova"),
                duration = ScreenshotAudio.duration, artworkUrl = "file:///android_asset/material-a.png"),
            Track(ScreenshotAudio.nextMixId, "Orizzonte di vetro", listOf("Studio di prova"),
                duration = ScreenshotAudio.duration, artworkUrl = "file:///android_asset/material-b.png"),
        )
        val library = com.onda.seaglass.data.Library
        val playlistName = "Sessione di prova"
        val names = listOf(playlistName, "Mare calmo", "Sera blu", "Vento", "Riva", "Alba")
        for (name in names.asReversed()) {
            val entry = library.playlists.value.firstOrNull { it.name == name }
                ?: library.createPlaylist(name, tracks)
            com.onda.seaglass.data.PlaylistUsage.noteOpened(entry.id)
        }
        val playlist = library.playlists.value.first { it.name == playlistName }
        for (track in tracks.asReversed()) {
            library.recordPlay(track)
            if (!library.isLiked(track)) library.toggleLike(track)
        }
        val verses = listOf(
            "Nella quiete cambiano i colori",
            "La luce scorre lungo le rive",
            "Seguo il vento fino all’orizzonte",
            "Sul vetro resta un riflesso",
            "Passano lenti i giorni",
            "E un altro cielo prende forma",
        )
        if (page == "home" && Prefs.interfaceStyle.value != InterfaceStyle.ONDA) {
            tab("home")
            android.util.Log.i("MetrolistPreview", "ready ${Prefs.appearanceMode.value.key} $page")
            return
        }
        com.onda.seaglass.data.Lyrics.write(
            tracks.first(),
            com.onda.seaglass.data.LyricsState.Synced(
                verses.mapIndexed { index, text -> com.onda.seaglass.data.LyricLine(index, index * 6.0, text) },
            ),
        )
        Prefs.transition.set(SongTransition.OFF)
        Prefs.setAutoRadio(false)
        PlayerController.play(tracks, shuffle = false, source = playlistName, playlistId = playlist.id)
        withTimeoutOrNull(25_000) {
            PlayerController.state.first { it.current?.id == tracks.first().id && it.isPlaying }
        } ?: error("The synthetic screenshot track did not start")
        PlayerController.seek(7_500L)
        PlayerController.pause()
        when (page) {
            "home", "search", "library" -> tab(page)
            "playlist" -> { tab("library"); nav.navigate("local/${playlist.id}") }
            "appearance" -> nav.navigate("settings/appearance")
            "settings" -> nav.navigate("settings")
            "room" -> app.openRoom()
            "recognition" -> nav.navigate("recognize")
            "player", "lyrics" -> { onLyrics(page == "lyrics"); app.openPlayer() }
        }
        android.util.Log.i("MetrolistPreview", "ready ${Prefs.appearanceMode.value.key} $page")
        return
    }
    when (scene) {
        "search" -> {
            tab("search")
            request.query?.let(SearchModel::search)
        }
        "library", "home" -> tab(scene)
        "recap", "recap-year", "listening-stats", "recognize", "podcasts" -> {
            tab("library")
            nav.navigate(scene)
        }
        "settings" -> if (Prefs.interfaceStyle.value.isFlat) nav.navigate("settings") else tab(scene)
        "profile" -> app.openProfile()
        "account-welcome" -> onWelcome()
        // Spotify's sign-in page; with "choice", an account's playlists (made up); with a public playlist's id, everything
        // that comes after them. On the emulator only: it's a Premium feature.
        "spotify" -> if (com.onda.seaglass.account.Account.screenshots) {
            when (val query = request.query) {
                null -> {}
                "choice" -> com.onda.seaglass.spotify.SpotifyImport.showSample()
                else -> com.onda.seaglass.spotify.SpotifyImport.importPublic(context, query)
            }
            app.importFromSpotify()
        }
        "equalizer" -> {
            request.query?.let { key -> com.onda.seaglass.playback.EqualizerPreset.entries.firstOrNull { it.key == key } }
                ?.let(com.onda.seaglass.playback.Equalizer::select)
            tab("settings")
            nav.navigate("equalizer")
        }
        "settings/audio", "settings/playback", "settings/party", "settings/storage", "settings/appearance", "settings/updates", "settings/lyrics", "settings/listenbrainz", "account" -> {
            tab("settings")
            nav.navigate(scene)
        }
        "player", "lyrics", "queue", "translate", "mini", "player-below" -> {
            if (scene == "translate") com.onda.seaglass.data.LyricsTranslator.translateOnOpen.value = true
            // The classic player scrolled down to its cards (see `ClassicPlayerPage`).
            if (scene == "player-below") PlayerLaunch.showCards = true
            val query = request.query ?: "Daft Punk Get Lucky"
            val song = runCatching { InnerTube.searchSongs(query).firstOrNull() }.getOrNull() ?: return
            PlayerController.playRadio(song)
            // The Home with the mini player (the flat styles' bars).
            if (scene == "mini") return
            onLyrics(scene == "lyrics" || scene == "translate")
            delay(1_500)
            app.openPlayer()
        }
        // A podcast's page, or its latest episode in the player ("episode-notes": its chapters and description).
        "podcast", "episode", "episode-notes" -> {
            // (What went wrong is in the screenshots' log: without it the scene only stays on the Home.)
            val show = runCatching { Podcasts.searchShows(request.query ?: "BBC") }
                .onFailure { android.util.Log.w("Scene", "no podcasts", it) }.getOrNull()?.firstOrNull()
            if (show == null) {
                android.util.Log.w("Scene", "no podcast for ${request.query}")
                return
            }
            if (scene == "podcast") {
                tab("library")
                nav.navigate("podcast/${show.id}")
                return
            }
            val episode = runCatching { Podcasts.page(show.id) }
                .onFailure { android.util.Log.w("Scene", "no podcast page", it) }.getOrNull()?.episodes?.firstOrNull() ?: return
            PlayerController.playEpisode(episode)
            onLyrics(scene == "episode-notes")
            delay(1_500)
            app.openPlayer()
        }
        "karaoke" -> {
            // The AI karaoke on the emulator: the model downloaded, the chorus separated and the voice taken away.
            val song = runCatching { InnerTube.radio(request.videoId ?: "dQw4w9WgXcQ").firstOrNull() }.getOrNull() ?: return
            com.onda.seaglass.playback.karaoke.Karaoke.setMode(com.onda.seaglass.playback.karaoke.KaraokeMode.NO_VOCALS)
            PlayerController.play(listOf(song))
            delay(3_000)
            PlayerController.seek(43_000)
            app.openPlayer()
        }
        "automix" -> {
            if (!com.onda.seaglass.BuildConfig.SCREENSHOT_AUDIO) return
            val tracks = listOf(
                Track(ScreenshotAudio.firstMixId, "124 BPM test pulses", listOf("Seaglass"), duration = ScreenshotAudio.duration),
                Track(ScreenshotAudio.nextMixId, "132 BPM test pulses", listOf("Seaglass"), duration = ScreenshotAudio.duration),
            )
            Prefs.transition.set(SongTransition.AUTOMIX)
            Prefs.setAutoRadio(false)
            PlayerController.play(tracks, shuffle = false)
            withTimeoutOrNull(30_000) {
                PlayerController.state.first { it.current?.id == ScreenshotAudio.firstMixId && it.isPlaying }
            } ?: return
            delay(1_000)
            PlayerController.seek(((ScreenshotAudio.duration - 65) * 1000).toLong())
            app.openPlayer()
        }
        "download" -> {
            // Downloads on the emulator: an album downloaded whole (the download service in the
            // foreground), then the Downloads page with their progress.
            val results = runCatching { InnerTube.searchCatalog(request.query ?: "Random Access Memories") }.getOrNull() ?: return
            val album = results.top?.takeIf { it.kind == com.onda.seaglass.model.MusicItem.Kind.ALBUM } ?: results.albums.firstOrNull() ?: return
            val tracks = runCatching { InnerTube.album(album.id).tracks }.getOrNull()?.take(5) ?: return
            com.onda.seaglass.data.Downloads.download(tracks)
            tab("library")
            nav.navigate("downloads")
        }
        "mix-order" -> {
            // "Ordina per il mix" on the songs the "download" scene left on the phone, or, when YouTube gave none, on an album's.
            val here = com.onda.seaglass.data.Downloads.items.value.values.filter { it.isComplete }.map { it.track }.ifEmpty {
                runCatching { InnerTube.album(InnerTube.searchCatalog("Random Access Memories").albums.first().id).tracks.take(8) }
                    .onFailure { android.util.Log.w("Scene", "no album", it) }.getOrNull().orEmpty()
            }
            if (here.isEmpty()) return
            val playlist = Library.createPlaylist("Mix", here)
            tab("library")
            nav.navigate("mix-order/${playlist.id}")
        }
        "artist", "album" -> {
            val results = runCatching { InnerTube.searchCatalog(request.query ?: "Daft Punk") }.getOrNull() ?: return
            val item = if (scene == "artist") {
                results.top?.takeIf { it.kind == com.onda.seaglass.model.MusicItem.Kind.ARTIST } ?: results.artists.firstOrNull()
            } else {
                results.top?.takeIf { it.kind == com.onda.seaglass.model.MusicItem.Kind.ALBUM } ?: results.albums.firstOrNull()
            }
            item?.route()?.let(app::open)
        }
    }
}

@Composable
private fun TabBar(selected: String, onSelect: (String) -> Unit) {
    val tabs = listOf(
        // The iPhone's order: Cerca last, on its own side of the bar.
        Tab("home", tr("Home"), Icons.Rounded.Home),
        Tab("library", tr("Libreria"), Icons.Rounded.LibraryMusic),
        Tab("settings", tr("Impostazioni"), Icons.Rounded.Settings),
        Tab("search", tr("Cerca"), Icons.Rounded.Search),
    )
    val accent = LocalAccent.current
    GlassSurface(Modifier.fillMaxWidth().height(64.dp), corner = 32.dp) {
        Row(Modifier.fillMaxSize().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            for (item in tabs) {
                val isSelected = item.route == selected
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(28.dp))
                        .background(if (isSelected) Ink.copy(alpha = 0.1f) else Color.Transparent)
                        .clickable { onSelect(item.route) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.icon, null, tint = if (isSelected) accent else Ink.copy(alpha = 0.85f), modifier = Modifier.size(24.dp))
                    Text(
                        item.title, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (isSelected) accent else Ink.copy(alpha = 0.85f),
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(onOpen: () -> Unit) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.isPlaying, track.videoId, state.durationMs) {
        while (true) {
            progress = if (state.durationMs > 0) (PlayerController.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
            if (!state.isPlaying) break
            delay(500)
        }
    }
    val accent = LocalAccent.current
    GlassSurface(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clickable(onClick = onOpen)
            // Swiped up, it opens the player.
            .pointerInput(Unit) {
                var pulled = 0f
                detectVerticalDragGestures(
                    onDragStart = { pulled = 0f },
                    onDragEnd = { if (pulled < -40f) onOpen() },
                ) { change, amount ->
                    change.consume()
                    pulled += amount
                }
            },
        corner = 22.dp,
    ) {
        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.mediumArtwork, Modifier.size(44.dp), RoundedCornerShape(8.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Secondary, fontSize = 13.sp)
            }
            IconButton(onClick = PlayerController::toggle) {
                Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, tr("Riproduci o metti in pausa"), modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = PlayerController::next) {
                Icon(Icons.Rounded.SkipNext, tr("Brano successivo"), modifier = Modifier.size(28.dp))
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 18.dp)
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Ink.copy(alpha = 0.12f)),
        ) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(accent))
        }
    }
}

/**
 * After a crash, at the next launch: what happened, to share with whoever makes the app (the phone,
 * Android's version and where in the app it stopped; see [com.onda.seaglass.core.CrashLog]). Shared
 * only if the user chooses to, through Android's menu.
 */
@Composable
private fun CrashReportDialog() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var report by remember { mutableStateOf(com.onda.seaglass.core.CrashLog.pending()) }
    val shown = report ?: return
    fun close() {
        com.onda.seaglass.core.CrashLog.clear()
        report = null
    }
    AlertDialog(
        onDismissRequest = ::close,
        containerColor = DialogColor,
        title = { Text(tr("Seaglass si è chiusa per un errore")) },
        text = {
            Text(tr("L'ultima volta Seaglass si è chiusa all'improvviso. Puoi inviare i dettagli dell'errore a chi sviluppa l'app, per farlo correggere: dicono il modello del telefono, la versione di Android e il punto dell'app in cui si è fermata."))
        },
        confirmButton = {
            TextButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, "Seaglass crash")
                    .putExtra(android.content.Intent.EXTRA_TEXT, shown)
                runCatching { context.startActivity(android.content.Intent.createChooser(send, tr("Condividi i dettagli"))) }
                close()
            }) { Text(tr("Condividi i dettagli")) }
        },
        dismissButton = { TextButton(onClick = ::close) { Text(tr("Chiudi")) } },
    )
}

/** Spotify's player while the playlists linked to it are synced: a page without a size doesn't load whole, so it is under the app, out of sight and of reach. */
@Composable
private fun SpotifySyncPage() {
    val page by com.onda.seaglass.spotify.SpotifySession.view.collectAsStateWithLifecycle()
    val web = page ?: return
    androidx.compose.runtime.key(web) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { android.widget.FrameLayout(it).apply { descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS } },
            modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
            onRelease = com.onda.seaglass.spotify.SpotifySession::release, update = com.onda.seaglass.spotify.SpotifySession::show,
        )
    }
    // Takes the touches the pages over it leave.
    Box(Modifier.fillMaxSize().pointerInput(Unit) {})
}
