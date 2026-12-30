package com.onda.seaglass.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.data.PodcastPage
import com.onda.seaglass.data.PodcastShelf
import com.onda.seaglass.data.PodcastShow
import com.onda.seaglass.data.Podcasts
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.resizedArtwork
import com.onda.seaglass.ui.EmptyState
import com.onda.seaglass.ui.EpisodeMenu
import com.onda.seaglass.ui.GlassChip
import com.onda.seaglass.ui.Hoverable
import com.onda.seaglass.ui.ItemCard
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PageHeader
import com.onda.seaglass.ui.PillButton
import com.onda.seaglass.ui.RemoteImage
import com.onda.seaglass.ui.RoundGlass
import com.onda.seaglass.ui.SectionHeader
import com.onda.seaglass.ui.Shelf
import com.onda.seaglass.ui.SolidCapsule
import com.onda.seaglass.ui.Style
import com.onda.seaglass.ui.coverShape
import com.onda.seaglass.ui.styleShape
import com.onda.seaglass.ui.titleWeight
import com.onda.seaglass.ui.typing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the podcasts' page shows, kept while the app is open: it is opened again on every way back from a podcast. */
private object PodcastsState {
    var query by mutableStateOf("")
    var topic by mutableStateOf<String?>(null)
    var shelves by mutableStateOf<List<PodcastShelf>>(emptyList())
}

/** Asks for something the page can do without: nothing when it can't be read. */
private suspend fun <T> orNothing(ask: suspend () -> List<T>): List<T> = try {
    ask()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    emptyList()
}

/**
 * The library's podcasts, as the iPhone's (PodcastsView): the episodes left halfway, the shows followed, YouTube Music's
 * suggestions, some topics, and a search for shows and episodes.
 */
@Composable
fun PodcastsPage() {
    val palette = LocalPalette.current
    val library by PodcastLibrary.state.collectAsState()
    // Null while they are looked for.
    var topicShows by remember { mutableStateOf<List<PodcastShow>?>(null) }
    var found by remember { mutableStateOf<Pair<List<PodcastShow>, List<PodcastEpisode>>?>(null) }
    val text = PodcastsState.query.trim()
    val topic = PodcastsState.topic

    LaunchedEffect(Unit) {
        if (PodcastsState.shelves.isNotEmpty()) return@LaunchedEffect
        // The Home's suggestions don't always come (they depend on the place and the visitor): then YouTube Music's podcasts
        // for "podcast".
        PodcastsState.shelves = orNothing { Podcasts.shelves() }.ifEmpty {
            orNothing { Podcasts.searchShows(tr("podcast")) }.takeIf { it.isNotEmpty() }?.let { listOf(PodcastShelf(tr("In evidenza"), it)) }.orEmpty()
        }
    }
    LaunchedEffect(topic) {
        topicShows = null
        topicShows = topic?.let { orNothing { Podcasts.searchShows(it) } }
    }
    // Shows and episodes together, a moment after typing stops.
    LaunchedEffect(text) {
        found = null
        if (text.isEmpty()) return@LaunchedEffect
        delay(350)
        found = coroutineScope {
            val shows = async { orNothing { Podcasts.searchShows(text) } }
            val episodes = async { orNothing { Podcasts.searchEpisodes(text) } }
            shows.await() to episodes.await()
        }
    }

    Page {
        Text(tr("Podcast"), color = palette.text, fontSize = if (palette.style == Style.SEAGLASS) 38.sp else 34.sp, fontWeight = palette.titleWeight)
        PodcastSearchField(PodcastsState.query) { PodcastsState.query = it }
        if (text.isNotEmpty()) {
            SearchResults(found)
            return@Page
        }
        val halfway = library.inProgress.take(10)
        if (halfway.isNotEmpty()) {
            SectionHeader(tr("Continua ad ascoltare"))
            halfway.forEach { EpisodeRow(it, showsShow = true) }
        }
        if (library.followed.isNotEmpty()) ShowShelf(tr("Seguiti"), library.followed)
        PodcastsState.shelves.forEach { ShowShelf(it.title, it.shows) }
        Topics(topic) { PodcastsState.topic = if (topic == it) null else it }
        if (topic != null) {
            val shows = topicShows
            when {
                shows == null -> Waiting()
                shows.isEmpty() -> EmptyState(Icons.Rounded.Search, tr("Nessun risultato"))
                else -> Box(Modifier.padding(top = 14.dp)) { Shows(shows) }
            }
        }
    }
}

