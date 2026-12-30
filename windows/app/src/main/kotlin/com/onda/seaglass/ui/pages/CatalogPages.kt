package com.onda.seaglass.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import com.onda.seaglass.data.RecentSearches
import com.onda.seaglass.data.SongLink
import com.onda.seaglass.ui.Hoverable
import com.onda.seaglass.ui.TrackMenu
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.data.SongDetails
import com.onda.seaglass.model.AlbumPage
import com.onda.seaglass.model.ArtistPage
import com.onda.seaglass.model.CatalogResults
import com.onda.seaglass.model.MusicItem
import com.onda.seaglass.model.PlaylistPage
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration
import com.onda.seaglass.ui.EmptyState
import com.onda.seaglass.ui.ItemCard
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.styleShape
import com.onda.seaglass.ui.coverShape
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PageAction
import com.onda.seaglass.ui.PageCover
import com.onda.seaglass.ui.PageHeader
import com.onda.seaglass.ui.PillButton
import com.onda.seaglass.ui.PlayShuffleButtons
import com.onda.seaglass.ui.RemoteImage
import com.onda.seaglass.ui.Route
import com.onda.seaglass.ui.SectionHeader
import com.onda.seaglass.ui.Shelf
import com.onda.seaglass.ui.Style
import com.onda.seaglass.ui.TrackCard
import com.onda.seaglass.ui.TrackList
import com.onda.seaglass.ui.accent
import com.onda.seaglass.ui.classicHomeTint
import com.onda.seaglass.ui.classicTint
import com.onda.seaglass.ui.classicWash
import com.onda.seaglass.ui.downloadAction
import com.onda.seaglass.ui.rememberCoverTone
import kotlinx.coroutines.delay

/**
 * A page's scrolling column, with the window's margins. [cover] is the page's (a playlist's, an album's, an
 * artist's): in Seaglass's style it colours the window, in Classico it washes down from the page's top, as
 * the green does on the [home]. Onda's pages keep their waves.
 */
@Composable
fun Page(cover: String? = null, home: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    val scroll = rememberScrollState()
    val tone = rememberCoverTone(cover)
    val classic = palette.style == Style.CLASSIC
    if (palette.style == Style.SEAGLASS) {
        DisposableEffect(cover) {
            PageCover.url = cover
            onDispose { if (PageCover.url == cover) PageCover.url = null }
        }
    }
    val wash = when {
        !classic -> Modifier
        home -> Modifier.classicWash(classicHomeTint(), 300.dp)
        else -> Modifier.classicWash(tone?.let { classicTint(it) }) { scroll.value }
    }
    // Seaglass's links and the song playing take the cover's colour too.
    val colours = if (palette.style == Style.SEAGLASS && tone != null) palette.copy(accent = tone.accent(palette.dark)) else palette
    CompositionLocalProvider(LocalPalette provides colours) {
        Column(Modifier.fillMaxSize().then(wash).verticalScroll(scroll).padding(horizontal = 28.dp).padding(top = 16.dp, bottom = 32.dp), content = content)
    }
}

/** What a page shows while it loads, or when it couldn't. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Done<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** What came, or null while it loads or when it couldn't. */
val <T> Load<T>.value: T? get() = (this as? Load.Done)?.value

@Composable
fun <T> load(key: Any?, block: suspend () -> T): Load<T> = produceState<Load<T>>(Load.Loading, key) {
    value = Load.Loading
    value = runCatching { block() }.fold({ Load.Done(it) }, { Load.Failed(it.message ?: tr("Errore di rete")) })
}.value

@Composable
fun <T> Loaded(state: Load<T>, content: @Composable (T) -> Unit) {
    when (state) {
        Load.Loading -> Box(Modifier.fillMaxWidth().padding(top = 120.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = LocalPalette.current.accent)
        }
        is Load.Failed -> EmptyState(Icons.Rounded.CloudOff, tr("Impossibile caricare"), state.message)
        is Load.Done -> content(state.value)
    }
}

