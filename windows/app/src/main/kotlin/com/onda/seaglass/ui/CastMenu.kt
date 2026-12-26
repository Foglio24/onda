package com.onda.seaglass.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.cast.Cast
import com.onda.seaglass.cast.CastDevice
import com.onda.seaglass.core.tr
import kotlinx.coroutines.delay

/** Where the music is heard: this computer, or a Google Cast device on the same network. Lit when it's one of those. */
@Composable
fun CastButton(size: Int = 20, light: Boolean = false, disc: Boolean = false) {
    val state by Cast.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        val on = state.device != null
        BarButton(if (on) Icons.Rounded.CastConnected else Icons.Rounded.Cast, tr("Ascolta su"), active = on, size = size, light = light, disc = disc) { open = true }
        DropdownMenu(open, { open = false }) {
            // The network is asked only while the list is there to be read.
            DisposableEffect(Unit) {
                Cast.look(true)
                onDispose { Cast.look(false) }
            }
            var searched by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(6_000)
                searched = true
            }
            CastList(state, searched, onHere = {
                Cast.disconnect()
                open = false
            }, onDevice = { Cast.connect(it) })
        }
    }
}

/** The list itself; [searched]: whoever had to answer had the time to. */
@Composable
internal fun CastList(state: Cast.State, searched: Boolean, onHere: () -> Unit, onDevice: (CastDevice) -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.width(320.dp).padding(vertical = 6.dp)) {
        Text(tr("Ascolta su"), color = palette.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
        Place(Icons.Rounded.Computer, tr("Questo computer"), on = state.device == null && state.connecting == null, busy = false, onClick = onHere)
        for (device in state.devices) {
            val icon = if (device.isGroup) Icons.Rounded.SpeakerGroup else if (listOf("home", "nest", "audio", "speaker").any { it in device.model.lowercase() }) Icons.Rounded.Speaker else Icons.Rounded.Tv
            Place(icon, device.name, on = device.id == state.device?.id && state.connecting == null, busy = device.id == state.connecting?.id) { onDevice(device) }
        }
        val note = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
        when {
            state.device != null -> Text(
                tr("Su un dispositivo Google Cast i brani passano senza AutoMix né dissolvenze, senza equalizzatore, karaoke e volume uniforme, e a velocità normale."),
                color = palette.secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = note,
            )
            state.devices.isNotEmpty() -> Unit
            searched -> Text(
                tr("Nessun dispositivo Google Cast trovato: dev'essere acceso e sulla tua stessa rete."),
                color = palette.secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = note,
            )
            else -> Row(note, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), color = palette.secondary, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(tr("Cerco dispositivi Google Cast…"), color = palette.secondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun Place(icon: ImageVector, name: String, on: Boolean, busy: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val ink = if (on) palette.accent else palette.text
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (on) palette.accent else palette.secondary)
        Spacer(Modifier.width(14.dp))
        Text(name, color = ink, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = palette.accent, strokeWidth = 2.dp)
        if (on) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = palette.accent)
    }
}
