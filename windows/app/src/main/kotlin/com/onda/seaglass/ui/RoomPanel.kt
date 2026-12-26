package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Track
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.room.RoomAsk
import com.onda.seaglass.room.RoomInfo
import com.onda.seaglass.room.RoomPerson
import kotlinx.coroutines.delay

/** What the room's panel can do. */
class RoomActions(
    val onInvite: () -> Unit = {}, val onLeave: () -> Unit = {}, val onPeople: () -> Unit = {}, val onDevice: () -> Unit = {},
    val onAdd: () -> Unit = {}, val onEveryone: (Boolean) -> Unit = {}, val onResume: () -> Unit = {}, val onChoose: (RoomAsk) -> Unit = {},
)

/**
 * In a room, in the queue's place: who's there, what plays and the queue everyone shares, the same on every device,
 * with who added each song. [light]: over the full player's cover.
 */
@Composable
fun RoomPanel(light: Boolean = false) {
    val info = ListenTogether.state.collectAsState().value.info ?: return
    RoomPanel(
        info,
        RoomActions(
            onInvite = { Nav.roomOver = Nav.RoomOver.INVITE }, onPeople = { Nav.roomOver = Nav.RoomOver.PEOPLE }, onDevice = { Nav.roomOver = Nav.RoomOver.DEVICE },
            onAdd = { Nav.roomOver = Nav.RoomOver.ADD },
            // Alone, or a guest: just out. The holder of a room with others in it says what becomes of it.
            onLeave = { if (info.holds && info.people.size > 1) Nav.roomOver = Nav.RoomOver.LEAVE else if (info.holds) ListenTogether.close() else ListenTogether.leave() },
            onEveryone = ListenTogether::setOpen, onResume = ListenTogether::resumeHere, onChoose = ListenTogether::choose,
        ),
        light,
    )
}

private class Inks(val text: Color, val dim: Color)

@Composable
private fun inks(light: Boolean): Inks {
    val palette = LocalPalette.current
    return if (light) Inks(Color.White, Color.White.copy(alpha = 0.7f)) else Inks(palette.text, palette.secondary)
}

