package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.ListenEvent
import com.onda.seaglass.data.LyricLine
import com.onda.seaglass.data.LyricsDelays
import com.onda.seaglass.data.LyricsState
import com.onda.seaglass.data.MonthlyRecap
import com.onda.seaglass.data.NowPlayingLyrics
import com.onda.seaglass.data.RecapPeriod
import com.onda.seaglass.model.Track
import com.onda.seaglass.ui.pages.Load
import com.onda.seaglass.ui.pages.RecapPage
import com.onda.seaglass.ui.pages.RecapStoryCard
import com.onda.seaglass.ui.pages.SettingsPage
import com.onda.seaglass.ui.pages.SharedStory
import com.onda.seaglass.ui.pages.VerseDialog
import com.onda.seaglass.ui.pages.VersePicker
import com.onda.seaglass.ui.pages.VerseStory
import com.onda.seaglass.ui.pages.value
import com.onda.seaglass.ui.pages.withoutHidden
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import javax.imageio.ImageIO
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The year's recap, the lyrics' tools, the hidden artists and ListenBrainz on screen, with invented songs and
 * lyrics and without the network. SEAGLASS_RENDERS=<folder> also saves their pictures there.
 */
@OptIn(ExperimentalTestApi::class)
class ScreensTest {
    private val song = Track("screens-a", "Canzone di prova", listOf("Le Onde"), "Disco", 200.0, null)
    private val lines = listOf(
        "Riga di prova numero uno", "", "La seconda riga è un po' più lunga delle altre, così va a capo", "Terza riga", "Quarta riga di prova", "Quinta", "Sesta riga", "Settima riga",
    )

    @BeforeTest
    fun start() {
        L10n.load("it")
        Player.headless = true
        Prefs.style.value = Style.SEAGLASS.key
        Prefs.theme.value = "dark"
    }

