package com.onda.seaglass.ui.pages

import com.onda.seaglass.audio.PartySession
import com.onda.seaglass.data.PartyMode
import com.onda.seaglass.data.PartyPhase
import com.onda.seaglass.data.PartyStatus
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.BuildConfig
import com.onda.seaglass.account.Account
import com.onda.seaglass.audio.Equalizer
import com.onda.seaglass.audio.EqualizerBands
import com.onda.seaglass.audio.EqualizerPreset
import com.onda.seaglass.audio.HeadphoneProfile
import com.onda.seaglass.audio.JavaSoundSink
import com.onda.seaglass.audio.SoundSettings
import com.onda.seaglass.audio.UserEqualizerPreset
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.ListenBrainz
import com.onda.seaglass.data.LyricsSource
import com.onda.seaglass.data.NewReleases
import com.onda.seaglass.data.SettingsSearch
import com.onda.seaglass.data.SongCache
import com.onda.seaglass.ui.Accent
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.styleShape
import com.onda.seaglass.ui.typing
import com.onda.seaglass.ui.Nav
import com.onda.seaglass.ui.PillButton
import com.onda.seaglass.ui.Route
import com.onda.seaglass.ui.SectionHeader
import com.onda.seaglass.ui.Style
import com.onda.seaglass.ui.titleWeight
import com.onda.seaglass.ui.ThinSlider
import com.onda.seaglass.update.AppUpdater
import com.onda.seaglass.WindowsIntegration
import kotlin.math.log10
import kotlinx.coroutines.launch

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(palette.style.corner(10.dp, 18.dp))).background(palette.card).padding(horizontal = 16.dp, vertical = 6.dp), content = content)
}

/** What is typed in "Cerca nelle impostazioni"; within a topic, empty when all of it is shown. */
private val LocalSettingsQuery = compositionLocalOf { "" }

/**
 * The topics of the page and what is in each, for the search. The equalizer and the pages that connect an account are shown whole.
 * A test (SettingsSearchTest) sees that no setting is missing.
 */
internal fun settingsTopics(style: Style = Style.of(Prefs.style.value)): List<Pair<String, List<String>>> = listOf(
    tr("Account") to listOf(tr("Account Seaglass")),
    tr("Ascolta insieme") to listOf(tr("Apri una stanza o entra con un codice")),
    tr("Aspetto") to listOfNotNull(
        // (Onda's colours are its own.)
        tr("Lingua"), tr("Stile dell'interfaccia"), tr("Modalità"), tr("Colori dalla copertina").takeIf { style != Style.ONDA }, tr("Colore del tema"),
    ),
    tr("Audio") to listOf(
        tr("Qualità"), tr("Volume uniforme"), tr("Livello del volume"), tr("Passaggio tra i brani"), tr("AutoMix"), tr("Dissolvenza incrociata"), tr("Mix dal vivo"),
        tr("Stile"), tr("Durata del mix"), tr("Variazione di tempo"), tr("Equalizzazione automatica"), tr("Tieni l'album intero"), tr("Mix Lab"),
        tr("Passaggio dei bassi"), tr("Dissolvenza sul beat"), tr("Stile per energia"), tr("Avanti"), tr("Segna il mix sulla barra"), tr("Radio automatica"),
        tr("Mischia persistente"), tr("Pausa quando il volume è a zero"), tr("Uscita audio"),
    ),
    tr("Modalità serata") to listOf(
        tr("Modalità serata"), tr("Segui la serata"), tr("Durata"), tr("Momento della serata"), tr("Ricomincia da Aperitivo"), tr("Riordina la coda"), tr("Riordina ora"),
    ),
    tr("Equalizzatore") to listOf(tr("I tuoi preset"), tr("Preimpostazioni")),
    tr("Suono") to listOf(tr("Crossfeed per cuffie"), tr("Correzione cuffie"), tr("Modello cuffie"), tr("Restauro alti"), tr("Modalità notte")),
    tr("Testi") to listOf(tr("Fonte dei testi"), tr("Scarica anche i testi"), tr("Testo in lettere latine")),
    tr("Last.fm") to listOf(tr("Scrobbling")),
    "ListenBrainz" to listOf(tr("Invia gli ascolti")),
    tr("Catalogo") to listOf(tr("Escludi i mix lunghi")),
    tr("Artisti nascosti") to emptyList(),
    tr("Windows") to listOf(tr("Continua nell'area di notifica"), tr("Nuove uscite"), tr("Avvia con Windows")),
    tr("Spazio") to listOf(tr("Salva i brani che ascolti"), tr("Brani in cache")),
    tr("Aggiornamenti") to listOf(tr("Installa in automatico"), tr("Cerca aggiornamenti")),
    tr("Informazioni") to listOf(tr("Consiglia Seaglass"), tr("Registro dell'app")),
)

/** Topics made of more than rows, or whose rows say something only together. */
private fun isWhole(topic: String) = topic in listOf(tr("Account"), tr("Equalizzatore"), "ListenBrainz", tr("Last.fm"), tr("Artisti nascosti"), tr("Aggiornamenti"), tr("Modalità serata"))

/** A topic with its title: while searching, only when its name or one of its settings is looked for, and then only those settings. */
@Composable
private fun Topic(title: String, content: @Composable ColumnScope.() -> Unit) {
    val query = LocalSettingsQuery.current
    val named = query.isEmpty() || SettingsSearch.matches(query, listOf(title))
    val style = LocalPalette.current.style
    val settings = remember(title, style) { settingsTopics(style).firstOrNull { it.first == title }?.second.orEmpty() }
    // (Each setting by itself, as its row is.)
    val found = settings.filter { SettingsSearch.matches(query, listOf(it)) }
    if (!named && found.isEmpty()) return
    SectionHeader(title)
    // A setting under a closed option (AutoMix's, say) has no row: the topic is shown whole.
    CompositionLocalProvider(LocalSettingsQuery provides if (named || isWhole(title) || hidesRows(title, found)) "" else query) { Group(content) }
}

/** Whether some of the settings [found] show only once another one is on. */
private fun hidesRows(topic: String, found: List<String>) = topic in listOf(tr("Audio"), tr("Suono")) && found.any { it in optionalSettings() }