@Composable
fun RoomPanel(info: RoomInfo, actions: RoomActions, light: Boolean = false) {
    val palette = LocalPalette.current
    val ink = inks(light)
    val list = rememberLazyListState()
    val hold = remember { QueueHold(list) }
    remember(info.queue, info.index, info.by) { hold.follow(info) }
    val now by rememberUpdatedState(info)
    LaunchedEffect(hold.moves) {
        // Refused, or lost on the way: back to the room's order.
        delay(3_000)
        if (hold.held == null) hold.follow(now)
    }
    LaunchedEffect(hold.pulls) {
        while (hold.pulls) {
            withFrameNanos {}
            val scrolled = list.scrollBy(hold.pull())
            hold.drag(scrolled)
            if (scrolled == 0f) hold.pulls = false
        }
    }
    val faces = info.people.associateBy { it.id }
    val current = info.queue.getOrNull(info.index)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), list, contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "header") { Header(info, actions, ink) }
        item(key = "now") {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("In riproduzione"), color = ink.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
                if (info.mayChoose) PillButton(tr("Aggiungi brani"), Icons.Rounded.Add, prominent = true, onClick = actions.onAdd)
            }
        }
        if (current != null) item(key = "playing") { SongLine(current, faces[info.by.getOrNull(info.index)], ink, playing = true) }
        item(key = "next") {
            Text(tr("Prossimi brani"), color = ink.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp).semantics { heading() })
        }
        if (hold.songs.isEmpty()) item(key = "empty") { Text(tr("La coda è vuota."), color = ink.dim, fontSize = 14.sp, modifier = Modifier.padding(4.dp)) }
        items(hold.songs, key = { it.key }) { song ->
            val held = hold.held == song.key
            SongLine(
                song.track, faces[song.by], ink,
                if (held) Modifier.zIndex(1f).graphicsLayer { translationY = hold.lift }.clip(styleShape(6.dp, 12.dp)).background(palette.elevated)
                else if (hold.held != null) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier,
                onClick = if (info.mayChoose) ({ actions.onChoose(RoomAsk.Jump(song.place, song.track.videoId)) }) else null,
                onRemove = if (info.mayChoose) ({ actions.onChoose(RoomAsk.Remove(song.place, song.track.videoId)) }) else null,
                handle = Modifier.pointerInput(song.key) {
                    detectDragGestures(
                        onDragStart = {
                            hold.lift = 0f
                            hold.held = song.key
                        },
                        onDragCancel = hold::drop,
                        onDragEnd = {
                            val to = now.index + 1 + hold.songs.indexOfFirst { it.key == song.key }
                            val from = hold.songs.firstOrNull { it.key == song.key }?.place
                            hold.drop()
                            if (from != null && to != from) {
                                hold.moves += 1
                                actions.onChoose(RoomAsk.Move(from, to, song.track.videoId))
                            }
                        },
                    ) { change, amount ->
                        change.consume()
                        hold.drag(amount.y)
                    }
                },
            )
        }
        item(key = "note") {
            Text(
                tr("In una stanza i brani passano senza AutoMix né dissolvenze, senza ripetizione e a velocità normale, così i dispositivi restano insieme."),
                color = ink.dim, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(info: RoomInfo, actions: RoomActions, ink: Inks) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // Where this person hears the music: whoever holds the room, always here.
            Row(
                Modifier.clip(RoundedCornerShape(6.dp)).then(if (info.holds) Modifier else Modifier.clickable(onClick = actions.onDevice)).padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(if (info.listens) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.SpeakerGroup, null, Modifier.size(16.dp), tint = palette.accent)
                Text(whereHeard(info.listens, info.hostName), color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (!info.holds) Icon(Icons.Rounded.KeyboardArrowDown, tr("Cambia"), Modifier.size(16.dp), tint = palette.accent)
            }
            Text(if (info.holds) tr("La tua stanza") else tr("Stanza di %@", info.hostName), color = ink.text, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Faces(info, ink.text, Modifier.clip(CircleShape).clickable(onClick = actions.onPeople))
            Pill(tr("Invita"), ink.text, actions.onInvite)
            Pill(tr("Esci dalla stanza"), ink.text, actions.onLeave)
        }
        val others = info.people.count { it.here && it.id != info.me }
        if (!info.connected || info.pausedForMe || info.onlyHere || others == 0) {
            Text(roomLine(info), color = if (info.connected) ink.dim else Danger, fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (info.pausedForMe && info.connected) Pill(tr("Riprendi con gli altri"), ink.text, actions.onResume)
        if (info.holds) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { actions.onEveryone(!info.open) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(tr("Tutti possono scegliere la musica"), color = ink.text, fontSize = 14.sp)
                    Text(tr("Spento, solo tu metti in pausa, salti e scegli i brani."), color = ink.dim, fontSize = 12.sp, lineHeight = 16.sp)
                }
                Switch(info.open, actions.onEveryone, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent))
            }
        } else if (!info.open) {
            Text(tr("In questa stanza la musica la sceglie solo %@.", info.hostName), color = ink.dim, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

/** Where a person of the room hears the music, in words. */
internal fun whereHeard(listens: Boolean, host: String): String = if (listens) tr("Su questo dispositivo") else tr("Sul dispositivo di %@", host)

@Composable
private fun Pill(title: String, color: Color, onClick: () -> Unit) {
    Text(
        title, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(CircleShape).border(1.dp, color.copy(alpha = 0.4f), CircleShape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** Up to three people of the room, the holder first, one over the other, and how many more there are. */
@Composable
internal fun Faces(info: RoomInfo, color: Color, modifier: Modifier = Modifier) {
    val people = info.people.sortedBy { it.id != info.host }
    val label = tr("Chi c'è nella stanza")
    Row(
        modifier.border(1.dp, color.copy(alpha = 0.25f), CircleShape).padding(4.dp).semantics(mergeDescendants = true) { contentDescription = "$label: " + people.joinToString { it.name } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // (Each face covers a little of the next.)
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            people.take(3).forEachIndexed { at, person -> Face(person.name, faceColor(person.id), 26.dp, Modifier.zIndex(-at.toFloat()), here = person.here) }
        }
        if (people.size > 3) Text("+${people.size - 3}", color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, end = 8.dp))
    }
}

/** A person's colour: the same on everyone's device, whatever the app. */
internal fun faceColor(person: Int): Color = FaceColors[(person - 1).mod(FaceColors.size)]

private val FaceColors = listOf(0xFFE0457B, 0xFF3D7BF0, 0xFF1E9E5A, 0xFFD9731A, 0xFF8A5CF0, 0xFF12909B, 0xFFD94141, 0xFF9A7B1C).map { Color(it) }

/** Someone's face: the first letter of their name. */
@Composable
internal fun Face(name: String, color: Color, size: Dp, modifier: Modifier = Modifier, here: Boolean = true) {
    val palette = LocalPalette.current
    Box(modifier.size(size).clip(CircleShape).background(palette.elevated.copy(alpha = 1f)).background(if (here) color else color.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        Text(initial(name), color = if (here) Color.White else palette.secondary, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp, lineHeight = (size.value * 0.5f).sp)
    }
}

/** A name's first letter, whole when it is an emoji or has an accent of its own. */
private fun initial(name: String): String = name.trim().let { text -> if (text.isEmpty()) "?" else text.substring(0, text.offsetByCodePoints(0, 1)).uppercase() }

@Composable
private fun SongLine(
    track: Track, by: RoomPerson?, ink: Inks, modifier: Modifier = Modifier, playing: Boolean = false, onClick: (() -> Unit)? = null, onRemove: (() -> Unit)? = null,
    handle: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    Hoverable(modifier) { hovered ->
        Row(
            Modifier.fillMaxWidth().clip(styleShape(6.dp, 12.dp))
                .background(if (hovered && onClick != null) ink.text.copy(alpha = 0.08f) else Color.Transparent)
                .clickable(enabled = onClick != null) { onClick?.invoke() }.padding(start = 6.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RemoteImage(track.resized(120), Modifier.size(44.dp), coverShape(8.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = if (playing) palette.accent else ink.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = ink.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (by != null) {
                val added = tr("Aggiunto da %@", by.name)
                Face(by.name, faceColor(by.id), 24.dp, Modifier.padding(start = 6.dp).semantics { contentDescription = added })
            }
            if (onRemove != null) {
                if (hovered) LineButton(Icons.Rounded.Close, tr("Rimuovi"), ink.dim, Modifier.clickable(onClick = onRemove))
                LineButton(Icons.Rounded.DragHandle, tr("Sposta"), ink.dim, handle)
            }
        }
    }
}

@Composable
private fun LineButton(icon: ImageVector, label: String, color: Color, modifier: Modifier) {
    Box(Modifier.clip(CircleShape).then(modifier).size(30.dp), contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(20.dp), tint = color) }
}
