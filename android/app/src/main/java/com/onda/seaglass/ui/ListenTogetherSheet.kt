package com.onda.seaglass.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.room.BluetoothRadio
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.room.NearbyProblem
import com.onda.seaglass.room.NearbyRoom
import com.onda.seaglass.room.NearbyState
import com.onda.seaglass.room.RoomEnd
import com.onda.seaglass.room.RoomGlimpse
import com.onda.seaglass.room.RoomInfo
import com.onda.seaglass.room.RoomMessages
import com.onda.seaglass.room.RoomPerson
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

/** "Ascolta insieme": opening a room or joining one; once in it, its code and who's there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomSheet(onDismiss: () -> Unit) {
    val state by ListenTogether.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var askedAgain by rememberSaveable { mutableStateOf(true) }
    // Why the last room ended has been read once the sheet closes.
    DisposableEffect(Unit) {
        ListenTogether.watchNearby(true)
        onDispose {
            ListenTogether.watchNearby(false)
            ListenTogether.forget()
        }
    }
    val nearbyOn by Prefs.roomNearby.flow.collectAsStateWithLifecycle()
    val around by ListenTogether.around.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        ListenTogether.watchNearby(true)
        // Refused for good, Android asks no more: its settings are the only way.
        val forGood = answers.any { (name, given) -> !given && activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, name) } == false }
        if (forGood && askedAgain) context.startSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        askedAgain = true
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DialogColor.copy(alpha = 0.97f),
    ) {
        RoomPage(
            state, ListenTogether.name, ListenTogether.origin,
            onOpen = ListenTogether::open, onJoin = ListenTogether::join, onLeave = ListenTogether::leave, onCloseRoom = ListenTogether::close,
            onEveryone = ListenTogether::setOpen, onShare = { shareText(context, ListenTogether.room.link(it)) }, onResume = { ListenTogether.pausesHere(false) },
            nearby = NearbyPart(
                nearbyOn, around,
                onSwitch = { on ->
                    Prefs.roomNearby.set(on)
                    askedAgain = false
                    if (on) permissions.launch(BluetoothRadio.permissions().toTypedArray())
                },
                onEnter = { room ->
                    ListenTogether.enter(room)
                    onDismiss()
                },
                onSolve = { problem ->
                    when (problem) {
                        NearbyProblem.OFF -> context.startSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
                        NearbyProblem.LOCATION_OFF -> context.startSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        else -> permissions.launch(BluetoothRadio.permissions().toTypedArray())
                    }
                },
            ),
        )
    }
}

private fun Context.startSettings(action: String, data: Uri? = null) {
    runCatching { startActivity(Intent(action, data)) }
}

/** What the page shows of "Dispositivi vicini". */
class NearbyPart(
    val on: Boolean = false, val around: NearbyState = NearbyState(), val onSwitch: (Boolean) -> Unit = {}, val onEnter: (NearbyRoom) -> Unit = {},
    val onSolve: (NearbyProblem) -> Unit = {},
)

@Composable
fun RoomPage(
    state: RoomState, name: String, origin: String,
    onOpen: (String) -> Unit, onJoin: (String, String) -> Unit, onLeave: () -> Unit, onCloseRoom: () -> Unit,
    onEveryone: (Boolean) -> Unit, onShare: (String) -> Unit, onResume: () -> Unit, nearby: NearbyPart = NearbyPart(),
) {
    val info = state.info
    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 20.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(tr("Ascolta insieme"), style = SectionTitle)
        if (info != null) InRoom(info, origin, onLeave, onCloseRoom, onEveryone, onShare, onResume, nearby)
        else Outside(state, name, onOpen, onJoin, onLeave, nearby)
    }
}

