package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.data.PodcastPage
import com.onda.seaglass.data.PodcastShow
import com.onda.seaglass.ui.pages.PodcastsPage
import com.onda.seaglass.ui.pages.ShowPage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The podcasts' pages and the player with an episode, invented. SEAGLASS_RENDERS=<folder> also saves their pictures there. */
@OptIn(ExperimentalTestApi::class)
class PodcastScreensTest {
    private val show = PodcastShow("MPSPscreens", "Storie di mare", "Le Onde")
    private val notes = "Di cosa si parla in questa puntata.\n\n0:00 Sigla\n12:30 L'ospite\n1:02:03 Le vostre domande\n\nIl sito: www.example.com."
    private fun episode(index: Int) = PodcastEpisode(
        "screenepis$index", "Puntata $index: un titolo abbastanza lungo da occupare quasi tutta la riga", show.title, show.id, "$index gg fa", 4200.0, notes,
    )
    private val episodes = List(6) { episode(it + 1) }

    @BeforeTest
    fun start() {
        L10n.load("it")
        Player.headless = true
        Prefs.theme.value = "dark"
        episodes.reversed().forEach(PodcastLibrary::played)
        PodcastLibrary.note(episodes[1].videoId, 1500.0, 4210.0)
        PodcastLibrary.setFinished(episodes[2].videoId, true)
    }

    @AfterTest
    fun over() {
        Prefs.style.value = Style.SEAGLASS.key
        Prefs.episodeSpeed.value = 1.0
        if (PodcastLibrary.state.value.isFollowing(show.id)) PodcastLibrary.toggleFollow(show)
    }

    private fun ComposeUiTest.picture(name: String) {
        waitForIdle()
        val folder = System.getenv("SEAGLASS_RENDERS")?.takeIf { it.isNotBlank() } ?: return
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(File(folder).apply { mkdirs() }, "$name.png"))
    }

    @Test
    fun aPodcastsPage() {
        for (style in Style.entries) runDesktopComposeUiTest(width = 900, height = 900) {
            Prefs.style.value = style.key
            setContent {
                SeaglassTheme { Column(Modifier.fillMaxSize().background(LocalPalette.current.page).padding(28.dp)) { ShowPage(PodcastPage(show, notes, episodes, null)) {} } }
            }
            onNodeWithText("Continua").assertIsDisplayed()
            onNodeWithText("Mancano 45 min").assertIsDisplayed()
            onNodeWithText("Riprodotta").assertIsDisplayed()
            picture("podcast-${style.key}")
            if (style == Style.SEAGLASS) onNodeWithContentDescription("Segui").performClick() else onNodeWithText("Segui").performClick()
            assertTrue(PodcastLibrary.state.value.isFollowing(show.id))
            PodcastLibrary.toggleFollow(show)
        }
    }

    @Test
    fun theLibrarysPodcasts() = runDesktopComposeUiTest(width = 900, height = 900) {
        Prefs.style.value = Style.SEAGLASS.key
        PodcastLibrary.toggleFollow(show)
        setContent { SeaglassTheme { Box(Modifier.fillMaxSize().background(LocalPalette.current.page)) { PodcastsPage() } } }
        onNodeWithText("Continua ad ascoltare").assertIsDisplayed()
        onNodeWithText("Seguiti").assertIsDisplayed()
        picture("podcasts")
    }

    @Test
    fun theEpisodesPlayer() {
        Player.play(listOf(episodes[0].track.copy(duration = 4200.0)), 0, show.title)
        for (style in Style.entries) runDesktopComposeUiTest(width = 1240, height = 860) {
            Prefs.style.value = style.key
            Nav.fullPlayerSide = Nav.FullSide.LYRICS
            setContent { SeaglassTheme { FullPlayer() } }
            waitUntil(timeoutMillis = 5_000) { Player.state.value.current?.videoId == episodes[0].videoId }
            onNodeWithText("L'ospite").assertIsDisplayed()
            onNodeWithText("Descrizione").assertIsDisplayed()
            onNodeWithContentDescription("Indietro di 15 secondi").assertIsDisplayed()
            onNodeWithContentDescription("Avanti di 30 secondi").assertIsDisplayed()
            onNodeWithContentDescription("Casuale").assertDoesNotExist()
            onNodeWithContentDescription("Tempo").assertDoesNotExist()
            picture("episode-player-${style.key}")
        }
    }

    @Test
    fun theBarWithAnEpisode() {
        Player.play(listOf(episodes[0].track.copy(duration = 4200.0)), 0, show.title)
        for (style in listOf(Style.SEAGLASS, Style.CLASSIC)) runDesktopComposeUiTest(width = 1240, height = 600) {
            Prefs.style.value = style.key
            setContent { SeaglassTheme { Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.BottomCenter) { PlayerBar() } } }
            waitUntil(timeoutMillis = 5_000) { Player.state.value.current?.videoId == episodes[0].videoId }
            onNodeWithContentDescription("Avanti di 30 secondi").assertIsDisplayed()
            // (The menu opens over the page, above the bar: the window must have room for it.)
            onNodeWithContentDescription("Velocità").performClick()
            onNodeWithText("1,5×").performClick()
            assertEquals(1.5, Prefs.episodeSpeed.value)
            picture("episode-bar-${style.key}")
            Prefs.episodeSpeed.value = 1.0
        }
    }

    @Test
    fun theDescriptionsLinks() {
        val text = linked("Scrivi a ciao@example.com, il sito è www.example.com. Il video: https://example.org/a?b=c)")
        val urls = text.getLinkAnnotations(0, text.length).map { (it.item as androidx.compose.ui.text.LinkAnnotation.Url).url }
        assertEquals(listOf("https://www.example.com", "https://example.org/a?b=c"), urls)
        assertFalse(urls.any { "@" in it })
    }
}
