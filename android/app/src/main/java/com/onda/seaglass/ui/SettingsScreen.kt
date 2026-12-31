package com.onda.seaglass.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.onda.seaglass.data.LastFM
import com.onda.seaglass.data.SelfUpdate
import com.onda.seaglass.data.SettingsSearch
import com.onda.seaglass.playback.SoundSettings
import com.onda.seaglass.playback.HeadphoneProfile
import com.onda.seaglass.playback.CarSeat
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.BuildConfig
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Accent
import com.onda.seaglass.data.AppearanceMode
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.AudioQuality
import com.onda.seaglass.data.AudioSupport
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.ListenBrainz
import com.onda.seaglass.data.LyricsTranslator
import com.onda.seaglass.data.PartyMode
import com.onda.seaglass.data.PartyPhase
import com.onda.seaglass.data.PartyStatus
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.SongTransition
import com.onda.seaglass.data.Updates
import com.onda.seaglass.playback.BitPerfect
import com.onda.seaglass.playback.PartySession
import com.onda.seaglass.room.ListenTogether
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Settings: a short list of topics, each with its own page, laid out as the iPhone app's. */
@Composable
fun SettingsScreen() {
    val app = LocalApp.current
    val context = LocalContext.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val language = L10n.locale.getDisplayLanguage(L10n.locale).replaceFirstChar { it.titlecase(L10n.locale) }
    // Each topic shows how it's set, as on the iPhone.
    val wifi by Prefs.wifiQuality.flow.collectAsStateWithLifecycle()
    val transition by Prefs.transition.flow.collectAsStateWithLifecycle()
    val accent by Prefs.accent.collectAsStateWithLifecycle()
    val style by Prefs.interfaceStyle.flow.collectAsStateWithLifecycle()
    val premiumEnabled by com.onda.seaglass.account.Account.premiumEnabled.collectAsStateWithLifecycle()
    val signedIn by com.onda.seaglass.account.Account.signedIn.collectAsStateWithLifecycle()
    val details by com.onda.seaglass.account.Account.details.collectAsStateWithLifecycle()
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    val unlocked = remember(premiumEnabled, signedIn, details) { com.onda.seaglass.account.Account.unlocks() }
    val bytes = remember(downloads) { Formatter.formatShortFileSize(context, Downloads.bytes) }
    val lastfm by com.onda.seaglass.data.LastFM.username.collectAsStateWithLifecycle()
    val listenBrainz by ListenBrainz.username.collectAsStateWithLifecycle()
    val room by ListenTogether.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    // AutoMix without Premium plays as crossfade, and says so.
    val party by Prefs.partyOn.flow.collectAsStateWithLifecycle()
    val shownTransition = SongTransition.playing(transition, unlocked, party)
    // In the flat styles the settings open from the profile menu, over a tab, with a way back.
    val pushed = style.isFlat
    val material = style == InterfaceStyle.ONDA
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val side = readableInset(maxWidth)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = side, end = side, top = top + (if (material) 72.dp else if (pushed) 52.dp else 0.dp), bottom = LocalBottomPadding.current),
        verticalArrangement = Arrangement.spacedBy(if (material) 12.dp else 18.dp),
    ) {
        if (!material) item { ScreenTitle(tr("Impostazioni")) }
        item { SettingsSearchField(query) { query = it } }
        if (query.isNotBlank()) {
            item { SettingsResults(query) }
            return@LazyColumn
        }
        item { AccountCard() }
        item {
            ListSection {
                SettingsRow(tr("Audio"), Icons.Rounded.GraphicEq, SystemColors.pink, short(wifi)) { app.open("settings/audio") }
                ListDivider(58.dp)
                SettingsRow(tr("Riproduzione"), Icons.Rounded.PlayArrow, SystemColors.orange, shownTransition.title) { app.open("settings/playback") }
                ListDivider(58.dp)
                SettingsRow(tr("Testi"), Icons.Rounded.FormatQuote, SystemColors.purple) { app.open("settings/lyrics") }
                ListDivider(58.dp)
                SettingsRow(tr("Ascolta insieme"), Icons.Rounded.Group, SystemColors.green, room.info?.code.orEmpty()) { app.openRoom() }
            }
        }
        item {
            ListSection {
                SettingsRow(tr("Aspetto"), Icons.Rounded.Brush, SystemColors.blue, if (style.isFlat) style.title else accent.title) { app.open("settings/appearance") }
                ListDivider(58.dp)
                SettingsRow(tr("Lingua"), Icons.Rounded.Language, SystemColors.teal, language) { openLanguageSettings(context) }
            }
        }
        item {
            ListSection {
                SettingsRow(tr("Last.fm"), Icons.Rounded.Sensors, SystemColors.red, lastfm ?: tr("Non connesso")) { app.open("settings/lastfm") }
                ListDivider(58.dp)
                SettingsRow("ListenBrainz", Icons.Rounded.Headphones, SystemColors.orange, listenBrainz ?: tr("Non connesso")) { app.open("settings/listenbrainz") }
                ListDivider(58.dp)
                SettingsRow(tr("Spazio"), Icons.Rounded.Storage, SystemColors.gray, bytes) {
                    app.open("settings/storage")
                }
                ListDivider(58.dp)
                SettingsRow(tr("Aggiornamenti"), Icons.Rounded.SystemUpdate, SystemColors.green) { app.open("settings/updates") }
            }
        }
        item {
            ListSection {
                SettingsRow(tr("Informazioni"), Icons.Rounded.Info, SystemColors.indigo, BuildConfig.VERSION_NAME) { app.open("settings/about") }
            }
        }
    }
    if (material) MaterialSettingsBar(tr("Impostazioni"), top)
    else if (pushed) GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

/** The settings, page by page, for the search. Tools/check_settings_search.py sees that none is missing. */
private fun settingsPlaces(): List<Triple<String, String, List<String>>> = listOf(
    Triple(
        "settings/audio", tr("Audio"),
        listOf(
            tr("Qualità"), tr("Wi-Fi"), tr("Rete cellulare"), tr("Download"), tr("Loudness dinamica"), tr("Crossfeed per cuffie"), tr("Correzione cuffie"),
            tr("Restauro alti"), tr("Modalità notte"), tr("Dolby quando disponibile"), tr("Volume uniforme"), tr("Livello del volume"), tr("Bit-perfect"),
            tr("Effetti audio del telefono"),
        ),
    ),
    Triple("equalizer", tr("Equalizzatore"), emptyList()),
    Triple("settings/headphones", tr("Modello cuffie"), emptyList()),
    Triple("settings/car", tr("Modalità auto"), listOf(tr("Posto di guida"), tr("Rumore della strada"))),
    Triple(
        "settings/playback", tr("Riproduzione"),
        listOf(
            tr("Transizioni"), tr("AutoMix"), tr("Dissolvenza incrociata"), tr("Durata della dissolvenza"), tr("Variazione di tempo"), tr("Durata del mix"),
            tr("Passaggio dei bassi"), tr("Segna il mix sulla barra"), tr("Radio automatica"), tr("Mischia persistente"), tr("Salta le compilation lunghe"),
            tr("Pausa quando il volume è a zero"), tr("Ferma la musica quando chiudi l'app"), tr("Vibrazione a tempo"), tr("Nuove uscite"),
            tr("Apri una stanza all'avvio"),
        ),
    ),
    Triple(
        "settings/party", tr("Modalità serata"),
        listOf(tr("Segui la serata"), tr("Adesso"), tr("Ricomincia da Aperitivo"), tr("Riordina la coda"), tr("Riordina ora")),
    ),
    Triple("settings/hidden-artists", tr("Artisti nascosti"), emptyList()),
    Triple(
        "settings/lyrics", tr("Testi"),
        listOf(
            tr("Anteprima nel player"), tr("Fonte dei testi"), tr("Testo in lettere latine"), tr("Scarica anche i testi"), tr("Traduci i testi"), tr("Traduci in"),
        ),
    ),
    Triple("settings/appearance", tr("Aspetto"), listOf(tr("Stile dell'interfaccia"), tr("Modalità"), tr("Colore del tema"), tr("Colori dalla copertina"))),
    Triple("settings/lastfm", tr("Last.fm"), listOf(tr("Scrobbling"))),
    Triple("settings/listenbrainz", "ListenBrainz", listOf(tr("Invia gli ascolti"))),
    Triple(
        "settings/storage", tr("Spazio"),
        listOf(
            tr("Brani scaricati"), tr("Spazio occupato"), tr("Salva i brani che ascolti"), tr("Cancella ricerche recenti"), tr("Cancella cronologia ascolti"),
        ),
    ),
    Triple("settings/updates", tr("Aggiornamenti"), listOf(tr("Nuove versioni"), tr("Cerca aggiornamenti"))),
    Triple("settings/about", tr("Informazioni"), listOf(tr("Versione"), tr("Codice sorgente su GitHub"), tr("Consiglia Seaglass"))),
)

