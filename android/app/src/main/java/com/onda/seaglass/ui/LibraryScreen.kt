package com.onda.seaglass.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.ArrowDownward
import com.onda.seaglass.data.InterfaceStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import com.onda.seaglass.data.SmartCollections
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.onda.seaglass.account.Account
import com.onda.seaglass.account.PremiumFeature
import com.onda.seaglass.core.Sharing
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.PlaylistUsage
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.KeptPlaylists
import com.onda.seaglass.data.NewSongDownloads
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.onda.seaglass.data.PlaylistExport
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController

private fun count(n: Int) = if (n == 1) tr("1 brano") else tr("%lld brani", n)

/**
 * The library, as the iPhone's. In Seaglass's style: the user's own songs on four tiles of glass, then the
 * playlists or the smart collections as covers, in a grid or a list. Classico and Material You: see [FlatLibrary].
 */
@Composable
fun LibraryScreen() {
    val app = LocalApp.current
    val liked by Library.liked.collectAsStateWithLifecycle()
    val history by Library.history.collectAsStateWithLifecycle()
    val playlists by Library.playlists.collectAsStateWithLifecycle()
    val downloads by com.onda.seaglass.data.Downloads.items.collectAsStateWithLifecycle()
    val events by com.onda.seaglass.data.ListeningLog.events.collectAsStateWithLifecycle()
    val localTracks by com.onda.seaglass.data.LocalMusic.tracks.collectAsStateWithLifecycle()
    val localState by com.onda.seaglass.data.LocalMusic.state.collectAsStateWithLifecycle()
    val localAllowed = localState != com.onda.seaglass.data.LocalMusic.State.NEEDS_PERMISSION
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importingYouTube by remember { mutableStateOf(false) }
    // Offered once the account service can link a YouTube account.
    val youtube by com.onda.seaglass.account.Account.youtubeEnabled.collectAsStateWithLifecycle()
    val onImportYouTube = if (youtube) ({ importingYouTube = true }) else null

    if (LocalStyle.current.isFlat) {
        FlatLibrary(
            liked, history, playlists, downloads, events, onCreate = { creating = true }, onImport = { importing = true },
            onImportYouTube = onImportYouTube,
        )
    } else {
        SeaglassLibrary(
            liked, history, playlists, downloads, events, if (localAllowed) localTracks.size else null,
            onCreate = { creating = true }, onImport = { importing = true }, onImportYouTube = onImportYouTube,
        )
    }

    if (creating) {
        NameDialog(tr("Nuova playlist"), "", tr("Crea"), onDismiss = { creating = false }) { name ->
            val playlist = Library.createPlaylist(name)
            creating = false
            app.open("local/${playlist.id}")
        }
    }
    if (importing) {
        ImportPlaylistDialog(onDismiss = { importing = false })
    }
    if (importingYouTube) {
        YouTubeImportDialog(onDismiss = { importingYouTube = false })
    }
}

/** The "+" of the library: a new playlist, or one from elsewhere. */
@Composable
private fun AddMenu(onCreate: () -> Unit, onImport: () -> Unit, onImportYouTube: (() -> Unit)?) {
    val app = LocalApp.current
    val export = rememberFileExport("application/json")
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.Add, tr("Nuova playlist")) }
        DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = DialogColor) {
            DropdownMenuItem(
                text = { Text(tr("Nuova playlist")) }, leadingIcon = { Icon(Icons.Rounded.Add, null) },
                onClick = { menu = false; onCreate() },
            )
            DropdownMenuItem(
                text = { Text(tr("Importa playlist")) }, leadingIcon = { Icon(Icons.Rounded.Link, null) },
                onClick = { menu = false; onImport() },
            )
            DropdownMenuItem(
                text = { Text(tr("Importa dal tuo account Spotify")) }, leadingIcon = { Icon(Icons.Rounded.LibraryMusic, null) },
                onClick = {
                    menu = false
                    // Premium, as Spotify links are and as on the iPhone.
                    if (Account.unlocks()) app.importFromSpotify() else Account.premiumPrompt.value = PremiumFeature.PLAYLIST_LINKS
                },
            )
            onImportYouTube?.let { open ->
                DropdownMenuItem(
                    text = { Text(tr("Importa dal tuo account YouTube")) }, leadingIcon = { Icon(Icons.Rounded.VideoLibrary, null) },
                    onClick = { menu = false; open() },
                )
            }
            if (Library.playlists.value.isNotEmpty() || Library.liked.value.isNotEmpty()) {
                DropdownMenuItem(
                    text = { Text(tr("Esporta la libreria in un file")) }, leadingIcon = { Icon(Icons.Rounded.FileDownload, null) },
                    onClick = {
                        menu = false
                        export("Seaglass.json") { PlaylistExport.library(Library.liked.value, tr("Preferiti"), Library.playlists.value) }
                    },
                )
            }
        }
    }
}

