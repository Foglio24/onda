package com.onda.seaglass.ui

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import com.onda.seaglass.data.InterfaceStyle
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.DailyMix
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.PlaylistUsage
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.Mood
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration
import com.onda.seaglass.playback.PlayerController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** The Home's picks, kept while the app is open. */
private object HomeModel {
    val quickPicks = MutableStateFlow<List<Track>>(emptyList())
    var loadedDay = -1L
}

/**
 * Home starts with the user's saved playlists. Recommendations, easy access to favourites and
 * downloads, and recently played songs follow in the current appearance.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen() {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val liked by Library.liked.collectAsStateWithLifecycle()
    val playlists by Library.playlists.collectAsStateWithLifecycle()
    val openedPlaylists by PlaylistUsage.opened.collectAsStateWithLifecycle()
    val recentPlaylists = remember(playlists, openedPlaylists) { PlaylistUsage.sorted(playlists, openedPlaylists).take(6) }
    val history by Library.history.collectAsStateWithLifecycle()
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    // The day's mixes follow the taste profile, which the log changes.
    val events by ListeningLog.events.collectAsStateWithLifecycle()
    val picks by HomeModel.quickPicks.collectAsStateWithLifecycle()
    // An artist hidden from a song's menu leaves the page at once, not at the next refresh.
    val hiddenArtists by HiddenArtists.names.collectAsStateWithLifecycle()
    val quickPicks = remember(picks, hiddenArtists) { HiddenArtists.keep(picks) }
    var refreshing by remember { mutableStateOf(false) }
    var busyItem by remember { mutableStateOf<String?>(null) }
    val resume = remember(state.current == null) { if (state.current == null) PlayerController.resumePoint() else null }
    val mixes = remember(Recommendations.today, liked, playlists, history.firstOrNull(), events.size, downloads.size, hiddenArtists) { Recommendations.dailyMixes() }

    LaunchedEffect(Recommendations.today, history.isEmpty()) {
        if (HomeModel.loadedDay != Recommendations.today || HomeModel.quickPicks.value.isEmpty()) {
            HomeModel.quickPicks.value = Recommendations.quickPicks(refresh = false)
            HomeModel.loadedDay = Recommendations.today
        }
    }

    /** One action at a time, with a spinner on what started it. */
    fun perform(id: String, work: suspend () -> Unit) {
        if (busyItem != null) return
        busyItem = id
        scope.launch {
            runCatching { work() }.onFailure { app.toast(it.message ?: tr("Ricerca non riuscita")) }
            busyItem = null
        }
    }

    val style = LocalStyle.current
    var filter by rememberSaveable { mutableStateOf("all") }
    // The day's mix saved as a playlist from its card (Classico): for that day.
    var savedMix by rememberSaveable { mutableStateOf<String?>(null) }
    val refresh: () -> Unit = {
        scope.launch {
            refreshing = true
            // New "Scelti per te"; the daily mixes stay the day's.
            HomeModel.quickPicks.value = Recommendations.quickPicks(refresh = true)
            refreshing = false
        }
    }
    // Saved playlists have their own section. Favourites and downloads remain in quick access.
    val shortcuts = buildList {
        if (liked.isNotEmpty()) {
            val (title, tint) = when (style) {
                InterfaceStyle.SEAGLASS -> tr("Preferiti") to SystemColors.pink
                // The heart as the common streaming apps', violet.
                InterfaceStyle.CLASSIC -> tr("Brani che ti piacciono") to Color(0.45f, 0.20f, 0.85f)
                InterfaceStyle.ONDA -> tr("Preferiti") to MaterialTheme.colorScheme.tertiary
            }
            add(Shortcut("liked", title, liked.size, Icons.Rounded.Favorite, tint, state.plays(null, tr("Preferiti"))) { app.open("liked") })
        }
        val saved = downloads.values.count { it.isComplete }
        if (saved > 0) {
            add(Shortcut("downloads", tr("Download"), saved, Icons.Rounded.DownloadForOffline, SystemColors.blue, state.plays(null, tr("Download"))) { app.open("downloads") })
        }
    }
    val playingPlaylist = state.playlistId.takeIf { state.current != null }
    val openPlaylist: (Playlist) -> Unit = { playlist -> app.open("local/${playlist.id}") }

    if (style.isFlat) {
        val home = FlatHomeData(shortcuts, mixes, resume, quickPicks, history, busyItem, savedMix, ::perform, { app.open("history") }) { mix ->
            perform(mix.id) {
                Library.createPlaylist(tr("%@ e simili", mix.artist), Recommendations.tracks(mix))
                savedMix = "${Recommendations.today}|${mix.id}"
                app.toast(tr("Salvato"))
            }
        }
        if (style == InterfaceStyle.CLASSIC) ClassicHomeWash()
        Column(Modifier.fillMaxSize()) {
            // The profile with the filters beside it, in one row, as the common streaming apps.
            ClassicHeader(
                null,
                middle = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClassicPill(tr("Tutti"), filter == "all") { filter = "all" }
                        ClassicPill(tr("Musica"), filter == "music") { filter = "music" }
                    }
                },
                trailing = { RecognizeButton() },
            )
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = refresh, modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = LocalBottomPadding.current),
                    verticalArrangement = Arrangement.spacedBy(if (style == InterfaceStyle.ONDA) 28.dp else 26.dp),
                ) {
                    if (style == InterfaceStyle.ONDA) item { MaterialYouWelcome() }
                    savedPlaylists(recentPlaylists, playingPlaylist, openPlaylist)
                    if (style == InterfaceStyle.ONDA) materialYouHome(home) else classicHome(home)
                }
            }
        }
        return
    }

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val wide = isRegularWidth()
    fun playMix(mix: DailyMix) = perform(mix.id) { PlayerController.play(Recommendations.tracks(mix), source = mixName(mix)) }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top, bottom = LocalBottomPadding.current),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item { HomeTitle() }
            savedPlaylists(recentPlaylists, playingPlaylist, openPlaylist)
            // Two beside each other where there's room.
            val heroes = mixes.take(if (wide) 2 else 1)
            if (heroes.isNotEmpty()) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        heroes.forEach { mix -> MixHeroCard(mix, busy = busyItem == mix.id, Modifier.weight(1f)) { playMix(mix) } }
                    }
                }
            }
            item { MoodChips(wide, busyItem, ::perform) }
            val point = resume?.takeIf { it.track != null && state.current == null }
            if (point != null || shortcuts.isNotEmpty()) {
                item {
                    Section(tr(if (point != null) "Riprendi da dove eri" else "Accesso rapido")) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (point != null) item(key = "resume") { ResumeCoverCard(point) { PlayerController.resume(point) } }
                            items(shortcuts, key = { it.id }) { shortcut ->
                                CoverCard(shortcut.title, tr("%lld brani", shortcut.count), Modifier.pressable(onClick = shortcut.open)) {
                                    ShortcutCover(shortcut, it, 0.dp, large = true)
                                }
                            }
                        }
                    }
                }
            }
            val others = mixes.drop(heroes.size)
            if (others.isNotEmpty()) {
                item {
                    Section(tr("I tuoi mix del giorno")) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(others, key = { it.id }) { mix -> DailyMixCard(mix, busy = busyItem == mix.id) { playMix(mix) } }
                        }
                    }
                }
            }
            if (quickPicks.isNotEmpty()) {
                item { TrackGridShelf(tr("Scelti per te"), quickPicks) { PlayerController.play(quickPicks, it, source = tr("Scelti per te")) } }
            } else {
                item { Loading() }
            }
            if (history.isNotEmpty()) {
                item {
                    Section(tr("Ascoltati di recente")) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            itemsIndexed(history.take(20), key = { index, track -> "$index" + track.videoId }) { _, track ->
                                TrackCard(track) { PlayerController.playRadio(track) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What the player says a daily mix is, while it plays. */
private fun mixName(mix: DailyMix) = tr("Mix del giorno · %@", mix.artist)

/** The greeting as the page's large title, with the account's letter in a glass circle on the right. */
@Composable
private fun HomeTitle() {
    val app = LocalApp.current
    val description = tr("Profilo")
    ScreenTitle(greeting()) {
        RecognizeButton(Modifier.padding(end = 8.dp))
        Box(
            Modifier.padding(end = 8.dp).requiredSize(44.dp).pageGlass().clickable { app.open("account") }.semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) { Text(profileLetter(), fontSize = 17.sp, fontWeight = FontWeight.Bold) }
    }
}

/** The moods as capsules of glass: a row that scrolls on a phone, as many rows as they need on a tablet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodChips(wide: Boolean, busy: String?, perform: (String, suspend () -> Unit) -> Unit) {
    val moods = orderedMoods()
    val chip: @Composable (Mood) -> Unit = { mood ->
        val id = mood.queries.first()
        GlassChip(mood.title, busy = busy == id) { perform(id) { PlayerController.play(Recommendations.moodTracks(mood), source = mood.title) } }
    }
    if (wide) {
        FlowRow(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { moods.forEach { chip(it) } }
    } else {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(moods, key = { it.queries.first() }) { chip(it) }
        }
    }
}

/** What the flat styles' Home shows, worked out once by [HomeScreen]. */
private class FlatHomeData(
    val shortcuts: List<Shortcut>,
    val mixes: List<DailyMix>,
    val resume: PlayerController.ResumePoint?,
    val quickPicks: List<Track>,
    val history: List<Track>,
    val busy: String?,
    val savedMix: String?,
    val perform: (String, suspend () -> Unit) -> Unit,
    val openHistory: () -> Unit,
    /** Saves a mix as a playlist. */
    val save: (DailyMix) -> Unit,
) {
    fun play(mix: DailyMix) = perform(mix.id) { PlayerController.play(Recommendations.tracks(mix), source = mixName(mix)) }
}

/**
 * Classico's Home below the saved playlists: the quick access grid with no title, the day's mix on a card
 * of its cover's colour, then "Continua ad ascoltare" (where playback stopped and the other mixes), "Scelti
 * per te", "Recenti" and the moods.
 */
private fun LazyListScope.classicHome(home: FlatHomeData) {
    if (home.shortcuts.isNotEmpty()) {
        item { TileGrid(home.shortcuts, if (isRegularWidth()) 3 else 2, 8.dp) { ClassicShortcutTile(it, Modifier.weight(1f)) } }
    }
    home.mixes.firstOrNull()?.let { first ->
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr("Il tuo mix di oggi"))
                ClassicMixCard(
                    first, busy = home.busy == first.id, saved = home.savedMix == "${Recommendations.today}|${first.id}",
                    Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp), onSave = { home.save(first) }, onPlay = { home.play(first) },
                )
            }
        }
    }
    val resume = home.resume?.takeIf { it.track != null }
    val others = home.mixes.drop(1)
    if (resume != null || others.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr(if (resume != null) "Continua ad ascoltare" else "I tuoi mix del giorno"))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (resume != null) item(key = "resume") { ClassicResumeCard(resume) { PlayerController.resume(resume) } }
                    items(others, key = { it.id }) { mix ->
                        FlatMixCard(mix, busy = home.busy == mix.id) { home.play(mix) }
                    }
                }
            }
        }
    }
    if (home.quickPicks.isNotEmpty()) {
        item { TrackGridShelf(tr("Scelti per te"), home.quickPicks) { PlayerController.play(home.quickPicks, it, source = tr("Scelti per te")) } }
    }
    if (home.history.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr("Recenti"), showAll = home.openHistory)
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(home.history.take(20), key = { index, track -> "$index" + track.videoId }) { _, track ->
                        Artwork(track.largeArtwork, Modifier.size(112.dp).pressable { PlayerController.playRadio(track) }, RoundedCornerShape(8.dp))
                    }
                }
            }
        }
    }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ClassicSectionHeader(tr("Mood"))
            MoodGrid(home.busy, home.perform)
        }
    }
}

