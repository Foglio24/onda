package com.onda.seaglass.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.data.PodcastPage
import com.onda.seaglass.data.PodcastShelf
import com.onda.seaglass.data.PodcastShow
import com.onda.seaglass.data.Podcasts
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.playback.PlayerController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** What YouTube Music suggests, kept while the app is open: the page is opened again on every way back from a podcast. */
private var suggested: List<PodcastShelf> = emptyList()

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
fun PodcastsScreen() {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val focus = LocalFocusManager.current
    val library by PodcastLibrary.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf<String?>(null) }
    var shelves by remember { mutableStateOf(suggested) }
    // Null while they are looked for.
    var topicShows by remember { mutableStateOf<List<PodcastShow>?>(null) }
    var found by remember { mutableStateOf<Pair<List<PodcastShow>, List<PodcastEpisode>>?>(null) }
    val text = query.trim()

    LaunchedEffect(Unit) {
        if (shelves.isNotEmpty()) return@LaunchedEffect
        // The Home's suggestions don't always come (they depend on the place and the visitor): then YouTube Music's podcasts
        // for "podcast".
        shelves = orNothing { Podcasts.shelves() }.ifEmpty {
            orNothing { Podcasts.searchShows(tr("podcast")) }.takeIf { it.isNotEmpty() }?.let { listOf(PodcastShelf(tr("In evidenza"), it)) }.orEmpty()
        }
        suggested = shelves
    }
    LaunchedEffect(topic) {
        topicShows = null
        topicShows = topic?.let { orNothing { Podcasts.searchShows(it) } }
    }
    // Shows and episodes together, a moment after typing stops.
    LaunchedEffect(text) {
        if (text.isEmpty()) {
            found = null
            return@LaunchedEffect
        }
        delay(350)
        found = coroutineScope {
            val shows = async { orNothing { Podcasts.searchShows(text) } }
            val episodes = async { orNothing { Podcasts.searchEpisodes(text) } }
            shows.await() to episodes.await()
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = top + 52.dp, bottom = LocalBottomPadding.current)) {
            item("title") { ScreenTitle(tr("Podcast")) }
            item("search") {
                if (LocalStyle.current.isFlat) {
                    FlatSearchField(query, { query = it }, onSearch = focus::clearFocus, placeholder = tr("Podcast e puntate")) {
                        query = ""
                        focus.clearFocus()
                    }
                } else {
                    SearchField(query, { query = it }, onSearch = focus::clearFocus, placeholder = tr("Podcast e puntate")) { query = "" }
                }
            }
            if (text.isNotEmpty()) {
                results(found)
            } else {
                val halfway = library.inProgress.take(10)
                if (halfway.isNotEmpty()) {
                    item("halfway") { SectionHeader(tr("Continua ad ascoltare")) }
                    items(halfway, key = { "halfway" + it.videoId }) { EpisodeRow(it, showsShow = true) }
                }
                if (library.followed.isNotEmpty()) item("followed") { ShowShelf(tr("Seguiti"), library.followed) }
                items(shelves, key = { "shelf" + it.shows.first().id }) { ShowShelf(it.title, it.shows) }
                item("topics") { Topics(topic) { topic = if (topic == it) null else it } }
                if (topic != null) item("topic") {
                    val shows = topicShows
                    when {
                        shows == null -> Loading()
                        shows.isEmpty() -> Message(tr("Nessun risultato. Prova a modificare la ricerca."))
                        else -> ShowRow(shows)
                    }
                }
            }
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

/** What the search found; null while it looks. */
private fun LazyListScope.results(found: Pair<List<PodcastShow>, List<PodcastEpisode>>?) {
    if (found == null) {
        item("searching") { Loading() }
        return
    }
    val (shows, episodes) = found
    if (shows.isNotEmpty()) item("shows") { ShowShelf(tr("Podcast"), shows) }
    if (episodes.isNotEmpty()) {
        item("episodes") { SectionHeader(tr("Puntate")) }
        items(episodes, key = { "episode" + it.videoId }) { EpisodeRow(it, showsShow = true) }
    }
    if (shows.isEmpty() && episodes.isEmpty()) item("nothing") { Message(tr("Nessun risultato. Prova a modificare la ricerca.")) }
}

private fun PodcastShow.item() = MusicItem(MusicItem.Kind.PODCAST, id, title, author, artworkUrl)

@Composable
private fun ShowShelf(title: String, shows: List<PodcastShow>) = ItemShelf(title, shows.map { it.item() }, cardWidth = 140.dp)

/** The shows of a topic, under its chip. */
@Composable
private fun ShowRow(shows: List<PodcastShow>) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) { shows.forEach { ItemCard(it.item(), width = 140.dp) } }
}

