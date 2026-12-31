package com.onda.seaglass.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowCircleDown
import androidx.compose.material.icons.filled.ArrowCircleDown
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.CoverTone
import com.onda.seaglass.playback.CoverTones
import com.onda.seaglass.playback.PlayerController
import kotlin.math.max
import kotlin.math.roundToInt

// What the pages of Seaglass's and Classico's styles take from their cover, as on the iPhone
// (`CoverPages.swift`): its colour, a blurred copy of it for the background, and the head of the page (the
// cover, the name, the buttons). Onda's pages keep their own.

// MARK: The cover's colour

/** The colours of the cover at [url]; null until they're known, or with "Colori dalla copertina" off. */
@Composable
fun rememberCoverTone(url: String?): CoverTone? {
    val dynamic by Prefs.artworkColors.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tone by remember(url) { mutableStateOf(url?.let(CoverTones::cached)) }
    LaunchedEffect(url, dynamic) {
        if (url != null && dynamic && tone == null) tone = CoverTones.tone(context, url)
    }
    return tone.takeIf { dynamic }
}

/**
 * The colour for the song playing and the links on a page of this cover: the cover's, light enough to read
 * on its dark shade (dark enough on the pale one).
 */
fun CoverTone.accent(dark: Boolean): Color = if (dark) mix(tint, Color.White, 0.55f) else mix(tint, Color.Black, 0.35f)

// MARK: Backgrounds

private val Lively = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.3f) })

/**
 * A page's background in the colours of a cover: blurred across the top, fading into the page. The fade is
 * the page's own colour over the image, so it needs no layer of its own.
 */
@Composable
fun CoverGlowBackdrop(image: ImageBitmap, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val strength = if (palette.dark) 0.6f else 0.42f
    // The pages' colour in this look: black (or white), as the system's on the iPhone.
    val page = palette.background
    Canvas(modifier.fillMaxSize().background(page)) {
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
            alpha = strength, colorFilter = Lively, filterQuality = FilterQuality.High,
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

/** How far a page is scrolled from its top, in pixels; past its first rows, an estimate that only grows. */
private fun LazyListState.pageOffset(head: Int, row: Float): Float =
    if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.toFloat()
    else head + (firstVisibleItemIndex - 1) * row + firstVisibleItemScrollOffset

/** The shades of a cover's colour the page is painted with: beside the cover, and at the foot of the screen. */
private fun pageShades(tint: Color, dark: Boolean): Pair<Color, Color> =
    if (dark) mix(tint, Color.Black, 0.72f) to mix(tint, Color.Black, 0.93f)
    else mix(tint, Color.White, 0.78f) to mix(tint, Color.White, 0.96f)

/**
 * Seaglass's page of a playlist, an album or an artist on a phone: the cover fills the top, melting into a
 * dark (or, in the light mode, pale) shade of its own colour that fills the rest, and scrolls with the page.
 */
@Composable
private fun CoverFillBackdrop(url: String?, tint: Color, offset: () -> Float) {
    val dark = LocalPalette.current.dark
    val (target, foot) = pageShades(tint, dark)
    val base by animateColorAsState(target, tween(350), label = "base")
    val end by animateColorAsState(foot, tween(350), label = "end")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The shade deepens from under the cover, whose foot is the lighter one: no line where it ends.
        val under = (maxWidth * 1.2f / maxHeight).coerceIn(0.5f, 0.9f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to base, under to base, 1f to end)))
        if (url == null) return@BoxWithConstraints
        Box(
            Modifier
                .fillMaxWidth()
                .height(maxWidth * 1.2f)
                .graphicsLayer { translationY = -offset() },
        ) {
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        // Under the clock and the buttons.
                        0f to (if (dark) Color.Black else Color.White).copy(alpha = 0.32f),
                        0.24f to base.copy(alpha = 0f),
                        (if (dark) 0.38f else 0.32f) to base.copy(alpha = 0f),
                        // The name is written from here down: in the light, black on what may be a dark
                        // photo, so its colour covers more there.
                        0.56f to base.copy(alpha = if (dark) 0.7f else 0.84f),
                        0.72f to base.copy(alpha = if (dark) 0.92f else 0.95f),
                        0.92f to base,
                    ),
                ),
            )
        }
    }
}

