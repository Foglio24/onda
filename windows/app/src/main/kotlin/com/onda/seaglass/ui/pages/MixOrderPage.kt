package com.onda.seaglass.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.audio.PartySession
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.MixOrderMode
import com.onda.seaglass.data.MixOrderModel
import com.onda.seaglass.ui.EmptyState
import com.onda.seaglass.ui.GlassChip
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PillButton
import com.onda.seaglass.ui.RemoteImage
import com.onda.seaglass.ui.StatsColors
import com.onda.seaglass.ui.mixOrderRows
import com.onda.seaglass.ui.titleWeight
import kotlinx.coroutines.launch

/** "Ordina per il mix", from a playlist's menu: its songs in another order, saved as a new playlist. */
@Composable
fun MixOrderPage(id: String) {
    val palette = LocalPalette.current
    // As it was when the page opened: the places are the songs' own in it.
    val playlist = remember(id) { Library.playlist(id) }
    if (playlist == null) {
        Page { EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, tr("Playlist non trovata")) }
        return
    }
    val model = remember(id) { MixOrderModel(playlist.tracks, { PartySession.file(it) != null }, PartySession::features) }
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    var saved by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(model) { model.analyse() }
    val name = model.title(playlist.name)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 32.dp)) {
        item(key = "title") {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Ordina per il mix"), fontSize = 34.sp, fontWeight = palette.titleWeight, color = palette.text)
                Text(playlist.name, fontSize = 15.sp, color = palette.secondary)
                Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MixOrderMode.entries.forEach { mode -> GlassChip(mode.title, chosen = state.mode == mode) { scope.launch { model.choose(mode) } } }
                }
            }
        }
        mixOrderRows(model, state, StatsColors(palette.text, palette.secondary, palette.accent)) {
            RemoteImage(it.artworkUrl, Modifier.size(44.dp), RoundedCornerShape(6.dp))
        }
        item(key = "save") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (saved == name) {
                    Text(tr("Salvata come «%@»", name), fontSize = 15.sp, color = palette.text)
                } else if (!state.running && state.result.placed.size > 1) {
                    PillButton(tr("Salva come nuova playlist"), prominent = true) {
                        Library.createPlaylist(name, model.ordered())
                        saved = name
                        Nav.toast(tr("Salvata come «%@»", name))
                    }
                }
                Text(tr("La playlist originale resta com'è; la nuova ha tutti i suoi brani."), fontSize = 13.sp, color = palette.secondary)
            }
        }
    }
}
