package com.onda.seaglass.ui

import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.SpeakerNotes
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.audio.isLocal
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.onda.seaglass.data.LyricLine
import com.onda.seaglass.data.Lyrics
import com.onda.seaglass.data.LyricsDelays
import com.onda.seaglass.data.LyricsEditing
import com.onda.seaglass.data.LyricsRomanizer
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.ui.pages.VerseDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.LyricsState
import com.onda.seaglass.data.LyricsTranslator
import com.onda.seaglass.data.NowPlayingLyrics
import kotlinx.coroutines.withContext

// MARK: What's playing

/** The right panel's "In riproduzione", as Spotify's: the cover large, the song, and what comes next. */
@Composable
fun NowPlayingPanel() {
    val palette = LocalPalette.current
    val state by Player.state.collectAsState()
    val liked by Library.liked.collectAsState()
    val track = state.current
    if (track == null) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(tr("Scegli un brano da ascoltare."), color = palette.secondary, fontSize = 14.sp, textAlign = TextAlign.Center)
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        RemoteImage(track.largeArtwork, Modifier.fillMaxWidth().aspectRatio(1f).clickable { Nav.fullPlayer = true }, coverShape(14.dp))
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = track.albumId != null) { track.albumId?.let { Nav.open(Route.Album(it)) } })
                Text(track.artist, color = palette.secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = Nav.hasArtist(track)) { Nav.openArtist(track) })
            }
            // (An episode is kept by following its podcast.)
            if (!track.isLocal && !track.isPodcastEpisode) {
                val isLiked = liked.any { it.videoId == track.videoId }
                IconButton(onClick = { Library.toggleLike(track) }) {
                    Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, tr(if (isLiked) "Rimuovi dai preferiti" else "Aggiungi ai preferiti"),
                        tint = if (isLiked) palette.accent else palette.secondary)
                }
            }
        }
        if (track.isPodcastEpisode) EpisodeCard(track) else LyricsPreviewCard(track)
        if (!track.isLocal && !track.isPodcastEpisode) {
            PanelCard(Modifier.padding(top = 16.dp), onClick = { Nav.open(Route.SongInfo(track)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = palette.secondary)
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Informazioni sul brano"), color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        val next = state.upcoming.firstOrNull()?.track
        if (next != null) {
            PanelCard(Modifier.padding(top = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Prossimo in coda"), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(tr("Apri coda"), color = palette.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { Nav.panel = Nav.Panel.QUEUE }.padding(4.dp))
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(6.dp)).clickable { Player.next() }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RemoteImage(next.resized(120), Modifier.size(48.dp), coverShape(8.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(next.title, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(next.artist, color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                state.nextMix?.let { mix ->
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = palette.accent)
                        Spacer(Modifier.width(6.dp))
                        Text(tr("AutoMix") + " · " + mix, color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        if (!track.isLocal && !track.isPodcastEpisode) {
            ArtistCard(track)
            CreditsCard(track)
        }
    }
}

/** The first lines of the episode's description: a click opens it whole, with the chapters. */
@Composable
private fun EpisodeCard(track: Track) {
    val palette = LocalPalette.current
    val episode = rememberEpisode(track)
    val notes = remember(episode) { episode?.notes.orEmpty().lines().filter { it.isNotBlank() }.joinToString("\n") }
    if (notes.isEmpty()) return
    PanelCard(Modifier.padding(top = 16.dp), onClick = { Nav.panel = Nav.Panel.LYRICS }) {
        Text(tr(if (episode?.chapters.isNullOrEmpty()) "Descrizione" else "Capitoli"), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(notes, color = palette.secondary, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * "Informazioni sull'artista", as under the iPhone's classic player: the artist's photo with the title on it,
 * the name, the monthly listeners when YouTube gives them, "Vai all'artista" and the biography, three lines
 * with "mostra altro". One request per song's artist; nothing when the page can't be read.
 */
@Composable
private fun ArtistCard(track: Track) {
    val palette = LocalPalette.current
    val page by produceState<com.onda.seaglass.model.ArtistPage?>(null, track.artistId, track.primaryArtist) {
        value = null
        val id = track.artistId ?: return@produceState
        value = runCatching { com.onda.seaglass.data.InnerTube.artist(id) }.getOrNull()
    }
    val artist = page ?: return
    var expanded by remember(track.artistId) { mutableStateOf(false) }
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(styleShape(8.dp, 18.dp)).background(panelCardColor(palette))) {
        Box(Modifier.fillMaxWidth().height(200.dp)) {
            RemoteImage(artist.artworkUrl, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent, Color.Transparent))))
            Text(tr("Informazioni sull'artista"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
        }
        Column(Modifier.padding(16.dp)) {
            Text(artist.name.ifBlank { track.primaryArtist }, color = palette.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            artist.monthlyListeners?.let { Text(it, color = palette.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)) }
            Box(
                Modifier.padding(top = 12.dp).clip(RoundedCornerShape(50)).border(1.dp, palette.secondary, RoundedCornerShape(50))
                    .clickable { Nav.open(Route.Artist(track.artistId, track.primaryArtist)) }.padding(horizontal = 14.dp, vertical = 6.dp),
            ) { Text(tr("Vai all'artista"), color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            artist.about?.takeIf { it.isNotBlank() }?.let { about ->
                Text(about, color = palette.secondary, fontSize = 13.sp, lineHeight = 19.sp, maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                if (about.length > 150) {
                    Text(tr(if (expanded) "mostra meno" else "mostra altro"), color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(4.dp)).clickable { expanded = !expanded }.padding(vertical = 2.dp))
                }
            }
        }
    }
}

/**
 * "Riconoscimenti": the first four people behind the song with their roles, from what the label sent with
 * it (SongDetails); "Mostra tutto" opens "Informazioni sul brano". The song's own artists open their page.
 */
@Composable
private fun CreditsCard(track: Track) {
    val palette = LocalPalette.current
    val details by produceState<com.onda.seaglass.data.SongDetails?>(null, track.videoId) {
        value = null
        value = runCatching { com.onda.seaglass.data.SongDetails.load(track.videoId) }.getOrNull()
    }
    val people = remember(details, track.videoId) { (details ?: com.onda.seaglass.data.SongDetails()).people(track.artists).take(4) }
    if (people.isEmpty()) return
    PanelCard(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Riconoscimenti"), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(tr("Mostra tutto"), color = palette.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { Nav.open(Route.SongInfo(track)) }.padding(4.dp))
        }
        people.forEach { (name, roles) ->
            val isArtist = track.artists.any { it.equals(name, ignoreCase = true) }
            Column(
                Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = isArtist) { Nav.open(Route.Artist(if (name.equals(track.primaryArtist, true)) track.artistId else null, name)) }
                    .padding(vertical = 2.dp),
            ) {
                Text(name, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(roles.joinToString(", "), color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * "Anteprima del testo", as under the iPhone's classic player: a card in the cover's colour with four lines
 * of the lyrics from the one before the line being sung (the first four of plain lyrics), the sung ones
 * bright. A click on it, or on "Mostra testo", opens the lyrics in the panel. Nothing when there are none.
 */
@Composable
private fun LyricsPreviewCard(track: Track) {
    val palette = LocalPalette.current
    val lyrics by NowPlayingLyrics.state.collectAsState()
    val position by Player.position.collectAsState()
    val (lines, active) = when (val current = lyrics) {
        is LyricsState.Synced -> {
            val sung = current.lines.indexOfLast { it.time <= position + 0.25 }
            val from = (sung - 1).coerceIn(0, maxOf(0, current.lines.size - 4))
            current.lines.drop(from).take(4).map { it.text.ifBlank { "♪" } } to (sung - from)
        }
        is LyricsState.Plain -> current.text.lines().filter { it.isNotBlank() }.take(4) to Int.MAX_VALUE
        else -> return
    }
    if (lines.isEmpty()) return
    val tint by produceState<Color?>(CoverColors.cached(track.resized(226)), track.videoId) { value = CoverColors.of(track.resized(226)) }
    val onda = palette.style == Style.ONDA
    val base = mix(tint ?: palette.accent, Color.White, 0.08f)
    Column(
        Modifier.padding(top = 16.dp).fillMaxWidth().clip(styleShape(8.dp, 18.dp))
            .background(if (onda) mixBlack(base, 0.35f) else base)
            .clickable { Nav.panel = Nav.Panel.LYRICS }
            .drawBehind {
                // Onda's wave behind the lines, from the card's top edge.
                if (onda) drawPath(ondaWave(size, depth = 0.55f, swell = 0.1f, phase = 0.2f), Brush.linearGradient(OndaColors.wave), alpha = 0.22f)
            }
            .padding(16.dp),
    ) {
        Text(tr("Anteprima del testo"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            lines.forEachIndexed { index, line ->
                val sung = index <= active
                Text(
                    line, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold,
                    color = if (sung) Color.White else if (onda) Color.White.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.8f),
                )
            }
        }
        Box(
            Modifier.padding(top = 14.dp).clip(RoundedCornerShape(50))
                .background(if (onda) Brush.linearGradient(OndaColors.wave) else Brush.linearGradient(listOf(Color.White, Color.White)))
                .clickable { Nav.panel = Nav.Panel.LYRICS }
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(tr("Mostra testo"), color = if (onda) Color.White else Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The panel's cards: Classico's dark grey (Spotify's), the style's card colour otherwise. */
private fun panelCardColor(palette: Palette): Color = if (palette.dark && palette.style == Style.CLASSIC) Color(0xFF1F1F1F) else palette.card

@Composable
private fun PanelCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Hoverable { hovered ->
        Column(
            modifier.fillMaxWidth().clip(styleShape(8.dp, 18.dp))
                .background(if (hovered && onClick != null) palette.cardHover else panelCardColor(palette))
                .clickable(enabled = onClick != null) { onClick?.invoke() }
                .padding(16.dp),
        ) { content() }
    }
}

// MARK: The queue

/** The queue: what plays, what comes next (to reorder or remove), with AutoMix's plan for the next song. */
@Composable
fun QueuePanel(light: Boolean = false) {
    // In a room the queue is everyone's: the player's own doesn't say who added what.
    if (ListenTogether.state.collectAsState().value.info != null) return RoomPanel(light)
    val palette = LocalPalette.current
    val state by Player.state.collectAsState()
    val text = if (light) Color.White else palette.text
    val dim = if (light) Color.White.copy(alpha = 0.7f) else palette.secondary
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        val current = state.current
        if (current == null) {
            Text(tr("La coda è vuota."), color = dim, fontSize = 14.sp, modifier = Modifier.padding(top = 20.dp, start = 4.dp))
            return@Column
        }
        Text(tr("In riproduzione"), color = text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 6.dp))
        QueueRow(current.title, current.artist, current.resized(120), highlighted = true, light = light)
        Row(Modifier.padding(start = 4.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (!state.source.isNullOrBlank()) tr("Prossimi da: %@", state.source!!) else tr("Prossimi brani"),
                color = text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (state.upcoming.isNotEmpty()) {
                Text(tr("Svuota"), color = dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { Player.clearUpcoming() }.padding(4.dp))
            }
        }
        state.nextMix?.let { mix ->
            Row(Modifier.padding(start = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(15.dp), tint = palette.accent)
                Spacer(Modifier.width(6.dp))
                Text(tr("AutoMix") + " · " + mix, color = palette.accent, fontSize = 13.sp)
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(state.upcoming, key = { _, entry -> entry.id }) { offset, entry ->
                val index = state.index + 1 + offset
                QueueRow(
                    entry.track.title, entry.track.artist, entry.track.resized(120), light = light,
                    onClick = { Player.jump(index) },
                    actions = {
                        IconButton(onClick = { Player.move(index, index - 1) }, Modifier.size(28.dp), enabled = offset > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, tr("Sposta su"), tint = dim)
                        }
                        IconButton(onClick = { Player.move(index, index + 1) }, Modifier.size(28.dp), enabled = index + 1 < state.queue.size) {
                            Icon(Icons.Rounded.KeyboardArrowDown, tr("Sposta giù"), tint = dim)
                        }
                        IconButton(onClick = { Player.removeFromQueue(entry.id) }, Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, tr("Rimuovi"), tint = dim)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun QueueRow(
    title: String, subtitle: String, artwork: String?, highlighted: Boolean = false, light: Boolean = false,
    onClick: (() -> Unit)? = null, actions: @Composable () -> Unit = {},
) {
    val palette = LocalPalette.current
    Hoverable { hovered ->
        Row(
            Modifier.fillMaxWidth().clip(styleShape(6.dp, 12.dp))
                .background(if (hovered && onClick != null) (if (light) Color.White.copy(alpha = 0.1f) else palette.cardHover) else Color.Transparent)
                .clickable(enabled = onClick != null) { onClick?.invoke() }
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RemoteImage(artwork, Modifier.size(44.dp), coverShape(8.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = if (highlighted) palette.accent else if (light) Color.White else palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = if (light) Color.White.copy(alpha = 0.7f) else palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (hovered) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { actions() }
        }
    }
}

// MARK: The lyrics

/** The lyrics' translation for the song playing, as it goes. */
private sealed interface Translation {
    data object Off : Translation
    data object Working : Translation
    data class Done(val lines: List<String>) : Translation
    data class Failed(val message: String, val signIn: Boolean, val premium: Boolean) : Translation
}

@Composable
private fun rememberTranslation(id: String?, lines: List<String>?): Translation {
    val on by Prefs.lyricsTranslate.state.collectAsState()
    val target by Prefs.translationTarget.state.collectAsState()
    val result by produceState<Translation>(Translation.Off, id, lines, on, target) {
        if (!on || id == null || lines.isNullOrEmpty()) {
            value = Translation.Off
            return@produceState
        }
        value = Translation.Working
        value = try {
            Translation.Done(LyricsTranslator.translate(id, lines))
        } catch (e: LyricsTranslator.TranslationException) {
            Translation.Failed(e.message.orEmpty(), e.signIn, e.premium)
        }
    }
    return result
}

/**
 * "Traduci": the translation on or off (Premium, as on the iPhone), and the language it goes into.
 * [light] is the full player's.
 */
@Composable
fun TranslateButton(light: Boolean = false, disc: Boolean = false) {
    if (playsEpisode()) return
    val palette = LocalPalette.current
    val on by Prefs.lyricsTranslate.state.collectAsState()
    val target by Prefs.translationTarget.state.collectAsState()
    var menu by remember { mutableStateOf(false) }
    Box {
        BarButton(Icons.Rounded.Translate, tr("Traduci"), active = on, size = 20, light = light, disc = disc) {
            if (!com.onda.seaglass.account.Account.unlocks()) {
                Nav.premium = tr("Traduzione dei testi")
            } else {
                menu = true
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (on) tr("Nascondi traduzione") else tr("Mostra traduzione"), fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(Icons.Rounded.Translate, null) },
                onClick = {
                    menu = false
                    Prefs.lyricsTranslate.value = !on
                    // The translation goes with the lyrics: show them if they're hidden.
                    if (!on && !Nav.fullPlayer && Nav.panel != Nav.Panel.LYRICS) Nav.panel = Nav.Panel.LYRICS
                    if (!on && Nav.fullPlayer) Nav.fullPlayerSide = Nav.FullSide.LYRICS
                },
            )
            Text(tr("Traduci in"), color = palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            val current = LyricsTranslator.target()
            LyricsTranslator.languages.sortedBy { LyricsTranslator.languageName(it) }.forEach { language ->
                DropdownMenuItem(
                    text = { Text(LyricsTranslator.languageName(language), color = if (language == current) palette.accent else palette.text) },
                    onClick = {
                        menu = false
                        Prefs.translationTarget.value = language
                        Prefs.lyricsTranslate.value = true
                    },
                )
            }
        }
    }
}

/** Each line in Latin letters, as it's read ("" where it already is), with "Testo in lettere latine" on; null when there's none to write. */
@Composable
private fun rememberLatin(lines: List<String>?): List<String>? {
    val on by Prefs.latinLyrics.state.collectAsState()
    val latin by produceState<List<String>?>(null, lines, on) {
        value = null
        if (on && !lines.isNullOrEmpty()) value = withContext(Dispatchers.Default) { LyricsRomanizer.romanize(lines) }
    }
    return latin
}

/** Under the lyrics: a verse to share as an image, and where the lyrics come from ([sources]: its menu is open). */
@Composable
private fun LyricsFooter(lines: List<String>, light: Boolean, sources: Boolean, onSources: (Boolean) -> Unit, onEdit: () -> Unit, onShare: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (lines.any { it.isNotBlank() }) FooterChip(tr("Condividi una strofa"), light, onShare)
        LyricsSourceButton(light, sources, onSources, onEdit)
    }
}

@Composable
private fun FooterChip(title: String, light: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Text(
        title, color = if (light) Color.White.copy(alpha = 0.8f) else palette.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(if (light) Color.White.copy(alpha = 0.12f) else palette.cardHover)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** "Tempo del testo": the song's lyrics half a second later or earlier at a time, for those that run early or late. */
@Composable
internal fun LyricsDelayRow(delay: Double, onChange: (Double) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).widthIn(min = 260.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Tempo del testo"), color = palette.text, fontSize = 14.sp)
            if (delay != 0.0) Text(tr("Rimetti a posto"), color = palette.accent, fontSize = 12.sp, modifier = Modifier.clickable { onChange(0.0) })
        }
        IconButton(enabled = delay > -LyricsDelays.LIMIT, onClick = { onChange(delay - LyricsDelays.STEP) }) { Icon(Icons.Rounded.Remove, tr("Mostra il testo prima"), tint = palette.text) }
        Text(
            (if (delay > 0) "+" else "") + String.format(com.onda.seaglass.core.L10n.locale, "%.1f s", delay),
            color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.width(54.dp),
        )
        IconButton(enabled = delay < LyricsDelays.LIMIT, onClick = { onChange(delay + LyricsDelays.STEP) }) { Icon(Icons.Rounded.Add, tr("Mostra il testo dopo"), tint = palette.text) }
    }
}

/** "Fonte del testo": every version of the song's lyrics that was found, and the one shown; and their time. The choices are remembered for the song. */
@Composable
private fun LyricsSourceButton(light: Boolean, menu: Boolean, onMenu: (Boolean) -> Unit, onEdit: () -> Unit) {
    val palette = LocalPalette.current
    val versions by NowPlayingLyrics.versions.collectAsState()
    val chosen by NowPlayingLyrics.chosen.collectAsState()
    Box {
        FooterChip(tr("Fonte del testo"), light) { NowPlayingLyrics.findVersions(); onMenu(true) }
        DropdownMenu(menu, { onMenu(false) }) {
            val all = versions
            val shown by NowPlayingLyrics.state.collectAsState()
            val delay by NowPlayingLyrics.delay.collectAsState()
            if (shown is LyricsState.Synced) LyricsDelayRow(delay, NowPlayingLyrics::moveTo)
            val current = NowPlayingLyrics.current(all)
            if (current != null) Text(tr("Attuale: %@", current.title), color = palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            if (all != null && all.size > 1) DropdownMenuItem(
                text = {
                    Column {
                        Text(tr("Prova un'altra fonte"), fontWeight = FontWeight.SemiBold)
                        Text(tr("Passa alla versione successiva, se questa non va bene"), color = palette.secondary, fontSize = 12.sp)
                    }
                },
                onClick = { NowPlayingLyrics.tryAnother() },
            )
            DropdownMenuItem(
                text = { Text(tr("Automatica") + " · " + tr("La migliore trovata"), color = if (chosen == null) palette.accent else palette.text) },
                onClick = { onMenu(false); NowPlayingLyrics.choose(null) },
            )
            when {
                all == null -> CircularProgressIndicator(Modifier.padding(16.dp).size(18.dp), color = palette.accent, strokeWidth = 2.dp)
                all.isEmpty() -> Text(tr("Nessuna fonte ha il testo di questo brano."), color = palette.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                else -> all.forEach { version ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                listOfNotNull(version.title, version.duration?.let(::formatDuration), version.timing.title).joinToString(" · "),
                                color = if (chosen == version.id) palette.accent else palette.text,
                            )
                        },
                        onClick = { onMenu(false); NowPlayingLyrics.choose(version) },
                    )
                }
            }
            DropdownMenuItem(
                text = { Text(tr("Scrivi o correggi il testo"), color = palette.text) },
                onClick = { onMenu(false); onEdit() },
            )
        }
    }
}

/**
 * "Scrivi o correggi il testo": the user's own words for the song playing when it opened, kept on this computer (see
 * [LyricsEditing] for how they keep following the voice).
 */
@Composable
internal fun LyricsEditor(onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val track = remember { Player.state.value.current } ?: return onDismiss()
    val over = remember { NowPlayingLyrics.asWritten }
    val before = remember { LyricsEditing.text(over) }
    val hasOwn = remember { Lyrics.own(track) != null }
    var text by remember { mutableStateOf(before) }
    var removing by remember { mutableStateOf(false) }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(tr("Eliminare il testo che hai scritto?")) },
            confirmButton = { TextButton({ NowPlayingLyrics.removeOwn(track); onDismiss() }) { Text(tr("Elimina il tuo testo")) } },
            dismissButton = { TextButton({ removing = false }) { Text(tr("Annulla")) } },
        )
        return
    }
    AlertDialog(
        // (A click outside doesn't throw away what was typed.)
        onDismissRequest = { if (text == before) onDismiss() },
        title = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    tr("Una riga per verso: se cambi le parole, i tempi restano. Puoi anche incollare un testo con i suoi tempi (.lrc)."),
                    color = palette.secondary, fontSize = 13.sp,
                )
                OutlinedTextField(text, { text = it }, label = { Text(tr("Testo del brano")) }, modifier = Modifier.fillMaxWidth().height(360.dp).typing())
                if (hasOwn) TextButton({ removing = true }) { Text(tr("Elimina il tuo testo")) }
            }
        },
        confirmButton = {
            TextButton({ NowPlayingLyrics.write(track, over, text); onDismiss() }, enabled = text.isNotBlank() && text != before) { Text(tr("Salva")) }
        },
        dismissButton = { TextButton(onDismiss) { Text(tr("Annulla")) } },
    )
}

/**
 * The line being sung, its words lighting up one by one as they're sung. The time is read often only here,
 * only for a line timed by words and only while the music plays.
 */
@Composable
private fun sungWords(line: LyricLine, playing: Boolean, waiting: Color): AnnotatedString {
    var sung by remember(line) { mutableStateOf(line.sungLength(Player.heard)) }
    LaunchedEffect(line, playing) {
        while (true) {
            sung = line.sungLength(Player.heard)
            if (!playing) break
            delay(40)
        }
    }
    return buildAnnotatedString {
        append(line.text)
        if (sung < line.text.length) addStyle(SpanStyle(color = waiting), sung, line.text.length)
    }
}

/**
 * The lyrics: synced ones follow the song, the line being sung large and bright, and a click on
 * a line goes there; plain ones are shown as they are. With the translation on, each line has its
 * translation under it, and before it how it's read in Latin letters if the user wants that too. [compact] is the side panel, otherwise the full player.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LyricsPanel(compact: Boolean, light: Boolean = false) {
    Player.state.collectAsState().value.current?.takeIf { it.isPodcastEpisode }?.let { return EpisodeNotes(it, compact, light) }
    val palette = LocalPalette.current
    val lyrics by NowPlayingLyrics.state.collectAsState()
    val position by Player.position.collectAsState()
    val state by Player.state.collectAsState()
    val textColor = if (light) Color.White else palette.text
    val dim = if (light) Color.White.copy(alpha = 0.45f) else palette.tertiary
    val lines: List<String>? = when (val current = lyrics) {
        is LyricsState.Synced -> current.lines.map { it.text }
        is LyricsState.Plain -> current.text.lines()
        else -> null
    }
    val translation = rememberTranslation(state.current?.videoId, lines)
    val translated = (translation as? Translation.Done)?.lines
    val latin = rememberLatin(lines)
    // Kept here, above the lines, which come and go as they scroll and as the song changes. The verse being picked
    // stays that song's; the menu is of the song playing, and closes with it.
    var sharing by remember { mutableStateOf<Pair<Track, List<String>>?>(null) }
    var sources by remember(state.current?.videoId) { mutableStateOf(false) }
    // What is being written isn't lost when the song ends either.
    var editing by remember { mutableStateOf(false) }
    if (editing) LyricsEditor { editing = false }
    val footer = @Composable {
        LyricsFooter(lines.orEmpty(), light, sources, { sources = it }, { editing = true }) { state.current?.let { sharing = it to lines.orEmpty() } }
    }
    sharing?.let { (track, verses) -> VerseDialog(track, verses) { sharing = null } }
    Column(Modifier.fillMaxSize().padding(horizontal = if (compact) 16.dp else 8.dp)) {
        if (compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TranslateButton()
            }
        }
        when (translation) {
            Translation.Working -> Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), color = palette.accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(tr("Traduzione…"), color = dim, fontSize = 13.sp)
            }
            is Translation.Failed -> Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(translation.message, color = if (light) Color.White.copy(alpha = 0.8f) else palette.secondary, fontSize = 13.sp, modifier = Modifier.weight(1f, fill = false))
                if (translation.signIn) {
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Accedi"), color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { Nav.fullPlayer = false; Nav.section(Route.Account) })
                }
                if (translation.premium) {
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Premium"), color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { Nav.premium = tr("Traduzione dei testi") })
                }
            }
            else -> Unit
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val current = lyrics) {
                LyricsState.Loading -> Text(tr("Caricamento del testo…"), color = dim, modifier = Modifier.align(Alignment.Center))
                LyricsState.Unavailable -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Lyrics, null, Modifier.size(40.dp), tint = dim)
                    Text(tr("Testo non disponibile"), color = dim, modifier = Modifier.padding(top = 10.dp))
                    if (Player.state.collectAsState().value.current != null) {
                        Spacer(Modifier.height(12.dp))
                        FooterChip(tr("Aggiungi il testo"), light) { editing = true }
                    }
                }
                is LyricsState.Plain -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 20.dp)) {
                    current.text.lines().forEachIndexed { index, line ->
                        Text(line, color = textColor, fontSize = if (compact) 17.sp else 24.sp, lineHeight = if (compact) 24.sp else 32.sp, fontWeight = FontWeight.Bold)
                        for (it in listOfNotNull(latin?.getOrNull(index), translated?.getOrNull(index)).filter { it.isNotBlank() }) {
                            Text(it, color = if (light) Color.White.copy(alpha = 0.7f) else palette.secondary, fontSize = if (compact) 14.sp else 18.sp, lineHeight = if (compact) 19.sp else 24.sp)
                        }
                        Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
                    }
                    footer()
                }
                is LyricsState.Synced -> {
                    val lyricLines = current.lines
                    val active = lyricLines.indexOfLast { it.time <= position + 0.25 }.coerceAtLeast(0)
                    val list = rememberLazyListState()
                    var wheelAt by remember { mutableStateOf<Long?>(null) }
                    LaunchedEffect(active, sources, wheelAt) {
                        // Still while the lyrics' time is being set, and for a moment after the wheel: the buttons are at the end.
                        if (sources) return@LaunchedEffect
                        wheelAt?.let { delay(it + 4_000 - System.nanoTime() / 1_000_000) }
                        // Keeps the line being sung a third of the way down.
                        list.animateScrollToItem(maxOf(0, active - 2))
                    }
                    LazyColumn(Modifier.fillMaxSize().onPointerEvent(PointerEventType.Scroll) { wheelAt = System.nanoTime() / 1_000_000 }, state = list, verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 18.dp)) {
                        item { Spacer(Modifier.height(16.dp)) }
                        itemsIndexed(lyricLines) { index, line ->
                            val past = index < active
                            val color by animateColorAsState(
                                when {
                                    index == active -> textColor
                                    past -> if (light) Color.White.copy(alpha = 0.6f) else palette.secondary
                                    else -> dim
                                },
                                tween(250),
                            )
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { Player.seek(line.time.coerceAtLeast(0.0)) }.padding(4.dp)) {
                                Text(
                                    if (index == active && line.words.isNotEmpty()) sungWords(line, state.isPlaying, dim) else AnnotatedString(line.text.ifBlank { "♪" }),
                                    color = color,
                                    fontSize = if (compact) 20.sp else 32.sp,
                                    lineHeight = if (compact) 27.sp else 42.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                for (it in listOfNotNull(latin?.getOrNull(index), translated?.getOrNull(index)).filter { it.isNotBlank() }) {
                                    Text(it, color = color.copy(alpha = color.alpha * 0.75f), fontSize = if (compact) 15.sp else 21.sp, lineHeight = if (compact) 20.sp else 28.sp,
                                        modifier = Modifier.padding(top = 2.dp))
                                }
                            }
                        }
                        item { footer() }
                        item { Spacer(Modifier.height(200.dp)) }
                    }
                }
            }
        }
    }
}

// MARK: The full player

/**
 * The player over the whole window, as Spotify's full screen: the cover's colour behind it, the
 * cover and the song, and on the side the lyrics (with their translation) or the queue; at the
 * bottom the progress, the controls (shuffle, previous, play or pause, next, repeat) and the
 * buttons for the lyrics, the translation, the queue, Tempo, the sleep timer and the volume.
 *
 * As on the iPhone: Seaglass's player is always dark, on the cover blurred; the flat styles' runs from
 * the cover's colour into the page's (light in the light mode, with dark text), Onda's with its waves
 * at the foot, its gradient play button and a progress line that waves while the song plays.
 */
@Composable
fun FullPlayer() {
    val palette = LocalPalette.current
    val state by Player.state.collectAsState()
    val track = state.current
    val tint by produceState<Color?>(CoverColors.cached(track?.resized(226)), track?.videoId) { value = CoverColors.of(track?.resized(226)) }
    val background by animateColorAsState(tint ?: Color(0xFF202024), tween(600))
    // White on the cover's colour, except in a flat style's light mode: dark text on a light player.
    val onLight = palette.style.isFlat && !palette.dark
    val light = !onLight
    val ink = if (onLight) palette.text else Color.White
    Box(Modifier.fillMaxSize().background(if (palette.style.isFlat) palette.page else Color.Black)) {
        when {
            !palette.style.isFlat -> {
                // The cover, blurred, under its colour.
                rememberCoverTone(track?.artworkUrl, always = true)?.let { tone ->
                    Canvas(Modifier.fillMaxSize()) { drawImage(tone.backdrop, dstSize = IntSize(size.width.toInt(), size.height.toInt())) }
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(background.copy(alpha = 0.85f), Color.Black.copy(alpha = 0.92f)))))
            }
            // Classico keeps the cover's colour down to the bottom, as on the iPhone.
            palette.style == Style.CLASSIC -> {
                val shades = if (palette.dark) listOf(mixBlack(background, 0.12f), mixBlack(background, 0.5f), mixBlack(background, 0.78f))
                else listOf(mix(background, Color.White, 0.5f), mix(background, Color.White, 0.72f), mix(background, Color.White, 0.88f))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(shades)))
            }
            palette.dark -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(mixBlack(background, 0.15f), mixBlack(background, 0.6f), palette.page))))
            else -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(mix(background, Color.White, 0.5f), mix(background, Color.White, 0.85f), Color.White))))
        }
        if (palette.style == Style.ONDA) OndaPlayerWaves(background, Modifier.align(Alignment.BottomCenter))
        Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 20.dp)) {
            // Top: close, where the music comes from, the song's menu.
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { Nav.fullPlayer = false }) {
                    Icon(Icons.Rounded.KeyboardArrowDown, tr("Chiudi"), Modifier.size(32.dp), tint = ink)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val source = state.source?.takeIf { it.isNotBlank() }
                    // Seaglass and Classico name what is playing, and that is all; Onda says it's playing over it.
                    if (palette.style == Style.ONDA || source == null) Text(tr("In riproduzione"), color = ink.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    if (source != null) Text(source, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                CurrentTrackMenuButton(ink)
            }
            // Middle: the cover and the song; the lyrics or the queue beside them.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp)) {
                val side = Nav.fullPlayerSide
                val showSide = side != Nav.FullSide.NONE && maxWidth > 760.dp
                val coverSize = minOf(maxHeight - 96.dp, if (showSide) maxWidth * 0.42f else maxWidth * 0.6f, 560.dp).coerceAtLeast(160.dp)
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (showSide) Arrangement.Start else Arrangement.Center) {
                    Column(Modifier.width(coverSize), horizontalAlignment = Alignment.Start) {
                        val shape = coverShape(28.dp)
                        RemoteImage(track?.largeArtwork, Modifier.size(coverSize).then(if (palette.style == Style.ONDA) Modifier else Modifier.shadow(28.dp, shape)), shape)
                        Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(track?.title.orEmpty(), color = ink, fontSize = 26.sp, fontWeight = palette.titleWeight, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track?.artist.orEmpty(), color = ink.copy(alpha = 0.75f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable(enabled = track != null && Nav.hasArtist(track)) { track?.let(Nav::openArtist) })
                            }
                            track?.takeIf { !it.isLocal && !it.isPodcastEpisode }?.let { song ->
                                val liked by Library.liked.collectAsState()
                                val isLiked = liked.any { it.videoId == song.videoId }
                                if (palette.style == Style.CLASSIC) {
                                    // As in the bar: a plus saves it, a tick once saved opens "Salva in".
                                    IconButton(onClick = { if (isLiked) Nav.saveTo = song else toggleLikeWithMessage(song) }) {
                                        Icon(if (isLiked) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline, tr(if (isLiked) "Salva in" else "Aggiungi ai preferiti"),
                                            Modifier.size(30.dp), tint = if (isLiked) palette.accent else ink)
                                    }
                                } else IconButton(onClick = { Library.toggleLike(song) }) {
                                    Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, tr(if (isLiked) "Rimuovi dai preferiti" else "Aggiungi ai preferiti"),
                                        Modifier.size(28.dp), tint = if (isLiked) palette.accent else ink)
                                }
                            }
                        }
                    }
                    if (showSide) {
                        Spacer(Modifier.width(48.dp))
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (side == Nav.FullSide.QUEUE) QueuePanel(light = light) else LyricsPanel(compact = false, light = light)
                        }
                    }
                }
            }
            // Bottom: the progress and every control.
            Scrubber(Modifier.fillMaxWidth(), light = light, wavy = palette.style == Style.ONDA)
            if (palette.style == Style.SEAGLASS) SeaglassControls(state.nextMix) else RowControls(state.nextMix, ink, light)
        }
    }
}

/** Classico's and Onda's: all the controls on one row, or on two in a narrow window, where they would overlap. */
@Composable
internal fun RowControls(mix: String?, ink: Color, light: Boolean) {
    val others = @Composable { modifier: Modifier ->
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            SideButtons(light, disc = false)
            BarDivider(light = light)
            KaraokeButton(light = light)
            TempoButton(light = light)
            RoomButton(light = light)
            FullPlayerSleepTimer(light = light)
            BarDivider(light = light)
            CastButton(light = light)
            VolumeControl(width = 110.dp, light = light)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        // Half of the controls in the middle and all of the buttons on their right, twice.
        if (maxWidth >= 1400.dp) {
            NextMix(mix, ink, Modifier.align(Alignment.CenterStart))
            Box(Modifier.align(Alignment.Center)) { Controls(small = false, light = light) }
            others(Modifier.align(Alignment.CenterEnd))
        } else {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Controls(small = false, light = light)
                others(Modifier)
            }
        }
    }
}

/** What AutoMix has planned for the next song, at the foot of the full player. */
@Composable
private fun NextMix(mix: String?, ink: Color, modifier: Modifier) {
    if (mix == null) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = ink.copy(alpha = 0.8f))
        Spacer(Modifier.width(6.dp))
        Text(tr("AutoMix") + " · " + mix, color = ink.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, modifier = Modifier.widthIn(max = 260.dp), overflow = TextOverflow.Ellipsis)
    }
}

