package com.onda.seaglass.ui

import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.cast.GoogleCast
import com.onda.seaglass.core.tr
import com.onda.seaglass.playback.SoundSettings

/**
 * Where the sound goes, as the classic player's output button on the iPhone (and Spotify's devices button): the list with
 * the Google Cast devices ([CastSheet]; without Google Play services the system's own output switcher), and beside it in
 * the accent the name of the device, headphones or speaker the music plays on (nothing when it's the phone's own).
 * [showName] false: the symbol alone.
 */
@Composable
fun OutputButton(showName: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val route by SoundSettings.route.collectAsStateWithLifecycle()
    // A device chosen in the switcher among those already connected is read when the app comes back.
    LifecycleResumeEffect(Unit) {
        SoundSettings.refreshRoute()
        onPauseOrDispose { }
    }
    val output = route.output
    val accent = LocalAccent.current
    val there = GoogleCast.state.collectAsStateWithLifecycle().value.place
    val here = output?.let { if (it.wired || it.name.isEmpty()) tr("Cuffie") else it.name }
    val name = there?.name ?: here
    var open by remember { mutableStateOf(false) }
    if (open) CastSheet(here) { open = false }
    val label = tr("Dispositivo di uscita")
    Row(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable { if (GoogleCast.isAvailable(context)) open = true else showOutputSwitcher(context) }
            .semantics(mergeDescendants = true) { contentDescription = if (name != null) "$label, $name" else label }
            .padding(end = if (showName && name != null) 10.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(
                when {
                    there != null -> Icons.Rounded.CastConnected
                    output == null -> Icons.Rounded.Devices
                    output.headphones -> Icons.Rounded.Headphones
                    else -> Icons.Rounded.Speaker
                },
                null, tint = if (name == null) Ink else accent, modifier = Modifier.size(22.dp),
            )
        }
        if (showName && name != null) {
            Text(name, color = accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The system's output switcher: its own call from Android 14; before, the system's media output dialog
 * (Android 12 and 13) or panel (Android 10 and 11), as the system's media controls open it; and the
 * Bluetooth settings where none of these is there.
 */
fun showOutputSwitcher(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.getOrDefault(false)
    ) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dialog = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG")
            .setPackage("com.android.systemui")
            .putExtra("package_name", context.packageName)
        if (runCatching { context.sendBroadcast(dialog) }.isSuccess) return
    }
    val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
        .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(panel) }.isSuccess) return
    runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