private fun optionalSettings() = listOf(
    tr("Livello del volume"), tr("AutoMix"), tr("Dissolvenza incrociata"), tr("Mix dal vivo"), tr("Stile"), tr("Durata del mix"), tr("Variazione di tempo"),
    tr("Equalizzazione automatica"), tr("Tieni l'album intero"), tr("Mix Lab"), tr("Passaggio dei bassi"), tr("Dissolvenza sul beat"), tr("Stile per energia"),
    tr("Avanti"), tr("Segna il mix sulla barra"), tr("Modello cuffie"),
)

@Composable
private fun SettingsSearchField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        query, onChange, Modifier.padding(top = 14.dp).widthIn(max = 440.dp).fillMaxWidth().typing(), placeholder = { Text(tr("Cerca nelle impostazioni"), maxLines = 1) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(50),
        trailingIcon = if (query.isEmpty()) null else ({ Icon(Icons.Rounded.Close, tr("Cancella"), Modifier.clip(CircleShape).clickable { onChange("") }.padding(8.dp)) }),
    )
}

@Composable
private fun SettingRow(title: String, detail: String? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    val palette = LocalPalette.current
    val query = LocalSettingsQuery.current
    if (query.isNotEmpty() && !SettingsSearch.matches(query, listOf(title))) return
    Row(
        Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.text, fontSize = 14.sp)
            if (detail != null) Text(detail, color = palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        trailing()
    }
}

@Composable
private fun Toggle(title: String, detail: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    SettingRow(title, detail, onClick = { onChange(!checked) }) {
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent))
    }
}

/** A setting with a few choices, in a menu. */
@Composable
private fun <T> Choice(title: String, value: T, options: List<Pair<T, String>>, detail: String? = null, onSelect: (T) -> Unit) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    SettingRow(title, detail, onClick = { open = true }) {
        Box {
            Text(options.firstOrNull { it.first == value }?.second.orEmpty() + "  ▾", color = palette.secondary, fontSize = 13.sp)
            DropdownMenu(open, { open = false }) {
                options.forEach { (option, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        trailingIcon = { if (option == value) Icon(Icons.Rounded.Check, null) },
                        onClick = {
                            open = false
                            onSelect(option)
                        },
                    )
                }
            }
        }
    }
}

