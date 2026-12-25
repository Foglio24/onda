package com.onda.seaglass.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.DailyMix
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.Mood
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.model.Track
import com.onda.seaglass.ui.ClassicMixCard
import com.onda.seaglass.ui.CoverCard
import com.onda.seaglass.ui.GlassChip
import com.onda.seaglass.ui.Hoverable
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.MixHeroCard
import com.onda.seaglass.ui.MixPickCard
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PlaylistArtwork
import com.onda.seaglass.ui.RemoteImage
import com.onda.seaglass.ui.Route
import com.onda.seaglass.ui.SectionHeader
import com.onda.seaglass.ui.Shelf
import com.onda.seaglass.ui.Style
import com.onda.seaglass.ui.SymbolArtwork
import com.onda.seaglass.ui.TrackCard
import com.onda.seaglass.ui.TrackRow
import com.onda.seaglass.ui.forWhiteText
import com.onda.seaglass.ui.styleShape
import com.onda.seaglass.ui.titleWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalTime

private fun greeting() = when (LocalTime.now().hour) {
    in 5..12 -> tr("Buongiorno")
    in 13..17 -> tr("Buon pomeriggio")
    else -> tr("Buonasera")
}

/** What the player says a daily mix is, while it plays. */
private fun mixName(mix: DailyMix) = tr("Mix del giorno · %@", mix.artist)

/** Something of the library one click away on the Home: Brani preferiti or a playlist. */
private class Shortcut(val id: String, val title: String, val count: Int, val route: Route, val artwork: @Composable (Modifier, Dp) -> Unit)

/** The songs picked, less those of the artists hidden since they were. */
internal fun withoutHidden(picks: Load<List<Track>>): Load<List<Track>> = if (picks is Load.Done) Load.Done(HiddenArtists.keep(picks.value)) else picks

/**
 * The Home, in each style's way, as on the iPhone and the Mac. Seaglass: the day's mixes large, the moods in a
 * row, then rows of covers. Classico: the library a click away on its green, the day's mix on its cover's
 * colour, rows of covers and the moods last. Onda: the songs left off, the mixes, the moods and the picks.
 */
@Composable
fun HomePage() {
    val palette = LocalPalette.current
    val history by Library.history.collectAsState()
    val liked by Library.liked.collectAsState()
    val playlists by Library.playlists.collectAsState()
    val events by ListeningLog.events.collectAsState()
    val hiddenArtists by HiddenArtists.names.collectAsState()
    val mixes = remember(Recommendations.today, liked, playlists, history.firstOrNull(), events.size, hiddenArtists) { Recommendations.dailyMixes() }
    var refresh by remember { mutableStateOf(0) }
    val loaded = load(refresh) { Recommendations.quickPicks(refresh > 0) }
    val picks = remember(loaded, hiddenArtists) { withoutHidden(loaded) }
    val scope = rememberCoroutineScope()
    /** What is starting (a mix, a mood): it shows a spinner, and another click waits for it. */
    var busy by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<String?>(null) }
    fun perform(id: String, work: suspend () -> Unit) {
        if (busy != null) return
        busy = id
        scope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Nav.toast(e.message ?: tr("Ricerca non riuscita"))
            } finally {
                busy = null
            }
        }
    }
    fun play(mix: DailyMix) = perform(mix.id) { Player.play(Recommendations.tracks(mix), 0, mixName(mix)) }
    fun play(mood: Mood) = perform(mood.queries.first()) { Player.play(Recommendations.moodTracks(mood), 0, mood.title) }
    val shortcuts = buildList {
        if (liked.isNotEmpty()) {
            add(Shortcut("liked", tr("Brani preferiti"), liked.size, Route.Liked) { modifier, symbol -> SymbolArtwork(Icons.Rounded.Favorite, Color(0xFFFF375F), modifier, symbol) })
        }
        playlists.filter { it.tracks.isNotEmpty() }.forEach { playlist ->
            add(Shortcut(playlist.id, playlist.name, playlist.tracks.size, Route.Playlist(playlist.id)) { modifier, _ -> PlaylistArtwork(playlist.tracks, modifier) })
        }
    }
    val openPicks: (List<Track>, Int) -> Unit = { songs, index -> Player.play(songs, index, tr("Scelti per te")) }

    @Composable
    fun Picks(spacing: Dp, columns: Boolean) {
        SectionHeader(tr("Scelti per te"), tr("Aggiorna")) { refresh++ }
        when (picks) {
            is Load.Done -> if (columns) {
                // Columns of four songs, a page at a time with the shelf's arrows.
                Shelf(spacing) {
                    picks.value.chunked(4).forEachIndexed { column, songs ->
                        Column(Modifier.width(440.dp)) {
                            songs.forEachIndexed { row, track -> TrackRow(track, column * 4 + row, picks.value, tr("Scelti per te")) }
                        }
                    }
                }
            } else {
                Shelf { picks.value.forEachIndexed { index, track -> TrackCard(track) { openPicks(picks.value, index) } } }
            }
            Load.Loading -> Box(Modifier.height(220.dp).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = palette.accent) }
            is Load.Failed -> Text(picks.message, color = palette.secondary)
        }
    }

    @Composable
    fun OtherMixes(others: List<DailyMix>) {
        if (others.isEmpty()) return
        SectionHeader(tr("I tuoi mix del giorno"))
        Shelf(18.dp) { others.forEach { mix -> MixPickCard(mix, busy == mix.id) { play(mix) } } }
    }

    Page(home = true) {
        val large = palette.style == Style.SEAGLASS
        Text(greeting(), fontSize = if (large) 38.sp else 34.sp, fontWeight = palette.titleWeight, color = palette.text, modifier = Modifier.padding(top = if (large) 8.dp else 0.dp, bottom = 6.dp))
        when (palette.style) {
            Style.SEAGLASS -> {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Two beside each other where there's room; the first alone otherwise, and the other with the rest.
                    val heroes = mixes.take(if (maxWidth >= 640.dp) 2 else 1)
                    Column {
                        if (heroes.isNotEmpty()) {
                            Row(Modifier.padding(top = 14.dp, bottom = 26.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                heroes.forEach { mix -> MixHeroCard(mix, busy == mix.id, Modifier.weight(1f)) { play(mix) } }
                            }
                        }
                        MoodChips(busy) { play(it) }
                        if (shortcuts.isNotEmpty()) {
                            SectionHeader(tr("Accesso rapido"))
                            Shelf(18.dp) {
                                shortcuts.forEach { shortcut ->
                                    CoverCard(shortcut.title, tr("%lld brani", shortcut.count), onClick = { Nav.open(shortcut.route) }) { shortcut.artwork(it, 72.dp) }
                                }
                            }
                        }
                        OtherMixes(mixes.drop(heroes.size))
                    }
                }
                Picks(24.dp, columns = true)
                if (history.isNotEmpty()) {
                    SectionHeader(tr("Ascoltati di recente"), tr("Mostra tutto")) { Nav.section(Route.History) }
                    Shelf(18.dp) {
                        history.take(20).forEachIndexed { index, track ->
                            CoverCard(track.title, track.artist, plays = true, onClick = { Player.play(history, index, tr("Cronologia")) }) { RemoteImage(track.resized(400), it) }
                        }
                    }
                }
            }
            Style.CLASSIC -> {
                if (shortcuts.isNotEmpty()) ShortcutGrid(shortcuts.take(8)) else HistoryTiles(history)
                mixes.firstOrNull()?.let { first ->
                    val key = "${Recommendations.today}|${first.id}"
                    SectionHeader(tr("Il tuo mix di oggi"))
                    ClassicMixCard(
                        first, busy == first.id, saved == key, Modifier.widthIn(max = 560.dp),
                        onSave = {
                            perform(first.id) {
                                Library.createPlaylist(tr("%@ e simili", first.artist), Recommendations.tracks(first))
                                saved = key
                                Nav.toast(tr("Playlist salvata"))
                            }
                        },
                        onPlay = { play(first) },
                    )
                }
                OtherMixes(mixes.drop(1))
                Picks(24.dp, columns = true)
                if (history.isNotEmpty()) {
                    SectionHeader(tr("Recenti"), tr("Mostra tutto")) { Nav.section(Route.History) }
                    Shelf(12.dp) {
                        history.take(20).forEachIndexed { index, track ->
                            CoverCard(track.title, track.artist, width = 150.dp, plays = true, onClick = { Player.play(history, index, tr("Cronologia")) }) { RemoteImage(track.resized(400), it) }
                        }
                    }
                }
                MoodTiles(busy) { play(it) }
            }
            Style.ONDA -> {
                HistoryTiles(history)
                OtherMixes(mixes)
                Picks(4.dp, columns = false)
                MoodTiles(busy) { play(it) }
                if (history.size > 6) {
                    SectionHeader(tr("Ascoltati di recente"), tr("Mostra tutto")) { Nav.section(Route.History) }
                    Shelf { history.take(20).forEachIndexed { index, track -> TrackCard(track) { Player.play(history, index, tr("Cronologia")) } } }
                }
            }
        }
    }
}

