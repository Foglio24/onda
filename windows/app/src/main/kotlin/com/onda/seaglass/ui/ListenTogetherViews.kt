package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.room.NearbyProblem
import com.onda.seaglass.room.NearbyRoom
import com.onda.seaglass.room.NearbyState
import com.onda.seaglass.room.RoomAsk
import com.onda.seaglass.room.RoomEnd
import com.onda.seaglass.room.RoomGlimpse
import com.onda.seaglass.room.RoomInfo
import com.onda.seaglass.room.RoomMessages
import com.onda.seaglass.room.RoomState

/** Why a room ended, in words; null when there's nothing to say (the user left it). */
fun RoomEnd.message(): String? = when (this) {
    RoomEnd.LEFT -> null
    RoomEnd.CLOSED -> tr("La stanza è stata chiusa.")
    RoomEnd.EXPIRED, RoomEnd.NOT_FOUND -> tr("Questa stanza non c'è più: chiedi un nuovo link.")
    RoomEnd.LOST -> tr("Connessione alla stanza persa.")
    RoomEnd.ELSEWHERE -> tr("Ora sei nella stanza da un'altra finestra o un altro dispositivo.")
    RoomEnd.FULL -> tr("Questa stanza è al completo.")
    RoomEnd.UPDATE -> tr("Per entrare serve l'ultima versione di Seaglass.")
    RoomEnd.BUSY -> tr("Troppi tentativi: riprova tra qualche minuto.")
    RoomEnd.UNAVAILABLE -> tr("Le stanze non sono disponibili in questo momento: riprova più tardi.")
    RoomEnd.OFFLINE -> tr("Connessione non riuscita. Controlla la rete e riprova.")
}

/** The bar's button: lit in a room. */
@Composable
fun RoomButton(light: Boolean = false, size: Int = 20, disc: Boolean = false) {
    val state by ListenTogether.state.collectAsState()
    BarButton(Icons.Rounded.Group, tr("Ascolta insieme"), active = state.info != null, size = size, light = light, disc = disc) { Nav.openRoom() }
}

/** Over the player bar while in a room: whose it is and how many are there; a click opens it. */
@Composable
fun RoomBanner() {
    val state by ListenTogether.state.collectAsState()
    val info = state.info ?: return
    RoomBanner(info, onOpen = { Nav.openRoom() }, onResume = { ListenTogether.resumeHere() })
}

@Composable
fun RoomBanner(info: RoomInfo, onOpen: () -> Unit, onResume: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(50)).background(palette.accent.copy(alpha = 0.16f))
            .clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Group, null, Modifier.size(18.dp), tint = palette.accent)
        Spacer(Modifier.width(10.dp))
        Text(roomLine(info), color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (info.pausedForMe && info.connected) {
            Text(tr("Riprendi con gli altri"), color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onResume).padding(horizontal = 8.dp, vertical = 2.dp))
        }
    }
}

/** The room in one line: what matters most of how it is. */
internal fun roomLine(info: RoomInfo): String {
    val others = info.people.count { it.here && it.id != info.me }
    return when {
        !info.connected -> tr("Connessione alla stanza persa: sto riprovando.")
        info.pausedForMe -> tr("In pausa solo per te: gli altri continuano.")
        info.onlyHere && info.holds -> tr("Questo brano è un file del tuo dispositivo: gli altri non lo sentono.")
        info.onlyHere -> tr("%@ ascolta un file del suo dispositivo.", info.hostName)
        others == 0 -> tr("Stanza aperta: manda il link per ascoltare insieme.")
        others == 1 -> tr("Ascolti insieme a %@.", info.people.first { it.here && it.id != info.me }.name)
        else -> tr("Ascoltate insieme in %lld.", others + 1)
    }
}

/** "Ascolta insieme": a dialog to open a room or join one; once in it, the room is beside the page ([RoomPanel]). */
@Composable
fun RoomDialog() {
    val state by ListenTogether.state.collectAsState()
    var opening by remember { mutableStateOf(false) }
    // Why the last room ended is said once, wherever the user is; in the dialog it stays on it.
    LaunchedEffect(state.end) {
        val message = state.end?.message() ?: return@LaunchedEffect
        if (!Nav.room) {
            Nav.toast(message)
            ListenTogether.forget()
        }
    }
    LaunchedEffect(state.info?.code) {
        Nav.roomOver = null
        if (state.info != null) {
            Nav.room = false
            Nav.openRoom()
            if (opening) Nav.roomOver = Nav.RoomOver.INVITE
        }
        opening = false
    }
    // (Whoever holds a room is found, and sees what keeps them from it.)
    val watching = Nav.room || Nav.roomOver == Nav.RoomOver.INVITE
    if (watching) DisposableEffect(Unit) {
        ListenTogether.watchNearby(true)
        onDispose { ListenTogether.watchNearby(false) }
    }
    val on by Prefs.roomNearby.state.collectAsState()
    val around by ListenTogether.around.collectAsState()
    val nearby = NearbyPart(
        on, around, onSwitch = { Prefs.roomNearby.value = it },
        onEnter = { room ->
            Nav.room = false
            ListenTogether.enter(room)
        },
        onSettings = { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI("ms-settings:bluetooth")) } },
    )
    state.info?.let { RoomOverDialog(it, nearby) }
    if (!Nav.room || state.info != null) return
    RoomDialog(
        state, ListenTogether.name,
        onOpen = { name ->
            opening = true
            ListenTogether.open(name)
        },
        onJoin = { code, name ->
            opening = false
            ListenTogether.join(code, name)
        },
        onLeave = ListenTogether::leave,
        onDismiss = {
            Nav.room = false
            ListenTogether.forget()
        },
        nearby = nearby,
    )
}

