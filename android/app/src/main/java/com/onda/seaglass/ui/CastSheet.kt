package com.onda.seaglass.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Tablet
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.cast.GoogleCast
import com.onda.seaglass.core.tr
import kotlinx.coroutines.delay

/** From Android 17 an app asks before it reaches the devices of the network it's on. */
private const val LOCAL_NETWORK = Manifest.permission.ACCESS_LOCAL_NETWORK

private fun mayLook(context: Context): Boolean =
    Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

/** "Ascolta su": this phone, the Google Cast devices nearby (looked for only while it's open) and Android's own outputs. */
@Composable
internal fun CastSheet(output: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by GoogleCast.state.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(mayLook(context)) }
    var searched by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(LOCAL_NETWORK) }
    // (Looked for even without the permission: Google's own services may find them.)
    DisposableEffect(allowed) {
        GoogleCast.look(context, true)
        onDispose { GoogleCast.look(context, false) }
    }
    LaunchedEffect(allowed) {
        searched = false
        delay(8_000)
        searched = true
    }
    RoomSheet(onDismiss) {
        CastList(
            state, output, allowed, searched,
            onHere = {
                GoogleCast.disconnect()
                onDismiss()
            },
            onPlace = GoogleCast::connect, onVolume = GoogleCast::setVolume,
            onOutputs = {
                onDismiss()
                showOutputSwitcher(context)
            },
        )
    }
}

/**
 * The list itself. [output]: the headphones or speaker this phone plays on, if any; [searched]: whoever had to answer had
 * the time to.
 */
@Composable
internal fun CastList(
    state: GoogleCast.State, output: String?, allowed: Boolean, searched: Boolean, onHere: () -> Unit = {}, onPlace: (GoogleCast.Place) -> Unit = {},
    onVolume: (Double) -> Unit = {}, onOutputs: () -> Unit = {},
) {
    val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 20.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(tr("Ascolta su"), style = SectionTitle)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.copy(alpha = 0.07f)).padding(vertical = 6.dp)) {
            PlaceRow(
                if (tablet) Icons.Rounded.Tablet else Icons.Rounded.Smartphone, tr("Questo dispositivo"), output.takeIf { state.place == null },
                on = state.place == null && state.connecting == null, onClick = onHere,
            )
            for (place in state.places) {
                val icon = when (place.kind) {
                    GoogleCast.Kind.SCREEN -> Icons.Rounded.Tv
                    GoogleCast.Kind.SPEAKER -> Icons.Rounded.Speaker
                    GoogleCast.Kind.GROUP -> Icons.Rounded.SpeakerGroup
                }
                PlaceRow(
                    icon, place.name, null, on = place.id == state.place?.id && state.connecting == null, busy = place.id == state.connecting?.id,
                ) { onPlace(place) }
            }
            PlaceRow(Icons.Rounded.Headphones, tr("Cuffie, altoparlanti e altre uscite"), null, on = null, onClick = onOutputs)
        }
        val volume = state.volume
        if (state.place != null && volume != null && !state.place.volumeFixed) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = Secondary, modifier = Modifier.size(22.dp))
                val label = tr("Volume")
                Slider(
                    volume.toFloat(), { onVolume(it.toDouble()) }, Modifier.weight(1f).semantics { contentDescription = label },
                    colors = SliderDefaults.colors(thumbColor = LocalAccent.current, activeTrackColor = LocalAccent.current, inactiveTrackColor = Ink.copy(alpha = 0.2f)),
                )
            }
        }
        when {
            state.place != null -> Note(tr("Su un dispositivo Google Cast i brani passano senza AutoMix né dissolvenze, senza equalizzatore, karaoke e volume uniforme, e a velocità normale."))
            state.places.isNotEmpty() -> Unit
            searched -> Note(
                tr("Nessun dispositivo Google Cast trovato: dev'essere acceso e sulla tua stessa rete.") +
                    if (allowed) "" else " " + tr("Per trovarli Android chiede il permesso di accedere ai dispositivi della tua rete."),
            )
            else -> Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Secondary, strokeWidth = 2.dp)
                Text(tr("Cerco dispositivi Google Cast…"), color = Secondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(horizontal = 4.dp), color = Secondary, fontSize = 13.sp, lineHeight = 17.sp)

/** [on]: whether it's where the music is heard; null: not a place, something to open. */
@Composable
private fun PlaceRow(icon: ImageVector, name: String, detail: String?, on: Boolean?, busy: Boolean = false, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {
                role = if (on == null) Role.Button else Role.RadioButton
                if (on != null) selected = on
            },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (on == true) accent else Secondary)
        Column(Modifier.weight(1f)) {
            Text(name, color = if (on == true) accent else Ink, fontSize = 16.sp, fontWeight = if (on == true) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = accent, strokeWidth = 2.dp)
        if (on == true) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = accent)
    }
}
