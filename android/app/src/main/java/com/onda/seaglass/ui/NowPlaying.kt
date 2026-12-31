package com.onda.seaglass.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.Image
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Size
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.LyricLine
import com.onda.seaglass.data.LyricsState
import com.onda.seaglass.data.LyricsTranslator
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.Streams
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration
import com.onda.seaglass.playback.PlaybackEvents
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.room.ListenTogether
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity

private enum class Panel { ARTWORK, LYRICS, QUEUE }

/**
 * The player, full screen, with lyrics and the queue. Seaglass's is always dark, the artwork's colours
 * behind glass controls; the flat styles' follows the light or dark mode, from the cover's colour in Classico and tonal containers in Material You.
 */
@Composable
fun NowPlayingScreen(startWithLyrics: Boolean, onClose: () -> Unit) {
    val style = LocalStyle.current
    if (style == InterfaceStyle.ONDA) {
        PlayerScreen(startWithLyrics, onClose)
        return
    }
    val palette = LocalPalette.current
    val playerPalette = remember(style, palette) { if (style.isFlat) palette else Palettes.seaglass(true, palette.accent) }
    StyledTheme(style, playerPalette) { PlayerScreen(startWithLyrics, onClose) }
}

@Composable
private fun PlayerScreen(startWithLyrics: Boolean, onClose: () -> Unit) {
    // Composed after the pages, so Back closes the player before it leaves a page.
    BackHandler(onBack = onClose)
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val track = state.current ?: return
    val haze = rememberHazeState()
    var panel by remember { mutableStateOf(if (startWithLyrics) Panel.LYRICS else Panel.ARTWORK) }
    // Back from the lyrics or the queue goes back to the cover first (composed after the one above, so
    // it comes first while it's on).
    BackHandler(enabled = panel != Panel.ARTWORK) { panel = Panel.ARTWORK }
    // In a room the queue is everyone's, and it's on the room's page: the player's own doesn't say who added what.
    val app = LocalApp.current
    val inRoom = ListenTogether.state.collectAsStateWithLifecycle().value.info != null
    LaunchedEffect(inRoom) { if (inRoom && panel == Panel.QUEUE) panel = Panel.ARTWORK }
    val onPanel: (Panel) -> Unit = { if (it == Panel.QUEUE && inRoom) app.openRoom() else panel = if (panel == it) Panel.ARTWORK else it }
    var menu by remember { mutableStateOf(false) }
    var timer by remember { mutableStateOf(false) }
    val showMenu: () -> Unit = { menu = true }
    val showTimer: () -> Unit = { timer = true }
    // Pulled down anywhere (the artwork, the title, the controls' empty space) the player follows
    // the finger and closes past a quarter of the screen or with a flick, as the iPhone's card.
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val velocity = remember { VelocityTracker() }
    var screenHeight by remember { mutableFloatStateOf(1f) }
    val close by rememberUpdatedState(onClose)
    /** Let go after a pull of [distance]: closes past a quarter of the screen or with a flick, else springs back. */
    fun release(distance: Float, speed: Float) {
        if (distance > screenHeight * 0.25f || (speed > 1500f && distance > 0f)) {
            close()
        } else {
            scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f)) }
        }
    }
    // The classic player scrolls down to its cards: pulled down at its top, the player follows the finger as
    // from anywhere else; scrolled into the cards, a drag down scrolls back first.
    val pullDown = remember {
        object : NestedScrollConnection {
            var pulled = 0f
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pulled <= 0f || available.y >= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                val used = maxOf(available.y, -pulled)
                pulled += used
                val to = pulled
                scope.launch { drag.snapTo(to) }
                return Offset(0f, used)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                pulled += available.y
                val to = pulled
                scope.launch { drag.snapTo(to) }
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pulled <= 0f) return Velocity.Zero
                val distance = pulled
                pulled = 0f
                release(distance, available.y)
                return available
            }
        }
    }
    val lyrics = rememberPlayerLyrics(track)

    // Read only by the timeline and the lyrics, so the rest of the player doesn't redraw with it.
    val positionState = remember { mutableLongStateOf(PlayerController.positionMs) }
    val position = remember { { positionState.longValue } }
    LaunchedEffect(state.isPlaying, track.videoId) {
        while (true) {
            positionState.longValue = PlayerController.positionMs
            if (!state.isPlaying) break
            delay(200)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { screenHeight = it.height.toFloat().coerceAtLeast(1f) }
            .graphicsLayer {
                translationY = drag.value
                val progress = (drag.value / size.height).coerceIn(0f, 1f)
                shape = RoundedCornerShape((progress * 160f).coerceAtMost(36f).dp)
                clip = drag.value > 0f
            }
            .background(Background)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { velocity.resetTracking() },
                    onDragEnd = { release(drag.value, velocity.calculateVelocity().y) },
                    onDragCancel = { scope.launch { drag.animateTo(0f) } },
                ) { change, amount ->
                    change.consume()
                    val next = (drag.value + amount).coerceAtLeast(0f)
                    velocity.addPosition(change.uptimeMillis, Offset(0f, next))
                    scope.launch { drag.snapTo(next) }
                }
            },
    ) {
        if (LocalStyle.current.isFlat) FlatPlayerBackground(panel == Panel.LYRICS) else PlayerBackground(haze)
        CompositionLocalProvider(LocalHazeState provides haze) {
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))) {
                val wide = maxWidth > maxHeight && maxWidth >= 600.dp
                val style = LocalStyle.current
                val flat = style.isFlat
                // Classico can show the next card at the foot of the screen.
                val foot = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
                val scrolls = flat && !wide && panel == Panel.ARTWORK
                val edgeToEdgePage = scrolls && style == InterfaceStyle.CLASSIC
                // Upright on a tablet the player keeps a phone's proportions, centred, as on the iPad.
                Column(
                    (if (wide) Modifier.fillMaxSize() else Modifier.fillMaxHeight().widthIn(max = 620.dp).fillMaxWidth().align(Alignment.TopCenter))
                        .padding(bottom = if (edgeToEdgePage) 0.dp else foot),
                ) {
                    // In the flat styles the lyrics and the queue have no button of their own to close them
                    // with: the chevron takes them back to the cover, as on the iPhone.
                    TopBar(
                        onClose = if (flat && panel != Panel.ARTWORK) ({ panel = Panel.ARTWORK }) else onClose,
                        source = state.source, onMenu = showMenu,
                    )
                    if (wide) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                PanelContent(panel, track, position, state, lyrics) { panel = Panel.LYRICS }
                            }
                            Spacer(Modifier.width(32.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                                Controls(track, position, state, panel, lyrics, wide = true, onPanel = onPanel, onMenu = showMenu, onTimer = showTimer)
                            }
                        }
                    } else if (scrolls) {
                        val scrollInset = if (edgeToEdgePage) foot else 0.dp
                        ClassicPlayerPage(track, position, state, lyrics, pullDown, scrollInset, Modifier.weight(1f), onPanel, showMenu, showTimer)
                    } else {
                        // Over Seaglass's lyrics and queue the song is a small header, and the room is theirs.
                        val compact = !flat && panel != Panel.ARTWORK
                        if (compact) CompactHeader(track, panel, lyrics, Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
                        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                            PanelContent(panel, track, position, state, lyrics) { panel = Panel.LYRICS }
                        }
                        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp)) {
                            Controls(track, position, state, panel, lyrics, title = !compact, onPanel = onPanel, onMenu = showMenu, onTimer = showTimer)
                        }
                    }
                }
            }
            PlayerOptions(
                track, lyrics, menu, onMenuDismiss = { menu = false },
                timerDialog = timer, onShowTimer = showTimer, onTimerDismiss = { timer = false },
            )
        }
    }
}