@Composable
private fun SettingsSearchField(query: String, onChange: (String) -> Unit) {
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        query, onChange, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text(tr("Cerca nelle impostazioni"), maxLines = 1) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = CircleShape,
        trailingIcon = if (query.isEmpty()) null else ({ IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, tr("Svuota")) } }),
        colors = if (material) OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = colors.surfaceContainerHigh,
            unfocusedContainerColor = colors.surfaceContainerHigh,
        ) else OutlinedTextFieldDefaults.colors(),
    )
}

@Composable
private fun MaterialSettingsBar(title: String, top: androidx.compose.ui.unit.Dp) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = top)
            .height(60.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GlassBackButton()
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The settings that answer "Cerca nelle impostazioni", each opening the page it is on. */
@Composable
private fun SettingsResults(query: String) {
    val app = LocalApp.current
    val context = LocalContext.current
    val places = remember { settingsPlaces() }
    val found = remember(query) {
        val pages = places.flatMap { (route, page, settings) ->
            (listOf(page) + settings).filter { SettingsSearch.matches(query, listOf(it)) }
                .map { title -> Triple(title, page.takeIf { it != title }) { app.open(route) } }
        }
        val others = listOf(tr("Ascolta insieme") to { app.openRoom() }, tr("Lingua") to { openLanguageSettings(context) })
        others.filter { SettingsSearch.matches(query, listOf(it.first)) }.map { (title, open) -> Triple(title, null as String?, open) } + pages
    }
    if (found.isEmpty()) {
        Text(tr("Nessuna impostazione trovata"), Modifier.padding(horizontal = 20.dp), color = Secondary, fontSize = 16.sp)
        return
    }
    ListSection {
        found.forEachIndexed { index, (title, page, open) ->
            if (index > 0) ListDivider(16.dp)
            Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(title, fontSize = 17.sp)
                if (page != null) Text(page, color = Secondary, fontSize = 13.sp)
            }
        }
    }
}

private fun short(quality: AudioQuality) = quality.title.substringBefore(" · ")

private fun openLanguageSettings(context: android.content.Context) {
    // Android 13 and later choose the app's language in the system settings.
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
    } else {
        Intent(Settings.ACTION_LOCALE_SETTINGS)
    }
    runCatching { context.startActivity(intent) }
}

/** A settings page: its title, a back button, its groups. */
@Composable
fun SettingsPage(page: String) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val title = when (page) {
        "audio" -> tr("Audio")
        "playback" -> tr("Riproduzione")
        "party" -> tr("Modalità serata")
        "lyrics" -> tr("Testi")
        "appearance" -> tr("Aspetto")
        "storage" -> tr("Spazio")
        "updates" -> tr("Aggiornamenti")
        "headphones" -> tr("Modello cuffie")
        "car" -> tr("Modalità auto")
        "lastfm" -> tr("Last.fm")
        "listenbrainz" -> "ListenBrainz"
        "hidden-artists" -> tr("Artisti nascosti")
        else -> tr("Informazioni")
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = readableInset(maxWidth)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = side, end = side, top = top + (if (material) 70.dp else 52.dp), bottom = LocalBottomPadding.current),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!material) item { ScreenTitle(title) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (page) {
                        "audio" -> AudioSettings()
                        "playback" -> PlaybackSettings()
                        "party" -> PartySettings()
                        "lyrics" -> LyricsSettings()
                        "appearance" -> AppearanceSettings()
                        "storage" -> StorageSettings()
                        "updates" -> UpdateSettings()
                        "headphones" -> HeadphoneModelSettings()
                        "car" -> CarModeSettings()
                        "lastfm" -> LastFMSettings()
                        "listenbrainz" -> ListenBrainzSettings()
                        "hidden-artists" -> HiddenArtistsSettings()
                        else -> AboutSettings()
                    }
                }
            }
        }
        if (material) MaterialSettingsBar(title, top)
        else GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