/** AutoMix's options (as the iPhone and Mac app's Playback settings), under the choice of AutoMix. */
@Composable
private fun AutoMixOptions(
    liveMix: Boolean, style: String, length: Int, tempoBend: String, equaliser: Boolean, keepAlbum: Boolean, skip: String,
    bass: Boolean, beatFade: Boolean, energy: Boolean, labOpen: Boolean, party: Boolean, toggleLab: () -> Unit,
) {
    val palette = LocalPalette.current
    @Composable fun Note(text: String) = Text(text, color = palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    // With Modalità serata on, the evening's moment sets how the mixes are.
    if (party) Toggle(tr("Tieni l'album intero"), null, keepAlbum) { Prefs.keepAlbum.value = it }
    else Toggle(tr("Mix dal vivo"), tr("Spento, AutoMix pianifica i mix come prima di queste opzioni."), liveMix) { Prefs.liveMix.value = it }
    if (liveMix && !party) {
        Choice(tr("Stile"), style, listOf("automatic" to tr("Automatico"), "blend" to tr("Blend"), "cut" to tr("Taglio"), "fade" to tr("Dissolvenza"))) { Prefs.mixStyle.value = it }
        Choice(tr("Durata del mix"), length, listOf(0 to tr("Breve"), 1 to tr("Normale"), 2 to tr("Lunga"))) { Prefs.mixLength.value = it }
        Choice(tr("Variazione di tempo"), tempoBend, listOf("gentle" to tr("Delicata"), "normal" to tr("Normale"), "wide" to tr("Ampia"))) { Prefs.tempoBend.value = it }
        Toggle(tr("Equalizzazione automatica"), null, equaliser) { Prefs.autoEqualiser.value = it }
        Toggle(tr("Tieni l'album intero"), null, keepAlbum) { Prefs.keepAlbum.value = it }
        SettingRow(tr("Mix Lab"), onClick = toggleLab) { Text(if (labOpen) "▾" else "▸", color = palette.secondary, fontSize = 13.sp) }
        if (labOpen) {
            Toggle(tr("Passaggio dei bassi"), null, bass) { Prefs.labBass.value = it }
            Toggle(tr("Dissolvenza sul beat"), null, beatFade) { Prefs.labBeatFade.value = it }
            Toggle(tr("Stile per energia"), null, energy) { Prefs.labEnergy.value = it }
            Note(tr("Passaggio dei bassi: nei mix a tempo i bassi passano da un brano all'altro su un battere. Dissolvenza sul beat: le dissolvenze partono dal primo tempo di una battuta. Stile per energia: se l'energia sale il brano nuovo si apre, se scende quello in corso si allontana."))
        }
        Note(tr("Stile: Automatico sceglie il meglio (a tempo, filtrato, taglio, dissolvenza); Blend sovrappone i brani sul ritmo; Taglio passa sul primo tempo della battuta; Dissolvenza sfuma. Breve: fino a 8 battute. Normale: fino a 16. Lunga: fino a 32, quando i due brani tengono il tempo così a lungo. Variazione di tempo: quanto possono distare i tempi dei due brani per un mix a tempo (4, 8 o 12 %). Con l'equalizzazione automatica bassi, medi, alti e filtri passano da un brano all'altro; spenta, cambiano solo i volumi. Tieni l'album intero lascia come sono i brani di un album ascoltato in ordine."))
    }
    Choice(
        tr("Avanti"), skip, listOf("cut" to tr("Taglio"), "quick" to tr("Mix veloce"), "onBeat" to tr("Mix a tempo")),
        detail = tr("Avanti: Taglio passa subito al brano successivo; Mix veloce lo fa entrare in tre secondi; Mix a tempo lo fa entrare in una battuta, dal primo tempo della prossima."),
    ) { Prefs.skipMix.value = it }
}

/** Modalità serata, as on the iPhone: on or off, the evening's moment, and the queue's order. */
@Composable
private fun PartySection(unlocked: Boolean) {
    val palette = LocalPalette.current
    @Composable fun Note(text: String) = Text(text, color = palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    val chosen by Prefs.partyOn.state.collectAsState()
    val automatic by Prefs.partyAutomatic.state.collectAsState()
    val hours by Prefs.partyHours.state.collectAsState()
    val phase by Prefs.partyPhase.state.collectAsState()
    val reorder by Prefs.partyReorder.state.collectAsState()
    val start by Prefs.partyStart.state.collectAsState()
    val status by PartySession.status.collectAsState()
    val on = chosen && unlocked
    val now = remember(chosen, automatic, hours, phase, start) { PartyMode.phase(Prefs.party, System.currentTimeMillis()) }
    Toggle(
        tr("Modalità serata"),
        tr("Spinge AutoMix come un DJ che costruisce una serata intera: l'ordine dei brani e la durata dei mix cambiano con il momento della serata. Spenta, AutoMix resta com'è. Accesa, tra i brani suona sempre AutoMix, qualunque cosa sia scelta in Transizioni."),
        on,
    ) { if (it && !unlocked) Nav.premium = tr("AutoMix") else PartySession.setOn(it) }
    Toggle(
        tr("Segui la serata"), tr("Segui la serata: all'inizio Aperitivo, poi Pista, e nell'ultimo quarto Picco, che resta finché non la spegni."), automatic,
    ) { Prefs.partyAutomatic.value = it }
    if (automatic) {
        Choice(tr("Durata"), hours, PartyMode.HOURS.map { it to tr("%lld h", it) }) { PartySession.setHours(it) }
        if (on) SettingRow(tr("Adesso")) { Text(now.title, color = palette.secondary, fontSize = 13.sp) }
        if (on) SettingRow(tr("Ricomincia da Aperitivo"), onClick = { PartySession.restartArc() })
    } else {
        Choice(tr("Momento della serata"), phase, PartyPhase.entries.map { it.key to it.title }) { Prefs.partyPhase.value = it }
    }
    Note(now.description)
    Toggle(
        tr("Riordina la coda"),
        tr("I prossimi brani vengono messi in ordine come in un set: BPM vicini, tonalità compatibili ed energia che sale a ondate. Il prossimo brano e quelli aggiunti con Riproduci dopo restano dove sono, e così i brani non ancora analizzati. Spento, la coda resta com'è."),
        reorder,
    ) { Prefs.partyReorder.value = it }
    if (on) SettingRow(tr("Riordina ora"), status.text, onClick = { if (status !is PartyStatus.Analysing) PartySession.reorderNow() })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPage() {
    val palette = LocalPalette.current
    val language by Prefs.language.state.collectAsState()
    val theme by Prefs.theme.state.collectAsState()
    val accent by Prefs.accent.state.collectAsState()
    val coverColors by Prefs.coverColors.state.collectAsState()
    val styleKey by Prefs.style.state.collectAsState()
    val style = Style.of(styleKey)
    val quality by Prefs.quality.state.collectAsState()
    val normalize by Prefs.normalizeVolume.state.collectAsState()
    val volumeLevel by Prefs.volumeLevel.state.collectAsState()
    val chosenTransition by Prefs.transition.state.collectAsState()
    val premiumEnabled by Account.premiumEnabled.collectAsState()
    val signedIn by Account.signedIn.collectAsState()
    val details by Account.details.collectAsState()
    val unlocked = remember(premiumEnabled, signedIn, details) { Account.unlocks() }
    // What plays, as on the iPhone: AutoMix without Premium (one that has ended, say) is a crossfade.
    val partyOn by Prefs.partyOn.state.collectAsState()
    val party = partyOn && unlocked
    val transition = if (party) "automix" else if (chosenTransition == "automix" && !unlocked) "crossfade" else chosenTransition
    val crossfade by Prefs.crossfadeSeconds.state.collectAsState()
    val liveMix by Prefs.liveMix.state.collectAsState()
    val mixStyle by Prefs.mixStyle.state.collectAsState()
    val mixLength by Prefs.mixLength.state.collectAsState()
    val tempoBend by Prefs.tempoBend.state.collectAsState()
    val autoEqualiser by Prefs.autoEqualiser.state.collectAsState()
    val keepAlbum by Prefs.keepAlbum.state.collectAsState()
    val skipMix by Prefs.skipMix.state.collectAsState()
    val labBass by Prefs.labBass.state.collectAsState()
    val labBeatFade by Prefs.labBeatFade.state.collectAsState()
    val labEnergy by Prefs.labEnergy.state.collectAsState()
    val transitionMark by Prefs.transitionMark.state.collectAsState()
    val autoRadio by Prefs.autoRadio.state.collectAsState()
    var labOpen by remember { mutableStateOf(false) }
    val device by Prefs.outputDevice.state.collectAsState()
    val tray by Prefs.keepPlayingInTray.state.collectAsState()
    val autostart by Prefs.startWithWindows.state.collectAsState()
    val autoUpdate by Prefs.autoUpdate.state.collectAsState()
    val skipMixes by Prefs.skipLongMixes.state.collectAsState()
    val update by AppUpdater.state.collectAsState()
    var notesFor by remember { mutableStateOf<AppUpdater.State.Ready?>(null) }
    var languageChanged by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    Page {
        Text(tr("Impostazioni"), fontSize = 34.sp, fontWeight = palette.titleWeight, color = palette.text)
        SettingsSearchField(query) { query = it }
        CompositionLocalProvider(LocalSettingsQuery provides query.trim()) {

        Topic(tr("Account")) {
            SettingRow(
                if (signedIn) details?.name ?: details?.email ?: tr("Account Seaglass") else tr("Account Seaglass"),
                if (signedIn) details?.email else tr("Accedi per sincronizzare la libreria con iPhone, iPad e Mac."),
                onClick = { Nav.open(Route.Account) },
            ) { Icon(Icons.Rounded.AccountCircle, null, tint = palette.accent) }
        }

        Topic(tr("Ascolta insieme")) {
            SettingRow(tr("Apri una stanza o entra con un codice"), tr("Una stanza con un link: lo stesso brano nello stesso momento, ognuno sul suo dispositivo."), onClick = { Nav.openRoom() }) {
                Icon(Icons.Rounded.Group, null, tint = palette.accent)
            }
        }

        Topic(tr("Aspetto")) {
            Choice(tr("Lingua"), language, listOf<Pair<String?, String>>(null to tr("Sistema")) + L10n.supported.map { it to languageName(it) }) {
                Prefs.language.value = it
                languageChanged = true
            }
            if (languageChanged) Text(tr("La lingua cambia al prossimo avvio di Seaglass."), color = palette.accent, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
            // As the iPhone's Aspetto: the style, light or dark, and the theme's colour (fixed in the flat styles).
            Choice(
                tr("Stile dell'interfaccia"), style, Style.entries.map { it to it.title },
                detail = when (style) {
                    Style.SEAGLASS -> tr("Seaglass è in vetro, nel colore del tema: la libreria e il player galleggiano sulla pagina.")
                    Style.CLASSIC -> tr("Classico è piatto, in verde, come le app di streaming più diffuse: la libreria a sinistra, la pagina al centro e il player in basso.")
                    Style.ONDA -> tr("Onda ha la stessa disposizione di Classico, con un aspetto tutto suo: i colori del mare (acquamarina, blu e viola), onde dietro le pagine e forme arrotondate.")
                },
            ) { Prefs.style.value = it.key }
            Choice(
                tr("Modalità"), theme, listOf("system" to tr("Automatica"), "light" to tr("Chiara"), "dark" to tr("Scura")),
                detail = tr("Automatica segue Windows, chiara o scura."),
            ) { Prefs.theme.value = it }
            // Onda's pages keep the sea's colours.
            if (style != Style.ONDA) {
                Toggle(tr("Colori dalla copertina"), tr("Le pagine prendono i colori della copertina di playlist, album e artisti."), coverColors) { Prefs.coverColors.value = it }
            }
            SettingRow(
                tr("Colore del tema"),
                when (style) {
                    Style.SEAGLASS -> null
                    Style.CLASSIC -> tr("Nello stile Classico il colore è il verde.")
                    Style.ONDA -> tr("Nello stile Onda il colore è l'acquamarina.")
                },
            ) {
                Row(Modifier.alpha(if (style.isFlat) 0.4f else 1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Accent.entries.forEach { option ->
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(option.color).clickable(enabled = !style.isFlat) { Prefs.accent.value = option.key },
                            contentAlignment = Alignment.Center,
                        ) { if (option.key == accent) Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = if (option.color.luminance() > 0.4f) Color.Black else Color.White) }
                    }
                }
            }
        }

        Topic(tr("Audio")) {
            Choice(
                tr("Qualità"), quality,
                listOf("max" to tr("Massima"), "high" to tr("Alta"), "medium" to tr("Media"), "low" to tr("Risparmio dati")),
            ) { Prefs.quality.value = it }
            Toggle(tr("Volume uniforme"), tr("Tutti i brani allo stesso volume, come su iPhone."), normalize) { Prefs.normalizeVolume.value = it }
            if (normalize) Choice(
                tr("Livello del volume"), volumeLevel,
                listOf("loud" to tr("Volume forte"), "normal" to tr("Volume normale"), "quiet" to tr("Volume basso")),
                detail = tr("Con Livello del volume i brani più forti scendono a -11 LUFS (Volume forte), a -14 LUFS come su YouTube (Volume normale) o a -19 LUFS (Volume basso); quelli più bassi restano come sono."),
            ) { Prefs.volumeLevel.value = it }
            Choice(
                tr("Passaggio tra i brani"), transition,
                listOf("none" to tr("Senza pause"), "crossfade" to tr("Dissolvenza incrociata"), "automix" to tr("AutoMix") + " · " + tr("Beta") + if (unlocked) "" else " · Premium"),
                detail = when {
                    party -> tr("Modalità serata è accesa e usa sempre AutoMix. Se scegli un'altra transizione, si spegne.")
                    transition == "automix" -> tr("AutoMix sceglie come passare da un brano all'altro, a tempo come un DJ quando il ritmo lo permette.")
                    !unlocked -> tr("%@ fa parte di Premium.", tr("AutoMix"))
                    else -> null
                },
            ) {
                // AutoMix is a Premium feature, as on the iPhone.
                if (it == "automix" && !Account.unlocks()) Nav.premium = tr("AutoMix") else {
                    if (it != "automix") PartySession.setOn(false)
                    Prefs.transition.value = it
                }
            }
            if (transition == "crossfade") {
                SettingRow(tr("Dissolvenza incrociata: %lld s", crossfade.toInt())) {
                    ThinSlider(crossfade.toFloat(), 1f..12f, Modifier.width(220.dp), step = 1f) { Prefs.crossfadeSeconds.value = it.toDouble() }
                }
            }
            if (transition == "automix") AutoMixOptions(
                liveMix, mixStyle, mixLength, tempoBend, autoEqualiser, keepAlbum, skipMix, labBass, labBeatFade, labEnergy, labOpen, party,
            ) { labOpen = !labOpen }
            if (transition != "none") Toggle(
                tr("Segna il mix sulla barra"), tr("Quando si avvicina, la barra di avanzamento del player mostra dove avverrà il mix."), transitionMark,
            ) { Prefs.transitionMark.value = it }
            Toggle(tr("Radio automatica"), tr("Quando la coda finisce, continua con brani simili."), autoRadio) { Prefs.autoRadio.value = it }
            val persistent by Prefs.persistentShuffle.state.collectAsState()
            Toggle(
                tr("Mischia persistente"),
                tr("Con la riproduzione casuale, quando la coda finisce i suoi brani ricominciano in un ordine nuovo, al posto della radio automatica."), persistent,
            ) { Prefs.persistentShuffle.value = it }
            val atZero by Prefs.pauseAtZeroVolume.state.collectAsState()
            Toggle(tr("Pausa quando il volume è a zero"), tr("Mette in pausa quando abbassi del tutto il volume, e riprende quando lo rialzi."), atZero) { Prefs.pauseAtZeroVolume.value = it }
            Choice(tr("Uscita audio"), device, listOf<Pair<String?, String>>(null to tr("Predefinita di Windows")) + JavaSoundSink.devices().map { it to it }) {
                Prefs.outputDevice.value = it
                Player.engine.reopenOutput()
            }
        }

        Topic(tr("Modalità serata")) { PartySection(unlocked) }

        Topic(tr("Equalizzatore")) { EqualizerSection() }

        Topic(tr("Suono")) { SoundSection() }

        Topic(tr("Testi")) {
            val source by Prefs.lyricsSource.state.collectAsState()
            val saveLyrics by Prefs.saveLyrics.state.collectAsState()
            Choice(
                tr("Fonte dei testi"), source, LyricsSource.entries.map { it.key to it.title },
                detail = tr("Automatica cerca su LRCLIB, che ha i testi a tempo, anche parola per parola, e poi su YouTube Music. Per un singolo brano puoi scegliere un'altra versione sotto il suo testo."),
            ) { Prefs.lyricsSource.value = it }
            Toggle(tr("Scarica anche i testi"), tr("I testi dei brani scaricati restano sul dispositivo e si leggono anche senza connessione."), saveLyrics) { Prefs.saveLyrics.value = it }
            val latin by Prefs.latinLyrics.state.collectAsState()
            Toggle(tr("Testo in lettere latine"), tr("Sotto le righe in cirillico, greco e coreano, come si leggono."), latin) { Prefs.latinLyrics.value = it }
        }

        Topic(tr("Last.fm")) { LastFMSettings() }

        Topic("ListenBrainz") { ListenBrainzSettings() }

        Topic(tr("Catalogo")) {
            Toggle(tr("Escludi i mix lunghi"), tr("Le compilation di oltre 20 minuti caricate come brani restano fuori da ricerche e consigli."), skipMixes) { Prefs.skipLongMixes.value = it }
        }

        Topic(tr("Artisti nascosti")) { HiddenArtistsSettings() }

        Topic(tr("Windows")) {
            Toggle(tr("Continua nell'area di notifica"), tr("Chiudendo la finestra la musica continua: Seaglass resta accanto all'orologio."), tray) { Prefs.keepPlayingInTray.value = it }
            val releases by Prefs.newReleases.state.collectAsState()
            Toggle(
                tr("Nuove uscite"),
                tr("Una notifica quando esce un album o un singolo degli artisti che ascolti di più. Seaglass guarda le loro pagine una volta al giorno."), releases,
            ) {
                Prefs.newReleases.value = it
                NewReleases.start()
            }
            Toggle(tr("Avvia con Windows"), null, autostart) {
                Prefs.startWithWindows.value = it
                WindowsIntegration.setAutostart(it)
            }
        }

        Topic(tr("Spazio")) {
            val heard by Prefs.saveWhatPlays.state.collectAsState()
            Toggle(
                tr("Salva i brani che ascolti"),
                tr("Scarica i brani che ascolti per almeno metà. Occupano spazio: li trovi tra i brani scaricati, dove puoi eliminarli."), heard,
            ) { Prefs.saveWhatPlays.value = it }
            var cache by remember { mutableStateOf(SongCache.bytes) }
            SettingRow(tr("Brani in cache"), formatBytes(cache)) {
                PillButton(tr("Svuota")) {
                    SongCache.clear()
                    cache = SongCache.bytes
                }
            }
        }

        Topic(tr("Aggiornamenti")) {
            Toggle(tr("Installa in automatico"), tr("Seaglass cerca una nuova versione ogni ora e la installa da sola quando la finestra è chiusa e non c'è musica, oppure quando esci."), autoUpdate) { Prefs.autoUpdate.value = it }
            SettingRow(
                tr("Versione %@", BuildConfig.VERSION),
                when (val current = update) {
                    AppUpdater.State.Idle -> null
                    AppUpdater.State.Checking -> tr("Ricerca in corso…")
                    AppUpdater.State.UpToDate -> tr("Seaglass è aggiornato.")
                    is AppUpdater.State.Downloading -> tr("Download della versione %@…", current.version)
                    is AppUpdater.State.Ready -> tr("La versione %@ è pronta.", current.version)
                    is AppUpdater.State.Failed -> current.message
                },
            ) {
                when (val current = update) {
                    is AppUpdater.State.Ready -> PillButton(tr("Riavvia e aggiorna"), prominent = true) {
                        if (AppUpdater.installNow()) WindowsIntegration.quit()
                    }
                    is AppUpdater.State.Downloading -> LinearProgressIndicator(progress = { current.progress }, Modifier.width(140.dp))
                    else -> PillButton(tr("Cerca aggiornamenti")) { AppUpdater.check() }
                }
            }
            // As on the iPhone: what the version waiting to be installed changes, before restarting for it.
            (update as? AppUpdater.State.Ready)?.takeIf { it.notes.isNotBlank() }?.let { ready ->
                SettingRow(tr("Novità della %@", ready.version), onClick = { notesFor = ready }) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp), tint = LocalPalette.current.accent)
                }
            }
        }
        notesFor?.let { ready -> ReleaseNotesDialog(ready.version, ready.notes) { notesFor = null } }

        val invitation = androidx.compose.ui.platform.LocalClipboardManager.current
        Topic(tr("Informazioni")) {
            SettingRow("Seaglass ${BuildConfig.VERSION}", tr("Seaglass non è un'app ufficiale e non è affiliata a YouTube o Google."))
            SettingRow(tr("Consiglia Seaglass"), com.onda.seaglass.core.Sharing.HOST) {
                PillButton(tr("Copia messaggio")) {
                    invitation.setText(androidx.compose.ui.text.AnnotatedString(com.onda.seaglass.core.Sharing.invitation()))
                    Nav.toast(tr("Copiato: incollalo dove vuoi."))
                }
            }
            // What the app noted (songs that couldn't play, AutoMix's choices), to send when something goes wrong.
            SettingRow(tr("Registro dell'app"), tr("Se qualcosa non va, invia questo file insieme a uno screenshot.")) {
                PillButton(tr("Apri cartella")) {
                    runCatching { java.awt.Desktop.getDesktop().open(com.onda.seaglass.core.Log.file.parentFile) }
                }
            }
        }
        if (query.isNotBlank() && settingsTopics().none { (title, settings) -> (listOf(title) + settings).any { SettingsSearch.matches(query, listOf(it)) } }) {
            Text(tr("Nessuna impostazione trovata"), color = palette.secondary, fontSize = 15.sp, modifier = Modifier.padding(top = 18.dp))
        }
        }
    }
}