/** For the CI screenshots: the next classic player opens scrolled down to its cards. */
internal object PlayerLaunch {
    @Volatile var showCards = false
}

/**
 * The classic styles' player, laid out as the common streaming apps': the cover and the controls fill the
 * screen, and it scrolls down to the lyrics' preview, the next songs, the artist and the credits, as on the
 * iPhone. The scroll is as wide as the screen with the margins inside it, so it never clips the cover's
 * shadow; scrolled, the page fades out under the header. In Classico the lyrics' card shows its top at the
 * foot of the screen, so one sees there is more below; not with the lines already under the cover. [foot] is
 * the system bar's height, over which the page goes on.
 */
/** Between the cards of the classic styles' player. */
private val PageGap = 18.dp

@Composable
private fun ClassicPlayerPage(
    track: Track,
    position: () -> Long,
    state: PlayerController.State,
    lyrics: PlayerLyrics,
    pullDown: NestedScrollConnection,
    foot: Dp,
    modifier: Modifier = Modifier,
    onPanel: (Panel) -> Unit,
    onMenu: () -> Unit,
    onTimer: () -> Unit,
) {
    val scroll = rememberScrollState()
    val inPlayer by Prefs.lyricsInPlayer.flow.collectAsStateWithLifecycle()
    val episode = track.isPodcastEpisode
    val peeks = LocalStyle.current == InterfaceStyle.CLASSIC && !inPlayer && !episode
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // The card's 74 points include a thin gesture bar, not three buttons.
        val page = maxHeight - if (peeks) 74.dp + PageGap + (foot - 34.dp).coerceAtLeast(0.dp) else foot
        LaunchedEffect(Unit) {
            if (PlayerLaunch.showCards) {
                PlayerLaunch.showCards = false
                // Once the cards have loaded (the lyrics, the artist), to the foot of the page.
                delay(6_000)
                scroll.scrollTo(scroll.maxValue)
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val fade = minOf(24.dp.toPx(), scroll.value.toFloat())
                    if (fade > 0f) {
                        drawRect(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fade),
                            size = Size(size.width, fade), blendMode = BlendMode.DstIn,
                        )
                    }
                }
                .nestedScroll(pullDown)
                .verticalScroll(scroll)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(PageGap),
        ) {
            Column(Modifier.height(page)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PanelContent(Panel.ARTWORK, track, position, state, lyrics) { onPanel(Panel.LYRICS) }
                }
                Column(Modifier.padding(bottom = 12.dp)) {
                    Controls(track, position, state, Panel.ARTWORK, lyrics, onPanel = onPanel, onMenu = onMenu, onTimer = onTimer)
                }
            }
            if (!episode) LyricsPreviewCard(lyrics, position) { onPanel(Panel.LYRICS) }
            UpNextCard(state.upNext) { onPanel(Panel.QUEUE) }
            if (!episode) SongCards(track)
            Spacer(Modifier.height(6.dp + foot))
        }
    }
}

/**
 * The artwork, blurred and enlarged behind everything (and refracted by the glass controls), under its own
 * colour. Blurred once per song (see [com.onda.seaglass.playback.CoverTones]), so it's there on every
 * Android version and costs nothing while the player opens.
 */
@Composable
private fun PlayerBackground(haze: HazeState) {
    val playing by PlayerController.artworkTone.collectAsStateWithLifecycle()
    val color by animateColorAsState(playing?.tint ?: LocalAccent.current, tween(800), label = "tint")
    Box(Modifier.fillMaxSize().hazeSource(haze).background(Color.Black)) {
        Crossfade(playing, Modifier.fillMaxSize(), tween(800), label = "backdrop") { tone ->
            if (tone != null) {
                Image(
                    tone.backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.65f,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(color.copy(alpha = 0.75f), mixBlack(color, 0.35f).copy(alpha = 0.5f), Color.Black.copy(alpha = 0.72f)),
                ),
            ),
        )
    }
}

/**
 * The flat styles' player background uses artwork in Classico and tonal theme surfaces in Material You.
 */
@Composable
private fun FlatPlayerBackground(lyrics: Boolean) {
    val palette = LocalPalette.current
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        val scheme = MaterialTheme.colorScheme
        val cover by PlayerController.artworkColor.collectAsStateWithLifecycle()
        val artworkColors by Prefs.artworkColors.collectAsStateWithLifecycle()
        val tint by animateColorAsState(
            (if (artworkColors) cover else null) ?: scheme.primary, tween(650), label = "player cover tone",
        )
        val backdrop = Brush.verticalGradient(
            0f to mix(scheme.surfaceContainerHigh, tint, if (palette.dark) 0.42f else 0.23f),
            0.5f to mix(scheme.surface, tint, if (lyrics) 0.14f else 0.27f),
            1f to mix(scheme.surface, tint, 0.09f),
        )
        Box(Modifier.fillMaxSize().background(backdrop))
        return
    }
    val cover by PlayerController.artworkColor.collectAsStateWithLifecycle()
    val color by animateColorAsState(cover ?: Color(0xFF5A5A62), tween(800), label = "player")
    Box(
        Modifier.fillMaxSize().background(palette.background).background(
            when {
                lyrics -> androidx.compose.ui.graphics.SolidColor(mixBlack(color, 0.2f))
                palette.dark -> Brush.verticalGradient(listOf(mixBlack(color, 0.12f), mixBlack(color, 0.5f), mixBlack(color, 0.8f)))
                else -> Brush.verticalGradient(listOf(mix(color, Color.White, 0.5f), mix(color, Color.White, 0.72f), mix(color, Color.White, 0.88f)))
            },
        ),
    )
}