@Composable
private fun AudioSettings() {
    val wifi by Prefs.wifiQuality.flow.collectAsStateWithLifecycle()
    val cellular by Prefs.cellularQuality.flow.collectAsStateWithLifecycle()
    val download by Prefs.downloadQuality.flow.collectAsStateWithLifecycle()
    val dolby by Prefs.preferDolby.flow.collectAsStateWithLifecycle()
    val normalize by Prefs.normalizeVolume.flow.collectAsStateWithLifecycle()
    val bitPerfect by Prefs.bitPerfect.flow.collectAsStateWithLifecycle()
    val bitPerfectStatus by BitPerfect.status.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<Prefs.Choice<AudioQuality>?>(null) }
    val level by Prefs.volumeLevel.flow.collectAsStateWithLifecycle()
    var choosingLevel by remember { mutableStateOf(false) }

    Group(tr("Qualità"), footer = tr("«Massima» usa Opus a 160 kbps, la qualità più alta di YouTube senza Premium.")) {
        ValueRow(tr("Wi-Fi"), wifi.title) { picking = Prefs.wifiQuality }
        Divider()
        ValueRow(tr("Rete cellulare"), cellular.title) { picking = Prefs.cellularQuality }
        Divider()
        ValueRow(tr("Download"), download.let { if (it == AudioQuality.MEDIUM) AudioQuality.LOW else it }.title) { picking = Prefs.downloadQuality }
    }
    val app = LocalApp.current
    val equalizer by com.onda.seaglass.playback.Equalizer.state.collectAsStateWithLifecycle()
    Group {
        ValueRow(tr("Equalizzatore"), if (equalizer.isOn) equalizer.title else tr("Disattivato")) { app.open("equalizer") }
    }
    SoundGroup()
    val formatFooter = listOfNotNull(
        if (AudioSupport.dolby) null else tr("Questo telefono non decodifica il Dolby."),
        tr("Con Livello del volume i brani più forti scendono a -11 LUFS (Volume forte), a -14 LUFS come su YouTube (Volume normale) o a -19 LUFS (Volume basso); quelli più bassi restano come sono."),
    ).joinToString("\n\n")
    Group(tr("Formato"), footer = formatFooter) {
        ToggleRow(tr("Dolby quando disponibile"), dolby && AudioSupport.dolby, enabled = AudioSupport.dolby) { Prefs.preferDolby.set(it) }
        Divider()
        ToggleRow(tr("Volume uniforme"), normalize) { Prefs.normalizeVolume.set(it) }
        Divider()
        // As on the iPhone (and Spotify's volume level): how loud "Volume uniforme" plays the songs.
        ValueRow(tr("Livello del volume"), level.title, tint = if (normalize) Color.Unspecified else Secondary) {
            if (normalize) choosingLevel = true
        }
    }
    if (choosingLevel) {
        OptionsDialog(
            title = tr("Livello del volume"),
            options = com.onda.seaglass.data.VolumeLevel.entries.map { it to it.title },
            selected = level,
            onSelect = Prefs.volumeLevel::set,
            onDismiss = { choosingLevel = false },
        )
    }
    Group(
        footer = tr("Invia l'audio così com'è, alla frequenza di ogni brano, senza il mixer di Android: a DAC e cuffie USB e alle altre uscite che lo permettono. Il Bluetooth no: ricodifica sempre l'audio. Il volume diventa quello del dispositivo; volume uniforme e dissolvenza si fermano."),
    ) {
        ToggleRow(tr("Bit-perfect"), bitPerfect, enabled = BitPerfect.supported) { Prefs.bitPerfect.set(it) }
        if (bitPerfect || !BitPerfect.supported) {
            Divider()
            Text(
                if (!BitPerfect.supported) BitPerfect.describe(BitPerfect.Status.Unsupported) else BitPerfect.describe(bitPerfectStatus),
                color = Secondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
    val effects by Prefs.systemEffects.flow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Group(
        footer = tr("Lascia lavorare sulla musica di Seaglass anche l'equalizzatore e gli effetti del telefono, come Dolby Atmos. Si sommano a quelli di Seaglass: se il suono è troppo carico, usane uno solo."),
    ) {
        ToggleRow(tr("Effetti audio del telefono"), effects) { Prefs.systemEffects.set(it) }
        if (effects) {
            Divider()
            ValueRow(tr("Apri gli effetti del telefono"), "") {
                // (Asked for with a result, or the phone's page doesn't know who opened it.)
                val opened = runCatching {
                    (context as android.app.Activity).startActivityForResult(com.onda.seaglass.playback.SystemSound.panel(context), 2)
                }.isSuccess
                if (!opened) app.toast(tr("Questo telefono non ha una pagina per gli effetti audio."))
            }
        }
    }

    picking?.let { choice ->
        val options = if (choice === Prefs.downloadQuality) {
            listOf(AudioQuality.MAX, AudioQuality.HIGH, AudioQuality.LOW)
        } else {
            AudioQuality.entries
        }
        OptionsDialog(
            title = when (choice) {
                Prefs.wifiQuality -> tr("Wi-Fi")
                Prefs.cellularQuality -> tr("Rete cellulare")
                else -> tr("Download")
            },
            options = options.map { it to it.title },
            selected = choice.value.let { if (choice === Prefs.downloadQuality && it == AudioQuality.MEDIUM) AudioQuality.LOW else it },
            onSelect = { choice.set(it) },
            onDismiss = { picking = null },
        )
    }
}

/** Seaglass's own sound, as on the iPhone: Loudness dinamica, the crossfeed, the headphone correction, the treble restoration, the night and the car modes. */
@Composable
private fun SoundGroup() {
    val app = LocalApp.current
    val switches by SoundSettings.switches.collectAsStateWithLifecycle()
    val route by SoundSettings.route.collectAsStateWithLifecycle()
    val footer = listOf(
        tr("Loudness dinamica rinforza bassi e alti quando il volume è basso, come li sente l'orecchio a volume alto. Crossfeed per cuffie porta un po' di ogni canale nell'altro orecchio, come dalle casse: meno stanchezza con i dischi in cui uno strumento suona da un lato solo."),
        tr("Correzione cuffie rende neutro il suono del tuo modello di cuffie, con le misure pubblicate da AutoEq. Restauro alti ricrea gli acuti che lo streaming a 128 kbps taglia sopra i 16 kHz, solo quando mancano. Modalità notte avvicina i passaggi piano e quelli forti, per ascoltare a basso volume senza sobbalzi."),
        tr("Modalità auto si accende da sola in auto, con Android Auto o col Bluetooth: mette la voce al centro per chi guida, tiene udibili i passaggi piano e lascia un po' di margine contro la distorsione del Bluetooth. In auto Loudness dinamica resta spenta."),
    ).joinToString("\n\n")
    Group(tr("Suono"), footer = footer) {
        ToggleRow(tr("Loudness dinamica"), switches.loudness) { on -> SoundSettings.set { it.copy(loudness = on) } }
        Divider()
        ToggleRow(tr("Crossfeed per cuffie"), switches.crossfeed) { on -> SoundSettings.set { it.copy(crossfeed = on) } }
        Divider()
        ToggleRow(tr("Correzione cuffie"), switches.headphoneCorrection) { on -> SoundSettings.set { it.copy(headphoneCorrection = on) } }
        if (switches.headphoneCorrection) {
            Divider()
            val model = route.profile?.name ?: if (route.headphones == null) tr("Nessuna cuffia collegata") else tr("Non riconosciute")
            ValueRow(tr("Modello cuffie"), model) { app.open("settings/headphones") }
        }
        Divider()
        ToggleRow(tr("Restauro alti"), switches.restoreTreble) { on -> SoundSettings.set { it.copy(restoreTreble = on) } }
        Divider()
        ToggleRow(tr("Modalità notte"), switches.nightMode) { on -> SoundSettings.set { it.copy(nightMode = on) } }
        Divider()
        ToggleRow(tr("Modalità auto"), switches.carMode) { on -> SoundSettings.set { it.copy(carMode = on) } }
        if (switches.carMode) {
            Divider()
            ValueRow(tr("Auto collegata"), route.car?.name ?: tr("Nessuna auto collegata")) { app.open("settings/car") }
        }
    }
}

/** "Modello cuffie": which model the headphones in use are, remembered for each pair; "Riconosci dal nome" leaves it to their name. */
@Composable
private fun HeadphoneModelSettings() {
    val route by SoundSettings.route.collectAsStateWithLifecycle()
    val connected = route.headphones
    Group {
        if (connected != null) {
            ValueRow(tr("Cuffie collegate"), connected.name) {}
        } else {
            Text(tr("Collega le cuffie per scegliere il modello."), color = Secondary, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp))
        }
    }
    fun choose(choice: String) { if (connected != null) SoundSettings.choose(choice) }
    fun chosen(choice: String) = connected != null && route.choice == choice
    Group(footer = tr("Le curve vengono da AutoEq e dalle misure che riporta (oratory1990, Rtings e altri): portano ogni modello verso la risposta che la maggior parte degli ascoltatori preferisce. La scelta vale per queste cuffie e viene ricordata.")) {
        val recognized = connected?.let { HeadphoneProfile.match(it.name) }
        Row(
            Modifier.fillMaxWidth().clickable(enabled = connected != null) { choose(SoundSettings.AUTOMATIC) }.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr("Riconosci dal nome"), fontSize = 16.sp, color = if (connected != null) Ink else Secondary)
                when {
                    recognized != null -> Text(recognized.name, fontSize = 13.sp, color = Secondary)
                    connected != null -> Text(tr("Nome non riconosciuto"), fontSize = 13.sp, color = Secondary)
                }
            }
            RadioButton(
                selected = chosen(SoundSettings.AUTOMATIC), onClick = { choose(SoundSettings.AUTOMATIC) }, enabled = connected != null,
                colors = RadioButtonDefaults.colors(selectedColor = LocalAccent.current),
            )
        }
        Divider()
        ChoiceRow(tr("Nessuna correzione"), chosen(SoundSettings.NO_CORRECTION)) { choose(SoundSettings.NO_CORRECTION) }
    }
    for (brand in HeadphoneProfile.brands) {
        Group(brand) {
            HeadphoneProfile.all.filter { it.brand == brand }.forEachIndexed { index, profile ->
                if (index > 0) Divider()
                ChoiceRow(profile.model, chosen(profile.id)) { choose(profile.id) }
            }
        }
    }
}