private fun languageName(code: String): String {
    val locale = java.util.Locale.forLanguageTag(if (code == "zh-Hans") "zh-CN" else code)
    return locale.getDisplayLanguage(locale).replaceFirstChar { it.uppercase() }
}

/** The equalizer, in Settings as on the iPhone: on or off, the curve, the six bands and Spotify's presets. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EqualizerSection() {
    val palette = LocalPalette.current
    val state by Equalizer.state.collectAsState()
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Toggle(tr("Equalizzatore"), if (state.isOn) state.title else tr("Disattivato"), state.isOn) { Equalizer.setOn(it) }
        val gains = state.gains
        // As Spotify's: the six bands as points on a curve, each dragged up or down (or clicked
        // where it should go); the gain over the point while it moves.
        var dragging by remember { mutableStateOf<Int?>(null) }
        val line = if (state.isOn) palette.accent else palette.tertiary
        BoxWithConstraints(Modifier.fillMaxWidth().height(200.dp).padding(top = 8.dp).clip(styleShape(8.dp, 14.dp)).background(palette.page)) {
            val bandAt = { x: Float, width: Float -> ((x / width) * EqualizerBands.COUNT).toInt().coerceIn(0, EqualizerBands.COUNT - 1) }
            fun gainAt(y: Float, height: Float): Float {
                val zero = height / 2
                return ((zero - y) / (zero * 0.8f) * EqualizerBands.LIMIT).coerceIn(-EqualizerBands.LIMIT, EqualizerBands.LIMIT)
            }
            fun set(band: Int, gain: Float) {
                if (!Equalizer.state.value.isOn) Equalizer.setOn(true)
                // Whole half-decibels, and 0 easy to land on.
                val rounded = Math.round(gain * 2) / 2f
                Equalizer.setGain(band, if (kotlin.math.abs(rounded) < 0.5f) 0f else rounded)
            }
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { offset -> set(bandAt(offset.x, size.width.toFloat()), gainAt(offset.y, size.height.toFloat())) }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset -> dragging = bandAt(offset.x, size.width.toFloat()) },
                            onDragEnd = { dragging = null },
                            onDragCancel = { dragging = null },
                        ) { change, _ ->
                            dragging?.let { band -> set(band, gainAt(change.position.y, size.height.toFloat())) }
                            change.consume()
                        }
                    },
            ) {
                val zero = size.height / 2
                val step = size.width / EqualizerBands.COUNT
                val points = (0 until EqualizerBands.COUNT).map { band ->
                    Offset(step * (band + 0.5f), zero - gains[band] / EqualizerBands.LIMIT * zero * 0.8f)
                }
                // The grid: 0 dB across, and each band's line.
                drawLine(palette.separator, Offset(0f, zero), Offset(size.width, zero), strokeWidth = 1.5f)
                points.forEach { drawLine(palette.separator, Offset(it.x, 12f), Offset(it.x, size.height - 12f)) }
                // A smooth line through the points, the space under it filled.
                val curve = Path()
                curve.moveTo(0f, points.first().y)
                curve.lineTo(points.first().x, points.first().y)
                for (i in 1 until points.size) {
                    val a = points[i - 1]
                    val b = points[i]
                    val middle = (a.x + b.x) / 2
                    curve.cubicTo(middle, a.y, middle, b.y, b.x, b.y)
                }
                curve.lineTo(size.width, points.last().y)
                val fill = Path().apply {
                    addPath(curve)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.35f), line.copy(alpha = 0.02f))))
                drawPath(curve, line, style = Stroke(width = 3f))
                points.forEachIndexed { band, point ->
                    drawCircle(Color.White, radius = if (dragging == band) 10f else 7f, center = point)
                    drawCircle(line, radius = if (dragging == band) 10f else 7f, center = point, style = Stroke(width = 2f))
                }
            }
            // The gains over the points, the frequencies under them.
            Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 4.dp)) {
                for (band in 0 until EqualizerBands.COUNT) {
                    Text(EqualizerBands.labels[band] + " Hz", color = palette.secondary, fontSize = 11.sp, maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
            Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(top = 4.dp)) {
                for (band in 0 until EqualizerBands.COUNT) {
                    Text("%+.1f dB".format(gains[band]), color = if (dragging == band) palette.text else palette.tertiary, fontSize = 11.sp, maxLines = 1,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
        }
        // As the iPhone's: the curve playing saved under a name, the saved curves (renamed or deleted from
        // their menu), then Spotify's presets.
        var naming by remember { mutableStateOf<String?>(null) }
        var renamingId by remember { mutableStateOf<String?>(null) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.userPreset == null) tr("Trascina un punto in su o in giù per creare il tuo equalizzatore.")
                else tr("Trascina un punto per modificare questo preset: le modifiche vengono salvate da sole."),
                color = palette.secondary, fontSize = 12.sp, modifier = Modifier.weight(1f),
            )
            PillButton(tr("Salva come preset"), Icons.Rounded.AddCircleOutline) {
                renamingId = null
                naming = UserEqualizerPreset.suggestedName(state.userPresets)
            }
        }
        if (state.userPresets.isNotEmpty()) {
            Text(tr("I tuoi preset"), color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.userPresets.forEach { preset ->
                    val selected = state.isOn && state.userPresetId == preset.id
                    var menu by remember(preset.id) { mutableStateOf(false) }
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(if (selected) palette.accent else palette.cardHover)
                            .clickable { Equalizer.selectUserPreset(preset.id) }.padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(preset.name, color = if (selected) palette.onAccent else palette.text, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                        Box {
                            Icon(
                                Icons.Rounded.MoreVert, tr("Altro"), Modifier.padding(start = 2.dp).size(26.dp).clip(CircleShape).clickable { menu = true }.padding(4.dp),
                                tint = if (selected) palette.onAccent else palette.secondary,
                            )
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text(tr("Rinomina")) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = {
                                    menu = false
                                    renamingId = preset.id
                                    naming = preset.name
                                })
                                DropdownMenuItem(text = { Text(tr("Elimina")) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = {
                                    menu = false
                                    Equalizer.deleteUserPreset(preset.id)
                                })
                            }
                        }
                    }
                }
            }
        }
        naming?.let { current ->
            AlertDialog(
                onDismissRequest = { naming = null },
                title = { Text(if (renamingId == null) tr("Salva come preset") else tr("Rinomina preset")) },
                text = { OutlinedTextField(current, { naming = it }, label = { Text(tr("Nome")) }, singleLine = true, modifier = Modifier.typing()) },
                confirmButton = {
                    TextButton(enabled = UserEqualizerPreset.cleaned(current) != null, onClick = {
                        renamingId?.let { Equalizer.renameUserPreset(it, current) } ?: Equalizer.saveCurve(current)
                        naming = null
                    }) { Text(tr("Salva")) }
                },
                dismissButton = { TextButton(onClick = { naming = null }) { Text(tr("Annulla")) } },
            )
        }
        Text(tr("Preimpostazioni"), color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EqualizerPreset.entries.filter { it != EqualizerPreset.CUSTOM || Equalizer.state.value.custom.any { gain -> gain != 0f } }.forEach { preset ->
                val selected = state.isOn && state.userPresetId == null && state.preset == preset
                Text(
                    preset.title,
                    color = if (selected) palette.onAccent else palette.text,
                    fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) palette.accent else palette.cardHover)
                        .clickable { Equalizer.select(preset) }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * Seaglass's own sound, as the iPhone's "Suono": the crossfeed, the headphone correction with its model, the
 * treble restoration and the night mode. Loudness dinamica, which follows the device's volume, and the car
 * mode are left out, as on a Mac.
 */
