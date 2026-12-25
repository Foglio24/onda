package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.Sharing
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Verse
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** The sheet, when [lyrics] asks for it: of the song it was opened for, also once the next one plays. */
@Composable
internal fun VerseSharing(track: Track, lyrics: PlayerLyrics) {
    var verses by remember { mutableStateOf<Pair<Track, List<String>>?>(null) }
    LaunchedEffect(lyrics, lyrics.sharing) {
        if (lyrics.sharing) {
            verses = track to lyrics.lines
            lyrics.sharing = false
        }
    }
    verses?.let { (song, lines) -> VerseSheet(song, lines) { verses = null } }
}

/**
 * "Condividi una strofa": tap a few lines in a row ([Verse]), then the picture of them on the cover's colour,
 * to share or to keep. Made on the phone; nothing leaves it until the listener shares it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VerseSheet(track: Track, lines: List<String>, onDismiss: () -> Unit) {
    // The colour of its own cover, not of the next song's.
    val tint by produceState(PlayerController.artworkColor.value, track.videoId) {
        if (value == null) value = PlayerController.artworkColor.filterNotNull().first()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DialogColor.copy(alpha = 0.97f), dragHandle = null,
    ) {
        Column(Modifier.fillMaxHeight(0.92f).windowInsetsPadding(WindowInsets.navigationBars)) { VersePicker(track, lines, tint, onDismiss) }
    }
}

/** What the sheet holds: the lines to pick from, then the picture. */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.VersePicker(track: Track, lines: List<String>, tint: Color?, onDismiss: () -> Unit) {
    var verse by remember(lines) { mutableStateOf<IntRange?>(null) }
    var drawn by remember(lines) { mutableStateOf(false) }
    val picked = verse?.let { Verse.text(it, lines) }.orEmpty()
    Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Condividi una strofa"), Modifier.semantics { heading() }, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                if (drawn) tr("L'immagine resta sul dispositivo finché non scegli tu di condividerla o salvarla.") else tr("Tocca le righe da mettere nell'immagine: fino a %lld di seguito.", Verse.MOST_LINES),
                color = Secondary, fontSize = 13.sp, lineHeight = 17.sp,
            )
        }
        IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, tr("Chiudi"), tint = Ink) }
    }
    if (drawn) {
        val layer = rememberGraphicsLayer()
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            SharedStory(layer, Modifier.fillMaxHeight()) { VerseStory(track, picked, tint ?: Color(0xFF3A6F7C)) }
        }
        SharedStoryButtons(layer, "Seaglass ${track.title.filter { it.isLetterOrDigit() || it == ' ' }.take(40).trim()}.png", tr("Condividi una strofa"), Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 20.dp))
        PillButton(tr("Scegli altre righe"), Icons.Rounded.FormatQuote, Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 20.dp, vertical = 12.dp).widthIn(max = 420.dp).fillMaxWidth()) { drawn = false }
    } else {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            itemsIndexed(lines) { index, line ->
                if (line.isBlank()) {
                    Spacer(Modifier.size(16.dp))
                } else {
                    val on = verse?.let { index in it } == true
                    Text(
                        line, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Ink else Ink.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (on) LocalAccent.current.copy(alpha = 0.28f) else Color.Transparent)
                            .clickable { verse = Verse.toggled(verse, index, lines) }
                            .semantics { selected = on }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                    )
                }
            }
        }
        PillButton(
            if (picked.isEmpty()) tr("Scegli almeno una riga") else tr("Crea l'immagine"), Icons.Rounded.Image,
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth(), filled = picked.isNotEmpty(),
        ) { if (picked.isNotEmpty()) drawn = true }
    }
}

/** The picture: the song on top, the lines as large as they fit, Seaglass's name at the foot. The same in every style. */
@Composable
internal fun VerseStory(track: Track, lines: List<String>, tint: Color) {
    fun style(size: TextUnit, weight: FontWeight, alpha: Float = 1f) =
        TextStyle(fontFamily = FontFamily.Default, fontSize = size, lineHeight = size * 1.25f, fontWeight = weight, color = Color.White.copy(alpha = alpha))
    val measurer = rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The largest letters with which every line fits in the 400 points between the song and the foot.
    val size = remember(lines) {
        val width = with(density) { 304.dp.roundToPx() }
        val room = with(density) { 400.dp.roundToPx() }
        val gap = with(density) { 14.dp.roundToPx() }
        listOf(34, 30, 27, 24, 21, 18, 16).firstOrNull { points ->
            lines.sumOf { measurer.measure(it, style(points.sp, FontWeight.ExtraBold), constraints = Constraints(maxWidth = width)).size.height + gap } <= room
        } ?: 14
    }
    Column(
        Modifier
            .requiredSize(360.dp, 640.dp)
            .background(Brush.verticalGradient(listOf(mixBlack(tint, 0.1f), mixBlack(tint, 0.62f), Color.Black)))
            .padding(28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.largeArtwork, Modifier.size(64.dp), RoundedCornerShape(10.dp))
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(track.title, style = style(17.sp, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = style(14.sp, FontWeight.Medium, 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
            lines.forEach { Text(it, style = style(size.sp, FontWeight.ExtraBold)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.GraphicEq, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Seaglass", style = style(15.sp, FontWeight.Bold))
            Spacer(Modifier.weight(1f))
            Text(Sharing.HOST, style = style(11.sp, FontWeight.Medium, 0.75f), maxLines = 1)
        }
    }
}