/** "Modalità auto": the car connected (and whether a Bluetooth device is one), the driver's seat and the road's compression. */
@Composable
private fun CarModeSettings() {
    val switches by SoundSettings.switches.collectAsStateWithLifecycle()
    val route by SoundSettings.route.collectAsStateWithLifecycle()
    val car = route.car
    val bluetooth = route.bluetooth
    Group(footer = tr("Seaglass riconosce l'auto da Android Auto o dal nome del Bluetooth. Se sbaglia, correggilo qui: la scelta viene ricordata per questo dispositivo.")) {
        when {
            car != null && car.isAndroidAuto -> ValueRow(tr("Auto collegata"), car.name) {}
            bluetooth != null -> {
                ValueRow(tr("Dispositivo collegato"), bluetooth.name) {}
                Divider()
                ToggleRow(tr("È un'auto"), car != null) { SoundSettings.setIsCar(it) }
            }
            else -> Text(tr("Nessuna auto collegata"), color = Secondary, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp))
        }
    }
    Group(
        tr("Posto di guida"),
        footer = tr("Chi guida è più vicino agli altoparlanti del suo lato, e la voce sembra uscire dalla portiera: Seaglass li fa suonare poco più di un millesimo di secondo dopo, così la voce torna al centro del cruscotto. Per chi siede dietro, scegli Tutti i posti."),
    ) {
        listOf(CarSeat.LEFT to tr("Guida a sinistra"), CarSeat.RIGHT to tr("Guida a destra"), CarSeat.ALL to tr("Tutti i posti")).forEachIndexed { index, (seat, title) ->
            if (index > 0) Divider()
            ChoiceRow(title, switches.carSeat == seat) { SoundSettings.set { it.copy(carSeat = seat) } }
        }
    }
    Group(footer = tr("Avvicina i passaggi piano a quelli forti, più delicatamente della Modalità notte, così restano udibili sopra il rumore del viaggio. Con la Modalità notte accesa vale quella.")) {
        ToggleRow(tr("Rumore della strada"), switches.roadNoise) { on -> SoundSettings.set { it.copy(roadNoise = on) } }
    }
}