@Composable
private fun SoundSection() {
    val palette = LocalPalette.current
    val crossfeed by Prefs.crossfeed.state.collectAsState()
    val correction by Prefs.headphoneCorrection.state.collectAsState()
    val treble by Prefs.restoreTreble.state.collectAsState()
    val night by Prefs.nightMode.state.collectAsState()
    val profile by SoundSettings.profile.collectAsState()
    val choice by SoundSettings.choice.collectAsState()
    Toggle(tr("Crossfeed per cuffie"), tr("Porta un po' di ogni canale nell'altro orecchio, come dalle casse: meno stanchezza con i dischi in cui uno strumento suona da un lato solo."), crossfeed) {
        Prefs.crossfeed.value = it
    }
    Toggle(tr("Correzione cuffie"), null, correction) { Prefs.headphoneCorrection.value = it }
    if (correction) {
        val options = listOf(SoundSettings.AUTOMATIC to tr("Riconosci dal nome"), SoundSettings.NO_CORRECTION to tr("Nessuna correzione")) +
            HeadphoneProfile.all.map { it.id to it.name }
        Choice(tr("Modello cuffie"), choice, options, detail = profile?.name ?: tr("Non riconosciute")) { SoundSettings.choose(it) }
        Text(
            tr("Le curve vengono da AutoEq e dalle misure che riporta (oratory1990, Rtings e altri): portano ogni modello verso la risposta che la maggior parte degli ascoltatori preferisce. La scelta vale per queste cuffie e viene ricordata."),
            color = palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp),
        )
    }
    Toggle(tr("Restauro alti"), null, treble) { Prefs.restoreTreble.value = it }
    Toggle(tr("Modalità notte"), null, night) { Prefs.nightMode.value = it }
    Text(
        tr("Correzione cuffie rende neutro il suono del tuo modello di cuffie, con le misure pubblicate da AutoEq. Restauro alti ricrea gli acuti che lo streaming a 128 kbps taglia sopra i 16 kHz, solo quando mancano. Modalità notte avvicina i passaggi piano e quelli forti, per ascoltare a basso volume senza sobbalzi."),
        color = palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
    )
}

