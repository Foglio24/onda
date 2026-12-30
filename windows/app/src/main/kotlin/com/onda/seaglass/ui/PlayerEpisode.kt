package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.PodcastChapter
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration
import java.text.NumberFormat

/** Whether a podcast's episode is in the player: its buttons aren't a song's. */
@Composable
internal fun playsEpisode(): Boolean = Player.state.collectAsState().value.current?.isPodcastEpisode == true

/** What is known of the episode playing: from the lists it was found in, else from the song the player has. */
@Composable
internal fun rememberEpisode(track: Track): PodcastEpisode? {
    val library by PodcastLibrary.state.collectAsState()
    return remember(library.recent, track.videoId) { library.episode(track.videoId) ?: PodcastEpisode.of(track) }
}

/** Back 15 seconds or forward 30, in the place of a song's shuffle and repeat. */
@Composable
internal fun EpisodeSkip(forward: Boolean, size: Int, light: Boolean) {
    if (forward) {
        BarButton(Icons.Rounded.Forward30, tr("Avanti di 30 secondi"), size = size, light = light) { Player.skipForward() }
        return
    }
    // (Material's own arrows are of 5, 10 and 30 seconds.)
    Box(contentAlignment = Alignment.Center) {
        BarButton(Icons.Rounded.Replay, tr("Indietro di 15 secondi"), size = size, light = light) { Player.skipBack() }
        Text(
            "15", Modifier.padding(top = (size / 10).dp), color = if (light) Color.White.copy(alpha = 0.85f) else LocalPalette.current.secondary,
            fontSize = (size * 0.3f).sp, lineHeight = (size * 0.3f).sp, fontWeight = FontWeight.Bold,
        )
    }
}

/** "1,5×". */
private fun speedLabel(speed: Double): String = NumberFormat.getNumberInstance(L10n.locale).apply { maximumFractionDigits = 2 }.format(speed) + "×"

/** The episodes' speed, from half to twice as fast, in the place of the songs' tempo. */
@Composable
internal fun SpeedButton(light: Boolean = false) {
    val palette = LocalPalette.current
    val speed by Prefs.episodeSpeed.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    val title = tr("Velocità")
    val ink = if (light) Color.White else palette.text
    Box {
        Box(
            Modifier.height(32.dp).widthIn(min = 40.dp).clip(CircleShape).background(ink.copy(alpha = if (speed == 1.0) 0f else 0.2f)).clickable { open = true }
                .semantics {
                    contentDescription = title
                    stateDescription = speedLabel(speed)
                }.padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) { Text(speedLabel(speed), color = ink.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        DropdownMenu(open, { open = false }) {
            Prefs.episodeSpeeds.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(speedLabel(choice)) },
                    trailingIcon = { if (choice == speed) Icon(Icons.Rounded.Check, null, tint = palette.accent) },
                    onClick = {
                        open = false
                        Player.setEpisodeSpeed(choice)
                    },
                )
            }
        }
    }
}

/** What the player shows for an episode instead of lyrics: its chapters (a click jumps there) and its description. */
@Composable
internal fun EpisodeNotes(track: Track, compact: Boolean, light: Boolean) {
    val palette = LocalPalette.current
    val ink = if (light) Color.White else palette.text
    val dim = if (light) Color.White.copy(alpha = 0.7f) else palette.secondary
    val episode = rememberEpisode(track)
    val chapters = remember(episode) { episode?.chapters.orEmpty() }
    val notes = remember(episode) { episode?.notes?.takeIf { it.isNotBlank() }?.let(::linked) }
    val position = Player.position.collectAsState()
    val current by remember(chapters) { derivedStateOf { PodcastChapter.at(position.value, chapters) } }
    if (chapters.isEmpty() && notes == null) return EmptyNotes(dim)
    val list = rememberLazyListState()
    // Opened on the chapter playing (the one before it stays in sight).
    LaunchedEffect(chapters) { if (current > 0) list.scrollToItem(current) }
    val title = if (compact) 16.sp else 20.sp
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = if (compact) 16.dp else 8.dp), state = list, contentPadding = PaddingValues(vertical = 12.dp)) {
        if (chapters.isNotEmpty()) {
            item("chapters") { Text(tr("Capitoli"), Modifier.padding(bottom = 6.dp), color = ink, fontSize = title, fontWeight = FontWeight.Bold) }
            itemsIndexed(chapters) { index, chapter ->
                val on = index == current
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { Player.seek(chapter.time) }.padding(horizontal = 4.dp, vertical = 8.dp)) {
                    Text(formatDuration(chapter.time), Modifier.width(64.dp).alignByBaseline(), color = dim, fontSize = 14.sp)
                    Text(
                        chapter.title, Modifier.weight(1f).alignByBaseline(), color = if (on) ink else dim, fontSize = if (compact) 15.sp else 18.sp,
                        lineHeight = if (compact) 20.sp else 24.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        if (notes != null) {
            item("description") {
                Text(tr("Descrizione"), Modifier.padding(top = if (chapters.isEmpty()) 0.dp else 18.dp, bottom = 8.dp), color = ink, fontSize = title, fontWeight = FontWeight.Bold)
            }
            item("notes") {
                SelectionContainer { Text(notes, color = dim, fontSize = if (compact) 14.sp else 16.sp, lineHeight = if (compact) 20.sp else 24.sp) }
            }
        }
    }
}

@Composable
private fun EmptyNotes(color: Color) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(tr("Questa puntata non ha capitoli né descrizione."), color = color, fontSize = 14.sp)
    }
}

