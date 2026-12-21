package com.onda.seaglass.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.SongDetails
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration

/** The songs whose "Informazioni sul brano" were opened, by video ID: the route carries only the ID. */
object SongInfo {
    private val tracks = HashMap<String, Track>()

    fun open(app: AppActions, track: Track) {
        tracks[track.videoId] = track
        app.open("song/${track.videoId}")
    }

    fun track(videoId: String): Track? = tracks[videoId]
}

/**
 * "Informazioni sul brano", as on the iPhone (SongInfoView): the song's album, release date, label, copyright
 * and credits from what the label sent to YouTube Music (see [SongDetails]), and the audio part about this
 * phone.
 */
@Composable
fun SongInfoScreen(videoId: String) {
    val app = LocalApp.current
    val context = LocalContext.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val track = remember(videoId) { SongInfo.track(videoId) }
    var details by remember(videoId) { mutableStateOf<SongDetails?>(null) }
    var loading by remember(videoId) { mutableStateOf(true) }
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    val normalize by Prefs.normalizeVolume.flow.collectAsStateWithLifecycle()
    LaunchedEffect(videoId) {
        details = runCatching { SongDetails.load(videoId) }.getOrNull()
        loading = false
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top + 52.dp, bottom = LocalBottomPadding.current + 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { ScreenTitle(tr("Informazioni sul brano")) }
            if (track != null) item { Header(track) }
            val info = details
            item {
                Group(tr("Brano")) {
                    var first = true
                    @Composable
                    fun row(title: String, value: String, onClick: () -> Unit = {}) {
                        if (!first) Divider()
                        first = false
                        ValueRow(title, value, onClick = onClick)
                    }
                    if (track != null && track.primaryArtist.isNotEmpty()) {
                        row(tr("Artista"), track.artist) { track.artistId?.let { app.open("artist/$it") } }
                    }
                    (track?.album ?: info?.album)?.let { album ->
                        // The same word in every language, as on the iPhone.
                        row("Album", album) { track?.albumId?.let { app.open("album/$it") } }
                    }
                    val released = info?.releaseDate
                    val published = info?.published
                    when {
                        released != null -> row(tr("Uscita"), SongDetails.format(released))
                        published != null -> row(tr("Su YouTube dal"), SongDetails.format(published))
                    }
                    (track?.duration ?: info?.length)?.let { row(tr("Durata"), formatDuration(it)) }
                    info?.views?.let { row(tr("Riproduzioni su YouTube"), java.text.NumberFormat.getIntegerInstance(L10n.locale).format(it)) }
                    if (loading) {
                        Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = LocalAccent.current)
                        }
                    }
                }
            }
            if (info != null && (info.label != null || info.copyright != null)) {
                item {
                    Group(tr("Etichetta")) {
                        info.label?.let { ValueRow(tr("Distribuito da"), it) {} }
                        info.copyright?.let {
                            if (info.label != null) Divider()
                            Text(it, color = Secondary, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
                        }
                    }
                }
            }
            if (info != null && info.credits.isNotEmpty()) {
                item {
                    Group(tr("Crediti")) {
                        info.credits.forEachIndexed { index, (role, names) ->
                            if (index > 0) Divider()
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                Text(SongDetails.roleTitle(role), color = Secondary, fontSize = 13.sp)
                                Text(names.joinToString(", "), fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
            val download = downloads[videoId]?.takeIf { it.isComplete && it.bytes > 0 }
            val loudness = info?.loudness
            if (download != null || loudness != null) {
                item {
                    Group(tr("Audio"), footer = loudness?.let { loudnessNote(it, normalize) }) {
                        download?.let { ValueRow(tr("Scaricato"), android.text.format.Formatter.formatShortFileSize(context, it.bytes)) {} }
                        loudness?.let {
                            if (download != null) Divider()
                            ValueRow(tr("Volume originale"), String.format(L10n.locale, "%+.1f dB", it)) {}
                        }
                    }
                }
            }
            info?.description?.let { text ->
                item {
                    Group(tr("Descrizione")) {
                        Text(text, color = Secondary, fontSize = 14.sp, maxLines = 14, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(16.dp))
                    }
                }
            }
            if (track != null) {
                item {
                    Group {
                        ValueRow(tr("Apri in YouTube Music"), "", tint = LocalAccent.current) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(track.shareUrl))) }
                        }
                        Divider()
                        ValueRow(tr("Condividi"), "", tint = LocalAccent.current) {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, "${track.title} – ${track.artist}\n${track.shareUrl}")
                            runCatching { context.startActivity(Intent.createChooser(send, tr("Condividi"))) }
                        }
                    }
                }
            }
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

@Composable
private fun Header(track: Track) {
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(styleCorner(14.dp, 22.dp))).background(groupColor()).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track.mediumArtwork, Modifier.size(72.dp), RoundedCornerShape(coverCorner(12.dp)))
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(track.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What "Volume uniforme" does with this song, as on the iPhone. */
private fun loudnessNote(decibels: Double, normalizes: Boolean): String {
    // At the level chosen in "Livello del volume".
    val lowering = com.onda.seaglass.data.Prefs.volumeLevel.value.lowering(decibels)
    return when {
        !normalizes -> tr("Rispetto al livello di riferimento di YouTube (-14 LUFS).")
        lowering <= 0.1 -> tr("Rispetto al livello di riferimento di YouTube (-14 LUFS): Volume uniforme lo lascia com'è.")
        else -> tr(
            "Rispetto al livello di riferimento di YouTube (-14 LUFS): Volume uniforme lo abbassa di %@ dB.",
            String.format(L10n.locale, "%.1f", lowering),
        )
    }
}