@Composable
private fun PlaybackSettings() {
    val chosen by Prefs.transition.flow.collectAsStateWithLifecycle()
    val premiumEnabled by com.onda.seaglass.account.Account.premiumEnabled.collectAsStateWithLifecycle()
    val signedIn by com.onda.seaglass.account.Account.signedIn.collectAsStateWithLifecycle()
    val details by com.onda.seaglass.account.Account.details.collectAsStateWithLifecycle()
    val unlocked = remember(premiumEnabled, signedIn, details) { com.onda.seaglass.account.Account.unlocks() }
    // What plays, as on the iPhone: until 0.18.3 AutoMix looked chosen here while, without Premium, every song crossfaded.
    val party by Prefs.partyOn.flow.collectAsStateWithLifecycle()
    val transition = SongTransition.playing(chosen, unlocked, party)
    val seconds by Prefs.crossfadeSeconds.collectAsStateWithLifecycle()
    val autoRadio by Prefs.autoRadio.collectAsStateWithLifecycle()
    val skipLongMixes by Prefs.skipLongMixes.collectAsStateWithLifecycle()
    val accent = LocalAccent.current
    val last by com.onda.seaglass.playback.TransitionInfo.last.collectAsStateWithLifecycle()
    Group(
        tr("Transizioni"),
        footer = tr("AutoMix sceglie come passare da un brano all'altro, a tempo come un DJ quando il ritmo lo permette.").takeIf { transition == SongTransition.AUTOMIX }
            ?.let { if (party) tr("Modalità serata è accesa e usa sempre AutoMix. Se scegli un'altra transizione, si spegne.") else it }
            ?: tr("%@ fa parte di Premium.", com.onda.seaglass.account.PremiumFeature.AUTOMIX.title).takeIf { !unlocked },
    ) {
        SongTransition.entries.forEachIndexed { index, option ->
            if (index > 0) Divider()
            ChoiceRow(if (option == SongTransition.AUTOMIX && !unlocked) "${option.title} · Premium" else option.title, transition == option) {
                if (option == SongTransition.AUTOMIX) {
                    com.onda.seaglass.account.Account.withPremium(com.onda.seaglass.account.PremiumFeature.AUTOMIX) { Prefs.transition.set(option) }
                } else {
                    PartySession.setOn(false)
                    Prefs.transition.set(option)
                }
            }
        }
        if (transition == SongTransition.CROSSFADE) {
            Divider()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Durata della dissolvenza"), Modifier.weight(1f), fontSize = 16.sp)
                    Text(tr("%lld s", seconds.roundToInt()), color = Secondary, fontSize = 15.sp)
                }
                Slider(
                    value = seconds, onValueChange = { Prefs.setCrossfadeSeconds(it.roundToInt().toFloat()) },
                    valueRange = 1f..12f, steps = 10,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                )
            }
        }
    }
    Group {
        val app = LocalApp.current
        val settings = partySettings()
        ValueRow(tr("Modalità serata"), if (party && unlocked) PartyMode.phase(settings, System.currentTimeMillis()).title else tr("Spenta")) { app.open("settings/party") }
    }
    // With Modalità serata on, the evening's moment sets all of these.
    val ownChoices = transition == SongTransition.AUTOMIX && !party
    if (ownChoices) {
        val bend by Prefs.autoMixTempoBend.flow.collectAsStateWithLifecycle()
        Group(
            tr("Variazione di tempo"),
            footer = tr("Quanto il brano successivo può accelerare o rallentare per andare a tempo con quello in corso, senza cambiare tonalità: 4, 8 o 12 %. Se i due tempi sono più lontani, AutoMix passa al brano successivo sul primo tempo di una battuta."),
        ) {
            com.onda.seaglass.data.AutoMixTempoBend.entries.forEachIndexed { index, option ->
                if (index > 0) Divider()
                ChoiceRow(option.title, bend == option) { Prefs.autoMixTempoBend.set(option) }
            }
        }
    }
    if (ownChoices) {
        val length by Prefs.autoMixLength.flow.collectAsStateWithLifecycle()
        val bass by Prefs.autoMixBass.flow.collectAsStateWithLifecycle()
        Group(
            tr("Durata del mix"),
            footer = tr("Breve: fino a 8 battute. Normale: fino a 16. Lunga: fino a 32, quando i due brani tengono il tempo così a lungo."),
        ) {
            com.onda.seaglass.data.AutoMixLength.entries.forEachIndexed { index, option ->
                if (index > 0) Divider()
                ChoiceRow(option.title, length == option) { Prefs.autoMixLength.set(option) }
            }
        }
        Group(footer = tr("Nei mix a tempo i bassi passano da un brano all'altro a metà del mix, come fa un DJ.")) {
            ToggleRow(tr("Passaggio dei bassi"), bass) { Prefs.autoMixBass.set(it) }
        }
    }
    last?.let {
        Group {
            ValueRow(tr("Ultimo passaggio AutoMix"), it) {}
        }
    }
    if (transition != SongTransition.OFF) {
        val mark by Prefs.transitionMark.flow.collectAsStateWithLifecycle()
        Group(footer = tr("Quando si avvicina, la barra di avanzamento del player mostra dove avverrà il mix.")) {
            ToggleRow(tr("Segna il mix sulla barra"), mark) { Prefs.transitionMark.set(it) }
        }
    }
    val roomAtLaunch by Prefs.roomAtLaunch.flow.collectAsStateWithLifecycle()
    Group(
        tr("Ascolta insieme"),
        footer = tr("Ogni volta che apri Seaglass si apre una stanza. Puoi condividere il link dal player. Le transizioni scelte da chi ospita si sentono sul suo dispositivo."),
    ) {
        ToggleRow(tr("Apri una stanza all'avvio"), roomAtLaunch) { Prefs.roomAtLaunch.set(it) }
        if (roomAtLaunch) {
            var name by rememberSaveable { mutableStateOf(ListenTogether.name) }
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                NameField(name) {
                    name = it
                    Prefs.roomName.set(it.trim())
                }
            }
        }
    }
    Group(footer = tr("Quando la coda finisce, continua con brani simili.")) {
        ToggleRow(tr("Radio automatica"), autoRadio, onChange = Prefs::setAutoRadio)
    }
    val persistent by Prefs.persistentShuffle.flow.collectAsStateWithLifecycle()
    Group(footer = tr("Con la riproduzione casuale, quando la coda finisce i suoi brani ricominciano in un ordine nuovo, al posto della radio automatica.")) {
        ToggleRow(tr("Mischia persistente"), persistent) { Prefs.persistentShuffle.set(it) }
    }
    Group(footer = tr("Tiene fuori da radio e consigli i video di oltre 15 minuti.")) {
        ToggleRow(tr("Salta le compilation lunghe"), skipLongMixes, onChange = Prefs::setSkipLongMixes)
    }
    val hiddenArtists by HiddenArtists.names.collectAsStateWithLifecycle()
    val app = LocalApp.current
    Group(footer = tr("Gli artisti che hai scelto di non sentire più in radio, mix e consigli. Si aggiungono dal menu ··· di un brano.")) {
        ValueRow(tr("Artisti nascosti"), hiddenArtists.size.toString()) { app.open("settings/hidden-artists") }
    }
    val atZero by Prefs.pauseAtZeroVolume.flow.collectAsStateWithLifecycle()
    Group(footer = tr("Mette in pausa quando abbassi del tutto il volume, e riprende quando lo rialzi.")) {
        ToggleRow(tr("Pausa quando il volume è a zero"), atZero) { Prefs.pauseAtZeroVolume.set(it) }
    }
    val stops by Prefs.stopWhenClosed.flow.collectAsStateWithLifecycle()
    Group(footer = tr("Se la spegni, la musica continua anche quando togli Seaglass dalle app recenti: si ferma dalla notifica.")) {
        ToggleRow(tr("Ferma la musica quando chiudi l'app"), stops) { Prefs.stopWhenClosed.set(it) }
    }
    val haptics by Prefs.musicHaptics.flow.collectAsStateWithLifecycle()
    val canVibrate = com.onda.seaglass.playback.SystemSound.hapticsAvailable
    Group(
        footer = if (canVibrate) tr("Il telefono vibra seguendo la musica.") else tr("Questo telefono non può vibrare seguendo la musica: serve Android 12 o successivo e un telefono che lo preveda."),
    ) {
        ToggleRow(tr("Vibrazione a tempo"), haptics && canVibrate, enabled = canVibrate) { Prefs.musicHaptics.set(it) }
    }
    val releases by Prefs.newReleases.flow.collectAsStateWithLifecycle()
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    Group(footer = tr("Una notifica quando esce un album o un singolo degli artisti che ascolti di più. Seaglass guarda le loro pagine una volta al giorno.")) {
        ToggleRow(tr("Nuove uscite"), releases) { on ->
            com.onda.seaglass.data.NewReleases.set(on)
            if (on && android.os.Build.VERSION.SDK_INT >= 33) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** Modalità serata's settings as they are now, followed as they change. */
@Composable
private fun partySettings(): PartyMode.Settings {
    val on by Prefs.partyOn.flow.collectAsStateWithLifecycle()
    val automatic by Prefs.partyAutomatic.flow.collectAsStateWithLifecycle()
    val hours by Prefs.partyHours.flow.collectAsStateWithLifecycle()
    val phase by Prefs.partyPhase.flow.collectAsStateWithLifecycle()
    val reorder by Prefs.partyReorder.flow.collectAsStateWithLifecycle()
    val start by Prefs.partyStart.flow.collectAsStateWithLifecycle()
    return PartyMode.Settings(on, automatic, hours, phase, reorder, start)
}

/** Modalità serata, as on the iPhone: on or off, the evening's moment, and the queue's order. */
@Composable
private fun PartySettings() {
    val settings = partySettings()
    val premiumEnabled by com.onda.seaglass.account.Account.premiumEnabled.collectAsStateWithLifecycle()
    val signedIn by com.onda.seaglass.account.Account.signedIn.collectAsStateWithLifecycle()
    val details by com.onda.seaglass.account.Account.details.collectAsStateWithLifecycle()
    val unlocked = remember(premiumEnabled, signedIn, details) { com.onda.seaglass.account.Account.unlocks() }
    val status by PartySession.status.collectAsStateWithLifecycle()
    val on = settings.on && unlocked
    val now = PartyMode.phase(settings, System.currentTimeMillis())
    Group(
        footer = tr("Spinge AutoMix come un DJ che costruisce una serata intera: l'ordine dei brani e la durata dei mix cambiano con il momento della serata. Spenta, AutoMix resta com'è. Accesa, tra i brani suona sempre AutoMix, qualunque cosa sia scelta in Transizioni."),
    ) {
        ToggleRow(if (unlocked) tr("Modalità serata") else tr("Modalità serata") + " · Premium", on) { turnOn ->
            if (turnOn) com.onda.seaglass.account.Account.withPremium(com.onda.seaglass.account.PremiumFeature.AUTOMIX) { PartySession.setOn(true) }
            else PartySession.setOn(false)
        }
    }
    val moments = if (settings.automatic) tr("Segui la serata: all'inizio Aperitivo, poi Pista, e nell'ultimo quarto Picco, che resta finché non la spegni.") + "\n\n" else ""
    Group(tr("Momento della serata"), footer = moments + now.description) {
        ToggleRow(tr("Segui la serata"), settings.automatic) { PartySession.setAutomatic(it) }
        Divider()
        if (settings.automatic) {
            PartyMode.HOURS.forEach { hours ->
                ChoiceRow(tr("%lld h", hours), settings.hours == hours) { if (settings.hours != hours) PartySession.setHours(hours) }
            }
            if (on) {
                Divider()
                ValueRow(tr("Adesso"), now.title) {}
                Divider()
                ValueRow(tr("Ricomincia da Aperitivo"), "", tint = LocalAccent.current) { PartySession.restartArc() }
            }
        } else {
            PartyPhase.entries.forEach { phase -> ChoiceRow(phase.title, settings.phase == phase) { PartySession.setPhase(phase) } }
        }
    }
    val busy = status is PartyStatus.Analysing
    Group(
        tr("Ordine dei brani"),
        footer = tr("I prossimi brani vengono messi in ordine come in un set: BPM vicini, tonalità compatibili ed energia che sale a ondate. Il prossimo brano e quelli aggiunti con Riproduci dopo restano dove sono, e così i brani non ancora analizzati. Spento, la coda resta com'è."),
    ) {
        ToggleRow(tr("Riordina la coda"), settings.reorder) { Prefs.partyReorder.set(it) }
        Divider()
        ValueRow(tr("Riordina ora"), "", tint = if (on && !busy) LocalAccent.current else Secondary) { if (on && !busy) PartySession.reorderNow() }
        status.text?.let { Text(it, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), color = Secondary, fontSize = 14.sp, lineHeight = 18.sp) }
    }
}

@Composable
private fun LyricsSettings() {
    val target by Prefs.translationTarget.flow.collectAsStateWithLifecycle()
    val inPlayer by Prefs.lyricsInPlayer.flow.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    Group(footer = tr("La riga che si sta cantando, e la prossima, sotto la copertina del player. L'anteprima sotto il player resta.")) {
        ToggleRow(tr("Anteprima nel player"), inPlayer) { Prefs.lyricsInPlayer.set(it) }
    }
    val source by Prefs.lyricsSource.flow.collectAsStateWithLifecycle()
    Group(
        tr("Fonte dei testi"),
        footer = tr("Automatica cerca su LRCLIB, che ha i testi a tempo, anche parola per parola, e poi su YouTube Music. Per un singolo brano puoi scegliere un'altra versione dal menu ··· del player."),
    ) {
        com.onda.seaglass.data.LyricsSource.entries.forEachIndexed { index, option ->
            if (index > 0) Divider()
            ChoiceRow(option.title, source == option) { Prefs.lyricsSource.set(option) }
        }
    }
    val latin by Prefs.latinLyrics.flow.collectAsStateWithLifecycle()
    Group(footer = tr("Sotto le righe in cirillico, greco, coreano e cinese, come si leggono. Il giapponese non è compreso.")) {
        ToggleRow(tr("Testo in lettere latine"), latin) { Prefs.latinLyrics.set(it) }
    }
    val save by Prefs.saveLyrics.flow.collectAsStateWithLifecycle()
    Group(footer = tr("I testi dei brani scaricati restano sul dispositivo e si leggono anche senza connessione.")) {
        ToggleRow(tr("Scarica anche i testi"), save) { Prefs.saveLyrics.set(it) }
    }
    Group(tr("Traduci i testi"), footer = tr("La traduzione avviene sul dispositivo, anche offline.")) {
        ValueRow(tr("Traduci in"), LyricsTranslator.languageName(target.ifEmpty { LyricsTranslator.target() })) { picking = true }
    }
    if (picking) {
        OptionsDialog(
            title = tr("Traduci in"),
            options = LyricsTranslator.languages.map { it to LyricsTranslator.languageName(it) },
            selected = LyricsTranslator.target(),
            onSelect = { Prefs.translationTarget.set(it) },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun AppearanceSettings() {
    val accent by Prefs.accent.collectAsStateWithLifecycle()
    val style by Prefs.interfaceStyle.flow.collectAsStateWithLifecycle()
    val mode by Prefs.appearanceMode.flow.collectAsStateWithLifecycle()
    val artworkColors by Prefs.artworkColors.collectAsStateWithLifecycle()
    Group(
        tr("Stile dell'interfaccia"),
        footer = tr("Classico è piatto, in verde, come le app di streaming più diffuse: Home, Cerca e La tua libreria in basso, con il mini player sopra e le impostazioni dietro il profilo.") +
            "\n" + tr("Material You usa i colori del dispositivo, con superfici tonali e modalità chiara o scura."),
    ) {
        InterfaceStyle.entries.forEachIndexed { index, choice ->
            if (index > 0) Divider()
            ChoiceRow(choice.title, choice == style) { Prefs.interfaceStyle.set(choice) }
        }
    }
    val modeDescription = if (style == InterfaceStyle.ONDA) {
        tr("Automatica segue l'aspetto chiaro o scuro del dispositivo.")
    } else {
        tr("Automatica segue il dispositivo, chiara o scura. Il player resta scuro, sui colori della copertina.")
    }
    Group(tr("Modalità"), footer = modeDescription) {
        if (style == InterfaceStyle.ONDA) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(10.dp)) {
                AppearanceMode.entries.forEachIndexed { index, choice ->
                    SegmentedButton(
                        selected = mode == choice,
                        onClick = { Prefs.appearanceMode.set(choice) },
                        shape = SegmentedButtonDefaults.itemShape(index, AppearanceMode.entries.size),
                        icon = {},
                    ) {
                        Text(choice.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            Segmented(AppearanceMode.entries, mode, { it.title }, Modifier.padding(10.dp)) { Prefs.appearanceMode.set(it) }
        }
    }
    val flat = style.isFlat
    Group(
        tr("Colore del tema"),
        footer = when (style) {
            InterfaceStyle.CLASSIC -> tr("Nello stile Classico il colore è il verde.")
            InterfaceStyle.ONDA -> tr("Material You segue i colori dello sfondo del dispositivo quando disponibili.")
            else -> null
        },
    ) {
        if (style == InterfaceStyle.ONDA) {
            val scheme = MaterialTheme.colorScheme
            Row(
                Modifier.fillMaxWidth().padding(16.dp).height(32.dp).clip(MaterialTheme.shapes.large),
            ) {
                for (color in listOf(scheme.primary, scheme.primaryContainer, scheme.secondaryContainer, scheme.tertiaryContainer)) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(color))
                }
            }
        } else {
            FlowRow(
                Modifier.padding(16.dp).alpha(if (flat) 0.4f else 1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Accent.entries.forEach { choice ->
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(choice.color.gradient())
                            .then(if (choice == accent) Modifier.border(2.dp, Ink, CircleShape) else Modifier)
                            .clickable(enabled = !flat) { Prefs.setAccent(choice) },
                        contentAlignment = Alignment.Center,
                    ) { if (choice == accent) Icon(Icons.Rounded.Check, choice.title, tint = Color.White, modifier = Modifier.size(18.dp)) }
                }
            }
        }
    }
    Group {
        ToggleRow(tr("Colori dalla copertina"), artworkColors, onChange = Prefs::setArtworkColors)
    }
}

/** A segmented control, as the iPhone's: the choices side by side, the chosen one raised. */
@Composable
internal fun <T> Segmented(choices: List<T>, selected: T, title: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val palette = LocalPalette.current
    Row(
        modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp)).background(Ink.copy(alpha = 0.07f)).padding(2.dp),
    ) {
        choices.forEach { choice ->
            val on = choice == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) (if (palette.dark) palette.pill else Color.White) else Color.Transparent)
                    .clickable { onSelect(choice) },
                contentAlignment = Alignment.Center,
            ) {
                Text(title(choice), fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StorageSettings() {
    val app = LocalApp.current
    val context = LocalContext.current
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    val count = downloads.values.count { it.isComplete }
    Group(tr("Musica scaricata")) {
        ValueRow(tr("Brani scaricati"), count.toString()) { app.open("downloads") }
        Divider()
        ValueRow(tr("Spazio occupato"), Formatter.formatShortFileSize(context, Downloads.bytes)) {}
        if (downloads.isNotEmpty()) {
            Divider()
            ValueRow(tr("Elimina tutti i download"), "", tint = Destructive) { confirm = true }
        }
    }
    val heard by Prefs.saveWhatPlays.flow.collectAsStateWithLifecycle()
    Group(footer = tr("Scarica i brani che ascolti per almeno metà, solo in Wi-Fi. Occupano spazio: li trovi tra i brani scaricati, dove puoi eliminarli.")) {
        ToggleRow(tr("Salva i brani che ascolti"), heard) { Prefs.saveWhatPlays.set(it) }
    }
    Group {
        ValueRow(tr("Cancella ricerche recenti"), "") {
            com.onda.seaglass.data.RecentSearches.clear()
            app.toast(tr("Fine"))
        }
        Divider()
        ValueRow(tr("Cancella cronologia ascolti"), "") {
            Library.clearHistory()
            app.toast(tr("Fine"))
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = DialogColor,
            title = { Text(tr("Eliminare tutti i brani scaricati?")) },
            confirmButton = {
                TextButton(onClick = { Downloads.removeAll(); confirm = false }) { Text(tr("Elimina"), color = Destructive) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Annulla")) } },
        )
    }
}

/**
 * New versions, as on the Mac: "Installa in automatico" (the default) downloads them on Wi-Fi and
 * installs them when no music plays; "Avvisami" only says they're out. "Installa" does it now.
 */
@Composable
private fun UpdateSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mode by Prefs.updateMode.flow.collectAsStateWithLifecycle()
    val installing by SelfUpdate.status.collectAsStateWithLifecycle()
    var update by remember { mutableStateOf<String?>(null) }
    var release by remember { mutableStateOf<Updates.Release?>(null) }
    var choosing by remember { mutableStateOf(false) }
    // Allowing Seaglass to install apps happens in Android's settings: read again when the page is back.
    var allowed by remember { mutableStateOf(SelfUpdate.canInstall()) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) allowed = SelfUpdate.canInstall()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val check: () -> Unit = {
        update = "…"
        scope.launch {
            runCatching { Updates.latest() }
                .onSuccess { latest ->
                    release = latest?.takeIf(Updates::isNewer)
                    update = if (release != null) tr("Nuova versione") else tr("Aggiornata")
                }
                .onFailure { update = tr("Non riuscito") }
        }
    }
    // The notification opens this page: the new version is shown without another tap.
    LaunchedEffect(Unit) { check() }

    Group(footer = tr("Con «Installa in automatico» Seaglass scarica le nuove versioni in Wi-Fi e le installa da sola quando non stai ascoltando musica. La prima volta Android ti chiede di confermare.") + "\n\n" + tr("Hai la versione %@", BuildConfig.VERSION_NAME)) {
        ValueRow(tr("Nuove versioni"), mode.title) { choosing = true }
        Divider()
        ValueRow(tr("Cerca aggiornamenti"), update.orEmpty()) { check() }
        release?.let { newer ->
            Divider()
            val working = installing is SelfUpdate.Status.Downloading || installing is SelfUpdate.Status.Verifying || installing is SelfUpdate.Status.Installing
            val action = when (installing) {
                is SelfUpdate.Status.Downloading -> tr("Download in corso…")
                SelfUpdate.Status.Verifying -> tr("Verifica dell'aggiornamento…")
                SelfUpdate.Status.Installing -> tr("Installazione…")
                else -> if (newer.installable) tr("Installa") else tr("Scarica")
            }
            ValueRow(tr("Seaglass %@", newer.version), action, tint = LocalAccent.current) {
                when {
                    working -> Unit
                    // A release without its checksum: the APK opens in the browser, as before.
                    !newer.installable -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(newer.apkUrl ?: newer.pageUrl)))
                    !SelfUpdate.canInstall() -> runCatching { context.startActivity(SelfUpdate.permissionPage(newer)) }
                    else -> SelfUpdate.installNow(newer)
                }
            }
            (installing as? SelfUpdate.Status.Downloading)?.let { downloading ->
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { downloading.fraction },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp),
                    color = LocalAccent.current,
                    trackColor = LocalPalette.current.separator,
                )
            }
            if (newer.notes.isNotBlank()) {
                Text(newer.notes, color = Secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
        (installing as? SelfUpdate.Status.Failed)?.let { failed ->
            Divider()
            Text(failed.message, color = SystemColors.orange, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            ValueRow(tr("Apri su GitHub"), "") {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release?.pageUrl ?: "https://github.com/Foglio24/onda/releases")))
            }
        }
    }
    if (!allowed) {
        Group(footer = tr("Android chiede una volta di consentire a Seaglass di installare app: serve solo per i suoi aggiornamenti.")) {
            ValueRow(tr("Consenti l'installazione degli aggiornamenti"), "") {
                runCatching { context.startActivity(SelfUpdate.permissionPage(release?.takeIf { it.installable })) }
            }
        }
    }
    if (choosing) {
        OptionsDialog(
            title = tr("Nuove versioni"),
            options = Updates.Mode.entries.map { it to it.title },
            selected = mode,
            onSelect = Prefs.updateMode::set,
            onDismiss = { choosing = false },
        )
    }
}

@Composable
private fun AboutSettings() {
    val context = LocalContext.current
    Group {
        ValueRow(tr("Versione"), BuildConfig.VERSION_NAME) {}
        Divider()
        ValueRow(tr("Codice sorgente su GitHub"), "") {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Foglio24/onda")))
        }
    }
    Group {
        ValueRow(tr("Consiglia Seaglass"), "", tint = LocalAccent.current) { shareText(context, com.onda.seaglass.core.Sharing.invitation()) }
    }
}

@Composable
private fun <T> OptionsDialog(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogColor,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(options) { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onSelect(value); onDismiss() }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value); onDismiss() }, colors = RadioButtonDefaults.colors(selectedColor = LocalAccent.current))
                        Text(label, fontSize = 16.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Annulla")) } },
    )
}

