package com.onda.seaglass.ui

import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.spotify.SpotifyImport
import com.onda.seaglass.spotify.SpotifyPlaylist
import com.onda.seaglass.spotify.SpotifyPlaylists
import com.onda.seaglass.spotify.SpotifySession
import com.onda.seaglass.spotify.SpotifySync

/**
 * "Importa dal tuo account Spotify", as on the iPhone: sign in on Spotify's own page (the first time), tick the
 * playlists, and each becomes a Seaglass playlist of the songs found on YouTube Music. Over the whole app, so
 * that Spotify's page has all the room there is. [onClose] also leaves the import (see AppRoot): closed while
 * songs are being looked up, it goes on ([SpotifyImport.leave]) and this screen shows it again when it's opened.
 */
@Composable
fun SpotifyImportScreen(onClose: () -> Unit) {
    val app = LocalApp.current
    val context = LocalContext.current
    val step by SpotifyImport.step.collectAsStateWithLifecycle()
    val page by SpotifySession.view.collectAsStateWithLifecycle()
    val login by SpotifySession.showsLogin.collectAsStateWithLifecycle()

    BackHandler {
        // Spotify's sign-in has steps of its own (the email, then a code).
        val web = page
        if (login && web != null && web.canGoBack()) web.goBack() else onClose()
    }
    LaunchedEffect(Unit) { SpotifyImport.start(context) }

    // A long list takes minutes, and Android puts an app aside soon after the screen goes off.
    val window = LocalView.current
    val working = step is SpotifyImport.Step.Importing
    DisposableEffect(window, working) {
        window.keepScreenOn = working
        onDispose { window.keepScreenOn = false }
    }

    val title = tr("Account Spotify")
    Column(
        Modifier
            .fillMaxSize()
            .background(Background)
            // The pages under it take no taps.
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .semantics { paneTitle = title },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, tr("Chiudi"), tint = Ink) }
            Text(
                title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, color = Ink, fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            // With the error too: a sign-in that has expired can only be done again.
            if (step is SpotifyImport.Step.Choosing || (step is SpotifyImport.Step.Failed && SpotifySession.isSignedIn)) {
                TextButton(onClick = { SpotifyImport.signOut(context) }) { Text(tr("Esci da Spotify"), color = Destructive) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // Under the cover the whole time, as on the iPhone: Spotify's sign-in at first, and the player that
            // answers the queries afterwards.
            page?.let { web ->
                val shown = if (login) Modifier else Modifier.clearAndSetSemantics {}
                key(web) {
                    AndroidView(
                        factory = { FrameLayout(it) }, modifier = Modifier.fillMaxSize().then(shown),
                        onRelease = SpotifySession::release, update = SpotifySession::show,
                    )
                }
            }
            if (!login) {
                Column(
                    Modifier.fillMaxSize().background(Background).clickable(remember { MutableInteractionSource() }, indication = null) {},
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (val now = step) {
                        SpotifyImport.Step.Idle -> {}
                        is SpotifyImport.Step.Connecting -> Working(now.status)
                        is SpotifyImport.Step.Choosing -> Choice(now.playlists) { SpotifyImport.import(context, it) }
                        is SpotifyImport.Step.Importing -> Working(now.status, page == null, onStop = SpotifyImport::stop)
                        is SpotifyImport.Step.Failed -> Message(now.message) {
                            ActionButton(tr("Riprova")) { SpotifyImport.retry(context) }
                        }
                        is SpotifyImport.Step.Done -> Results(now.report) { only ->
                            onClose()
                            only?.let { app.open("local/$it") }
                        }
                    }
                }
            }
        }
        if (login) {
            Text(
                tr("Seaglass non vede la tua password: l'accesso avviene nella pagina di Spotify. L'accesso con Google potrebbe non funzionare qui: usa email e password."),
                color = Secondary, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 560.dp).padding(horizontal = 20.dp).padding(top = 10.dp),
            )
            Text(
                tr("Entri in Spotify con Google, Apple o Facebook? Crea una password su spotify.com con «Password dimenticata», usando l'email di quell'account, poi torna qui."),
                color = Secondary, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 560.dp).padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 10.dp),
            )
        }
    }
}

@Composable
private fun ActionButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Box(
        modifier.heightIn(min = 50.dp).clip(CircleShape).background(if (enabled) accent else Faint)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) LocalPalette.current.onAccent else Secondary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun ColumnScope.Message(text: String, action: @Composable () -> Unit) {
    Spacer(Modifier.weight(1f))
    Text(text, color = Secondary, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 480.dp).padding(horizontal = 28.dp))
    Spacer(Modifier.size(20.dp))
    action()
    Spacer(Modifier.weight(1f))
}