internal fun dateTime(time: Long): String = java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault())
    .format(java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT).withLocale(L10n.locale))

@Composable
fun AccountPage() {
    val palette = LocalPalette.current
    val signedIn by Account.signedIn.collectAsState()
    val details by Account.details.collectAsState()
    val sync by Account.sync.collectAsState()
    val lastSync by Account.lastSync.collectAsState()
    val error by Account.error.collectAsState()
    val waiting by Account.waiting.collectAsState()
    val premiumEnabled by Account.premiumEnabled.collectAsState()
    val trialError by Account.trialError.collectAsState()
    // The trial may have been started, or have ended, since the account was last read.
    LaunchedEffect(signedIn) { if (signedIn) Account.refreshNow() }
    Page {
        Text(tr("Account Seaglass"), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = palette.text)
        if (!signedIn) {
            Text(
                tr("Con un account la libreria (brani preferiti, playlist e cronologia) è la stessa su iPhone, iPad, Mac e Windows."),
                color = palette.secondary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 14.dp),
            )
            PillButton(tr("Accedi o crea un account"), prominent = true) { Account.signIn() }
            if (waiting) Text(tr("Completa l'accesso nel browser: Seaglass si aggiorna da solo."), color = palette.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
            return@Page
        }
        Group {
            SettingRow(details?.name ?: details?.email ?: "", details?.email)
            val trial = details?.trial
            val premium = details?.premium == true
            SettingRow(tr("Piano"), if (premium) "Seaglass Premium" else tr("Gratuito")) {
                // Premium is bought on the website; during the free trial too, for who wants to go on.
                if (premiumEnabled && (!premium || trial?.active == true)) PillButton(tr("Passa a Premium")) { Account.openAccountPage(premium = true) }
            }
            if (premium && trial?.active == true) SettingRow(tr("Prova gratuita fino al"), dateTime(trial.endsAt))
            if (premiumEnabled && !premium && trial?.available == true) {
                SettingRow(
                    tr("Prova gratis per %lld giorni", trial.days),
                    trialError ?: tr("Nessuna carta, nessun rinnovo: dopo %lld giorni la prova finisce da sola.", trial.days),
                ) { PillButton(tr("Prova gratis"), prominent = true) { Account.startTrial() } }
            }
            if (premiumEnabled && !premium && trial?.ended == true) SettingRow(tr("La tua prova gratuita è finita."))
            SettingRow(
                tr("Sincronizzazione"),
                when (val current = sync) {
                    Account.Sync.Syncing -> tr("Sincronizzazione in corso…")
                    is Account.Sync.Failed -> current.message
                    Account.Sync.Idle -> lastSync?.let { tr("Ultima sincronizzazione: %@", dateTime(it)) }
                },
            ) { PillButton(tr("Sincronizza ora")) { Account.syncNow() } }
        }
        Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(tr("Gestisci account")) { Account.openAccountPage() }
            PillButton(tr("Esci")) { Account.signOut() }
        }
    }
}

