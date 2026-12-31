package com.onda.seaglass.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.BuildConfig
import com.onda.seaglass.account.Account
import com.onda.seaglass.account.PremiumFeature
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.recognition.Microphone
import com.onda.seaglass.recognition.MusicRecognizer
import com.onda.seaglass.recognition.MusicRecognizer.Phase
import com.onda.seaglass.recognition.RecognitionApi
import com.onda.seaglass.recognition.RecognizedList
import com.onda.seaglass.recognition.RecognizedSong
import com.onda.seaglass.recognition.RecognizedSongs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The app's one recogniser: turning the phone doesn't lose what it is doing. */
private val recognizer = MusicRecognizer(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), Microphone::record) { fingerprint, milliseconds ->
    RecognitionApi.recognize(fingerprint, milliseconds, BuildConfig.VERSION_NAME)?.also(RecognizedSongs::add)
}

private fun mayListen(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** The way in, beside the titles of the Home and the search, as on the iPhone (Premium). */
@Composable
internal fun RecognizeButton(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val description = tr("Riconosci un brano")
    val flat = LocalStyle.current.isFlat
    Box(
        (if (flat) modifier.requiredSize(44.dp).clip(CircleShape) else modifier.requiredSize(44.dp).pageGlass())
            .clickable { Account.withPremium(PremiumFeature.RECOGNITION) { app.open("recognize") } }.semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Hearing, null, Modifier.size(24.dp), tint = Ink) }
}

/**
 * "Riconosci un brano", as on the iPhone: the microphone listens for ten seconds after a tap, and stops when
 * the page closes or the app leaves the screen. What Seaglass plays is paused first, and stays paused.
 */
