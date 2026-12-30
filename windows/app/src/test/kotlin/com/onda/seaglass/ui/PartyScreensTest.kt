package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import com.onda.seaglass.audio.PartySession
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.MixFeatures
import com.onda.seaglass.data.MixOrderModel
import com.onda.seaglass.model.Track
import com.onda.seaglass.ui.pages.MixOrderPage
import com.onda.seaglass.ui.pages.SettingsPage
import kotlinx.coroutines.runBlocking
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Modalità serata's settings and "Ordina per il mix", drawn. */
@OptIn(ExperimentalTestApi::class)
class PartyScreensTest {
    @BeforeTest
    fun start() {
        L10n.load("it")
        Player.headless = true
        Prefs.theme.value = "dark"
    }

    @AfterTest
    fun over() {
        PartySession.setOn(false)
        Prefs.partyAutomatic.value = true
        Prefs.style.value = Style.SEAGLASS.key
    }

    private fun ComposeUiTest.picture(name: String) {
        val folder = System.getenv("SEAGLASS_RENDERS")?.takeIf { it.isNotBlank() } ?: return
        waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(File(folder).apply { mkdirs() }, "$name.png"))
    }

    @Test
    fun theEveningsSettings() = runDesktopComposeUiTest(width = 1000, height = 900) {
        Prefs.transition.value = "crossfade"
        setContent { SeaglassTheme { Box(Modifier.background(LocalPalette.current.window)) { SettingsPage() } } }
        onNodeWithText("Segui la serata").performScrollTo()
        assertTrue(onAllNodesWithText("Riordina ora").fetchSemanticsNodes().isEmpty(), "only while it is on")
        PartySession.setOn(true)
        waitForIdle()
        onNodeWithText("Aperitivo").performScrollTo().assertIsDisplayed()
        onNodeWithText("Riordina ora").performScrollTo().assertIsDisplayed()
        picture("party-settings")
        onNodeWithText("Segui la serata").performScrollTo().performClick()
        onNodeWithText("Momento della serata").performScrollTo().assertIsDisplayed()
        // Another transition chosen turns it off.
        onNodeWithText("Passaggio tra i brani").performScrollTo().performClick()
        onNodeWithText("Senza pause").performClick()
        waitForIdle()
        assertEquals(false to "none", Prefs.partyOn.value to Prefs.transition.value)
        Prefs.transition.value = "crossfade"
    }

    private val songs = List(6) { Track("mixsong000$it", "Brano numero ${it + 1}", listOf("Artista")) }

    @Test
    fun theSongsInOrder() {
        val known = mapOf(
            0 to MixFeatures(128.0, 8, false, -9.0), 1 to MixFeatures(100.0, 3, true, -15.0), 2 to MixFeatures(126.0, 9, false, -8.0),
            3 to MixFeatures(null, null, false, -11.0), 4 to MixFeatures(102.0, 3, false, -13.0),
        )
        val model = MixOrderModel(songs, { it != songs[5] }) { known[songs.indexOf(it)] }
        runBlocking { model.analyse() }
        for (style in Style.entries) runDesktopComposeUiTest(width = 900, height = 760) {
            Prefs.style.value = style.key
            setContent {
                SeaglassTheme {
                    val palette = LocalPalette.current
                    LazyColumn(Modifier.background(palette.window)) {
                        mixOrderRows(model, model.state.value, StatsColors(palette.text, palette.secondary, palette.accent)) { RemoteImage(null, Modifier.size(44.dp)) }
                    }
                }
            }
            onNodeWithText("Analizzati 5 brani di 6").assertIsDisplayed()
            onNodeWithText("Ordine suggerito").assertIsDisplayed()
            onNodeWithText("8B").assertIsDisplayed()
            onNodeWithText("3A").assertIsDisplayed()
            onNodeWithText("Non scaricato").assertIsDisplayed()
            picture("mix-order-${style.key}")
        }
    }

    @Test
    fun aPlaylistWithNothingAnalysedIsNotSaved() = runDesktopComposeUiTest(width = 900, height = 760) {
        val playlist = Library.createPlaylist("Prova", songs)
        try {
            setContent { SeaglassTheme { MixOrderPage(playlist.id) } }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Analizzati 0 brani di 6").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(onAllNodesWithText("Salva come nuova playlist").fetchSemanticsNodes().isEmpty())
            onNodeWithText("Senza analisi").assertIsDisplayed()
        } finally {
            Library.deletePlaylist(playlist.id)
        }
    }
}