@Composable
private fun PodcastSearchField(query: String, onChange: (String) -> Unit) {
    val palette = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.padding(top = 14.dp).widthIn(max = 480.dp).fillMaxWidth().height(44.dp).clip(CircleShape).background(palette.field)
            .border(2.dp, if (focused) palette.text else Color.Transparent, CircleShape).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = palette.secondary)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(tr("Podcast e puntate"), color = palette.secondary, fontSize = 15.sp, maxLines = 1)
            BasicTextField(
                query, onChange, Modifier.fillMaxWidth().typing().onFocusChanged { focused = it.isFocused }, singleLine = true,
                textStyle = TextStyle(color = palette.text, fontSize = 15.sp), cursorBrush = SolidColor(palette.accent),
            )
        }
        if (query.isNotEmpty()) Icon(Icons.Rounded.Close, tr("Cancella"), Modifier.size(20.dp).clickable { onChange("") }, tint = palette.secondary)
    }
}

@Composable
private fun Waiting() {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = LocalPalette.current.accent) }
}

/** What the search found; null while it looks. */
@Composable
private fun SearchResults(found: Pair<List<PodcastShow>, List<PodcastEpisode>>?) {
    if (found == null) return Waiting()
    val (shows, episodes) = found
    if (shows.isEmpty() && episodes.isEmpty()) return EmptyState(Icons.Rounded.Search, tr("Nessun risultato"))
    if (shows.isNotEmpty()) ShowShelf(tr("Podcast"), shows)
    if (episodes.isNotEmpty()) {
        SectionHeader(tr("Puntate"))
        episodes.forEach { EpisodeRow(it, showsShow = true) }
    }
}

@Composable
private fun ShowShelf(title: String, shows: List<PodcastShow>) {
    SectionHeader(title)
    Shows(shows)
}

@Composable
private fun Shows(shows: List<PodcastShow>) {
    Shelf {
        shows.forEach { show ->
            val item = MusicItem(MusicItem.Kind.PODCAST, show.id, show.title, show.author, show.artworkUrl)
            ItemCard(item) { Nav.open(item) }
        }
    }
}

/** Topics to browse by, searched as written (in the app's language). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Topics(chosen: String?, onChoose: (String) -> Unit) {
    val topics = listOf(
        tr("Attualità"), tr("Storia"), tr("Scienza"), tr("Comicità"), tr("True crime"), tr("Tecnologia"), tr("Sport"), tr("Economia"),
        tr("Cultura"), tr("Salute"),
    )
    SectionHeader(tr("Per argomento"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        topics.forEach { name ->
            if (LocalPalette.current.style.isFlat) PillButton(name, prominent = chosen == name) { onChoose(name) } else GlassChip(name, chosen == name) { onChoose(name) }
        }
    }
}

// MARK: A podcast's page

@Composable
fun PodcastPageView(id: String) {
    val loaded = load(id) { Podcasts.page(id) }
    // The page as it grows, a page of older episodes at a time.
    var page by remember(loaded) { mutableStateOf(loaded.value) }
    Page(cover = page?.show?.artworkUrl) {
        Loaded(loaded) {
            val current = page ?: return@Loaded EmptyState(Icons.Rounded.CloudOff, tr("Podcast non disponibile"))
            ShowPage(current) { page = it }
        }
    }
}

/** A podcast's page as it is now; [onMore] gets it with the older episodes too. */
@Composable
internal fun ShowPage(page: PodcastPage, onMore: (PodcastPage) -> Unit) {
    PageHeader(page.show.title, page.show.author, null, resizedArtwork(page.show.artworkUrl, 544)) { ShowActions(page) }
    page.about?.takeIf { it.isNotBlank() }?.let { About(it) }
    page.episodes.forEach { EpisodeRow(it, linksShow = false) }
    if (page.continuation != null) OlderEpisodes(page, onMore)
}

/** The older episodes, a page at a time. */
@Composable
private fun OlderEpisodes(page: PodcastPage, onMore: (PodcastPage) -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember(page.continuation) { mutableStateOf(false) }
    var failure by remember(page.continuation) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        failure?.let { Text(it, color = LocalPalette.current.secondary, fontSize = 13.sp) }
        if (loading) CircularProgressIndicator(Modifier.size(28.dp), color = LocalPalette.current.accent)
        else PillButton(tr(if (failure == null) "Mostra altre puntate" else "Riprova")) {
            loading = true
            failure = null
            scope.launch {
                try {
                    onMore(Podcasts.more(page))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failure = error.message ?: tr("Errore di rete")
                    loading = false
                }
            }
        }
    }
}