/** The player's buttons' surface: glass in Seaglass's style, a faint fill of the text's colour in the flat ones. */
@Composable
private fun PlayerChrome(modifier: Modifier, corner: Dp, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    if (LocalStyle.current.isFlat) {
        val tone = if (LocalStyle.current == InterfaceStyle.ONDA) MaterialTheme.colorScheme.surfaceContainerHigh else Ink.copy(alpha = 0.12f)
        Box(modifier.clip(RoundedCornerShape(corner)).background(tone), content = content)
    } else {
        GlassSurface(modifier, corner = corner, content = content)
    }
}

@Composable
private fun TopBar(onClose: () -> Unit, source: String, onMenu: () -> Unit) {
    val app = LocalApp.current
    val material = LocalStyle.current == InterfaceStyle.ONDA
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (material) 24.dp else if (LocalStyle.current.isFlat) 12.dp else 20.dp, vertical = if (material) 8.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TopButton(Icons.Rounded.KeyboardArrowDown, tr("Chiudi player"), onClose)
        val room = ListenTogether.state.collectAsStateWithLifecycle().value.info
        if (room != null) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { RoomChip(room, onOpen = app::openRoom) }
        } else {
            // What plays: the playlist, the album, the mix; a song on its own has only "In riproduzione".
            Text(
                if (material) source else source.ifEmpty { tr("In riproduzione") }, Modifier.weight(1f), fontSize = 13.sp,
                color = if (LocalStyle.current == InterfaceStyle.ONDA) MaterialTheme.colorScheme.onSurfaceVariant else Ink.copy(alpha = 0.8f),
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        if (material) {
            OutputButton(showName = false, Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f), CircleShape))
        } else {
            TopButton(Icons.Rounded.MoreHoriz, tr("Altro"), onMenu)
        }
    }
}

@Composable
private fun PlayerOptions(
    track: Track, lyrics: PlayerLyrics, menu: Boolean, onMenuDismiss: () -> Unit,
    timerDialog: Boolean, onShowTimer: () -> Unit, onTimerDismiss: () -> Unit,
) {
    val app = LocalApp.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var equalizerSheet by remember { mutableStateOf(false) }
    var karaokeDialog by remember { mutableStateOf(false) }
    val timer by PlayerController.sleepTimer.collectAsStateWithLifecycle()
    // The song's actions, then the player's own, as on the iPhone: the sleep timer, the
    // equalizer and the karaoke.
    if (menu) {
        TrackMenu(
            track = track, playlistId = null, playlistIndex = null,
            onDismiss = onMenuDismiss,
            onShare = { shareTrack(context, it) },
            onArtist = { scope.launch { openArtist(app, it) } },
        ) { dismiss ->
            MenuItem(Icons.Rounded.Bedtime, tr("Timer di spegnimento") + (timer?.let { " · " + timerLabel(it) } ?: ""), {
                dismiss()
                onShowTimer()
            })
            MenuItem(Icons.Rounded.Group, tr("Ascolta insieme"), {
                dismiss()
                app.openRoom()
            })
            if (!track.isPodcastEpisode) MenuItem(Icons.Rounded.Lyrics, tr("Fonte del testo"), {
                dismiss()
                lyrics.openSources()
            })
            if (lyrics.lines.any { it.isNotBlank() }) {
                MenuItem(Icons.Rounded.FormatQuote, tr("Condividi una strofa"), {
                    dismiss()
                    lyrics.sharing = true
                })
            }
            MenuItem(Icons.Rounded.Equalizer, tr("Equalizzatore"), {
                dismiss()
                equalizerSheet = true
            })
            if (!track.isPodcastEpisode) MenuItem(Icons.Rounded.Mic, tr("Karaoke AI"), {
                dismiss()
                if (openKaraoke()) karaokeDialog = true
            })
        }
    }
    if (timerDialog) SleepTimerDialog(onTimerDismiss)
    if (equalizerSheet) EqualizerSheet { equalizerSheet = false }
    if (karaokeDialog) KaraokeDialog { karaokeDialog = false }
    if (lyrics.choosing) LyricsSourceSheet(lyrics)
    LyricsDraft.open?.let { LyricsEditor(it, lyrics) }
    VerseSharing(track, lyrics)
}

/** Closing the player and its menu: round glass in Seaglass's style, in Classico the bare symbol. */
@Composable
private fun TopButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    val touch = Modifier.clip(CircleShape).clickable(onClick = onClick)
    if (LocalStyle.current == InterfaceStyle.CLASSIC) {
        Box(Modifier.size(44.dp).then(touch), contentAlignment = Alignment.Center) { Icon(icon, description, tint = Ink, modifier = Modifier.size(28.dp)) }
    } else {
        PlayerChrome(Modifier.size(44.dp).then(touch), corner = 22.dp) { Icon(icon, description, Modifier.align(Alignment.Center), tint = Ink) }
    }
}

/** The heart: on a disc of glass in Seaglass's style; in Classico a plus that becomes a green tick. */
@Composable
private fun LikeButton(track: Track) {
    val liked by Library.liked.collectAsStateWithLifecycle()
    val on = liked.any { it.videoId == track.videoId }
    val style = LocalStyle.current
    val classic = style == InterfaceStyle.CLASSIC
    val touch = Modifier.clip(CircleShape).clickable { Library.toggleLike(track) }.semantics { selected = on }
    val symbol: @Composable (Modifier) -> Unit = {
        Icon(
            when {
                classic -> if (on) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline
                on -> Icons.Rounded.Favorite
                else -> Icons.Rounded.FavoriteBorder
            },
            tr("Mi piace"), it.size(if (style == InterfaceStyle.SEAGLASS) 24.dp else 28.dp),
            tint = if (!on) Ink else if (style == InterfaceStyle.SEAGLASS) SystemColors.pink else LocalAccent.current,
        )
    }
    if (style == InterfaceStyle.SEAGLASS) PlayerChrome(Modifier.size(46.dp).then(touch), corner = 23.dp) { symbol(Modifier.align(Alignment.Center)) }
    else Box(Modifier.size(48.dp).then(touch), contentAlignment = Alignment.Center) { symbol(Modifier) }
}