/** What's open over the room. */
@Composable
private fun RoomOverDialog(info: RoomInfo, nearby: NearbyPart) {
    val over = Nav.roomOver ?: return
    val close = { Nav.roomOver = null }
    val clipboard = LocalClipboardManager.current
    val link = ListenTogether.room.link(info.code)
    RoomBox(close, if (over == Nav.RoomOver.ADD) 520.dp else 440.dp) {
        when (over) {
            Nav.RoomOver.INVITE -> InviteContent(info, link, onCopy = {
                clipboard.setText(AnnotatedString(link))
                Nav.toast(tr("Copiato: incollalo dove vuoi."))
            }, nearby)
            Nav.RoomOver.PEOPLE -> PeopleContent(info)
            Nav.RoomOver.DEVICE -> DeviceContent(info) {
                ListenTogether.setListens(it)
                close()
            }
            Nav.RoomOver.ADD -> AddSongs(info.queue.getOrNull(info.index), onAdd = { ListenTogether.takes(RoomAsk.Add(listOf(it))) })
            Nav.RoomOver.LEAVE -> LeaveContent(ListenTogether::leave, ListenTogether::close)
        }
    }
}

/** What the dialog shows of "Dispositivi vicini". */
class NearbyPart(
    val on: Boolean = false, val around: NearbyState = NearbyState(), val onSwitch: (Boolean) -> Unit = {}, val onEnter: (NearbyRoom) -> Unit = {},
    val onSettings: () -> Unit = {},
)

@Composable
fun RoomDialog(
    state: RoomState, name: String, onOpen: (String) -> Unit, onJoin: (String, String) -> Unit, onLeave: () -> Unit, onDismiss: () -> Unit, nearby: NearbyPart = NearbyPart(),
) {
    var typed by remember { mutableStateOf(name) }
    var link by remember { mutableStateOf("") }
    val code = RoomMessages.code(link)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Group, null, Modifier.size(34.dp), tint = LocalPalette.current.accent) },
        title = { Text(tr("Ascolta insieme")) },
        text = {
            Column(Modifier.width(440.dp).heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Outside(state, typed, { typed = it.take(RoomMessages.NAME) }, link, { link = it.take(200) }, code, nearby) { code?.let { onJoin(it, typed) } }
            }
        },
        confirmButton = {
            when {
                state.entering -> TextButton(onClick = onLeave) { Text(tr("Annulla")) }
                // One thing at a time: with a code typed, joining is what's meant.
                code != null -> TextButton(onClick = { onJoin(code, typed) }, enabled = typed.isNotBlank()) { Text(tr("Entra nella stanza")) }
                else -> TextButton(onClick = { onOpen(typed) }, enabled = typed.isNotBlank() && link.isBlank()) { Text(tr("Apri una stanza")) }
            }
        },
        dismissButton = { if (!state.entering) TextButton(onClick = onDismiss) { Text(tr("Annulla")) } },
    )
}

internal val Danger = Color(0xFFE5484D)

