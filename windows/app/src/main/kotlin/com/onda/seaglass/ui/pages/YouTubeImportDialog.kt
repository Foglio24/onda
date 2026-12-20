package com.onda.seaglass.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.account.Account
import com.onda.seaglass.account.YouTubeImport
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.RemoteImage
import com.onda.seaglass.ui.Route
import com.onda.seaglass.ui.coverShape
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * "Importa dal tuo account YouTube", as on the iPhone and Android: the playlists of the YouTube account
 * linked on the account page, with its liked videos first, to copy into the library. It's free, as YouTube
 * links are. Signed out, it signs in; not linked yet (or no longer), it opens the account page where YouTube
 * is linked, and reads the list again when the window comes back to the front.
 */
@Composable
fun YouTubeImportDialog(onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val signedIn by Account.signedIn.collectAsState()
    val focused = LocalWindowInfo.current.isWindowFocused
    var listing by remember { mutableStateOf<YouTubeImport.Listing?>(null) }
    var imported by remember { mutableStateOf(emptySet<String>()) }
    var problem by remember { mutableStateOf<YouTubeImport.Problem?>(null) }
    var loading by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var current by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<List<Playlist>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val likedTitle = tr("Video che ti piacciono")

    fun load() {
        if (!Account.signedIn.value || loading) return
        loading = true
        problem = null
        scope.launch {
            try {
                listing = YouTubeImport.playlists()
                imported = YouTubeImport.imported()
            } catch (e: YouTubeImport.Failure) {
                problem = e.problem
            } finally {
                loading = false
            }
        }
    }

    fun start() {
        val chosen = listing ?: return
        val items = (listOf(YouTubeImport.Item(YouTubeImport.LIKED, likedTitle, null, null)) + chosen.playlists).filter { it.id in selected }
        job = scope.launch {
            val playlists = ArrayList<Playlist>()
            try {
                for (item in items) {
                    current = item.title
                    try {
                        playlists += YouTubeImport.import(item, item.title)
                    } catch (e: YouTubeImport.Failure) {
                        // A playlist made private or deleted since is skipped; the account's problems stop the rest.
                        if (e.problem != YouTubeImport.Problem.UNAVAILABLE) throw e
                    }
                }
                done = playlists
            } catch (e: YouTubeImport.Failure) {
                problem = e.problem
                if (playlists.isNotEmpty()) done = playlists
            } finally {
                current = null
                job = null
            }
        }
    }

    LaunchedEffect(signedIn) { if (signedIn) load() }
    // Back from the browser, where YouTube was linked: the list is read again.
    LaunchedEffect(focused) {
        if (focused && (problem == YouTubeImport.Problem.NOT_LINKED || problem == YouTubeImport.Problem.RECONNECT)) load()
    }

    done?.let { playlists ->
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("Account YouTube")) },
            text = { Text(tr("Playlist importate: %lld", playlists.size), color = palette.text, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    onDismiss()
                    playlists.singleOrNull()?.let { Nav.section(Route.Playlist(it.id)) }
                }) { Text(tr("Chiudi")) }
            },
        )
        return
    }

    val working = current != null
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        title = { Text(tr("Account YouTube")) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                val list = listing
                val message: String? = when {
                    !signedIn -> tr("Accedi al tuo account Seaglass per collegare YouTube.")
                    working || loading -> null
                    problem == YouTubeImport.Problem.NOT_LINKED || problem == YouTubeImport.Problem.NOT_SIGNED_IN ->
                        tr("Collega il tuo account YouTube nella pagina del tuo account Seaglass, poi torna qui per scegliere le playlist.")
                    problem == YouTubeImport.Problem.RECONNECT -> tr("Google non dà più accesso a Seaglass: collega di nuovo il tuo account YouTube.")
                    problem == YouTubeImport.Problem.QUOTA -> tr("YouTube ha raggiunto il limite di richieste per oggi: riprova domani.")
                    problem != null || list == null -> tr("YouTube non risponde. Riprova più tardi.")
                    else -> null
                }
                when {
                    message != null -> Text(message, color = palette.text, fontSize = 13.sp, lineHeight = 18.sp)
                    working || loading -> {
                        current?.let { Text(tr("Importazione di «%@»…", it), color = palette.text, fontSize = 13.sp) }
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                    list != null -> {
                        Text(
                            tr("Scegli le playlist da copiare in Seaglass. Seaglass le legge soltanto: non cambia nulla sul tuo account YouTube."),
                            color = palette.secondary, fontSize = 12.sp, lineHeight = 17.sp,
                        )
                        val items = listOf(YouTubeImport.Item(YouTubeImport.LIKED, likedTitle, null, null)) + list.playlists
                        LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                            items(items, key = { it.id }) { item ->
                                val checked = item.id in selected
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable { selected = if (checked) selected - item.id else selected + item.id }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked, onCheckedChange = { selected = if (it) selected + item.id else selected - item.id })
                                    if (item.id == YouTubeImport.LIKED) {
                                        Box(Modifier.size(40.dp).clip(coverShape(8.dp)).background(palette.cardHover), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.ThumbUp, null, Modifier.size(18.dp), tint = palette.accent)
                                        }
                                    } else {
                                        RemoteImage(item.thumbnail, Modifier.size(40.dp), coverShape(8.dp))
                                    }
                                    Column(Modifier.padding(start = 10.dp)) {
                                        Text(item.title, color = palette.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val detail = when {
                                            item.id in imported -> tr("Già importata: riceverà i brani nuovi")
                                            item.count != null -> tr("%lld brani", item.count)
                                            else -> null
                                        }
                                        detail?.let { Text(it, color = palette.secondary, fontSize = 12.sp, maxLines = 1) }
                                    }
                                }
                            }
                        }
                        if (list.playlists.isEmpty()) {
                            Text(tr("Nessuna playlist nel tuo account YouTube."), color = palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                        if (imported.isNotEmpty()) {
                            Text(
                                tr("Importate di nuovo, le playlist ricevono i brani nuovi; quello che hai cambiato in Seaglass resta."),
                                color = palette.secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                working || loading -> {}
                !signedIn -> TextButton(onClick = { Account.signIn() }) { Text(tr("Accedi o crea un account")) }
                problem == YouTubeImport.Problem.NOT_LINKED || problem == YouTubeImport.Problem.NOT_SIGNED_IN ->
                    TextButton(onClick = { Account.openAccountPage(view = "youtube") }) { Text(tr("Collega YouTube")) }
                problem == YouTubeImport.Problem.RECONNECT ->
                    TextButton(onClick = { Account.openAccountPage(view = "youtube") }) { Text(tr("Collega di nuovo")) }
                problem != null || listing == null -> TextButton(onClick = { load() }) { Text(tr("Riprova")) }
                else -> TextButton(enabled = selected.isNotEmpty(), onClick = { start() }) { Text(tr("Importa (%lld)", selected.size)) }
            }
        },
        dismissButton = {
            Row {
                // Linked in the browser while the window stayed in front: read again by hand.
                if (!working && !loading && (problem == YouTubeImport.Problem.NOT_LINKED || problem == YouTubeImport.Problem.RECONNECT)) {
                    TextButton(onClick = { load() }) { Text(tr("Riprova")) }
                }
                TextButton(onClick = { if (working) job?.cancel() else onDismiss() }) { Text(tr("Annulla")) }
            }
        },
    )
}