/** The lyrics' translation, where the heart is elsewhere, on a lighter disc while it shows. */
@Composable
private fun TranslateButton(lyrics: PlayerLyrics) {
    val on = lyrics.showTranslation
    PlayerChrome(Modifier.size(46.dp).clip(CircleShape).clickable { lyrics.toggle() }.semantics { selected = on }, corner = 23.dp) {
        Box(Modifier.fillMaxSize().background(Ink.copy(alpha = if (on) 0.22f else 0f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Translate, tr(if (on) "Nascondi traduzione" else "Mostra traduzione"), tint = Ink, modifier = Modifier.size(22.dp))
        }
    }
}

/** What goes beside the title: over Seaglass's lyrics their translation (the heart stays in "···"), else the heart. */
@Composable
private fun TitleButton(track: Track, panel: Panel, lyrics: PlayerLyrics) {
    // (An episode is kept by following its podcast.)
    if (track.isPodcastEpisode) return
    if (LocalStyle.current != InterfaceStyle.SEAGLASS || panel != Panel.LYRICS) LikeButton(track)
    else if (lyrics.lines.any { it.isNotBlank() }) TranslateButton(lyrics)
}

/** The song over Seaglass's lyrics and queue: its cover small, its name. */
@Composable
private fun CompactHeader(track: Track, panel: Panel, lyrics: PlayerLyrics, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Artwork(track.largeArtwork, Modifier.size(56.dp), RoundedCornerShape(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(track.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, fontSize = 15.sp, color = Ink.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TitleButton(track, panel, lyrics)
    }
}

@Composable
private fun PanelContent(
    panel: Panel,
    track: Track,
    position: () -> Long,
    state: PlayerController.State,
    lyrics: PlayerLyrics,
    onOpenLyrics: () -> Unit,
) {
    val inPlayer by Prefs.lyricsInPlayer.flow.collectAsStateWithLifecycle()
    AnimatedContent(panel, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "panel") { shown ->
        when (shown) {
            Panel.ARTWORK -> Column(Modifier.fillMaxSize()) {
                val material = LocalStyle.current == InterfaceStyle.ONDA
                val scale by animateFloatAsState(if (material || state.isPlaying) 1f else 0.86f, label = "artwork")
                val corner = RoundedCornerShape(
                    when (LocalStyle.current) {
                        InterfaceStyle.SEAGLASS -> 38.dp
                        InterfaceStyle.CLASSIC -> 12.dp
                        InterfaceStyle.ONDA -> 14.dp
                    },
                )
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Artwork(
                        track.largeArtwork,
                        Modifier
                            .widthIn(max = 520.dp)
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .scale(scale)
                            .then(if (material) Modifier else Modifier.shadow(24.dp, corner, ambientColor = Color.Black, spotColor = Color.Black)),
                        corner,
                    )
                }
                // "Anteprima nel player": its room stays, empty, while there are no synced lyrics, so the cover
                // keeps its size from one song to the next.
                if (inPlayer) PlayerLyricLines(lyrics.lyrics, position, onOpenLyrics, Modifier.padding(top = 16.dp))
            }
            Panel.LYRICS -> if (track.isPodcastEpisode) EpisodeNotes(track, position) else LyricsPanel(lyrics, position)
            Panel.QUEUE -> QueuePanel(state)
        }
    }
}

@Composable
private fun Controls(
    track: Track,
    position: () -> Long,
    state: PlayerController.State,
    panel: Panel,
    lyrics: PlayerLyrics,
    wide: Boolean = false,
    title: Boolean = true,
    onPanel: (Panel) -> Unit,
    onMenu: () -> Unit,
    onTimer: () -> Unit,
) {
    val app = LocalApp.current
    val seaglass = LocalStyle.current == InterfaceStyle.SEAGLASS
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val episode = track.isPodcastEpisode

    // Seaglass's says it between the times.
    if (!seaglass && !episode) KaraokeBadge(Modifier.padding(bottom = 10.dp))
    if (title) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (material && panel == Panel.LYRICS) Artwork(track.mediumArtwork, Modifier.size(44.dp), RoundedCornerShape(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title, fontSize = if (LocalStyle.current == InterfaceStyle.ONDA) 22.sp else 26.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.basicMarquee(),
            )
            Text(
                track.artist, fontSize = 17.sp, color = Ink.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable {
                    val page = if (episode) track.podcastId?.ifEmpty { null }?.let { "podcast/$it" } else track.artistId?.let { "artist/$it" }
                    if (page != null) app.open(page) else app.showMenu(track)
                },
            )
        }
        if (material && panel == Panel.ARTWORK && !com.onda.seaglass.data.LocalMusic.isLocal(track.videoId)) {
            val context = androidx.compose.ui.platform.LocalContext.current
            TopButton(Icons.Rounded.Share, tr("Condividi")) { shareTrack(context, track) }
        }
        TitleButton(track, panel, lyrics)
    }
    Spacer(Modifier.height(16.dp))
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Scrubber(position, state.durationMs, track.videoId)
        Spacer(Modifier.height(12.dp))
        // Seaglass's: back, play and forward alone; the rest is in the capsule under them.
        if (episode) {
            EpisodeControls(state.isPlaying, state.isBuffering && state.isPlaying)
        } else if (material) {
            MaterialTransport(state)
        } else if (seaglass) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(30.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = PlayerController::previous, modifier = Modifier.size(64.dp)) {
                    Icon(Icons.Rounded.FastRewind, tr("Brano precedente"), modifier = Modifier.size(46.dp))
                }
                PlayButton(state.isPlaying, state.isBuffering && state.isPlaying)
                IconButton(onClick = PlayerController::next, modifier = Modifier.size(64.dp)) {
                    Icon(Icons.Rounded.FastForward, tr("Brano successivo"), modifier = Modifier.size(46.dp))
                }
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = PlayerController::toggleShuffle) {
                ToggleLook(Icons.Rounded.Shuffle, tr("Casuale"), state.shuffle)
            }
            IconButton(onClick = PlayerController::previous, modifier = Modifier.size(64.dp)) {
                Icon(Icons.Rounded.SkipPrevious, tr("Brano precedente"), modifier = Modifier.size(44.dp))
            }
            PlayButton(state.isPlaying, state.isBuffering && state.isPlaying)
            IconButton(onClick = PlayerController::next, modifier = Modifier.size(64.dp)) {
                Icon(Icons.Rounded.SkipNext, tr("Brano successivo"), modifier = Modifier.size(44.dp))
            }
            IconButton(onClick = PlayerController::cycleRepeat) {
                ToggleLook(
                    if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    null, state.repeatMode != Player.REPEAT_MODE_OFF,
                )
            }
        }
    }
    if (material) {
        Spacer(Modifier.height(18.dp))
        MaterialPlayerControls(track, state, panel, onPanel, onMenu, onTimer)
    } else if (LocalStyle.current.isFlat) {
        // As the classic player on the iPhone and Spotify's: where the sound goes on the left (its name in
        // the accent), the tempo, share and the queue on the right; no pill. The lyrics are the card under
        // the player (and the lines under the cover); the sleep timer, the equalizer and the karaoke are in
        // "···".
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            OutputButton(showName = true, Modifier.weight(1f, fill = false))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Side by side there is no card under the player: the lyrics have their button.
                if (episode) {
                    FlatBarButton(Icons.AutoMirrored.Rounded.ListAlt, tr("Capitoli"), panel == Panel.LYRICS) { onPanel(Panel.LYRICS) }
                    SpeedButton()
                    // (Only while it is on: a repeat left on by the songs before starts the episode over.)
                    if (state.repeatMode != Player.REPEAT_MODE_OFF) FlatBarButton(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, tr("Ripeti"),
                        true, PlayerController::cycleRepeat,
                    )
                } else {
                    if (wide) FlatBarButton(Icons.Rounded.Lyrics, tr("Testi"), panel == Panel.LYRICS) { onPanel(Panel.LYRICS) }
                    TempoButton(track)
                }
                if (!com.onda.seaglass.data.LocalMusic.isLocal(track.videoId)) {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    FlatBarButton(Icons.Rounded.Share, tr("Condividi"), false) { shareTrack(context, track) }
                }
                FlatBarButton(Icons.AutoMirrored.Rounded.QueueMusic, tr("Coda"), panel == Panel.QUEUE) { onPanel(Panel.QUEUE) }
            }
        }
    } else {
        // As Seaglass's on the iPhone: everything that isn't back, play and forward in one capsule of glass.
        Spacer(Modifier.height(18.dp))
        PlayerChrome(Modifier.fillMaxWidth().height(60.dp), corner = 30.dp) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (episode) {
                    PanelButton(Icons.AutoMirrored.Rounded.ListAlt, tr("Capitoli"), panel == Panel.LYRICS) { onPanel(Panel.LYRICS) }
                    SpeedButton()
                } else {
                    PanelButton(Icons.Rounded.Lyrics, tr("Testi"), panel == Panel.LYRICS) { onPanel(Panel.LYRICS) }
                    PanelButton(Icons.Rounded.Shuffle, tr("Casuale"), state.shuffle, PlayerController::toggleShuffle)
                    TempoButton(track)
                }
                OutputButton(showName = false)
                // (An episode's shows only while it is on: a repeat left on by the songs before starts it over.)
                if (!episode || state.repeatMode != Player.REPEAT_MODE_OFF) PanelButton(
                    if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, tr("Ripeti"),
                    state.repeatMode != Player.REPEAT_MODE_OFF, PlayerController::cycleRepeat,
                )
                PanelButton(Icons.AutoMirrored.Rounded.QueueMusic, tr("Coda"), panel == Panel.QUEUE) { onPanel(Panel.QUEUE) }
            }
        }
    }
}

