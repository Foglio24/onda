package com.onda.seaglass.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.audio.isLocal
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.model.Track
import kotlin.math.max
import kotlin.math.roundToInt

// What the pages of Seaglass's and Classico's styles take from their cover, as on the iPhone and the Mac
// (`CoverPages.swift`): its colour, a blurred copy of it for the background, and the head of the page (the
// cover, the name, the buttons). Onda's pages keep their own.

// MARK: Backgrounds

/** The cover of the page showing, which colours the window in Seaglass's style (see [WindowBackground]). */
object PageCover {
    var url by mutableStateOf<String?>(null)

    /** The window is in the colours of a cover now: the glass over it takes none of its own. */
    var glowing by mutableStateOf(false)
}

/**
 * Seaglass's window in the colours of a cover: blurred across the top, fading into the page. The fade is the
 * page's own colour over the image, so it needs no layer of its own.
 */
@Composable
private fun CoverGlow(image: ImageBitmap) {
    val palette = LocalPalette.current
    val page = palette.window
    val strength = if (palette.dark) 0.6f else 0.42f
    Canvas(Modifier.fillMaxSize().background(page)) {
        val height = minOf(640.dp.toPx(), size.height)
        // Fills the band, cut at the sides or at the top and bottom, as a photo would.
        val scale = max(size.width / image.width, height / image.height)
        val width = (size.width / scale).coerceAtMost(image.width.toFloat())
        val tall = (height / scale).coerceAtMost(image.height.toFloat())
        drawImage(
            image,
            srcOffset = IntOffset(((image.width - width) / 2).toInt(), ((image.height - tall) / 2).toInt()),
            srcSize = IntSize(max(1, width.toInt()), max(1, tall.toInt())),
            dstSize = IntSize(size.width.roundToInt(), height.roundToInt()),
            alpha = strength,
        )
        drawRect(
            Brush.verticalGradient(
                0f to page.copy(alpha = 0f), 0.3f to page.copy(alpha = 0.15f), 0.68f to page.copy(alpha = 0.65f), 1f to page,
                endY = height,
            ),
            size = size.copy(height = height + 1f),
        )
    }
}

/**
 * Seaglass's window behind its glass, in the colours of the music: the page's cover, else the one of the song
 * playing. [plain] with neither, or with "Colori dalla copertina" off.
 */
@Composable
fun MusicBackdrop(plain: @Composable () -> Unit) {
    val state by Player.state.collectAsState()
    val tone = rememberCoverTone(PageCover.url ?: state.current?.artworkUrl)
    // The last one stays while the next is worked out, instead of the plain wash flashing between two songs.
    var shown by remember { mutableStateOf(tone) }
    val waiting = tone == null && (PageCover.url ?: state.current?.artworkUrl) != null && com.onda.seaglass.core.Prefs.coverColors.value
    if (!waiting) shown = tone
    SideEffect { PageCover.glowing = shown != null }
    Crossfade(shown, Modifier.fillMaxSize(), tween(700)) { current -> if (current != null) CoverGlow(current.backdrop) else plain() }
}

/** Classico's Home: its green, deep in the dark and pale in the light. */
@Composable
fun classicHomeTint(): Color = if (LocalPalette.current.dark) Color(0.07f, 0.25f, 0.17f) else Color(0.80f, 0.93f, 0.85f)

/** The colour a cover gives a page in Classico. */
@Composable
fun classicTint(tone: CoverTone): Color = if (LocalPalette.current.dark) mixBlack(tone.tint, 0.2f) else mix(tone.tint, Color.White, 0.5f)

/**
 * Classico's page with a colour across its top that fades into the page. [offset], how far the page is
 * scrolled, moves it with a cover; the Home's stays.
 */
@Composable
fun Modifier.classicWash(tint: Color?, height: Dp = 520.dp, offset: () -> Int = { 0 }): Modifier {
    val color by animateColorAsState(tint ?: LocalPalette.current.page.copy(alpha = 0f), tween(350))
    return drawBehind {
        // The page starts a little under its panel's top edge: the colour starts at the edge.
        val top = -8.dp.toPx() - offset()
        val tall = height.toPx()
        if (top + tall <= 0f) return@drawBehind
        drawRect(
            Brush.verticalGradient(
                0f to color, 0.45f to color.copy(alpha = color.alpha * 0.62f), 1f to color.copy(alpha = 0f),
                startY = top, endY = top + tall,
            ),
            topLeft = Offset(0f, top), size = Size(size.width, tall),
        )
    }
}

