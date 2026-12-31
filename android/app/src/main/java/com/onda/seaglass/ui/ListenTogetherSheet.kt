package com.onda.seaglass.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.room.BluetoothRadio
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

/** At the top of the player while in a room: how it is; a tap opens it. */
@Composable
internal fun RoomChip(info: RoomInfo, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Row(
        modifier.clip(CircleShape).background(Ink.copy(alpha = 0.12f)).clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Group, tr("Ascolta insieme"), Modifier.size(18.dp), tint = Ink)
        Text(roomLine(info), Modifier.weight(1f, fill = false), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Over whatever is open: what to do before the room's sheets are gone. */
private enum class RoomOver { INVITE, PEOPLE, DEVICE, ADD, LEAVE }

/**
 * "Ascolta insieme": a sheet to open a room or join one; once in it, the room's page ([RoomPage]), which opens on the
 * invitation when the room is new.
 */
@Composable
fun ListenTogetherScreen(open: Boolean, onDismiss: () -> Unit) {
    val state by ListenTogether.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val info = state.info
    var over by rememberSaveable { mutableStateOf<RoomOver?>(null) }
    var opening by rememberSaveable { mutableStateOf(false) }
    val nearby = nearbyPart(open, onEntered = onDismiss)
    if (open) {
        // Why the last room ended has been read once the sheet closes.
        DisposableEffect(Unit) {
            ListenTogether.watchNearby(true)
            onDispose {
                ListenTogether.watchNearby(false)
                ListenTogether.forget()
            }
        }
        LaunchedEffect(info?.code) {
            if (info == null) over = null
            if (info != null && opening) over = RoomOver.INVITE
            opening = false
        }
    }
    AnimatedVisibility(open && info != null, enter = slideInVertically(tween(320)) { it }, exit = slideOutVertically(tween(260)) { it }) {
        // (What it showed last, while it goes away.)
        var last by remember { mutableStateOf(info) }
        if (info != null) last = info
        val room = last ?: return@AnimatedVisibility
        RoomPage(
            room,
            RoomActions(
                onClose = onDismiss, onInvite = { over = RoomOver.INVITE }, onPeople = { over = RoomOver.PEOPLE }, onDevice = { over = RoomOver.DEVICE }, onAdd = { over = RoomOver.ADD },
                // Alone, or a guest: just out. The holder of a room with others in it says what becomes of it.
                onLeave = {
                    if (room.holds && room.people.size > 1) {
                        over = RoomOver.LEAVE
                    } else {
                        if (room.holds) ListenTogether.close() else ListenTogether.leave()
                        onDismiss()
                    }
                },
                onEveryone = ListenTogether::setOpen, onResume = { ListenTogether.pausesHere(false) }, onChoose = ListenTogether::choose,
            ),
        )
    }
    if (open && info == null) {
        RoomSheet(onDismiss) {
            RoomStart(
                state, ListenTogether.name,
                onOpen = { name ->
                    opening = true
                    ListenTogether.open(name)
                },
                onJoin = { code, name ->
                    opening = false
                    ListenTogether.join(code, name)
                },
                onLeave = ListenTogether::leave, nearby = nearby,
            )
        }
    }
    if (open && info != null) over?.let { shown ->
        val close = { over = null }
        RoomSheet(close) {
            when (shown) {
                RoomOver.INVITE -> InviteContent(info, ListenTogether.room.link(info.code), onShare = { shareText(context, ListenTogether.room.link(info.code)) }, nearby)
                RoomOver.PEOPLE -> PeopleContent(info)
                RoomOver.DEVICE -> DeviceContent(info) {
                    ListenTogether.setListens(it)
                    close()
                }
                RoomOver.ADD -> AddSongs(info.queue.getOrNull(info.index), onAdd = { ListenTogether.takes(RoomAsk.Add(listOf(it))) })
                RoomOver.LEAVE -> LeaveContent(
                    onLeave = {
                        ListenTogether.leave()
                        onDismiss()
                    },
                    onClose = {
                        ListenTogether.close()
                        onDismiss()
                    },
                )
            }
        }
    }
}

/** "Dispositivi vicini": the switch, with the permissions Android wants for it. */
@Composable
private fun nearbyPart(open: Boolean, onEntered: () -> Unit): NearbyPart {
    val context = LocalContext.current
    var askedAgain by rememberSaveable { mutableStateOf(true) }
    val on by Prefs.roomNearby.flow.collectAsStateWithLifecycle()
    val around by ListenTogether.around.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        ListenTogether.watchNearby(open)
        // Refused for good, Android asks no more: its settings are the only way.
        val forGood = answers.any { (name, given) -> !given && activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, name) } == false }
        if (forGood && askedAgain) context.startSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        askedAgain = true
    }
    return NearbyPart(
        on, around,
        onSwitch = { now ->
            Prefs.roomNearby.set(now)
            askedAgain = false
            if (now) permissions.launch(BluetoothRadio.permissions().toTypedArray())
        },
        onEnter = { room ->
            ListenTogether.enter(room)
            onEntered()
        },
        onSolve = { problem ->
            when (problem) {
                NearbyProblem.OFF -> context.startSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
                NearbyProblem.LOCATION_OFF -> context.startSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                else -> permissions.launch(BluetoothRadio.permissions().toTypedArray())
            }
        },
    )
}

