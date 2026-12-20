package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.account.Account
import com.onda.seaglass.account.YouTubeImport
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Playlist
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * "Importa dal tuo account YouTube", as on the iPhone: the playlists of the YouTube account linked on the
 * account page, with its liked videos first, to copy into the library. It's free, as YouTube links are.
 * Signed out, it signs in; not linked yet (or no longer), it opens the account page where YouTube is linked,
 * and reads the list again on the way back.
 */
@Composable
fun YouTubeImportDialog(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val signedIn by Account.signedIn.collectAsStateWithLifecycle()
    var listing by remember { mutableStateOf<YouTubeImport.Listing?>(null) }
    var imported by remember { mutableStateOf(emptySet<String>()) }
    var problem by remember { mutableStateOf<YouTubeImport.Problem?>(null) }
    var loading by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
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
    // Back from the account page, where YouTube was linked: the list is read again.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            val waiting = problem == YouTubeImport.Problem.NOT_LINKED || problem == YouTubeImport.Problem.RECONNECT
            if (event == Lifecycle.Event.ON_RESUME && waiting) load()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    done?.let { playlists ->
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = DialogColor,
            title = { Text(tr("Account YouTube")) },
            text = { Text(tr("Playlist importate: %lld", playlists.size), fontSize = 15.sp) },
            confirmButton = {
                TextButton(onClick = {
                    onDismiss()
                    playlists.singleOrNull()?.let { app.open("local/${it.id}") }
                }) { Text(tr("Chiudi"), color = LocalAccent.current) }
            },
        )
        return
    }

    val working = current != null
    val accent = LocalAccent.current
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        containerColor = DialogColor,
        title = { Text(tr("Account YouTube")) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                val list = listing
                when {
                    !signedIn -> Message(tr("Accedi al tuo account Seaglass per collegare YouTube."))
                    working -> Progress(tr("Importazione di «%@»…", current.orEmpty()))
                    loading -> Progress(null)
                    problem == YouTubeImport.Problem.NOT_LINKED || problem == YouTubeImport.Problem.NOT_SIGNED_IN ->
                        Message(tr("Collega il tuo account YouTube nella pagina del tuo account Seaglass, poi torna qui per scegliere le playlist."))
                    problem == YouTubeImport.Problem.RECONNECT -> Message(tr("Google non dà più accesso a Seaglass: collega di nuovo il tuo account YouTube."))
                    problem == YouTubeImport.Problem.QUOTA -> Message(tr("YouTube ha raggiunto il limite di richieste per oggi: riprova domani."))
                    problem != null || list == null -> Message(tr("YouTube non risponde. Riprova più tardi."))
                    else -> {
                        Text(
                            tr("Scegli le playlist da copiare in Seaglass. Seaglass le legge soltanto: non cambia nulla sul tuo account YouTube."),
                            color = Secondary, fontSize = 13.sp, lineHeight = 18.sp,
                        )
                        val items = listOf(YouTubeImport.Item(YouTubeImport.LIKED, likedTitle, null, null)) + list.playlists
                        LazyColumn(Modifier.heightIn(max = 340.dp).padding(top = 8.dp)) {
                            items(items, key = { it.id }) { item ->
                                val checked = item.id in selected
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                        .clickable { if (checked) selected.remove(item.id) else selected.add(item.id) }
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (item.id == YouTubeImport.LIKED) {
                                        Box(
                                            Modifier.size(44.dp).clip(RoundedCornerShape(coverCorner(6.dp))).background(groupColor()),
                                            contentAlignment = Alignment.Center,
                                        ) { Icon(Icons.Rounded.ThumbUp, null, Modifier.size(20.dp), tint = accent) }
                                    } else {
                                        Artwork(item.thumbnail, Modifier.size(44.dp), RoundedCornerShape(coverCorner(6.dp)))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(item.title, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val detail = when {
                                            item.id in imported -> tr("Già importata: riceverà i brani nuovi")
                                            item.count != null -> tr("%lld brani", item.count)
                                            else -> null
                                        }
                                        detail?.let { Text(it, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    }
                                    Checkbox(
                                        checked, onCheckedChange = { if (it) selected.add(item.id) else selected.remove(item.id) },
                                        colors = CheckboxDefaults.colors(checkedColor = accent),
                                    )
                                }
                            }
                        }
                        if (list.playlists.isEmpty()) {
                            Text(tr("Nessuna playlist nel tuo account YouTube."), color = Secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                        if (imported.isNotEmpty()) {
                            Text(
                                tr("Importate di nuovo, le playlist ricevono i brani nuovi; quello che hai cambiato in Seaglass resta."),
                                color = Secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                working || loading -> {}
                !signedIn -> TextButton(onClick = { Account.signIn() }) { Text(tr("Accedi o crea un account"), color = accent) }
                problem == YouTubeImport.Problem.NOT_LINKED || problem == YouTubeImport.Problem.NOT_SIGNED_IN ->
                    TextButton(onClick = { Account.openAccountPage(view = "youtube") }) { Text(tr("Collega YouTube"), color = accent) }
                problem == YouTubeImport.Problem.RECONNECT ->
                    TextButton(onClick = { Account.openAccountPage(view = "youtube") }) { Text(tr("Collega di nuovo"), color = accent) }
                problem != null || listing == null -> TextButton(onClick = { load() }) { Text(tr("Riprova"), color = accent) }
                else -> TextButton(enabled = selected.isNotEmpty(), onClick = { start() }) {
                    Text(tr("Importa (%lld)", selected.size), color = if (selected.isNotEmpty()) accent else Secondary)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (working) job?.cancel() else onDismiss() }) { Text(tr("Annulla")) }
        },
    )
}

@Composable
private fun Message(text: String) {
    Text(text, fontSize = 14.sp, lineHeight = 19.sp)
}

@Composable
private fun Progress(text: String?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), color = LocalAccent.current, strokeWidth = 2.dp)
        text?.let {
            Spacer(Modifier.width(12.dp))
            Text(it, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