@Composable
private fun MaterialTransport(state: PlayerController.State) {
    val colors = MaterialTheme.colorScheme
    val label = tr(if (state.isPlaying) "Pausa" else "Riproduci")
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MaterialPlayerKey(Icons.Rounded.SkipPrevious, tr("Brano precedente"), Modifier.size(width = 58.dp, height = 66.dp),
            shape = CircleShape, onClick = PlayerController::previous)
        Row(
            Modifier.weight(1f).height(66.dp).clip(CircleShape).background(colors.inverseSurface)
                .clickable(onClick = PlayerController::toggle).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.isBuffering && state.isPlaying) {
                CircularProgressIndicator(Modifier.size(21.dp), color = colors.inverseOnSurface, strokeWidth = 2.dp)
            } else {
                Icon(
                    if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null,
                    tint = colors.inverseOnSurface, modifier = Modifier.size(24.dp),
                )
            }
            Text(label, color = colors.inverseOnSurface, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MaterialPlayerKey(Icons.Rounded.SkipNext, tr("Brano successivo"), Modifier.size(width = 58.dp, height = 66.dp),
            shape = CircleShape, onClick = PlayerController::next)
    }
}

@Composable
private fun MaterialPlayerControls(
    track: Track, state: PlayerController.State, panel: Panel, onPanel: (Panel) -> Unit, onMenu: () -> Unit, onTimer: () -> Unit,
) {
    val repeatOn = state.repeatMode != Player.REPEAT_MODE_OFF
    val repeatIcon = if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
    val episode = track.isPodcastEpisode
    val showRepeat = !episode || repeatOn
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.weight(1f).height(44.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MaterialPlayerKey(
                Icons.AutoMirrored.Rounded.QueueMusic, tr("Coda"), Modifier.weight(1f).fillMaxHeight(),
                shape = RoundedCornerShape(24.dp, 8.dp, 8.dp, 24.dp), active = panel == Panel.QUEUE,
            ) { onPanel(Panel.QUEUE) }
            MaterialPlayerKey(Icons.Rounded.Bedtime, tr("Timer di spegnimento"), Modifier.weight(1f).fillMaxHeight(), onClick = onTimer)
            if (!episode) {
                MaterialPlayerKey(
                    Icons.Rounded.Shuffle, tr("Casuale"), Modifier.weight(1f).fillMaxHeight(), active = state.shuffle,
                    onClick = PlayerController::toggleShuffle,
                )
            }
            MaterialPlayerKey(
                if (episode) Icons.AutoMirrored.Rounded.ListAlt else Icons.Rounded.Lyrics,
                tr(if (episode) "Capitoli" else "Testi"), Modifier.weight(1f).fillMaxHeight(), active = panel == Panel.LYRICS,
                shape = if (showRepeat) RoundedCornerShape(8.dp) else RoundedCornerShape(8.dp, 24.dp, 24.dp, 8.dp),
            ) { onPanel(Panel.LYRICS) }
            if (showRepeat) {
                MaterialPlayerKey(
                    repeatIcon, tr("Ripeti"), Modifier.weight(1f).fillMaxHeight(),
                    shape = RoundedCornerShape(8.dp, 24.dp, 24.dp, 8.dp), active = repeatOn,
                    onClick = PlayerController::cycleRepeat,
                )
            }
        }
        if (episode) SpeedButton() else TempoButton(track)
        MaterialPlayerKey(Icons.Rounded.MoreHoriz, tr("Altro"), Modifier.size(44.dp), shape = CircleShape, onClick = onMenu)
    }
}

@Composable
private fun MaterialPlayerKey(
    icon: ImageVector, title: String, modifier: Modifier, shape: Shape = RoundedCornerShape(8.dp),
    active: Boolean = false, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.clip(shape).background(if (active) colors.primary else colors.onSurface.copy(alpha = 0.13f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, title, tint = if (active) colors.onPrimary else colors.onSurface, modifier = Modifier.size(22.dp))
    }
}