private val address = Regex("""(?<![@\w])(?:https?://|www\.)[^\s<>"]+[^\s<>".,;:!?)\]]""", RegexOption.IGNORE_CASE)

/** The description with its web addresses as links. */
internal fun linked(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    for (match in address.findAll(text)) {
        val url = if (match.value.startsWith("http", ignoreCase = true)) match.value else "https://" + match.value
        addLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))), match.range.first, match.range.last + 1)
    }
}

/** An episode's actions, in the place of a song's (see [TrackMenu]). [linksShow]: its podcast's page too. */
@Composable
internal fun EpisodeMenu(
    episode: PodcastEpisode, expanded: Boolean, onDismiss: () -> Unit, linksShow: Boolean = true,
    extra: (@Composable (close: () -> Unit) -> Unit)? = null,
) {
    val clipboard = LocalClipboardManager.current
    val library by PodcastLibrary.state.collectAsState()
    val downloads by Downloads.items.collectAsState()
    val state by Player.state.collectAsState()
    val track = episode.track.copy(duration = library.progress[episode.videoId]?.length)
    DropdownMenu(expanded, onDismiss) {
        @Composable
        fun item(label: String, icon: ImageVector, action: () -> Unit) = DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = {
            onDismiss()
            action()
        })
        if (state.current?.videoId != episode.videoId) {
            item(tr(if (library.startTime(episode.videoId) != null) "Continua" else "Riproduci"), Icons.Rounded.PlayArrow) { Player.playEpisode(episode) }
            item(tr("Riproduci dopo"), Icons.AutoMirrored.Rounded.PlaylistPlay) {
                PodcastLibrary.played(episode)
                Player.playNext(track)
                Nav.toast(tr("Riproduci dopo"))
            }
            item(tr("Aggiungi in coda"), Icons.AutoMirrored.Rounded.QueueMusic) {
                PodcastLibrary.played(episode)
                Player.addToQueue(listOf(track))
                Nav.toast(tr("Aggiunto alla coda"))
            }
        }
        val finished = library.isFinished(episode.videoId)
        item(tr(if (finished) "Segna come non riprodotta" else "Segna come riprodotta"), if (finished) Icons.Rounded.RadioButtonUnchecked else Icons.Rounded.CheckCircleOutline) {
            PodcastLibrary.setFinished(episode.videoId, !finished)
        }
        episode.showId?.takeIf { linksShow && it.isNotEmpty() }?.let { show -> item(tr("Vai al podcast"), Icons.Rounded.Mic) { Nav.open(Route.Podcast(show)) } }
        if (downloads[episode.videoId] == null) item(tr("Scarica"), Icons.Rounded.Download) { Downloads.download(listOf(track)) }
        else item(tr("Rimuovi download"), Icons.Rounded.RemoveCircleOutline) { Downloads.remove(track) }
        item(tr("Copia link"), Icons.Rounded.Link) {
            clipboard.setText(AnnotatedString(track.shareUrl))
            Nav.toast(tr("Link copiato"))
        }
        extra?.invoke(onDismiss)
    }
}
