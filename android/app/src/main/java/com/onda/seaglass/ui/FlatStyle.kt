package com.onda.seaglass.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.account.Account
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.playback.PlayerController
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// The flat styles' own pieces, as on the iPhone (`InterfaceStyle.swift`, `OndaStyle.swift`): Classico's
// bottom bar and mini player in the cover's colour, Onda's waves, floating dock and round mini player,
// and what both share: the header with the profile, the filter pills, the profile menu.

/** The tabs of the flat styles, in the iPhone's order: the settings are behind the profile. */
val FlatTabs = listOf("home", "search", "library")

/** The space the pages leave at their bottom for the flat styles' bar (and the mini player). */
fun flatReserved(style: InterfaceStyle, hasSong: Boolean): Dp = when (style) {
    InterfaceStyle.ONDA -> if (hasSong) 146.dp else 78.dp
    else -> if (hasSong) 122.dp else 58.dp
}

// MARK: Backgrounds

/** The page behind everything: Seaglass's wash of the theme colour, Classico's plain colour, Onda's waves. */
@Composable
fun PageBackground(modifier: Modifier = Modifier) {
    if (LocalStyle.current.isFlat) FlatBackground(modifier) else BrowseBackground(modifier)
}

/** The flat styles' page: Classico's black (or white), or Onda's deep blue (or pearl) with its waves at the top. */
@Composable
fun FlatBackground(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        OndaBackdrop(palette.background, modifier)
    } else {
        Box(modifier.fillMaxSize().background(palette.background))
    }
}

/**
 * Onda's page: its colour with three waves of the aqua-blue-violet gradient falling from the top of the
 * screen and fading out. Drawn once, still: nothing moves, so it costs nothing while it shows.
 */
@Composable
fun OndaBackdrop(base: Color, modifier: Modifier = Modifier) {
    val strength = if (LocalPalette.current.dark) 1f else 0.8f
    Box(modifier.fillMaxSize().background(base)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(420.dp)
                // Its own layer, so the fade below takes the waves away and not the page.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            val brush = Brush.linearGradient(OndaColors.wave, start = Offset.Zero, end = Offset(size.width, size.height))
            drawPath(ondaWave(size, depth = 0.40f, swell = 0.14f, phase = 0f), brush, alpha = 0.22f * strength)
            drawPath(ondaWave(size, depth = 0.56f, swell = 0.11f, phase = 0.35f), brush, alpha = 0.13f * strength)
            drawPath(ondaWave(size, depth = 0.74f, swell = 0.09f, phase = 0.7f), brush, alpha = 0.08f * strength)
            drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent)), blendMode = BlendMode.DstIn)
        }
    }
}

/**
 * A wave hanging from the top edge: filled from the top down to a line that rises and falls once and a
 * half across the width. [depth] is where the line runs (a share of the height), [swell] how far it
 * rises and falls, [phase] where along its course it starts.
 */
fun ondaWave(size: Size, depth: Float, swell: Float, phase: Float): Path = Path().apply {
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    val steps = 48
    for (step in steps downTo 0) {
        val share = step.toFloat() / steps
        val angle = (share * 1.5f + phase) * 2f * PI.toFloat()
        lineTo(size.width * share, size.height * (depth + swell * sin(angle)))
    }
    close()
}

/** A line that waves (or lies flat with no [amplitude]): the player's progress, the mark under Onda's tab. */
fun DrawScope.squiggle(
    brush: Brush,
    amplitude: Float,
    wavelength: Float,
    width: Float = size.width,
    strokeWidth: Float,
    startX: Float = 0f,
) {
    if (width <= 0f) return
    val middle = size.height / 2
    val path = Path().apply {
        moveTo(startX, middle)
        var x = 0f
        while (x <= width) {
            lineTo(startX + x, middle + amplitude * sin(x / wavelength * 2f * PI.toFloat()))
            x += 1.5f
        }
    }
    drawPath(path, brush, style = Stroke(strokeWidth, cap = StrokeCap.Round))
}

/** Onda's titles' little wave of its colours. */
@Composable
fun OndaTitleWave(modifier: Modifier = Modifier) {
    Canvas(modifier.width(30.dp).height(6.dp)) {
        squiggle(Brush.horizontalGradient(OndaColors.wave), amplitude = 2.dp.toPx(), wavelength = 8.dp.toPx(), strokeWidth = 2.5.dp.toPx())
    }
}

/** A floating surface of Onda: the page's card colour with a soft shadow (no rim, no glass). */
@Composable
fun Modifier.ondaPebble(shape: Shape = CircleShape): Modifier {
    val palette = LocalPalette.current
    val shadow = Color.Black.copy(alpha = if (palette.dark) 0.45f else 0.12f)
    return this
        .shadow(14.dp, shape, ambientColor = shadow, spotColor = shadow)
        .background(palette.surface.copy(alpha = 1f), shape)
}