/** Between covers in a grid and a list. */
@Composable
private fun ViewSwitch(grid: Boolean, onSwitch: () -> Unit) {
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        val colors = MaterialTheme.colorScheme
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(false, true).forEach { asGrid ->
                val chosen = grid == asGrid
                val shape = if (asGrid) RoundedCornerShape(8.dp, 24.dp, 24.dp, 8.dp)
                    else RoundedCornerShape(24.dp, 8.dp, 8.dp, 24.dp)
                Box(
                    Modifier.size(44.dp).clip(shape)
                        .background(if (chosen) colors.primary else colors.surfaceContainerHigh)
                        .clickable { if (!chosen) onSwitch() }.semantics { selected = chosen },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (asGrid) Icons.Rounded.GridView else Icons.AutoMirrored.Rounded.List,
                        tr(if (asGrid) "Griglia" else "Elenco"),
                        tint = if (chosen) colors.onPrimary else colors.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }
    IconButton(onClick = onSwitch) {
        Icon(if (grid) Icons.AutoMirrored.Rounded.List else Icons.Rounded.GridView, tr(if (grid) "Elenco" else "Griglia"))
    }
}

/** Something of the library as a cover: a playlist, a collection. */
private class LibraryEntry(
    val key: String,
    val title: String,
    val subtitle: String?,
    val open: () -> Unit,
    val hold: (() -> Unit)? = null,
    val pinned: Boolean = false,
    val artwork: @Composable (Modifier) -> Unit,
)

/** Seaglass's library (see [LibraryScreen]). [local] is how many songs are on the phone, null when it can't look. */
@Composable
private fun SeaglassLibrary(
    liked: List<Track>,
    history: List<Track>,
    playlists: List<com.onda.seaglass.model.Playlist>,
    downloads: Map<String, com.onda.seaglass.data.Downloads.Item>,
    events: List<com.onda.seaglass.data.ListenEvent>,
    local: Int?,
    onCreate: () -> Unit,
    onImport: () -> Unit,
    onImportYouTube: (() -> Unit)?,
) {
    val app = LocalApp.current
    val grid by com.onda.seaglass.data.Prefs.libraryGrid.flow.collectAsStateWithLifecycle()
    var smart by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<com.onda.seaglass.model.Playlist?>(null) }
    val wide = isRegularWidth()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val active = downloads.values.filter { it.isActive }
    val podcasts by com.onda.seaglass.data.PodcastLibrary.state.collectAsStateWithLifecycle()
    val entries = if (smart) {
        SmartCollection.entries.map { kind ->
            LibraryEntry("smart" + kind.key, kind.title, count(kind.tracks(liked, history, downloads, events).size), { app.open("smart/${kind.key}") }) {
                SymbolArtwork(kind.icon, kind.tint, it, large = grid)
            }
        } + LibraryEntry("recap", tr("Riepilogo del mese"), tr("Scheda da salvare o condividere"), { app.open("recap") }) {
            SymbolArtwork(Icons.Rounded.BarChart, SystemColors.orange, it, large = grid)
        } + LibraryEntry("recap-year", tr("Il tuo anno"), tr("Scheda da salvare o condividere"), { app.open("recap-year") }) {
            SymbolArtwork(Icons.Rounded.EmojiEvents, SystemColors.purple, it, large = grid)
        }
    } else {
        playlists.map { playlist ->
            LibraryEntry(playlist.id, playlist.name, count(playlist.tracks.size), { app.open("local/${playlist.id}") }, hold = { deleting = playlist }) {
                PlaylistArtwork(playlist.tracks, it, corner = 0.dp)
            }
        }
    }
    LazyVerticalGrid(
        when {
            !grid -> GridCells.Fixed(1)
            wide -> GridCells.Adaptive(170.dp)
            else -> GridCells.Fixed(2)
        },
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top, bottom = LocalBottomPadding.current),
        horizontalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (grid) 22.dp else 14.dp),
    ) {
        val whole: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        item("title", whole) {
            // The title has its own margins, which the grid's already give.
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Libreria"), Modifier.weight(1f), style = androidx.compose.material3.MaterialTheme.typography.displaySmall)
                ViewSwitch(grid) { com.onda.seaglass.data.Prefs.libraryGrid.set(!grid) }
                AddMenu(onCreate, onImport, onImportYouTube)
            }
        }
        item("tiles", whole) {
            val tiles = listOf<@Composable (Modifier) -> Unit>(
                { LibraryTile(tr("Preferiti"), count(liked.size), Icons.Rounded.Favorite, SystemColors.pink, it) { app.open("liked") } },
                {
                    if (active.isNotEmpty()) {
                        LibraryTile(
                            tr("Download"), tr("%lld in corso", active.size), Icons.Rounded.ArrowDownward, SystemColors.blue, it,
                            progress = active.sumOf { item -> item.percent / 100.0 }.toFloat() / active.size,
                        ) { app.open("downloads") }
                    } else {
                        LibraryTile(tr("Download"), count(downloads.values.count { item -> item.isComplete }), Icons.Rounded.ArrowDownward, SystemColors.blue, it) { app.open("downloads") }
                    }
                },
                { LibraryTile(tr("Cronologia"), count(history.size), Icons.Rounded.Schedule, SystemColors.orange, it) { app.open("history") } },
                { LibraryTile(tr("File locali"), local?.let(::count).orEmpty(), Icons.Rounded.PhoneAndroid, SystemColors.teal, it) { app.open("device-music") } },
                { LibraryTile(tr("Podcast"), tr("%lld seguiti", podcasts.followed.size), Icons.Rounded.Mic, SystemColors.purple, it) { app.open("podcasts") } },
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                tiles.chunked(if (wide) 5 else 2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { it(Modifier.weight(1f)) } }
                }
            }
        }
        item("chips", whole) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip(tr("Playlist"), chosen = !smart) { smart = false }
                GlassChip(tr("Raccolte intelligenti"), chosen = smart) { smart = true }
            }
        }
        if (entries.isEmpty()) {
            item("empty", whole) {
                Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        tr("Crea una playlist qui, oppure dal tasto ··· accanto a qualsiasi brano."), color = Secondary, fontSize = 15.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    GlassChip(tr("Nuova playlist"), onClick = onCreate)
                }
            }
        }
        items(entries, key = { it.key }) { entry ->
            if (grid) CoverCard(entry.title, entry.subtitle, Modifier.pressable(entry.hold, entry.open), width = null, artwork = entry.artwork)
            else CoverRow(entry)
        }
    }
    deleting?.let { playlist -> DeletePlaylistDialog(playlist, onDismiss = { deleting = null }) { Library.deletePlaylist(playlist.id) } }
}

