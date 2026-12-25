package com.onda.seaglass.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onda.seaglass.core.Sharing
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Verse
import com.onda.seaglass.model.Track
import com.onda.seaglass.ui.CoverColors
import com.onda.seaglass.ui.Hoverable
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.PillButton
import com.onda.seaglass.ui.RemoteImage
import com.onda.seaglass.ui.mixBlack
import com.onda.seaglass.ui.title
import com.onda.seaglass.ui.titleWeight
import kotlin.math.max

/**
 * "Condividi una strofa": click a few lines in a row ([Verse]), then the picture of them on the cover's colour,
 * to save or to copy. Made on the computer; nothing leaves it until the listener shares it.
 */
@Composable
internal fun VerseDialog(track: Track, lines: List<String>, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val tint by produceState<Color?>(CoverColors.cached(track.resized(226)), track.videoId) { value = CoverColors.of(track.resized(226)) }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(24.dp).width(480.dp).heightIn(max = 760.dp).fillMaxHeight().clip(RoundedCornerShape(palette.style.corner(14.dp, 26.dp)))
                .background(palette.card.compositeOver(if (palette.dark) Color(0xFF15151B) else Color.White)),
        ) { VersePicker(track, lines, tint, onDismiss) }
    }
}

/** What the dialog holds: the lines to pick from, then the picture. */
@Composable
internal fun ColumnScope.VersePicker(track: Track, lines: List<String>, tint: Color?, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    var verse by remember(lines) { mutableStateOf<IntRange?>(null) }
    var drawn by remember(lines) { mutableStateOf(false) }
    val picked = verse?.let { Verse.text(it, lines) }.orEmpty()
    Row(Modifier.padding(start = 24.dp, end = 12.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Condividi una strofa"), color = palette.text, fontSize = 22.sp, fontWeight = palette.titleWeight)
            Text(
                if (drawn) tr("L'immagine resta sul dispositivo finché non scegli tu di condividerla o salvarla.") else tr("Scegli le righe da mettere nell'immagine: fino a %lld di seguito.", Verse.MOST_LINES),
                color = palette.secondary, fontSize = 13.sp, lineHeight = 17.sp,
            )
        }
        IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, tr("Chiudi"), tint = palette.text) }
    }
    if (drawn) {
        val layer = rememberGraphicsLayer()
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            SharedStory(layer, Modifier.fillMaxHeight()) { VerseStory(track, picked, tint ?: Color(0xFF3A6F7C)) }
        }
        Column(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SharedStoryButtons(layer, "Seaglass ${track.title.filter { it.isLetterOrDigit() || it == ' ' }.take(40).trim()}.png")
            PillButton(tr("Scegli altre righe"), Icons.Rounded.FormatQuote) { drawn = false }
        }
    } else {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
            itemsIndexed(lines) { index, line ->
                if (line.isBlank()) {
                    Spacer(Modifier.size(16.dp))
                } else {
                    val on = verse?.let { index in it } == true
                    Hoverable { hovered ->
                        Text(
                            line, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) palette.text else palette.secondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (on) palette.accent.copy(alpha = 0.28f) else if (hovered) palette.cardHover else Color.Transparent)
                                .clickable { verse = Verse.toggled(verse, index, lines) }
                                .semantics { selected = on }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp)) {
            PillButton(if (picked.isEmpty()) tr("Scegli almeno una riga") else tr("Crea l'immagine"), Icons.Rounded.Image, prominent = picked.isNotEmpty()) { if (picked.isNotEmpty()) drawn = true }
        }
    }
}

/** The picture: the song on top, the lines as large as they fit, Seaglass's name at the foot. The same in every style. */
@Composable
internal fun VerseStory(track: Track, lines: List<String>, tint: Color) {
    fun style(size: TextUnit, weight: FontWeight, alpha: Float = 1f) =
        TextStyle(fontFamily = FontFamily.Default, fontSize = size, lineHeight = size * 1.25f, fontWeight = weight, color = Color.White.copy(alpha = alpha))
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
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
            RemoteImage(track.resized(400), Modifier.size(64.dp), RoundedCornerShape(10.dp))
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