// MARK: Search

@Composable
fun SearchPage(route: Route.Search) {
    val palette = LocalPalette.current
    val query = route.query.trim()
    if (query.isEmpty()) {
        val recent by RecentSearches.entries.collectAsState()
        Page {
            Text(tr("Cerca"), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = palette.text)
            if (recent.isEmpty()) {
                EmptyState(Icons.Rounded.Search, tr("Cerca brani, artisti, album e playlist"), tr("Scrivi nel campo in alto a sinistra."))
            } else {
                SectionHeader(tr("Ricerche recenti"), tr("Cancella ricerche recenti")) { RecentSearches.clear() }
                recent.forEach { entry -> RecentSearchRow(entry) }
            }
        }
        return
    }
    // As you type: the search starts once the typing pauses.
    val results = load(query) {
        delay(300)
        // The link of a song becomes the search for that song.
        val linked = SongLink.parse(query)?.let { SongLink.song(it) }
        val words = linked?.words ?: query
        val found = Recommendations.withoutLongMixes(InnerTube.searchSongs(words))
        val songs = if (linked == null) found else SongLink.results(linked, found)
        val catalog = runCatching { InnerTube.searchCatalog(words) }.getOrDefault(CatalogResults())
        val playlists = runCatching { InnerTube.searchPlaylists(words) }.getOrDefault(emptyList())
        Triple(songs, catalog, playlists)
    }
    Page {
        Text(tr("Risultati per “%@”", query), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = palette.text)
        Loaded(results) { (songs, catalog, playlists) ->
            if (songs.isEmpty() && catalog.isEmpty && playlists.isEmpty()) {
                EmptyState(Icons.Rounded.Search, tr("Nessun risultato"))
                return@Loaded
            }
            catalog.top?.let { top ->
                SectionHeader(tr("Risultato principale"))
                ItemCard(top, size = 200.dp) {
                    RecentSearches.remember(top)
                    if (top.kind == MusicItem.Kind.SONG && top.track != null) Player.play(listOf(top.track!!)) else Nav.open(top)
                }
            }
            if (songs.isNotEmpty()) {
                SectionHeader(tr("Brani"))
                TrackList(songs.take(8), query, onPlay = { RecentSearches.remember(it) })
            }
            if (catalog.artists.isNotEmpty()) {
                SectionHeader(tr("Artisti"))
                Shelf { catalog.artists.forEach { ItemCard(it, 150.dp) { RecentSearches.remember(it); Nav.open(it) } } }
            }
            if (catalog.albums.isNotEmpty()) {
                SectionHeader(tr("Album"))
                Shelf { catalog.albums.forEach { ItemCard(it) { RecentSearches.remember(it); Nav.open(it) } } }
            }
            val allPlaylists = (catalog.playlists + playlists).distinctBy { it.id }
            if (allPlaylists.isNotEmpty()) {
                SectionHeader(tr("Playlist"))
                Shelf { allPlaylists.forEach { ItemCard(it) { RecentSearches.remember(it); Nav.open(it) } } }
            }
        }
    }
}

