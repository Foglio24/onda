package com.onda.seaglass.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.room.RoomAsk
import com.onda.seaglass.room.RoomInfo
import com.onda.seaglass.room.RoomPerson
import kotlinx.coroutines.delay

/** What the room's page can do. */
class RoomActions(
    val onClose: () -> Unit = {}, val onInvite: () -> Unit = {}, val onLeave: () -> Unit = {}, val onPeople: () -> Unit = {}, val onDevice: () -> Unit = {},
    val onAdd: () -> Unit = {}, val onEveryone: (Boolean) -> Unit = {}, val onResume: () -> Unit = {}, val onChoose: (RoomAsk) -> Unit = {},
)

/**
 * In a room: who's there, what plays and the queue everyone shares, the same on every device, with who added each
 * song. It stands in for the player's own queue as long as the room is open.
 */
@Composable
fun RoomPage(info: RoomInfo, actions: RoomActions) {
    BackHandler(onBack = actions.onClose)
    val title = if (info.holds) tr("La tua stanza") else tr("Stanza di %@", info.hostName)
    Box(Modifier.fillMaxSize().background(Background).clickable(remember { MutableInteractionSource() }, indication = null) {}.semantics { paneTitle = title }) {
        PageBackground()
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            IconButton(onClick = actions.onClose, modifier = Modifier.padding(start = 6.dp)) { Icon(Icons.Rounded.Close, tr("Chiudi"), tint = Ink) }
            RoomQueue(info, actions, Modifier.weight(1f)) { RoomHeader(info, title, actions) }
            RoomTransport(info)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomHeader(info: RoomInfo, title: String, actions: RoomActions) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Where this person hears the music: whoever holds the room, always here.
            Row(
                Modifier.clip(CircleShape).then(if (info.holds) Modifier else Modifier.clickable(onClick = actions.onDevice)).padding(vertical = 4.dp)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(if (info.listens) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.SpeakerGroup, null, Modifier.size(18.dp), tint = LocalAccent.current)
                Text(whereHeard(info.listens, info.hostName), color = LocalAccent.current, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (!info.holds) Icon(Icons.Rounded.KeyboardArrowDown, tr("Cambia"), Modifier.size(18.dp), tint = LocalAccent.current)
            }
            Text(title, color = Ink, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Faces(info, Modifier.clip(CircleShape).clickable(onClick = actions.onPeople))
            Pill(tr("Invita"), onClick = actions.onInvite)
            Pill(tr("Esci dalla stanza"), onClick = actions.onLeave)
        }
        val others = info.people.count { it.here && it.id != info.me }
        if (!info.connected || info.pausedForMe || info.onlyHere || others == 0) {
            Text(roomLine(info), color = if (info.connected) Secondary else Destructive, fontSize = 15.sp, lineHeight = 20.sp)
        }
        if (info.pausedForMe && info.connected) BigButton(tr("Riprendi con gli altri"), filled = false, onClick = actions.onResume)
        if (info.holds) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { actions.onEveryone(!info.open) }.semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(tr("Tutti possono scegliere la musica"), color = Ink, fontSize = 15.sp)
                    Text(tr("Spento, solo tu metti in pausa, salti e scegli i brani."), color = Secondary, fontSize = 13.sp, lineHeight = 17.sp)
                }
                Switch(info.open, actions.onEveryone, colors = SwitchDefaults.colors(checkedTrackColor = LocalAccent.current))
            }
        } else if (!info.open) {
            Text(tr("In questa stanza la musica la sceglie solo %@.", info.hostName), color = Secondary, fontSize = 15.sp, lineHeight = 20.sp)
        }
    }
}

/** Where a person of the room hears the music, in words. */
internal fun whereHeard(listens: Boolean, host: String): String = if (listens) tr("Su questo dispositivo") else tr("Sul dispositivo di %@", host)

