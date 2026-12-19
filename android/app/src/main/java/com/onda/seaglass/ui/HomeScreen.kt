package com.onda.seaglass.ui

import androidx.compose.foundation.background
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
@OptIn(ExperimentalMaterial3Api::class)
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

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                // New "Scelti per te"; the daily mixes stay the day's.
                HomeModel.quickPicks.value = Recommendations.quickPicks(refresh = true)
                refreshing = false
            }
        },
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
            val shortcuts = buildList {
                if (liked.isNotEmpty()) add(Shortcut("liked", tr("Preferiti"), null, Icons.Rounded.Favorite, SystemColors.pink) { app.open("liked") })
                playlists.forEach { playlist -> add(Shortcut(playlist.id, playlist.name, playlist.tracks, null, Color.Unspecified) { app.open("local/${playlist.id}") }) }
                if (downloads.values.any { it.isComplete }) {
                    add(Shortcut("downloads", tr("Download"), null, Icons.Rounded.DownloadForOffline, SystemColors.blue) { app.open("downloads") })
                }
            }.take(6)
            if (shortcuts.isNotEmpty()) {
                item {
                    Section(tr("Accesso rapido")) {
                        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            shortcuts.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { ShortcutTile(it, Modifier.weight(1f)) }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            if (mixes.isNotEmpty()) {
                item {
                    Section(tr("I tuoi mix del giorno")) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(mixes, key = { it.id }) { mix ->
                                DailyMixCard(mix, busy = busyItem == mix.id) {
                                    perform(mix.id) {
                                        val tracks = Recommendations.tracks(mix)
                                        PlayerController.play(tracks)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Section(tr("Mood")) {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        orderedMoods().chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { mood ->
                                    val id = mood.queries.first()
                                    MoodTile(mood, busy = busyItem == id, Modifier.weight(1f)) {
                                        perform(id) { PlayerController.play(Recommendations.moodTracks(mood)) }
                                    }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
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
    val greeting = when (LocalTime.now().hour) {
        in 5..11 -> tr("Buongiorno")
        in 12..17 -> tr("Buon pomeriggio")
        else -> tr("Buonasera")
    }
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
    GlassSurface(modifier.pressable(onClick), corner = 18.dp, tint = tint.copy(alpha = 0.3f)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.height(22.dp), contentAlignment = Alignment.CenterStart) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(moodIcon(mood), null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
            Text(mood.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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
                        color = accent, trackColor = Color.White.copy(alpha = 0.15f), drawStopIndicator = {},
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