/** Where the song is, 0 to 1, updated twice a second while it plays. */
@Composable
fun rememberSongProgress(): State<Float> {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val progress = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.isPlaying, state.current?.videoId, state.durationMs) {
        while (true) {
            progress.floatValue = if (state.durationMs > 0) (PlayerController.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
            if (!state.isPlaying) break
            delay(500)
        }
    }
    return progress
}

/** A swipe up on the mini player opens the player, as a tap does. */
private fun Modifier.swipeUpToOpen(onOpen: () -> Unit) = pointerInput(Unit) {
    var pulled = 0f
    detectVerticalDragGestures(
        onDragStart = { pulled = 0f },
        onDragEnd = { if (pulled < -40f) onOpen() },
    ) { change, amount ->
        change.consume()
        pulled += amount
    }
}

// MARK: Classico's bottom

/**
 * Classico's bottom: the mini player in the cover's colour, and under it Home, Cerca and La tua libreria
 * with their names, over a fade from clear to the page's colour, so the page shows through it, dimmer
 * towards the bottom.
 */
@Composable
fun ClassicBottomBar(selected: String, navBottom: Dp, onSelect: (String) -> Unit, onOpenPlayer: () -> Unit) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val hasSong = state.current != null
    val background = LocalPalette.current.background
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val lift = if (hasSong) 0f else 28.dp.toPx()
                drawRect(
                    Brush.verticalGradient(
                        0f to background.copy(alpha = 0f),
                        0.42f to background.copy(alpha = 0.72f),
                        1f to background.copy(alpha = 0.9f),
                        startY = -lift,
                        endY = size.height,
                    ),
                    topLeft = Offset(0f, -lift),
                    size = Size(size.width, size.height + lift),
                )
            }
            .padding(bottom = navBottom),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(hasSong, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
            ClassicMiniPlayer(Modifier.padding(horizontal = 8.dp), onOpenPlayer)
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            ClassicTab("home", tr("Home"), Icons.Outlined.Home, Icons.Rounded.Home, selected, onSelect)
            ClassicTab("search", tr("Cerca"), Icons.Rounded.Search, Icons.Rounded.Search, selected, onSelect)
            ClassicTab("library", tr("La tua libreria"), Icons.Outlined.LibraryMusic, Icons.Rounded.LibraryMusic, selected, onSelect)
        }
    }
}

@Composable
private fun RowScope.ClassicTab(
    route: String,
    title: String,
    icon: ImageVector,
    selectedIcon: ImageVector,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val on = route == selected
    val palette = LocalPalette.current
    val color = if (on) palette.text else palette.secondary
    Column(
        Modifier
            .weight(1f)
            .clickable(remember { MutableInteractionSource() }, indication = null) { onSelect(route) }
            .padding(vertical = 4.dp)
            .semantics { this.selected = on },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(if (on) selectedIcon else icon, null, tint = color, modifier = Modifier.size(26.dp))
        Text(title, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Classico's mini player: in the cover's colour, the song and its artist, play, and a thin line for where the song is. */
@Composable
fun ClassicMiniPlayer(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    val cover by PlayerController.artworkColor.collectAsStateWithLifecycle()
    val color by animateColorAsState(mixBlack(cover ?: Color(0xFF5A5A62), 0.5f), tween(600), label = "mini")
    val progress by rememberSongProgress()
    val corner = if (LocalStyle.current == InterfaceStyle.ONDA) 14.dp else 8.dp
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(corner))
            .background(color)
            .clickable(onClick = onOpen)
            .swipeUpToOpen(onOpen),
    ) {
        Row(
            Modifier.padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Artwork(track.mediumArtwork, Modifier.size(40.dp), RoundedCornerShape(4.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.size(38.dp).clip(CircleShape).clickable(onClick = PlayerController::toggle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    tr("Riproduci o metti in pausa"), tint = Color.White, modifier = Modifier.size(28.dp),
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 8.dp)
                .fillMaxWidth()
                .height(2.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.25f)),
        ) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White))
        }
    }
}

/** [color] mixed with black by [share], as SwiftUI's `mix(with: .black, by:)`. */
fun mixBlack(color: Color, share: Float) = Color(color.red * (1 - share), color.green * (1 - share), color.blue * (1 - share), color.alpha)

/** [color] mixed with [other] by [share]. */
fun mix(color: Color, other: Color, share: Float) = Color(
    color.red + (other.red - color.red) * share,
    color.green + (other.green - color.green) * share,
    color.blue + (other.blue - color.blue) * share,
    color.alpha,
)

// MARK: Onda's bottom