/**
 * One recent search: a song plays (from the recent songs) with a click and has its menu on
 * right-click, as in any list; an artist, album or playlist opens; a search is run again. The ×
 * removes it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RecentSearchRow(entry: RecentSearches.Entry) {
    val palette = LocalPalette.current
    var menu by remember { mutableStateOf(false) }
    fun open() {
        val track = entry.track
        val item = entry.item
        when {
            track != null -> {
                RecentSearches.remember(track)
                Player.play(listOf(track))
            }
            item != null -> {
                RecentSearches.remember(item)
                Nav.open(item)
            }
            else -> {
                RecentSearches.remember(entry.title)
                Nav.replace(Route.Search(entry.title))
            }
        }
    }
    Hoverable { hovered ->
        Row(
            Modifier.fillMaxWidth().height(60.dp).clip(styleShape(8.dp, 12.dp))
                .background(if (hovered) palette.cardHover else Color.Transparent)
                .clickable { open() }
                .onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) menu = true }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                when (entry.kind) {
                    RecentSearches.Kind.QUERY -> Box(Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(palette.elevated), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Search, null, tint = palette.secondary)
                    }
                    RecentSearches.Kind.ARTIST -> RemoteImage(entry.artworkUrl, Modifier.size(44.dp), CircleShape)
                    else -> RemoteImage(entry.artworkUrl, Modifier.size(44.dp), coverShape(8.dp))
                }
                val track = entry.track
                if (track != null) {
                    TrackMenu(track, menu, { menu = false }) { close ->
                        DropdownMenuItem(text = { Text(tr("Rimuovi dalla cronologia")) }, leadingIcon = { Icon(Icons.Rounded.Close, null) }, onClick = { close(); RecentSearches.remove(entry) })
                    }
                } else {
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(tr("Rimuovi dalla cronologia")) }, leadingIcon = { Icon(Icons.Rounded.Close, null) }, onClick = { menu = false; RecentSearches.remove(entry) })
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.title, color = palette.text, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = when (entry.kind) {
                    RecentSearches.Kind.QUERY -> ""
                    RecentSearches.Kind.SONG -> tr("Brano · %@", entry.subtitle)
                    RecentSearches.Kind.ARTIST -> tr("Artista")
                    else -> entry.subtitle
                }
                if (subtitle.isNotBlank()) Text(subtitle, color = palette.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(
                Icons.Rounded.Close, tr("Rimuovi dalla cronologia"),
                Modifier.size(30.dp).clip(CircleShape).clickable { RecentSearches.remove(entry) }.padding(6.dp),
                tint = if (hovered) palette.text else palette.secondary,
            )
        }
    }
}

// MARK: Artist, album, playlist

@Composable
fun ArtistPageView(route: Route.Artist) {
    val palette = LocalPalette.current
    val page = load(route) {
        val id = route.id
        if (id != null) {
            runCatching { InnerTube.artist(id) }.getOrNull()?.let { return@load it }
        }
        val found = InnerTube.artistId(route.name) ?: throw java.io.IOException(tr("Artista non disponibile"))
        InnerTube.artist(found)
    }
    Page(page.value?.artworkUrl) {
        Loaded(page) { artist: ArtistPage ->
            PageHeader(artist.name, artist.monthlyListeners, null, artist.artworkUrl, round = true) {
                val radio = artist.topSongs.firstOrNull()?.let { first ->
                    PageAction(tr("Radio dell'artista"), Icons.Rounded.Radio) { Player.play(listOf(first), 0, tr("Radio dell'artista")) }
                }
                PlayShuffleButtons(artist.topSongs, artist.name, more = listOfNotNull(radio))
            }
            if (artist.topSongs.isNotEmpty()) {
                SectionHeader(tr("Brani più ascoltati"), artist.songsPlaylistId?.let { tr("Tutti i brani") }) {
                    artist.songsPlaylistId?.let { Nav.open(Route.RemotePlaylist(it, tr("%@: tutti i brani", artist.name))) }
                }
                TrackList(artist.topSongs, artist.name)
            }
            artist.shelves.forEach { shelf ->
                SectionHeader(shelf.title)
                Shelf {
                    shelf.items.forEach { item ->
                        if (item.kind == MusicItem.Kind.SONG && item.track != null) TrackCard(item.track!!) { Player.play(listOf(item.track!!)) }
                        else ItemCard(item) { Nav.open(item) }
                    }
                }
            }
            artist.about?.takeIf { it.isNotBlank() }?.let { about ->
                SectionHeader(tr("Informazioni"))
                Text(about, color = palette.secondary, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 12, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun AlbumPageView(id: String) {
    val page = load(id) { InnerTube.album(id) }
    Page(page.value?.artworkUrl) {
        Loaded(page) { album: AlbumPage ->
            val artistId = album.tracks.firstNotNullOfOrNull { it.artistId }
            PageHeader(
                album.title, album.artist, listOf(album.kindAndYear, album.details).filter { it.isNotBlank() }.joinToString(" · "), album.artworkUrl,
                onSubtitle = artistId?.let { artist -> { Nav.open(Route.Artist(artist, album.artist)) } },
            ) {
                PlayShuffleButtons(album.tracks, album.title, more = listOfNotNull(saveAction(tr("Salva come playlist"), album.title, album.tracks), downloadAction(album.tracks)))
            }
            TrackList(album.tracks, album.title, numbered = true, showArtwork = false)
        }
    }
}

@Composable
fun RemotePlaylistPageView(route: Route.RemotePlaylist) {
    val page = load(route.id) { InnerTube.playlist(route.id) }
    Page(page.value?.let { it.artworkUrl ?: it.tracks.firstOrNull()?.artworkUrl }) {
        Loaded(page) { playlist: PlaylistPage ->
            val name = playlist.title.ifBlank { route.title }
            PageHeader(name, null, playlist.subtitle, playlist.artworkUrl ?: playlist.tracks.firstOrNull()?.largeArtwork) {
                PlayShuffleButtons(playlist.tracks, name, more = listOfNotNull(saveAction(tr("Salva nella libreria"), name, playlist.tracks), downloadAction(playlist.tracks)))
            }
            TrackList(playlist.tracks, name)
        }
    }
}

/** Copies an album's or a playlist's songs into a playlist of the library; a tick once done. */
@Composable
private fun saveAction(label: String, name: String, tracks: List<Track>): PageAction? {
    var saved by remember(name) { mutableStateOf(false) }
    if (tracks.isEmpty()) return null
    if (saved) return PageAction(tr("Salvato"), Icons.Rounded.CheckCircle, enabled = false, on = true) {}
    return PageAction(label, Icons.Rounded.AddCircleOutline) {
        Library.createPlaylist(name, tracks)
        saved = true
        Nav.toast(tr("Playlist salvata"))
    }
}

