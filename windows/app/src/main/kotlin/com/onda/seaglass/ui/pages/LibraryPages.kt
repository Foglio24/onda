package com.onda.seaglass.ui.pages

import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.ui.EmptyState
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.styleShape
import com.onda.seaglass.ui.coverShape
import com.onda.seaglass.ui.typing
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PageAction
import com.onda.seaglass.ui.PageHeader
import com.onda.seaglass.ui.PillButton
import com.onda.seaglass.ui.PlayShuffleButtons
import com.onda.seaglass.ui.RemoteImage
import com.onda.seaglass.ui.Route
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.ui.TrackList
import com.onda.seaglass.ui.downloadAction
import kotlinx.coroutines.launch
import java.io.File
import javax.swing.JFileChooser

@Composable
private fun Title(text: String) {
    Text(text, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = LocalPalette.current.text, modifier = Modifier.padding(bottom = 14.dp))
}

@Composable
fun LikedPage() {
    val liked by Library.liked.collectAsState()
    val keeps = com.onda.seaglass.data.NewSongDownloads.kept.collectAsState().value.keeps(com.onda.seaglass.data.KeptPlaylists.LIKED)
    val downloads by Downloads.items.collectAsState()
    Page(liked.firstOrNull()?.artworkUrl) {
        PageHeader(tr("Brani preferiti"), null, tr("%lld brani", liked.size), liked.firstOrNull()?.largeArtwork) {
            if (liked.isNotEmpty()) PlayShuffleButtons(
                liked, tr("Brani preferiti"),
                more = listOfNotNull(
                    downloadAction(liked),
                    PageAction(tr("Scarica i nuovi brani"), Icons.Rounded.DownloadForOffline, on = keeps) {
                        com.onda.seaglass.data.NewSongDownloads.setKept(com.onda.seaglass.data.KeptPlaylists.LIKED, !keeps)
                    }.takeIf { keeps || liked.any { downloads[it.videoId]?.isComplete == true } },
                ),
            )
        }
        if (liked.isEmpty()) EmptyState(Icons.Rounded.Favorite, tr("Nessun brano preferito"), tr("Fai clic sul cuore di un brano per salvarlo qui."))
        else TrackList(liked, tr("Brani preferiti"))
    }
}

@Composable
fun NameDialog(title: String, initial: String, action: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, label = { Text(tr("Nome")) }, singleLine = true, modifier = Modifier.typing()) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name.trim()) }) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annulla")) } },
    )
}