/**
 * Last.fm, as on the iPhone: the user's own API key and shared secret, then the account allowed on Last.fm's
 * page in the browser. Coming back to the app from that page finishes the connection, as closing Safari's
 * sheet does on the iPhone.
 */
@Composable
private fun LastFMSettings() {
    val context = LocalContext.current
    val username by LastFM.username.collectAsStateWithLifecycle()
    val pending by LastFM.pending.collectAsStateWithLifecycle()
    val scrobbling by LastFM.scrobbling.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(!LastFM.hasCredentials) }
    var key by remember { mutableStateOf(LastFM.apiKey) }
    var secret by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var alert by remember { mutableStateOf<String?>(null) }
    // Set when Last.fm's page opens; the app going to the background and coming back finishes the connection.
    var waiting by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> if (waiting) left = true
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> if (waiting && left) {
                    waiting = false
                    left = false
                    scope.launch { runCatching { LastFM.completeAuth() }.onFailure { alert = it.message } }
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val footer = tr("Serve una API key gratuita di Last.fm. Un brano viene registrato dopo metà ascolto o 4 minuti.")
    val name = username
    when {
        editing -> Group(footer = footer) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    key, { key = it }, label = { Text(tr("API key")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                )
                OutlinedTextField(
                    secret, { secret = it }, label = { Text(tr("Shared secret")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                )
            }
            Divider()
            val ready = key.isNotBlank() && secret.isNotBlank()
            ValueRow(tr("Salva chiavi"), "", tint = if (ready) LocalAccent.current else Secondary) {
                if (ready) {
                    LastFM.saveCredentials(key, secret)
                    secret = ""
                    editing = false
                }
            }
            Divider()
            ValueRow(tr("Crea una API key su last.fm"), "", tint = LocalAccent.current) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.last.fm/api/account/create"))) }
            }
        }
        name != null -> Group(footer = footer) {
            ValueRow(tr("Account"), name) {}
            Divider()
            ToggleRow(tr("Scrobbling"), scrobbling) { LastFM.setScrobbling(it) }
            if (pending > 0) {
                Divider()
                ValueRow(tr("Scrobble in attesa"), pending.toString()) {}
            }
            Divider()
            ValueRow(tr("Disconnetti"), "", tint = Destructive) { LastFM.signOut() }
        }
        else -> Group(footer = footer) {
            ValueRow(tr("Connetti account Last.fm"), if (working) "…" else "", tint = LocalAccent.current) {
                if (working) return@ValueRow
                working = true
                scope.launch {
                    runCatching { LastFM.beginAuth() }
                        .onSuccess { url ->
                            waiting = true
                            left = false
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                .onFailure { waiting = false }
                        }
                        .onFailure { alert = it.message }
                    working = false
                }
            }
            Divider()
            ValueRow(tr("Modifica chiavi API"), "") {
                key = LastFM.apiKey
                editing = true
            }
        }
    }
    alert?.let { text ->
        AlertDialog(
            onDismissRequest = { alert = null },
            title = { Text(tr("Last.fm")) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { alert = null }) { Text(tr("OK")) } },
        )
    }
}

