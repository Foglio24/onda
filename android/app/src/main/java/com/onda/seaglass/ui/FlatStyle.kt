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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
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
    InterfaceStyle.ONDA -> if (hasSong) 148.dp else 78.dp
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
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = navBottom + 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AnimatedVisibility(state.current != null, enter = fadeIn() + slideInVertically { it }, exit = fadeOut()) {
            MaterialYouMiniPlayer(onOpenPlayer)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f, fill = false).height(60.dp).clip(CircleShape).background(colors.surfaceContainerHigh).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                MaterialNavTab(tr("Home"), Icons.Rounded.Home, selected == "home", Modifier.weight(1f, fill = false)) { onSelect("home") }
                MaterialNavTab(tr("Libreria"), Icons.Rounded.LibraryMusic, selected == "library", Modifier.weight(1f, fill = false)) { onSelect("library") }
            }
            val search = selected == "search"
            Box(
                Modifier.size(60.dp).clip(CircleShape)
                    .background(if (search) colors.primaryContainer else colors.surfaceContainerHigh)
                    .clickable(role = Role.Tab) { onSelect("search") }
                    .semantics { this.selected = search },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Search, tr("Cerca"), tint = if (search) colors.onPrimaryContainer else colors.onSurface, modifier = Modifier.size(25.dp))
            }
        }
    }
}

@Composable
private fun MaterialNavTab(title: String, icon: ImageVector, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val foreground = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant
    Row(
        modifier.height(48.dp).clip(CircleShape)
            .background(if (active) colors.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick).semantics { selected = active }
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (active) Icon(icon, null, tint = foreground, modifier = Modifier.size(21.dp))
        Text(title, style = MaterialTheme.typography.labelLarge, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MaterialYouMiniPlayer(onOpen: () -> Unit) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    val progress by rememberSongProgress()
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(62.dp).clip(CircleShape)
            .background(scheme.primaryContainer).clickable(onClick = onOpen).swipeUpToOpen(onOpen)
            .padding(start = 7.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(49.dp).drawBehind {
                val border = 3.dp.toPx()
                val inset = Offset(border / 2f, border / 2f)
                val ring = Size(size.width - border, size.height - border)
                val stroke = Stroke(border, cap = StrokeCap.Round)
                drawArc(scheme.onPrimaryContainer.copy(alpha = 0.22f), -90f, 360f, false, inset, ring, style = stroke)
                if (progress > 0) drawArc(scheme.onPrimaryContainer, -90f, 360f * progress, false, inset, ring, style = stroke)
            },
            contentAlignment = Alignment.Center,
        ) {
            Artwork(track.mediumArtwork, Modifier.size(39.dp), CircleShape)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp)) {
            Text(track.title, style = MaterialTheme.typography.titleSmall, color = scheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = scheme.onPrimaryContainer.copy(alpha = 0.76f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MaterialMiniControl(Icons.Rounded.SkipPrevious, tr("Brano precedente"), onClick = PlayerController::previous)
        MaterialMiniControl(
            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            tr("Riproduci o metti in pausa"), primary = true, onClick = PlayerController::toggle,
        )
        MaterialMiniControl(Icons.Rounded.SkipNext, tr("Brano successivo"), onClick = PlayerController::next)
    }
}

@Composable
private fun MaterialMiniControl(icon: ImageVector, title: String, primary: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick, Modifier.size(44.dp)) {
        Box(
            Modifier.size(36.dp).clip(CircleShape)
                .background(if (primary) colors.primary else colors.onPrimaryContainer.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, title, tint = if (primary) colors.onPrimary else colors.onPrimaryContainer, modifier = Modifier.size(21.dp))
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
    if (LocalStyle.current == InterfaceStyle.ONDA && title != null) {
        val colors = MaterialTheme.colorScheme
        Row(
            modifier.fillMaxWidth().background(colors.surfaceContainerLow).padding(top = top).heightIn(min = 60.dp)
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            middle()
            trailing()
            ProfileButton()
        }
        return
    }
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
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val colors = MaterialTheme.colorScheme
    val foreground = if (!material) {
        if (selected) palette.onAccent else palette.text
    } else if (selected) colors.onPrimaryContainer else colors.onSurface
    Text(
        title,
        color = foreground,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (material) {
                if (selected) colors.primaryContainer else colors.surfaceContainerHigh
            } else if (selected) palette.accent else palette.pill)
            .clickable(onClick = onClick, role = Role.Button)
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
            if (onda) Text(title, style = MaterialTheme.typography.headlineSmall, color = palette.accent, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showAll != null) {
            if (onda) {
                val colors = MaterialTheme.colorScheme
                Box(
                    Modifier.size(width = 44.dp, height = 38.dp).clip(CircleShape).background(colors.primaryContainer)
                        .clickable(onClick = showAll),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, tr("Mostra tutto"), tint = colors.onPrimaryContainer)
                }
            } else {
                Text(
                    tr("Mostra tutto"), color = palette.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).clickable(onClick = showAll).padding(6.dp),
                )
            }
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