/** [mayLeave]: the songs are being looked up, which goes on with this screen closed. */
@Composable
private fun ColumnScope.Working(status: String, mayLeave: Boolean = false, onStop: (() -> Unit)? = null) {
    Spacer(Modifier.weight(1f))
    CircularProgressIndicator(Modifier.size(30.dp), color = LocalAccent.current, strokeWidth = 3.dp)
    Text(
        status, color = Ink, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 480.dp).padding(horizontal = 28.dp).padding(top = 18.dp),
    )
    if (mayLeave) {
        Text(
            tr("Puoi chiudere questa pagina: l'importazione continua finché Seaglass resta aperta."), color = Secondary, fontSize = 13.sp, lineHeight = 18.sp,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 480.dp).padding(horizontal = 28.dp).padding(top = 12.dp),
        )
    }
    onStop?.let { TextButton(onClick = it, modifier = Modifier.padding(top = 12.dp)) { Text(tr("Annulla"), color = LocalAccent.current) } }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun ColumnScope.Choice(playlists: List<SpotifyPlaylist>, onImport: (List<SpotifyPlaylist>) -> Unit) {
    // Saved: a rotation keeps the ticks.
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val accent = LocalAccent.current
    LazyColumn(Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth()) {
        item {
            Text(
                tr("Scegli le playlist da copiare in Seaglass. Ogni brano viene cercato su YouTube Music."), color = Secondary, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            val inSync by Prefs.spotifyKeepInSync.flow.collectAsStateWithLifecycle()
            Row(
                Modifier.fillMaxWidth().toggleable(inSync, role = Role.Switch) { Prefs.spotifyKeepInSync.set(it) }.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(tr("Tieni sincronizzate con Spotify"), color = Ink, fontSize = 15.sp)
                    Text(tr("Quando apri Seaglass (al massimo ogni 6 ore, o con «Sincronizza ora» sulla playlist), i brani aggiunti su Spotify vengono aggiunti anche qui e quelli tolti su Spotify vengono tolti. Le modifiche fatte in Seaglass restano; su Spotify non viene cambiato niente."), color = Secondary, fontSize = 12.sp, lineHeight = 16.sp)
                }
                Switch(inSync, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = accent))
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Playlist"), Modifier.weight(1f), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                val all = selected.size == playlists.size
                TextButton(onClick = { selected = if (all) emptyList() else playlists.map { it.uri } }) { Text(tr(if (all) "Nessuno" else "Tutti"), color = accent) }
            }
        }
        items(playlists, key = { it.uri }) { playlist ->
            val checked = playlist.uri in selected
            Row(
                Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) { selected = if (it) selected + playlist.uri else selected - playlist.uri }
                    .padding(horizontal = 20.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(playlist.imageUrl, Modifier.size(48.dp), RoundedCornerShape(coverCorner(6.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(playlist.name, color = Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    playlist.owner?.let { Text(it, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (Prefs.spotifyKeepInSync.value) SpotifySync.hint(playlist)?.let { Text(it, color = accent, fontSize = 12.sp, lineHeight = 16.sp) }
                }
                Checkbox(checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = accent))
            }
        }
    }
    ActionButton(
        tr("Importa la selezione (%lld)", selected.size), Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        enabled = selected.isNotEmpty(),
    ) { onImport(playlists.filter { it.uri in selected }) }
}

/** The playlists made, each with its summary a tap away; with only one, its summary straight away. [onDone] gets that one's id, to open it. */
@Composable
private fun ColumnScope.Results(report: SpotifyPlaylists.Report, onDone: (String?) -> Unit) {
    val imports = report.imports
    val alone = report.imports.size == 1 && report.empty.isEmpty() && report.failed.isEmpty()
    var open by rememberSaveable { mutableStateOf(if (alone) 0 else null) }
    LazyColumn(Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth()) {
        item {
            Text(tr("Importato da Spotify"), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
        itemsIndexed(imports) { index, outcome ->
            Row(
                Modifier.fillMaxWidth().clickable { open = index }.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistArtwork(outcome.entries.mapNotNull { it.match?.takeIf { _ -> it.inPlaylist } }, Modifier.size(48.dp).clip(RoundedCornerShape(coverCorner(6.dp))), corner = 0.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(outcome.playlist.name, color = Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("%lld brani", outcome.found), color = Secondary, fontSize = 12.sp)
                    if (outcome.toCheck > 0) Text(tr("Da controllare") + ": " + outcome.toCheck, color = LocalAccent.current, fontSize = 12.sp)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Secondary)
            }
        }
        items(report.empty.map { it to tr("La playlist è vuota.") } + report.failed) { (name, why) ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(name, color = Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(why, color = Secondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
    }
    ActionButton(tr("Fine"), Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) { onDone(null) }
    open?.let { index ->
        val outcome = imports.getOrNull(index) ?: return@let
        ImportSummaryDialog(outcome, onChange = { SpotifyImport.changed(index, it) }) {
            if (alone) onDone(outcome.playlist.id) else open = null
        }
    }
}
