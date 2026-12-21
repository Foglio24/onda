package com.onda.seaglass.ui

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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.DailyMix
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.Mood
import com.onda.seaglass.data.Recommendations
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
 * The Home, laid out as the iPhone's: the day and the greeting on a card, where playback stopped,
 * quick access, the day's mixes, the moods, "Scelti per te" and what was played lately.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen() {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val liked by Library.liked.collectAsStateWithLifecycle()
    val playlists by Library.playlists.collectAsStateWithLifecycle()
    val history by Library.history.collectAsStateWithLifecycle()
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    // The day's mixes follow the taste profile, which the log changes.
    val events by ListeningLog.events.collectAsStateWithLifecycle()
    val quickPicks by HomeModel.quickPicks.collectAsStateWithLifecycle()
    var refreshing by remember { mutableStateOf(false) }
    var busyItem by remember { mutableStateOf<String?>(null) }
    val resume = remember(state.current == null) { if (state.current == null) PlayerController.resumePoint() else null }
    val mixes = remember(Recommendations.today, liked, playlists, history.firstOrNull(), events.size, downloads.size) { Recommendations.dailyMixes() }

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
    val refresh: () -> Unit = {
        scope.launch {
            refreshing = true
            // New "Scelti per te"; the daily mixes stay the day's.
            HomeModel.quickPicks.value = Recommendations.quickPicks(refresh = true)
            refreshing = false
        }
    }
    // Favourites and the playlists, then the downloads if there is room: eight in Classico, six otherwise.
    val shortcuts = buildList {
        if (liked.isNotEmpty()) add(Shortcut("liked", tr("Preferiti"), null, Icons.Rounded.Favorite, if (style == InterfaceStyle.ONDA) OndaColors.violet else SystemColors.pink) { app.open("liked") })
        playlists.forEach { playlist -> add(Shortcut(playlist.id, playlist.name, playlist.tracks, null, Color.Unspecified) { app.open("local/${playlist.id}") }) }
        if (downloads.values.any { it.isComplete }) {
            add(Shortcut("downloads", tr("Download"), null, Icons.Rounded.DownloadForOffline, SystemColors.blue) { app.open("downloads") })
        }
    }.take(if (style == InterfaceStyle.CLASSIC) 8 else 6)

    if (style.isFlat) {
        val home = FlatHomeData(shortcuts, mixes, resume, quickPicks, history, busyItem, ::perform) { app.open("history") }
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
            )
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = refresh, modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = LocalBottomPadding.current),
                    verticalArrangement = Arrangement.spacedBy(if (style == InterfaceStyle.ONDA) 28.dp else 22.dp),
                ) {
                    if (style == InterfaceStyle.ONDA) ondaHome(home) else classicHome(home)
                }
            }
        }
        return
    }

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top, bottom = LocalBottomPadding.current),
            verticalArrangement = Arrangement.spacedBy(30.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // The navigation bar's title, small and centred, as on the iPhone.
                    Text(
                        tr("Home"), Modifier.fillMaxWidth().padding(top = 12.dp), textAlign = TextAlign.Center,
                        fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Welcome()
                }
            }
            if (resume?.track != null) {
                item {
                    Section(tr("Riprendi da dove eri")) {
                        ResumeCard(resume) { PlayerController.resume(resume) }
                    }
                }
            }
            if (shortcuts.isNotEmpty()) {
                item {
                    Section(tr("Accesso rapido")) {
                        TileGrid(shortcuts, if (isRegularWidth()) 3 else 2) { ShortcutTile(it, Modifier.weight(1f)) }
                    }
                }
            }
            if (mixes.isNotEmpty()) {
                item {
                    Section(tr("I tuoi mix del giorno")) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(mixes, key = { it.id }) { mix ->
                                DailyMixCard(mix, busy = busyItem == mix.id) { perform(mix.id) { PlayerController.play(Recommendations.tracks(mix)) } }
                            }
                        }
                    }
                }
            }
            item {
                Section(tr("Mood")) { MoodGrid(busyItem, ::perform) }
            }
            if (quickPicks.isNotEmpty()) {
                item { TrackGridShelf(tr("Scelti per te"), quickPicks) { PlayerController.play(quickPicks, it) } }
            } else {
                item { Loading() }
            }
            if (history.isNotEmpty()) {
                item {
                    Section(tr("Ascoltati di recente")) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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

/** What the flat styles' Home shows, worked out once by [HomeScreen]. */
private class FlatHomeData(
    val shortcuts: List<Shortcut>,
    val mixes: List<DailyMix>,
    val resume: PlayerController.ResumePoint?,
    val quickPicks: List<Track>,
    val history: List<Track>,
    val busy: String?,
    val perform: (String, suspend () -> Unit) -> Unit,
    val openHistory: () -> Unit,
) {
    fun play(mix: DailyMix) = perform(mix.id) { PlayerController.play(Recommendations.tracks(mix)) }
}

/**
 * Classico's Home, as the common streaming apps: the quick access grid with no title, then "Continua ad
 * ascoltare" (where playback stopped and the day's mixes), "Scelti per te", "Recenti" and the moods.
 */
private fun LazyListScope.classicHome(home: FlatHomeData) {
    if (home.shortcuts.isNotEmpty()) {
        item { TileGrid(home.shortcuts, if (isRegularWidth()) 3 else 2) { ClassicShortcutTile(it, Modifier.weight(1f)) } }
    }
    val resume = home.resume?.takeIf { it.track != null }
    if (resume != null || home.mixes.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr("Continua ad ascoltare"))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (resume != null) item(key = "resume") { ClassicResumeCard(resume) { PlayerController.resume(resume) } }
                    items(if (resume != null) home.mixes.take(6) else home.mixes, key = { it.id }) { mix ->
                        FlatMixCard(mix, busy = home.busy == mix.id) { home.play(mix) }
                    }
                }
            }
        }
    }
    if (home.quickPicks.isNotEmpty()) {
        item { TrackGridShelf(tr("Scelti per te"), home.quickPicks) { PlayerController.play(home.quickPicks, it) } }
    }
    if (home.history.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr("Recenti"), showAll = home.openHistory)
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(home.history.take(20), key = { index, track -> "$index" + track.videoId }) { _, track ->
                        Artwork(track.largeArtwork, Modifier.size(112.dp).pressable { PlayerController.playRadio(track) }, RoundedCornerShape(4.dp))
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
 * Onda's Home: the day and the greeting, the day's first mix as a big card on the wave's colours, the
 * other mixes as round bubbles, the shortcuts as pebbles, the moods as capsules, the songs played last
 * in circles.
 */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.ondaHome(home: FlatHomeData) {
    item { OndaWelcome() }
    home.mixes.firstOrNull()?.let { first ->
        item { OndaMixHero(first, busy = home.busy == first.id) { home.play(first) } }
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
                        OndaMixBubble(mix, busy = home.busy == mix.id) { home.play(mix) }
                    }
                }
            }
        }
    }
    if (home.shortcuts.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ClassicSectionHeader(tr("Accesso rapido"))
                TileGrid(home.shortcuts, if (isRegularWidth()) 3 else 2) { OndaShortcutTile(it, Modifier.weight(1f)) }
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
                    OndaMoodChip(mood, busy = home.busy == id) { home.perform(id) { PlayerController.play(Recommendations.moodTracks(mood)) } }
                }
            }
        }
    }
    if (home.quickPicks.isNotEmpty()) {
        item { TrackGridShelf(tr("Scelti per te"), home.quickPicks) { PlayerController.play(home.quickPicks, it) } }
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

/** A few tiles in rows of [columns]: the quick access. */
@Composable
private fun TileGrid(shortcuts: List<Shortcut>, columns: Int, tile: @Composable RowScope.(Shortcut) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        shortcuts.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { tile(it) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * The moods, three to a row (four on a tablet, as on the iPad): glass tiles of their colour in Seaglass's
 * style, flat and coloured in Classico.
 */
@Composable
private fun MoodGrid(busy: String?, perform: (String, suspend () -> Unit) -> Unit) {
    val columns = if (isRegularWidth()) 4 else 3
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        orderedMoods().chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { mood ->
                    val id = mood.queries.first()
                    MoodTile(mood, busy = busy == id, Modifier.weight(1f)) {
                        perform(id) { PlayerController.play(Recommendations.moodTracks(mood)) }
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

/** The day and the greeting on the Home's card. */
@Composable
private fun Welcome() {
    val greeting = greeting()
    // The date as the system writes it in the app's language (no text of ours to translate).
    val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", L10n.locale))
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().browsePanel(featured = true),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(date.uppercase(L10n.locale), color = LocalAccent.current, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(greeting, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, maxLines = 2)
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

@Composable
private fun MoodTile(mood: Mood, busy: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tint = Color(mood.tint)
    val flat = LocalStyle.current.isFlat
    val ink = if (flat) Color.White else Ink
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.height(22.dp), contentAlignment = Alignment.CenterStart) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = ink, strokeWidth = 2.dp)
                } else {
                    Icon(moodIcon(mood), null, tint = ink, modifier = Modifier.size(22.dp))
                }
            }
            Text(mood.title, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (flat) {
        // Classico: flat, in the mood's colour a little darker.
        Box(modifier.clip(RoundedCornerShape(6.dp)).background(mixBlack(tint, 0.25f)).pressable(onClick)) { body() }
    } else {
        GlassSurface(modifier.pressable(onClick), corner = 18.dp, tint = tint.copy(alpha = 0.3f)) { body() }
    }
}

private data class Shortcut(
    val id: String,
    val title: String,
    val tracks: List<Track>?,
    val icon: ImageVector?,
    val tint: Color,
    val open: () -> Unit,
)

/** A quick access tile: glass, with the cover (or a coloured symbol) and the name. */
@Composable
private fun ShortcutTile(shortcut: Shortcut, modifier: Modifier = Modifier) {
    GlassSurface(modifier.pressable(shortcut.open), corner = 16.dp) {
        Row(Modifier.fillMaxWidth().padding(6.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val cover = Modifier.size(50.dp).clip(RoundedCornerShape(10.dp))
            if (shortcut.icon != null) {
                SymbolArtwork(shortcut.icon, shortcut.tint, cover)
            } else {
                PlaylistArtwork(shortcut.tracks.orEmpty(), cover, corner = 10.dp)
            }
            Spacer(Modifier.width(10.dp))
            Text(shortcut.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A daily mix: the mosaic of the artist's songs with a "Mix N" badge, and "<artist> e simili". */
@Composable
private fun DailyMixCard(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(150.dp).pressable(onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(150.dp)) {
            PlaylistArtwork(mix.covers, Modifier.fillMaxSize(), corner = 18.dp)
            Text(
                tr("Mix %lld", mix.number), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
            if (busy) {
                Box(
                    Modifier.align(Alignment.Center).size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(Modifier.size(30.dp), color = Color.White, strokeWidth = 3.dp) }
            }
        }
        Text(tr("%@ e simili", mix.artist), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TrackCard(track: Track, onClick: () -> Unit) {
    Column(Modifier.width(112.dp).pressable(onClick)) {
        Artwork(track.largeArtwork, Modifier.size(112.dp), RoundedCornerShape(12.dp))
        Spacer(Modifier.height(8.dp))
        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Secondary)
    }
}

/** The last song and where it stopped, with a button to carry on. */
@Composable
private fun ResumeCard(point: PlayerController.ResumePoint, onResume: () -> Unit) {
    val track = point.track ?: return
    val accent = LocalAccent.current
    GlassSurface(Modifier.padding(horizontal = 16.dp).fillMaxWidth().pressable(onResume), corner = 22.dp) {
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

/** Classico's shortcut: flat and grey, the cover against the left edge, the name in bold. */
@Composable
private fun ClassicShortcutTile(shortcut: Shortcut, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(4.dp)).background(LocalPalette.current.elevated).pressable(shortcut.open),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShortcutCover(shortcut, Modifier.size(56.dp), 0.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            shortcut.title, Modifier.padding(end = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp,
        )
    }
}

/** Onda's shortcut: a pebble of the card colour, the cover rounded inside it. */
@Composable
private fun OndaShortcutTile(shortcut: Shortcut, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(22.dp)).background(LocalPalette.current.surface).pressable(shortcut.open).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShortcutCover(shortcut, Modifier.size(50.dp), 15.dp)
        Spacer(Modifier.width(10.dp))
        Text(shortcut.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
    }
}

@Composable
private fun ShortcutCover(shortcut: Shortcut, modifier: Modifier, corner: androidx.compose.ui.unit.Dp) {
    val cover = modifier.clip(RoundedCornerShape(corner))
    if (shortcut.icon != null) SymbolArtwork(shortcut.icon, shortcut.tint, cover)
    else PlaylistArtwork(shortcut.tracks.orEmpty(), cover, corner = corner)
}

/** A daily mix in Classico: a square cover, "Mix N · <artist>" and "Playlist" under it. */
@Composable
private fun FlatMixCard(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(152.dp).pressable(onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(152.dp)) {
            PlaylistArtwork(mix.covers, Modifier.fillMaxSize(), corner = 4.dp)
            if (busy) BusyDisc(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.height(4.dp))
        Text(tr("Mix %lld · %@", mix.number, mix.artist), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
        Text(tr("Playlist"), color = Secondary, fontSize = 12.sp, maxLines = 1)
    }
}

/** Where playback stopped, in Classico: the square cover with a green play button, the song under it. */
@Composable
private fun ClassicResumeCard(point: PlayerController.ResumePoint, onResume: () -> Unit) {
    val track = point.track ?: return
    val palette = LocalPalette.current
    Column(Modifier.width(152.dp).pressable(onResume), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(152.dp)) {
            Artwork(track.largeArtwork, Modifier.fillMaxSize(), RoundedCornerShape(4.dp))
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

@Composable
private fun BusyDisc(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 56.dp) {
    Box(modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(size * 0.5f), color = Color.White, strokeWidth = 3.dp)
    }
}

/** Onda's greeting: the day in aqua, small and spaced, over the greeting in big rounded type. */
@Composable
private fun OndaWelcome() {
    val date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", L10n.locale))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            date.uppercase(L10n.locale), color = LocalAccent.current, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.2.sp, maxLines = 1,
        )
        Text(greeting(), fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2)
    }
}

/**
 * The day's first mix, big: its name and artist on the aqua-blue-violet gradient, a wave of light
 * across it, its covers fanned out on the right and a round play button.
 */
@Composable
private fun OndaMixHero(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    val glow = OndaColors.blue.copy(alpha = 0.35f)
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .shadow(18.dp, shape, ambientColor = glow, spotColor = glow)
                .clip(shape)
                .background(Brush.linearGradient(OndaColors.wave))
                .drawBehind {
                    // A wave of light rising from the bottom.
                    rotate(180f) { drawPath(ondaWave(size, depth = 0.6f, swell = 0.12f, phase = 0.2f), Color.White.copy(alpha = 0.13f)) }
                }
                .pressable(onClick)
                .heightIn(min = 206.dp)
                .padding(20.dp)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("Il tuo mix di oggi").uppercase(L10n.locale), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(tr("Mix %lld", mix.number), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Text(tr("%@ e simili", mix.artist), color = Color.White.copy(alpha = 0.92f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.shadow(8.dp, CircleShape).size(54.dp).clip(CircleShape).background(OndaColors.ink),
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
                    else Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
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

/** One of the other daily mixes: its covers in a circle inside a ring of the wave's colours, its number and artist under it. */
@Composable
private fun OndaMixBubble(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(104.dp).pressable(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(98.dp), contentAlignment = Alignment.Center) {
            PlaylistArtwork(mix.covers, Modifier.size(88.dp).clip(CircleShape), corner = 44.dp)
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 3.dp.toPx()
                drawCircle(Brush.sweepGradient(OndaColors.wave + OndaColors.aqua), radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
            }
            if (busy) BusyDisc(size = 44.dp)
        }
        Spacer(Modifier.height(8.dp))
        Text(tr("Mix %lld", mix.number), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(mix.artist, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A mood in Onda: a capsule of the card colour with the mood's symbol in a little circle of its colour. */
@Composable
private fun OndaMoodChip(mood: Mood, busy: Boolean, onClick: () -> Unit) {
    val tint = Color(mood.tint)
    Row(
        Modifier
            .clip(CircleShape)
            .background(LocalPalette.current.surface)
            .pressable(onClick)
            .padding(start = 5.dp, end = 16.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(Brush.linearGradient(listOf(tint, mix(tint, OndaColors.violet, 0.4f)))),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
            else Icon(moodIcon(mood), null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
        Text(mood.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
