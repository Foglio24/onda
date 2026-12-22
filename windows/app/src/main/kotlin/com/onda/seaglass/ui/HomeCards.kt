package com.onda.seaglass.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.DailyMix
import com.onda.seaglass.model.Track

// The pieces of the Home, as the iPhone's and the Mac's (`HomeCards.swift`, `MacHome.swift`): the day's mix as
// a big card, covers with their name under them, the moods as capsules.

/** The first of the mix's songs that has a cover. */
val DailyMix.coverUrl: String? get() = covers.firstNotNullOfOrNull { it.largeArtwork }

/** The day's mix in Seaglass's style: its cover across the card, with the name and play on a bar of glass. */
@Composable
fun MixHeroCard(mix: DailyMix, busy: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(34.dp)
    // Two of them stand side by side in a wide window: only the first is the day's.
    val description = if (mix.number <= 1) tr("Il tuo mix di oggi") else tr("Mix %lld", mix.number)
    Hoverable(modifier) { hovered ->
        Box(
            Modifier.fillMaxWidth().shadow(if (hovered) 26.dp else 16.dp, shape).height(252.dp).clip(shape)
                // No cover (or still loading): the theme's colour, not a grey card.
                .background(Brush.linearGradient(listOf(mix(palette.accent, Color.White, 0.15f), mixBlack(palette.accent, 0.55f))))
                .clickable(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = description },
        ) {
            if (mix.coverUrl != null) RemoteImage(mix.coverUrl, Modifier.fillMaxSize())
            Row(
                Modifier.align(Alignment.BottomCenter).padding(9.dp).fillMaxWidth()
                    .pageGlass(RoundedCornerShape(25.dp), if (palette.dark) Color(0xFF16161C).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.82f))
                    .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(description, color = palette.text.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("%@ e simili", mix.artist), color = palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PlayDisc(50.dp, busy)
            }
        }
    }
}

/** A round play button in the text's colour (or [white] whatever the mode, on a card with colours of its own). */
@Composable
fun PlayDisc(size: Dp, busy: Boolean = false, white: Boolean = false, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val symbol = if (white || palette.dark) Color.Black else Color.White
    Box(modifier.size(size).clip(CircleShape).background(if (white) Color.White else palette.text), contentAlignment = Alignment.Center) {
        if (busy) CircularProgressIndicator(Modifier.size(size * 0.46f), color = symbol, strokeWidth = 2.5.dp)
        else Icon(Icons.Rounded.PlayArrow, null, Modifier.size(size * 0.62f), tint = symbol)
    }
}

/**
 * The day's mix in Classico: the cover on the left, on a panel of its colour its name, the songs it starts
 * from, "save as a playlist" and play.
 */
