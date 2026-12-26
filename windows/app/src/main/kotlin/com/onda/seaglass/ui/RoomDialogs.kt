package com.onda.seaglass.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.model.Track
import com.onda.seaglass.room.RoomGlimpse
import com.onda.seaglass.room.RoomInfo
import com.onda.seaglass.room.RoomMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** The dialogs of "Ascolta insieme": a column in the middle of the window. */
@Composable
fun RoomBox(onDismiss: () -> Unit, width: Dp = 420.dp, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = AlertDialogDefaults.shape, color = AlertDialogDefaults.containerColor) {
            Column(
                Modifier.width(width).heightIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) { content() }
        }
    }
}

@Composable
private fun BoxTitle(text: String) = Text(
    text, color = LocalPalette.current.text, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().semantics { heading() },
)

/** A group of lines in a dialog. */
@Composable
private fun Group(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(LocalPalette.current.text.copy(alpha = 0.07f))) { content() }
}

/** A button as wide as the dialog. */
@Composable
private fun WideButton(title: String, icon: ImageVector? = null, filled: Boolean = true, enabled: Boolean = true, tint: Color? = null, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val color = tint ?: if (filled) palette.onAccent else palette.text
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(50)).background(if (filled) palette.accent else palette.text.copy(alpha = 0.09f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = color)
        Text(title, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

// MARK: Inviting

/** The three ways into the room: its link, the devices nearby and the code to point a phone at. */
@Composable
fun InviteContent(info: RoomInfo, link: String, onCopy: () -> Unit, nearby: NearbyPart) {
    val palette = LocalPalette.current
    BoxTitle(tr("Invita nella stanza"))
    WideButton(tr("Copia link"), Icons.Rounded.Link, onClick = onCopy)
    // (Only whoever holds the room is found by the others.)
    if (info.holds) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NearbySwitch(nearby, tr("Chi è vicino e ha quest'opzione accesa riceve l'invito quando apre Seaglass. Su iPhone e iPad la stanza si trova solo finché Seaglass è sullo schermo."))
    }
    Group {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("Codice QR"), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(tr("Fai inquadrare questo codice con la fotocamera del telefono."), color = palette.secondary, fontSize = 13.sp, lineHeight = 17.sp)
                SelectionContainer { Text(info.code, color = palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, modifier = Modifier.padding(top = 6.dp)) }
            }
            Spacer(Modifier.width(16.dp))
            QrCode(link, 150.dp)
        }
    }
}

/** A code for a phone's camera: always dark on white, whatever the look, with the white margin cameras need. */
@Composable
fun QrCode(text: String, size: Dp) {
    val cells = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 3))
    }
    val label = tr("Codice QR")
    Canvas(Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(Color.White).semantics { contentDescription = label }) {
        // Whole pixels, so that no line shows between the squares.
        val cell = kotlin.math.floor(this.size.width / cells.width)
        val start = kotlin.math.floor((this.size.width - cell * cells.width) / 2)
        for (y in 0 until cells.height) for (x in 0 until cells.width) {
            if (cells[x, y]) drawRect(Color.Black, Offset(start + x * cell, start + y * cell), Size(cell, cell))
        }
    }
}

// MARK: Where to listen

/** This computer, or only the device of who holds the room: with both in the same place the music would be heard twice. */
@Composable
fun WhereToListen(listens: Boolean, host: String, onChoose: (Boolean) -> Unit) = Group {
    WhereRow(Icons.AutoMirrored.Rounded.VolumeUp, whereHeard(true, host), tr("La musica si sente qui, insieme agli altri."), listens) { onChoose(true) }
    WhereRow(Icons.Rounded.SpeakerGroup, whereHeard(false, host), tr("Questo resta in silenzio: vedi la coda e scegli i brani."), !listens) { onChoose(false) }
}

@Composable
private fun WhereRow(icon: ImageVector, title: String, note: String, chosen: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp).semantics(mergeDescendants = true) {
            role = Role.RadioButton
            selected = chosen
        },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (chosen) palette.accent else palette.secondary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(note, color = palette.secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (chosen) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(palette.accent), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = palette.onAccent) }
        } else {
            Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(22.dp), tint = palette.secondary)
        }
    }
}

/** From the line over the room's title. */
@Composable
fun DeviceContent(info: RoomInfo, onChoose: (Boolean) -> Unit) {
    BoxTitle(tr("Dove vuoi ascoltare?"))
    WhereToListen(info.listens, info.hostName, onChoose)
}

// MARK: Who's there

