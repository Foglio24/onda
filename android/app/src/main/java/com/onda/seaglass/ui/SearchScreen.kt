package com.onda.seaglass.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.RecentSearches
import com.onda.seaglass.data.SongLink
import com.onda.seaglass.model.CatalogResults
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.nameKey
import com.onda.seaglass.playback.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The search and its results, kept while moving between tabs. As on the iPhone it searches as the text is
 * typed, once the typing pauses, and keeps the results before on screen until the new ones come; only a
 * search sent with the keyboard's key (or a result picked) goes into "Ricerche recenti".
 */
object SearchModel {
    data class Results(val query: String, val songs: List<Track>, val catalog: CatalogResults, val playlists: List<MusicItem>)

    /** Long enough not to search at every key, short enough to feel immediate (the iPhone waits 200 ms). */
    private const val TYPING_PAUSE_MS = 250L

    val text = MutableStateFlow("")
    val results = MutableStateFlow<Results?>(null)
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    /** The text as typed: searched once the typing pauses, not remembered. */
    fun type(value: String) {
        text.value = value
        run(value, pause = TYPING_PAUSE_MS)
    }

    /** The keyboard's search key, or "Riprova": searched now and remembered. */
    fun search(query: String) {
        text.value = query
        RecentSearches.remember(query)
        run(query, pause = 0)
    }

    private fun run(query: String, pause: Long) {
        val trimmed = query.trim()
        job?.cancel()
        if (trimmed.isEmpty()) {
            results.value = null
            loading.value = false
            error.value = null
            return
        }
        // This very text is already on screen: nothing to fetch (the search key after typing, say).
        if (results.value?.query == trimmed && error.value == null) {
            loading.value = false
            return
        }
        loading.value = true
        job = scope.launch {
            if (pause > 0) delay(pause)
            // The link of a song becomes the search for that song.
            val linked = SongLink.parse(trimmed)?.let { link ->
                try {
                    SongLink.song(link)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    error.value = e.message ?: tr("Ricerca non riuscita")
                    loading.value = false
                    return@launch
                }
            }
            val words = linked?.words ?: trimmed
            // Songs, the catalog (artists, albums) and playlists at the same time; only songs must work.
            val songs = async { runCatching { InnerTube.searchSongs(words).let { if (linked == null) it else SongLink.results(linked, it) } } }
            val catalog = async { runCatching { InnerTube.searchCatalog(words) }.getOrDefault(CatalogResults()) }
            val playlists = async { runCatching { InnerTube.searchPlaylists(words) }.getOrDefault(emptyList()) }
            val found = songs.await()
            found.onSuccess {
                results.value = Results(trimmed, it, catalog.await(), playlists.await())
                error.value = null
            }.onFailure { error.value = it.message ?: tr("Ricerca non riuscita") }
            loading.value = false
        }
    }

    fun clear() {
        job?.cancel()
        text.value = ""
        results.value = null
        loading.value = false
        error.value = null
    }
}

