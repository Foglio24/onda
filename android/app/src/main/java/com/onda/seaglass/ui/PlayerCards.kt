package com.onda.seaglass.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.LocalMusic
import com.onda.seaglass.data.Lyrics
import com.onda.seaglass.data.LyricsDelays
import com.onda.seaglass.data.LyricsEditing
import com.onda.seaglass.data.LyricsRomanizer
import com.onda.seaglass.data.LyricsState
import com.onda.seaglass.data.LyricsVersion
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.LyricsTranslator
import com.onda.seaglass.data.SongDetails
import com.onda.seaglass.data.delayed
import com.onda.seaglass.model.ArtistPage
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The playing song's lyrics and their translation, looked up once and shared by the lyrics page, the
 * lines under the cover and the preview under the classic player (so the three agree, and LRCLIB is
 * asked once per song).
 */
@Stable
internal class PlayerLyrics(private val scope: CoroutineScope, val track: Track) {
    /** The lyrics as their source gave them; null while it answers. */
    var found by mutableStateOf<LyricsState?>(null)
    /** "Tempo del testo": how much later than written they come, in seconds. */
    var delay by mutableStateOf(LyricsDelays[track.videoId])
        private set
    /** What every page shows: the lyrics found, moved by [delay]. */
    val lyrics: LyricsState? by derivedStateOf { found?.delayed(delay) }
    /** "Testo in lettere latine": each line as it sounds (empty where it is in Latin letters already); null when it's off or no line needs it. */
    var latin by mutableStateOf<List<String>?>(null)
    /** "Mostra traduzione": each line with its translation below, made on the phone. */
    var showTranslation by mutableStateOf(false)
        private set
    var translation by mutableStateOf<List<String>?>(null)
        private set
    /** What the translation is doing ("Traduzione…"), or why it failed. */
    var status by mutableStateOf<String?>(null)
        private set

    /** "Fonte del testo" is open. */
    var choosing by mutableStateOf(false)
    /** "Condividi una strofa" was asked for (see [VerseSharing]). */
    var sharing by mutableStateOf(false)
    /** Every version of the lyrics found for the song; null until they've been looked for. */
    var versions by mutableStateOf<List<LyricsVersion>?>(null)
        private set
    /** The version picked for this song; null when Seaglass chooses. */
    var chosen by mutableStateOf(Prefs.lyricsChoice(track.videoId))
        private set

    /** The version on screen, among those found. */
    val current: LyricsVersion? get() = versions?.let { all -> all.firstOrNull { it.id == chosen } ?: all.firstOrNull { it.state == found } }

    fun openSources() {
        choosing = true
        // None found is looked for again: the connection may have been missing.
        if (versions.isNullOrEmpty()) {
            versions = null
            scope.launch { versions = attempt { Lyrics.versions(track) }.orEmpty() }
        }
    }

    /** Shows [version] now and whenever the song plays; null: Seaglass chooses again. */
    fun choose(version: LyricsVersion?) {
        Lyrics.choose(track, version)
        chosen = version?.id
        forgetTranslation()
        // The delay was the other version's too.
        moveTo(0.0)
        found = version?.state
        if (version == null) scope.launch { found = attempt { Lyrics.lyrics(track) } ?: LyricsState.Unavailable }
    }

    /** The translation was of the other lines. */
    private fun forgetTranslation() {
        translation = null
        showTranslation = false
        status = null
    }

    /** Opens "Scrivi o correggi il testo" on the lyrics on screen. */
    fun edit() {
        LyricsDraft.open = LyricsDraft(track, found)
    }

    /** Shows [written], which has just been kept as the user's own. */
    fun wrote(written: LyricsState) {
        chosen = LyricsVersion.OWN
        versions = versions?.let { all -> listOf(LyricsVersion.written(written)) + all.filterNot { it.id == LyricsVersion.OWN } }
        forgetTranslation()
        found = written
    }

    /** The lyrics the user wrote have been deleted: Seaglass chooses again. */
    fun forgotOwn() {
        versions = versions?.filterNot { it.id == LyricsVersion.OWN }
        choose(null)
    }