/** What the full player shows beside the cover: the lyrics (and their translation) or the queue. */
@Composable
private fun SideButtons(light: Boolean, disc: Boolean) {
    val side = Nav.fullPlayerSide
    BarButton(Icons.Rounded.SpeakerNotes, tr(if (playsEpisode()) "Capitoli" else "Testo"), active = side == Nav.FullSide.LYRICS, size = if (disc) 20 else 22, light = light, disc = disc) {
        Nav.fullPlayerSide = if (side == Nav.FullSide.LYRICS) Nav.FullSide.NONE else Nav.FullSide.LYRICS
    }
    TranslateButton(light = light, disc = disc)
    BarButton(Icons.AutoMirrored.Rounded.QueueMusic, tr("Coda"), active = side == Nav.FullSide.QUEUE, size = if (disc) 20 else 22, light = light, disc = disc) {
        Nav.fullPlayerSide = if (side == Nav.FullSide.QUEUE) Nav.FullSide.NONE else Nav.FullSide.QUEUE
    }
}

/**
 * Seaglass's, as on the iPhone: only back, play and forward in the middle, and everything else in one capsule of
 * glass, where what is on sits on a lighter disc. In a narrow window the capsule goes under the controls.
 */
@Composable
internal fun SeaglassControls(mix: String?) {
    val state by Player.state.collectAsState()
    val capsule = @Composable { modifier: Modifier ->
        Row(
            modifier.pageGlass(tint = Color.White.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SideButtons(light = true, disc = true)
            if (!playsEpisode()) BarButton(Icons.Rounded.Shuffle, tr("Casuale"), active = state.shuffle, size = 20, light = true, disc = true) { Player.setShuffle(!state.shuffle) }
            KaraokeButton(light = true, disc = true)
            TempoButton(light = true, disc = true)
            RoomButton(light = true, disc = true)
            FullPlayerSleepTimer(light = true, disc = true)
            if (!playsEpisode() || state.repeat != Player.Repeat.OFF) RepeatButton(20, light = true, disc = true)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (maxWidth >= 1180.dp) {
            Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                CastButton(light = true)
                VolumeControl(width = 110.dp, light = true)
                Spacer(Modifier.width(16.dp))
                NextMix(mix, Color.White, Modifier.widthIn(max = 220.dp))
            }
            Box(Modifier.align(Alignment.Center)) { Controls(small = false, light = true, only = true) }
            capsule(Modifier.align(Alignment.CenterEnd))
        } else {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Controls(small = false, light = true, only = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    capsule(Modifier)
                    Spacer(Modifier.width(16.dp))
                    CastButton(light = true)
                    VolumeControl(width = 110.dp, light = true)
                }
            }
        }
    }
}