/** A button of the classic player's bottom row: the bare symbol, in the accent while its panel is open. */
@Composable
private fun FlatBarButton(icon: ImageVector, description: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = if (selected) LocalAccent.current else Ink, modifier = Modifier.size(22.dp))
    }
}

/**
 * Play and pause, large: glass in Seaglass's style; in Classico a flat disc of the text's colour with the
 * symbol in the page's color; a filled primary action in Material You.
 */
@Composable
internal fun PlayButton(playing: Boolean, buffering: Boolean) {
    val style = LocalStyle.current
    val palette = LocalPalette.current
    val symbol: @Composable (Color, Dp) -> Unit = { tint, size ->
        if (buffering) {
            CircularProgressIndicator(color = tint, strokeWidth = 3.dp, modifier = Modifier.size(size * 0.75f))
        } else {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, tr("Riproduci o metti in pausa"), tint = tint, modifier = Modifier.size(size))
        }
    }
    when (style) {
        InterfaceStyle.ONDA -> FilledIconButton(
            onClick = PlayerController::toggle,
            modifier = Modifier.size(80.dp),
            shape = RoundedCornerShape(if (playing) 24.dp else 30.dp),
        ) { symbol(palette.onAccent, 40.dp) }
        InterfaceStyle.CLASSIC -> Box(
            Modifier.size(80.dp).padding(4.dp).clip(CircleShape).background(palette.text).clickable(onClick = PlayerController::toggle),
            contentAlignment = Alignment.Center,
        ) { symbol(palette.background, 40.dp) }
        else -> GlassSurface(Modifier.size(86.dp).clip(CircleShape), corner = 43.dp, tint = Ink.copy(alpha = 0.10f)) {
            Box(Modifier.fillMaxSize().clickable(onClick = PlayerController::toggle), contentAlignment = Alignment.Center) {
                symbol(Ink, 52.dp)
            }
        }
    }
}

/** The flat styles' shuffle and repeat: in the theme's colour with a dot under it when on. */
@Composable
private fun ToggleLook(icon: ImageVector, description: String?, on: Boolean) {
    val accent = LocalAccent.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, description, tint = if (on) accent else Ink.copy(alpha = 0.7f))
        Box(Modifier.padding(top = 2.dp).size(4.dp).clip(CircleShape).background(if (on) accent else Color.Transparent))
    }
}

/** A button of Seaglass's capsule: on a lighter disc while it's on. */
@Composable
private fun PanelButton(icon: ImageVector, description: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Ink.copy(alpha = if (on) 0.22f else 0f)).clickable(onClick = onClick).semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = Ink, modifier = Modifier.size(24.dp))
    }
}

/** Material You's progress line uses a high-contrast seek thumb and highlights upcoming overlaps. */
@Composable
private fun MaterialYouTrack(fraction: Float, scrubbing: Boolean, mark: Pair<Float, Float>?, markAlpha: Float) {
    val scheme = MaterialTheme.colorScheme
    val line by animateDpAsState(if (scrubbing) 8.dp else 6.dp, label = "track thickness")
    Canvas(Modifier.fillMaxWidth().height(24.dp)) {
        val middle = size.height / 2
        val thumbWidth = 4.dp.toPx()
        val x = (size.width * fraction).coerceIn(thumbWidth / 2, maxOf(thumbWidth / 2, size.width - thumbWidth / 2))
        val trackHeight = line.toPx()
        fun segment(color: Color, from: Float, to: Float) {
            if (to <= from) return
            drawRoundRect(
                color, topLeft = Offset(from, middle - trackHeight / 2), size = Size(to - from, trackHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackHeight / 2),
            )
        }
        val gap = 5.dp.toPx()
        segment(scheme.primary, 0f, x - gap)
        segment(scheme.surfaceContainerHighest, x + gap, size.width)
        mark?.let { (from, to) ->
            segment(scheme.tertiary.copy(alpha = markAlpha), maxOf(x + gap, size.width * from), size.width * to)
        }
        val thumbHeight = (if (scrubbing) 24.dp else 18.dp).toPx()
        drawRoundRect(
            scheme.primary, topLeft = Offset(x - thumbWidth / 2, middle - thumbHeight / 2),
            size = Size(thumbWidth, thumbHeight), cornerRadius = androidx.compose.ui.geometry.CornerRadius(thumbWidth / 2),
        )
    }
}

/** The transition's mark on the bar: the iPhone's cyan to purple. */
private val MarkColors = listOf(Color(0.39f, 0.82f, 1f), Color(0.75f, 0.35f, 0.95f))