@Composable
fun RecognitionScreen() {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val app = LocalApp.current
    val phase by recognizer.phase.collectAsStateWithLifecycle()
    val level by recognizer.level.collectAsStateWithLifecycle()
    var refused by remember { mutableStateOf(false) }
    /** The song shown was picked from the list. */
    var fromList by remember { mutableStateOf(false) }
    fun listen() {
        refused = false
        fromList = false
        PlayerController.pause()
        recognizer.listen()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            listen()
        } else {
            refused = true
            recognizer.refused()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (activity?.isChangingConfigurations != true) recognizer.stop() }
    DisposableEffect(Unit) { onDispose { if (activity?.isChangingConfigurations != true) recognizer.reset() } }
    // The song on YouTube Music, looked up as soon as it's known what it is.
    val song = (phase as? Phase.Found)?.song
    val found by produceState<Result<Track?>?>(null, song) {
        value = null
        if (song != null) {
            value = try {
                Result.success(PlaylistImport.bestMatch(PlaylistImport.Row(song.title, listOf(song.artist), song.album)))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }
    }
    // From a song of the list, back is the list.
    val recognized by RecognizedSongs.list.collectAsStateWithLifecycle()
    BackHandler(fromList && song != null) { recognizer.reset() }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = LocalBottomPadding.current
    val title = tr("Riconosci un brano")
    val materialIdle = LocalStyle.current == InterfaceStyle.ONDA && phase == Phase.Idle
    BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        val idleInset = ((maxHeight - bottom) / 2 - top - 152.dp).coerceAtLeast(0.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = top + 52.dp, bottom = bottom),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (materialIdle) Spacer(Modifier.height(idleInset)) else ScreenTitle(title)
            RecognitionPage(
                phase, { level }, found, refused,
                onListen = { if (mayListen(context)) listen() else permission.launch(Manifest.permission.RECORD_AUDIO) },
                onStop = recognizer::stop,
                onSettings = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
                },
                onPlay = { PlayerController.playRadio(it); app.openPlayer() },
                onMore = { app.showMenu(it) },
            )
            if (phase == Phase.Idle && recognized.entries.isNotEmpty()) {
                RecognizedSongsList(recognized, { fromList = true; recognizer.show(it) }, RecognizedSongs::remove, RecognizedSongs::clear)
            }
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

/** The page for each [phase]. [found]: the song on YouTube Music, null while it's looked up. */
@Composable
internal fun ColumnScope.RecognitionPage(
    phase: Phase, level: () -> Float, found: Result<Track?>?, refused: Boolean,
    onListen: () -> Unit, onStop: () -> Unit, onSettings: () -> Unit, onPlay: (Track) -> Unit, onMore: (Track) -> Unit,
) {
    val material = LocalStyle.current == InterfaceStyle.ONDA
    Column(
        Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (phase) {
            Phase.Idle -> {
                Orb(false, false, level, tr("Ascolta e riconosci"), onListen)
                if (material) {
                    TextButton(onClick = onListen) {
                        Text(tr("Ascolta e riconosci"), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Words(tr("Avvicina il dispositivo alla musica, poi tocca il pulsante."))
                } else {
                    Words(tr("Avvicina il dispositivo alla musica, poi tocca il pulsante."))
                    PillButton(tr("Ascolta e riconosci"), Icons.Rounded.Hearing, filled = true, onClick = onListen)
                }
                Disclosure()
            }
            Phase.Listening -> {
                Orb(true, false, level, tr("Interrompi"), onStop)
                Heading(tr("In ascolto…"))
                Words(tr("Tieni il dispositivo vicino alla musica."))
                PillButton(tr("Interrompi"), Icons.Rounded.Stop, onClick = onStop)
                Disclosure()
            }
            Phase.Matching -> {
                Orb(false, true, level, tr("Interrompi"), onStop)
                Heading(tr("Riconoscimento in corso…"))
                Words(tr("Stiamo cercando il brano."))
                PillButton(tr("Interrompi"), Icons.Rounded.Stop, onClick = onStop)
                Disclosure()
            }
            Phase.NoMatch, is Phase.Failed -> {
                Box(Modifier.padding(top = 24.dp).size(120.dp).clip(CircleShape).background(Ink.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Hearing, null, Modifier.size(52.dp), tint = Ink.copy(alpha = 0.5f))
                }
                Heading(tr(if (phase is Phase.Failed) "Riconoscimento non riuscito" else "Nessun brano riconosciuto"))
                Words(if (phase is Phase.Failed) phase.message else tr("Prova ad avvicinarti alla musica e ripeti l'ascolto."))
                if (refused) PillButton(tr("Apri impostazioni microfono"), Icons.Rounded.Settings, onClick = onSettings)
                PillButton(tr("Riprova"), Icons.Rounded.Refresh, filled = true, onClick = onListen)
                Disclosure()
            }
            is Phase.Found -> Found(phase.song, found, onListen, onPlay, onMore)
        }
    }
}

/** "Brani riconosciuti": a tap opens the song's page again. */
@Composable
internal fun RecognizedSongsList(list: RecognizedList, onOpen: (RecognizedSong) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit) {
    var clearing by remember { mutableStateOf(false) }
    val dates = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(L10n.locale).withZone(ZoneId.systemDefault()) }
    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Brani riconosciuti"), Modifier.weight(1f).semantics { heading() }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            TextButton({ clearing = true }) { Text(tr("Cancella l'elenco"), color = LocalAccent.current) }
        }
        list.entries.forEach { entry ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { onOpen(entry.song) }.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(entry.song.artwork, Modifier.size(48.dp), RoundedCornerShape(8.dp))
                    Column {
                        Text(entry.song.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.song.artist, fontSize = 14.sp, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(dates.format(Instant.ofEpochMilli(entry.date)), fontSize = 12.sp, color = Secondary, maxLines = 1)
                    }
                }
                val description = tr("Rimuovi")
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { onRemove(entry.id) }.semantics { contentDescription = description },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, null, Modifier.size(18.dp), tint = Secondary) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text(tr("Cancellare l'elenco dei brani riconosciuti?")) },
            confirmButton = { TextButton({ clearing = false; onClear() }) { Text(tr("Cancella l'elenco")) } },
            dismissButton = { TextButton({ clearing = false }) { Text(tr("Annulla")) } },
        )
    }
}