/** Last.fm, as on the iPhone: the user's own API key, then the account authorised in the browser. */
@Composable
private fun LastFMSettings() {
    val palette = LocalPalette.current
    val username by com.onda.seaglass.data.LastFM.username.collectAsState()
    val pending by com.onda.seaglass.data.LastFM.pending.collectAsState()
    val scrobbling by com.onda.seaglass.data.LastFM.scrobbling.state.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(!com.onda.seaglass.data.LastFM.hasCredentials) }
    var key by remember { mutableStateOf(com.onda.seaglass.data.LastFM.apiKey) }
    var secret by remember { mutableStateOf("") }
    var waiting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    if (username != null) {
        SettingRow(tr("Account"), username)
        Toggle(tr("Scrobbling"), tr("Serve una API key gratuita di Last.fm. Un brano viene registrato dopo metà ascolto o 4 minuti."), scrobbling) {
            com.onda.seaglass.data.LastFM.scrobbling.value = it
        }
        if (pending > 0) SettingRow(tr("Scrobble in attesa"), pending.toString())
        SettingRow(tr("Disconnetti"), onClick = { com.onda.seaglass.data.LastFM.signOut() })
        return
    }
    if (editing) {
        androidx.compose.material3.OutlinedTextField(key, { key = it }, label = { Text(tr("API key")) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).typing())
        androidx.compose.material3.OutlinedTextField(
            secret, { secret = it }, label = { Text(tr("Shared secret")) }, singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).typing(),
        )
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(tr("Salva chiavi"), prominent = true) {
                if (key.isNotBlank() && secret.isNotBlank()) {
                    com.onda.seaglass.data.LastFM.saveCredentials(key, secret)
                    secret = ""
                    editing = false
                }
            }
            PillButton(tr("Crea una API key su last.fm")) { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI("https://www.last.fm/api/account/create")) } }
        }
        return
    }
    SettingRow(tr("Connetti account Last.fm"), if (waiting) tr("Consenti l'accesso a Seaglass nella pagina di Last.fm aperta nel browser, poi torna qui e fai clic su OK.") else error, onClick = {
        error = null
        scope.launch {
            runCatching { com.onda.seaglass.data.LastFM.beginAuth() }
                .onSuccess { url ->
                    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
                    waiting = true
                }
                .onFailure { error = it.message }
        }
    }) {
        if (waiting) PillButton(tr("OK"), prominent = true) {
            scope.launch {
                runCatching { com.onda.seaglass.data.LastFM.completeAuth() }.onFailure { error = it.message }
                waiting = false
            }
        }
    }
    SettingRow(tr("Modifica chiavi API"), onClick = { editing = true })
}