/** The song's progress: drag or tap to move through it; the audio format sits in the middle. */
@Composable
internal fun Scrubber(positionOf: () -> Long, duration: Long, videoId: String) {
    val position = positionOf()
    var dragging by remember { mutableStateOf<Float?>(null) }
    var width by remember { mutableFloatStateOf(1f) }
    val fraction = dragging ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val height by animateDpAsState(if (dragging != null) 10.dp else 6.dp, label = "scrubber")
    // "Segna il mix sulla barra": where the transition into the next song will happen, from a minute before it,
    // under the part already played, as on the iPhone.
    val markOn by Prefs.transitionMark.flow.collectAsStateWithLifecycle()
    val transition by com.onda.seaglass.playback.TransitionInfo.mark.collectAsStateWithLifecycle()
    val mark = transition?.takeIf {
        markOn && duration > 0 && it.key.substringAfter(':') == videoId && it.end > it.start && position / 1000.0 >= it.start - 60
    }?.let { (it.start * 1000 / duration).toFloat().coerceIn(0f, 1f) to (it.end * 1000 / duration).toFloat().coerceIn(0f, 1f) }
    val markAlpha by animateFloatAsState(if (mark != null) 1f else 0f, tween(600), label = "mark")
    val density = androidx.compose.ui.platform.LocalDensity.current
    @Composable
    fun MarkBar() {
        val (from, to) = mark ?: return
        Box(
            Modifier
                .fillMaxHeight()
                .offset { IntOffset((width * from).roundToInt(), 0) }
                .width(with(density) { maxOf(4.dp.toPx(), (to - from) * width).toDp() })
                .graphicsLayer { alpha = markAlpha }
                .clip(CircleShape)
                .background(Brush.horizontalGradient(MarkColors)),
        )
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            // The bar's width from layout: a pointerInput block only starts at the first touch, so a
            // width read there left the knob (and the mix's mark) at the start until the bar was touched.
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(duration) {
                detectTapGestures { offset -> if (duration > 0) PlayerController.seek((offset.x / size.width * duration).toLong()) }
            }
            .pointerInput(duration) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> dragging = (offset.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragging?.let { if (duration > 0) PlayerController.seek((it * duration).toLong()) }
                        dragging = null
                    },
                    onDragCancel = { dragging = null },
                ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        when (LocalStyle.current) {
            InterfaceStyle.ONDA -> MaterialYouTrack(fraction, scrubbing = dragging != null, mark, markAlpha)
            InterfaceStyle.CLASSIC -> {
                // Classico: a thin line with a knob at where the song is.
                val line by animateDpAsState(if (dragging != null) 12.dp else 4.dp, label = "line")
                val knob by animateDpAsState(if (dragging != null) 16.dp else 12.dp, label = "knob")
                Box(Modifier.fillMaxWidth().height(line).clip(CircleShape).background(Ink.copy(alpha = 0.3f))) {
                    MarkBar()
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Ink))
                }
                Box(Modifier.offset { IntOffset(((width * fraction) - (knob / 2).toPx()).coerceAtLeast(0f).roundToInt(), 0) }.size(knob).clip(CircleShape).background(Ink))
            }
            else -> Box(Modifier.fillMaxWidth().height(height).clip(CircleShape).background(Ink.copy(alpha = 0.2f))) {
                MarkBar()
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Ink.copy(alpha = 0.9f)))
            }
        }
    }
    val shown = dragging?.let { (it * duration).toLong() } ?: position
    val there = com.onda.seaglass.cast.GoogleCast.state.collectAsStateWithLifecycle().value.place
    val format = if (there != null) tr("In ascolto su %@", there.name) else remember(videoId, duration) { Streams.current(videoId)?.label }
    // In Seaglass's style also the sleep timer and what the karaoke is doing, in the format's place.
    val timer by PlayerController.sleepTimer.collectAsStateWithLifecycle()
    val episode = PlayerController.state.collectAsStateWithLifecycle().value.current?.isPodcastEpisode == true
    val karaoke = karaokeNote().takeUnless { episode }
    val label = if (LocalStyle.current == InterfaceStyle.SEAGLASS && (timer != null || karaoke != null)) {
        listOfNotNull(timer?.let { "☾ " + timerLabel(it) }, karaoke).joinToString(" · ")
    } else {
        format
    }
    Row(Modifier.fillMaxWidth()) {
        Text(formatDuration(shown / 1000.0), fontSize = 12.sp, color = Ink.copy(alpha = 0.6f))
        Text(
            label.orEmpty(), Modifier.weight(1f), fontSize = 11.sp, color = Ink.copy(alpha = 0.45f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text("-" + formatDuration(((duration - shown) / 1000.0).coerceAtLeast(0.0)), fontSize = 12.sp, color = Ink.copy(alpha = 0.6f))
    }
}

@Composable
internal fun LyricsPanel(holder: PlayerLyrics, position: () -> Long) {
    val lyrics = holder.lyrics
    val lines = holder.lines
    LaunchedEffect(lines.isNotEmpty()) {
        // (Kept until a translation ends, so a song skipped meanwhile doesn't lose the check.)
        if (lines.isNotEmpty() && LyricsTranslator.translateOnOpen.value && !holder.showTranslation) holder.toggle()
    }
    Box(Modifier.fillMaxSize()) {
        val shown = holder.shownTranslation
        when (lyrics) {
            null, LyricsState.Loading -> Loading(Modifier.align(Alignment.Center))
            is LyricsState.Synced -> SyncedLyrics(lyrics, position, holder.latin, shown) { LyricsFooter(holder) }
            is LyricsState.Plain -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 56.dp)) {
                val material = LocalStyle.current == InterfaceStyle.ONDA
                lines.forEachIndexed { index, line ->
                    Text(
                        line, Modifier.fillMaxWidth(), fontSize = if (material) 28.sp else 20.sp,
                        fontWeight = FontWeight.SemiBold, lineHeight = if (material) 38.sp else 30.sp,
                        textAlign = if (material) TextAlign.Center else TextAlign.Unspecified,
                    )
                    listOfNotNull(holder.latin?.getOrNull(index), shown?.getOrNull(index)).filter { it.isNotBlank() }.forEach {
                        Text(it, fontSize = 16.sp, color = Ink.copy(alpha = 0.6f), lineHeight = 22.sp)
                    }
                }
                LyricsFooter(holder)
            }
            else -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Message(tr("Testo non disponibile"), tr("Nessuna fonte ha il testo di questo brano."))
                TextButton({ holder.edit() }) { Text(tr("Aggiungi il testo"), color = Ink) }
            }
        }
        if (LocalStyle.current == InterfaceStyle.SEAGLASS) {
            // The translation's button is in the header (see [TitleButton]); here only how it's going, and the
            // karaoke beside the words it's for, as Apple Music's Sing.
            holder.status?.let {
                Text(it, Modifier.align(Alignment.TopEnd).padding(top = 4.dp), fontSize = 12.sp, color = Ink.copy(alpha = 0.7f))
            }
            if (lines.any { it.isNotBlank() }) {
                PlayerChrome(Modifier.align(Alignment.BottomEnd).padding(bottom = 10.dp).clip(CircleShape), corner = 24.dp) { KaraokeButton() }
            }
        } else if (lines.any { it.isNotBlank() }) {
            Column(Modifier.align(Alignment.TopEnd).padding(top = 4.dp), horizontalAlignment = Alignment.End) {
                val control: @Composable () -> Unit = {
                    Row(
                        Modifier.clickable { holder.toggle() }.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Translate, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr(if (holder.showTranslation) "Nascondi traduzione" else "Mostra traduzione"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (LocalStyle.current == InterfaceStyle.ONDA) PlayerChrome(Modifier, corner = 18.dp) { control() }
                else GlassSurface(corner = 18.dp) { control() }
                holder.status?.let {
                    Text(it, fontSize = 12.sp, color = Ink.copy(alpha = 0.7f), modifier = Modifier.padding(top = 4.dp, end = 4.dp))
                }
            }
        }
    }
}

/** Under the last line: a verse to share, and where the lyrics come from, with the way to others and their timing. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LyricsFooter(holder: PlayerLyrics) {
    @Composable
    fun button(title: String, onClick: () -> Unit) = Text(
        title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink.copy(alpha = 0.7f),
        modifier = Modifier.clip(CircleShape).background(Ink.copy(alpha = 0.1f)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    )
    androidx.compose.foundation.layout.FlowRow(
        Modifier.padding(vertical = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        button(tr("Condividi una strofa")) { holder.sharing = true }
        button(tr("Fonte del testo")) { holder.openSources() }
    }
}

/**
 * The line being sung, its words lighting up one by one as they're sung. The time is read often only
 * here, only for a line timed by words and only while the music plays.
 */
@Composable
private fun sungWords(line: LyricLine): AnnotatedString {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    var sung by remember(line) { mutableIntStateOf(line.sungLength(PlayerController.positionMs / 1000.0)) }
    LaunchedEffect(line, state.isPlaying) {
        while (true) {
            sung = line.sungLength(PlayerController.positionMs / 1000.0)
            if (!state.isPlaying) break
            delay(40)
        }
    }
    val waiting = Ink.copy(alpha = 0.35f)
    return buildAnnotatedString {
        append(line.text)
        if (sung < line.text.length) addStyle(SpanStyle(color = waiting), sung, line.text.length)
    }
}

@Composable
private fun SyncedLyrics(lyrics: LyricsState.Synced, position: () -> Long, latin: List<String>?, translation: List<String>?, footer: @Composable () -> Unit) {
    // Changes only when the line does.
    val current by remember(lyrics) {
        derivedStateOf { lyrics.lines.indexOfLast { it.time <= position() / 1000.0 + 0.25 } }
    }
    val list = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val material = LocalStyle.current == InterfaceStyle.ONDA
        // The padding lets the first and last lines reach the reading position.
        LaunchedEffect(current) {
            list.animateScrollToItem(maxOf(current, 0))
        }
        val viewport = if (material) {
            Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.83f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            }
        } else {
            Modifier
        }
        LazyColumn(
            modifier = viewport,
            state = list,
            contentPadding = PaddingValues(top = maxHeight * (if (material) 0.34f else 0.2f), bottom = maxHeight * 0.75f),
        ) {
            itemsIndexed(lyrics.lines, key = { index, _ -> index }) { index, line ->
                val active = index == current
                val alpha by animateFloatAsState(if (active) 1f else if (material) 0.40f else 0.35f, label = "line")
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { PlayerController.seek((line.time * 1000).toLong().coerceAtLeast(0)) }
                        .padding(vertical = if (material) 14.dp else 10.dp, horizontal = if (material) 10.dp else 4.dp),
                ) {
                    Text(
                        if (active && line.words.isNotEmpty()) sungWords(line) else AnnotatedString(line.text.ifEmpty { "♪" }),
                        Modifier.fillMaxWidth(),
                        fontSize = if (material) 33.sp else 27.sp,
                        lineHeight = if (material) 41.sp else 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = Ink.copy(alpha = alpha),
                        textAlign = if (material) TextAlign.Center else TextAlign.Unspecified,
                    )
                    listOfNotNull(latin?.getOrNull(index), translation?.getOrNull(index)).filter { it.isNotBlank() }.forEach {
                        Text(
                            it, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
                            color = Ink.copy(alpha = alpha * 0.65f),
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            textAlign = if (material) TextAlign.Center else TextAlign.Unspecified,
                        )
                    }
                }
            }
            item { footer() }
        }
    }
}

