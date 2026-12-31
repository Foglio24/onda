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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.onda.seaglass.account.Account
import com.onda.seaglass.cast.GoogleCast
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.AppearanceMode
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
import com.onda.seaglass.room.RoomAsk
import com.onda.seaglass.room.RoomEnd
import com.onda.seaglass.room.RoomGlimpse
import com.onda.seaglass.room.RoomInfo
import com.onda.seaglass.room.RoomPerson
import com.onda.seaglass.room.RoomState
import com.onda.seaglass.ui.AddSongs
import com.onda.seaglass.ui.AppActions
import com.onda.seaglass.ui.Background
import com.onda.seaglass.ui.CastList
import com.onda.seaglass.ui.DelayRow
import com.onda.seaglass.ui.DialogColor
import com.onda.seaglass.ui.GlassSurface
import com.onda.seaglass.ui.HomeScreen
import com.onda.seaglass.ui.InviteContent
import com.onda.seaglass.ui.JoinContent
import com.onda.seaglass.ui.LeaveContent
import com.onda.seaglass.ui.LibraryScreen
import com.onda.seaglass.ui.LocalApp
import com.onda.seaglass.ui.LocalPlaylistScreen
import com.onda.seaglass.ui.LyricsPanel
import com.onda.seaglass.ui.MaterialYouBottomBar
import com.onda.seaglass.ui.MonthlyRecapScreen
import com.onda.seaglass.ui.NearbyPart
import com.onda.seaglass.ui.PeopleContent
import com.onda.seaglass.ui.PlayerLyrics
import com.onda.seaglass.ui.RecapStoryCard
import com.onda.seaglass.ui.RecognitionPage
import com.onda.seaglass.ui.RoomActions
import com.onda.seaglass.ui.RoomChip
import com.onda.seaglass.ui.RoomPage
import com.onda.seaglass.ui.RoomStart
import com.onda.seaglass.ui.SeaglassTheme
import com.onda.seaglass.ui.SearchScreen
import com.onda.seaglass.ui.SettingsPage
import com.onda.seaglass.ui.SettingsScreen
import com.onda.seaglass.ui.VersePicker
import com.onda.seaglass.ui.VerseSharing
import com.onda.seaglass.ui.VerseStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    private val opened = ArrayList<String>()
    private val app = object : AppActions {
        override fun open(route: String) { opened += route }
        override fun back() = Unit
        override fun openPlayer() = Unit
        override fun showMenu(track: Track, playlistId: String?, playlistIndex: Int?) = Unit
        override fun toast(text: String) { toasts += text }
        override fun addToPlaylist(track: Track) = Unit
    }

    @Before
    fun start() {
        val context = RuntimeEnvironment.getApplication()
        // (A check in another language leaves its words behind.)
        L10n.load(context)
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
    fun savedPlaylistsAppearFirstOnHomeInEveryStyle() {
        val heading = tr("Le tue playlist")
        show { HomeScreen() }
        compose.onNodeWithText(heading).assertDoesNotExist()
        val cover = File(RuntimeEnvironment.getApplication().cacheDir, "home-playlist-art.png")
        val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val ink = android.graphics.Paint().apply { color = 0xFFE0AA77.toInt() }
        image.eraseColor(0xFF315F58.toInt())
        Canvas(image).drawRect(30f, 0f, 64f, 64f, ink)
        cover.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val coverTrack = song.copy(artworkUrl = android.net.Uri.fromFile(cover).toString())
        val first = Library.createPlaylist("Prima sessione")
        val second = Library.createPlaylist("Seconda sessione", listOf(coverTrack))
        try {
            for (style in InterfaceStyle.entries) {
                compose.runOnUiThread { Prefs.interfaceStyle.set(style) }
                val header = compose.onNodeWithText(heading).assertIsDisplayed()
                val firstCard = compose.onNodeWithText(first.name).assertIsDisplayed()
                val secondCard = compose.onNodeWithText(second.name).assertIsDisplayed()
                assertTrue(header.fetchSemanticsNode().positionInRoot.y < firstCard.fetchSemanticsNode().positionInRoot.y)
                assertTrue(firstCard.fetchSemanticsNode().positionInRoot.y < secondCard.fetchSemanticsNode().positionInRoot.y)
                firstCard.performClick()
                secondCard.performClick()
                picture("home-playlists-${style.key}")
            }
            assertEquals(
                InterfaceStyle.entries.flatMap { listOf("local/${first.id}", "local/${second.id}") },
                opened,
            )
        } finally {
            Library.deletePlaylist(first.id)
            Library.deletePlaylist(second.id)
            cover.delete()
        }
        compose.onNodeWithText(heading).assertDoesNotExist()
    }

    @Test
    fun materialYouKeepsLibrarySettingsAndLyricsInBothModes() {
        val playlist = Library.createPlaylist("Sessione di prova", listOf(song))
        val page = androidx.compose.runtime.mutableStateOf("library")
        val previousMode = Prefs.appearanceMode.value
        val timedLyrics = LyricsState.Synced(lines.mapIndexed { index, line -> LyricLine(index, index * 4.0, line) })
        assertEquals("onda", InterfaceStyle.ONDA.key)
        try {
            show(InterfaceStyle.ONDA) {
                val scope = rememberCoroutineScope()
                val holder = remember {
                    PlayerLyrics(scope, song.copy(videoId = "material-preview")).also { it.found = timedLyrics }
                }
                when (page.value) {
                    "appearance" -> SettingsPage("appearance")
                    "playlist" -> LocalPlaylistScreen(playlist.id)
                    "lyrics" -> Box(Modifier.padding(24.dp)) { LyricsPanel(holder) { 1_000 } }
                    else -> Column {
                        Box(Modifier.weight(1f)) { LibraryScreen() }
                        MaterialYouBottomBar(page.value, 0.dp, { page.value = it }, {})
                    }
                }
            }
            for (mode in listOf(AppearanceMode.LIGHT, AppearanceMode.DARK)) {
                compose.runOnUiThread {
                    Prefs.appearanceMode.set(mode)
                    page.value = "library"
                }
                compose.onAllNodesWithText("La tua libreria").assertCountEquals(2)
                compose.onNodeWithText(playlist.name).assertIsDisplayed()
                picture("material-library-${mode.key}")
                compose.runOnUiThread { page.value = "playlist" }
                compose.onNodeWithText(song.title).assertIsDisplayed()
                picture("material-playlist-${mode.key}")
                compose.runOnUiThread { page.value = "appearance" }
                compose.onNodeWithText("Material You").assertIsDisplayed()
                picture("material-appearance-${mode.key}")
                compose.runOnUiThread { page.value = "lyrics" }
                picture("material-lyrics-${mode.key}")
                compose.onNodeWithText(lines[2]).assertIsDisplayed()
                compose.onNodeWithText("Mostra traduzione").assertIsDisplayed()
            }
        } finally {
            Prefs.appearanceMode.set(previousMode)
            Library.deletePlaylist(playlist.id)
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

    private val people = listOf(RoomPerson(1, "Marta", true), RoomPerson(2, "Luca", true), RoomPerson(3, "Zoë", false), RoomPerson(4, "Ivo", true, listens = false))
    private val shared = listOf("Mare di vetro", "Corrente", "Scogliera al tramonto con un titolo molto lungo", "Bassa marea", "Faro spento", "Onda lunga").mapIndexed { at, title ->
        Track(videoId = "song$at", title = title, artists = listOf("Le Onde"))
    }
    private fun room(me: Int, open: Boolean = true, connected: Boolean = true, paused: Boolean = false, listens: Boolean = true, queue: List<Track> = shared) = RoomInfo(
        "K7QXM2", me = me, host = 1, open = open, people = people, connected = connected, pausedForMe = paused, onlyHere = false,
        queue = queue, index = 0, by = listOf<Int?>(null, 2, 1, 3, null, null).take(queue.size), listens = listens,
    )

    /** Each step of "Ascolta insieme", with the buttons it has then. */
    @Test
    fun listeningTogether() = roomScreens("")

    /** The longest translations on a narrow phone: no title is cut. */
    @Test
    @Config(qualifiers = "de-w360dp-h800dp-night-xhdpi")
    fun listeningTogetherInGermanOnANarrowPhone() = roomScreens("-de")

    private fun roomScreens(suffix: String) {
        val state = androidx.compose.runtime.mutableStateOf(RoomState())
        val did = ArrayList<String>()
        show {
            val info = state.value.info
            if (info == null) {
                androidx.compose.material3.Surface(color = DialogColor, modifier = Modifier.fillMaxSize()) {
                    RoomStart(state.value, "Luca", onOpen = { did += "open $it" }, onJoin = { code, name -> did += "join $code $name" }, onLeave = { did += "cancel" })
                }
            } else {
                RoomPage(
                    info,
                    RoomActions(
                        onClose = { did += "close" }, onInvite = { did += "invite" }, onLeave = { did += "leave" }, onPeople = { did += "people" }, onDevice = { did += "device" },
                        onAdd = { did += "add" }, onEveryone = { did += "everyone $it" }, onResume = { did += "resume" }, onChoose = { did += "$it" },
                    ),
                )
            }
        }
        fun tap(title: String) {
            compose.onNodeWithText(tr(title)).performClick()
            compose.waitForIdle()
        }
        fun now(next: RoomState) {
            state.value = next
            compose.waitForIdle()
        }
        picture("room-outside$suffix")
        compose.onNodeWithText(tr("Apri una stanza")).performScrollTo()
        tap("Apri una stanza")
        compose.onNodeWithText(tr("Codice o link di una stanza")).performScrollTo().performTextInput("https://account.mystudioappweb.com/r/k7qxm2")
        compose.onNodeWithText(tr("Entra nella stanza")).performScrollTo()
        tap("Entra nella stanza")
        picture("room-joining$suffix")
        now(RoomState(entering = true))
        compose.onNodeWithText(tr("Annulla")).performScrollTo()
        tap("Annulla")
        now(RoomState(end = RoomEnd.CLOSED))
        compose.onNodeWithText(tr("La stanza è stata chiusa.")).assertExists()
        assertEquals(listOf("open Luca", "join K7QXM2 Luca", "cancel"), did)

        did.clear()
        now(RoomState(info = room(me = 1)))
        picture("room-holder$suffix")
        compose.onNodeWithText(tr("La tua stanza")).assertIsDisplayed()
        // Who holds the room hears it from their own device: nothing to choose.
        tap("Su questo dispositivo")
        tap("Invita")
        tap("Esci dalla stanza")
        tap("Tutti possono scegliere la musica")
        tap("Aggiungi brani")
        assertEquals(listOf("invite", "leave", "everyone false", "add"), did)

        did.clear()
        now(RoomState(info = room(me = 2, listens = false)))
        picture("room-guest$suffix")
        compose.onNodeWithText(tr("Stanza di %@", "Marta")).assertIsDisplayed()
        compose.onNodeWithText(tr("Sul dispositivo di %@", "Marta")).performClick()
        compose.onNodeWithContentDescription(tr("Chi c'è nella stanza") + ": Marta, Luca, Zoë, Ivo").performClick()
        assertEquals(listOf("device", "people"), did)

        did.clear()
        now(RoomState(info = room(me = 2, open = false, paused = true)))
        picture("room-guest-listens$suffix")
        tap("Riprendi con gli altri")
        tap("Corrente")
        // One who only listens sees the same queue, and changes nothing in it.
        for (gone in listOf("Aggiungi brani", "Tutti possono scegliere la musica")) compose.onNodeWithText(tr(gone)).assertDoesNotExist()
        compose.onAllNodesWithContentDescription(tr("Rimuovi"), useUnmergedTree = true).assertCountEquals(0)
        assertEquals(listOf("resume"), did)
        now(RoomState(info = room(me = 2, connected = false)))
        compose.onNodeWithText(tr("Connessione alla stanza persa: sto riprovando.")).assertExists()
        now(RoomState(info = room(me = 1, queue = emptyList())))
        compose.onNodeWithText(tr("La coda è vuota")).assertExists()
    }

    /** The queue everyone shares: who added each song, and what a tap, the cross and the handle ask of the room. */
    @Test
    @Config(qualifiers = "it-w400dp-h1100dp-night-xhdpi")
    fun theRoomsQueue() {
        val info = androidx.compose.runtime.mutableStateOf(room(me = 2))
        val asked = ArrayList<RoomAsk>()
        show { RoomPage(info.value, RoomActions(onChoose = { asked += it })) }
        picture("room-queue")
        compose.onNodeWithContentDescription("Aggiunto da Luca", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Aggiunto da Zoë", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Bassa marea").performClick()
        compose.onAllNodesWithContentDescription("Rimuovi", useUnmergedTree = true)[1].performClick()
        assertEquals(listOf<RoomAsk>(RoomAsk.Jump(3, "song3"), RoomAsk.Remove(2, "song2")), asked)

        // The first one to come goes two places down: said once, when it's left.
        asked.clear()
        fun titles() = shared.map { it.title }.filter { title -> compose.onAllNodesWithText(title, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            .sortedBy { compose.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y }
        val row = with(compose.density) { 60.dp.toPx() }
        val handle = compose.onAllNodesWithContentDescription("Sposta", useUnmergedTree = true)[0]
        handle.performTouchInput { down(center) }
        repeat(24) {
            handle.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, row / 10)) }
            compose.waitForIdle()
        }
        picture("room-queue-moving")
        assertEquals(emptyList<RoomAsk>(), asked)
        handle.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf<RoomAsk>(RoomAsk.Move(1, 3, "song1")), asked)
        val moved = listOf(0, 2, 3, 1, 4, 5).map { shared[it].title }
        assertEquals(moved, titles())
        // The room answers with its queue, then someone else changes it.
        info.value = info.value.copy(queue = listOf(0, 2, 3, 1, 4, 5).map { shared[it] }, by = listOf(null, 1, 3, 2, null, null))
        compose.waitForIdle()
        assertEquals(moved, titles())
        info.value = info.value.copy(queue = shared.take(3), by = listOf(null, 2, 1))
        compose.waitForIdle()
        assertEquals(shared.take(3).map { it.title }, titles())
    }

    /** The room in the other looks, dark and light: the same queue and the same buttons. */
    @Test
    fun theRoomInEveryLook() {
        val mode = Prefs.appearanceMode.value
        try {
            val content = androidx.compose.runtime.mutableStateOf(0)
            for (style in InterfaceStyle.entries) {
                Prefs.interfaceStyle.set(style)
                if (style == InterfaceStyle.entries.first()) show(style) {
                    when (content.value) {
                        0 -> RoomPage(room(me = 2), RoomActions())
                        else -> androidx.compose.material3.Surface(color = DialogColor, modifier = Modifier.fillMaxSize()) {
                            Column(Modifier.padding(top = 60.dp)) {
                                JoinContent("K7QXM2", Result.success(RoomGlimpse(3, "Marta", full = false)), nearby = true, "Luca", inRoom = false, { _, _ -> }, {})
                            }
                        }
                    }
                }
                for (light in listOf(false, true)) for (which in 0..1) {
                    Prefs.appearanceMode.set(if (light) AppearanceMode.LIGHT else AppearanceMode.DARK)
                    content.value = which
                    picture("look-$which-${style.name.lowercase()}-${if (light) "light" else "dark"}")
                    compose.onNodeWithText(if (which == 0) "Aggiungi brani" else "Entra").assertIsDisplayed()
                }
            }
        } finally {
            Prefs.appearanceMode.set(mode)
        }
    }

    /** A move the room never answers (refused, or lost) doesn't leave this device with an order of its own. */
    @Test
    fun aMoveTheRoomDoesntTakeGoesBack() {
        show { RoomPage(room(me = 2, queue = shared.take(3)), RoomActions()) }
        val handle = compose.onAllNodesWithContentDescription("Sposta", useUnmergedTree = true)[0]
        handle.performTouchInput { down(center) }
        repeat(12) { handle.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, 14f)) } }
        handle.performTouchInput { up() }
        compose.waitForIdle()
        fun y(title: String) = compose.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertTrue(y(shared[2].title) < y(shared[1].title))
        compose.mainClock.advanceTimeBy(3_500)
        compose.waitForIdle()
        assertTrue(y(shared[1].title) < y(shared[2].title))
    }

    /** The invitation: its link, the devices nearby and a code a camera reads. */
    @Test
    fun invitingToTheRoom() {
        val did = ArrayList<String>()
        val link = "https://account.mystudioappweb.com/r/K7QXM2"
        sheet { InviteContent(room(me = 1), link, onShare = { did += "share" }, NearbyPart(on = true, onSwitch = { did += "nearby $it" })) }
        picture("room-invite")
        compose.onNodeWithText("Condividi link").performClick()
        compose.onNodeWithText("Dispositivi vicini").performClick()
        assertEquals(listOf("share", "nearby false"), did)
        val view = compose.activity.window.decorView
        val drawn = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(drawn)) }
        val pixels = IntArray(drawn.width * drawn.height).also { drawn.getPixels(it, 0, drawn.width, 0, 0, drawn.width, drawn.height) }
        val image = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(com.google.zxing.RGBLuminanceSource(drawn.width, drawn.height, pixels)))
        assertEquals(link, com.google.zxing.qrcode.QRCodeReader().decode(image, mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true)).text)
    }

    @Test
    fun whosInTheRoomAndHowToLeave() {
        val did = ArrayList<String>()
        sheet {
            PeopleContent(room(me = 2))
            LeaveContent(onLeave = { did += "leave" }, onClose = { did += "close" })
        }
        picture("room-people")
        for (text in listOf("Luca · tu", "Tiene la stanza", "Si sta ricollegando…", "Ascolta dal dispositivo di Marta")) compose.onNodeWithText(text).assertExists()
        compose.onNodeWithText("Esci e lascia la stanza agli altri").performClick()
        compose.onNodeWithText("Chiudi la stanza per tutti").performClick()
        assertEquals(listOf("leave", "close"), did)
    }

    /** A sheet's content, without the sheet. (A field to type in never settles inside a dialog here, whichever it is.) */
    private fun sheet(content: @Composable () -> Unit) = show {
        androidx.compose.material3.Surface(color = DialogColor, modifier = Modifier.fillMaxSize()) { Column(Modifier.padding(top = 60.dp)) { content() } }
    }

    /** A room next door: nothing is joined by itself, and the music would be heard twice, so it stays on the other device. */
    @Test
    fun aRoomNextDoorAsks() {
        val joined = ArrayList<Pair<String, Boolean>>()
        var refused = 0
        sheet { JoinContent("K7QXM2", Result.success(RoomGlimpse(3, "Marta", full = false)), nearby = true, "Luca", inRoom = false, { name, listens -> joined += name to listens }, { refused += 1 }) }
        picture("room-nearby-asks")
        compose.onNodeWithText("Vuoi entrare nella stanza di Marta?").assertIsDisplayed()
        compose.onNodeWithText("Dove vuoi ascoltare?").assertIsDisplayed()
        compose.onNodeWithText("Sul dispositivo di Marta").assertIsSelected()
        compose.onNodeWithText("Entra").performScrollTo().performClick()
        compose.onNodeWithText("Su questo dispositivo").performScrollTo().performClick()
        compose.onNodeWithText("Entra").performScrollTo().performClick()
        compose.onNodeWithText("Non ora").performScrollTo().performClick()
        assertEquals(listOf("Luca" to false, "Luca" to true), joined)
        assertEquals(1, refused)
    }

    /** From a link the other person is somewhere else: heard here, unless one says otherwise. The first time it wants a name. */
    @Test
    fun aRoomsLinkAsks() {
        val joined = ArrayList<Pair<String, Boolean>>()
        sheet { JoinContent("K7QXM2", Result.success(RoomGlimpse(1, "Marta", full = false)), nearby = false, "", inRoom = false, { name, listens -> joined += name to listens }, {}) }
        compose.onNodeWithText("Su questo dispositivo").assertIsSelected()
        compose.onNodeWithText("Se entri, la musica che stai ascoltando lascia il posto a quella della stanza.", substring = true).assertExists()
        compose.onNodeWithText("Entra").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Il tuo nome").performScrollTo().performTextInput("Luca")
        picture("room-link-asks")
        compose.onNodeWithText("Entra").performScrollTo().performClick()
        assertEquals(listOf("Luca" to true), joined)
    }

    /** "Ascolta su": looking, none found (with and without Android's permission), the devices, one being reached, one playing. */
    @Test
    fun whereToListen() {
        val television = GoogleCast.Place("tv", "Televisore del salotto con un nome lungo")
        val speaker = GoogleCast.Place("kitchen", "Cucina", GoogleCast.Kind.SPEAKER)
        val places = listOf(television, speaker, GoogleCast.Place("all", "Tutta la casa", GoogleCast.Kind.GROUP))
        val state = androidx.compose.runtime.mutableStateOf(GoogleCast.State())
        val searched = androidx.compose.runtime.mutableStateOf(false)
        val allowed = androidx.compose.runtime.mutableStateOf(true)
        val chosen = ArrayList<String>()
        sheet {
            CastList(
                state.value, "WH-1000XM5", allowed.value, searched.value, onHere = { chosen += "qui" }, onPlace = { chosen += it.id },
                onVolume = { chosen += "volume" }, onOutputs = { chosen += "uscite" },
            )
        }
        compose.onNodeWithText("Cerco dispositivi Google Cast…").assertIsDisplayed()
        compose.onNodeWithText("Questo dispositivo").assertIsSelected()
        compose.onNodeWithText("Questo dispositivo").performClick()
        compose.onNodeWithText("Cuffie, altoparlanti e altre uscite").performClick()
        picture("cast-looking")
        searched.value = true
        allowed.value = false
        compose.onNodeWithText("Per trovarli Android chiede il permesso", substring = true).assertIsDisplayed()
        picture("cast-none")
        state.value = GoogleCast.State(places)
        compose.onNodeWithText("Nessun dispositivo", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Cucina").performClick()
        state.value = GoogleCast.State(places, connecting = speaker)
        compose.onNodeWithText("Cucina").assertIsNotSelected()
        compose.onNodeWithText("Questo dispositivo").assertIsNotSelected()
        compose.mainClock.autoAdvance = false
        picture("cast-connecting")
        compose.mainClock.autoAdvance = true
        state.value = GoogleCast.State(places, place = television, volume = 0.4)
        compose.onNodeWithText(television.name).assertIsSelected()
        compose.onNodeWithText("senza AutoMix", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Volume").performTouchInput { click(center) }
        picture("cast-playing")
        assertEquals(listOf("qui", "uscite", "kitchen", "volume"), chosen.distinct())
        state.value = GoogleCast.State(places, place = television.copy(volumeFixed = true), volume = 1.0)
        compose.onNodeWithContentDescription("Volume").assertDoesNotExist()
    }

    @Test
    fun aRoomsLinkThatLeadsNowhere() {
        val glimpse = androidx.compose.runtime.mutableStateOf<Result<RoomGlimpse?>?>(null)
        var closed = 0
        sheet { JoinContent("K7QXM2", glimpse.value, nearby = false, "Luca", inRoom = false, { _, _ -> error("nothing to join") }, { closed += 1 }) }
        for ((found, text) in listOf(
            null to "Cerco la stanza K7QXM2…",
            Result.success(null) to "Questa stanza non c'è più: chiedi un nuovo link.",
            Result.success(RoomGlimpse(20, "Marta", full = true)) to "Questa stanza è al completo.",
            Result.failure<RoomGlimpse?>(java.io.IOException("offline")) to "Connessione non riuscita. Controlla la rete e riprova.",
        )) {
            glimpse.value = found
            compose.onNodeWithText(text).assertExists()
            compose.onNodeWithText("Entra").assertDoesNotExist()
            compose.onNodeWithText("Chiudi").performClick()
        }
        assertEquals(4, closed)
    }

    /** "Aggiungi brani": first what's like the song playing, then what one looks for; a tap adds. */
    @Test
    fun addingSongsToTheRoom() {
        val added = ArrayList<String>()
        sheet { AddSongs(shared[0], { added += it.videoId }, similar = { shared.drop(1) }, search = { words -> listOf(shared[4].copy(title = "Trovato: $words")) }) }
        compose.waitForIdle()
        compose.onNodeWithText("Simili a quello che ascoltate").assertIsDisplayed()
        compose.onNodeWithText("Corrente").performClick()
        picture("room-add")
        compose.onNodeWithContentDescription("Aggiunto alla coda", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Cerca su YouTube Music").performTextInput("faro")
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNodeWithText("Trovato: faro").performClick()
        assertEquals(listOf("song1", "song4"), added)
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
        compose.onNodeWithText("Ascoltate insieme in 3.").assertIsDisplayed()
        picture("room-chip")
    }
}