/**
 * Classico's page with a colour across its top that fades into the page: a cover's, scrolling with the page,
 * or the Home's green, which stays ([offset] always 0).
 */
@Composable
fun ClassicWash(tint: Color, modifier: Modifier = Modifier, height: Dp = 520.dp, offset: () -> Float = { 0f }) {
    val color by animateColorAsState(tint, tween(350), label = "wash")
    Box(modifier.fillMaxSize().background(LocalPalette.current.background)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .graphicsLayer { translationY = -offset() }
                .background(Brush.verticalGradient(0f to color, 0.45f to color.copy(alpha = 0.62f), 1f to color.copy(alpha = 0f))),
        )
    }
}

/** Classico's Home: its green, deep in the dark and pale in the light, from the top of the screen. */
@Composable
fun ClassicHomeWash(modifier: Modifier = Modifier) =
    ClassicWash(if (LocalPalette.current.dark) Color(0.07f, 0.25f, 0.17f) else Color(0.80f, 0.93f, 0.85f), modifier, height = 300.dp)

/** The background of a page with a cover, Seaglass's and Classico's own. */
@Composable
private fun CoverPageBackdrop(url: String?, tone: CoverTone?, wide: Boolean, offset: () -> Float) {
    val palette = LocalPalette.current
    if (LocalStyle.current.isFlat) {
        if (tone == null) FlatBackground()
        else ClassicWash(if (palette.dark) mixBlack(tone.tint, 0.2f) else mix(tone.tint, Color.White, 0.5f), offset = offset)
    } else if (!wide) {
        CoverFillBackdrop(url, tone?.tint ?: palette.accent, offset)
    } else if (tone != null) {
        CoverGlowBackdrop(tone.backdrop)
    }
}

// MARK: The page

/** The surface of a page's buttons over its cover: see-through, with glass's rim, readable on any colour. */
@Composable
fun Modifier.pageGlass(shape: Shape = CircleShape, tint: Color? = null): Modifier {
    val dark = LocalPalette.current.dark
    val rim = if (dark) listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.07f))
    else listOf(Color.White.copy(alpha = 0.9f), Color.Black.copy(alpha = 0.07f))
    return this
        .clip(shape)
        .background(tint ?: if (dark) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.55f))
        .border(0.5.dp, Brush.verticalGradient(rim), shape)
}

/** A round button in a page's top corner, over the cover: dark in the dark mode, light in the light one. */
@Composable
fun BarButton(icon: ImageVector, description: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    BarSurface(modifier.clip(CircleShape).clickable(onClick = onClick)) { Icon(icon, description, tint = Ink) }
}