/** One of the tiles of glass at the top of Seaglass's library; a ring in the symbol's place while it works. */
@Composable
private fun LibraryTile(title: String, detail: String, icon: ImageVector, tint: Color, modifier: Modifier, progress: Float? = null, onClick: () -> Unit) {
    GlassSurface(modifier.pressable(onClick = onClick), corner = 26.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.height(24.dp), contentAlignment = Alignment.CenterStart) {
                if (progress != null) {
                    androidx.compose.material3.CircularProgressIndicator(
                        progress = { progress }, color = tint, trackColor = tint.copy(alpha = 0.25f), strokeWidth = 3.dp, modifier = Modifier.size(20.dp),
                    )
                } else {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A cover of Seaglass's library in the list. */
@Composable
private fun CoverRow(entry: LibraryEntry) {
    Row(
        Modifier.fillMaxWidth().pressable(entry.hold, entry.open),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        entry.artwork(Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.title, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            entry.subtitle?.let { Text(it, color = Secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun DeletePlaylistDialog(playlist: com.onda.seaglass.model.Playlist, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogColor,
        title = { Text(tr("Eliminare questa playlist?")) },
        text = { Text(playlist.name) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onDelete()
            }) { Text(tr("Elimina"), color = Destructive) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annulla")) } },
    )
}

/**
 * The flat styles' library, as the common streaming apps': the filter pills, "Recenti" with the switch
 * between grid and list, then everything as covers three to a row on a phone,
 * or in one dense list.
 */
@Composable
private fun FlatLibrary(
    liked: List<Track>,
    history: List<Track>,
    playlists: List<com.onda.seaglass.model.Playlist>,
    downloads: Map<String, com.onda.seaglass.data.Downloads.Item>,
    events: List<com.onda.seaglass.data.ListenEvent>,
    onCreate: () -> Unit,
    onImport: () -> Unit,
    onImportYouTube: (() -> Unit)?,
) {
    val app = LocalApp.current
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    var playlistsOnly by rememberSaveable { mutableStateOf(false) }
    // Classico shares Seaglass's choice. Material You keeps its current view until the app closes.
    val covers by com.onda.seaglass.data.Prefs.libraryGrid.flow.collectAsStateWithLifecycle()
    var ondaList by rememberSaveable { mutableStateOf(false) }
    val grid = if (onda) !ondaList else covers
    // Favourites use a distinct theme accent in Material You.
    val likedTint = if (onda) SystemColors.pink else Color(0.45f, 0.20f, 0.85f)
    val corner = RoundedCornerShape(if (onda) 12.dp else 8.dp)
    val local by com.onda.seaglass.data.LocalMusic.tracks.collectAsStateWithLifecycle()
    val podcasts by com.onda.seaglass.data.PodcastLibrary.state.collectAsStateWithLifecycle()
    val everything = !playlistsOnly
    val entries = buildList {
        add(
            LibraryEntry("liked", tr("Brani che ti piacciono"), tr("Playlist · %lld brani", liked.size), { app.open("liked") }, pinned = true) {
                SymbolArtwork(Icons.Rounded.Favorite, likedTint, it, large = grid)
            },
        )
        fun collection(key: String, title: String, subtitle: String, route: String, icon: ImageVector, tint: Color) = add(
            LibraryEntry(key, title, subtitle, { app.open(route) }) { SymbolArtwork(icon, tint, it, large = grid) },
        )
        fun savedPlaylists() {
            playlists.forEach { playlist ->
                add(
                    LibraryEntry(playlist.id, playlist.name, tr("Playlist · %lld brani", playlist.tracks.size), { app.open("local/${playlist.id}") }) {
                        PlaylistArtwork(playlist.tracks, it, corner = 0.dp)
                    },
                )
            }
        }
        if (everything) {
            collection("downloads", tr("Download"), count(downloads.values.count { it.isComplete }), "downloads", Icons.Rounded.DownloadForOffline, SystemColors.blue)
        }
        if (onda) savedPlaylists()
        if (everything) {
            collection("history", tr("Cronologia"), count(history.size), "history", Icons.Rounded.Schedule, SystemColors.orange)
            collection("local", tr("File locali"), count(local.size), "device-music", Icons.Rounded.PhoneAndroid, SystemColors.green)
            collection("podcasts", tr("Podcast"), tr("%lld seguiti", podcasts.followed.size), "podcasts", Icons.Rounded.Mic, SystemColors.purple)
            SmartCollection.entries.forEach { kind ->
                val songs = kind.tracks(liked, history, downloads, events).size
                collection(
                    "smart" + kind.key, kind.title, if (grid) count(songs) else tr("Raccolta intelligente · %lld brani", songs), "smart/${kind.key}", kind.icon, kind.tint,
                )
            }
            collection("recap", tr("Riepilogo del mese"), tr("Scheda da salvare o condividere"), "recap", Icons.Rounded.BarChart, SystemColors.orange)
            collection("recap-year", tr("Il tuo anno"), tr("Scheda da salvare o condividere"), "recap-year", Icons.Rounded.EmojiEvents, SystemColors.purple)
        }
        if (!onda) savedPlaylists()
    }

    Column(Modifier.fillMaxSize()) {
        ClassicHeader(
            tr(if (onda) "Libreria" else "La tua libreria"),
            trailing = {
                IconButton(onClick = { app.selectTab("search") }) { Icon(Icons.Rounded.Search, tr("Cerca")) }
                AddMenu(onCreate, onImport, onImportYouTube)
            },
        )
        // The grid has its own margins: there the filters and the sort row start at its edge.
        val filters: @Composable (Dp) -> Unit = { inset ->
            Row(Modifier.padding(horizontal = inset).padding(top = 8.dp, bottom = 4.dp)) {
                ClassicPill(tr("Playlist"), playlistsOnly) { playlistsOnly = !playlistsOnly }
            }
        }
        val sortRow: @Composable (Dp) -> Unit = { inset ->
            Row(Modifier.fillMaxWidth().padding(start = inset, end = (inset - 12.dp).coerceAtLeast(0.dp)), verticalAlignment = Alignment.CenterVertically) {
                if (onda) {
                    val colors = MaterialTheme.colorScheme
                    Row(
                        Modifier.clip(CircleShape).background(colors.secondaryContainer).padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.SwapVert, null, Modifier.size(18.dp), tint = colors.onSecondaryContainer)
                        Text(tr("Recenti"), color = colors.onSecondaryContainer, style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.weight(1f))
                } else {
                    Icon(Icons.Rounded.SwapVert, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Recenti"), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                ViewSwitch(grid) { if (onda) ondaList = !ondaList else com.onda.seaglass.data.Prefs.libraryGrid.set(!covers) }
            }
        }
        if (grid) {
            LazyVerticalGrid(
                when {
                    onda && isRegularWidth() -> GridCells.Adaptive(140.dp)
                    onda -> GridCells.Fixed(3)
                    isRegularWidth() -> GridCells.Adaptive(150.dp)
                    else -> GridCells.Fixed(3)
                },
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPadding.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        filters(0.dp)
                        sortRow(0.dp)
                    }
                }
                items(entries, key = { it.key }) { entry -> FlatGridCell(entry.title, entry.subtitle, entry.open, entry.artwork) }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = LocalBottomPadding.current),
            ) {
                item { filters(16.dp) }
                item { sortRow(16.dp) }
                items(entries, key = { it.key }) { entry ->
                    FlatLibraryRow(entry.title, entry.subtitle.orEmpty(), corner, entry.pinned, entry.open, entry.artwork)
                }
            }
        }
    }
}

/** A row of the flat library: the cover, the name in bold, what it is under it (a pin on the favourites). */
@Composable
private fun FlatLibraryRow(
    title: String,
    subtitle: String,
    corner: androidx.compose.ui.graphics.Shape,
    pinned: Boolean = false,
    onClick: () -> Unit,
    artwork: @Composable (Modifier) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        artwork(Modifier.size(64.dp).clip(corner))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (pinned) Icon(Icons.Rounded.PushPin, null, tint = LocalAccent.current, modifier = Modifier.size(12.dp))
                Text(subtitle, color = Secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A cover followed by the title and details in either flat style. */
@Composable
private fun FlatGridCell(title: String, subtitle: String?, onClick: () -> Unit, artwork: @Composable (Modifier) -> Unit) {
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    Column(
        Modifier
            .fillMaxWidth()
            .pressable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        artwork(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(if (onda) 12.dp else 8.dp)))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title, fontSize = if (onda) 15.sp else 13.sp, lineHeight = if (onda) 20.sp else 17.sp,
                fontWeight = if (onda) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) Text(subtitle, color = Secondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The library's smart collections (see SmartCollections): lists that update by themselves from
 * what the phone keeps, never stored or synced.
 */
enum class SmartCollection(val key: String, val icon: ImageVector, val tint: Color) {
    RECENT("recent", Icons.Rounded.History, SystemColors.indigo),
    DOWNLOADED("downloaded", Icons.Rounded.DownloadDone, SystemColors.green),
    FORGOTTEN("forgotten", Icons.Rounded.HeartBroken, SystemColors.red);

    val title: String
        get() = when (this) {
            RECENT -> tr("Ascoltati di recente")
            DOWNLOADED -> tr("Scaricati")
            FORGOTTEN -> tr("Preferiti che ascolti poco")
        }

    fun tracks(
        liked: List<Track>, history: List<Track>, downloads: Map<String, com.onda.seaglass.data.Downloads.Item>,
        events: List<com.onda.seaglass.data.ListenEvent>,
    ): List<Track> = when (this) {
        RECENT -> SmartCollections.recent(history)
        DOWNLOADED -> downloads.values.filter { it.isComplete }.sortedByDescending { it.started }.map { it.track }
        FORGOTTEN -> SmartCollections.forgottenFavourites(liked, events, history).tracks
    }
}

/** One smart collection: its rule in words, then its songs. */
@Composable
fun SmartCollectionScreen(key: String) {
    val kind = SmartCollection.entries.firstOrNull { it.key == key } ?: SmartCollection.RECENT
    val liked by Library.liked.collectAsStateWithLifecycle()
    val history by Library.history.collectAsStateWithLifecycle()
    val downloads by com.onda.seaglass.data.Downloads.items.collectAsStateWithLifecycle()
    val events by com.onda.seaglass.data.ListeningLog.events.collectAsStateWithLifecycle()
    val tracks = kind.tracks(liked, history, downloads, events)
    val rule = when (kind) {
        SmartCollection.RECENT -> tr("Gli ultimi %lld brani che hai avviato, dal più recente, presi dalla cronologia.", SmartCollections.RECENT_LIMIT)
        SmartCollection.DOWNLOADED -> tr("I brani scaricati il cui file è su questo dispositivo, dal più recente.")
        SmartCollection.FORGOTTEN -> SmartCollections.forgottenFavourites(liked, events, history).since?.let { since ->
            val date = java.time.Instant.ofEpochMilli(since).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(com.onda.seaglass.core.L10n.locale))
            tr("Preferiti con al massimo un ascolto di almeno 30 secondi dal %@: da quel giorno Seaglass registra gli ascolti su questo dispositivo.", date)
        } ?: tr("Su questo dispositivo non ci sono ancora ascolti registrati: compaiono i preferiti che non sono nella cronologia.")
    }
    val (emptyTitle, emptyDetail) = when (kind) {
        SmartCollection.RECENT -> tr("Ancora nessun ascolto") to tr("Qui compaiono gli ultimi %lld brani che avvii, dal più recente.", SmartCollections.RECENT_LIMIT)
        SmartCollection.DOWNLOADED -> tr("Nessun brano scaricato") to tr("Scarica brani, album o playlist: compaiono qui e si ascoltano anche offline.")
        SmartCollection.FORGOTTEN -> if (liked.isEmpty()) {
            tr("Nessun preferito") to tr("Metti il cuore ai brani: quelli che ascolti poco compariranno qui.")
        } else {
            tr("Ascolti spesso tutti i tuoi preferiti") to tr("Nessun preferito rientra nella regola qui sopra.")
        }
    }
    TrackListPage(kind.title, tracks, emptyTitle, emptyDetail, downloadable = kind != SmartCollection.DOWNLOADED, detail = rule)
}

/**
 * A list of songs with a title, "Riproduci", "Casuale" and the download of them all: favourites,
 * history, downloads and the user's playlists.
 */
@Composable
fun TrackListPage(
    title: String,
    tracks: List<Track>,
    emptyTitle: String,
    emptyDetail: String,
    playlistId: String? = null,
    downloadable: Boolean = true,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** A line under the title (a smart collection's rule). */
    detail: String? = null,
    /** Under the empty page's message: what to do about it (allowing the phone's music). */
    emptyAction: (@Composable () -> Unit)? = null,
    /** Over the songs, whether there are any or not (what keeps the playlist in step with Spotify). */
    banner: (@Composable () -> Unit)? = null,
    headerArtwork: (@Composable (Modifier) -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val style = LocalStyle.current
    val download = downloadable && tracks.isNotEmpty()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top + 52.dp, bottom = LocalBottomPadding.current),
        ) {
            if (headerArtwork != null) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
                        headerArtwork(Modifier.size(196.dp).clip(RoundedCornerShape(16.dp)))
                    }
                }
            }
            item {
                ScreenTitle(title) {
                    actions()
                    // Onda's download is a button of its own under the others, Classico's is in their row.
                    if (download && style == InterfaceStyle.SEAGLASS) Box(Modifier.padding(end = 8.dp)) { CollectionDownloadIcon(tracks) }
                }
            }
            if (detail != null) {
                item { Text(detail, color = Secondary, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) }
            }
            if (banner != null) item { banner() }
            if (tracks.isEmpty()) {
                item { Message(emptyTitle, emptyDetail) }
                if (emptyAction != null) item { emptyAction() }
            } else {
                item {
                    Text(count(tracks.size), color = Secondary, modifier = Modifier.padding(horizontal = 16.dp))
                }
                item {
                    PlayShuffleButtons(
                        // On a tablet Seaglass's button doesn't stretch across the page.
                        tracks, title, playlistId, Modifier.padding(16.dp).widthIn(max = if (style == InterfaceStyle.SEAGLASS) 420.dp else Dp.Infinity),
                        leading = { if (download) CollectionDownloadIcon(tracks) },
                    )
                }
                if (download && style == InterfaceStyle.ONDA) item { DownloadAllButton(tracks) }
                itemsIndexed(tracks, key = { index, track -> "$index" + track.videoId }) { index, track ->
                    TrackRow(
                        track, onClick = { PlayerController.play(tracks, index, source = title, playlistId = playlistId) },
                        playlistId = playlistId, playlistIndex = if (playlistId != null) index else null,
                    )
                }
            }
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

@Composable
fun LikedScreen() {
    val liked by Library.liked.collectAsStateWithLifecycle()
    val keeps = NewSongDownloads.kept.collectAsStateWithLifecycle().value.keeps(KeptPlaylists.LIKED)
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    TrackListPage(tr("Preferiti"), liked, tr("Nessun preferito"), tr("Aggiungi brani dal menu ··· di ogni canzone.")) {
        if (keeps || liked.any { downloads[it.videoId]?.isComplete == true }) Box {
            OptionsButton { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = DialogColor) {
                NewSongsItem(KeptPlaylists.LIKED, keeps) { menu = false }
            }
        }
    }
}

/** What opens a playlist's menu, each style its own. */
@Composable
private fun OptionsButton(onClick: () -> Unit) = when (LocalStyle.current) {
    InterfaceStyle.SEAGLASS -> BarButton(Icons.Rounded.MoreHoriz, tr("Opzioni"), onClick = onClick)
    InterfaceStyle.CLASSIC -> ClassicRowIcon(Icons.Rounded.MoreHoriz, tr("Opzioni"), onClick = onClick)
    InterfaceStyle.ONDA -> IconButton(onClick = onClick) { Icon(Icons.Rounded.MoreVert, tr("Opzioni")) }
}

/** "Scarica i nuovi brani", in the menu of [playlist]. */
@Composable
private fun NewSongsItem(playlist: String, keeps: Boolean, onDone: () -> Unit) = DropdownMenuItem(
    text = { Text(tr("Scarica i nuovi brani")) },
    leadingIcon = { Icon(if (keeps) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, null) },
    modifier = Modifier.semantics { toggleableState = ToggleableState(keeps) },
    onClick = { onDone(); NewSongDownloads.setKept(playlist, !keeps) },
)

@Composable
fun HistoryScreen() {
    val history by Library.history.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    TrackListPage(tr("Cronologia"), history, tr("Cronologia vuota"), tr("I brani che ascolti appariranno qui."), downloadable = false) {
        if (history.isNotEmpty()) TextButton(onClick = { confirm = true }) { Text(tr("Svuota"), color = LocalAccent.current) }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = DialogColor,
            title = { Text(tr("Cancella cronologia ascolti")) },
            confirmButton = {
                TextButton(onClick = { Library.clearHistory(); confirm = false }) { Text(tr("Svuota"), color = Destructive) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Annulla")) } },
        )
    }
}

@Composable
fun LocalPlaylistScreen(id: String) {
    val app = LocalApp.current
    val playlists by Library.playlists.collectAsStateWithLifecycle()
    val playlist = playlists.firstOrNull { it.id == id }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val export = rememberFileExport("text/csv")
    val link = com.onda.seaglass.spotify.SpotifySync.links.collectAsStateWithLifecycle().value[id]
    val keeps = NewSongDownloads.kept.collectAsStateWithLifecycle().value.keeps(id)
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    if (playlist == null) {
        Message(tr("Playlist eliminata"))
        return
    }
    LaunchedEffect(id) { PlaylistUsage.noteOpened(id) }
    val style = LocalStyle.current
    val options: @Composable () -> Unit = {
        Box {
            OptionsButton { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = DialogColor) {
                DropdownMenuItem(
                    text = { Text(tr("Rinomina")) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                    onClick = { menu = false; renaming = true },
                )
                if (playlist.tracks.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text(tr("Condividi")) }, leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = { menu = false; shareText(context, Sharing.playlist(playlist.name, playlist.tracks)) },
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Esporta in un file")) }, leadingIcon = { Icon(Icons.Rounded.FileDownload, null) },
                        onClick = {
                            menu = false
                            export(PlaylistExport.fileName(playlist.name) + ".csv") { PlaylistExport.csv(playlist.tracks) }
                        },
                    )
                }
                if (playlist.tracks.size > 2) {
                    DropdownMenuItem(
                        text = { Text(tr("Ordina per il mix")) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, null) },
                        onClick = { menu = false; app.open("mix-order/$id") },
                    )
                }
                if (keeps || playlist.tracks.any { downloads[it.videoId]?.isComplete == true }) {
                    NewSongsItem(id, keeps) { menu = false }
                }
                if (link != null) {
                    DropdownMenuItem(
                        text = { Text(tr("Scollega da Spotify")) }, leadingIcon = { Icon(Icons.Rounded.LinkOff, null) },
                        onClick = { menu = false; com.onda.seaglass.spotify.SpotifySync.unlink(id) },
                    )
                }
                DropdownMenuItem(
                    text = { Text(tr("Elimina playlist"), color = Destructive) },
                    leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = Destructive) },
                    onClick = { menu = false; deleting = true },
                )
            }
        }
    }
    val (emptyTitle, emptyDetail) = tr("La playlist è vuota.") to tr("Aggiungi brani dal menu ··· di ogni canzone.")
    if (style == InterfaceStyle.ONDA) {
        TrackListPage(
            playlist.name, playlist.tracks, emptyTitle, emptyDetail,
            playlistId = playlist.id, banner = link?.let { { SpotifyLinkRow(id, it) } },
            headerArtwork = if (playlist.tracks.isNotEmpty()) ({ PlaylistArtwork(playlist.tracks, it, corner = 0.dp) }) else null,
            actions = options,
        )
    } else {
        val cover = playlist.tracks.firstNotNullOfOrNull { it.largeArtwork }
        val flat = style.isFlat
        CoverPage(
            playlist.name, cover,
            bar = {
                if (!flat) {
                    if (playlist.tracks.isNotEmpty()) CollectionDownloadIcon(playlist.tracks)
                    options()
                }
            },
            head = {
                CoverPageHead(
                    playlist.name, summary(playlist.tracks), hasCover = cover != null,
                    cover = { PlaylistArtwork(playlist.tracks, Modifier.headCover(it), corner = headCoverCorner()) },
                    subtitle = { if (flat) OwnerRow() else HeadLink(tr("La tua playlist")) },
                ) {
                    if (playlist.tracks.isNotEmpty()) {
                        PlayShuffleButtons(
                            playlist.tracks, playlist.name, playlist.id,
                            leading = {
                                CollectionDownloadIcon(playlist.tracks)
                                options()
                            },
                        )
                    } else if (flat) {
                        options()
                    }
                }
            },
        ) {
            if (link != null) item { SpotifyLinkRow(id, link) }
            if (playlist.tracks.isEmpty()) item { Message(emptyTitle, emptyDetail) }
            itemsIndexed(playlist.tracks, key = { index, track -> "$index" + track.videoId }) { index, track ->
                TrackRow(
                    track, onClick = { PlayerController.play(playlist.tracks, index, source = playlist.name, playlistId = playlist.id) },
                    playlistId = playlist.id, playlistIndex = index,
                )
            }
        }
    }
    if (renaming) {
        NameDialog(tr("Rinomina playlist"), playlist.name, tr("Salva"), onDismiss = { renaming = false }) {
            Library.renamePlaylist(playlist.id, it)
            renaming = false
        }
    }
    if (deleting) {
        DeletePlaylistDialog(playlist, onDismiss = { deleting = false }) {
            app.back()
            Library.deletePlaylist(playlist.id)
        }
    }
}

/** "12 brani · 48 min": how many songs a playlist has and how long they last, when known. */
private fun summary(tracks: List<Track>): String {
    val minutes = (tracks.sumOf { it.duration ?: 0.0 } / 60).toInt()
    if (minutes == 0) return count(tracks.size)
    return count(tracks.size) + " · " + if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
}