/** Onda's bottom: the mini player floating as a pebble, and under it the tabs in a floating capsule, symbols only. */
@Composable
fun OndaBottomBar(selected: String, navBottom: Dp, onSelect: (String) -> Unit, onOpenPlayer: () -> Unit) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxWidth().padding(bottom = navBottom + 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AnimatedVisibility(state.current != null, enter = fadeIn() + slideInVertically { it }, exit = fadeOut()) {
            OndaMiniPlayer(Modifier.padding(horizontal = 14.dp), onOpenPlayer)
        }
        Row(
            Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = 420.dp)
                .padding(horizontal = 44.dp)
                .fillMaxWidth()
                .height(60.dp)
                .ondaPebble(CircleShape)
                .padding(horizontal = 8.dp),
        ) {
            OndaTab("home", tr("Home"), Icons.Outlined.Home, Icons.Rounded.Home, selected, onSelect)
            OndaTab("search", tr("Cerca"), Icons.Rounded.Search, Icons.Rounded.Search, selected, onSelect)
            OndaTab("library", tr("La tua libreria"), Icons.Outlined.GridView, Icons.Rounded.GridView, selected, onSelect)
        }
    }
}

@Composable
private fun RowScope.OndaTab(
    route: String,
    title: String,
    icon: ImageVector,
    selectedIcon: ImageVector,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val on = route == selected
    val palette = LocalPalette.current
    val wave by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "tab")
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(remember { MutableInteractionSource() }, indication = null) { onSelect(route) }
            .semantics {
                contentDescription = title
                this.selected = on
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(if (on) selectedIcon else icon, null, tint = if (on) palette.accent else palette.secondary, modifier = Modifier.size(25.dp))
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.width(24.dp).height(6.dp)) {
            if (wave > 0.01f) {
                squiggle(
                    androidx.compose.ui.graphics.SolidColor(palette.accent.copy(alpha = wave)),
                    amplitude = 2.dp.toPx() * wave, wavelength = 7.dp.toPx(), strokeWidth = 2.4.dp.toPx(),
                )
            }
        }
    }
}

/** Onda's mini player: the round cover inside a ring that fills as the song goes on, the song and its artist, play and next. */
@Composable
fun OndaMiniPlayer(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    val palette = LocalPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .height(62.dp)
            .ondaPebble(CircleShape)
            .clip(CircleShape)
            .clickable(onClick = onOpen)
            .swipeUpToOpen(onOpen)
            .padding(start = 7.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            OndaProgressRing(Modifier.fillMaxSize())
            Artwork(track.mediumArtwork, Modifier.size(40.dp), CircleShape)
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = PlayerController::toggle), contentAlignment = Alignment.Center) {
            Icon(
                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                tr("Riproduci o metti in pausa"), modifier = Modifier.size(30.dp),
            )
        }
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = PlayerController::next), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.SkipNext, tr("Brano successivo"), modifier = Modifier.size(26.dp))
        }
    }
}

