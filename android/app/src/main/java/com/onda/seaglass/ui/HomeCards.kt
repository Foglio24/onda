package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.DailyMix
import com.onda.seaglass.playback.PlayerController

// The pieces of the Home in Seaglass's style and in Classico, as on the iPhone (`HomeCards.swift`): the day's
// mix as a big card, covers with their name under them, the moods as capsules. Onda's are in HomeScreen.kt.

/** The first of the mix's songs that has a cover (an imported one can be without). */
val DailyMix.coverUrl: String? get() = covers.firstNotNullOfOrNull { it.largeArtwork }

/** The day's mix in Seaglass's style: its cover across the page, with the name and play on a bar of glass. */
@Composable
fun MixHeroCard(mix: DailyMix, busy: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(34.dp)
    val description = tr("Il tuo mix di oggi")
    Box(
        modifier
            .fillMaxWidth()
            .pressable(onClick = onClick)
            .shadow(20.dp, shape)
            .height(252.dp)
            .clip(shape)
            // No cover (or still loading): the theme's colour, not a grey card.
            .background(Brush.linearGradient(listOf(mix(palette.accent, Color.White, 0.15f), mixBlack(palette.accent, 0.55f))))
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        AsyncImage(mix.coverUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        // Glass can't refract a cover on the same page: the page's colour, see-through, over it.
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(9.dp)
                .fillMaxWidth()
                .pageGlass(
                    RoundedCornerShape(25.dp),
                    if (palette.dark) Color(0xFF16161C).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.82f),
                )
                .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(description, color = Ink.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("%@ e simili", mix.artist), fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PlayDisc(50.dp, busy)
        }
    }
}

/** A round play button in the text's colour (or [white] whatever the mode, on a card with colours of its own). */
@Composable
fun PlayDisc(size: Dp = 44.dp, busy: Boolean = false, white: Boolean = false, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val fill = if (white) Color.White else palette.text
    val symbol = if (white || palette.dark) Color.Black else Color.White
    Box(modifier.size(size).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
        if (busy) CircularProgressIndicator(Modifier.size(size * 0.46f), color = symbol, strokeWidth = 2.5.dp)
        else Icon(Icons.Rounded.PlayArrow, null, tint = symbol, modifier = Modifier.size(size * 0.62f))
    }
}

/**
 * The day's mix in Classico: the cover on the left, on a panel of its colour its name, the songs it starts
 * from, "save as a playlist" and play.
 */
@Composable
fun ClassicMixCard(mix: DailyMix, busy: Boolean, saved: Boolean, modifier: Modifier = Modifier, onSave: () -> Unit, onPlay: () -> Unit) {
    val tone = rememberCoverTone(mix.coverUrl)
    val panel = mixBlack(tone?.tint ?: Color(0.3f, 0.3f, 0.3f), 0.5f)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(panel)
            .clickable(onClick = onPlay)
            // As tall as its text when that is large, with the cover filling its side.
            .height(IntrinsicSize.Min)
            .heightIn(min = 158.dp),
    ) {
        Box(Modifier.width(158.dp).fillMaxHeight().heightIn(min = 158.dp).background(LocalPalette.current.elevated)) {
            AsyncImage(mix.coverUrl, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                tr("%@ e simili", mix.artist), color = Color.White, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                mix.covers.take(4).joinToString(", ") { it.title }, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, lineHeight = 17.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.offset(x = (-10).dp).size(44.dp).clip(CircleShape).clickable(enabled = !saved && !busy, onClick = onSave),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (saved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, tr(if (saved) "Salvato" else "Salva come playlist"),
                        tint = if (saved) LocalPalette.current.accent else Color.White.copy(alpha = 0.85f), modifier = Modifier.size(27.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                val play = tr("Riproduci")
                PlayDisc(44.dp, busy, white = true, Modifier.clip(CircleShape).clickable(onClick = onPlay).semantics { contentDescription = play })
            }
        }
    }
}

/**
 * A cover with its name and a line under it, in Seaglass's rows and grids: as wide as [width], or as its
 * column when there is none. [overlay] draws over the cover.
 */
@Composable
fun CoverCard(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    width: Dp? = 148.dp,
    busy: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
    artwork: @Composable (Modifier) -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column(if (width != null) modifier.width(width) else modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).shadow(10.dp, shape).clip(shape), contentAlignment = Alignment.Center) {
            artwork(Modifier.fillMaxSize())
            overlay()
            if (busy) BusyDisc()
        }
        Spacer(Modifier.height(9.dp))
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The song to carry on with, first of the Home's covers in Seaglass's style: play on the cover, and how far
 * it had got along its bottom.
 */
@Composable
fun ResumeCoverCard(point: PlayerController.ResumePoint, onClick: () -> Unit) {
    val track = point.track ?: return
    val description = tr("Riprendi %@", track.title)
    CoverCard(
        track.title, track.artist, Modifier.pressable(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = description },
        overlay = {
            PlayDisc(48.dp, white = true)
            val length = track.duration ?: 0.0
            if (length > 0) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.35f)),
                ) {
                    Box(Modifier.fillMaxWidth((point.positionMs / 1000.0 / length).toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(Color.White))
                }
            }
        },
    ) { Artwork(track.largeArtwork, it, RoundedCornerShape(0.dp)) }
}

/** A capsule of glass with a word on it: a mood on the Home, a filter in the library (solid when chosen). */
@Composable
fun GlassChip(title: String, chosen: Boolean = false, busy: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val look = if (chosen) Modifier.clip(CircleShape).background(palette.text) else Modifier.pageGlass()
    Box(
        look.clickable(onClick = onClick).semantics { selected = chosen }.padding(horizontal = 17.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val color = if (chosen) (if (palette.dark) Color.Black else Color.White) else palette.text
        // The word keeps its room while it's busy, so the row doesn't move.
        Text(title, color = color.copy(alpha = if (busy) 0f else 1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = color, strokeWidth = 2.dp)
    }
}

/** A spinner on a dark disc, over the cover of what is loading. */
@Composable
fun BusyDisc(modifier: Modifier = Modifier, size: Dp = 56.dp) {
    Box(modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(size * 0.5f), color = Color.White, strokeWidth = 3.dp)
    }
}
