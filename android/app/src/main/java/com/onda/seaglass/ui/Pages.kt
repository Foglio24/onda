package com.onda.seaglass.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.Person
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.model.AlbumPage
import com.onda.seaglass.model.ArtistPage
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.PlaylistPage
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Done<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** Loads a page once per [key], with a way to try again. */
@Composable
fun <T> rememberLoad(key: Any, load: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(key) { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(key, attempt) {
        state = Load.Loading
        state = runCatching { load() }.fold({ Load.Done(it) }, { Load.Failed(it.message ?: tr("errore sconosciuto")) })
    }
    return state to { attempt++ }
}

/** Onda's pages: the list with the way back over it. */
@Composable
internal fun <T> PageContent(load: Load<T>, retry: () -> Unit, unavailable: String, content: LazyListScope.(T) -> Unit) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBottomPadding.current)) {
            pageItems(load, retry, unavailable, top, content)
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

/** What a page shows while it loads, when it can't be read, and then its [content]. */
private fun <T> LazyListScope.pageItems(
    load: Load<T>, retry: () -> Unit, unavailable: String, top: Dp, content: LazyListScope.(T) -> Unit,
) {
    when (load) {
        is Load.Loading -> item { Spacer(Modifier.height(top + 120.dp)); Loading() }
        is Load.Failed -> item { Spacer(Modifier.height(top + 80.dp)); Message(unavailable, load.message, action = tr("Riprova"), onAction = retry) }
        is Load.Done -> content(load.value)
    }
}

/**
 * A page of YouTube Music's in Seaglass's style and in Classico: loading, its message when it can't be
 * read, then its [head] over its [cover]'s colours and its [content].
 */
@Composable
internal fun <T> LoadedCoverPage(
    load: Load<T>,
    retry: () -> Unit,
    unavailable: String,
    title: (T) -> String,
    cover: (T) -> String?,
    head: @Composable (T) -> Unit,
    bar: @Composable RowScope.(T) -> Unit = {},
    content: LazyListScope.(T) -> Unit,
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val page = (load as? Load.Done)?.value
    CoverPage(
        title = page?.let(title).orEmpty(), coverUrl = page?.let(cover),
        head = page?.let { { head(it) } }, bar = { page?.let { bar(it) } },
    ) { pageItems(load, retry, unavailable, top, content) }
}

/** A glass pill button ("Riproduci", "Casuale"). */
@Composable
fun PillButton(
    title: String, icon: ImageVector, modifier: Modifier = Modifier, filled: Boolean = false,
    /** What its glass refracts; null for a translucent fill, without the glass's shader. */
    state: HazeState? = LocalHazeState.current,
    onClick: () -> Unit,
) {
    val accent = LocalAccent.current
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val colors = MaterialTheme.colorScheme
    val ink = if (filled) LocalPalette.current.onAccent else if (material) colors.onSecondaryContainer else accent
    val content: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxSize().clickable(onClick = onClick).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(8.dp))
            Text(
                title, Modifier.weight(1f, fill = false), fontWeight = FontWeight.SemiBold, color = ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (filled) {
        Box(modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(accent)) { content() }
    } else if (material) {
        Box(modifier.height(48.dp).clip(CircleShape).background(colors.secondaryContainer)) { content() }
    } else {
        GlassSurface(modifier.height(48.dp), corner = 24.dp, state = state) { content() }
    }
}

/** A centred header: artwork, title and the lines below it (albums and playlists). */
@Composable
internal fun CenteredHeader(artwork: String?, title: String, lines: List<String>, onLineClick: ((Int) -> Unit)? = null) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(
        Modifier.fillMaxWidth().padding(top = top + 56.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(artwork, Modifier.widthIn(max = 260.dp).fillMaxWidth(0.68f).aspectRatio(1f), RoundedCornerShape(14.dp))
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        lines.forEachIndexed { index, line ->
            if (line.isEmpty()) return@forEachIndexed
            val clickable = onLineClick != null && index == 0
            Text(
                line,
                color = if (clickable) LocalAccent.current else Secondary,
                fontSize = if (index == 0) 17.sp else 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp).then(if (clickable) Modifier.clickable { onLineClick?.invoke(index) } else Modifier),
            )
        }
    }
}