/** The moods as capsules of glass, on as many rows as they need. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodChips(busy: String?, onPlay: (Mood) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Recommendations.moods.forEach { mood -> GlassChip(mood.title, busy = busy == mood.queries.first()) { onPlay(mood) } }
    }
}

/** The moods as coloured tiles, in the flat styles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodTiles(busy: String?, onPlay: (Mood) -> Unit) {
    SectionHeader(tr("Mood"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Recommendations.moods.forEach { mood ->
            Box(
                Modifier.width(180.dp).height(84.dp).clip(styleShape(6.dp, 16.dp)).background(Color(mood.tint).forWhiteText()).clickable { onPlay(mood) }.padding(14.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                Text(mood.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (busy == mood.queries.first()) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).size(20.dp), color = Color.White, strokeWidth = 2.dp)
            }
        }
    }
}

/** Classico's quick access: the library's covers with their names, in two to four columns. */
@Composable
private fun ShortcutGrid(shortcuts: List<Shortcut>) {
    val palette = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        val columns = (maxWidth / 230.dp).toInt().coerceIn(1, 4)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shortcuts.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { shortcut ->
                        Hoverable(Modifier.weight(1f)) { hovered ->
                            Row(
                                // See-through, so the Home's green shows in them.
                                Modifier.fillMaxWidth().height(60.dp).clip(styleShape(6.dp, 6.dp))
                                    .background(if (palette.dark) Color.White.copy(alpha = if (hovered) 0.2f else 0.1f) else Color.White.copy(alpha = if (hovered) 0.95f else 0.65f))
                                    .clickable { Nav.open(shortcut.route) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                shortcut.artwork(Modifier.fillMaxHeight().aspectRatio(1f), 26.dp)
                                Text(shortcut.title, color = palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The songs played last, to carry on with. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryTiles(history: List<Track>) {
    val palette = LocalPalette.current
    if (history.isEmpty()) return
    SectionHeader(tr("Riprendi da dove eri"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        history.take(6).forEachIndexed { index, track ->
            Row(
                Modifier.width(300.dp).height(60.dp).clip(styleShape(8.dp, 16.dp)).background(palette.card)
                    .clickable { Player.play(history, index, tr("Cronologia")) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RemoteImage(track.resized(120), Modifier.size(60.dp))
                Text(track.title, color = palette.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
    }
}
