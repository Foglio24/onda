package com.onda.seaglass.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.MixOrderMode
import com.onda.seaglass.data.MixOrderModel
import com.onda.seaglass.playback.PartySession
import kotlinx.coroutines.launch

/** "Ordina per il mix", from a playlist's menu: its songs in another order, saved as a new playlist. */
@Composable
fun MixOrderScreen(id: String) {
    val app = LocalApp.current
    // As it was when the page opened: the places are the songs' own in it.
    val playlist = remember(id) { Library.playlist(id) }
    if (playlist == null) {
        Message(tr("Playlist eliminata"))
        return
    }
    val model = remember(id) { MixOrderModel(playlist.tracks, { Downloads.isComplete(it.videoId) }, PartySession::features) }
    val state by model.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var saved by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(model) { model.analyse() }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val colors = StatsColors(Ink, Secondary, LocalAccent.current)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = readableInset(maxWidth)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = side, end = side, top = top + 52.dp, bottom = LocalBottomPadding.current),
        ) {
            item(key = "title") { ScreenTitle(tr("Ordina per il mix")) }
            item(key = "mode") {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Segmented(MixOrderMode.entries, state.mode, { it.title }) { mode -> scope.launch { model.choose(mode) } }
                }
            }
            mixOrderRows(model, state, colors) { Artwork(it.artworkUrl, Modifier.size(44.dp)) }
            item(key = "save") {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val name = model.title(playlist.name)
                    Button(
                        onClick = {
                            Library.createPlaylist(name, model.ordered())
                            saved = name
                            app.toast(tr("Salvata come «%@»", name))
                        },
                        Modifier.fillMaxWidth(), enabled = !state.running && state.result.placed.size > 1 && saved != name,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                    ) { Text(if (saved == name) tr("Salvata come «%@»", name) else tr("Salva come nuova playlist")) }
                    Text(tr("La playlist originale resta com'è; la nuova ha tutti i suoi brani."), fontSize = 13.sp, color = Secondary)
                }
            }
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}