@Composable
fun ArtistScreen(id: String) {
    val app = LocalApp.current
    val (load, retry) = rememberLoad(id) { InnerTube.artist(id) }
    val unavailable = tr("Artista non disponibile")
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        PageContent(load, retry, unavailable) { page ->
            item {
                Box(Modifier.fillMaxWidth().aspectRatio(1.2f).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    AsyncImage(page.artworkUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(0.32f to Color.Transparent, 0.83f to Background.copy(alpha = 0.78f), 1f to Background),
                        ),
                    )
                    Text(
                        page.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            if (page.topSongs.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlayShuffleButtons(page.topSongs, page.name, modifier = Modifier.weight(1f))
                        val colors = MaterialTheme.colorScheme
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(colors.secondaryContainer)
                                .clickable { page.topSongs.firstOrNull()?.let(PlayerController::playRadio) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Radio, tr("Radio dell'artista"), tint = colors.onSecondaryContainer)
                        }
                    }
                }
            }
            artistContent(page, app)
        }
        return
    }
    LoadedCoverPage(
        load, retry, unavailable, title = { it.name }, cover = { it.artworkUrl },
        head = { page ->
            CoverPageHead(
                page.name, page.monthlyListeners.orEmpty(), hasCover = page.artworkUrl != null,
                cover = { Artwork(page.artworkUrl, Modifier.size(it).shadow(20.dp, CircleShape), CircleShape, Icons.Rounded.Person) },
            ) {
                page.topSongs.firstOrNull()?.let { first ->
                    val radio: @Composable RowScope.() -> Unit = {
                        if (LocalStyle.current.isFlat) ClassicRowIcon(Icons.Rounded.Radio, tr("Radio dell'artista")) { PlayerController.playRadio(first) }
                        else RoundGlass(Icons.Rounded.Radio, tr("Radio dell'artista")) { PlayerController.playRadio(first) }
                    }
                    PlayShuffleButtons(page.topSongs, page.name, leading = radio, trailing = radio)
                }
            }
        },
    ) { artistContent(it, app) }
}

/** An artist's best-known songs, records and biography. */
private fun LazyListScope.artistContent(page: ArtistPage, app: AppActions) {
    if (page.topSongs.isNotEmpty()) {
        item {
            SectionHeader(
                tr("Brani più ascoltati"),
                action = page.songsPlaylistId?.let { tr("Tutti i brani") },
            ) { page.songsPlaylistId?.let { app.open("playlist/$it") } }
        }
        itemsIndexed(page.topSongs.take(5), key = { index, track -> "$index" + track.videoId }) { index, track ->
            TrackRow(track, onClick = { PlayerController.play(page.topSongs, index, source = page.name) })
        }
    }
    page.shelves.forEach { shelf ->
        val items = shelf.items
        if (items.isNotEmpty()) item(key = "shelf" + shelf.title) {
            ItemShelf(shelf.title, items, cardWidth = if (items.all { it.kind == MusicItem.Kind.ARTIST }) 120.dp else 150.dp)
        }
    }
    page.about?.takeIf { it.isNotBlank() }?.let { about ->
        item {
            Column(Modifier.padding(16.dp)) {
                Text(tr("Informazioni"), style = SectionTitle)
                Spacer(Modifier.height(8.dp))
                var expanded by remember { mutableStateOf(false) }
                Text(
                    about, color = Secondary, fontSize = 15.sp, maxLines = if (expanded) Int.MAX_VALUE else 6,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { expanded = !expanded },
                )
            }
        }
    }
}

