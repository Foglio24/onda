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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.account.Account
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.ui.CoverCard
import com.onda.seaglass.ui.EmptyState
import com.onda.seaglass.ui.GlassChip
import com.onda.seaglass.ui.Hoverable
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PlaylistArtwork
import com.onda.seaglass.ui.RoundButton
import com.onda.seaglass.ui.Route
import com.onda.seaglass.ui.Style
import com.onda.seaglass.ui.SymbolArtwork
import com.onda.seaglass.ui.coverShape
import com.onda.seaglass.ui.pageGlass
import com.onda.seaglass.ui.styleShape
import com.onda.seaglass.ui.titleWeight

/**
 * The library's "+": a new playlist, or one brought in from Spotify, Apple Music or YouTube, with the dialogs
 * they open. [size] is the button's.
 */
@Composable
fun LibraryAddButton(size: Dp, onCreated: (Playlist) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importingSpotify by remember { mutableStateOf(false) }
    var importingYouTube by remember { mutableStateOf(false) }
    val youtube by Account.youtubeEnabled.collectAsState()
    Box {
        RoundButton(Icons.Rounded.Add, tr("Nuova playlist"), size = size) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            @Composable
            fun item(label: String, icon: ImageVector, action: () -> Unit) = DropdownMenuItem(
                text = { Text(label) }, leadingIcon = { Icon(icon, null) },
                onClick = {
                    menu = false
                    action()
                },
            )
            item(tr("Nuova playlist"), Icons.Rounded.Add) { creating = true }
            item(tr("Importa da Spotify, Apple Music o YouTube"), Icons.AutoMirrored.Rounded.QueueMusic) {
                // A Premium feature, as on the iPhone.
                if (Account.unlocks()) importing = true else Nav.premium = tr("Importa playlist da link")
            }
            // On its own, as on the iPhone: inside the links' window it was hard to find.
            item(tr("Importa dal tuo account Spotify"), Icons.Rounded.LibraryMusic) {
                if (Account.unlocks()) importingSpotify = true else Nav.premium = tr("Importa playlist da link")
            }
            // Free, as YouTube links are; offered once the account service can link YouTube.
            if (youtube) item(tr("Importa dal tuo account YouTube"), Icons.Rounded.VideoLibrary) { importingYouTube = true }
            if (Library.playlists.value.isNotEmpty() || Library.liked.value.isNotEmpty()) {
                item(tr("Esporta la libreria in un file"), Icons.Rounded.SaveAlt) {
                    exportFile("Seaglass.json") { com.onda.seaglass.data.PlaylistExport.library(Library.liked.value, tr("Preferiti"), Library.playlists.value) }
                }
            }
        }
    }
    if (creating) NameDialog(tr("Nuova playlist"), "", tr("Crea"), onDismiss = { creating = false }) { name ->
        creating = false
        onCreated(Library.createPlaylist(name))
    }
    if (importing) ImportPlaylistDialog(onSpotifyAccount = { importing = false; importingSpotify = true }) { importing = false }
    if (importingSpotify) SpotifyImportDialog { importingSpotify = false }
    if (importingYouTube) YouTubeImportDialog { importingYouTube = false }
}

/** Something of the library as a cover: a playlist, a collection. */
private class Entry(val key: String, val title: String, val subtitle: String, val route: Route, val playlist: Playlist? = null, val artwork: @Composable (Modifier, Boolean) -> Unit)