@Composable
private fun About(about: String) {
    val palette = LocalPalette.current
    var whole by remember(about) { mutableStateOf(false) }
    // (Closed, its empty lines would take the room of the words.)
    val short = remember(about) { about.lines().filter { it.isNotBlank() }.joinToString("\n") }
    Column(Modifier.widthIn(max = 760.dp).padding(bottom = 14.dp)) {
        Text(if (whole) about else short, color = palette.secondary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (whole) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        Text(
            tr(if (whole) "Mostra meno" else "Mostra tutto"), Modifier.padding(top = 4.dp).clip(RoundedCornerShape(4.dp)).clickable { whole = !whole }.padding(vertical = 2.dp),
            color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

/** The episode left halfway, or the latest one; and the podcast to follow. */
@Composable
private fun ShowActions(page: PodcastPage) {
    val palette = LocalPalette.current
    val library by PodcastLibrary.state.collectAsState()
    val halfway = library.inProgress.firstOrNull { it.showId == page.show.id }
    val first = halfway ?: page.episodes.firstOrNull()
    val title = tr(if (halfway != null) "Continua" else "Ultima puntata")
    val following = library.isFollowing(page.show.id)
    val followTitle = tr(if (following) "Seguito" else "Segui")
    val followIcon = if (following) Icons.Rounded.Check else Icons.Rounded.Add
    val follow = { PodcastLibrary.toggleFollow(page.show) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        when (palette.style) {
            Style.SEAGLASS -> {
                if (first != null) SolidCapsule(title, Icons.Rounded.PlayArrow) { Player.playEpisode(first) }
                RoundGlass(followIcon, followTitle, on = following, onClick = follow)
            }
            else -> {
                if (first != null) PillButton(title, Icons.Rounded.PlayArrow, prominent = true) { Player.playEpisode(first) }
                PillButton(followTitle, followIcon, onClick = follow)
            }
        }
    }
}

// MARK: Episodes

/**
 * An episode: its date and length, its title, and how much of it is left; a double click (or its cover) plays it from where
 * it was left. [showsShow] says which podcast it is from, and [linksShow] offers its page in the menu (not on that page itself).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun EpisodeRow(episode: PodcastEpisode, showsShow: Boolean = false, linksShow: Boolean = true) {
    val palette = LocalPalette.current
    val library by PodcastLibrary.state.collectAsState()
    val state by Player.state.collectAsState()
    val downloads by Downloads.items.collectAsState()
    val isCurrent = state.current?.videoId == episode.videoId
    val length = library.progress[episode.videoId]?.length ?: episode.listedLength
    var menu by remember { mutableStateOf(false) }
    val play = { if (isCurrent) Player.toggle() else Player.playEpisode(episode) }
    Hoverable { hovered ->
        Row(
            Modifier.fillMaxWidth().clip(styleShape(8.dp, 14.dp)).background(if (hovered) palette.cardHover else Color.Transparent)
                .combinedClickable(onDoubleClick = play, onClick = {})
                .onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) menu = true }
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val corner = coverShape(10.dp)
            Box(Modifier.size(56.dp).clip(corner).clickable(onClick = play), contentAlignment = Alignment.Center) {
                RemoteImage(resizedArtwork(episode.showArtworkUrl ?: episode.artworkUrl, 226), Modifier.size(56.dp), corner)
                if (isCurrent || hovered) {
                    Box(Modifier.size(56.dp).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                        if (hovered) Icon(Icons.Rounded.PlayArrow, tr("Riproduci"), tint = Color.White) else Icon(Icons.Rounded.GraphicEq, null, tint = palette.accent)
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (downloads[episode.videoId]?.isComplete == true) {
                        Icon(Icons.Rounded.DownloadDone, tr("Scaricato"), Modifier.padding(end = 4.dp).size(14.dp), tint = palette.accent)
                    }
                    Text(
                        listOfNotNull(episode.showTitle.takeIf { showsShow && it.isNotEmpty() }, episode.date, length?.let(Podcasts::lengthText)).joinToString(" · "),
                        color = palette.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    episode.title, color = if (isCurrent) palette.accent else palette.text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val fraction = library.fraction(episode)
                when {
                    library.isFinished(episode.videoId) -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = palette.secondary, modifier = Modifier.size(14.dp))
                        Text(tr("Riprodotta"), color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    fraction != null && fraction > 0 && length != null -> Row(
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { fraction }, modifier = Modifier.width(80.dp).height(4.dp), color = palette.accent, trackColor = palette.text.copy(alpha = 0.18f),
                            drawStopIndicator = {},
                        )
                        Text(tr("Mancano %@", Podcasts.lengthText((length * (1 - fraction)).coerceAtLeast(60.0))), color = palette.secondary, fontSize = 12.sp)
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }, Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.MoreHoriz, tr("Altre opzioni"), tint = if (hovered) palette.text else palette.secondary)
                }
                EpisodeMenu(episode, menu, { menu = false }, linksShow)
            }
        }
    }
}