@Composable
private fun QueuePanel(state: PlayerController.State) {
    val autoRadio by Prefs.autoRadio.collectAsStateWithLifecycle()
    val radioLoading by PlaybackEvents.radioLoading.collectAsStateWithLifecycle()
    val accent = LocalAccent.current
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val entries: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("Prossimi brani"), style = if (material) MaterialTheme.typography.titleLarge else SectionTitle,
                    modifier = Modifier.weight(1f),
                )
                if (state.upNext.isNotEmpty()) {
                    TextButton(onClick = PlayerController::clearUpNext) { Text(tr("Svuota"), color = accent) }
                }
            }
            // The next transition, as AutoMix planned it ("AutoMix · a tempo, 8 battute").
            val nextTransition by com.onda.seaglass.playback.TransitionInfo.next.collectAsStateWithLifecycle()
            nextTransition?.let {
                Text(it, fontSize = 13.sp, color = accent, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
            }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Radio automatica"), Modifier.weight(1f), fontSize = 15.sp, color = Ink.copy(alpha = 0.85f))
                if (radioLoading) CircularProgressIndicator(Modifier.size(18.dp).padding(end = 8.dp), color = accent, strokeWidth = 2.dp)
                Switch(
                    checked = autoRadio, onCheckedChange = Prefs::setAutoRadio,
                    colors = SwitchDefaults.colors(checkedTrackColor = accent),
                )
            }
            if (state.upNext.isEmpty()) {
                Message(
                    tr("La coda è vuota"),
                    if (autoRadio) tr("Con la radio automatica arriveranno brani simili.") else tr("Aggiungi brani dal menu ··· di ogni canzone."),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
                    itemsIndexed(state.upNext, key = { index, track -> "$index" + track.videoId }) { offset, track ->
                        val index = state.index + 1 + offset
                        Row(
                            Modifier.fillMaxWidth().clickable { PlayerController.skipTo(index) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(track.mediumArtwork, Modifier.size(44.dp), RoundedCornerShape(6.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = Secondary)
                            }
                            IconButton(onClick = { PlayerController.removeFromQueue(index) }) {
                                Icon(Icons.Rounded.Close, tr("Rimuovi"), tint = Secondary)
                            }
                        }
                    }
                }
            }
        }
    }
    val modifier = Modifier.fillMaxSize().padding(vertical = 8.dp)
    if (material) PlayerChrome(modifier, corner = 24.dp) { entries() }
    else GlassSurface(modifier, corner = 24.dp, tint = Color.Black.copy(alpha = 0.15f)) { entries() }
}

@Composable
private fun SleepTimerDialog(onDismiss: () -> Unit) {
    val timer by PlayerController.sleepTimer.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogColor,
        title = { Text(tr("Timer di spegnimento")) },
        text = {
            Column {
                listOf(15, 30, 45, 60).forEach { minutes ->
                    TextButton(onClick = { PlayerController.setSleepTimer(minutes); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("%lld minuti", minutes), Modifier.fillMaxWidth(), color = Ink)
                    }
                }
                TextButton(onClick = { PlayerController.setSleepTimer(-1); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Fine del brano"), Modifier.fillMaxWidth(), color = Ink)
                }
                if (timer != null) {
                    TextButton(onClick = { PlayerController.setSleepTimer(null); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Disattiva timer"), Modifier.fillMaxWidth(), color = Destructive)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Annulla")) } },
    )
}

/** The sleep timer in the player's menu: "12 minuti", or "Fine del brano". */
private fun timerLabel(minutes: Int): String = if (minutes < 0) tr("Fine del brano") else tr("%lld minuti", minutes)