@Composable
fun PlaylistPageView(id: String) {
    val playlists by Library.playlists.collectAsState()
    val playlist = playlists.firstOrNull { it.id == id }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val link = com.onda.seaglass.spotify.SpotifySync.links.collectAsState().value[id]
    val keeps = com.onda.seaglass.data.NewSongDownloads.kept.collectAsState().value.keeps(id)
    val downloads by Downloads.items.collectAsState()
    if (playlist == null) {
        Page { EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, tr("Playlist non trovata")) }
        return
    }
    Page(playlist.tracks.firstOrNull()?.artworkUrl) {
        PageHeader(playlist.name, null, tr("%lld brani", playlist.tracks.size), playlist.tracks.firstOrNull()?.largeArtwork) {
            PlayShuffleButtons(
                playlist.tracks, playlist.name, playlist.id,
                more = listOfNotNull(
                    downloadAction(playlist.tracks),
                    PageAction(tr("Copia l'elenco dei brani"), Icons.Rounded.Share) {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(com.onda.seaglass.core.Sharing.playlist(playlist.name, playlist.tracks)))
                        Nav.toast(tr("Copiato: incollalo dove vuoi."))
                    }.takeIf { playlist.tracks.isNotEmpty() },
                    PageAction(tr("Ordina per il mix"), Icons.AutoMirrored.Rounded.Sort) { Nav.open(Route.MixOrder(id)) }.takeIf { playlist.tracks.size > 2 },
                    PageAction(tr("Esporta in un file"), Icons.Rounded.SaveAlt) {
                        exportFile(com.onda.seaglass.data.PlaylistExport.fileName(playlist.name) + ".csv") { com.onda.seaglass.data.PlaylistExport.csv(playlist.tracks) }
                    }.takeIf { playlist.tracks.isNotEmpty() },
                    PageAction(tr("Scarica i nuovi brani"), Icons.Rounded.DownloadForOffline, on = keeps) {
                        com.onda.seaglass.data.NewSongDownloads.setKept(id, !keeps)
                    }.takeIf { keeps || playlist.tracks.any { downloads[it.videoId]?.isComplete == true } },
                    PageAction(tr("Scollega da Spotify"), Icons.Rounded.LinkOff) { com.onda.seaglass.spotify.SpotifySync.unlink(id) }.takeIf { link != null },
                    PageAction(tr("Rinomina"), Icons.Rounded.Edit) { renaming = true },
                    PageAction(tr("Elimina"), Icons.Rounded.Delete) { deleting = true },
                ),
            )
        }
        if (link != null) SpotifyLinkRow(id, link)
        if (playlist.tracks.isEmpty()) {
            EmptyState(Icons.AutoMirrored.Rounded.PlaylistAdd, tr("Playlist vuota"), tr("Aggiungi brani dal menu ··· di un brano."))
        } else {
            TrackList(playlist.tracks, playlist.name, playlistId = playlist.id, extraMenu = { _, index ->
                { close ->
                    if (index > 0) DropdownMenuItem(text = { Text(tr("Sposta su")) }, leadingIcon = { Icon(Icons.Rounded.KeyboardArrowUp, null) }, onClick = { close(); Library.moveTrack(index, index - 1, playlist.id) })
                    if (index < playlist.tracks.lastIndex) DropdownMenuItem(text = { Text(tr("Sposta giù")) }, leadingIcon = { Icon(Icons.Rounded.KeyboardArrowDown, null) }, onClick = { close(); Library.moveTrack(index, index + 1, playlist.id) })
                    DropdownMenuItem(text = { Text(tr("Rimuovi dalla playlist")) }, leadingIcon = { Icon(Icons.Rounded.RemoveCircleOutline, null) }, onClick = { close(); Library.removeTrack(index, playlist.id) })
                }
            })
        }
    }
    if (renaming) NameDialog(tr("Rinomina"), playlist.name, tr("Salva"), onDismiss = { renaming = false }) {
        Library.renamePlaylist(playlist.id, it)
        renaming = false
    }
    if (deleting) DeletePlaylistDialog(playlist, onDismiss = { deleting = false }) { Nav.section(Route.Playlists) }
}

@Composable
fun DeletePlaylistDialog(playlist: Playlist, onDismiss: () -> Unit, onDeleted: () -> Unit = {}) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Eliminare la playlist?")) },
        text = { Text(tr("La playlist “%@” verrà eliminata. I brani restano disponibili.", playlist.name)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                Library.deletePlaylist(playlist.id)
                onDeleted()
            }) { Text(tr("Elimina")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annulla")) } },
    )
}