@Composable
private fun BarSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dark = LocalPalette.current.dark
    Box(
        modifier.size(44.dp).pageGlass(tint = if (dark) Color.Black.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * A page with a cover (a playlist, an album, an artist) in Seaglass's style and in Classico: the cover's
 * colours behind it, [head] at its top, the way back and [bar]'s buttons over it, and the name in the bar
 * once the one on the page has scrolled away. Without a [head] (still loading, or failed) only [content].
 */
@Composable
fun CoverPage(
    title: String,
    coverUrl: String?,
    head: (@Composable () -> Unit)?,
    bar: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val flat = LocalStyle.current.isFlat
    val tone = rememberCoverTone(coverUrl)
    val list = rememberLazyListState()
    var headHeight by remember { mutableIntStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val row = with(density) { 62.dp.toPx() }
    val offset = remember(list, row) { { list.pageOffset(headHeight, row) } }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val accent = if (flat) LocalAccent.current else tone?.accent(palette.dark) ?: LocalAccent.current
    Box(Modifier.fillMaxSize()) {
        if (head != null) CoverPageBackdrop(coverUrl, tone, isRegularWidth(), offset)
        CompositionLocalProvider(LocalAccent provides accent) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = LocalBottomPadding.current)) {
                if (head != null) {
                    item(key = "head") {
                        Box(Modifier.fillMaxWidth().onSizeChanged { headHeight = it.height }.padding(top = top + 56.dp)) { head() }
                    }
                }
                content()
            }
        }
        // The bar: over the page once it scrolls, a shade of its colour so the rows don't run into the name.
        val scrolled by remember(density) { derivedStateOf { offset() > with(density) { 280.dp.toPx() } } }
        val shown by animateFloatAsState(if (scrolled && head != null) 1f else 0f, tween(200), label = "bar")
        val shade = if (flat || isRegularWidth()) palette.background else pageShades(tone?.tint ?: palette.accent, palette.dark).first
        Box(
            Modifier
                .fillMaxWidth()
                .height(top + 72.dp)
                .graphicsLayer { alpha = shown }
                .background(Brush.verticalGradient(0f to shade.copy(alpha = 0.96f), 0.62f to shade.copy(alpha = 0.85f), 1f to shade.copy(alpha = 0f))),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = top + 8.dp, start = 12.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassBackButton()
            Text(
                title, Modifier.weight(1f).graphicsLayer { alpha = shown }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (head != null) bar()
        }
    }
}

/**
 * The head of a page with a cover. Seaglass on a phone: room for the cover, which fills the top behind it,
 * then the name, big and centred, and the buttons; on a tablet, the cover beside them. Classico: the cover
 * centred, the rest on the left. [details] (how many songs, the year…) follow the [subtitle].
 */
@Composable
fun CoverPageHead(
    title: String,
    details: String,
    hasCover: Boolean,
    cover: @Composable (Dp) -> Unit,
    subtitle: (@Composable () -> Unit)? = null,
    actions: @Composable () -> Unit,
) {
    // Long names get a smaller size, as the iPhone's shrink to fit.
    fun size(largest: Int) = when {
        title.length > 60 -> (largest * 0.7f).sp
        title.length > 32 -> (largest * 0.82f).sp
        else -> largest.sp
    }
    when {
        LocalStyle.current.isFlat -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp), contentAlignment = Alignment.Center) { cover(220.dp) }
            Text(title, Modifier.semantics { heading() }, fontSize = size(28), lineHeight = size(28) * 1.2f, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            HeadLine(subtitle, details, centred = false)
            Spacer(Modifier.height(10.dp))
            actions()
        }
        isRegularWidth() -> Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(30.dp),
        ) {
            cover(236.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    title, Modifier.semantics { heading() }, fontSize = size(40), lineHeight = size(40) * 1.15f,
                    fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                HeadLine(subtitle, details, centred = false)
                Spacer(Modifier.height(22.dp))
                Box(Modifier.widthIn(max = 420.dp)) { actions() }
            }
        }
        else -> Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The cover shows here, behind the page.
            if (hasCover) Spacer(Modifier.fillMaxWidth().aspectRatio(2.1f))
            Text(
                title, Modifier.padding(top = 8.dp).semantics { heading() }, fontSize = size(34), lineHeight = size(34) * 1.18f,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            HeadLine(subtitle, details, centred = true)
            Spacer(Modifier.height(20.dp))
            actions()
        }
    }
}

/** The subtitle and the details on one line with a dot between them, or one under the other, without it, when they don't fit. */
@Composable
private fun HeadLine(subtitle: (@Composable () -> Unit)?, details: String, centred: Boolean) {
    // On the cover's shade grey would sink: the text's own colour, thinned, stays as readable on any of them.
    val faint = Ink.copy(alpha = 0.72f)
    Layout({
        if (details.isNotEmpty()) Text(details, fontSize = 15.sp, color = faint, textAlign = if (centred) TextAlign.Center else TextAlign.Start)
        if (subtitle != null) {
            Box { subtitle() }
            Text("·", fontSize = 15.sp, color = faint)
        }
    }) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val parts = measurables.map { it.measure(loose) }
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
            val width = stacked.maxOf { it.width }
            val space = 4.dp.roundToPx()
            layout(width, stacked.sumOf { it.height } + space * (stacked.size - 1)) {
                var y = 0
                stacked.forEach { part ->
                    part.placeRelative(if (centred) (width - part.width) / 2 else 0, y)
                    y += part.height + space
                }
            }
        }
    }
}