@Composable
private fun Outside(state: RoomState, name: String, onOpen: (String) -> Unit, onJoin: (String, String) -> Unit, onLeave: () -> Unit, nearby: NearbyPart) {
    var typed by rememberSaveable { mutableStateOf(name) }
    var link by rememberSaveable { mutableStateOf("") }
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
    if (nearby.around.rooms.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(groupColor()).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(tr("Qui vicino"), color = Secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            nearby.around.rooms.forEach { NearbyRow(it) { nearby.onEnter(it) } }
        }
    }
    NameField(typed) { typed = it }
    val ready = typed.isNotBlank()
    BigButton(tr("Apri una stanza"), icon = Icons.Rounded.Group, enabled = ready && link.isBlank()) { onOpen(typed) }
    val go = { if (ready && code != null) onJoin(code, typed) }
    OutlinedTextField(
        link, { link = it.take(200) }, label = { Text(tr("Codice o link di una stanza")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        isError = link.trim().length >= RoomMessages.CODE && code == null,
        supportingText = { Text(tr("Solo per entrare in una stanza già aperta.")) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { go() }),
    )
    // (One thing at a time: with a code typed, joining is what's meant.)
    if (link.isNotBlank()) BigButton(tr("Entra nella stanza"), enabled = ready && code != null, onClick = go)
    NearbySwitch(nearby, tr("Con il Bluetooth trovi le stanze aperte accanto a te, e chi è vicino trova la tua. Va acceso su entrambi i dispositivi, con Seaglass aperto."))
    Text(
        tr("Alla stanza arrivano solo il nome che scrivi e la coda, e tutto si elimina quando si chiude. La musica ognuno la riceve da sé."),
        color = Secondary, fontSize = 13.sp, lineHeight = 17.sp,
    )
}

@Composable
private fun NameField(name: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        name, { onChange(it.take(RoomMessages.NAME)) }, label = { Text(tr("Il tuo nome")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        supportingText = { Text(tr("È quello che vedono gli altri nella stanza.")) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done),
    )
}

@Composable
private fun InRoom(
    info: RoomInfo, origin: String, onLeave: () -> Unit, onCloseRoom: () -> Unit, onEveryone: (Boolean) -> Unit, onShare: (String) -> Unit, onResume: () -> Unit,
    nearby: NearbyPart,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(groupColor()).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SelectionContainer { Text(info.code, color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp) }
            Text("${origin.removePrefix("https://")}/r/${info.code}", color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BigButton(tr("Condividi link"), icon = Icons.Rounded.Share) { onShare(info.code) }
    }
    Text(roomLine(info), color = if (info.connected) Secondary else Destructive, fontSize = 15.sp)
    if (info.pausedForMe && info.connected) BigButton(tr("Riprendi con gli altri"), filled = false, onClick = onResume)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(groupColor()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        // Who holds it first, then as they came.
        info.people.sortedBy { it.id != info.host }.forEach { Person(it, info) }
    }
    if (info.holds) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(groupColor()).clickable { onEveryone(!info.open) }
                .padding(horizontal = 16.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("Tutti possono scegliere la musica"), color = Ink, fontSize = 16.sp)
                Text(tr("Spento, solo tu metti in pausa, salti e scegli i brani."), color = Secondary, fontSize = 13.sp, lineHeight = 17.sp)
            }
            Switch(info.open, onEveryone, colors = SwitchDefaults.colors(checkedTrackColor = LocalAccent.current))
        }
        NearbySwitch(nearby, tr("Chi è vicino e ha quest'opzione accesa riceve l'invito quando apre Seaglass. Su iPhone e iPad la stanza si trova solo finché Seaglass è sullo schermo."))
    } else {
        Text(
            if (info.open) tr("Anche tu puoi mettere in pausa, saltare e scegliere i brani.") else tr("In questa stanza la musica la sceglie solo %@.", info.hostName),
            color = Secondary, fontSize = 15.sp, lineHeight = 20.sp,
        )
    }
    Text(
        tr("In una stanza i brani passano senza AutoMix né dissolvenze, senza ripetizione e a velocità normale, così i dispositivi restano insieme."),
        color = Secondary, fontSize = 13.sp, lineHeight = 17.sp,
    )
    BigButton(tr("Esci dalla stanza"), filled = false, tint = Destructive, onClick = onLeave)
    if (info.holds) {
        Text(
            tr("Chiudi la stanza per tutti"), color = Destructive, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(CircleShape).clickable(onClick = onCloseRoom).padding(vertical = 12.dp),
        )
    }
}

@Composable
private fun Person(person: RoomPerson, info: RoomInfo) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(if (person.here) LocalAccent.current else Faint), contentAlignment = Alignment.Center) {
            Text(initial(person.name), color = if (person.here) LocalPalette.current.onAccent else Secondary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(
                person.name + if (person.id == info.me) " · " + tr("tu") else "", color = if (person.here) Ink else Secondary,
                fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val note = when {
                !person.here -> tr("Si sta ricollegando…")
                person.id == info.host -> tr("Tiene la stanza")
                else -> null
            }
            if (note != null) Text(note, color = Secondary, fontSize = 13.sp)
        }
    }
}