@Composable
fun DownloadsPage() {
    val palette = LocalPalette.current
    val items by Downloads.items.collectAsState()
    val done = items.values.filter { it.isComplete }.map { it.track }
    val active = items.values.filter { !it.isComplete }
    Page {
        Title(tr("Scaricati"))
        if (done.isNotEmpty()) Row(Modifier.padding(bottom = 12.dp)) { PlayShuffleButtons(done, tr("Scaricati")) }
        active.forEach { item ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RemoteImage(item.track.resized(120), Modifier.size(40.dp), coverShape(8.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(item.track.title, color = palette.text, fontSize = 14.sp, maxLines = 1)
                    if (item.state == Downloads.State.FAILED) Text(tr("Download non riuscito"), color = palette.secondary, fontSize = 12.sp)
                    else LinearProgressIndicator(progress = { item.progress }, Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                if (item.state == Downloads.State.FAILED) {
                    PillButton(tr("Riprova"), Icons.Rounded.Refresh) { Downloads.download(listOf(item.track)) }
                } else {
                    PillButton(tr("Annulla")) { Downloads.cancel(listOf(item.track)) }
                }
            }
        }
        if (done.isEmpty() && active.isEmpty()) {
            EmptyState(Icons.Rounded.Download, tr("Nessun brano scaricato"), tr("I brani scaricati si ascoltano anche senza connessione."))
        } else if (done.isNotEmpty()) {
            TrackList(done, tr("Scaricati"))
            Text(tr("Spazio usato: %@", formatBytes(Downloads.bytes)), color = palette.tertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp))
        }
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%.0f KB".format(bytes / 1024.0)
}

@Composable
fun HistoryPage() {
    val history by Library.history.collectAsState()
    var clearing by remember { mutableStateOf(false) }
    Page {
        Title(tr("Cronologia"))
        if (history.isEmpty()) {
            EmptyState(Icons.Rounded.History, tr("Nessun brano ascoltato"))
        } else {
            Box(Modifier.padding(bottom = 12.dp)) {
                PlayShuffleButtons(history, tr("Cronologia"), more = listOf(PageAction(tr("Cancella cronologia"), Icons.Rounded.Delete) { clearing = true }))
            }
            TrackList(history, tr("Cronologia"), extraMenu = { track, _ ->
                { close -> DropdownMenuItem(text = { Text(tr("Rimuovi dalla cronologia")) }, leadingIcon = { Icon(Icons.Rounded.RemoveCircleOutline, null) }, onClick = { close(); Library.removeFromHistory(track) }) }
            })
        }
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text(tr("Cancellare la cronologia?")) },
        confirmButton = { TextButton(onClick = { clearing = false; Library.clearHistory() }) { Text(tr("Cancella")) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text(tr("Annulla")) } },
    )
}

@Composable
fun LocalSongsPage() {
    val palette = LocalPalette.current
    val songs by LocalMusic.songs.collectAsState()
    val scanning by LocalMusic.scanning.collectAsState()
    val scope = rememberCoroutineScope()
    val tracks = songs.map { it.track }
    Page {
        Title(tr("I tuoi brani"))
        val add = { chooseFolder()?.let { folder -> scope.launch { LocalMusic.addFolder(folder) } } }
        if (tracks.isEmpty()) {
            // Nothing here yet: what to do says so in words, not with a symbol.
            PillButton(tr("Aggiungi una cartella"), Icons.Rounded.Folder, prominent = true) { add() }
        } else {
            PlayShuffleButtons(
                tracks, tr("I tuoi brani"),
                more = listOf(
                    PageAction(tr("Aggiungi una cartella"), Icons.Rounded.CreateNewFolder) { add() },
                    PageAction(tr("Aggiorna"), Icons.Rounded.Refresh) { scope.launch { LocalMusic.rescan() } },
                ),
            )
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
        LocalMusic.folders.forEach { folder ->
            // The path on one line, shortened in the middle if it's long; "Rimuovi" always whole beside it.
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Folder, null, Modifier.size(16.dp), tint = palette.secondary)
                Text(
                    middleEllipsis(folder, 90), color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(horizontal = 8.dp),
                )
                Text(tr("Rimuovi"), color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { scope.launch { LocalMusic.removeFolder(folder) } }.padding(4.dp))
            }
        }
        if (tracks.isEmpty() && !scanning) {
            EmptyState(Icons.Rounded.Folder, tr("Nessun brano"), tr("Scegli una cartella con la tua musica: Seaglass la legge soltanto, senza modificarla."))
        } else {
            Box(Modifier.padding(top = 14.dp)) { TrackList(tracks, tr("I tuoi brani")) }
        }
    }
}

/** Windows's folder picker. */
private fun chooseFolder(): File? {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = tr("Aggiungi una cartella")
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** A long path with its middle left out ("C:\Users\…\Music"), so its start and end both show. */
private fun middleEllipsis(text: String, max: Int): String =
    if (text.length <= max) text else text.take(max / 2 - 1) + "…" + text.takeLast(max / 2 - 1)