/** Topics to browse by, searched as written (in the app's language). */
@Composable
private fun Topics(chosen: String?, onChoose: (String) -> Unit) {
    val topics = listOf(
        tr("Attualità"), tr("Storia"), tr("Scienza"), tr("Comicità"), tr("True crime"), tr("Tecnologia"), tr("Sport"), tr("Economia"),
        tr("Cultura"), tr("Salute"),
    )
    Column {
        SectionHeader(tr("Per argomento"))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            topics.forEach { name ->
                if (LocalStyle.current.isFlat) ClassicPill(name, chosen == name) { onChoose(name) } else GlassChip(name, chosen == name) { onChoose(name) }
            }
        }
    }
}

// MARK: A podcast's page

@Composable
fun PodcastScreen(id: String) {
    val (load, retry) = rememberLoad(id) { Podcasts.page(id) }
    // The page as it grows, a page of older episodes at a time.
    var page by remember(load) { mutableStateOf((load as? Load.Done)?.value) }
    val shown = page?.let { Load.Done(it) } ?: load
    val unavailable = tr("Podcast non disponibile")
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        PageContent(shown, retry, unavailable) { current ->
            item("head") { CenteredHeader(current.show.artworkUrl, current.show.title, listOf(current.show.author).filter { it.isNotEmpty() }) }
            item("actions") { ShowActions(current, Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
            episodes(current) { page = it }
        }
        return
    }
    LoadedCoverPage(
        shown, retry, unavailable, title = { it.show.title }, cover = { it.show.artworkUrl },
        head = { current ->
            CoverPageHead(
                current.show.title, current.show.author, hasCover = current.show.artworkUrl != null,
                cover = { Artwork(current.show.artworkUrl, Modifier.headCover(it), RoundedCornerShape(headCoverCorner()), Icons.Rounded.Mic) },
            ) { ShowActions(current) }
        },
    ) { current -> episodes(current) { page = it } }
}

private fun LazyListScope.episodes(page: PodcastPage, onMore: (PodcastPage) -> Unit) {
    page.about?.takeIf { it.isNotBlank() }?.let { item("about") { About(it) } }
    items(page.episodes, key = { it.videoId }) { episode ->
        EpisodeRow(episode, linksShow = false)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = LocalPalette.current.separator)
    }
    if (page.continuation != null) item("more") { MoreEpisodes(page, onMore) }
}

/** The older episodes, asked for as the list's end comes on screen. */
@Composable
private fun MoreEpisodes(page: PodcastPage, onMore: (PodcastPage) -> Unit) {
    var attempt by remember { mutableStateOf(0) }
    var failure by remember(page.continuation) { mutableStateOf<String?>(null) }
    LaunchedEffect(page.continuation, attempt) {
        failure = null
        try {
            onMore(Podcasts.more(page))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = error.message ?: tr("errore sconosciuto")
        }
    }
    failure?.let { Message(it, action = tr("Riprova")) { attempt++ } } ?: Loading()
}