/** "Informazioni sul brano": the release, the label and the credits, as YouTube Music has them. */
@Composable
fun SongInfoPage(track: Track) {
    val palette = LocalPalette.current
    val details = load(track.videoId) { SongDetails.load(track.videoId) }
    Page(track.artworkUrl) {
        PageHeader(track.title, track.artist, track.album, track.largeArtwork) {
            PillButton(tr("Riproduci"), Icons.Rounded.PlayArrow, prominent = true) { Player.play(listOf(track)) }
        }
        Loaded(details) { info ->
            @Composable
            fun row(label: String, value: String?) {
                if (value.isNullOrBlank()) return
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(label, color = palette.secondary, fontSize = 14.sp, modifier = Modifier.width(220.dp))
                    Text(value, color = palette.text, fontSize = 14.sp)
                }
            }
            SectionHeader(tr("Brano"))
            row(tr("Uscita"), info.releaseDate)
            row(tr("Durata"), track.duration?.let { formatDuration(it) })
            row(tr("Riproduzioni su YouTube"), info.views?.let { "%,d".format(it) })
            row(tr("Distribuito da"), info.label)
            info.copyright?.let { Text(it, color = palette.secondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp)) }
            if (info.credits.isNotEmpty()) {
                SectionHeader(tr("Crediti"))
                info.credits.forEach { (role, names) -> row(role, names.joinToString(", ")) }
            }
            info.description?.let {
                SectionHeader(tr("Descrizione"))
                Text(it, color = palette.secondary, fontSize = 13.sp, maxLines = 14, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(tr("Volume uniforme") + ": " + if (Prefs.normalizeVolume.value) tr("Attivo") else tr("Disattivato"), color = palette.tertiary, fontSize = 12.sp)
    }
}