/** A head's second line that opens something (the album's artist), or only says it. */
@Composable
fun HeadLink(text: String, onClick: (() -> Unit)? = null) {
    Text(
        text, Modifier.then(if (onClick != null) Modifier.clip(CircleShape).clickable(onClick = onClick) else Modifier),
        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** A cover in a page's head, with its shadow: [corner] in Seaglass's style, a small one in Classico. */
@Composable
fun Modifier.headCover(size: Dp, corner: Dp = 28.dp): Modifier {
    val shape = RoundedCornerShape(if (LocalStyle.current.isFlat) minOf(corner, 8.dp) else corner)
    return this.size(size).shadow(20.dp, shape)
}

/** The corner of a head's cover, for what draws its own (see [headCover]). */
@Composable
fun headCoverCorner(corner: Dp = 28.dp): Dp = if (LocalStyle.current.isFlat) minOf(corner, 8.dp) else corner

// MARK: The buttons

/** The height of a page's buttons in Seaglass's style. */
private val ActionHeight = 52.dp

/** The one solid button of a page in Seaglass's style: white in the dark, black in the light. */
@Composable
fun SolidCapsule(title: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val on = if (palette.dark) Color.Black else Color.White
    Row(
        modifier.height(ActionHeight).pressable(onClick = onClick).clip(CircleShape).background(palette.text).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, null, tint = on, modifier = Modifier.size(24.dp))
        Text(title, color = on, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A round button beside [SolidCapsule], filled with the theme's colour while [on]. */
@Composable
fun RoundGlass(icon: ImageVector, description: String, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val fill by animateColorAsState(if (on) LocalPalette.current.accent.copy(alpha = 0.8f) else Color.Transparent, label = "round")
    Box(
        Modifier
            .size(ActionHeight)
            .pageGlass()
            .background(fill)
            .clickable(enabled, onClick = onClick)
            .semantics {
                contentDescription = description
                selected = on
            },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (on) Color.White else Ink, modifier = Modifier.size(24.dp)) }
}

/** A symbol of Classico's row of buttons under a page's name, green while [on]. */
@Composable
fun ClassicRowIcon(icon: ImageVector, description: String?, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 40.dp, height = 44.dp).clip(CircleShape).clickable(enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = if (on) LocalPalette.current.accent else Ink.copy(alpha = 0.7f), modifier = Modifier.size(25.dp)) }
}

/**
 * Play and shuffle for the songs of a page ([source] its name, [playlistId] when it's a playlist of the
 * user's), each style its own. While those very songs play, play pauses and carries on instead of starting
 * over, and shuffle, lit while it's on, turns on and off without stopping the song; otherwise they start
 * them. [leading] and [trailing] are the page's other buttons: on the left in Classico, last in Seaglass's.
 */
@Composable
fun PlayShuffleButtons(
    tracks: List<Track>,
    source: String,
    playlistId: String? = null,
    modifier: Modifier = Modifier,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val here = state.plays(playlistId, source)
    val shuffled = here && state.shuffle
    val playing = here && state.isPlaying
    val shuffle = {
        if (here) PlayerController.toggleShuffle()
        else PlayerController.play(tracks, shuffle = true, source = source, playlistId = playlistId)
    }
    val play = {
        if (here) PlayerController.toggle()
        else PlayerController.play(tracks, shuffle = false, source = source, playlistId = playlistId)
    }
    val playTitle = tr(if (playing) "Pausa" else "Riproduci")
    val playIcon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    when (LocalStyle.current) {
        InterfaceStyle.SEAGLASS -> Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SolidCapsule(playTitle, playIcon, Modifier.weight(1f), play)
            RoundGlass(Icons.Rounded.Shuffle, tr("Casuale"), on = shuffled, onClick = shuffle)
            trailing()
        }
        InterfaceStyle.CLASSIC -> Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            leading()
            Spacer(Modifier.weight(1f))
            val green = LocalPalette.current.accent
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable(onClick = shuffle).semantics { selected = shuffled },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Shuffle, tr("Casuale"), tint = if (shuffled) green else Ink.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
                if (shuffled) Box(Modifier.align(Alignment.BottomCenter).size(5.dp).clip(CircleShape).background(green))
            }
            Spacer(Modifier.width(14.dp))
            Box(Modifier.size(56.dp).clip(CircleShape).background(green).clickable(onClick = play), contentAlignment = Alignment.Center) {
                Icon(playIcon, playTitle, tint = Color.Black, modifier = Modifier.size(32.dp))
            }
        }
        InterfaceStyle.ONDA -> Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(playTitle, playIcon, Modifier.weight(1f), filled = true, onClick = play)
            MaterialYouShufflePill(shuffled, Modifier.weight(1f), shuffle)
        }
    }
}