    private fun ComposeUiTest.picture(name: String) {
        waitForIdle()
        val folder = System.getenv("SEAGLASS_RENDERS")?.takeIf { it.isNotBlank() } ?: return
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(File(folder).apply { mkdirs() }, "$name.png"))
    }

    @Test
    fun aVerseIsPickedAndDrawn() = runDesktopComposeUiTest(width = 480, height = 760) {
        setContent { SeaglassTheme { Column(Modifier.fillMaxSize().background(LocalPalette.current.card)) { VersePicker(song, lines, Color(0xFF2E7D8C)) {} } } }
        onNodeWithText("Scegli almeno una riga").assertIsDisplayed()
        onNodeWithText("Terza riga").performClick()
        onNodeWithText("Quinta").performClick()
        picture("verse-pick")
        onNodeWithText("Crea l'immagine").performClick()
        onNodeWithText("Quarta riga di prova").assertExists()
        onNodeWithText("Sesta riga").assertDoesNotExist()
        picture("verse-story")
        onNodeWithText("Scegli altre righe").performClick()
        onNodeWithText("Sesta riga").assertExists()
    }

    @Test
    fun theVersesDialog() = runDesktopComposeUiTest(width = 900, height = 820) {
        setContent { SeaglassTheme { VerseDialog(song, lines) {} } }
        for (theme in listOf("dark", "light")) {
            Prefs.theme.value = theme
            onNodeWithText("Condividi una strofa").assertIsDisplayed()
            waitForIdle()
            val folder = System.getenv("SEAGLASS_RENDERS")?.takeIf { it.isNotBlank() } ?: continue
            ImageIO.write(onNode(isDialog()).captureToImage().toAwtImage(), "png", File(folder, "verse-dialog-$theme.png"))
        }
    }

    @Test
    fun aLongVerseFits() = runDesktopComposeUiTest(width = 360, height = 640) {
        val long = List(5) { "Una riga di prova molto lunga che occupa tre righe intere quando le lettere sono grandi, numero ${it + 1}" }
        setContent { SeaglassTheme { VerseStory(song.copy(title = "Un titolo abbastanza lungo da occupare due righe e anche di più"), long, Color(0xFF8C2E5B)) } }
        long.forEach { onNodeWithText(it).assertIsDisplayed() }
        onNodeWithText("Seaglass").assertIsDisplayed()
        picture("verse-long")
    }

    @Test
    fun theLyricsInLatinLettersAndTheirDelay() = runDesktopComposeUiTest(width = 380, height = 700) {
        Player.play(listOf(song), 0, "Prova")
        waitUntil(timeoutMillis = 5_000) { Player.state.value.current?.videoId == song.videoId }
        val russian = listOf("Тихо", "Seaglass", "Первая строка для проверки", "Вторая строка", "Третья")
        // The song's own look for lyrics (it finds none, or no network) comes first.
        waitUntil(timeoutMillis = 20_000) { NowPlayingLyrics.state.value !is LyricsState.Loading }
        Prefs.latinLyrics.value = true
        NowPlayingLyrics.show(LyricsState.Synced(russian.mapIndexed { index, line -> LyricLine(index, index * 4.0, line) }))
        setContent { SeaglassTheme { Box(Modifier.background(LocalPalette.current.card)) { LyricsPanel(compact = true) } } }
        waitUntil(timeoutMillis = 5_000) { runCatching { onNodeWithText("Pervaya stroka dlya proverki").assertExists() }.isSuccess }
        onNodeWithText("Первая строка для проверки").assertExists()
        onNodeWithText("Condividi una strofa").assertExists()
        picture("lyrics-latin")
        NowPlayingLyrics.moveTo(2.0)
        assertEquals(listOf(2.0, 6.0, 10.0, 14.0, 18.0), (NowPlayingLyrics.state.value as LyricsState.Synced).lines.map { it.time })
        assertEquals(2.0, LyricsDelays[song.videoId], "kept for the song")
        NowPlayingLyrics.choose(null)
        assertEquals(0.0, LyricsDelays[song.videoId], "another version starts from its own times")
        Prefs.latinLyrics.value = false
        onNodeWithText("Condividi una strofa").assertDoesNotExist()
    }

    /** Forty lines four seconds apart, the first one sung at [from]. */
    private fun fortyLines(from: Double) = LyricsState.Synced(List(40) { LyricLine(it, from + it * 4.0, "Riga di prova ${it + 1}") })

    /** The panel with the song's lyrics at their end, where the buttons are. */
    private fun ComposeUiTest.lyricsAtTheirEnd() {
        Player.play(listOf(song, song.copy(videoId = "screens-b", title = "Un'altra")), 0, "Prova")
        waitUntil(timeoutMillis = 5_000) { Player.state.value.current?.videoId == song.videoId }
        waitUntil(timeoutMillis = 20_000) { NowPlayingLyrics.state.value !is LyricsState.Loading }
        NowPlayingLyrics.show(fortyLines(from = -200.0), 0.0)
        setContent { SeaglassTheme { Box(Modifier.background(LocalPalette.current.card)) { LyricsPanel(compact = true) } } }
        waitUntil(timeoutMillis = 5_000) { runCatching { onNodeWithText("Condividi una strofa").assertIsDisplayed() }.isSuccess }
    }

    @Test
    fun theVersesDialogStaysWhenTheLyricsMoveOnAndTheSongChanges() = runDesktopComposeUiTest(width = 500, height = 800) {
        lyricsAtTheirEnd()
        onNodeWithText("Condividi una strofa").performClick()
        onNodeWithText("Scegli almeno una riga").assertExists()
        // The first line is the one sung: the list goes back up, away from its buttons.
        NowPlayingLyrics.show(fortyLines(from = 0.0), 0.0)
        waitForIdle()
        onNodeWithText("Scegli almeno una riga").assertExists()
        Player.next()
        waitUntil(timeoutMillis = 5_000) { Player.state.value.current?.videoId == "screens-b" }
        // What the app's own watcher of the songs shows first.
        NowPlayingLyrics.show(LyricsState.Loading, 0.0)
        waitForIdle()
        onNodeWithText("Riga di prova 2").assertExists().performClick()
        onNodeWithText("Crea l'immagine").assertExists()
    }

    @Test
    fun theLyricsWaitWhileTheirTimeIsBeingSet() = runDesktopComposeUiTest(width = 500, height = 800) {
        lyricsAtTheirEnd()
        onNodeWithText("Fonte del testo").performClick()
        onNodeWithContentDescription("Mostra il testo dopo").assertExists()
        NowPlayingLyrics.show(fortyLines(from = 0.0), 0.0)
        waitForIdle()
        onNodeWithContentDescription("Mostra il testo dopo").assertExists().performClick()
        assertEquals(0.5, NowPlayingLyrics.delay.value)
    }

    @Test
    fun aHiddenArtistLeavesThePicksOnScreen() {
        val picks = Load.Done(listOf(song, song.copy(videoId = "screens-c", artists = listOf("Marea"))))
        assertEquals(2, withoutHidden(picks).value?.size)
        HiddenArtists.hide("Le Onde")
        assertEquals(listOf("screens-c"), withoutHidden(picks).value?.map { it.videoId })
        HiddenArtists.show("Le Onde")
    }

    @Test
    fun theDelayOfTheLyrics() = runDesktopComposeUiTest(width = 340, height = 80) {
        val delay = mutableDoubleStateOf(0.0)
        setContent { SeaglassTheme { Box(Modifier.background(LocalPalette.current.card)) { LyricsDelayRow(delay.doubleValue) { delay.doubleValue = it } } } }
        repeat(3) { onNodeWithContentDescription("Mostra il testo dopo").performClick() }
        assertEquals(1.5, delay.doubleValue)
        onNodeWithText("+1,5 s").assertIsDisplayed()
        picture("lyrics-delay")
        onNodeWithText("Rimetti a posto").performClick()
        onNodeWithText("0,0 s").assertIsDisplayed()
        repeat(25) { onNodeWithContentDescription("Mostra il testo prima").performClick() }
        assertEquals(-10.0, delay.doubleValue, "no further than the limit")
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
    fun theYear() = runDesktopComposeUiTest(width = 360, height = 640) {
        setContent { SeaglassTheme { SharedStory(rememberGraphicsLayer(), Modifier.width(360.dp)) { RecapStoryCard(recap(RecapPeriod.Year(2026), 900), Color(0xFFE5487A)) } } }
        picture("recap-year")
        onNodeWithText("2026").assertIsDisplayed()
        onNodeWithText("Il mese con più musica: agosto").assertIsDisplayed()
        onNodeWithText("3  Le Onde").assertIsDisplayed()
    }

    @Test
    fun theMonth() = runDesktopComposeUiTest(width = 360, height = 640) {
        setContent { SeaglassTheme { SharedStory(rememberGraphicsLayer(), Modifier.width(360.dp)) { RecapStoryCard(recap(RecapPeriod.Month(java.time.YearMonth.of(2026, 8)), 900), Color(0xFF2E7D8C)) } } }
        picture("recap-month")
        onNodeWithText("Agosto 2026").assertIsDisplayed()
    }

    @Test
    fun theStatistics() = runDesktopComposeUiTest(width = 760, height = 1250) {
        val zone = ZoneId.systemDefault()
        val events = List(120) { index ->
            val date = LocalDateTime.of(2026, 11, 1 + index * 5 % 23, (7 + index * index) % 24, 10).atZone(zone).toInstant().toEpochMilli()
            ListenEvent("s${index % 9}", "Le Onde", date, 200.0, 220.0, false, "Canzone numero ${index % 9}")
        }
        val dark = mutableStateOf(true)
        setContent {
            SeaglassTheme {
                val ink = if (dark.value) Color.White else Color.Black
                Box(Modifier.size(760.dp, 1250.dp).background(if (dark.value) Color(0xFF101014) else Color.White)) {
                    ListeningStatsBody(events, java.time.YearMonth.of(2026, 11), { null }, StatsColors(ink, ink.copy(alpha = 0.6f), Color(0xFFE5487A)), Modifier.width(560.dp))
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Giorno per giorno").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Scegli un giorno per vedere i brani ascoltati.").assertExists()
        onNodeWithContentDescription("1 novembre 2026, 20 minuti").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Le Onde").fetchSemanticsNodes().isNotEmpty() }
        picture("statistics")
        dark.value = false
        picture("statistics-light")
    }

    @Test
    fun theRecapsPage() = runDesktopComposeUiTest(width = 760, height = 1050) {
        val dark = mutableStateOf(true)
        setContent { SeaglassTheme { Box(Modifier.size(760.dp, 1050.dp).background(if (dark.value) Color(0xFF101014) else Color.White)) { RecapPage(year = true) } } }
        waitForIdle()
        onNodeWithText("Il tuo anno").assertExists()
        picture("recap-page")
        onNodeWithText("Mese").performClick()
        onNodeWithText("Riepilogo del mese").assertExists()
        Prefs.theme.value = "light"
        dark.value = false
        picture("recap-page-light")
    }

    @Test
    fun hiddenArtistsAndListenBrainz() = runDesktopComposeUiTest(width = 900, height = 700) {
        HiddenArtists.hide("Le Onde")
        HiddenArtists.hide("Orchestra del Porto Vecchio di Ponente e dei suoi Amici")
        setContent { SeaglassTheme { Box(Modifier.background(Color(0xFF101014))) { SettingsPage() } } }
        onNodeWithText("Artisti nascosti").performScrollTo()
        onNodeWithText("Le Onde").performScrollTo().assertIsDisplayed()
        picture("hidden-artists")
        HiddenArtists.names.value.forEach(HiddenArtists::show)
        onNodeWithText("Nessun artista nascosto").performScrollTo().assertIsDisplayed()
        onNodeWithText("Testo in lettere latine").performScrollTo()
        picture("settings-lyrics")
        onNodeWithText("Token utente").performScrollTo().performTextInput("non valido")
        onNodeWithText("Apri la pagina con il tuo token").performScrollTo()
        onNodeWithText("Connetti").performClick()
        waitUntil(timeoutMillis = 5_000) { runCatching { onNodeWithText("Token non valido: copialo di nuovo dalla pagina di ListenBrainz.").assertExists() }.isSuccess }
        picture("listenbrainz")
    }

    /** "Cerca nelle impostazioni": only the settings looked for, under their topic. */
    @Test
    fun theSettingsAreSearched() = runDesktopComposeUiTest(width = 900, height = 700) {
        setContent { SeaglassTheme { Box(Modifier.background(Color(0xFF101014))) { SettingsPage() } } }
        val field = onNodeWithText("Cerca nelle impostazioni")
        field.performTextInput("mischia")
        onNodeWithText("Mischia persistente").assertIsDisplayed()
        onNodeWithText("Radio automatica").assertDoesNotExist()
        onNodeWithText("Uscita audio").assertDoesNotExist()
        picture("settings-search")
        onNodeWithText("mischia").performTextInput("zzz")
        onNodeWithText("Nessuna impostazione trovata").assertIsDisplayed()
    }
}