/** ListenBrainz: the token of the user's own page there. */
@Composable
private fun ListenBrainzSettings() {
    val palette = LocalPalette.current
    val username by ListenBrainz.username.collectAsState()
    val pending by ListenBrainz.pending.collectAsState()
    val sending by ListenBrainz.sending.collectAsState()
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val about = tr("ListenBrainz è un registro degli ascolti libero e gratuito, un'alternativa a Last.fm: si possono usare insieme. Un brano viene registrato dopo metà ascolto o 4 minuti.")
    if (username != null) {
        SettingRow(tr("Account"), username)
        Toggle(tr("Invia gli ascolti"), about, sending) { ListenBrainz.setSending(it) }
        if (pending > 0) SettingRow(tr("Ascolti in attesa"), pending.toString())
        SettingRow(tr("Disconnetti"), onClick = { ListenBrainz.disconnect() })
        return
    }
    androidx.compose.material3.OutlinedTextField(
        token, { token = it; error = null }, label = { Text(tr("Token utente")) }, singleLine = true, isError = error != null,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).typing(),
    )
    Text(error ?: about, color = if (error != null) MaterialTheme.colorScheme.error else palette.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton(tr("Connetti"), prominent = true) {
            if (token.isNotBlank() && !busy) {
                busy = true
                error = null
                scope.launch {
                    runCatching { ListenBrainz.connect(token) }.onSuccess { token = "" }.onFailure { error = it.message ?: tr("Risposta non valida da ListenBrainz.") }
                    busy = false
                }
            }
        }
        PillButton(tr("Apri la pagina con il tuo token")) { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(ListenBrainz.TOKEN_PAGE)) } }
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
    }
}

/** The artists left out of radios, mixes and suggestions, each to bring back. */
@Composable
private fun HiddenArtistsSettings() {
    val names by HiddenArtists.names.collectAsState()
    if (names.isEmpty()) SettingRow(tr("Nessun artista nascosto"), tr("Per nasconderne uno, apri il menu ··· di un suo brano."))
    names.forEach { name -> SettingRow(name) { PillButton(tr("Mostra di nuovo")) { HiddenArtists.show(name) } } }
    if (names.isNotEmpty()) {
        Text(tr("Restano fuori da radio, mix e consigli. Album, playlist e ricerche che apri tu li suonano come sempre."), color = LocalPalette.current.secondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    }
}

/** "Novità della …": the notes of the version that is ready, in a dialog, with its headings and bullets. */
@Composable
private fun ReleaseNotesDialog(version: String, notes: String, onDismiss: () -> Unit) {
    val palette = LocalPalette.current
    val blocks = remember(notes) { com.onda.seaglass.update.ReleaseNoteBlock.parse(notes) }
    fun styled(text: String) = androidx.compose.ui.text.buildAnnotatedString {
        com.onda.seaglass.update.ReleaseNoteBlock.spans(text).forEach { (part, bold) ->
            if (bold) withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Novità della %@", version)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                blocks.forEach { block ->
                    when (block) {
                        is com.onda.seaglass.update.ReleaseNoteBlock.Heading ->
                            Text(block.text, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        is com.onda.seaglass.update.ReleaseNoteBlock.Bullet -> Row(Modifier.padding(start = (block.level * 16).dp)) {
                            Text("•", color = palette.secondary, fontSize = 14.sp, modifier = Modifier.width(14.dp))
                            Text(styled(block.text), color = palette.text, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                        is com.onda.seaglass.update.ReleaseNoteBlock.Paragraph ->
                            Text(styled(block.text), color = palette.text, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); if (AppUpdater.installNow()) WindowsIntegration.quit() }) { Text(tr("Riavvia e aggiorna")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Chiudi")) } },
    )
}