    /** Has the lyrics come [seconds] later than written, now and whenever the song plays. */
    fun moveTo(seconds: Double) {
        LyricsDelays[track.videoId] = seconds
        delay = LyricsDelays[track.videoId]
    }

    /** "Prova un'altra fonte": the version after the one on screen, round and round. */
    fun tryAnother() {
        val all = versions?.takeIf { it.isNotEmpty() } ?: return
        choose(all[(all.indexOf(current) + 1) % all.size])
    }

    val lines: List<String>
        get() = when (val shown = lyrics) {
            is LyricsState.Synced -> shown.lines.map { it.text }
            is LyricsState.Plain -> shown.text.lines()
            else -> emptyList()
        }

    /** The translation to show under the lines: only while it's on, once it's ready. */
    val shownTranslation: List<String>? get() = translation.takeIf { showTranslation }

    /** Shows or hides the translation, making it the first time (Premium, as on the iPhone). */
    fun toggle() {
        if (showTranslation) {
            showTranslation = false
            return
        }
        if (!com.onda.seaglass.account.Account.unlocks()) {
            com.onda.seaglass.account.Account.premiumPrompt.value = com.onda.seaglass.account.PremiumFeature.LYRICS_TRANSLATION
            return
        }
        showTranslation = true
        if (translation != null || status == tr("Traduzione…")) return
        val text = lines
        scope.launch {
            runCatching {
                LyricsTranslator.translate(text) { step ->
                    status = when (step) {
                        LyricsTranslator.Progress.DownloadingModel -> tr("Download della lingua…")
                        LyricsTranslator.Progress.Translating -> tr("Traduzione…")
                    }
                }
            }.onSuccess {
                translation = it
                status = null
                LyricsTranslator.translateOnOpen.value = false
            }.onFailure {
                status = it.message ?: tr("Traduzione non disponibile")
                showTranslation = false
                LyricsTranslator.translateOnOpen.value = false
            }
        }
    }
}

/**
 * "Scrivi o correggi il testo" while it's open: the song, its lyrics as they were and what was typed so far. Kept outside the
 * player's page, so that the next song, or the phone turned on its side, doesn't throw it away.
 */
@Stable
internal class LyricsDraft(val track: Track, private val over: LyricsState?) {
    val before: String = LyricsEditing.text(over)
    var text: String by mutableStateOf(before)
    val hasOwn = Lyrics.own(track) != null

    /** Keeps what was typed as the user's own; [playing] shows it when it's still that song. */
    fun save(playing: PlayerLyrics) {
        val written = LyricsEditing.corrected(over, text) ?: return
        Lyrics.write(track, written)
        if (playing.track.videoId == track.videoId) playing.wrote(written)
        open = null
    }

    fun removeOwn(playing: PlayerLyrics) {
        Lyrics.write(track, null)
        if (playing.track.videoId == track.videoId) playing.forgotOwn()
        open = null
    }

    companion object {
        var open by mutableStateOf<LyricsDraft?>(null)
    }
}

/** The lyrics of [track], looked up as it starts. */
@Composable
internal fun rememberPlayerLyrics(track: Track): PlayerLyrics {
    val scope = rememberCoroutineScope()
    val holder = remember(track.videoId) { PlayerLyrics(scope, track) }
    LaunchedEffect(holder) { holder.found = attempt { Lyrics.lyrics(track) } ?: LyricsState.Unavailable }
    val latin by Prefs.latinLyrics.flow.collectAsStateWithLifecycle()
    LaunchedEffect(holder, holder.found, latin) {
        val lines = if (latin) holder.lines else emptyList()
        holder.latin = if (lines.isEmpty()) null else withContext(Dispatchers.Default) { LyricsRomanizer.romanize(lines, Pinyin::of) }
    }
    return holder
}

/** Chinese as Android writes it in Latin letters. */
private object Pinyin {
    private val writer by lazy { runCatching { android.icu.text.Transliterator.getInstance("Han-Latin") }.getOrNull() }

    fun of(text: String): String = writer?.transliterate(text) ?: text
}

/** [block]'s result, or null when it fails (a cancellation still cancels). */
private suspend fun <T> attempt(block: suspend () -> T): T? =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