@Composable
fun SearchScreen() {
    val text by SearchModel.text.collectAsStateWithLifecycle()
    val results by SearchModel.results.collectAsStateWithLifecycle()
    val loading by SearchModel.loading.collectAsStateWithLifecycle()
    val error by SearchModel.error.collectAsStateWithLifecycle()
    val recent by RecentSearches.entries.collectAsStateWithLifecycle()
    var allSongs by remember(results) { mutableStateOf(false) }
    // The phone's own songs that match, at once (no network), above YouTube Music's, as on the iPhone.
    val phoneSongs by com.onda.seaglass.data.LocalMusic.tracks.collectAsStateWithLifecycle()
    val onPhone = remember(text, phoneSongs) { if (text.isBlank()) emptyList() else com.onda.seaglass.data.LocalMusic.matching(text, 8) }
    val focus = LocalFocusManager.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val app = LocalApp.current

    // The flat styles: the header with the profile, and the common streaming apps' light search field.
    val flat = LocalStyle.current.isFlat
    Column(Modifier.fillMaxSize()) {
    if (flat) ClassicHeader(tr("Cerca"), trailing = { RecognizeButton() })
    LazyColumn(
        Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(top = if (flat) 0.dp else top, bottom = LocalBottomPadding.current),
    ) {
        if (!flat) item { ScreenTitle(tr("Cerca")) { RecognizeButton(Modifier.padding(end = 8.dp)) } }
        item {
            val onSearch = {
                focus.clearFocus()
                SearchModel.search(text)
            }
            if (flat) {
                FlatSearchField(text, onChange = SearchModel::type, onSearch = onSearch, onCancel = {
                    SearchModel.clear()
                    focus.clearFocus()
                })
            } else {
                SearchField(text, onChange = SearchModel::type, onSearch = onSearch, onClear = SearchModel::clear)
            }
        }
        val shown = results
        if (onPhone.isNotEmpty()) {
            item { SectionHeader(tr("Sul dispositivo")) }
            itemsIndexed(onPhone, key = { index, track -> "phone$index" + track.videoId }) { index, track ->
                TrackRow(track, onClick = {
                    RecentSearches.remember(track)
                    PlayerController.play(onPhone, index, source = tr("File locali"))
                })
            }
        }
        when {
            text.isBlank() -> {
                if (recent.isEmpty()) {
                    item { Message(tr("Cerca su YouTube Music"), tr("Scegli un brano: parte una radio di canzoni simili.")) }
                } else {
                    item { SectionHeader(tr("Ricerche recenti"), action = tr("Svuota")) { RecentSearches.clear() } }
                    items(recent, key = { "recent" + it.id }) { entry -> RecentSearchRow(entry) }
                }
            }
            error != null && !loading -> item { Message(tr("Ricerca non riuscita"), error, action = tr("Riprova")) { SearchModel.search(text) } }
            // The first results on their way; later ones replace the results before when they come.
            shown == null -> item { Loading() }
            else -> {
                val catalog = shown.catalog
                // The artist the search names comes first, as YouTube's top result.
                val named = listOfNotNull(catalog.top, catalog.artists.firstOrNull())
                    .firstOrNull { it.kind == MusicItem.Kind.ARTIST && nameKey(it.title) == nameKey(text) }
                val top = named ?: catalog.top
                if (top != null) item { TopResult(top) }
                if (shown.songs.isNotEmpty()) {
                    item { SectionHeader(tr("Brani")) }
                    val songs = if (allSongs) shown.songs else shown.songs.take(5)
                    itemsIndexed(songs, key = { index, track -> "song$index" + track.videoId }) { _, track ->
                        TrackRow(track, onClick = {
                            RecentSearches.remember(track)
                            PlayerController.playRadio(track)
                        })
                    }
                    if (!allSongs && shown.songs.size > 5) {
                        item {
                            TextButton(onClick = { allSongs = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                                Text(tr("Mostra tutti i brani (%lld)", shown.songs.size), color = LocalAccent.current)
                            }
                        }
                    }
                }
                val artists = catalog.artists.filter { it.id != top?.id }
                if (artists.isNotEmpty()) item { ItemShelf(tr("Artisti"), artists, cardWidth = 120.dp, onOpen = RecentSearches::remember) }
                if (catalog.albums.isNotEmpty()) item { ItemShelf(tr("Album"), catalog.albums.filter { it.id != top?.id }, onOpen = RecentSearches::remember) }
                val playlists = (catalog.playlists + shown.playlists).distinctBy { it.id }.filter { it.id != top?.id }
                if (playlists.isNotEmpty()) item { ItemShelf(tr("Playlist"), playlists, onOpen = RecentSearches::remember) }
                if (shown.songs.isEmpty() && catalog.isEmpty) item { Message(tr("Nessun brano trovato.")) }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
    }
}

/** The flat styles' search field: light, with dark text in both modes, and "Annulla" beside it while it's in use. */
@Composable
internal fun FlatSearchField(
    text: String, onChange: (String) -> Unit, onSearch: () -> Unit, placeholder: String = tr("Cosa vuoi ascoltare?"), onCancel: () -> Unit,
) {
    val palette = LocalPalette.current
    val material = LocalStyle.current == com.onda.seaglass.data.InterfaceStyle.ONDA
    val colors = MaterialTheme.colorScheme
    val corner = if (material) 28.dp else 8.dp
    val foreground = if (material) colors.onSurface else Color.Black
    val hint = if (material) colors.onSurfaceVariant else Color.Black.copy(alpha = 0.5f)
    val symbol = if (material) colors.onSurfaceVariant else Color.Black.copy(alpha = 0.7f)
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.weight(1f).height(if (material) 54.dp else 46.dp).clip(RoundedCornerShape(corner)).background(palette.field).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = symbol)
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = text,
                onValueChange = onChange,
                singleLine = true,
                textStyle = LocalTextStyle.current.merge(TextStyle(color = foreground, fontSize = 17.sp)),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.weight(1f),
                decorationBox = { field ->
                    if (text.isEmpty()) Text(placeholder, color = hint, fontSize = 17.sp, maxLines = 1)
                    field()
                },
            )
            if (text.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, tr("Svuota"), tint = hint) }
            }
        }
        if (text.isNotEmpty()) {
            Text(tr("Annulla"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onCancel))
        }
    }
}

