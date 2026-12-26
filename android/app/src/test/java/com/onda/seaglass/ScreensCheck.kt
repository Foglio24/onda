package com.onda.seaglass

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.onda.seaglass.account.Account
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListenEvent
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.LyricLine
import com.onda.seaglass.data.LyricsDelays
import com.onda.seaglass.data.LyricsRomanizer
import com.onda.seaglass.data.LyricsState
import com.onda.seaglass.data.MonthlyRecap
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.RecapPeriod
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlaybackService
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.recognition.MusicRecognizer.Phase
import com.onda.seaglass.recognition.RecognizedSong
import com.onda.seaglass.room.RoomEnd
import com.onda.seaglass.room.RoomGlimpse
import com.onda.seaglass.room.RoomInfo
import com.onda.seaglass.room.RoomPerson
import com.onda.seaglass.room.RoomState
import com.onda.seaglass.ui.AppActions
import com.onda.seaglass.ui.Background
import com.onda.seaglass.ui.DelayRow
import com.onda.seaglass.ui.DialogColor
import com.onda.seaglass.ui.GlassSurface
import com.onda.seaglass.ui.HomeScreen
import com.onda.seaglass.ui.InvitationText
import com.onda.seaglass.ui.LocalApp
import com.onda.seaglass.ui.LyricsPanel
import com.onda.seaglass.ui.MonthlyRecapScreen
import com.onda.seaglass.ui.PlayerLyrics
import com.onda.seaglass.ui.RecapStoryCard
import com.onda.seaglass.ui.RecognitionPage
import com.onda.seaglass.ui.RoomChip
import com.onda.seaglass.ui.RoomInvitation
import com.onda.seaglass.ui.RoomPage
import com.onda.seaglass.ui.SeaglassTheme
import com.onda.seaglass.ui.SearchScreen
import com.onda.seaglass.ui.SettingsPage
import com.onda.seaglass.ui.SettingsScreen
import com.onda.seaglass.ui.VersePicker
import com.onda.seaglass.ui.VerseSharing
import com.onda.seaglass.ui.VerseStory
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Screens of the app drawn and tapped on the computer, in Italian on a phone (with SEAGLASS_RENDERS=<folder>,
 * also as pictures to look at).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "it-w400dp-h860dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensCheck {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** Compose's own activity isn't in the app's manifest. */
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication() as Application
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
        }
    }).around(compose)

    private val toasts = ArrayList<String>()
    private val app = object : AppActions {
        override fun open(route: String) = Unit
        override fun back() = Unit
        override fun openPlayer() = Unit
        override fun showMenu(track: Track, playlistId: String?, playlistIndex: Int?) = Unit
        override fun toast(text: String) { toasts += text }
        override fun addToPlaylist(track: Track) = Unit
    }

    @Before
    fun start() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).declareComponentUnbindable(ComponentName(context, PlaybackService::class.java))
        PlayerController.init(context)
        Prefs.init(context)
        Library.init(context)
        ListeningLog.init(context)
        Account.init(context)
        Downloads.init(context)
        Recommendations.init(context)
    }

    private fun show(style: InterfaceStyle = InterfaceStyle.SEAGLASS, content: @Composable () -> Unit) {
        Prefs.interfaceStyle.set(style)
        compose.setContent {
            SeaglassTheme { CompositionLocalProvider(LocalApp provides app) { Box(Modifier.fillMaxSize().background(Background)) { content() } } }
        }
    }

    private fun picture(name: String) {
        compose.waitForIdle()
        val folder = System.getenv("SEAGLASS_RENDERS") ?: return
        val view = compose.activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(picture)) }
        File(folder).mkdirs()
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val song = Track(videoId = "a", title = "Mare di vetro", artists = listOf("Le Onde"))
    /** Lines made up for the checks. */
    private val lines = listOf(
        "Riga di prova numero uno", "", "La seconda riga è un po' più lunga delle altre, così va a capo", "Terza riga", "Quarta riga di prova", "Quinta", "Sesta riga", "Settima riga",
    )

    @Test
    fun aVerseIsPickedAndDrawn() {
        show { Column(Modifier.fillMaxSize()) { VersePicker(song, lines, Color(0xFF2E7D8C)) {} } }
        compose.onNodeWithText("Scegli almeno una riga").assertIsDisplayed()
        compose.onNodeWithText("Terza riga").performClick()
        compose.onNodeWithText("Quinta").performClick()
        picture("verse-pick")
        compose.onNodeWithText("Crea l'immagine").performClick()
        compose.onNodeWithText("Quarta riga di prova").assertExists()
        compose.onNodeWithText("Sesta riga").assertDoesNotExist()
        picture("verse-story")
        compose.onNodeWithText("Scegli altre righe").performClick()
        compose.onNodeWithText("Sesta riga").assertExists()
    }

    @Test
    fun theVersesSheetStaysWhenTheSongChanges() {
        val playing = androidx.compose.runtime.mutableStateOf(song)
        val next = song.copy(videoId = "b", title = "Un'altra")
        val holders = mutableMapOf<String, PlayerLyrics>()
        show {
            val scope = rememberCoroutineScope()
            val holder = remember(playing.value.videoId) { PlayerLyrics(scope, playing.value).also { holders[playing.value.videoId] = it } }
            VerseSharing(playing.value, holder)
        }
        compose.runOnUiThread { holders.getValue("a").apply { found = LyricsState.Plain(this@ScreensCheck.lines.joinToString("\n")); sharing = true } }
        compose.onNodeWithText("Terza riga").assertExists()
        compose.runOnUiThread { playing.value = next }
        compose.onNodeWithText("Terza riga").assertExists().performClick()
        compose.onNodeWithText("Crea l'immagine").assertExists()
        compose.onNodeWithContentDescription("Chiudi").performClick()
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Terza riga").assertDoesNotExist() }.isSuccess }
    }

    @Test
    fun aLongVerseFits() {
        val long = List(5) { "Una riga di prova molto lunga che occupa tre righe intere quando le lettere sono grandi, numero ${it + 1}" }
        show { VerseStory(song.copy(title = "Un titolo abbastanza lungo da occupare due righe e anche di più"), long, Color(0xFF8C2E5B)) }
        long.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("Seaglass").assertIsDisplayed()
        picture("verse-long")
    }

    @Test
    fun theLyricsInLatinLetters() {
        var lyrics: PlayerLyrics? = null
        val russian = listOf("Тихо", "Seaglass", "Первая строка для проверки", "Вторая строка", "Третья")
        show {
            val scope = rememberCoroutineScope()
            val holder = remember { PlayerLyrics(scope, song).also { it.found = LyricsState.Synced(russian.mapIndexed { index, line -> LyricLine(index, index * 4.0, line) }); lyrics = it } }
            Box(Modifier.padding(horizontal = 24.dp)) { LyricsPanel(holder) { 5_000 } }
        }
        compose.runOnUiThread { lyrics!!.latin = LyricsRomanizer.romanize(russian) }
        compose.onNodeWithText("Pervaya stroka dlya proverki").assertExists()
        compose.onNodeWithText("Первая строка для проверки").assertExists()
        picture("lyrics-latin")
        // Two seconds later than written: at 5 s the line sung is still the first.
        compose.runOnUiThread { lyrics!!.moveTo(2.0) }
        assertEquals(listOf(2.0, 6.0, 10.0, 14.0, 18.0), (lyrics!!.lyrics as LyricsState.Synced).lines.map { it.time })
        assertEquals("kept for the song", 2.0, LyricsDelays["a"], 0.0)
        compose.runOnUiThread { lyrics!!.choose(null) }
        assertEquals("another version starts from its own times", 0.0, LyricsDelays["a"], 0.0)
    }

    @Test
    fun theDelayOfTheLyrics() {
        var delay = 0.0
        val shown = androidx.compose.runtime.mutableDoubleStateOf(0.0)
        show { DelayRow(shown.doubleValue) { delay = it; shown.doubleValue = it } }
        repeat(3) { compose.onNodeWithContentDescription("Mostra il testo dopo").performClick() }
        assertEquals(1.5, delay, 0.0)
        compose.onNodeWithText("+1,5 s").assertIsDisplayed()
        picture("lyrics-delay")
        compose.onNodeWithText("Rimetti a posto").performClick()
        compose.onNodeWithText("0,0 s").assertIsDisplayed()
        repeat(25) { compose.onNodeWithContentDescription("Mostra il testo prima").performClick() }
        assertEquals("no further than the limit", -10.0, delay, 0.0)
    }

    private fun recap(period: RecapPeriod, listens: Int): MonthlyRecap {
        val zone = ZoneId.systemDefault()
        val artists = listOf("Le Onde", "Orchestra del Porto Vecchio di Ponente", "Sabbia", "Marea", "Alta Marea", "Conchiglia")
        val events = List(listens) { index ->
            val month = 1 + index * 7 % 12
            val date = LocalDateTime.of(2026, month, 1 + index % 28, 12, 0).atZone(zone).toInstant().toEpochMilli() + index * 1000L
            ListenEvent("s${index % 9}", artists[index % 23 % 6], date, 190.0 + (if (month == 8) 160 else 0), 400.0, false, "Canzone numero ${index % 9} con un nome lungo")
        }
        return MonthlyRecap.make(events, period, zone)
    }

    @Test
    fun theYear() {
        show { RecapStoryCard(recap(RecapPeriod.Year(2026), 900), Color(0xFFE5487A)) }
        picture("recap-year")
        compose.onNodeWithText("2026").assertIsDisplayed()
        compose.onNodeWithText("Il mese con più musica: agosto").assertIsDisplayed()
        compose.onNodeWithText("3  Le Onde").assertIsDisplayed()
    }

    @Test
    fun aYearJustBegun() {
        show { RecapStoryCard(recap(RecapPeriod.Year(2026), 4), Color(0xFF2E7D8C)) }
        compose.onNodeWithText("Pochi ascolti, per ora").assertIsDisplayed()
        picture("recap-year-few")
    }

    @Test
    fun listenBrainz() {
        show { SettingsPage("listenbrainz") }
        compose.onNodeWithText("Token utente").performTextInput("non valido")
        compose.onNodeWithText("Connetti").performClick()
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Token non valido: copialo di nuovo dalla pagina di ListenBrainz.").assertExists() }.isSuccess }
        picture("listenbrainz")
    }

    @Test
    fun hiddenArtists() {
        HiddenArtists.hide("Le Onde")
        HiddenArtists.hide("Orchestra del Porto Vecchio di Ponente e dei suoi Amici")
        show { SettingsPage("hidden-artists") }
        compose.onNodeWithText("Le Onde").assertIsDisplayed()
        picture("hidden-artists")
        HiddenArtists.names.value.forEach(HiddenArtists::show)
        compose.onNodeWithText("Nessun artista nascosto").assertIsDisplayed()
    }

    @Test
    fun aGlassSurfaceTakesItsPaddingOnce() {
        show { Box(Modifier.fillMaxSize()) { GlassSurface(Modifier.padding(20.dp).height(48.dp).testTag("glass")) { Box(Modifier.fillMaxSize().testTag("inside")) } } }
        compose.onNodeWithTag("inside").assertHeightIsEqualTo(48.dp)
    }

    @Test
    fun thePagesWithTheNewEntries() {
        val page = androidx.compose.runtime.mutableStateOf("home")
        show {
            when (page.value) {
                "home" -> HomeScreen()
                "search" -> SearchScreen()
                "recap" -> MonthlyRecapScreen(year = true)
                "lyrics" -> SettingsPage("lyrics")
                else -> SettingsScreen()
            }
        }
        for (style in listOf(InterfaceStyle.SEAGLASS, InterfaceStyle.CLASSIC, InterfaceStyle.ONDA)) {
            compose.runOnUiThread { Prefs.interfaceStyle.set(style) }
            for (name in listOf("home", "search")) {
                page.value = name
                compose.onNodeWithContentDescription("Riconosci un brano").assertIsDisplayed()
                picture("page-$name-${style.key}")
            }
        }
        compose.runOnUiThread { Prefs.interfaceStyle.set(InterfaceStyle.SEAGLASS) }
        for (name in listOf("recap", "lyrics", "settings")) {
            page.value = name
            picture("page-$name")
        }
    }

    @Test
    fun recognition() {
        val phase = androidx.compose.runtime.mutableStateOf<Phase>(Phase.Idle)
        val refused = androidx.compose.runtime.mutableStateOf(false)
        val found = androidx.compose.runtime.mutableStateOf<Result<Track?>?>(null)
        var played: Track? = null
        show {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                RecognitionPage(phase.value, { 0.7f }, found.value, refused.value, { phase.value = Phase.Listening }, { phase.value = Phase.Idle }, {}, { played = it }, {})
            }
        }
        picture("recognition-idle")
        compose.onNodeWithText("Ascolta e riconosci").performClick()
        compose.onNodeWithText("In ascolto…").assertIsDisplayed()
        picture("recognition-listening")
        compose.onNodeWithText("Interrompi").performClick()
        assertEquals(Phase.Idle, phase.value)
        phase.value = Phase.Failed("Consenti l’accesso al microfono nelle impostazioni per riconoscere un brano.")
        refused.value = true
        compose.onNodeWithText("Apri impostazioni microfono").assertIsDisplayed()
        picture("recognition-refused")
        phase.value = Phase.Found(RecognizedSong("Mare di vetro", "Le Onde", "Alta marea", null, "2026", "Porto Dischi", "Alternative"))
        found.value = Result.success(song)
        compose.onNodeWithText("Riproduci").performClick()
        assertEquals(song, played)
        picture("recognition-found")
        found.value = Result.success(null)
        compose.onNodeWithText("Il brano non è su YouTube Music.").assertIsDisplayed()
    }

    private val people = listOf(RoomPerson(1, "Marta", true), RoomPerson(2, "Luca", true), RoomPerson(3, "Zoë", false))
    private fun room(me: Int, open: Boolean = true, connected: Boolean = true, paused: Boolean = false) =
        RoomInfo("K7QXM2", me = me, host = 1, open = open, people = people, connected = connected, pausedForMe = paused, onlyHere = false)

    /** Each step of "Ascolta insieme", with the buttons it has then. */
    @Test
    fun listeningTogether() = roomScreens("")

    /** The longest translations on a narrow phone: no title is cut. */
    @Test
    @Config(qualifiers = "de-w360dp-h800dp-night-xhdpi")
    fun listeningTogetherInGermanOnANarrowPhone() = roomScreens("-de")

    private fun roomScreens(suffix: String) {
        L10n.load(RuntimeEnvironment.getApplication())
        val state = androidx.compose.runtime.mutableStateOf(RoomState())
        val did = ArrayList<String>()
        show {
            androidx.compose.material3.Surface(color = DialogColor, modifier = Modifier.fillMaxSize()) {
                RoomPage(
                    state.value, "Luca", "https://account.mystudioappweb.com",
                    onOpen = { did += "open $it" }, onJoin = { code, name -> did += "join $code $name" }, onLeave = { did += "leave" }, onCloseRoom = { did += "close" },
                    onEveryone = { did += "everyone $it" }, onShare = { did += "share $it" }, onResume = { did += "resume" },
                )
            }
        }
        fun tap(title: String) {
            compose.onNodeWithText(tr(title)).performScrollTo().performClick()
            compose.waitForIdle()
        }
        picture("room-outside$suffix")
        tap("Apri una stanza")
        compose.onNodeWithText(tr("Codice o link di una stanza")).performScrollTo().performTextInput("https://account.mystudioappweb.com/r/k7qxm2")
        tap("Entra nella stanza")
        picture("room-joining$suffix")
        state.value = RoomState(entering = true)
        tap("Annulla")
        state.value = RoomState(end = RoomEnd.CLOSED)
        compose.onNodeWithText(tr("La stanza è stata chiusa.")).assertExists()
        state.value = RoomState(info = room(me = 1))
        compose.waitForIdle()
        picture("room-holder$suffix")
        tap("Condividi link")
        tap("Tutti possono scegliere la musica")
        tap("Chiudi la stanza per tutti")
        state.value = RoomState(info = room(me = 2, open = false, paused = true))
        compose.waitForIdle()
        picture("room-guest$suffix")
        tap("Riprendi con gli altri")
        tap("Esci dalla stanza")
        assertEquals(listOf("open Luca", "join K7QXM2 Luca", "leave", "share K7QXM2", "everyone false", "close", "resume", "leave"), did)
        // One who only listens has no way to close it for the others.
        compose.onNodeWithText(tr("Chiudi la stanza per tutti")).assertDoesNotExist()
        state.value = RoomState(info = room(me = 2, connected = false))
        compose.onNodeWithText(tr("Connessione alla stanza persa: sto riprovando.")).assertExists()
    }

    /** A link opened from outside only asks. (A field to type in never settles inside a dialog here, whichever it is: it's drawn outside.) */
    @Test
    fun aRoomsLinkAsks() {
        val typed = androidx.compose.runtime.mutableStateOf("")
        show {
            androidx.compose.material3.Surface(color = DialogColor, modifier = Modifier.padding(24.dp)) {
                InvitationText("K7QXM2", Result.success(RoomGlimpse(2, "Marta", full = false)), inRoom = false, typed.value) { typed.value = it }
            }
        }
        compose.onNodeWithText("Marta ti invita ad ascoltare insieme.").assertExists()
        compose.onNodeWithText("Se entri, la musica che stai ascoltando lascia il posto a quella della stanza.").assertExists()
        compose.onNodeWithText("Il tuo nome").performTextInput("Luca")
        assertEquals("Luca", typed.value)
        picture("room-invitation")
    }

    @Test
    fun aRoomsLinkThatLeadsNowhere() {
        val glimpse = androidx.compose.runtime.mutableStateOf<Result<RoomGlimpse?>?>(null)
        var closed = 0
        show { RoomInvitation("K7QXM2", glimpse.value, "Luca", inRoom = false, onJoin = { error("nothing to join") }, onDismiss = { closed += 1 }) }
        for ((found, text) in listOf(
            null to "Cerco la stanza K7QXM2…",
            Result.success(null) to "Questa stanza non c'è più: chiedi un nuovo link.",
            Result.success(RoomGlimpse(20, "Marta", full = true)) to "Questa stanza è al completo.",
            Result.failure<RoomGlimpse?>(java.io.IOException("offline")) to "Connessione non riuscita. Controlla la rete e riprova.",
        )) {
            glimpse.value = found
            compose.onNodeWithText(text).assertExists()
            compose.onNodeWithText("Entra nella stanza").assertDoesNotExist()
            compose.onNodeWithText("Chiudi").performClick()
        }
        assertEquals(4, closed)
    }

    @Test
    fun theRoomInThePlayersBar() {
        show {
            Column(Modifier.padding(top = 60.dp)) {
                RoomChip(room(me = 2), Modifier.padding(12.dp)) {}
                RoomChip(room(me = 2, connected = false), Modifier.padding(12.dp)) {}
                RoomChip(room(me = 2, paused = true), Modifier.padding(12.dp)) {}
            }
        }
        compose.onNodeWithText("Ascolti insieme a Marta.").assertIsDisplayed()
        picture("room-chip")
    }
}