private fun Context.startSettings(action: String, data: Uri? = null) {
    runCatching { startActivity(Intent(action, data)) }
}

/** What the page shows of "Dispositivi vicini". */
class NearbyPart(
    val on: Boolean = false, val around: NearbyState = NearbyState(), val onSwitch: (Boolean) -> Unit = {}, val onEnter: (NearbyRoom) -> Unit = {},
    val onSolve: (NearbyProblem) -> Unit = {},
)

/** Not in a room: opening one, or joining someone's. */
@Composable
fun RoomStart(
    state: RoomState, name: String, onOpen: (String) -> Unit, onJoin: (String, String) -> Unit, onLeave: () -> Unit, nearby: NearbyPart = NearbyPart(),
) {
    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 20.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (LocalStyle.current == InterfaceStyle.ONDA) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tr("Ascolta insieme"), Modifier.weight(1f).semantics { heading() },
                    color = Ink, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold,
                )
                Box(
                    Modifier.size(60.dp).clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Group, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
        } else {
            Text(tr("Ascolta insieme"), style = SectionTitle)
        }
        Outside(state, name, onOpen, onJoin, onLeave, nearby)
    }
}

@Composable
private fun Outside(state: RoomState, name: String, onOpen: (String) -> Unit, onJoin: (String, String) -> Unit, onLeave: () -> Unit, nearby: NearbyPart) {
    var typed by rememberSaveable { mutableStateOf(name) }
    var link by rememberSaveable { mutableStateOf("") }
    val material = LocalStyle.current == InterfaceStyle.ONDA
    var joining by rememberSaveable { mutableStateOf(false) }
    val code = RoomMessages.code(link)
    Text(
        tr("Lo stesso brano nello stesso momento, ognuno sul suo dispositivo. Apri una stanza e manda il link: può entrare chiunque abbia Seaglass, anche senza account."),
        color = Secondary, fontSize = 15.sp, lineHeight = 20.sp,
    )
    if (state.entering) {
        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CircularProgressIndicator(Modifier.size(22.dp), color = LocalAccent.current, strokeWidth = 2.dp)
            Text(tr("Connessione alla stanza…"), color = Ink, fontSize = 16.sp)
        }
        BigButton(tr("Annulla"), filled = false, onClick = onLeave)
        return
    }
    state.end?.message()?.let { Text(it, color = Destructive, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
    if (material) RoomEntryOptions(joining) { joining = it }
    if (nearby.around.rooms.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(groupColor()).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(tr("Qui vicino"), color = Secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            nearby.around.rooms.forEach { NearbyRow(it) { nearby.onEnter(it) } }
        }
    }
    NameField(typed) { typed = it }
    val ready = typed.isNotBlank()
    if (!material || !joining) {
        BigButton(tr("Apri una stanza"), icon = Icons.Rounded.Group, enabled = ready && (material || link.isBlank())) { onOpen(typed) }
    }
    val go = { if (ready && code != null) onJoin(code, typed) }
    if (!material || joining) {
        OutlinedTextField(
            link, { link = it.take(200) }, label = { Text(tr("Codice o link di una stanza")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = if (material) RoundedCornerShape(16.dp) else OutlinedTextFieldDefaults.shape,
            colors = roomFieldColors(),
            isError = link.trim().length >= RoomMessages.CODE && code == null,
            supportingText = { Text(tr("Solo per entrare in una stanza già aperta.")) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() }),
        )
        if (material || link.isNotBlank()) BigButton(tr("Entra nella stanza"), enabled = ready && code != null, onClick = go)
    }
    NearbySwitch(nearby, tr("Con il Bluetooth trovi le stanze aperte accanto a te, e chi è vicino trova la tua. Va acceso su entrambi i dispositivi, con Seaglass aperto."))
    Text(
        tr("Alla stanza arrivano solo il nome che scrivi e la coda, e tutto si elimina quando si chiude. La musica ognuno la riceve da sé."),
        color = Secondary, fontSize = 13.sp, lineHeight = 17.sp,
    )
}

@Composable
private fun RoomEntryOptions(joining: Boolean, onSelect: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(colors.surfaceContainer).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(false, true).forEach { joins ->
            val selected = joins == joining
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape)
                    .background(if (selected) colors.primary else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { onSelect(joins) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (joins) tr("Entra") else tr("Ospita"),
                    color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun NameField(name: String, onChange: (String) -> Unit) {
    val material = LocalStyle.current == InterfaceStyle.ONDA
    OutlinedTextField(
        name, { onChange(it.take(RoomMessages.NAME)) }, label = { Text(tr("Il tuo nome")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        shape = if (material) RoundedCornerShape(16.dp) else OutlinedTextFieldDefaults.shape,
        colors = roomFieldColors(),
        supportingText = { Text(tr("È quello che vedono gli altri nella stanza.")) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done),
    )
}

@Composable
private fun roomFieldColors() = if (LocalStyle.current == InterfaceStyle.ONDA) {
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    OutlinedTextFieldDefaults.colors(
        unfocusedBorderColor = Color.Transparent,
        focusedContainerColor = surface,
        unfocusedContainerColor = surface,
    )
} else {
    OutlinedTextFieldDefaults.colors()
}

/** "Dispositivi vicini": the switch, and what keeps it from working. */
@Composable
internal fun NearbySwitch(nearby: NearbyPart, caption: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(groupColor())) {
        Row(
            Modifier.fillMaxWidth().clickable { nearby.onSwitch(!nearby.on) }.padding(horizontal = 16.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("Dispositivi vicini"), color = Ink, fontSize = 16.sp)
                Text(caption, color = Secondary, fontSize = 13.sp, lineHeight = 17.sp)
            }
            Switch(nearby.on, nearby.onSwitch, colors = SwitchDefaults.colors(checkedTrackColor = LocalAccent.current))
        }
        val problem = nearby.around.problem
        if (nearby.on && problem != null) {
            // Before Android 12 the permission and the switch are the position's.
            val position = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp)) {
                Text(
                    when (problem) {
                        NearbyProblem.MISSING -> tr("Questo dispositivo non ha un Bluetooth adatto.")
                        NearbyProblem.OFF -> tr("Il Bluetooth è spento: accendilo per trovarvi.")
                        NearbyProblem.LOCATION_OFF -> tr("Con la tua versione di Android il Bluetooth trova i dispositivi solo a posizione accesa. Seaglass non legge dove sei.")
                        NearbyProblem.NOT_ALLOWED ->
                            if (position) tr("Con la tua versione di Android, per trovare i dispositivi vicini serve il permesso della posizione. Seaglass non legge dove sei.")
                            else tr("Seaglass non ha il permesso di usare il Bluetooth.")
                    },
                    color = Destructive, fontSize = 14.sp, lineHeight = 18.sp,
                )
                if (problem != NearbyProblem.MISSING) {
                    val title = when (problem) {
                        NearbyProblem.OFF -> tr("Apri impostazioni Bluetooth")
                        NearbyProblem.LOCATION_OFF -> tr("Apri impostazioni posizione")
                        else -> tr("Dai il permesso")
                    }
                    Text(
                        title, color = LocalAccent.current, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth().clickable { nearby.onSolve(problem) }.padding(vertical = 12.dp),
                    )
                }
            }
        } else if (nearby.around.looking && nearby.around.rooms.isEmpty()) {
            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), color = LocalAccent.current, strokeWidth = 2.dp)
                Text(tr("Cerco stanze qui vicino…"), color = Secondary, fontSize = 14.sp)
            }
        }
    }
}

