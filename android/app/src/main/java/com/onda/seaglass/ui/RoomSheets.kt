package com.onda.seaglass.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.model.Track
import com.onda.seaglass.room.RoomGlimpse
import com.onda.seaglass.room.RoomInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** The sheets of "Ascolta insieme" rise over the page to their whole height. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoomSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val surface = if (LocalStyle.current == InterfaceStyle.ONDA) MaterialTheme.colorScheme.surface else DialogColor.copy(alpha = 0.97f)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = surface,
    ) { content() }
}

@Composable
private fun SheetColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 24.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

/** A group of lines in a sheet, seen in every look. */
private val Card: Color @Composable get() = Ink.copy(alpha = 0.07f)

@Composable
private fun SheetTitle(text: String) = Text(
    text, Modifier.fillMaxWidth().semantics { heading() }, color = Ink, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
)

// MARK: Inviting

/** The three ways into the room: its link, the devices nearby and the code to point a phone at. */
@Composable
internal fun InviteContent(info: RoomInfo, link: String, onShare: () -> Unit, nearby: NearbyPart) = SheetColumn {
    SheetTitle(tr("Invita nella stanza"))
    BigButton(tr("Condividi link"), icon = Icons.Rounded.Share, onClick = onShare)
    // (Only whoever holds the room is found by the others.)
    if (info.holds) {
        NearbySwitch(nearby, tr("Chi è vicino e ha quest'opzione accesa riceve l'invito quando apre Seaglass. Su iPhone e iPad la stanza si trova solo finché Seaglass è sullo schermo."))
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Codice QR"), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(tr("Fai inquadrare questo codice con la fotocamera del telefono."), color = Secondary, fontSize = 13.sp, lineHeight = 17.sp)
            SelectionContainer { Text(info.code, Modifier.padding(top = 6.dp), color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp) }
        }
        QrCode(link, 132.dp)
    }
}

/** A code for a phone's camera: always dark on white, whatever the look, with the white margin cameras need. */
@Composable
internal fun QrCode(text: String, size: Dp) {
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

/** This device, or only that of who holds the room: with both in the same place the music would be heard twice. */
@Composable
internal fun WhereToListen(listens: Boolean, host: String, onChoose: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)) {
        WhereRow(Icons.AutoMirrored.Rounded.VolumeUp, whereHeard(true, host), tr("La musica si sente qui, insieme agli altri."), listens) { onChoose(true) }
        WhereRow(Icons.Rounded.SpeakerGroup, whereHeard(false, host), tr("Questo resta in silenzio: vedi la coda e scegli i brani."), !listens) { onChoose(false) }
    }
}

@Composable
private fun WhereRow(icon: ImageVector, title: String, note: String, chosen: Boolean, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {
            role = Role.RadioButton
            selected = chosen
        },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (chosen) accent else Secondary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(note, color = Secondary, fontSize = 13.sp, lineHeight = 17.sp)
        }
        if (chosen) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = LocalPalette.current.onAccent)
            }
        } else {
            Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(24.dp), tint = Secondary)
        }
    }
}

/** From the line under the room's title. */
@Composable
internal fun DeviceContent(info: RoomInfo, onChoose: (Boolean) -> Unit) = SheetColumn {
    SheetTitle(tr("Dove vuoi ascoltare?"))
    WhereToListen(info.listens, info.hostName, onChoose)
}

// MARK: Who's there

@Composable
internal fun PeopleContent(info: RoomInfo) = SheetColumn {
    SheetTitle(tr("Chi c'è nella stanza"))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).padding(horizontal = 16.dp, vertical = 6.dp)) {
        // Who holds it first, then as they came.
        info.people.sortedBy { it.id != info.host }.forEach { person ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Face(person.name, faceColor(person.id), 38.dp, here = person.here)
                Column(Modifier.weight(1f)) {
                    Text(
                        person.name + if (person.id == info.me) " · " + tr("tu") else "", color = if (person.here) Ink else Secondary,
                        fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val note = when {
                        !person.here -> tr("Si sta ricollegando…")
                        person.id == info.host -> tr("Tiene la stanza")
                        !person.listens -> tr("Ascolta dal dispositivo di %@", info.hostName)
                        else -> null
                    }
                    if (note != null) Text(note, color = Secondary, fontSize = 13.sp, lineHeight = 17.sp)
                }
            }
        }
    }
}

/** The holder goes: the others keep the room, or it closes for everyone. */
@Composable
internal fun LeaveContent(onLeave: () -> Unit, onClose: () -> Unit) = SheetColumn {
    SheetTitle(tr("Esci dalla stanza"))
    BigButton(tr("Esci e lascia la stanza agli altri"), onClick = onLeave)
    BigButton(tr("Chiudi la stanza per tutti"), filled = false, tint = Destructive, onClick = onClose)
}

// MARK: Coming in

/**
 * A room found nearby, or whose link was opened: whose it is, where to listen, and the question whether to join.
 * Nothing is joined by itself. [glimpse]: null while it's being looked up.
 */