@Composable
internal fun Group(title: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val colors = MaterialTheme.colorScheme
    val shape = if (material) MaterialTheme.shapes.extraLarge else RoundedCornerShape(18.dp)
    Column(Modifier.padding(horizontal = 16.dp)) {
        if (title != null) {
            val inset = Modifier.padding(start = 16.dp, bottom = 6.dp, top = 8.dp)
            if (material) {
                Text(title, inset, style = MaterialTheme.typography.titleSmall, color = colors.primary)
            } else {
                Text(title.uppercase(L10n.locale), inset, fontSize = 13.sp, color = Secondary, fontWeight = FontWeight.SemiBold)
            }
        }
        Column(Modifier.fillMaxWidth().clip(shape).background(groupColor()), content = content)
        if (footer != null) {
            Text(footer, fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
        }
    }
}

@Composable
internal fun Divider() = HorizontalDivider(Modifier.padding(start = 16.dp), color = LocalPalette.current.separator)

/** The card of a settings group: a faint white in Seaglass's dark, the page's card colour otherwise. */
@Composable
internal fun groupColor(): Color {
    val palette = LocalPalette.current
    return if (LocalStyle.current.isFlat || !palette.dark) palette.surface else Color.White.copy(alpha = 0.07f)
}

@Composable
internal fun TopicRow(icon: ImageVector, title: String, summary: String = "", onClick: () -> Unit) {
    val material = LocalStyle.current == InterfaceStyle.ONDA
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(if (material) CircleShape else RoundedCornerShape(9.dp))
                .background(if (material) colors.secondaryContainer else LocalAccent.current),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (material) colors.onSecondaryContainer else Color.White, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            if (summary.isNotEmpty()) {
                Text(summary, color = Secondary, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Secondary)
    }
}

@Composable
internal fun ToggleRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 16.sp, color = if (enabled) Ink else Secondary)
        Switch(
            checked = checked, onCheckedChange = onChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = LocalAccent.current),
        )
    }
}