/** What a room next door is, in words. */
private fun title(room: NearbyRoom): String = if (room.host.isEmpty()) tr("C'è una stanza qui vicino") else tr("%@ ascolta musica qui vicino", room.host)

@Composable
private fun NearbyRow(room: NearbyRoom, onEnter: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onEnter).padding(vertical = 10.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Face(room.host, faceColor(1), 38.dp)
        Column(Modifier.weight(1f)) {
            Text(title(room), color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(tr("Persone nella stanza: %lld", room.people), color = Secondary, fontSize = 13.sp)
        }
        Text(tr("Entra"), color = LocalAccent.current, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

/** A button as wide as the sheet; tall enough for a long title on two lines. */
@Composable
internal fun BigButton(
    title: String, modifier: Modifier = Modifier, icon: ImageVector? = null, filled: Boolean = true, enabled: Boolean = true, tint: Color = Ink, onClick: () -> Unit,
) {
    val color = if (!enabled) Secondary else if (filled) LocalPalette.current.onAccent else tint
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).clip(CircleShape)
            .background(if (filled && enabled) LocalAccent.current else Faint)
            .then(if (filled) Modifier else Modifier.border(0.5.dp, Ink.copy(alpha = 0.14f), CircleShape))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = color)
        Text(title, color = color, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** A room's link was opened, or a room is next door: whose it is, and the question whether to join. */
@Composable
fun RoomInvitation(onJoined: () -> Unit) {
    val invitation = ListenTogether.invitation.collectAsStateWithLifecycle().value ?: return
    val near = invitation.nearby
    var glimpse by remember(invitation) { mutableStateOf(near?.let { Result.success<RoomGlimpse?>(RoomGlimpse(it.people, it.host, full = false)) }) }
    // (What's known of a room next door may be half a minute old.)
    LaunchedEffect(invitation) {
        val seen = runCatching { ListenTogether.room.look(invitation.code) }
        if (seen.isSuccess || glimpse == null) glimpse = seen
    }
    val state by ListenTogether.state.collectAsStateWithLifecycle()
    RoomSheet(ListenTogether::closeInvitation) {
        JoinContent(
            invitation.code, glimpse, nearby = near != null, ListenTogether.name, inRoom = state.info != null,
            onJoin = { name, listens ->
                ListenTogether.closeInvitation()
                ListenTogether.join(invitation.code, name, listens)
                onJoined()
            },
            onDismiss = ListenTogether::closeInvitation,
        )
    }
}