/**
 * "Anteprima nel player": the line being sung under the cover, and the next one dimmer. Its height never
 * changes (the cover above keeps its size, whatever the lines, and while there are none): a line long
 * enough to need two lines gets a smaller font, and longer still the next line makes way, as on the iPhone.
 */
@Composable
internal fun PlayerLyricLines(lyrics: LyricsState?, position: () -> Long, onTap: () -> Unit, modifier: Modifier = Modifier) {
    // The iPhone's 68 points, growing with the text size.
    val height = 68.dp * LocalDensity.current.fontScale
    val synced = lyrics as? LyricsState.Synced
    BoxWithConstraints(modifier.fillMaxWidth().height(height).then(if (synced != null) Modifier.clickable(onClick = onTap) else Modifier)) {
        if (synced == null) return@BoxWithConstraints
        val current by remember(synced) {
            derivedStateOf { synced.lines.indexOfLast { it.time <= position() / 1000.0 + 0.25 } }
        }
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val width = constraints.maxWidth
        val room = constraints.maxHeight
        Crossfade(current, label = "lyricLines") { index ->
            val shown = index.coerceAtLeast(0)
            val sung = synced.lines.getOrNull(shown)?.text?.ifEmpty { "♪" } ?: "♪"
            val next = synced.lines.getOrNull(shown + 1)?.let { it.text.ifEmpty { "♪" } }
            val alpha = if (index < 0) 0.5f else 1f
            // The largest sizes that fit, as the iPhone's ViewThatFits.
            val sizes = listOf(20.sp to 15.sp, 17.sp to 13.sp, 15.sp to null)
            val chosen = sizes.firstOrNull { (big, small) ->
                val first = measurer.measure(sung, TextStyle(fontSize = big, fontWeight = FontWeight.Bold), maxLines = 2, constraints = Constraints(maxWidth = width))
                if (first.hasVisualOverflow) return@firstOrNull false
                val second = if (small != null && next != null) {
                    measurer.measure(next, TextStyle(fontSize = small, fontWeight = FontWeight.SemiBold), maxLines = 1, constraints = Constraints(maxWidth = width)).size.height +
                        with(density) { 4.dp.roundToPx() }
                } else {
                    0
                }
                first.size.height + second <= room
            }
            Column(Modifier.fillMaxWidth()) {
                if (chosen == null) {
                    Text(sung, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink.copy(alpha = alpha))
                } else {
                    Text(sung, fontSize = chosen.first, fontWeight = FontWeight.Bold, maxLines = 2, color = Ink.copy(alpha = alpha), lineHeight = chosen.first * 1.2f)
                    val small = chosen.second
                    if (small != null && next != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(next, fontSize = small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}

/** A card under the classic player: very round in Onda, a faint fill of the text's colour. */
@Composable
private fun cardShape(): RoundedCornerShape = RoundedCornerShape(if (LocalStyle.current == InterfaceStyle.ONDA) 26.dp else 12.dp)

@Composable
private fun Modifier.playerCard(): Modifier = fillMaxWidth().clip(cardShape()).background(Ink.copy(alpha = 0.1f))

/** A card's title; in Onda heavier, with its little wave under it. */
@Composable
private fun CardTitle(title: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, wave: Boolean = true) {
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    Column(modifier) {
        Text(title, fontSize = 17.sp, fontWeight = if (onda && wave) FontWeight.ExtraBold else FontWeight.Bold, color = color)
        if (onda && wave) OndaTitleWave(Modifier.padding(top = 3.dp))
    }
}

/**
 * The lyrics' preview under the classic player, as the common streaming apps': on the cover's colour, four
 * lines from the one before the line being sung (sung ones white, the next ones dark), the translation's
 * switch, and "Mostra testo", which opens them full screen (as a tap on the card).
 */
@Composable
internal fun LyricsPreviewCard(lyrics: PlayerLyrics, position: () -> Long, onOpen: () -> Unit) {
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    val cover by PlayerController.artworkColor.collectAsStateWithLifecycle()
    val color by animateColorAsState(mix(cover ?: Color(0xFF5A5A62), Color.White, 0.08f), label = "lyricsCard")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(cardShape())
            .background(color)
            .drawBehind {
                // Onda: a wave of its colours rising from the card's foot, faint behind the lines.
                if (onda) {
                    rotate(180f) {
                        drawPath(
                            ondaWave(size, 0.55f, 0.12f, 0.3f),
                            Brush.linearGradient(OndaColors.wave, Offset.Zero, Offset(size.width, size.height)),
                            alpha = 0.16f,
                        )
                    }
                }
            }
            .clickable(onClick = onOpen)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle(tr("Anteprima del testo"), Modifier.weight(1f), color = Color.White)
            if (lyrics.lines.any { it.isNotBlank() }) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = if (lyrics.showTranslation) 0.45f else 0.22f))
                        .clickable { lyrics.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Translate, tr(if (lyrics.showTranslation) "Nascondi traduzione" else "Mostra traduzione"),
                        tint = Color.White, modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        lyrics.status?.let { Text(it, fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f)) }
        LyricsPeek(lyrics.lyrics, lyrics.latin, lyrics.shownTranslation, position)
        // Onda: white on the wave's gradient, as its play buttons.
        Text(
            tr("Mostra testo"),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = if (onda) Color.White else Color.Black,
            modifier = Modifier
                .clip(CircleShape)
                .background(if (onda) Brush.horizontalGradient(OndaColors.wave) else Brush.linearGradient(listOf(Color.White, Color.White)))
                .clickable(onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }
}

/** The preview's lines, ticking with the song (only they redraw, not the player around them). */
@Composable
private fun LyricsPeek(lyrics: LyricsState?, latin: List<String>?, translation: List<String>?, position: () -> Long) {
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    when (lyrics) {
        is LyricsState.Synced -> {
            val current by remember(lyrics) {
                derivedStateOf { lyrics.lines.indexOfLast { it.time <= position() / 1000.0 + 0.25 } }
            }
            val start = (current.coerceAtLeast(0) - 1).coerceAtLeast(0)
            val end = minOf(lyrics.lines.size, start + 4)
            Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (index in start until end) {
                    key(index) {
                        val sung = current >= 0 && index <= current
                        // On the cover's colour in both modes: sung lines white, the next ones dark (in Onda a
                        // see-through white, as on its lyrics page).
                        val color by animateColorAsState(
                            if (sung) Color.White else if (onda) Color.White.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.8f),
                            label = "peekLine",
                        )
                        Column {
                            Text(lyrics.lines[index].text.ifEmpty { "♪" }, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = color)
                            listOfNotNull(latin?.getOrNull(index), translation?.getOrNull(index)).filter { it.isNotBlank() }.forEach {
                                Text(it, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = color.copy(alpha = color.alpha * 0.8f))
                            }
                        }
                    }
                }
            }
        }
        is LyricsState.Plain -> Text(
            lyrics.text, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = Color.White,
            maxLines = 5, overflow = TextOverflow.Ellipsis,
        )
        null, LyricsState.Loading -> Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.CenterStart) {
            CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
        }
        LyricsState.Unavailable -> Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.CenterStart) {
            Text(tr("Testo non disponibile"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.7f))
        }
    }
}

/** Under the classic player: the next three songs, and the whole queue a tap away. */
@Composable
internal fun UpNextCard(upNext: List<Track>, onOpenQueue: () -> Unit) {
    val next = upNext.take(3)
    if (next.isEmpty()) return
    val onda = LocalStyle.current == InterfaceStyle.ONDA
    Column(Modifier.playerCard().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle(tr("Prossimi brani"), Modifier.weight(1f))
            Text(
                tr("Apri la coda"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Ink.copy(alpha = 0.85f),
                modifier = Modifier.clip(CircleShape).clickable(onClick = onOpenQueue).padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        next.forEach { track ->
            Row(Modifier.fillMaxWidth().clickable(onClick = onOpenQueue), verticalAlignment = Alignment.CenterVertically) {
                Artwork(track.mediumArtwork, Modifier.size(44.dp), RoundedCornerShape(if (onda) 12.dp else 4.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, fontSize = 12.sp, color = Ink.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * Under the classic player, after the lyrics and the next songs, as the common streaming apps show them:
 * the artist (photo, monthly listeners, biography) and the song's credits. The artist is looked up only
 * when it changes (two songs in a row by them share one lookup), the credits for each song.
 */
@Composable
internal fun SongCards(track: Track) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val artists = track.artists.filter { it.isNotBlank() }
    val artistKey = track.artistId ?: track.primaryArtist.lowercase()
    val artist by produceState<Pair<String, ArtistPage>?>(null, artistKey) {
        value = null
        if (artistKey.isEmpty()) return@produceState
        value = attempt {
            val id = track.artistId ?: InnerTube.artistId(track.primaryArtist)
            id?.let { it to InnerTube.artist(it) }
        }
    }
    val local = LocalMusic.isLocal(track.videoId)
    // The credits, or none when they can't be read (the song's artists are listed all the same).
    val details by produceState<Pair<String, SongDetails>?>(null, track.videoId) {
        value = null
        value = track.videoId to (if (local) SongDetails() else attempt { SongDetails.load(track.videoId) } ?: SongDetails())
    }
    val people = details?.takeIf { it.first == track.videoId }?.second?.people(artists).orEmpty()

    /** Only the song's artists open a page: a songwriter's name could find someone else's. */
    fun openArtist(name: String) {
        scope.launch {
            val id = attempt { if (name == track.primaryArtist) track.artistId ?: InnerTube.artistId(name) else InnerTube.artistId(name) }
            id?.let { app.open("artist/$it") }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        artist?.let { (id, page) -> ArtistCard(page) { app.open("artist/$id") } }
        if (people.isNotEmpty()) {
            val names = artists.map { it.lowercase() }.toSet()
            Column(Modifier.playerCard().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardTitle(tr("Riconoscimenti"), Modifier.weight(1f), wave = false)
                    if (!local) {
                        Text(
                            tr("Mostra tutto"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Ink.copy(alpha = 0.85f),
                            modifier = Modifier.clip(CircleShape).clickable { app.open("song/${track.videoId}") }.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
                people.take(4).forEach { person ->
                    val isArtist = person.name.lowercase() in names
                    Row(
                        Modifier.fillMaxWidth().then(if (isArtist) Modifier.clickable { openArtist(person.name) } else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(person.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(person.roles.joinToString(" • "), fontSize = 12.sp, color = Ink.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (isArtist) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Ink.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

/** "Informazioni sull'artista": the photo with the title over it, the name, the monthly listeners and the biography. */
@Composable
private fun ArtistCard(page: ArtistPage, onOpen: () -> Unit) {
    var expanded by remember(page.name) { mutableStateOf(false) }
    Column(Modifier.playerCard()) {
        Box(Modifier.fillMaxWidth().height(230.dp).background(Ink.copy(alpha = 0.08f)).clickable(onClick = onOpen)) {
            AsyncImage(page.artworkUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            Text(
                tr("Informazioni sull'artista"),
                style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 12f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)))
                    .padding(16.dp),
            )
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(page.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    page.monthlyListeners?.let { Text(it, fontSize = 15.sp, color = Ink.copy(alpha = 0.7f)) }
                }
                Spacer(Modifier.width(8.dp))
                CapsuleButton(tr("Vai all'artista"), onOpen)
            }
            page.about?.trim()?.takeIf { it.isNotEmpty() }?.let { about ->
                Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        about, fontSize = 15.sp, color = Ink.copy(alpha = 0.85f),
                        maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    )
                    // Three lines hold about 150 characters on a phone.
                    if (about.length > 150) {
                        Text(
                            tr(if (expanded) "mostra meno" else "mostra altro"), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { expanded = !expanded },
                        )
                    }
                }
            }
        }
    }
}

/** An outlined capsule, as the iPhone's cards' buttons. */
@Composable
private fun CapsuleButton(title: String, onClick: () -> Unit, height: Dp = 36.dp, size: TextUnit = 15.sp) {
    Box(
        Modifier
            .height(height)
            .clip(CircleShape)
            .border(1.dp, Ink.copy(alpha = 0.55f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, fontSize = size, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