/** The ring around Onda's mini player's cover, in the wave's colours. */
@Composable
private fun OndaProgressRing(modifier: Modifier = Modifier) {
    val progress by rememberSongProgress()
    val share by animateFloatAsState(progress, tween(500), label = "ring")
    val track = LocalPalette.current.secondary.copy(alpha = 0.25f)
    Canvas(modifier.padding(1.5.dp).rotate(-90f)) {
        val stroke = 3.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        if (share > 0f) {
            drawArc(
                Brush.sweepGradient(OndaColors.wave + OndaColors.aqua, center),
                0f, 360f * share, false, Offset(inset, inset), arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

// MARK: The header and the profile

/** First letter of the signed-in name, or "S" when there is none. */
@Composable
internal fun profileLetter(): String {
    val details by Account.details.collectAsStateWithLifecycle()
    val name = details?.name?.trim().orEmpty()
    return name.firstOrNull()?.uppercase() ?: "S"
}

/** A stable colour from the letter, so it doesn't jump between launches (the iPhone's six). */
private fun avatarTint(letter: String): Color {
    val hues = listOf(
        Color(0.91f, 0.40f, 0.55f), Color(0.35f, 0.65f, 0.95f), Color(0.95f, 0.55f, 0.25f),
        Color(0.55f, 0.45f, 0.95f), Color(0.30f, 0.75f, 0.55f), Color(0.90f, 0.35f, 0.35f),
    )
    return hues[abs(letter.firstOrNull()?.code ?: 0) % hues.size]
}

/** The flat styles' way to the profile menu: a round letter at the top of the main pages. */
@Composable
fun ProfileButton() {
    val app = LocalApp.current
    val letter = profileLetter()
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    val description = tr("Profilo")
    Box(
        Modifier
            .size(if (onda) 34.dp else 32.dp)
            .clip(CircleShape)
            .background(if (onda) Brush.linearGradient(OndaColors.wave) else androidx.compose.ui.graphics.SolidColor(avatarTint(letter)))
            .clickable { app.openProfile() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letter, color = if (onda) Color.White else Color.Black,
            fontSize = if (onda) 15.sp else 14.sp, fontWeight = if (onda) FontWeight.Black else FontWeight.Bold,
        )
    }
}

/** Whose playlist it is, on its page, as the common streaming apps: the profile's letter in its colour, the name. */
@Composable
fun OwnerRow() {
    val details by Account.details.collectAsStateWithLifecycle()
    val letter = profileLetter()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(avatarTint(letter)), contentAlignment = Alignment.Center) {
            Text(letter, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Text(details?.name?.trim().orEmpty().ifEmpty { tr("Seaglass") }, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * The top of the flat styles' main pages, as the common streaming apps: the profile on the left, the
 * page's title (or its filters) beside it, the page's buttons on the right. A row of its own over the
 * page, under the status bar.
 */
@Composable
fun ClassicHeader(
    title: String?,
    modifier: Modifier = Modifier,
    middle: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Row(
        modifier.fillMaxWidth().padding(top = top).height(56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProfileButton()
        if (title != null) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        middle()
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { trailing() }
    }
}

/** A filter chip of the flat styles: the theme colour when on, the pill colour when off. */
@Composable
fun ClassicPill(title: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    Text(
        title,
        color = if (selected) palette.onAccent else palette.text,
        fontSize = 14.sp,
        fontWeight = if (onda) FontWeight.Bold else FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) palette.accent else palette.pill)
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = if (onda) 16.dp else 14.dp, vertical = if (onda) 9.dp else 8.dp),
    )
}

/** A section title of the flat styles: bold on the left (with Onda's little wave under it), "Mostra tutto" on the right. */
@Composable
fun ClassicSectionHeader(title: String, modifier: Modifier = Modifier, showAll: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    Row(modifier.fillMaxWidth().padding(horizontal = if (onda) 20.dp else 16.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 22.sp, fontWeight = if (onda) FontWeight.ExtraBold else FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onda) OndaTitleWave()
        }
        if (showAll != null) {
            Text(
                tr("Mostra tutto"), color = if (onda) palette.accent else palette.secondary, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(CircleShape).clickable(onClick = showAll).padding(6.dp),
            )
        }
    }
}

/**
 * The flat styles' profile menu, as the common streaming apps': a panel that slides in from the left over
 * the page (which dims), the profile at the top and the menu's rows under it. A tap on the dimmed page,
 * a swipe to the left or Back closes it.
 */
@Composable
fun ProfileDrawer(open: Boolean, onClose: () -> Unit) {
    val app = LocalApp.current
    val palette = LocalPalette.current
    BackHandler(open, onClose)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(open, enter = fadeIn(tween(250)), exit = fadeOut(tween(200))) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose),
            )
        }
        AnimatedVisibility(
            open,
            enter = slideInHorizontally(tween(300)) { -it },
            exit = slideOutHorizontally(tween(250)) { -it },
        ) {
            BoxWithConstraints {
                val width = minOf(340.dp, maxWidth * 0.84f)
                val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                Column(
                    Modifier
                        .width(width)
                        .fillMaxHeight()
                        .background(palette.surface.copy(alpha = 1f))
                        .pointerInput(Unit) {
                            var pulled = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { pulled = 0f },
                                onDragEnd = { if (pulled < -60f) onClose() },
                            ) { change, amount ->
                                change.consume()
                                pulled += amount
                            }
                        }
                        .padding(top = top),
                ) {
                    ProfileHeader {
                        onClose()
                        app.open("account")
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(palette.separator))
                    Spacer(Modifier.height(8.dp))
                    DrawerRow(tr("Recenti"), Icons.Rounded.History) {
                        onClose()
                        app.open("history")
                    }
                    DrawerRow(tr("Ascolta insieme"), Icons.Rounded.Group) {
                        onClose()
                        app.openRoom()
                    }
                    DrawerRow(tr("Impostazioni e privacy"), Icons.Outlined.Settings) {
                        onClose()
                        app.open("settings")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileHeader(onClick: () -> Unit) {
    val details by Account.details.collectAsStateWithLifecycle()
    val letter = profileLetter()
    val name = details?.name?.trim().orEmpty()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(avatarTint(letter)), contentAlignment = Alignment.Center) {
            Text(letter, color = Color.Black, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name.ifEmpty { tr("Seaglass") }, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tr("Visualizza profilo"), color = Secondary, fontSize = 15.sp)
        }
    }
}

@Composable
private fun DrawerRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, modifier = Modifier.size(26.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}
