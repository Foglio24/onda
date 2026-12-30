package com.onda.seaglass.ui

import android.util.Patterns
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.cast.GoogleCast
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.EPISODE_SPEEDS
import com.onda.seaglass.data.PodcastChapter
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.formatDuration
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.room.ListenTogether
import java.text.NumberFormat
import kotlin.math.roundToLong

/** What is known of the episode playing: from the lists it was found in, else from the song the player has. */
@Composable
internal fun rememberEpisode(track: Track): PodcastEpisode? {
    val library by PodcastLibrary.state.collectAsStateWithLifecycle()
    return remember(library.recent, track.videoId) { library.episode(track.videoId) ?: PodcastEpisode.of(track) }
}

/** An episode's buttons: the one before, back 15 seconds, play, forward 30, the next one. */
@Composable
internal fun EpisodeControls(isPlaying: Boolean, isBuffering: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = PlayerController::previous) {
            Icon(Icons.Rounded.SkipPrevious, tr("Brano precedente"), tint = Ink.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
        }
        IconButton(onClick = PlayerController::skipBack, modifier = Modifier.size(60.dp)) {
            // (Material's own arrows are of 5, 10 and 30 seconds.)
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Replay, tr("Indietro di 15 secondi"), modifier = Modifier.size(40.dp))
                Text("15", Modifier.padding(top = 4.dp), fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        PlayButton(isPlaying, isBuffering)
        IconButton(onClick = PlayerController::skipForward, modifier = Modifier.size(60.dp)) {
            Icon(Icons.Rounded.Forward30, tr("Avanti di 30 secondi"), modifier = Modifier.size(40.dp))
        }
        IconButton(onClick = PlayerController::next) {
            Icon(Icons.Rounded.SkipNext, tr("Brano successivo"), tint = Ink.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
        }
    }
}

/** "1,5×". */
private fun speedLabel(speed: Float): String =
    NumberFormat.getNumberInstance(L10n.locale).apply { maximumFractionDigits = 2 }.format(speed.toDouble()) + "×"

/** The episodes' speed, from half to twice as fast, in the place of the songs' tempo. */
@Composable
internal fun SpeedButton() {
    val chosen by Prefs.episodeSpeed.flow.collectAsStateWithLifecycle()
    // In a room, and on a Google Cast device, it plays at its own.
    val inRoom = ListenTogether.state.collectAsStateWithLifecycle().value.info != null
    val there = GoogleCast.state.collectAsStateWithLifecycle().value.place != null
    val speed = if (inRoom || there) 1f else chosen
    var open by remember { mutableStateOf(false) }
    val title = tr("Velocità")
    Box {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Ink.copy(alpha = if (speed == 1f) 0f else 0.2f))
                .clickable { if (!ListenTogether.forbids(always = true) && !GoogleCast.forbids()) open = true }
                .semantics {
                    contentDescription = title
                    stateDescription = speedLabel(speed)
                },
            contentAlignment = Alignment.Center,
        ) { Text(speedLabel(speed), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, style = TextStyle(fontFeatureSettings = "tnum")) }
        DropdownMenu(open, { open = false }, containerColor = DialogColor) {
            EPISODE_SPEEDS.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(speedLabel(choice)) },
                    trailingIcon = { if (choice == speed) Icon(Icons.Rounded.Check, null) },
                    onClick = {
                        open = false
                        PlayerController.setEpisodeSpeed(choice)
                    },
                )
            }
        }
    }
}

/** What the player shows for an episode instead of lyrics: its chapters (a tap jumps there) and its description. */
@Composable
internal fun EpisodeNotes(track: Track, position: () -> Long) {
    val episode = rememberEpisode(track)
    val chapters = remember(episode) { episode?.chapters.orEmpty() }
    val notes = remember(episode) { episode?.notes?.takeIf { it.isNotBlank() }?.let(::linked) }
    val current by remember(chapters) { derivedStateOf { PodcastChapter.at(position() / 1000.0, chapters) } }
    if (chapters.isEmpty() && notes == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Message(tr("Nessuna nota"), tr("Questa puntata non ha capitoli né descrizione.")) }
        return
    }
    val list = rememberLazyListState()
    // Opened on the chapter playing (the one before it stays in sight).
    LaunchedEffect(chapters) { if (current > 0) list.scrollToItem(current) }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 12.dp)) {
        if (chapters.isNotEmpty()) {
            item("chapters") { Text(tr("Capitoli"), Modifier.padding(bottom = 6.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
            itemsIndexed(chapters) { index, chapter ->
                val on = index == current
                Row(
                    Modifier.fillMaxWidth().clickable { PlayerController.seek((chapter.time * 1000).roundToLong()) }.padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        formatDuration(chapter.time), Modifier.widthIn(min = 52.dp).alignByBaseline(), color = Ink.copy(alpha = 0.6f), fontSize = 15.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        chapter.title, Modifier.weight(1f).alignByBaseline(), color = Ink.copy(alpha = if (on) 1f else 0.75f), fontSize = 17.sp, lineHeight = 22.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        if (notes != null) {
            item("description") {
                Text(tr("Descrizione"), Modifier.padding(top = if (chapters.isEmpty()) 0.dp else 18.dp, bottom = 8.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            item("notes") { SelectionContainer { Text(notes, color = Ink.copy(alpha = 0.8f), fontSize = 15.sp, lineHeight = 21.sp) } }
        }
    }
}

/** The description with its web addresses as links. */
private fun linked(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    val addresses = Patterns.WEB_URL.matcher(text)
    while (addresses.find()) {
        // (An e-mail's domain isn't a page.)
        if (addresses.start() > 0 && text[addresses.start() - 1] == '@') continue
        val address = addresses.group()
        val url = if (address.startsWith("http://", ignoreCase = true) || address.startsWith("https://", ignoreCase = true)) address else "https://$address"
        addLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))), addresses.start(), addresses.end())
    }
}