/** The surface of a page's buttons: see-through, with glass's rim, readable on any colour. */
@Composable
fun Modifier.pageGlass(shape: Shape = CircleShape, tint: Color? = null): Modifier {
    val dark = LocalPalette.current.dark
    val rim = if (dark) listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.07f))
    else listOf(Color.White.copy(alpha = 0.9f), Color.Black.copy(alpha = 0.07f))
    return this
        .clip(shape)
        .background(tint ?: if (dark) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.55f))
        .border(1.dp, Brush.verticalGradient(rim), shape)
}

// MARK: The head

/**
 * The top of a page with a cover, in Seaglass's style and in Classico: the cover, the name big beside it, a
 * line or two under it and the page's [actions].
 */
@Composable
fun CoverHead(
    title: String, subtitle: String?, details: String?, artwork: String?, round: Boolean = false,
    onSubtitle: (() -> Unit)? = null, actions: @Composable () -> Unit,
) {
    val palette = LocalPalette.current
    val flat = palette.style.isFlat
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 22.dp)) {
        val narrow = maxWidth < 620.dp
        val side = if (narrow) 160.dp else if (flat) 220.dp else 236.dp
        // Long names get a smaller size, as the Mac's shrink to fit.
        val large = if (narrow) 30 else if (flat) 44 else 40
        val size = when {
            title.length > 60 -> large * 0.62f
            title.length > 32 -> large * 0.78f
            else -> large.toFloat()
        }.sp
        Column {
            Row(verticalAlignment = if (flat) Alignment.Bottom else Alignment.CenterVertically) {
                val shape = if (round) CircleShape else RoundedCornerShape(if (flat) 8.dp else 28.dp)
                RemoteImage(artwork, Modifier.size(side).shadow(20.dp, shape), shape)
                Spacer(Modifier.width(if (narrow) 20.dp else 30.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title, Modifier.semantics { heading() }, fontSize = size, lineHeight = size * 1.15f, fontWeight = FontWeight.Bold,
                        color = palette.text, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    HeadLine(subtitle, details, onSubtitle)
                    if (!flat && !narrow) {
                        Spacer(Modifier.height(20.dp))
                        actions()
                    }
                }
            }
            // Classico has the buttons on a row of their own under the cover, as the common streaming apps; so has
            // Seaglass in a narrow page, where they wouldn't fit beside it.
            if (flat || narrow) Box(Modifier.padding(top = 20.dp)) { actions() }
        }
    }
}

/** The subtitle and the details on one line with a dot between them, or one under the other, without it, when they don't fit. */
@Composable
private fun HeadLine(subtitle: String?, details: String?, onSubtitle: (() -> Unit)?) {
    val palette = LocalPalette.current
    // On the cover's colour grey would sink: the text's own colour, thinned, stays as readable on any of them.
    val faint = palette.text.copy(alpha = 0.72f)
    Layout({
        if (!details.isNullOrBlank()) Text(details, color = faint, fontSize = 15.sp)
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle, Modifier.clip(RoundedCornerShape(4.dp)).then(if (onSubtitle != null) Modifier.clickable(onClick = onSubtitle) else Modifier),
                color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("·", color = faint, fontSize = 15.sp)
        }
    }) { measurables, constraints ->
        val parts = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val gap = 6.dp.roundToPx()
        // In reading order: the subtitle, the dot, the details. Alone, either is a line of its own.
        val line = if (parts.size == 3) listOf(parts[1], parts[2], parts[0]) else parts.take(1)
        val across = line.sumOf { it.width } + gap * (line.size - 1)
        if (across <= constraints.maxWidth && line.all { it.height <= line.first().height * 3 / 2 }) {
            val height = line.maxOfOrNull { it.height } ?: 0
            layout(across.coerceAtLeast(0), height) {
                var x = 0
                line.forEach { part ->
                    part.placeRelative(x, (height - part.height) / 2)
                    x += part.width + gap
                }
            }
        } else {
            val stacked = listOfNotNull(parts.getOrNull(1), parts.firstOrNull())
            val space = 4.dp.roundToPx()
            layout(stacked.maxOf { it.width }, stacked.sumOf { it.height } + space * (stacked.size - 1)) {
                var y = 0
                stacked.forEach { part ->
                    part.placeRelative(0, y)
                    y += part.height + space
                }
            }
        }
    }
}

