package com.onda.seaglass.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.onda.seaglass.account.Account
import com.onda.seaglass.account.PremiumFeature
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.ImportPace
import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.data.PlaylistImportFile
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Exportify: signs in to Spotify (with its own registered app) and saves any playlist, whole, as a CSV. */
private const val EXPORTIFY = "https://exportify.net/"

/** Files larger than this aren't playlists (Spotify's whole data export is a zip; Playlist1.json is a few MB). */
private const val MAX_FILE_BYTES = 32L * 1024 * 1024

/**
 * "Importa playlist", as on the iPhone and Windows: a link to a public playlist or album of Spotify, Apple
 * Music, YouTube or YouTube Music, or a file for Spotify playlists over 100 songs (Exportify's CSV, or
 * Playlist1.json from Spotify's account data). YouTube links are free, as before; Spotify, Apple Music and
 * files are Premium, as on the iPhone. While it works it says what it's doing; then the summary shows what's
 * in the playlist and what to check.
 */
@Composable
fun ImportPlaylistDialog(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<PlaylistImport.Outcome?>(null) }
    // A Spotify data export holds every playlist of the account: one is chosen.
    var choices by remember { mutableStateOf<List<PlaylistImport.Source>?>(null) }

    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun run(block: suspend ((String) -> Unit) -> PlaylistImport.Outcome) {
        error = null
        status = tr("Lettura della playlist…")
        job = scope.launch {
            try {
                outcome = block { message -> scope.launch { status = message } }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = (e as? java.io.IOException)?.message?.takeIf { it.isNotBlank() && "HTTP" !in it } ?: tr("Importazione non riuscita")
            } finally {
                status = null
            }
        }
    }

    /** Spotify, Apple Music and files are Premium; true when this may go on. */
    fun allowed(): Boolean {
        if (Account.unlocks()) return true
        Account.premiumPrompt.value = PremiumFeature.PLAYLIST_LINKS
        return false
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        error = null
        scope.launch {
            val sources = try {
                withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        if (!cursor.moveToFirst()) return@use null
                        val size = cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0
                        if (size > MAX_FILE_BYTES) throw PlaylistImportFile.FileException(tr("File non riconosciuto. Scegli un file Playlist di Spotify in JSON oppure un CSV con titolo e artista."))
                        cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { cursor.getString(it) }
                    } ?: "playlist.csv"
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw PlaylistImportFile.FileException(tr("Importazione non riuscita"))
                    PlaylistImportFile.read(bytes, name)
                }
            } catch (e: java.io.IOException) {
                error = e.message ?: tr("Importazione non riuscita")
                return@launch
            }
            if (sources.size == 1) run { progress -> PlaylistImport.importSource(sources.first(), progress) } else choices = sources
        }
    }

    outcome?.let { done ->
        ImportSummaryDialog(done, onChange = { outcome = it }) {
            onDismiss()
            app.open("local/${done.playlist.id}")
        }
        return
    }

    val working = status != null
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        containerColor = DialogColor,
        title = { Text(tr("Importa playlist")) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                val chooseFrom = choices
                if (chooseFrom != null && !working) {
                    Text(tr("Elementi letti"), color = Secondary, fontSize = 13.sp)
                    LazyColumn(Modifier.heightIn(max = 320.dp).padding(top = 8.dp)) {
                        items(chooseFrom) { source ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                                    choices = null
                                    run { progress -> PlaylistImport.importSource(source, progress) }
                                }.padding(horizontal = 8.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(source.name ?: tr("Playlist importata"), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(tr("%lld brani", source.rows.size), color = Secondary, fontSize = 13.sp)
                            }
                        }
                    }
                    return@Column
                }
                Text(
                    tr("Incolla il link di una playlist o di un album pubblico di Spotify, Apple Music, YouTube o YouTube Music. Se Spotify mostra solo i primi 100 brani, puoi importare una lista completa da file."),
                    fontSize = 14.sp, lineHeight = 19.sp,
                )
                OutlinedTextField(
                    link, { link = it; error = null }, singleLine = true, enabled = !working,
                    placeholder = { Text("https://open.spotify.com/playlist/…", maxLines = 1) },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
                status?.let { message ->
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = LocalAccent.current, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(message, fontSize = 13.sp)
                    }
                }
                error?.let { Text(it, color = Destructive, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
                // Long Spotify playlists: a file, made by Exportify (or Spotify's data export).
                Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(12.dp)).background(groupColor()).padding(12.dp)) {
                    Text(tr("Per playlist Spotify oltre 100 brani puoi importare un CSV o il file Playlist1.json dei tuoi dati Spotify."), fontSize = 13.sp, lineHeight = 18.sp)
                    Text(
                        tr("Su exportify.net accedi con Spotify e scarica il CSV della playlist: contiene tutti i brani."),
                        fontSize = 12.sp, lineHeight = 17.sp, color = Secondary, modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(EXPORTIFY))) } }) {
                            Text(tr("Apri Exportify"), color = LocalAccent.current)
                        }
                        TextButton(enabled = !working, onClick = {
                            if (allowed()) pickFile.launch(arrayOf("text/csv", "text/comma-separated-values", "application/json", "text/plain", "application/octet-stream"))
                        }) {
                            Text(tr("Importa playlist da file"), color = LocalAccent.current)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (choices == null) {
                TextButton(enabled = link.isNotBlank() && !working, onClick = {
                    // A YouTube or YouTube Music link is free, as before; the other services are Premium.
                    val parsed = PlaylistImport.parseLink(link)
                    if (parsed !is PlaylistImport.Link.YouTube && parsed != null && !allowed()) return@TextButton
                    run { progress -> PlaylistImport.importLink(link, progress) }
                }) {
                    Text(tr("Importa"), color = LocalAccent.current)
                }
            }
        },
        dismissButton = {
            // A long list takes minutes: it can be stopped.
            TextButton(onClick = { if (working) job?.cancel() else if (choices != null) choices = null else onDismiss() }) { Text(tr("Annulla")) }
        },
    )
}