/**
 * Material You's Home below the greeting and saved playlists: daily mixes, quick access, moods,
 * suggestions and recent plays.
 */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.materialYouHome(home: FlatHomeData) {
    home.mixes.firstOrNull()?.let { first ->
        item { MaterialYouMixHero(first, busy = home.busy == first.id) { home.play(first) } }
    }
    home.resume?.takeIf { it.track != null }?.let { resume ->
        item { ResumeCard(resume) { PlayerController.resume(resume) } }
    }
    if (home.mixes.size > 1) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr("I tuoi mix del giorno"))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(home.mixes.drop(1), key = { it.id }) { mix ->
                        MaterialYouMixBubble(mix, busy = home.busy == mix.id) { home.play(mix) }
                    }
                }
            }
        }
    }
    if (home.shortcuts.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr("Accesso rapido"))
                TileGrid(home.shortcuts, if (isRegularWidth()) 3 else 2) { MaterialYouShortcutTile(it, Modifier.weight(1f)) }
            }
        }
    }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ClassicSectionHeader(tr("Mood"))
            FlowRow(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                orderedMoods().forEach { mood ->
                    val id = mood.queries.first()
                    MaterialYouMoodChip(mood, busy = home.busy == id) { home.perform(id) { PlayerController.play(Recommendations.moodTracks(mood), source = mood.title) } }
                }
            }
        }
    }
    if (home.quickPicks.isNotEmpty()) {
        item { TrackGridShelf(tr("Scelti per te"), home.quickPicks) { PlayerController.play(home.quickPicks, it, source = tr("Scelti per te")) } }
    }
    if (home.history.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr("Ascoltati di recente"), showAll = home.openHistory)
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(home.history.take(20), key = { index, track -> "$index" + track.videoId }) { _, track ->
                        Column(
                            Modifier.width(96.dp).pressable { PlayerController.playRadio(track) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Artwork(track.largeArtwork, Modifier.size(96.dp), CircleShape)
                            Text(track.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.savedPlaylists(
    playlists: List<Playlist>,
    playingPlaylist: String?,
    onOpen: (Playlist) -> Unit,
) {
    if (playlists.isEmpty()) return
    item(key = "saved-playlists") {
        val style = LocalStyle.current
        val title = tr("Le tue playlist")
        val inset = if (style == InterfaceStyle.ONDA) 20.dp else 16.dp
        val spacing = if (style == InterfaceStyle.CLASSIC) 8.dp else 10.dp
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (style.isFlat) ClassicSectionHeader(title) else BrowseHeading(title)
            Column(Modifier.fillMaxWidth().padding(horizontal = inset), verticalArrangement = Arrangement.spacedBy(spacing)) {
                playlists.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                        row.forEach { playlist ->
                            val tile = Shortcut(
                                playlist.id, playlist.name, playlist.tracks.size, null, Color.Unspecified,
                                playlist.id == playingPlaylist, artwork = playlist.tracks,
                            ) { onOpen(playlist) }
                            if (style == InterfaceStyle.ONDA) MaterialYouShortcutTile(tile, Modifier.weight(1f))
                            else ClassicShortcutTile(tile, Modifier.weight(1f))
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** A few tiles in rows of [columns]: the quick access. */
@Composable
private fun TileGrid(shortcuts: List<Shortcut>, columns: Int, spacing: Dp = 10.dp, tile: @Composable RowScope.(Shortcut) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(spacing)) {
        shortcuts.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                row.forEach { tile(it) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Classico's moods, three to a row (four on a tablet, as on the iPad), flat and coloured. */
@Composable
private fun MoodGrid(busy: String?, perform: (String, suspend () -> Unit) -> Unit) {
    val columns = if (isRegularWidth()) 4 else 3
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        orderedMoods().chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { mood ->
                    val id = mood.queries.first()
                    MoodTile(mood, busy = busy == id, Modifier.weight(1f)) {
                        perform(id) { PlayerController.play(Recommendations.moodTracks(mood), source = mood.title) }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BrowseHeading(title)
        content()
    }
}

private fun greeting() = when (LocalTime.now().hour) {
    in 5..11 -> tr("Buongiorno")
    in 12..17 -> tr("Buon pomeriggio")
    else -> tr("Buonasera")
}

/** The moods that suit the time of day come first: energy in the morning, calm in the evening. */
private fun orderedMoods(): List<Mood> {
    val first = when (LocalTime.now().hour) {
        in 5..11 -> listOf("upbeat energetic songs", "workout gym motivation songs", "lofi focus study")
        in 12..17 -> listOf("lofi focus study", "party dance hits")
        else -> listOf("chill relax songs", "sad songs")
    }
    val moods = Recommendations.moods
    return first.mapNotNull { query -> moods.firstOrNull { it.queries.first() == query } } + moods.filter { it.queries.first() !in first }
}

/** The iPhone's symbol for each mood, by its first search. */
private fun moodIcon(mood: Mood): ImageVector = when (mood.queries.first()) {
    "chill relax songs" -> Icons.Rounded.Spa
    "lofi focus study" -> Icons.Rounded.Psychology
    "workout gym motivation songs" -> Icons.AutoMirrored.Rounded.DirectionsRun
    "party dance hits" -> Icons.Rounded.Celebration
    "sad songs" -> Icons.Rounded.Umbrella
    "upbeat energetic songs" -> Icons.Rounded.Bolt
    "hit italiane" -> Icons.Rounded.Mic
    else -> Icons.Rounded.Radio
}

/** A mood in Classico: flat, in its colour a little darker. */
@Composable
private fun MoodTile(mood: Mood, busy: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).background(mixBlack(Color(mood.tint), 0.25f)).pressable(onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.height(22.dp), contentAlignment = Alignment.CenterStart) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                Icon(moodIcon(mood), null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
        Text(mood.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private data class Shortcut(
    val id: String,
    val title: String,
    val count: Int,
    val icon: ImageVector?,
    val tint: Color,
    /** Its songs are the ones playing. */
    val playing: Boolean,
    val artwork: List<Track> = emptyList(),
    val open: () -> Unit,
)

/** A daily mix: the mosaic of the artist's songs with a "Mix N" badge, and "<artist> e simili". */
@Composable
private fun DailyMixCard(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(148.dp).pressable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(148.dp)) {
            PlaylistArtwork(mix.covers, Modifier.fillMaxSize(), corner = 24.dp)
            Text(
                tr("Mix %lld", mix.number), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
            if (busy) BusyDisc(Modifier.align(Alignment.Center))
        }
        Text(tr("%@ e simili", mix.artist), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TrackCard(track: Track, onClick: () -> Unit) {
    Column(Modifier.width(124.dp).pressable(onClick = onClick)) {
        Artwork(track.largeArtwork, Modifier.size(124.dp), RoundedCornerShape(20.dp))
        Spacer(Modifier.height(8.dp))
        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Secondary)
    }
}

/** Onda's: the last song and where it stopped, with a button to carry on. */
@Composable
private fun ResumeCard(point: PlayerController.ResumePoint, onResume: () -> Unit) {
    val track = point.track ?: return
    val accent = LocalAccent.current
    GlassSurface(Modifier.padding(horizontal = 16.dp).fillMaxWidth().pressable(onClick = onResume), corner = 22.dp) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.mediumArtwork, Modifier.size(68.dp), RoundedCornerShape(12.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(track.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    tr("%@ · fermo a %@", track.artist, formatDuration(point.positionMs / 1000.0)),
                    color = Secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val length = track.duration ?: 0.0
                if (length > 0) {
                    LinearProgressIndicator(
                        progress = { (point.positionMs / 1000.0 / length).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(4.dp).clip(CircleShape),
                        color = accent, trackColor = Ink.copy(alpha = 0.15f), drawStopIndicator = {},
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(accent.gradient()),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, tr("Riprendi %@", track.title), tint = Color.White) }
        }
    }
}

// MARK: The flat styles' pieces

/**
 * Classico's shortcut: flat and see-through (the Home's green shows through it), the cover against the left
 * edge, the name in bold; a green mark while its songs play.
 */
@Composable
private fun ClassicShortcutTile(shortcut: Shortcut, modifier: Modifier = Modifier) {
    val seaglass = LocalStyle.current == InterfaceStyle.SEAGLASS
    val fill = if (seaglass) LocalPalette.current.surface else Ink.copy(alpha = 0.09f)
    Row(
        modifier.clip(RoundedCornerShape(if (seaglass) 14.dp else 8.dp)).background(fill).pressable(onClick = shortcut.open),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShortcutCover(shortcut, Modifier.size(56.dp), 0.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            shortcut.title, Modifier.weight(1f).padding(end = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp,
        )
        if (shortcut.playing) {
            Icon(
                Icons.Rounded.GraphicEq, tr("In riproduzione"), tint = LocalPalette.current.accent,
                modifier = Modifier.padding(end = 10.dp).size(18.dp),
            )
        }
    }
}

/** A tonal shortcut with rounded cover art. */
@Composable
private fun MaterialYouShortcutTile(shortcut: Shortcut, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(22.dp)).background(LocalPalette.current.surface).pressable(onClick = shortcut.open).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShortcutCover(shortcut, Modifier.size(50.dp), 15.dp)
        Spacer(Modifier.width(10.dp))
        Text(shortcut.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
    }
}

@Composable
private fun ShortcutCover(shortcut: Shortcut, modifier: Modifier, corner: Dp, large: Boolean = false) {
    val cover = modifier.clip(RoundedCornerShape(corner))
    if (shortcut.icon != null) {
        SymbolArtwork(shortcut.icon, shortcut.tint, cover, large)
    } else {
        val covers = remember(shortcut.artwork) {
            shortcut.artwork.asSequence().filter { !it.mediumArtwork.isNullOrBlank() }.take(4).toList()
        }
        PlaylistArtwork(covers, cover, corner = corner)
    }
}

/** A daily mix in Classico: a square cover, "Mix N" and who it starts from under it. */
@Composable
private fun FlatMixCard(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(152.dp).pressable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(152.dp)) {
            PlaylistArtwork(mix.covers, Modifier.fillMaxSize(), corner = 8.dp)
            if (busy) BusyDisc(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.height(4.dp))
        Text(tr("Mix %lld", mix.number), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, lineHeight = 18.sp)
        Text(tr("%@ e simili", mix.artist), color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Where playback stopped, in Classico: the square cover with a green play button, the song under it. */
@Composable
private fun ClassicResumeCard(point: PlayerController.ResumePoint, onResume: () -> Unit) {
    val track = point.track ?: return
    val palette = LocalPalette.current
    Column(Modifier.width(152.dp).pressable(onClick = onResume), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(152.dp)) {
            Artwork(track.largeArtwork, Modifier.fillMaxSize(), RoundedCornerShape(8.dp))
            Box(
                Modifier.align(Alignment.BottomEnd).padding(10.dp).size(40.dp).clip(CircleShape).background(palette.accent),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, tr("Riprendi %@", track.title), tint = Color.Black) }
        }
        Spacer(Modifier.height(4.dp))
        Text(track.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
        Text(track.artist, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The local date and greeting. */
@Composable
private fun MaterialYouWelcome() {
    val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", L10n.locale))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            date.uppercase(L10n.locale), color = LocalAccent.current, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.2.sp, maxLines = 1,
        )
        Text(greeting(), style = MaterialTheme.typography.displaySmall, maxLines = 2)
    }
}

/** A featured daily mix, with its covers and playback affordance. */
@Composable
private fun MaterialYouMixHero(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    val colors = MaterialTheme.colorScheme
    val foreground = colors.onPrimaryContainer
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(colors.primaryContainer)
                .pressable(onClick = onClick)
                .heightIn(min = 206.dp)
                .padding(20.dp)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("Il tuo mix di oggi"), color = foreground, fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(tr("Mix %lld", mix.number), color = foreground, style = MaterialTheme.typography.headlineLarge, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Text(tr("%@ e simili", mix.artist), color = foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(colors.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = colors.onPrimary, strokeWidth = 2.5.dp)
                    else Icon(Icons.Rounded.PlayArrow, null, tint = colors.onPrimary, modifier = Modifier.size(30.dp))
                }
            }
            MixFan(mix.covers.take(3))
        }
    }
}

/** Up to three of the artist's covers, fanned out, the middle one on top. */
@Composable
private fun MixFan(covers: List<Track>) {
    val middle = (covers.size - 1) / 2f
    Box(Modifier.size(146.dp, 150.dp), contentAlignment = Alignment.Center) {
        covers.forEachIndexed { index, track ->
            val place = index - middle
            val shape = RoundedCornerShape(18.dp)
            Artwork(
                track.mediumArtwork,
                Modifier
                    .zIndex(if (place == 0f) 1f else 0f)
                    .offset(x = (place * 28).dp, y = (abs(place) * 10).dp)
                    .rotate(place * 13f)
                    .shadow(8.dp, shape)
                    .size(88.dp),
                shape,
            )
        }
    }
}

/** A compact daily mix with circular covers. */
@Composable
private fun MaterialYouMixBubble(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.width(104.dp).pressable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(98.dp), contentAlignment = Alignment.Center) {
            PlaylistArtwork(mix.covers, Modifier.size(88.dp).clip(CircleShape), corner = 44.dp)
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 3.dp.toPx()
                drawCircle(outline, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            }
            if (busy) BusyDisc(size = 44.dp)
        }
        Spacer(Modifier.height(8.dp))
        Text(tr("Mix %lld", mix.number), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(mix.artist, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A tonal mood chip. */
@Composable
private fun MaterialYouMoodChip(mood: Mood, busy: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(CircleShape)
            .background(LocalPalette.current.surface)
            .pressable(onClick = onClick)
            .padding(start = 5.dp, end = 16.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(colors.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(14.dp), color = colors.onSecondaryContainer, strokeWidth = 2.dp)
            else Icon(moodIcon(mood), null, tint = colors.onSecondaryContainer, modifier = Modifier.size(16.dp))
        }
        Text(mood.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
