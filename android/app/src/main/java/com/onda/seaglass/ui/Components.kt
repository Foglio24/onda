package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration
import com.onda.seaglass.playback.PlayerController

/** What any screen can ask of the app: open a page, the player or a song's menu, or show a note. */
interface AppActions {
    fun open(route: String)
    fun back()
    fun openPlayer()
    fun showMenu(track: Track, playlistId: String? = null, playlistIndex: Int? = null)
    fun toast(text: String)
    fun addToPlaylist(track: Track)
    /** The flat styles' profile menu. */
    fun openProfile() {}
    /** Playlists from the user's Spotify account, over the whole app. */
    fun importFromSpotify() {}
    /** "Ascolta insieme", over the whole app. */
    fun openRoom() {}
    /** Another tab, as a tap on it in the bar. */
    fun selectTab(route: String) {}
}

val LocalApp = staticCompositionLocalOf<AppActions> { error("No app") }

/** Room for the floating mini player and tab bar at the bottom of every screen. */
val LocalBottomPadding = staticCompositionLocalOf { 0.dp }

fun MusicItem.route(): String? = when (kind) {
    MusicItem.Kind.ARTIST -> "artist/$id"
    MusicItem.Kind.ALBUM -> "album/$id"
    MusicItem.Kind.PLAYLIST -> "playlist/$id"
    MusicItem.Kind.PODCAST -> "podcast/$id"
    else -> null
}

@Composable
fun Artwork(
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    placeholder: ImageVector = Icons.Rounded.MusicNote,
) {
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val colors = MaterialTheme.colorScheme
    val fill = when {
        material -> SolidColor(colors.secondaryContainer)
        LocalPalette.current.dark -> Brush.linearGradient(listOf(Color(0xFF2B2B36), Color(0xFF1A1A22)))
        else -> Brush.linearGradient(listOf(Color(0xFFE4E4EA), Color(0xFFD2D2DA)))
    }
    Box(
        modifier.clip(shape).background(fill),
        contentAlignment = Alignment.Center,
    ) {
        Icon(placeholder, null, tint = if (material) colors.onSecondaryContainer.copy(alpha = 0.65f) else Ink.copy(alpha = 0.3f), modifier = Modifier.fillMaxSize(0.4f))
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** A song in a list: tap to play, "⋮" for every action. */
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
    showArtwork: Boolean = true,
    playlistId: String? = null,
    playlistIndex: Int? = null,
) {
    val app = LocalApp.current
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val isCurrent = state.current?.videoId == track.videoId
    val accent = LocalAccent.current
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                if (isCurrent) Icon(Icons.Rounded.GraphicEq, null, tint = accent, modifier = Modifier.size(18.dp))
                else Text("$number", color = Secondary, fontSize = 15.sp)
            }
            Spacer(Modifier.width(10.dp))
        }
        if (showArtwork) {
            val corner = RoundedCornerShape(coverCorner(6.dp))
            Box {
                Artwork(track.mediumArtwork, Modifier.size(50.dp), corner)
                if (isCurrent && number == null) {
                    Box(
                        Modifier.size(50.dp).clip(corner).background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.GraphicEq, null, tint = accent) }
                }
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp,
                color = if (isCurrent) accent else Ink, fontWeight = FontWeight.Medium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                DownloadBadge(track, Modifier.padding(end = 4.dp))
                Text(
                    listOfNotNull(track.subtitle, track.duration?.let(::formatDuration)).joinToString(" · "),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = Secondary,
                )
            }
        }
        IconButton(onClick = { app.showMenu(track, playlistId, playlistIndex) }) {
            Icon(Icons.Rounded.MoreVert, tr("Altro"), tint = Secondary)
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val material = LocalStyle.current == InterfaceStyle.ONDA
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title, style = if (material) MaterialTheme.typography.headlineSmall else SectionTitle,
            color = if (material) MaterialTheme.colorScheme.primary else Color.Unspecified,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) { Text(action, color = LocalAccent.current) }
        }
    }
}

/** A large title, as at the top of the iPhone app's screens. */
@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** A card of a shelf: an album, a playlist, an artist (round) or a song. [onOpen] runs first (the search remembers it). */
@Composable
fun ItemCard(item: MusicItem, modifier: Modifier = Modifier, width: Dp = 150.dp, onOpen: (MusicItem) -> Unit = {}) {
    val app = LocalApp.current
    val round = item.kind == MusicItem.Kind.ARTIST
    Column(
        modifier
            .width(width)
            .clip(RoundedCornerShape(if (LocalStyle.current.isFlat) 12.dp else 20.dp))
            .clickable {
                onOpen(item)
                val route = item.route()
                if (route != null) app.open(route) else item.track?.let(PlayerController::playRadio)
            },
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Artwork(
            item.artworkUrl,
            Modifier.fillMaxWidth().aspectRatio(1f),
            if (round) CircleShape else RoundedCornerShape(if (LocalStyle.current.isFlat) coverCorner(10.dp) else 20.dp),
            if (round) Icons.Rounded.Person else if (item.kind == MusicItem.Kind.PODCAST) Icons.Rounded.Mic else Icons.Rounded.MusicNote,
        )
        Spacer(Modifier.height(8.dp))
        Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (item.subtitle.isNotEmpty()) {
            Text(item.subtitle, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = Secondary)
        }
    }
}

@Composable
fun ItemShelf(title: String, items: List<MusicItem>, cardWidth: Dp = 150.dp, onOpen: (MusicItem) -> Unit = {}) {
    Column {
        SectionHeader(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(items.distinctBy { it.kind.name + it.id }, key = { it.kind.name + it.id }) { ItemCard(it, width = cardWidth, onOpen = onOpen) }
        }
    }
}

/** Songs four to a column, scrolling sideways (like "Scelti per te"). */
@Composable
fun TrackGridShelf(title: String, tracks: List<Track>, onPlay: (Int) -> Unit) {
    Column {
        if (LocalStyle.current.isFlat) {
            ClassicSectionHeader(title, Modifier.padding(bottom = 12.dp))
        } else {
            SectionHeader(title)
        }
        LazyHorizontalGrid(
            rows = GridCells.Fixed(4),
            modifier = Modifier.height(248.dp),
            contentPadding = PaddingValues(end = 16.dp),
        ) {
            items(tracks.size, key = { "$it" + tracks[it].videoId }) { index ->
                TrackRow(tracks[index], onClick = { onPlay(index) }, modifier = Modifier.width(320.dp))
            }
        }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = LocalAccent.current, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
    }
}

@Composable
fun Message(title: String, detail: String? = null, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
        if (detail != null) Text(detail, color = Secondary, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action, color = LocalAccent.current) }
    }
}

/** A round back button floating over a page's top (see [BarButton]). */
@Composable
fun GlassBackButton(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    BarButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("Indietro"), modifier) { app.back() }
}

/**
 * A tablet's width (600 dp or more, as the iPad's regular size class): the Home puts more tiles in a row
 * and the player keeps a phone's proportions, centred.
 */
@Composable
internal fun isRegularWidth(): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600

/** The side margins that keep a page of rows (the settings) at a comfortable width on a tablet. */
internal fun readableInset(width: Dp): Dp = ((width - 720.dp) / 2).coerceAtLeast(0.dp)