/** Up to three people of the room, the holder first, one over the other, and how many more there are. */
@Composable
internal fun Faces(info: RoomInfo, modifier: Modifier = Modifier) {
    val people = info.people.sortedBy { it.id != info.host }
    val label = tr("Chi c'è nella stanza")
    Row(
        modifier.border(1.dp, Ink.copy(alpha = 0.25f), CircleShape).padding(4.dp).semantics(mergeDescendants = true) { contentDescription = "$label: " + people.joinToString { it.name } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // (Each face covers a little of the next.)
        Row(horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
            people.take(3).forEachIndexed { at, person -> Face(person.name, faceColor(person.id), 30.dp, Modifier.zIndex(-at.toFloat()), here = person.here) }
        }
        if (people.size > 3) Text("+${people.size - 3}", Modifier.padding(start = 6.dp, end = 8.dp), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A person's colour: the same on everyone's device, whatever the app. */
internal fun faceColor(person: Int): Color = Faces[(person - 1).mod(Faces.size)]

private val Faces = listOf(0xFFE0457B, 0xFF3D7BF0, 0xFF1E9E5A, 0xFFD9731A, 0xFF8A5CF0, 0xFF12909B, 0xFFD94141, 0xFF9A7B1C).map { Color(it) }

/** Someone's face: the first letter of their name. */
@Composable
internal fun Face(name: String, color: Color, size: Dp, modifier: Modifier = Modifier, here: Boolean = true) {
    Box(modifier.size(size).clip(CircleShape).background(Background).background(if (here) color else color.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        Text(initial(name), color = if (here) Color.White else Secondary, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp, lineHeight = (size.value * 0.5f).sp)
    }
}

/** A name's first letter, whole when it is an emoji or has an accent of its own. */
private fun initial(name: String): String = name.trim().let { text -> if (text.isEmpty()) "?" else text.substring(0, text.offsetByCodePoints(0, 1)).uppercase() }

@Composable
private fun Pill(title: String, filled: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val color = if (filled) LocalPalette.current.onAccent else Ink
    Row(
        Modifier.heightIn(min = 38.dp).clip(CircleShape)
            .then(if (filled) Modifier.background(LocalAccent.current) else Modifier.border(1.dp, Ink.copy(alpha = 0.4f), CircleShape))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = color)
        Text(title, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// MARK: The queue

/** A song still to come: its place in the room's queue, who added it, and what tells it from the same song added twice. */
internal class ComingSong(val track: Track, val by: Int?, val place: Int, val key: String)

internal fun coming(info: RoomInfo): List<ComingSong> {
    val seen = HashMap<String, Int>()
    return info.queue.mapIndexed { place, track ->
        val times = seen.merge(track.videoId, 1, Int::plus)
        ComingSong(track, info.by.getOrNull(place), place, "${track.videoId} $times")
    }.drop(info.index + 1)
}

/**
 * The songs to come while one is being moved by its handle: they make room for it here, and only where it's left is
 * told to the room. They stay as they were left until the room's queue changes, or for a moment when it doesn't.
 */
private class QueueHold(val list: LazyListState) {
    var songs by mutableStateOf(emptyList<ComingSong>())
    var held by mutableStateOf<String?>(null)
    /** How far the song held is from where it would be. */
    var lift by mutableFloatStateOf(0f)
    /** The song held is at an end of the list, which scrolls under it. */
    var pulls by mutableStateOf(false)
    /** Times a song was left somewhere else. */
    var moves by mutableIntStateOf(0)

    fun drag(by: Float) {
        lift += by
        settle()
        pulls = pull() != 0f
    }

    fun drop() {
        held = null
        pulls = false
    }

    /** The song held goes where its middle is. */
    fun settle() {
        val me = here() ?: return
        val middle = me.offset + lift + me.size / 2
        val other = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != held && middle >= it.offset && middle < it.offset + it.size && songs.any { song -> song.key == it.key } } ?: return
        val from = songs.indexOfFirst { it.key == held }
        val to = songs.indexOfFirst { it.key == other.key }
        if (from < 0 || to < 0) return
        // The list follows its first song on the screen, unless it's told to stay where it is.
        if (minOf(me.index, other.index) == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        songs = songs.toMutableList().apply { add(to, removeAt(from)) }
        lift += me.offset - other.offset
    }

    /** How far to scroll now, the song held being at an end of the list. */
    fun pull(): Float {
        val me = here() ?: return 0f
        val top = me.offset + lift - list.layoutInfo.viewportStartOffset
        val bottom = me.offset + lift + me.size - list.layoutInfo.viewportEndOffset
        return if (top < 0) maxOf(top / 6, -24f) else if (bottom > 0) minOf(bottom / 6, 24f) else 0f
    }

    private fun here() = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == held }
}

@Composable
private fun RoomQueue(info: RoomInfo, actions: RoomActions, modifier: Modifier, header: @Composable () -> Unit) {
    val list = rememberLazyListState()
    val hold = remember { QueueHold(list) }
    remember(info.queue, info.index, info.by) { hold.songs = coming(info) }
    val now by rememberUpdatedState(info)
    LaunchedEffect(hold.moves) {
        // Refused, or lost on the way: back to the room's order.
        delay(3_000)
        if (hold.held == null) hold.songs = coming(now)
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
    LazyColumn(modifier.fillMaxWidth(), list, contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "header") { header() }
        item(key = "now") {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("In riproduzione"), Modifier.weight(1f).semantics { heading() }, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (info.mayChoose) Pill(tr("Aggiungi brani"), filled = true, icon = Icons.Rounded.Add, onClick = actions.onAdd)
            }
        }
        if (current != null) item(key = "playing") { SongLine(current, faces[info.by.getOrNull(info.index)], playing = true) }
        item(key = "next") {
            Text(
                if (hold.songs.isEmpty() && current == null) tr("La coda è vuota") else tr("Prossimi brani"),
                Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp).semantics { heading() }, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            )
        }
        if (hold.songs.isEmpty() && current != null) item(key = "empty") {
            Text(tr("La coda è vuota"), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = Secondary, fontSize = 15.sp)
        }
        items(hold.songs, key = { it.key }) { song ->
            val held = hold.held == song.key
            val choose = { ask: RoomAsk -> actions.onChoose(ask) }
            SongLine(
                song.track, faces[song.by],
                (if (held) Modifier.zIndex(1f).graphicsLayer { translationY = hold.lift } else if (hold.held != null) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier)
                    .then(if (held) Modifier.clip(RoundedCornerShape(14.dp)).background(LocalPalette.current.elevated) else Modifier),
                onClick = if (info.mayChoose) ({ choose(RoomAsk.Jump(song.place, song.track.videoId)) }) else null,
                onRemove = if (info.mayChoose) ({ choose(RoomAsk.Remove(song.place, song.track.videoId)) }) else null,
                onMove = { by ->
                    val to = song.place + by
                    if (to in now.index + 1..now.queue.lastIndex) choose(RoomAsk.Move(song.place, to, song.track.videoId))
                },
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
                Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp), color = Secondary, fontSize = 13.sp, lineHeight = 17.sp,
            )
        }
    }
}

@Composable
private fun SongLine(
    track: Track, by: RoomPerson?, modifier: Modifier = Modifier, playing: Boolean = false, onClick: (() -> Unit)? = null, onRemove: (() -> Unit)? = null,
    onMove: (Int) -> Unit = {}, handle: Modifier = Modifier,
) {
    val remove = tr("Rimuovi")
    val up = tr("Sposta") + " ↑"
    val down = tr("Sposta") + " ↓"
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(start = 20.dp, end = if (onRemove != null) 6.dp else 20.dp, top = 7.dp, bottom = 7.dp)
            .semantics(mergeDescendants = true) {
                if (onRemove != null) customActions = listOf(
                    CustomAccessibilityAction(remove) { onRemove(); true }, CustomAccessibilityAction(up) { onMove(-1); true }, CustomAccessibilityAction(down) { onMove(1); true },
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track.mediumArtwork, Modifier.size(46.dp), RoundedCornerShape(coverCorner(8.dp)))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(track.title, color = if (playing) LocalAccent.current else Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (by != null) {
            val added = tr("Aggiunto da %@", by.name)
            Face(by.name, faceColor(by.id), 26.dp, Modifier.semantics { contentDescription = added })
        }
        if (onRemove != null) {
            Box(Modifier.size(width = 34.dp, height = 44.dp).clip(CircleShape).clickable(onClick = onRemove), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, remove, Modifier.size(19.dp), tint = Secondary)
            }
            Box(handle.size(width = 38.dp, height = 44.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DragHandle, tr("Sposta"), Modifier.size(24.dp), tint = Secondary)
            }
        }
    }
}

// MARK: The music's buttons

@Composable
private fun RoomTransport(info: RoomInfo) {
    val state by PlayerController.state.collectAsStateWithLifecycle()
    val position = remember { mutableLongStateOf(PlayerController.positionMs) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.isPlaying) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                position.longValue = PlayerController.positionMs
                delay(if (state.isPlaying) 200 else 600)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp).alpha(if (info.queue.isEmpty()) 0.4f else 1f)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Scrubber({ position.longValue }, state.durationMs, state.current?.videoId.orEmpty())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(30.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = PlayerController::previous, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, tr("Brano precedente"), Modifier.size(38.dp), tint = Ink)
                }
                PlayButton(state.isPlaying, state.isBuffering && state.isPlaying)
                IconButton(onClick = PlayerController::next, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, tr("Brano successivo"), Modifier.size(38.dp), tint = Ink)
                }
            }
        }
    }
}