@Composable
private fun Found(song: RecognizedSong, found: Result<Track?>?, onListen: () -> Unit, onPlay: (Track) -> Unit, onMore: (Track) -> Unit) {
    val track = found?.getOrNull()
    Artwork(song.artwork ?: track?.largeArtwork, Modifier.padding(top = 8.dp).size(220.dp), RoundedCornerShape(24.dp))
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(song.title, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(song.artist, fontSize = 17.sp, color = Ink.copy(alpha = 0.75f), textAlign = TextAlign.Center)
        song.album?.let { Text(it, fontSize = 15.sp, color = Secondary, textAlign = TextAlign.Center) }
    }
    when {
        found == null -> CircularProgressIndicator(Modifier.size(28.dp), color = LocalAccent.current, strokeWidth = 2.5.dp)
        track == null -> Words(tr(if (found.isFailure) "Connessione non riuscita. Controlla la rete e riprova." else "Il brano non è su YouTube Music."))
        else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(tr("Riproduci"), Icons.Rounded.PlayArrow, Modifier.weight(1f), filled = true) { onPlay(track) }
            PillButton(tr("Altro"), Icons.Rounded.MoreHoriz, Modifier.weight(1f)) { onMore(track) }
        }
    }
    val about = listOfNotNull(song.released?.let { tr("Uscita") to it }, song.label?.let { tr("Etichetta") to it }, song.genre?.let { tr("Genere") to it })
    if (about.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(groupColor())) {
            about.forEachIndexed { index, (name, value) ->
                if (index > 0) Divider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(name, fontSize = 15.sp, color = Secondary)
                    Text(value, Modifier.weight(1f), fontSize = 15.sp, textAlign = TextAlign.End)
                }
            }
        }
    }
    PillButton(tr("Riconosci un altro brano"), Icons.Rounded.Hearing, onClick = onListen)
    Spacer(Modifier.height(16.dp))
}

/** The button in the middle: its rings follow the sound while it listens, and turn slowly while it waits for the answer. */
@Composable
private fun Orb(listening: Boolean, waiting: Boolean, level: () -> Float, description: String, onClick: () -> Unit) {
    val loud by animateFloatAsState(if (listening) level() else 0f, tween(140, easing = LinearEasing), label = "loud")
    val breath = if (waiting) {
        rememberInfiniteTransition(label = "waiting").animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "breath")
    } else {
        null
    }
    if (LocalStyle.current == InterfaceStyle.ONDA) {
        val colors = MaterialTheme.colorScheme
        Box(Modifier.size(208.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(192.dp).graphicsLayer {
                    val scale = 1f + 0.06f * (loud + (breath?.value ?: 0f) * 0.4f).coerceAtMost(1f)
                    scaleX = scale
                    scaleY = scale
                }.clip(CircleShape).background(colors.primaryContainer),
            )
            Box(
                Modifier.size(128.dp).clip(CircleShape).background(colors.primary)
                    .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                if (waiting) {
                    CircularProgressIndicator(Modifier.size(36.dp), color = colors.onPrimary, strokeWidth = 3.dp)
                } else {
                    Icon(Icons.Rounded.Mic, null, Modifier.size(36.dp), tint = colors.onPrimary)
                }
            }
        }
        return
    }
    val accent = LocalAccent.current
    Box(Modifier.padding(vertical = 12.dp).size(230.dp), contentAlignment = Alignment.Center) {
        listOf(1f, 0.6f).forEachIndexed { index, reach ->
            Box(
                Modifier
                    .size(150.dp)
                    .graphicsLayer {
                        val size = 1f + (0.12f + 0.42f * (loud + (breath?.value ?: 0f) * 0.4f).coerceAtMost(1f)) * reach
                        scaleX = size
                        scaleY = size
                    }
                    .clip(CircleShape)
                    .background(accent.copy(alpha = if (index == 0) 0.14f else 0.24f)),
            )
        }
        Box(
            Modifier
                .size(150.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(mix(accent, androidx.compose.ui.graphics.Color.White, 0.2f), accent)))
                .clickable(onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Hearing, null, Modifier.size(64.dp), tint = LocalPalette.current.onAccent) }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

@Composable
private fun Words(text: String) = Text(text, fontSize = 16.sp, lineHeight = 22.sp, color = Secondary, textAlign = TextAlign.Center)

/** What the microphone is for, on every page that can open it. */
@Composable
private fun Disclosure() = Text(
    tr("Il microfono si attiva solo durante il riconoscimento. A Shazam viene inviata un’impronta audio, non la registrazione.") + "\n" +
        tr("L’ascolto si interrompe automaticamente dopo pochi secondi."),
    Modifier.padding(top = 8.dp, bottom = 16.dp), fontSize = 13.sp, lineHeight = 18.sp, color = Secondary, textAlign = TextAlign.Center,
)
