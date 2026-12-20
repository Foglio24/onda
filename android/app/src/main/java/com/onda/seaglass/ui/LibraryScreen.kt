package com.onda.seaglass.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.automirrored.rounded.List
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
import androidx.compose.material.icons.Icons
import com.onda.seaglass.data.SmartCollections
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Library
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController

private fun count(n: Int) = if (n == 1) tr("1 brano") else tr("%lld brani", n)

/** The library, as the iPhone's: coloured rows for its parts, the smart collections, the playlists. */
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
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val downloaded = downloads.values.count { it.isComplete }
    val active = downloads.values.count { it.isActive }

    if (LocalStyle.current.isFlat) {
        FlatLibrary(
            liked, history, playlists, downloads, events, onCreate = { creating = true }, onImport = { importing = true },
            onImportYouTube = if (youtube) ({ importingYouTube = true }) else null,
        )
    } else LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = top, bottom = LocalBottomPadding.current),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(18.dp),
    ) {
        item { ScreenTitle(tr("Libreria")) }
        item {
            ListSection {
                ShortcutRow(tr("Preferiti"), Icons.Rounded.Favorite, SystemColors.pink, "${liked.size}") { app.open("liked") }
                ListDivider()
                ShortcutRow(
                    tr("Download"), Icons.Rounded.DownloadForOffline, SystemColors.blue,
                    if (active > 0) tr("%lld in corso", active) else "$downloaded",
                ) { app.open("downloads") }
                ListDivider()
                ShortcutRow(tr("Cronologia"), Icons.Rounded.Schedule, SystemColors.orange, "${history.size}") { app.open("history") }
                ListDivider()
                ShortcutRow(tr("File locali"), Icons.Rounded.PhoneAndroid, SystemColors.green, if (localAllowed) "${localTracks.size}" else "") {
                    app.open("device-music")
                }
            }
        }
        item {
            ListSection(tr("Raccolte intelligenti"), tr("Si aggiornano da sole sul dispositivo: aprile per vedere la regola di ciascuna.")) {
                SmartCollection.entries.forEachIndexed { index, kind ->
                    if (index > 0) ListDivider()
                    ShortcutRow(kind.title, kind.icon, kind.tint, "${kind.tracks(liked, history, downloads, events).size}") {
                        app.open("smart/${kind.key}")
                    }
                }
            }
        }
        item {
            ListSection(null, tr("I tuoi ascolti del mese in una scheda in formato storia, da salvare o condividere.")) {
                ShortcutRow(tr("Riepilogo del mese"), Icons.Rounded.BarChart, SystemColors.orange) { app.open("recap") }
            }
        }
        item {
            ListSection(
                tr("Playlist"),
                if (playlists.isEmpty()) tr("Crea una playlist qui, oppure dal tasto ··· accanto a qualsiasi brano.") else null,
            ) {
                ActionRow(tr("Nuova playlist"), Icons.Rounded.AddCircle) { creating = true }
                ListDivider(16.dp)
                ActionRow(tr("Importa playlist"), Icons.Rounded.Link) { importing = true }
                if (youtube) {
                    ListDivider(16.dp)
                    ActionRow(tr("Importa dal tuo account YouTube"), Icons.Rounded.VideoLibrary) { importingYouTube = true }
                }
                playlists.forEach { playlist ->
                    ListDivider(16.dp)
                    Row(
                        Modifier.fillMaxWidth().clickable { app.open("local/${playlist.id}") }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlaylistArtwork(playlist.tracks, Modifier.size(56.dp), corner = 10.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(playlist.name, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(count(playlist.tracks.size), color = Secondary, fontSize = 14.sp)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Secondary.copy(alpha = 0.6f))
                    }
                }
            }
        }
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

/**
 * The flat styles' library, as the common streaming apps': the filter pills, "Recenti" with the switch
 * between list and grid, then everything in one dense list (Classico) or in cards two to a row (Onda).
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
    val onda = LocalStyle.current == com.onda.seaglass.data.InterfaceStyle.ONDA
    var playlistsOnly by rememberSaveable { mutableStateOf(false) }
    // The other way of showing the library than the style's own (Classico: the list; Onda: the grid).
    var otherView by rememberSaveable { mutableStateOf(false) }
    val grid = if (onda) !otherView else otherView
    var menu by remember { mutableStateOf(false) }
    // Favourites' heart: violet as the common streaming apps' in Classico, the violet of the wave in Onda.
    val likedTint = if (onda) OndaColors.violet else Color(0.45f, 0.20f, 0.85f)
    val corner = RoundedCornerShape(if (onda) 18.dp else 4.dp)

    Column(Modifier.fillMaxSize()) {
        ClassicHeader(
            tr("La tua libreria"),
            trailing = {
                IconButton(onClick = { app.selectTab("search") }) { Icon(Icons.Rounded.Search, tr("Cerca")) }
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
                        onImportYouTube?.let { open ->
                            DropdownMenuItem(
                                text = { Text(tr("Importa dal tuo account YouTube")) }, leadingIcon = { Icon(Icons.Rounded.VideoLibrary, null) },
                                onClick = { menu = false; open() },
                            )
                        }
                    }
                }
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
                Icon(Icons.Rounded.SwapVert, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Recenti"), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { otherView = !otherView }) {
                    Icon(if (grid) Icons.AutoMirrored.Rounded.List else Icons.Rounded.GridView, tr(if (grid) "Elenco" else "Griglia"))
                }
            }
        }
        if (grid) {
            LazyVerticalGrid(
                GridCells.Adaptive(if (onda) 160.dp else 104.dp),
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPadding.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(if (onda) 12.dp else 16.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { filters(0.dp) }
                item(span = { GridItemSpan(maxLineSpan) }) { sortRow(0.dp) }
                item { FlatGridCell(tr("Brani che ti piacciono"), { app.open("liked") }) { SymbolArtwork(Icons.Rounded.Favorite, likedTint, it) } }
                items(playlists, key = { it.id }) { playlist ->
                    FlatGridCell(playlist.name, { app.open("local/${playlist.id}") }) { PlaylistArtwork(playlist.tracks, it, corner = 0.dp) }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = LocalBottomPadding.current),
            ) {
                item { filters(16.dp) }
                item { sortRow(16.dp) }
                item {
                    FlatLibraryRow(tr("Brani che ti piacciono"), tr("Playlist · %lld brani", liked.size), corner, pinned = true, onClick = { app.open("liked") }) {
                        SymbolArtwork(Icons.Rounded.Favorite, likedTint, it)
                    }
                }
                if (!playlistsOnly) {
                    item {
                        FlatLibraryRow(tr("Download"), tr("%lld brani", downloads.values.count { it.isComplete }), corner, onClick = { app.open("downloads") }) {
                            SymbolArtwork(Icons.Rounded.DownloadForOffline, SystemColors.blue, it)
                        }
                    }
                    item {
                        FlatLibraryRow(tr("Cronologia"), tr("%lld brani", history.size), corner, onClick = { app.open("history") }) {
                            SymbolArtwork(Icons.Rounded.Schedule, SystemColors.orange, it)
                        }
                    }
                    item {
                        val localTracks by com.onda.seaglass.data.LocalMusic.tracks.collectAsStateWithLifecycle()
                        FlatLibraryRow(tr("File locali"), tr("%lld brani", localTracks.size), corner, onClick = { app.open("device-music") }) {
                            SymbolArtwork(Icons.Rounded.PhoneAndroid, SystemColors.green, it)
                        }
                    }
                    items(SmartCollection.entries, key = { "smart" + it.key }) { kind ->
                        FlatLibraryRow(
                            kind.title, tr("Raccolta intelligente · %lld brani", kind.tracks(liked, history, downloads, events).size), corner,
                            onClick = { app.open("smart/${kind.key}") },
                        ) { SymbolArtwork(kind.icon, kind.tint, it) }
                    }
                }
                item {
                    FlatLibraryRow(tr("Riepilogo del mese"), tr("Scheda da salvare o condividere"), corner, onClick = { app.open("recap") }) {
                        SymbolArtwork(Icons.Rounded.BarChart, SystemColors.orange, it)
                    }
                }
                items(playlists, key = { it.id }) { playlist ->
                    FlatLibraryRow(playlist.name, tr("Playlist · %lld brani", playlist.tracks.size), corner, onClick = { app.open("local/${playlist.id}") }) {
                        PlaylistArtwork(playlist.tracks, it, corner = 0.dp)
                    }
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

/** A cover of the flat library's grid: plain in Classico, in a card of its own in Onda. */
@Composable
private fun FlatGridCell(title: String, onClick: () -> Unit, artwork: @Composable (Modifier) -> Unit) {
    val onda = LocalStyle.current == com.onda.seaglass.data.InterfaceStyle.ONDA
    Column(
        Modifier
            .fillMaxWidth()
            .pressable(onClick)
            .then(if (onda) Modifier.clip(RoundedCornerShape(26.dp)).background(LocalPalette.current.surface).padding(10.dp) else Modifier),
        verticalArrangement = Arrangement.spacedBy(if (onda) 10.dp else 8.dp),
    ) {
        artwork(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(if (onda) 18.dp else 4.dp)))
        Text(
            title, Modifier.padding(horizontal = if (onda) 4.dp else 0.dp),
            fontSize = if (onda) 15.sp else 12.sp, fontWeight = if (onda) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = if (onda) 1 else 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A button row of a list: an accent symbol and its label, as the iPhone's Label buttons. */
@Composable
private fun ActionRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Text(title, color = accent, fontSize = 17.sp)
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
    actions: @Composable () -> Unit = {},
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top + 52.dp, bottom = LocalBottomPadding.current),
        ) {
            item { ScreenTitle(title, trailing = actions) }
            if (detail != null) {
                item { Text(detail, color = Secondary, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) }
            }
            if (tracks.isEmpty()) {
                item { Message(emptyTitle, emptyDetail) }
                if (emptyAction != null) item { emptyAction() }
            } else {
                item {
                    Text(count(tracks.size), color = Secondary, modifier = Modifier.padding(horizontal = 16.dp))
                }
                item {
                    Row(Modifier.padding(16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                        PillButton(tr("Riproduci"), Icons.Rounded.PlayArrow, Modifier.weight(1f), filled = true) { PlayerController.play(tracks, shuffle = false) }
                        PillButton(tr("Casuale"), Icons.Rounded.Shuffle, Modifier.weight(1f)) { PlayerController.play(tracks, shuffle = true) }
                    }
                }
                if (downloadable) item { DownloadAllButton(tracks) }
                itemsIndexed(tracks, key = { index, track -> "$index" + track.videoId }) { index, track ->
                    TrackRow(
                        track, onClick = { PlayerController.play(tracks, index) },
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
    TrackListPage(tr("Preferiti"), liked, tr("Nessun preferito"), tr("Aggiungi brani dal menu ··· di ogni canzone."))
}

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
    if (playlist == null) {
        Message(tr("Playlist eliminata"))
        return
    }
    TrackListPage(
        playlist.name, playlist.tracks, tr("La playlist è vuota."), tr("Aggiungi brani dal menu ··· di ogni canzone."),
        playlistId = playlist.id,
    ) {
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, tr("Opzioni")) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(tr("Rinomina")) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                    onClick = { menu = false; renaming = true },
                )
                DropdownMenuItem(
                    text = { Text(tr("Elimina playlist"), color = Destructive) },
                    leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = Destructive) },
                    onClick = { menu = false; deleting = true },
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
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = DialogColor,
            title = { Text(tr("Eliminare questa playlist?")) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    app.back()
                    Library.deletePlaylist(playlist.id)
                }) { Text(tr("Elimina"), color = Destructive) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(tr("Annulla")) } },
        )
    }
}