/**
 * What the import did: the songs in the new playlist, and each one to check, with alternatives to choose. The
 * songs YouTube Music gave no answer for can be looked up again, all together. [onChange] gets the outcome with
 * what was added here.
 */
@Composable
internal fun ImportSummaryDialog(outcome: PlaylistImport.Outcome, onChange: (PlaylistImport.Outcome) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Int?>(null) }
    var searching by remember { mutableStateOf<String?>(null) }
    var refusal by remember { mutableStateOf<String?>(null) }
    val toCheck = outcome.entries.indices.filter { outcome.entries[it].issue != null }

    fun searchAgain() {
        refusal = null
        searching = tr("Ricerca su YouTube Music: %lld/%lld", 0, outcome.toCheck)
        open = null
        scope.launch {
            try {
                onChange(PlaylistImport.searchAgain(outcome, progress = { searching = it }))
            } catch (e: java.io.IOException) {
                refusal = e.message
            } finally {
                searching = null
            }
        }
    }

    // YouTube Music refused: as long as the summary is open, the songs left are looked up when it can be asked again.
    LaunchedEffect(outcome, searching) {
        if (!outcome.unanswered || searching != null) return@LaunchedEffect
        val rest = ImportPace.shared.restLeft ?: return@LaunchedEffect
        refusal = refusedUntil(context, rest)
        delay(((rest + 1) * 1000).toLong())
        // Not while Seaglass is out of sight.
        lifecycle.lifecycle.withResumed {}
        searchAgain()
    }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = DialogColor,
        title = { Text(tr("Riepilogo importazione")) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column {
                        Text("${outcome.found}", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(tr("Brani nella playlist"), color = Secondary, fontSize = 12.sp)
                    }
                    Column {
                        val left = outcome.toCheck
                        Text("$left", color = if (left > 0) LocalAccent.current else Color.Unspecified, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(tr("Da controllare"), color = Secondary, fontSize = 12.sp)
                    }
                }
                if (outcome.mayBeTruncated) {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(10.dp)).background(groupColor()).padding(10.dp)) {
                        Icon(Icons.Rounded.WarningAmber, null, Modifier.size(18.dp), tint = LocalAccent.current)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                tr("Spotify potrebbe aver mostrato solo i primi 100 brani. Controlla la playlist originale; per importare una lista più lunga usa un file Spotify JSON o CSV."),
                                fontSize = 13.sp, lineHeight = 18.sp,
                            )
                            Text(
                                tr("Apri Exportify"), color = LocalAccent.current, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp).clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(EXPORTIFY))) } },
                            )
                        }
                    }
                }
                if (outcome.unanswered) {
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(10.dp)).background(groupColor()).padding(10.dp)) {
                        Text(
                            refusal ?: tr("YouTube Music ha smesso di rispondere durante l'importazione. Aspetta qualche minuto, poi cercali di nuovo tutti insieme."),
                            fontSize = 13.sp, lineHeight = 18.sp,
                        )
                        val status = searching
                        if (status != null) {
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = LocalAccent.current, strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(status, fontSize = 13.sp)
                            }
                        } else {
                            Text(
                                tr("Cerca di nuovo i brani mancanti"), color = LocalAccent.current, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp).clickable { searchAgain() },
                            )
                        }
                    }
                }
                if (toCheck.isNotEmpty()) {
                    Text(
                        tr("Scegli il brano che corrisponde, oppure modifica la ricerca."), color = Secondary, fontSize = 12.sp,
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                    )
                    LazyColumn(Modifier.heightIn(max = 340.dp)) {
                        items(toCheck, key = { it }) { index ->
                            CheckRow(
                                // Not while the others are looked up again: its answer would be written over this choice.
                                outcome.entries[index], outcome.playlist.name, enabled = searching == null, expanded = open == index,
                                onToggle = { open = if (open == index) null else index },
                                onChoose = { track ->
                                    PlaylistImport.resolve(outcome, index, track)?.let {
                                        onChange(it)
                                        open = null
                                    }
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(tr("Fine"), color = LocalAccent.current) } },
    )
}

/** YouTube Music is refusing: when it is asked again, [rest] seconds from now. */
private fun refusedUntil(context: Context, rest: Double): String = tr(
    "YouTube Music per ora non accetta altre ricerche. Seaglass cerca di nuovo da sola alle %@, se lasci aperta questa pagina.",
    DateFormat.getTimeFormat(context).format(java.util.Date(System.currentTimeMillis() + ((rest + 60) * 1000).toLong())),
)

@Composable
private fun CheckRow(entry: PlaylistImport.Entry, playlist: String, enabled: Boolean, expanded: Boolean, onToggle: () -> Unit, onChoose: (Track) -> Unit) {
    val done = entry.resolved
    val context = LocalContext.current
    var suggestions by remember { mutableStateOf<List<Track>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val reason = when (entry.issue) {
        PlaylistImport.Issue.NOT_FOUND -> tr("Non trovato: scegli un'alternativa")
        PlaylistImport.Issue.SEARCH_FAILED -> tr("Ricerca non riuscita: riprova")
        PlaylistImport.Issue.DUPLICATE -> tr("Già presente nella playlist")
        PlaylistImport.Issue.UNSUPPORTED -> tr("Elemento non musicale non importato")
        else -> tr("Dati del brano non disponibili")
    }
    val searchable = enabled && entry.searchable
    // Looked up when the row opens; refused, again by itself when YouTube Music can be asked, while the row is open.
    LaunchedEffect(expanded && searchable) {
        while (expanded && searchable && suggestions == null) {
            problem = null
            loading = true
            try {
                suggestions = PlaylistImport.suggestions(entry.row)
            } catch (e: java.io.IOException) {
                val rest = ImportPace.shared.restLeft
                problem = if (rest != null) refusedUntil(context, rest) else e.message ?: tr("Ricerca non riuscita: riprova")
                loading = false
                if (rest == null) break
                delay(((rest + 1) * 1000).toLong())
            } finally {
                loading = false
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp))
            .background(if (expanded) groupColor() else Color.Transparent),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = searchable, onClick = onToggle).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(entry.row.label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (done) tr("Aggiunto a %@", playlist) else reason, color = if (done) LocalAccent.current else Secondary,
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (done) Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = LocalAccent.current)
        }
        if (expanded && searchable) {
            when {
                loading -> Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = LocalAccent.current, strokeWidth = 2.dp)
                }
                problem != null -> Text(problem.orEmpty(), color = Secondary, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                suggestions.isNullOrEmpty() -> Text(
                    tr("Nessun risultato. Prova a modificare la ricerca."), color = Secondary, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
                else -> suggestions.orEmpty().forEach { track ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onChoose(track) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(track.resized(120), Modifier.size(36.dp), RoundedCornerShape(coverCorner(6.dp)))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(formatDuration(track.duration), color = Secondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
