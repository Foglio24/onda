package com.onda.seaglass.ui.pages

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HeartBroken
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.SmartCollections
import com.onda.seaglass.model.Track
import com.onda.seaglass.ui.EmptyState
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.PlayShuffleButtons
import com.onda.seaglass.ui.TrackList
import com.onda.seaglass.ui.titleWeight
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The library's smart collections that Windows adds to its own Scaricati and Cronologia, as on the
 * iPhone: lists that update by themselves from what this computer keeps, never stored or synced.
 */
enum class SmartCollection(val key: String, val icon: ImageVector, val tint: Color) {
    RECENT("recent", Icons.Rounded.Schedule, Color(0xFF5856D6)),
    FORGOTTEN("forgotten", Icons.Rounded.HeartBroken, Color(0xFFFF3B30));

    val title: String
        get() = when (this) {
            RECENT -> tr("Ascoltati di recente")
            FORGOTTEN -> tr("Preferiti che ascolti poco")
        }

    fun tracks(liked: List<Track>, history: List<Track>, events: List<com.onda.seaglass.data.ListenEvent>): List<Track> = when (this) {
        RECENT -> SmartCollections.recent(history)
        FORGOTTEN -> SmartCollections.forgottenFavourites(liked, events, history).tracks
    }

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: RECENT
    }
}

internal fun longDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(L10n.locale))

/** One smart collection: its rule in words, then its songs. */
@Composable
fun SmartCollectionPage(key: String) {
    val kind = SmartCollection.of(key)
    val palette = LocalPalette.current
    val liked by Library.liked.collectAsState()
    val history by Library.history.collectAsState()
    val events by ListeningLog.events.collectAsState()
    val tracks = remember(kind, liked, history, events) { kind.tracks(liked, history, events) }
    val rule = when (kind) {
        SmartCollection.RECENT -> tr("Gli ultimi %lld brani che hai avviato, dal più recente, presi dalla cronologia.", SmartCollections.RECENT_LIMIT)
        SmartCollection.FORGOTTEN -> SmartCollections.forgottenFavourites(liked, events, history).since?.let { since ->
            tr("Preferiti con al massimo un ascolto di almeno 30 secondi dal %@: da quel giorno Seaglass registra gli ascolti su questo dispositivo.", longDate(since))
        } ?: tr("Su questo dispositivo non ci sono ancora ascolti registrati: compaiono i preferiti che non sono nella cronologia.")
    }
    Page {
        Text(kind.title, fontSize = 34.sp, fontWeight = palette.titleWeight, color = palette.text, modifier = Modifier.padding(bottom = 6.dp))
        Text(rule, fontSize = 13.sp, color = palette.secondary, modifier = Modifier.padding(bottom = 14.dp).widthIn(max = 640.dp))
        if (tracks.isEmpty()) {
            val (title, detail) = when (kind) {
                SmartCollection.RECENT -> tr("Ancora nessun ascolto") to tr("Qui compaiono gli ultimi %lld brani che avvii, dal più recente.", SmartCollections.RECENT_LIMIT)
                SmartCollection.FORGOTTEN -> if (liked.isEmpty()) {
                    tr("Nessun preferito") to tr("Metti il cuore ai brani: quelli che ascolti poco compariranno qui.")
                } else {
                    tr("Ascolti spesso tutti i tuoi preferiti") to tr("Nessun preferito rientra nella regola qui sopra.")
                }
            }
            EmptyState(kind.icon, title, detail)
        } else {
            Row(Modifier.padding(bottom = 12.dp)) { PlayShuffleButtons(tracks, kind.title) }
            TrackList(tracks, kind.title)
        }
    }
}