/** Shuffle uses a selected tonal container when active. */
@Composable
private fun MaterialYouShufflePill(on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (!on) {
        PillButton(tr("Casuale"), Icons.Rounded.Shuffle, modifier, onClick = onClick)
        return
    }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .height(48.dp)
            .clip(CircleShape)
            .background(colors.secondaryContainer)
            .clickable(onClick = onClick)
            .semantics { selected = true }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(Icons.Rounded.Shuffle, null, tint = colors.onSecondaryContainer, modifier = Modifier.size(22.dp))
        Text(tr("Casuale"), color = colors.onSecondaryContainer, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Downloads all of a page's songs, as a symbol: the arrow, a ring while it runs (a tap stops it), a tick (or
 * Classico's green arrow) once everything is on the phone. In the page's bar in Seaglass's style, in the
 * row of buttons in Classico.
 */
@Composable
fun CollectionDownloadIcon(all: List<Track>) {
    // Only YouTube's songs download: the phone's own are on it already.
    val tracks = remember(all) { all.filterNot { LocalMusic.isLocal(it.videoId) } }
    if (tracks.isEmpty()) return
    val items by Downloads.items.collectAsStateWithLifecycle()
    val done = tracks.count { items[it.videoId]?.isComplete == true }
    val active = tracks.count { items[it.videoId]?.isActive == true }
    val complete = done == tracks.size
    val flat = LocalStyle.current.isFlat
    val title = tr(if (complete) "Playlist scaricata" else "Scarica tutta la playlist")
    val tap = {
        if (active > 0) Downloads.cancel(tracks) else Downloads.download(tracks)
    }
    val touch = Modifier
        .clip(CircleShape)
        .clickable(enabled = !complete, onClick = tap)
        .semantics {
            contentDescription = title
            if (active > 0) stateDescription = "$done/${tracks.size}"
        }
    val symbol: @Composable () -> Unit = {
        if (active > 0) {
            // The songs done and how far the others are, in one ring with a stop in it.
            val share = tracks.sumOf { track -> items[track.videoId]?.let { if (it.isComplete) 1.0 else it.percent / 100.0 } ?: 0.0 } / tracks.size
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { share.toFloat().coerceIn(0f, 1f) }, color = LocalAccent.current, trackColor = Ink.copy(alpha = 0.2f),
                    strokeWidth = 2.5.dp, modifier = Modifier.size(23.dp),
                )
                Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(LocalAccent.current))
            }
        } else if (flat) {
            Icon(
                if (complete) Icons.Filled.ArrowCircleDown else Icons.Outlined.ArrowCircleDown, null,
                tint = if (complete) LocalPalette.current.accent else Ink.copy(alpha = 0.7f), modifier = Modifier.size(27.dp),
            )
        } else {
            Icon(if (complete) Icons.Rounded.Check else Icons.Rounded.ArrowDownward, null, tint = Ink)
        }
    }
    if (flat) Box(touch.size(width = 40.dp, height = 44.dp), contentAlignment = Alignment.Center) { symbol() }
    else BarSurface(touch) { symbol() }
}

/** "Salva come playlist" as a symbol beside an album's or a playlist's play button, a tick once done. */
@Composable
fun SaveAsPlaylistIcon(saved: Boolean, onSave: () -> Unit) {
    val title = tr(if (saved) "Salvato" else "Salva come playlist")
    val icon = if (saved) Icons.Rounded.Check else Icons.Rounded.PlaylistAdd
    if (LocalStyle.current.isFlat) ClassicRowIcon(icon, title, on = saved, enabled = !saved, onClick = onSave)
    else RoundGlass(icon, title, enabled = !saved, onClick = onSave)
}