@Composable
internal fun JoinContent(
    code: String, glimpse: Result<RoomGlimpse?>?, nearby: Boolean, name: String, inRoom: Boolean, onJoin: (name: String, listens: Boolean) -> Unit, onDismiss: () -> Unit,
) = SheetColumn {
    val room = glimpse?.getOrNull()
    if (room == null || room.full) {
        SheetTitle(tr("Ascolta insieme"))
        Text(
            when {
                glimpse == null -> tr("Cerco la stanza %@…", code)
                glimpse.isFailure -> tr("Connessione non riuscita. Controlla la rete e riprova.")
                room == null -> tr("Questa stanza non c'è più: chiedi un nuovo link.")
                else -> tr("Questa stanza è al completo.")
            },
            color = Secondary, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center,
        )
        if (glimpse == null) CircularProgressIndicator(Modifier.padding(8.dp).size(24.dp), color = LocalAccent.current, strokeWidth = 2.dp)
        BigButton(tr("Chiudi"), filled = false, onClick = onDismiss)
        return@SheetColumn
    }
    // Next to the holder's device this one would only double the music; from far away it's the only one heard.
    var listens by rememberSaveable { mutableStateOf(!nearby) }
    var typed by rememberSaveable { mutableStateOf(name) }
    var typing by rememberSaveable { mutableStateOf(name.isBlank()) }
    Row(horizontalArrangement = Arrangement.spacedBy((-14).dp), verticalAlignment = Alignment.CenterVertically) {
        Face(room.host, faceColor(1), 64.dp)
        if (room.people > 1) {
            Box(Modifier.size(64.dp).border(2.dp, DialogColor, CircleShape).padding(2.dp).clip(CircleShape).background(LocalAccent.current), contentAlignment = Alignment.Center) {
                Text("+${room.people - 1}", color = LocalPalette.current.onAccent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    SheetTitle(if (room.host.isEmpty()) tr("Vuoi entrare nella stanza %@?", code) else tr("Vuoi entrare nella stanza di %@?", room.host))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Dove vuoi ascoltare?"), Modifier.semantics { heading() }, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        WhereToListen(listens, room.host.ifEmpty { code }) { listens = it }
    }
    if (typing) {
        NameField(typed) { typed = it }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Entri come %@", typed), Modifier.weight(1f, fill = false), color = Secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                tr("Cambia"), Modifier.clip(CircleShape).clickable { typing = true }.padding(horizontal = 10.dp, vertical = 8.dp),
                color = LocalAccent.current, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton(tr("Entra"), enabled = typed.isNotBlank()) { onJoin(typed, listens) }
        BigButton(tr("Non ora"), filled = false, onClick = onDismiss)
    }
    Text(
        (if (inRoom) tr("Se entri, esci dalla stanza in cui sei ora.") else tr("Se entri, la musica che stai ascoltando lascia il posto a quella della stanza.")) +
            " " + tr("Gli altri vedono il nome che scrivi e i brani che aggiungi."),
        color = Secondary, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center,
    )
}

// MARK: Adding songs

/** "Aggiungi brani": songs like the one playing, or those found by searching, each added with a tap. */
@Composable
internal fun AddSongs(
    playing: Track?, onAdd: (Track) -> Unit,
    similar: suspend (Track) -> List<Track> = { InnerTube.radio(it.videoId).drop(1) }, search: suspend (String) -> List<Track> = InnerTube::searchSongs,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<Result<List<Track>>?>(null) }
    val added = remember { mutableStateSetOf<String>() }
    val focus = LocalFocusManager.current
    val query = text.trim()
    // (The song that plays at the start: a new list for each one would take the songs away from under the finger.)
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
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SheetTitle(tr("Aggiungi brani"))
        OutlinedTextField(
            text, { text = it.take(100) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), placeholder = { Text(tr("Cerca su YouTube Music")) }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        val songs = found?.getOrNull()
        when {
            found == null && (query.isNotEmpty() || seed != null) -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp), color = LocalAccent.current, strokeWidth = 2.dp)
            }
            found?.isFailure == true -> Text(tr("Connessione non riuscita. Controlla la rete e riprova."), Modifier.padding(24.dp), color = Secondary, fontSize = 15.sp)
            songs != null -> LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (query.isEmpty()) item {
                    Text(tr("Simili a quello che ascoltate"), Modifier.padding(horizontal = 20.dp, vertical = 6.dp).semantics { heading() }, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                itemsIndexed(songs, key = { at, track -> "$at ${track.videoId}" }) { _, track ->
                    val done = track.videoId in added
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            added += track.videoId
                            onAdd(track)
                        }.padding(horizontal = 20.dp, vertical = 7.dp).semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Artwork(track.mediumArtwork, Modifier.size(46.dp), RoundedCornerShape(coverCorner(8.dp)))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, color = Secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(
                            if (done) Icons.Rounded.Check else Icons.Rounded.Add, if (done) tr("Aggiunto alla coda") else tr("Aggiungi in coda"),
                            Modifier.size(26.dp), tint = LocalAccent.current,
                        )
                    }
                }
            }
        }
    }
}
