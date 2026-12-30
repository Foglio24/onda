package com.onda.seaglass.ui.pages

import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Switch
import com.onda.seaglass.spotify.SpotifySync
import com.onda.seaglass.core.Prefs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.Log
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.spotify.SpotifyBrowser
import com.onda.seaglass.spotify.SpotifyImport
import com.onda.seaglass.spotify.SpotifyPlaylist
import com.onda.seaglass.spotify.SpotifyPlaylists
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.coverShape
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.RemoteImage
import com.onda.seaglass.ui.Route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Imports playlists from the user's Spotify account: sign in (in an Edge window, the first time), pick the
 * playlists, and each one becomes a Seaglass playlist of the songs found on YouTube Music. "Annulla" stops an
 * import and keeps the playlists made so far.
 */
@Composable
fun SpotifyImportDialog(onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val status by SpotifyImport.status.collectAsState()
    var playlists by remember { mutableStateOf<List<SpotifyPlaylist>?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // The playlists made, kept here so that what is chosen in a summary stays when it's opened again.
    var made by remember { mutableStateOf(emptyList<PlaylistImport.Outcome>()) }
    var report by remember { mutableStateOf<SpotifyPlaylists.Report?>(null) }
    var summary by remember { mutableStateOf<Int?>(null) }

    summary?.let { index ->
        val alone = made.size == 1 && report.let { it == null || (it.empty.isEmpty() && it.failed.isEmpty()) }
        ImportSummaryDialog(made[index], onChange = { changed -> made = made.toMutableList().also { it[index] = changed } }) {
            if (alone) {
                onDismiss()
                Nav.section(Route.Playlist(made[index].playlist.id))
            } else {
                summary = null
            }
        }
        return
    }

    /** Runs one step at a time; stopped with "Annulla", it isn't an error. */
    fun run(block: suspend () -> Unit) {
        error = null
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.warn("Spotify import failed", e)
                error = e.message?.takeIf { it.isNotBlank() } ?: tr("Importazione non riuscita")
            } finally {
                job = null
            }
        }
    }

    val working = job != null
    val list = playlists
    val finished = !working && (report != null || made.isNotEmpty())
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(tr("Importa da Spotify")) },
        text = {
            Column(Modifier.width(480.dp)) {
                when {
                    working -> {
                        Text(status ?: tr("Lettura delle playlist da Spotify…"), fontSize = 13.sp, lineHeight = 18.sp)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                    finished -> LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        itemsIndexed(made) { index, outcome ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { summary = index }.padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(outcome.playlist.name, color = palette.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(tr("%lld brani", outcome.found), color = palette.secondary, fontSize = 12.sp)
                                }
                                if (outcome.toCheck > 0) Text(tr("Da controllare") + ": " + outcome.toCheck, color = palette.accent, fontSize = 12.sp)
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
                            }
                        }
                        items(report?.let { done -> done.empty.map { it to tr("La playlist è vuota.") } + done.failed }.orEmpty()) { (name, why) ->
                            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
                                Text(name, color = palette.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(why, color = palette.secondary, fontSize = 12.sp, lineHeight = 16.sp)
                            }
                        }
                    }
                    list == null -> Text(
                        tr("Accedi a Spotify in una finestra di Microsoft Edge: Seaglass legge le tue playlist, anche private o con più di 100 brani, e cerca ogni brano su YouTube Music."),
                        fontSize = 13.sp, lineHeight = 18.sp,
                    )
                    list.isEmpty() -> Text(tr("Nessuna playlist trovata su Spotify."), fontSize = 13.sp)
                    else -> {
                        val inSync by Prefs.spotifyKeepInSync.state.collectAsState()
                        Row(Modifier.fillMaxWidth().clickable { Prefs.spotifyKeepInSync.value = !inSync }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(tr("Tieni sincronizzate con Spotify"), color = palette.text, fontSize = 13.sp)
                                Text(tr("Quando apri Seaglass (al massimo ogni 6 ore, o con «Sincronizza ora» sulla playlist), i brani aggiunti su Spotify vengono aggiunti anche qui e quelli tolti su Spotify vengono tolti. Le modifiche fatte in Seaglass restano; su Spotify non viene cambiato niente."), color = palette.secondary, fontSize = 12.sp, lineHeight = 16.sp)
                            }
                            Switch(inSync, { Prefs.spotifyKeepInSync.value = it }, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent))
                        }
                        val all = selected.size == list.size
                        TextButton(onClick = { selected = if (all) emptySet() else list.map { it.uri }.toSet() }) { Text(tr(if (all) "Nessuno" else "Tutti")) }
                        LazyColumn(Modifier.heightIn(max = 380.dp)) {
                            items(list, key = { it.uri }) { playlist ->
                                val checked = playlist.uri in selected
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable { selected = if (checked) selected - playlist.uri else selected + playlist.uri }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked, onCheckedChange = { selected = if (it) selected + playlist.uri else selected - playlist.uri })
                                    RemoteImage(playlist.imageUrl, Modifier.size(40.dp), coverShape(8.dp))
                                    Column(Modifier.padding(start = 10.dp)) {
                                        Text(playlist.name, color = palette.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        playlist.owner?.let { Text(it, color = palette.secondary, fontSize = 12.sp, maxLines = 1) }
                                        if (inSync) SpotifySync.hint(playlist)?.let { Text(it, color = palette.accent, fontSize = 12.sp, lineHeight = 16.sp) }
                                    }
                                }
                            }
                        }
                    }
                }
                error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            when {
                working -> {}
                finished -> TextButton(onClick = onDismiss) { Text(tr("Fine")) }
                list == null -> TextButton(onClick = { run { playlists = SpotifyImport.playlists() } }) {
                    Text(if (error == null) tr("Accedi a Spotify") else tr("Riprova"))
                }
                else -> TextButton(enabled = selected.isNotEmpty(), onClick = {
                    run {
                        val done = SpotifyImport.import(list.filter { it.uri in selected }) { made = made + it }
                        val nothing = done.failed.firstOrNull()?.takeIf { done.imports.isEmpty() }
                        // Nothing at all came through: an error, with the list still there to try again.
                        if (nothing != null) throw IOException(nothing.second)
                        report = done
                        // One playlist: the same summary as a link or a file, straight away.
                        if (done.imports.size == 1 && done.empty.isEmpty() && done.failed.isEmpty()) summary = 0
                    }
                }) { Text(tr("Importa %lld playlist", selected.size)) }
            }
        },
        dismissButton = {
            if (working) {
                TextButton(onClick = { job?.cancel() }) { Text(tr("Annulla")) }
            } else if (!finished) {
                Row {
                    if (playlists != null || SpotifyBrowser.hasProfile) {
                        TextButton(onClick = {
                            scope.launch {
                                SpotifyImport.signOut()
                                playlists = null
                                selected = emptySet()
                                error = null
                            }
                        }) { Text(tr("Esci da Spotify")) }
                    }
                    TextButton(onClick = onDismiss) { Text(tr("Annulla")) }
                }
            }
        },
    )
}
