package com.onda.seaglass.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.Library
import com.onda.seaglass.model.Track
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pictures of the window in each interface style, dark and light (the Home with a song in the bar, the
 * settings, the full player), drawn off screen: a look at the styles without a Windows computer.
 * Only with -Dseaglass.shots=<folder> (gradle: -Pshots=<folder>); otherwise it does nothing.
 */
@OptIn(ExperimentalTestApi::class)
class StyleScreenshotTest {
    @Test
    fun everyStyleDarkAndLight() {
        val folder = System.getProperty("seaglass.shots")?.takeIf { it.isNotBlank() } ?: return
        val out = File(folder).apply { mkdirs() }
        Player.headless = true
        L10n.load(System.getProperty("seaglass.shots.language") ?: "it")
        Library.init()
        if (Library.playlists.value.isEmpty()) {
            Library.createPlaylist("Estate 2026")
            Library.createPlaylist("Corsa")
            Library.createPlaylist("Serata")
        }
        val songs = listOf(
            Track("5NV6Rdv1a3I", "Get Lucky", listOf("Daft Punk"), "Random Access Memories", 248.0, "https://i.ytimg.com/vi/5NV6Rdv1a3I/hqdefault.jpg"),
            Track("ZbZSe6N_BXs", "Happy", listOf("Pharrell Williams"), "G I R L", 233.0, "https://i.ytimg.com/vi/ZbZSe6N_BXs/hqdefault.jpg"),
        )
        Player.play(songs, 0, "Estate 2026")
        val scenes = listOf("home", "settings", "player")
        for (style in Style.entries) for (dark in listOf(true, false)) for (scene in scenes) {
            Nav.section(if (scene == "settings") Route.Settings else Route.Home)
            Nav.panel = Nav.Panel.NOW_PLAYING
            Nav.fullPlayer = scene == "player"
            // Through the settings, as a user would choose them, so the Aspetto group shows the choice too.
            Prefs.style.value = style.key
            Prefs.theme.value = if (dark) "dark" else "light"
            Prefs.accent.value = Accent.PINK.key
            runDesktopComposeUiTest(width = 1440, height = 900) {
                // The clock moves by hand: the waves and banners that animate never let it settle.
                mainClock.autoAdvance = false
                setContent { SeaglassTheme { Shell() } }
                repeat(8) {
                    mainClock.advanceTimeBy(500)
                    Thread.sleep(400)
                }
                val image = onRoot().captureToImage().toAwtImage()
                val file = File(out, "${style.key}-${if (dark) "dark" else "light"}-$scene.png")
                ImageIO.write(image, "png", file)
                assertTrue(file.length() > 0)
            }
        }
    }
}