// MARK: The buttons

/** What a page's button besides play and shuffle does: a symbol in Seaglass and Classico, a pill in Onda. */
class PageAction(
    val label: String, val icon: ImageVector, val enabled: Boolean = true,
    /** Lit: it's on, or done. */
    val on: Boolean = false,
    /** How far it is, while it works. */
    val progress: Float? = null,
    val onClick: () -> Unit,
)

/** Downloads all of a page's songs: the arrow, a ring while it runs (a click stops it), a tick once they're all here. */
@Composable
fun downloadAction(all: List<Track>): PageAction? {
    // Only YouTube's songs download: the computer's own are on it already.
    val tracks = remember(all) { all.filterNot { it.isLocal } }
    val items by Downloads.items.collectAsState()
    if (tracks.isEmpty()) return null
    val done = tracks.count { items[it.videoId]?.isComplete == true }
    val active = tracks.any { items[it.videoId]?.isActive == true }
    return when {
        active -> {
            val share = tracks.sumOf { track -> items[track.videoId]?.let { if (it.isComplete) 1.0 else it.progress.toDouble() } ?: 0.0 } / tracks.size
            PageAction(tr("Annulla"), Icons.Rounded.Close, progress = share.toFloat().coerceIn(0f, 1f)) {
                Downloads.cancel(tracks.filter { items[it.videoId]?.isActive == true })
            }
        }
        done == tracks.size -> PageAction(tr("Playlist scaricata"), Icons.Rounded.Check, enabled = false, on = true) {}
        else -> PageAction(tr("Scarica"), Icons.Rounded.Download) { Downloads.download(tracks) }
    }
}

/** A symbol's name in a small label while the pointer rests on it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Named(label: String, content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    TooltipArea(
        tooltip = {
            Text(
                label, fontSize = 12.sp, color = palette.text,
                modifier = Modifier.shadow(6.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))
                    .background(if (palette.dark) Color(0xFF2A2A34) else Color.White).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        },
        content = content,
    )
}

/** The height of a page's buttons in Seaglass's style. */
private val ActionHeight = 48.dp