@Composable
private fun Outside(state: RoomState, name: String, onName: (String) -> Unit, link: String, onLink: (String) -> Unit, code: String?, nearby: NearbyPart, onJoin: () -> Unit) {
    val palette = LocalPalette.current
    Text(tr("Lo stesso brano nello stesso momento, ognuno sul suo dispositivo. Apri una stanza e manda il link: può entrare chiunque abbia Seaglass, anche senza account."),
        color = palette.secondary, fontSize = 13.sp, lineHeight = 18.sp)
    if (state.entering) {
        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), color = palette.accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text(tr("Connessione alla stanza…"), color = palette.text, fontSize = 14.sp)
        }
        return
    }
    state.end?.message()?.let { Text(it, color = Danger, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
    if (nearby.around.rooms.isNotEmpty()) {
        Text(tr("Qui vicino"), color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Column { nearby.around.rooms.forEach { NearbyRow(it) { nearby.onEnter(it) } } }
    }
    OutlinedTextField(
        name, onName, label = { Text(tr("Il tuo nome")) }, supportingText = { Text(tr("È quello che vedono gli altri nella stanza.")) },
        singleLine = true, modifier = Modifier.fillMaxWidth().typing(),
    )
    OutlinedTextField(
        link, onLink, label = { Text(tr("Codice o link di una stanza")) }, singleLine = true, isError = link.isNotBlank() && code == null && link.trim().length >= RoomMessages.CODE,
        supportingText = { Text(tr("Solo per entrare in una stanza già aperta.")) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { if (name.isNotBlank()) onJoin() }),
        modifier = Modifier.fillMaxWidth().typing(),
    )
    NearbySwitch(nearby, tr("Con il Bluetooth trovi le stanze aperte accanto a te, e chi è vicino trova la tua. Va acceso su entrambi i dispositivi, con Seaglass aperto."))
    Text(tr("Alla stanza arrivano solo il nome che scrivi e la coda, e tutto si elimina quando si chiude. La musica ognuno la riceve da sé."),
        color = palette.tertiary, fontSize = 12.sp, lineHeight = 16.sp)
}

/** "Dispositivi vicini": the switch, and what keeps it from working. */
@Composable
internal fun NearbySwitch(nearby: NearbyPart, caption: String) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { nearby.onSwitch(!nearby.on) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(tr("Dispositivi vicini"), color = palette.text, fontSize = 14.sp)
            Text(caption, color = palette.secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Switch(nearby.on, nearby.onSwitch, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent))
    }
    if (!nearby.on) return
    val problem = nearby.around.problem
    if (problem != null) {
        Column {
            Text(
                when (problem) {
                    NearbyProblem.MISSING -> tr("Questo dispositivo non ha un Bluetooth adatto.")
                    NearbyProblem.OFF, NearbyProblem.LOCATION_OFF -> tr("Il Bluetooth è spento: accendilo per trovarvi.")
                    NearbyProblem.NOT_ALLOWED -> tr("Seaglass non ha il permesso di usare il Bluetooth.")
                },
                color = Danger, fontSize = 13.sp,
            )
            if (problem != NearbyProblem.MISSING) {
                Text(tr("Apri impostazioni Bluetooth"), color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = nearby.onSettings).padding(vertical = 6.dp, horizontal = 2.dp))
            }
        }
    } else if (nearby.around.looking && nearby.around.rooms.isEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = palette.accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(tr("Cerco stanze qui vicino…"), color = palette.secondary, fontSize = 13.sp)
        }
    }
}

/** What a room next door is, in words. */
private fun title(room: NearbyRoom): String = if (room.host.isEmpty()) tr("C'è una stanza qui vicino") else tr("%@ ascolta musica qui vicino", room.host)

@Composable
private fun NearbyRow(room: NearbyRoom, onEnter: () -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onEnter).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Face(room.host, faceColor(1), 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title(room), color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(tr("Persone nella stanza: %lld", room.people), color = palette.secondary, fontSize = 12.sp)
        }
        Text(tr("Entra"), color = palette.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp))
    }
}

/** A room next door is offered once, while the user isn't doing something else. */
@Composable
fun NearbyOffer() {
    val room = ListenTogether.around.collectAsState().value.offered
    val asking = ListenTogether.invitation.collectAsState().value != null
    val free = !asking && !Nav.room && Nav.roomOver == null && !Nav.accountWelcome && Nav.premium == null && Nav.addToPlaylist == null && Nav.saveTo == null
    LaunchedEffect(room?.code, free) { if (room != null && free) ListenTogether.enter(room) }
}

/** A room's link was opened, or a room is next door: whose it is, and the question whether to join. Nothing is joined by a link alone. */
@Composable
fun RoomInvitation() {
    val invitation = ListenTogether.invitation.collectAsState().value ?: return
    val near = invitation.nearby
    var glimpse by remember(invitation) { mutableStateOf(near?.let { Result.success<RoomGlimpse?>(RoomGlimpse(it.people, it.host, full = false)) }) }
    // (What's known of a room next door may be half a minute old.)
    LaunchedEffect(invitation) {
        val seen = runCatching { ListenTogether.room.look(invitation.code) }
        if (seen.isSuccess || glimpse == null) glimpse = seen
    }
    val inRoom = ListenTogether.state.collectAsState().value.info != null
    RoomBox(ListenTogether::closeInvitation) {
        JoinContent(
            invitation.code, glimpse, nearby = near != null, ListenTogether.name, inRoom,
            onJoin = { name, listens ->
                ListenTogether.closeInvitation()
                ListenTogether.join(invitation.code, name, listens)
                Nav.room = true
            },
            onDismiss = ListenTogether::closeInvitation,
        )
    }
}