/**
 * The whole library on a page, as the iPhone's: in Seaglass's style four tiles of glass for the songs of
 * one's own, then the playlists or the smart collections as covers; in the flat styles the playlists' covers.
 * In a grid or a list, remembered. A playlist's menu (right click) plays or deletes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaylistsPage() {
    val palette = LocalPalette.current
    val seaglass = palette.style == Style.SEAGLASS
    val playlists by Library.playlists.collectAsState()
    val liked by Library.liked.collectAsState()
    val history by Library.history.collectAsState()
    val events by ListeningLog.events.collectAsState()
    val grid by Prefs.libraryGrid.state.collectAsState()
    var smart by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }
    val entries = if (seaglass && smart) {
        SmartCollection.entries.map { kind ->
            Entry("smart:" + kind.key, kind.title, tr("%lld brani", kind.tracks(liked, history, events).size), Route.Smart(kind.key)) { modifier, large ->
                SymbolArtwork(kind.icon, kind.tint, modifier, if (large) 64.dp else 26.dp)
            }
        } + Entry("recap", tr("Riepilogo del mese"), tr("Scheda da salvare o condividere"), Route.Recap()) { modifier, large ->
            SymbolArtwork(Icons.Rounded.BarChart, Color(0xFFFF9500), modifier, if (large) 64.dp else 26.dp)
        } + Entry("year", tr("Il tuo anno"), tr("Scheda da salvare o condividere"), Route.Recap(year = true)) { modifier, large ->
            SymbolArtwork(Icons.Rounded.EmojiEvents, Color(0xFFFF375F), modifier, if (large) 64.dp else 26.dp)
        }
    } else {
        playlists.map { playlist ->
            Entry(playlist.id, playlist.name, tr("%lld brani", playlist.tracks.size), Route.Playlist(playlist.id), playlist) { modifier, large -> PlaylistArtwork(playlist.tracks, modifier, large) }
        }
    }
    Page {
        Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr(if (seaglass) "Libreria" else "La tua libreria"), Modifier.weight(1f), color = palette.text, fontSize = if (seaglass) 38.sp else 34.sp, fontWeight = palette.titleWeight)
            RoundButton(if (grid) Icons.AutoMirrored.Rounded.List else Icons.Rounded.GridView, tr(if (grid) "Elenco" else "Griglia")) { Prefs.libraryGrid.value = !grid }
            LibraryAddButton(40.dp) { Nav.open(Route.Playlist(it.id)) }
        }
        if (seaglass) {
            Tiles(liked.size, history.size)
            Row(Modifier.padding(top = 26.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(tr("Playlist"), chosen = !smart) { smart = false }
                GlassChip(tr("Raccolte intelligenti"), chosen = smart) { smart = true }
            }
        }
        if (entries.isEmpty()) {
            EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, tr("Nessuna playlist"))
        } else if (grid) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = if (seaglass) 20.dp else 16.dp
                val columns = ((maxWidth + gap) / ((if (seaglass) 170.dp else 150.dp) + gap)).toInt().coerceAtLeast(2)
                // A hair less than the exact share, so rounding never pushes the last one to the next row.
                val width = (maxWidth - gap * (columns - 1)) / columns - 0.5.dp
                FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(22.dp), maxItemsInEachRow = columns) {
                    entries.forEach { entry ->
                        WithMenu(entry, { deleting = it }) {
                            CoverCard(entry.title, entry.subtitle, width = width, onClick = { Nav.open(entry.route) }) { entry.artwork(it, true) }
                        }
                    }
                }
            }
        } else {
            entries.forEach { entry ->
                WithMenu(entry, { deleting = it }) {
                    Hoverable { hovered ->
                        Row(
                            Modifier.fillMaxWidth().clip(styleShape(8.dp, 16.dp)).background(if (hovered) palette.cardHover else Color.Transparent)
                                .clickable { Nav.open(entry.route) }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            entry.artwork(Modifier.size(56.dp).clip(coverShape(14.dp)), false)
                            Column(Modifier.weight(1f)) {
                                Text(entry.title, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(entry.subtitle, color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { playlist -> DeletePlaylistDialog(playlist, onDismiss = { deleting = null }) }
}

/** A playlist's menu on right click: play it, or delete it (after asking). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WithMenu(entry: Entry, onDelete: (Playlist) -> Unit, content: @Composable () -> Unit) {
    val playlist = entry.playlist
    if (playlist == null) {
        content()
        return
    }
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) menu = true }) {
        content()
        DropdownMenu(menu, { menu = false }) {
            if (playlist.tracks.isNotEmpty()) {
                DropdownMenuItem(text = { Text(tr("Riproduci")) }, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) }, onClick = {
                    menu = false
                    Player.play(playlist.tracks, 0, playlist.name, playlistId = playlist.id)
                })
            }
            DropdownMenuItem(text = { Text(tr("Elimina")) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = {
                menu = false
                onDelete(playlist)
            })
        }
    }
}

/** The tiles at the top of Seaglass's library, one's own songs and podcasts; two on a row in a narrow page, the last one alone. */
@Composable
private fun Tiles(liked: Int, history: Int) {
    val downloads by Downloads.items.collectAsState()
    val local by LocalMusic.songs.collectAsState()
    val podcasts by com.onda.seaglass.data.PodcastLibrary.state.collectAsState()
    val active = downloads.values.filter { it.isActive }
    fun count(songs: Int) = tr("%lld brani", songs)
    val tiles = listOf<@Composable (Modifier) -> Unit>(
        { Tile(tr("Preferiti"), count(liked), Icons.Rounded.Favorite, Color(0xFFFF375F), it) { Nav.open(Route.Liked) } },
        {
            Tile(
                tr("Scaricati"), if (active.isEmpty()) count(downloads.values.count { item -> item.isComplete }) else tr("%lld in corso", active.size),
                Icons.Rounded.ArrowDownward, Color(0xFF0A84FF), it, progress = if (active.isEmpty()) null else active.sumOf { item -> item.progress.toDouble() }.toFloat() / active.size,
            ) { Nav.open(Route.Downloads) }
        },
        { Tile(tr("Cronologia"), count(history), Icons.Rounded.Schedule, Color(0xFFFF9F0A), it) { Nav.open(Route.History) } },
        { Tile(tr("I tuoi brani"), count(local.size), Icons.Rounded.Folder, Color(0xFF40C8E0), it) { Nav.open(Route.LocalSongs) } },
        { Tile(tr("Podcast"), tr("%lld seguiti", podcasts.followed.size), Icons.Rounded.Mic, Color(0xFFBF5AF2), it) { Nav.open(Route.Podcasts) } },
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val across = if (maxWidth >= 760.dp) tiles.size else 2
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            tiles.chunked(across).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { it(Modifier.weight(1f)) } }
            }
        }
    }
}

@Composable
private fun Tile(title: String, detail: String, icon: ImageVector, tint: Color, modifier: Modifier, progress: Float? = null, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Hoverable(modifier) { hovered ->
        Column(
            Modifier.fillMaxWidth().pageGlass(RoundedCornerShape(26.dp)).background(palette.text.copy(alpha = if (hovered) 0.08f else 0f))
                .clickable(onClick = onClick).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.height(24.dp), contentAlignment = Alignment.CenterStart) {
                if (progress != null) CircularProgressIndicator({ progress }, Modifier.size(20.dp), color = tint, trackColor = tint.copy(alpha = 0.25f), strokeWidth = 3.dp)
                else Icon(icon, null, Modifier.size(24.dp), tint = tint)
            }
            Column {
                Text(title, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