@Composable
fun AlbumScreen(id: String) {
    val app = LocalApp.current
    val (load, retry) = rememberLoad(id) { InnerTube.album(id) }
    var saved by rememberSaveable(id) { mutableStateOf(false) }
    val unavailable = tr("Album non disponibile")
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        PageContent(load, retry, unavailable) { album ->
            item {
                CenteredHeader(album.artworkUrl, album.title, listOf(album.artist, album.kindAndYear, album.details)) {
                    album.artistId?.let { app.open("artist/$it") }
                }
            }
            item { PlayShuffleButtons(album.tracks, album.title, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
            item { DownloadAllButton(album.tracks) }
            albumSongs(album)
        }
        return
    }
    LoadedCoverPage(
        load, retry, unavailable, title = { it.title }, cover = { it.artworkUrl },
        bar = { if (!LocalStyle.current.isFlat) CollectionDownloadIcon(it.tracks) },
        head = { album ->
            CoverPageHead(
                album.title, listOf(album.kindAndYear, album.details).filter { it.isNotEmpty() }.joinToString(" · "), hasCover = album.artworkUrl != null,
                cover = { Artwork(album.artworkUrl, Modifier.headCover(it), RoundedCornerShape(headCoverCorner())) },
                subtitle = { HeadLink(album.artist, album.artistId?.let { { app.open("artist/$it") } }) },
            ) {
                val save: @Composable RowScope.() -> Unit = {
                    SaveAsPlaylistIcon(saved) {
                        Library.createPlaylist(album.title, album.tracks)
                        saved = true
                    }
                }
                PlayShuffleButtons(
                    album.tracks, album.title,
                    leading = {
                        CollectionDownloadIcon(album.tracks)
                        save()
                    },
                    trailing = save,
                )
            }
        },
    ) { albumSongs(it) }
}

private fun LazyListScope.albumSongs(album: AlbumPage) {
    itemsIndexed(album.tracks, key = { index, track -> "$index" + track.videoId }) { index, track ->
        TrackRow(track, onClick = { PlayerController.play(album.tracks, index, source = album.title) }, number = index + 1, showArtwork = false)
    }
}

@Composable
fun PlaylistScreen(id: String) {
    val app = LocalApp.current
    val (load, retry) = rememberLoad(id) { InnerTube.playlist(id) }
    var saved by rememberSaveable(id) { mutableStateOf(false) }
    val unavailable = tr("Playlist non disponibile")
    fun save(page: PlaylistPage) {
        Library.createPlaylist(page.title, page.tracks)
        saved = true
        app.toast(tr("Salvato"))
    }
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        PageContent(load, retry, unavailable) { page ->
            item { CenteredHeader(page.artworkUrl, page.title, listOf(page.subtitle, tr("%lld brani", page.tracks.size))) }
            item { PlayShuffleButtons(page.tracks, page.title, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
            item { DownloadAllButton(page.tracks) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { save(page) }, enabled = !saved) {
                        Text(tr(if (saved) "Salvato" else "Salva come playlist"), color = LocalAccent.current)
                    }
                }
            }
            playlistSongs(page)
        }
        return
    }
    LoadedCoverPage(
        load, retry, unavailable, title = { it.title }, cover = { page -> page.artworkUrl ?: page.tracks.firstNotNullOfOrNull { it.largeArtwork } },
        bar = { if (!LocalStyle.current.isFlat) CollectionDownloadIcon(it.tracks) },
        head = { page ->
            val cover = page.artworkUrl ?: page.tracks.firstNotNullOfOrNull { it.largeArtwork }
            CoverPageHead(
                page.title, tr("%lld brani", page.tracks.size), hasCover = cover != null,
                cover = { Artwork(cover, Modifier.headCover(it), RoundedCornerShape(headCoverCorner())) },
                subtitle = page.subtitle.takeIf { it.isNotEmpty() }?.let { { HeadLink(it) } },
            ) {
                val button: @Composable RowScope.() -> Unit = { SaveAsPlaylistIcon(saved) { save(page) } }
                PlayShuffleButtons(
                    page.tracks, page.title,
                    leading = {
                        CollectionDownloadIcon(page.tracks)
                        button()
                    },
                    trailing = button,
                )
            }
        },
    ) { playlistSongs(it) }
}

private fun LazyListScope.playlistSongs(page: PlaylistPage) {
    itemsIndexed(page.tracks, key = { index, track -> "$index" + track.videoId }) { index, track ->
        TrackRow(track, onClick = { PlayerController.play(page.tracks, index, source = page.title) })
    }
}