@Composable
internal fun ChoiceRow(title: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 16.sp)
        RadioButton(selected = selected, onClick = onClick, colors = RadioButtonDefaults.colors(selectedColor = LocalAccent.current))
    }
}

@Composable
internal fun ValueRow(title: String, value: String, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 16.sp, color = tint)
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(value, color = Secondary, fontSize = 15.sp, maxLines = 2)
        }
    }
}

/** The downloaded songs, newest first ("Brani scaricati"). */
@Composable
fun DownloadsScreen() {
    val items by Downloads.items.collectAsStateWithLifecycle()
    val songs = items.values.sortedByDescending { it.started }.map { it.track }
    DownloadListScreen(songs)
}

@Composable
private fun DownloadListScreen(songs: List<com.onda.seaglass.model.Track>) {
    TrackListPage(tr("Download"), songs, tr("Nessun download"), tr("Tocca ··· accanto a un brano e scegli Scarica."), downloadable = false)
}

/**
 * ListenBrainz, the open alternative to Last.fm: the user's token, copied from their page there, is all it
 * needs. Kept as Last.fm's keys are, encrypted on the device.
 */
@Composable
private fun ListenBrainzSettings() {
    val context = LocalContext.current
    val username by ListenBrainz.username.collectAsStateWithLifecycle()
    val pending by ListenBrainz.pending.collectAsStateWithLifecycle()
    val sending by ListenBrainz.sending.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val footer = tr("ListenBrainz è un registro degli ascolti libero e gratuito, un'alternativa a Last.fm: si possono usare insieme. Un brano viene registrato dopo metà ascolto o 4 minuti.")
    val name = username
    if (name != null) {
        Group(footer = footer) {
            ValueRow(tr("Account"), name) {}
            Divider()
            ToggleRow(tr("Invia gli ascolti"), sending) { ListenBrainz.setSending(it) }
            if (pending > 0) {
                Divider()
                ValueRow(tr("Ascolti in attesa"), pending.toString()) {}
            }
            Divider()
            ValueRow(tr("Disconnetti"), "", tint = Destructive) { ListenBrainz.disconnect() }
        }
        return
    }
    Group(footer = footer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            OutlinedTextField(
                token, { token = it; error = null }, label = { Text(tr("Token utente")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                isError = error != null, supportingText = error?.let { { Text(it) } },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            )
        }
        Divider()
        val ready = token.isNotBlank() && !working
        ValueRow(tr("Connetti"), if (working) "…" else "", tint = if (ready) LocalAccent.current else Secondary) {
            if (!ready) return@ValueRow
            working = true
            scope.launch {
                try {
                    ListenBrainz.connect(token)
                    token = ""
                } catch (failure: java.io.IOException) {
                    error = failure.message
                } finally {
                    working = false
                }
            }
        }
        Divider()
        ValueRow(tr("Apri la pagina con il tuo token"), "", tint = LocalAccent.current) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ListenBrainz.TOKEN_PAGE))) }
        }
    }
}

/** "Artisti nascosti": the artists left out of the radios and the recommendations, each a tap away from coming back. */
@Composable
private fun HiddenArtistsSettings() {
    val names by HiddenArtists.names.collectAsStateWithLifecycle()
    val footer = tr("Restano fuori da radio, mix e consigli. Album, playlist e ricerche che apri tu li suonano come sempre.")
    if (names.isEmpty()) {
        Group(footer = tr("Per nasconderne uno, apri il menu ··· di un suo brano.")) { ValueRow(tr("Nessun artista nascosto"), "") {} }
        return
    }
    Group(footer = footer) {
        names.forEachIndexed { index, name ->
            if (index > 0) Divider()
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                TextButton(onClick = { HiddenArtists.show(name) }) { Text(tr("Mostra di nuovo"), color = LocalAccent.current) }
            }
        }
    }
}