@Composable
private fun About(about: String) {
    var whole by rememberSaveable(about) { mutableStateOf(false) }
    // (Closed, its empty lines would take the room of the words.)
    val short = remember(about) { about.lines().filter { it.isNotBlank() }.joinToString("\n") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(if (whole) about else short, color = Secondary, fontSize = 15.sp, lineHeight = 20.sp, maxLines = if (whole) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        Text(
            tr(if (whole) "Mostra meno" else "Mostra tutto"), Modifier.clip(CircleShape).clickable { whole = !whole }.padding(vertical = 6.dp),
            color = LocalAccent.current, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

/** The episode left halfway, or the latest one; and the podcast to follow. */
@Composable
private fun ShowActions(page: PodcastPage, modifier: Modifier = Modifier) {
    val library by PodcastLibrary.state.collectAsStateWithLifecycle()
    val halfway = library.inProgress.firstOrNull { it.showId == page.show.id }
    val first = halfway ?: page.episodes.firstOrNull()
    val title = tr(if (halfway != null) "Continua" else "Ultima puntata")
    val play = { first?.let(PlayerController::playEpisode); Unit }
    val following = library.isFollowing(page.show.id)
    val followTitle = tr(if (following) "Seguito" else "Segui")
    val followIcon = if (following) Icons.Rounded.Check else Icons.Rounded.Add
    val follow = { PodcastLibrary.toggleFollow(page.show) }
    when (LocalStyle.current) {
        InterfaceStyle.SEAGLASS -> Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (first != null) SolidCapsule(title, Icons.Rounded.PlayArrow, Modifier.weight(1f), play)
            RoundGlass(followIcon, followTitle, on = following, onClick = follow)
        }
        InterfaceStyle.CLASSIC -> Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ClassicPill(followTitle, following, follow)
            Spacer(Modifier.weight(1f))
            if (first != null) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(LocalPalette.current.accent).clickable(onClick = play), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, title, tint = Color.Black, modifier = Modifier.size(32.dp))
                }
            }
        }
        InterfaceStyle.ONDA -> Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (first != null) PillButton(title, Icons.Rounded.PlayArrow, Modifier.weight(1f), filled = true, onClick = play)
            PillButton(followTitle, followIcon, Modifier.weight(1f), onClick = follow)
        }
    }
}

// MARK: Episodes

/**
 * An episode: its date and length, its title, and how much of it is left; a tap plays it from where it was left. [showsShow]
 * says which podcast it is from, and [linksShow] offers its page in the menu (not on that page itself).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeRow(episode: PodcastEpisode, showsShow: Boolean = false, linksShow: Boolean = true) {
    val context = LocalContext.current
    val library by PodcastLibrary.state.collectAsStateWithLifecycle()
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val isCurrent = state.current?.videoId == episode.videoId
    val accent = LocalAccent.current
    val length = library.progress[episode.videoId]?.length ?: episode.listedLength
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onLongClick = { menu = true }) { PlayerController.playEpisode(episode) }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        val corner = RoundedCornerShape(coverCorner(8.dp))
        Box {
            Artwork(episode.showArtworkUrl ?: episode.artworkUrl, Modifier.size(60.dp), corner, Icons.Rounded.Mic)
            if (isCurrent) {
                Box(Modifier.size(60.dp).clip(corner).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = accent)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DownloadBadge(episode.track, Modifier.padding(end = 4.dp))
                Text(
                    listOfNotNull(episode.showTitle.takeIf { showsShow && it.isNotEmpty() }, episode.date, length?.let(Podcasts::lengthText)).joinToString(" · "),
                    color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                episode.title, color = if (isCurrent) accent else Ink, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val fraction = library.fraction(episode)
            when {
                library.isFinished(episode.videoId) -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = Secondary, modifier = Modifier.size(15.dp))
                    Text(tr("Riprodotta"), color = Secondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                fraction != null && fraction > 0 && length != null -> Row(
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { fraction }, modifier = Modifier.width(60.dp).height(4.dp), color = accent, trackColor = Ink.copy(alpha = 0.18f),
                        drawStopIndicator = {},
                    )
                    Text(tr("Mancano %@", Podcasts.lengthText((length * (1 - fraction)).coerceAtLeast(60.0))), color = Secondary, fontSize = 13.sp)
                }
            }
        }
        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, tr("Altro"), tint = Secondary) }
    }
    if (menu) EpisodeMenu(episode, onDismiss = { menu = false }, onShare = { shareTrack(context, it) }, linksShow = linksShow)
}