/** A name's first letter, whole when it is an emoji or has an accent of its own. */
private fun initial(name: String): String = name.trim().let { text -> if (text.isEmpty()) "?" else text.substring(0, text.offsetByCodePoints(0, 1)).uppercase() }

/** "Dispositivi vicini": the switch, and what keeps it from working. */
@Composable
private fun NearbySwitch(nearby: NearbyPart, caption: String) {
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
        Box(Modifier.size(38.dp).clip(CircleShape).background(LocalAccent.current), contentAlignment = Alignment.Center) {
            Text(initial(room.host), color = LocalPalette.current.onAccent, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(title(room), color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(tr("Persone nella stanza: %lld", room.people), color = Secondary, fontSize = 13.sp)
        }
        Text(tr("Entra"), color = LocalAccent.current, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

/** A room next door, offered at the bottom of whatever page is open. Entering still asks first. */
@Composable
internal fun NearbyCard(room: NearbyRoom, onEnter: () -> Unit, onDismiss: () -> Unit) {
    GlassSurface(corner = 22.dp, tint = if (LocalPalette.current.dark) Color.Black.copy(alpha = 0.35f) else null) {
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Rounded.Group, null, Modifier.size(28.dp), tint = LocalAccent.current)
                Column(Modifier.weight(1f)) {
                    Text(title(room), color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(tr("Vuoi ascoltare insieme?"), color = Secondary, fontSize = 14.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton(tr("Non ora"), Modifier.weight(1f), filled = false, onClick = onDismiss)
                BigButton(tr("Entra"), Modifier.weight(1f), onClick = onEnter)
            }
        }
    }
}

/** A button as wide as the sheet; tall enough for a long title on two lines. */
@Composable
private fun BigButton(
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

/** A room's link was opened: whose room it is, and the question whether to join. Nothing is joined by a link alone. */
@Composable
fun RoomInvitation(onJoined: () -> Unit) {
    val code = ListenTogether.invitation.collectAsStateWithLifecycle().value ?: return
    var glimpse by remember(code) { mutableStateOf<Result<RoomGlimpse?>?>(null) }
    LaunchedEffect(code) { glimpse = runCatching { ListenTogether.room.look(code) } }
    val state by ListenTogether.state.collectAsStateWithLifecycle()
    RoomInvitation(
        code, glimpse, ListenTogether.name, inRoom = state.info != null,
        onJoin = { name ->
            ListenTogether.closeInvitation()
            ListenTogether.join(code, name, listens = true)
            onJoined()
        },
        onDismiss = ListenTogether::closeInvitation,
    )
}

@Composable
fun RoomInvitation(code: String, glimpse: Result<RoomGlimpse?>?, name: String, inRoom: Boolean, onJoin: (String) -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf(name) }
    val room = glimpse?.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogColor,
        icon = { Icon(Icons.Rounded.Group, null, Modifier.size(34.dp), tint = LocalAccent.current) },
        title = { Text(tr("Ascolta insieme"), textAlign = TextAlign.Center) },
        text = { InvitationText(code, glimpse, inRoom, typed) { typed = it } },
        confirmButton = {
            if (room?.full == false) TextButton(onClick = { onJoin(typed) }, enabled = typed.isNotBlank()) { Text(tr("Entra nella stanza")) }
            else TextButton(onClick = onDismiss) { Text(tr("Chiudi")) }
        },
        dismissButton = { if (room?.full == false) TextButton(onClick = onDismiss) { Text(tr("Annulla")) } },
    )
}

/** What the invitation says of the room, and the name to join it with. */
@Composable
internal fun InvitationText(code: String, glimpse: Result<RoomGlimpse?>?, inRoom: Boolean, name: String, onName: (String) -> Unit) {
    val room = glimpse?.getOrNull()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            when {
                glimpse == null -> tr("Cerco la stanza %@…", code)
                glimpse.isFailure -> tr("Connessione non riuscita. Controlla la rete e riprova.")
                room == null -> tr("Questa stanza non c'è più: chiedi un nuovo link.")
                room.full -> tr("Questa stanza è al completo.")
                room.host.isEmpty() -> tr("Vuoi entrare nella stanza %@?", code)
                else -> tr("%@ ti invita ad ascoltare insieme.", room.host)
            },
            color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Medium,
        )
        if (room?.full == false) {
            Text(
                if (inRoom) tr("Se entri, esci dalla stanza in cui sei ora.") else tr("Se entri, la musica che stai ascoltando lascia il posto a quella della stanza."),
                color = Secondary, fontSize = 15.sp,
            )
            NameField(name, onName)
        }
    }
}
