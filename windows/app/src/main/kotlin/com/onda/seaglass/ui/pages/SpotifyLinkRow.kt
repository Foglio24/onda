package com.onda.seaglass.ui.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.tr
import com.onda.seaglass.spotify.SpotifyLink
import com.onda.seaglass.spotify.SpotifySync
import com.onda.seaglass.ui.LocalPalette

/** On the page of a playlist that follows one on Spotify: when it was last updated, or why it wasn't, and "Sincronizza ora", as on the iPhone. */
@Composable
internal fun SpotifyLinkRow(playlistId: String, link: SpotifyLink) {
    val palette = LocalPalette.current
    val current by SpotifySync.current.collectAsState()
    val last = link.lastSync
    val detail = when {
        current == playlistId -> tr("Sincronizzazione in corso…")
        link.lastError != null -> link.lastError
        last == null -> tr("Non ancora sincronizzata")
        else -> tr("Aggiornata %@", dateTime(last * 1000))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Sync, null, Modifier.size(22.dp), tint = Color(0xFF1DB954))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(tr("Sincronizzata con Spotify"), color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = if (link.lastError == null || current == playlistId) palette.secondary else Color(0xFFFF9F0A), fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (current == playlistId) {
            CircularProgressIndicator(Modifier.padding(end = 12.dp).size(18.dp), color = palette.accent, strokeWidth = 2.dp)
        } else {
            TextButton(onClick = { SpotifySync.syncNow(playlistId) }, enabled = current == null) { Text(tr("Sincronizza ora")) }
        }
    }
}