@Composable
internal fun SearchField(
    text: String, onChange: (String) -> Unit, onSearch: () -> Unit, placeholder: String = tr("Brani, playlist e artisti"), onClear: () -> Unit,
) {
    GlassSurface(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().height(52.dp), corner = 26.dp) {
        Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = Secondary)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = text,
                onValueChange = onChange,
                singleLine = true,
                textStyle = LocalTextStyle.current.merge(TextStyle(color = Ink, fontSize = 17.sp)),
                cursorBrush = SolidColor(LocalAccent.current),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.weight(1f),
                decorationBox = { field ->
                    if (text.isEmpty()) Text(placeholder, color = Secondary, fontSize = 17.sp)
                    field()
                },
            )
            if (text.isNotEmpty()) {
                IconButton(onClick = onClear) { Icon(Icons.Rounded.Close, tr("Svuota"), tint = Secondary) }
            }
        }
    }
}

/**
 * One entry of "Ricerche recenti", as on the iPhone: the cover (round for an artist) or, for a search sent, a
 * magnifying glass, beside the title. A song plays its radio, a page opens, a search is searched again; the ×
 * removes it.
 */
@Composable
private fun RecentSearchRow(entry: RecentSearches.Entry) {
    val app = LocalApp.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                val track = entry.track
                val route = entry.item?.route()
                when {
                    track != null -> {
                        RecentSearches.remember(entry)
                        PlayerController.playRadio(track)
                    }
                    route != null -> {
                        RecentSearches.remember(entry)
                        app.open(route)
                    }
                    else -> SearchModel.type(entry.title)
                }
            }
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (entry.kind == RecentSearches.Kind.QUERY) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Secondary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Search, null, tint = Secondary)
            }
        } else {
            val round = entry.kind == RecentSearches.Kind.ARTIST
            Artwork(
                entry.artworkUrl, Modifier.size(48.dp), if (round) CircleShape else RoundedCornerShape(coverCorner(6.dp)),
                if (round) Icons.Rounded.Person else Icons.Rounded.MusicNote,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val subtitle = when {
                entry.subtitle.isEmpty() -> null
                entry.kind == RecentSearches.Kind.SONG -> tr("Brano · %@", entry.subtitle)
                else -> entry.subtitle
            }
            if (subtitle != null) Text(subtitle, color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { RecentSearches.remove(entry) }) { Icon(Icons.Rounded.Close, tr("Rimuovi"), tint = Secondary) }
    }
}

/** YouTube Music's top result, large: an artist (round), an album or a playlist. */
@Composable
private fun TopResult(item: MusicItem) {
    val app = LocalApp.current
    val round = item.kind == MusicItem.Kind.ARTIST
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clickable {
                RecentSearches.remember(item)
                item.route()?.let(app::open) ?: item.track?.let(PlayerController::playRadio)
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            item.artworkUrl, Modifier.size(88.dp), if (round) CircleShape else RoundedCornerShape(10.dp),
            if (round) Icons.Rounded.Person else Icons.Rounded.MusicNote,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.subtitle.isNotEmpty()) Text(item.subtitle, color = Secondary, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
