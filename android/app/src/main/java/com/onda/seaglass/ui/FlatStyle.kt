package com.onda.seaglass.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import kotlin.math.abs

// The flat styles' own pieces: Classico's
// bottom bar and mini player in the cover's colour, Material You's tonal navigation and player,
// and what both share: the header with the profile, the filter pills, the profile menu.

/** The tabs of the flat styles, in the iPhone's order: the settings are behind the profile. */
val FlatTabs = listOf("home", "search", "library")

/** The space the pages leave at their bottom for the flat styles' bar (and the mini player). */
fun flatReserved(style: InterfaceStyle, hasSong: Boolean): Dp = when (style) {
    InterfaceStyle.ONDA -> if (hasSong) 154.dp else 80.dp
    else -> if (hasSong) 122.dp else 58.dp
}

// MARK: Backgrounds

/** The page behind everything with the current appearance's background. */
@Composable
fun PageBackground(modifier: Modifier = Modifier) {
    if (LocalStyle.current.isFlat) FlatBackground(modifier) else BrowseBackground(modifier)
}

/** The flat styles use their base surface beneath pages and dialogs. */
@Composable
fun FlatBackground(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Background))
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
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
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

// MARK: Material You navigation

@Composable
fun MaterialYouBottomBar(selected: String, navBottom: Dp, onSelect: (String) -> Unit, onOpenPlayer: () -> Unit) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(state.current != null, enter = fadeIn() + slideInVertically { it }, exit = fadeOut()) {
            MaterialYouMiniPlayer(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), onOpenPlayer)
        }
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            windowInsets = WindowInsets(bottom = navBottom),
        ) {
            val tabs = listOf(
                Triple("home", tr("Home"), Icons.Rounded.Home),
                Triple("search", tr("Cerca"), Icons.Rounded.Search),
                Triple("library", tr("La tua libreria"), Icons.Rounded.GridView),
            )
            for ((route, title, icon) in tabs) {
                NavigationBarItem(
                    selected = route == selected,
                    onClick = { onSelect(route) },
                    icon = { Icon(icon, null) },
                    label = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

@Composable
private fun MaterialYouMiniPlayer(modifier: Modifier, onOpen: () -> Unit) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    val progress by rememberSongProgress()
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .background(scheme.surfaceContainerHigh).clickable(onClick = onOpen).swipeUpToOpen(onOpen),
    ) {
        Row(
            Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Artwork(track.mediumArtwork, Modifier.size(44.dp), MaterialTheme.shapes.medium)
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalIconButton(onClick = PlayerController::toggle) {
                Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, tr("Riproduci o metti in pausa"))
            }
            IconButton(onClick = PlayerController::next) {
                Icon(Icons.Rounded.SkipNext, tr("Brano successivo"))
            }
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(3.dp),
            color = scheme.primary,
            trackColor = scheme.surfaceContainerHighest,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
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
    val colors = MaterialTheme.colorScheme
    val description = tr("Profilo")
    Box(
        Modifier
            .size(if (onda) 34.dp else 32.dp)
            .clip(CircleShape)
            .background(if (onda) colors.tertiaryContainer else avatarTint(letter))
            .clickable { app.openProfile() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letter, color = if (onda) colors.onTertiaryContainer else Color.Black,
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
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        FilterChip(selected = selected, onClick = onClick, label = { Text(title, maxLines = 1) })
        return
    }
    val palette = LocalPalette.current
    Text(
        title,
        color = if (selected) palette.onAccent else palette.text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) palette.accent else palette.pill)
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** A section title of the flat styles: the title on the left, "Mostra tutto" on the right. */
@Composable
fun ClassicSectionHeader(title: String, modifier: Modifier = Modifier, showAll: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    Row(modifier.fillMaxWidth().padding(horizontal = if (onda) 20.dp else 16.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (onda) Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