@Composable
fun PeopleContent(info: RoomInfo) {
    val palette = LocalPalette.current
    BoxTitle(tr("Chi c'è nella stanza"))
    Group {
        Spacer(Modifier.height(6.dp))
        // Who holds it first, then as they came.
        info.people.sortedBy { it.id != info.host }.forEach { person ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(person.name, faceColor(person.id), 34.dp, here = person.here)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(person.name + if (person.id == info.me) " · " + tr("tu") else "", color = if (person.here) palette.text else palette.secondary, fontSize = 14.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val note = when {
                        !person.here -> tr("Si sta ricollegando…")
                        person.id == info.host -> tr("Tiene la stanza")
                        !person.listens -> tr("Ascolta dal dispositivo di %@", info.hostName)
                        else -> null
                    }
                    if (note != null) Text(note, color = palette.secondary, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

/** The holder goes: the others keep the room, or it closes for everyone. */
@Composable
fun LeaveContent(onLeave: () -> Unit, onClose: () -> Unit) {
    BoxTitle(tr("Esci dalla stanza"))
    WideButton(tr("Esci e lascia la stanza agli altri"), onClick = onLeave)
    WideButton(tr("Chiudi la stanza per tutti"), filled = false, tint = Danger, onClick = onClose)
}

// MARK: Coming in

/**
 * A room found nearby, or whose link was opened: whose it is, where to listen, and the question whether to join.
 * Nothing is joined by itself. [glimpse]: null while it's being looked up.
 */
@Composable
fun JoinContent(
    code: String, glimpse: Result<RoomGlimpse?>?, nearby: Boolean, name: String, inRoom: Boolean, onJoin: (name: String, listens: Boolean) -> Unit, onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    val room = glimpse?.getOrNull()
    // Next to the holder's device this one would only double the music; from far away it's the only one heard.
    var listens by remember { mutableStateOf(!nearby) }
    var typed by remember { mutableStateOf(name) }
    var typing by remember { mutableStateOf(name.isBlank()) }
    if (room == null || room.full) {
        BoxTitle(tr("Ascolta insieme"))
        Text(
            when {
                glimpse == null -> tr("Cerco la stanza %@…", code)
                glimpse.isFailure -> tr("Connessione non riuscita. Controlla la rete e riprova.")
                room == null -> tr("Questa stanza non c'è più: chiedi un nuovo link.")
                else -> tr("Questa stanza è al completo.")
            },
            color = palette.secondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
        )
        if (glimpse == null) CircularProgressIndicator(Modifier.padding(6.dp).size(22.dp), color = palette.accent, strokeWidth = 2.dp)
        WideButton(tr("Chiudi"), filled = false, onClick = onDismiss)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy((-14).dp), verticalAlignment = Alignment.CenterVertically) {
        Face(room.host, faceColor(1), 60.dp)
        if (room.people > 1) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(palette.accent).border(2.dp, AlertDialogDefaults.containerColor, CircleShape), contentAlignment = Alignment.Center) {
                Text("+${room.people - 1}", color = palette.onAccent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    BoxTitle(if (room.host.isEmpty()) tr("Vuoi entrare nella stanza %@?", code) else tr("Vuoi entrare nella stanza di %@?", room.host))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Dove vuoi ascoltare?"), color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        WhereToListen(listens, room.host.ifEmpty { code }) { listens = it }
    }
    if (typing) {
        OutlinedTextField(typed, { typed = it.take(RoomMessages.NAME) }, label = { Text(tr("Il tuo nome")) },
            supportingText = { Text(tr("È quello che vedono gli altri nella stanza.")) }, singleLine = true, modifier = Modifier.fillMaxWidth().typing())
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Entri come %@", typed), color = palette.secondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(tr("Cambia"), color = palette.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { typing = true }.padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WideButton(tr("Entra"), enabled = typed.isNotBlank()) { onJoin(typed, listens) }
        WideButton(tr("Non ora"), filled = false, onClick = onDismiss)
    }
    Text(
        (if (inRoom) tr("Se entri, esci dalla stanza in cui sei ora.") else tr("Se entri, la musica che stai ascoltando lascia il posto a quella della stanza.")) +
            " " + tr("Gli altri vedono il nome che scrivi e i brani che aggiungi."),
        color = palette.secondary, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
    )
}

// MARK: Adding songs

/** "Aggiungi brani": songs like the one playing, or those found by searching, each added with a click. */
@Composable
fun AddSongs(
    playing: Track?, onAdd: (Track) -> Unit,
    similar: suspend (Track) -> List<Track> = { InnerTube.radio(it.videoId).drop(1) }, search: suspend (String) -> List<Track> = InnerTube::searchSongs,
) {
    val palette = LocalPalette.current
    var text by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<Result<List<Track>>?>(null) }
    val added = remember { mutableStateSetOf<String>() }
    val query = text.trim()
    // (The song that plays at the start: a new list for each one would take the songs away from under the pointer.)
    val seed = remember { playing }
    LaunchedEffect(query) {
        found = null
        if (query.isNotEmpty()) delay(350) else if (seed == null) return@LaunchedEffect
        found = try {
            Result.success(if (query.isEmpty()) similar(seed!!) else search(query))
        } catch (gone: CancellationException) {
            throw gone
        } catch (failed: Exception) {
            Result.failure(failed)
        }
    }
    BoxTitle(tr("Aggiungi brani"))
    OutlinedTextField(text, { text = it.take(100) }, placeholder = { Text(tr("Cerca su YouTube Music")) }, singleLine = true, shape = CircleShape,
        leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.fillMaxWidth().typing())
    Box(Modifier.fillMaxWidth().height(400.dp)) {
        val songs = found?.getOrNull()
        when {
            found == null && (query.isNotEmpty() || seed != null) -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(26.dp), color = palette.accent, strokeWidth = 2.dp)
            found?.isFailure == true -> Text(tr("Connessione non riuscita. Controlla la rete e riprova."), color = palette.secondary, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
            songs != null -> LazyColumn(Modifier.fillMaxWidth()) {
                if (query.isEmpty()) item {
                    Text(tr("Simili a quello che ascoltate"), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp).semantics { heading() })
                }
                itemsIndexed(songs, key = { at, track -> "$at ${track.videoId}" }) { _, track ->
                    val done = track.videoId in added
                    Hoverable { hovered ->
                        Row(
                            Modifier.fillMaxWidth().clip(styleShape(6.dp, 12.dp)).background(if (hovered) palette.text.copy(alpha = 0.08f) else Color.Transparent).clickable {
                                added += track.videoId
                                onAdd(track)
                            }.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RemoteImage(track.resized(120), Modifier.size(44.dp), coverShape(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(track.title, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(if (done) Icons.Rounded.Check else Icons.Rounded.Add, if (done) tr("Aggiunto alla coda") else tr("Aggiungi in coda"), Modifier.padding(end = 6.dp).size(24.dp), tint = palette.accent)
                        }
                    }
                }
            }
        }
    }
}