@Composable
fun ClassicMixCard(mix: DailyMix, busy: Boolean, saved: Boolean, modifier: Modifier = Modifier, onSave: () -> Unit, onPlay: () -> Unit) {
    val palette = LocalPalette.current
    val panel = mixBlack(rememberCoverTone(mix.coverUrl)?.tint ?: Color(0.3f, 0.3f, 0.3f), 0.5f)
    BoxWithConstraints(modifier) {
        // In a narrow page the cover gives room to the words.
        val side = if (maxWidth < 420.dp) 110.dp else 168.dp
        Row(
            // As tall as its text when that is large, with the cover filling its side.
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(panel).clickable(onClick = onPlay).height(IntrinsicSize.Min).heightIn(min = 168.dp),
        ) {
            Box(Modifier.width(side).fillMaxHeight().heightIn(min = 168.dp)) { RemoteImage(mix.coverUrl, Modifier.matchParentSize()) }
            Column(Modifier.weight(1f).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(tr("%@ e simili", mix.artist), color = Color.White, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    mix.covers.take(4).joinToString(", ") { it.title }, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, lineHeight = 17.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val label = tr(if (saved) "Salvato" else "Salva come playlist")
                    Named(label) {
                        Box(Modifier.size(40.dp).clip(CircleShape).clickable(enabled = !saved && !busy, onClick = onSave), contentAlignment = Alignment.Center) {
                            Icon(
                                if (saved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, label, Modifier.size(27.dp),
                                tint = if (saved) palette.accent else Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    val play = tr("Riproduci")
                    PlayDisc(44.dp, busy, white = true, Modifier.clip(CircleShape).clickable(onClick = onPlay).semantics { contentDescription = play })
                }
            }
        }
    }
}

/** One of the day's other mixes, as the Mac's: the cover, and its name on a band of the cover's own colours. */
@Composable
fun MixPickCard(mix: DailyMix, busy: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val width = 210.dp
    val tone = rememberCoverTone(mix.coverUrl)
    val shape = coverShape(20.dp)
    Column(Modifier.width(width)) {
        Text(tr("Mix %lld", mix.number), color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
        Hoverable { hovered ->
            Column(Modifier.shadow(if (hovered) 14.dp else 6.dp, shape).clip(shape).clickable(onClick = onClick)) {
                Box(Modifier.size(width)) {
                    RemoteImage(mix.coverUrl, Modifier.fillMaxSize())
                    if (busy || hovered) HoverPlay(busy, Modifier.align(Alignment.BottomStart).padding(10.dp))
                }
                Box(Modifier.width(width).height(64.dp).background(mixBlack(tone?.tint ?: Color(0xFF50505A), 0.55f))) {
                    if (tone != null) {
                        // The bottom of the cover, blurred and darkened.
                        Canvas(Modifier.matchParentSize()) {
                            val side = tone.backdrop.width
                            val band = side / 3
                            drawImage(
                                tone.backdrop, srcOffset = IntOffset(0, side - band), srcSize = IntSize(side, band),
                                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                            )
                            drawRect(Color.Black.copy(alpha = 0.4f))
                        }
                    }
                    Text(tr("%@ e simili", mix.artist), color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(12.dp))
                }
            }
        }
    }
}

/** The round play button on a cover under the pointer (a spinner while it starts). */
@Composable
fun HoverPlay(busy: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val fill = if (palette.style.isFlat) palette.accent else Color.Black.copy(alpha = 0.55f)
    val symbol = if (palette.style.isFlat) palette.onAccent else Color.White
    Box(modifier.size(40.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = symbol, strokeWidth = 2.5.dp)
        else Icon(Icons.Rounded.PlayArrow, null, Modifier.size(24.dp), tint = symbol)
    }
}

/** The covers of a playlist: four of them in a square, or the first when there are fewer. */
@Composable
fun PlaylistArtwork(tracks: List<Track>, modifier: Modifier = Modifier, large: Boolean = true) {
    val covers = tracks.asSequence().mapNotNull { it.resized(if (large) 400 else 120) }.distinct().take(4).toList()
    if (covers.size < 4) {
        RemoteImage(covers.firstOrNull(), modifier)
        return
    }
    Column(modifier) {
        for (row in covers.chunked(2)) Row(Modifier.weight(1f)) { for (cover in row) RemoteImage(cover, Modifier.weight(1f).fillMaxHeight()) }
    }
}

/** A coloured tile with a symbol, for what has no cover of its own. */
@Composable
fun SymbolArtwork(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, modifier: Modifier = Modifier, symbol: Dp = 64.dp) {
    Box(modifier.background(Brush.linearGradient(listOf(mix(tint, Color.White, 0.12f), mixBlack(tint, 0.4f)))), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(symbol), tint = Color.White)
    }
}

/** A cover with its name and a line under it, in rows and grids: [width] wide, or as its column when null. */
@Composable
fun CoverCard(
    title: String, subtitle: String?, modifier: Modifier = Modifier, width: Dp? = 180.dp, plays: Boolean = false, busy: Boolean = false,
    onClick: () -> Unit, artwork: @Composable (Modifier) -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(if (palette.style.isFlat) palette.style.cover(8.dp) else 24.dp)
    Hoverable(if (width != null) modifier.width(width) else modifier) { hovered ->
        // No ripple: it would be a rectangle behind a round cover. The cover lifts under the pointer instead.
        Column(Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).shadow(if (hovered) 12.dp else 5.dp, shape).clip(shape)) {
                artwork(Modifier.fillMaxSize())
                if (busy || (plays && hovered)) HoverPlay(busy, Modifier.align(Alignment.BottomStart).padding(10.dp))
            }
            Text(title, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 9.dp))
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A capsule of glass with a word on it: a mood on the Home, a filter in the library (solid when chosen). */
@Composable
fun GlassChip(title: String, chosen: Boolean = false, busy: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Hoverable { hovered ->
        val look = if (chosen) Modifier.clip(CircleShape).background(palette.text) else Modifier.pageGlass()
        Box(
            look.background(palette.text.copy(alpha = if (hovered && !chosen) 0.1f else 0f)).clickable(onClick = onClick)
                .semantics { selected = chosen }.padding(horizontal = 17.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            val color = if (chosen) (if (palette.dark) Color.Black else Color.White) else palette.text
            // The word keeps its room while it's busy, so the row doesn't move.
            Text(title, color = color.copy(alpha = if (busy) 0f else 1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = color, strokeWidth = 2.dp)
        }
    }
}