/** The one solid button of a page in Seaglass's style: white in the dark, black in the light. */
@Composable
fun SolidCapsule(title: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val on = if (palette.dark) Color.Black else Color.White
    Hoverable { hovered ->
        Row(
            modifier.height(ActionHeight).clip(CircleShape).background(palette.text.copy(alpha = if (hovered) 0.88f else 1f))
                .clickable(onClick = onClick).padding(start = 22.dp, end = 30.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, null, Modifier.size(24.dp), tint = on)
            Text(title, color = on, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

/** A round button beside [SolidCapsule], filled with the theme's colour while [on]. */
@Composable
fun RoundGlass(icon: ImageVector, label: String, on: Boolean = false, enabled: Boolean = true, progress: Float? = null, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Named(label) {
        Hoverable { hovered ->
            val fill = if (on) solidAccent() else palette.text.copy(alpha = if (hovered && enabled) 0.12f else 0f)
            Box(
                Modifier.size(ActionHeight).pageGlass().background(fill).clickable(enabled = enabled, onClick = onClick)
                    .semantics { contentDescription = label; selected = on },
                contentAlignment = Alignment.Center,
            ) { ActionSymbol(icon, progress, if (on) Color.White else palette.text, 23.dp) }
        }
    }
}

/** The theme's colour under white: a page's own accent, pale in the dark, would hide the symbol. */
@Composable
private fun solidAccent(): Color {
    val chosen by com.onda.seaglass.core.Prefs.accent.state.collectAsState()
    return Accent.of(chosen).color.copy(alpha = 0.85f)
}

@Composable
private fun ActionSymbol(icon: ImageVector, progress: Float?, tint: Color, size: Dp) {
    if (progress == null) {
        Icon(icon, null, Modifier.size(size), tint = tint)
        return
    }
    Box(contentAlignment = Alignment.Center) {
        CircularProgressIndicator(progress = { progress }, Modifier.size(size), color = tint, trackColor = tint.copy(alpha = 0.2f), strokeWidth = 2.5.dp)
        // A stop, as a click stops it.
        Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(tint))
    }
}

/** A symbol of Classico's row of buttons under a page's cover, green (with a dot under it) while [on]. */
@Composable
private fun ClassicRowIcon(icon: ImageVector, label: String, on: Boolean = false, enabled: Boolean = true, progress: Float? = null, dot: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Named(label) {
        Hoverable { hovered ->
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = label; selected = on },
                contentAlignment = Alignment.Center,
            ) {
                val tint = if (on) palette.accent else if (hovered && enabled) palette.text else palette.text.copy(alpha = 0.7f)
                ActionSymbol(icon, progress, tint, 28.dp)
                if (on && dot) Box(Modifier.align(Alignment.BottomCenter).size(5.dp).clip(CircleShape).background(palette.accent))
            }
        }
    }
}

/**
 * Play and shuffle for the songs of a page ([source] its name, [playlistId] when it's a playlist of the
 * user's) and the page's [more] buttons, each style its own. While those very songs play, play pauses and
 * carries on instead of starting over, and shuffle, lit while it's on, turns on and off without stopping the
 * song; otherwise they start them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayShuffleButtons(tracks: List<Track>, source: String, playlistId: String? = null, more: List<PageAction> = emptyList()) {
    val palette = LocalPalette.current
    val state by Player.state.collectAsState()
    val here = state.plays(playlistId, source)
    val shuffled = here && state.shuffle
    val playing = here && state.isPlaying
    val shuffle = {
        if (here) Player.setShuffle(!state.shuffle)
        else Player.play(tracks, tracks.indices.random(), source, shuffled = true, playlistId = playlistId)
    }
    val play = { if (here) Player.toggle() else Player.play(tracks, 0, source, shuffled = false, playlistId = playlistId) }
    val playTitle = tr(if (playing) "Pausa" else "Riproduci")
    val playIcon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    val hasSongs = tracks.isNotEmpty()
    when (palette.style) {
        Style.SEAGLASS -> FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasSongs) {
                SolidCapsule(playTitle, playIcon, onClick = play)
                RoundGlass(Icons.Rounded.Shuffle, tr("Casuale"), on = shuffled, onClick = shuffle)
            }
            more.forEach { RoundGlass(it.icon, it.label, it.on, it.enabled, it.progress, it.onClick) }
        }
        Style.CLASSIC -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (hasSongs) {
                Hoverable { hovered ->
                    Box(
                        Modifier.size(56.dp).clip(CircleShape).background(if (hovered) mix(palette.accent, Color.White, 0.14f) else palette.accent).clickable(onClick = play),
                        contentAlignment = Alignment.Center,
                    ) { Icon(playIcon, playTitle, Modifier.size(32.dp), tint = palette.onAccent) }
                }
                Spacer(Modifier.width(6.dp))
                ClassicRowIcon(Icons.Rounded.Shuffle, tr("Casuale"), on = shuffled, dot = true, onClick = shuffle)
            }
            more.forEach { ClassicRowIcon(it.icon, it.label, it.on, it.enabled, it.progress, onClick = it.onClick) }
        }
        Style.ONDA -> FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasSongs) {
                PillButton(playTitle, playIcon, prominent = true, onClick = play)
                if (shuffled) OndaShufflePill(shuffle) else PillButton(tr("Casuale"), Icons.Rounded.Shuffle, onClick = shuffle)
            }
            more.forEach { if (it.enabled) PillButton(it.label, it.icon, onClick = it.onClick) }
        }
    }
}

/** Onda's "Casuale" while it's on: white on the wave's colours, as its player's play button. */
@Composable
private fun OndaShufflePill(onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(Brush.linearGradient(OndaColors.wave)).clickable(onClick = onClick)
            .semantics { selected = true }.padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp), tint = Color.White)
        Text(tr("Casuale"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, softWrap = false)
    }
}
