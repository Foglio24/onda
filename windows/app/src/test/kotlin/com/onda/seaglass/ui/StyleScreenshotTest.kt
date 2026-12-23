package com.onda.seaglass.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Paths
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.security.MessageDigest
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pictures of the window in each interface style, dark and light (the Home, a playlist, the library, the
 * settings, the full player, the account's welcome), drawn off screen with invented songs and drawn covers, without the network: a
 * look at the styles without a Windows computer. Only with -Dseaglass.shots=<folder> (gradle:
 * -Pshots=<folder>); otherwise it does nothing. -Dseaglass.shots.only=seaglass-dark,classic draws only the
 * pictures whose name has one of those, and -Dseaglass.shots.size=980x640 in another size.
 */
@OptIn(ExperimentalTestApi::class)
class StyleScreenshotTest {
    @Test
    fun everyStyleDarkAndLight() {
        val folder = System.getProperty("seaglass.shots")?.takeIf { it.isNotBlank() } ?: return
        val out = File(folder).apply { mkdirs() }
        val only = System.getProperty("seaglass.shots.only")?.split(",")?.filter { it.isNotBlank() }.orEmpty()
        val (width, height) = (System.getProperty("seaglass.shots.size")?.takeIf { "x" in it } ?: "1440x900").split("x").map { it.toInt() }
        Player.headless = true
        L10n.load(System.getProperty("seaglass.shots.language") ?: "it")
        Library.init()
        Recommendations.init()
        val songs = List(24) { index -> song(index) }
        val playlists = listOf("Estate 2026" to 0, "Corsa" to 7, "Serata" to 13, "In viaggio" to 5).map { (name, from) ->
            Playlist(name = name, tracks = (songs + songs).drop(from).take(9))
        }
        Library.applySync(liked = songs.take(12), playlists = playlists, history = songs.reversed().take(14))
        val album = playlists.first()
        Player.play(album.tracks, 2, album.name, shuffled = true, playlistId = album.id)
        val scenes = listOf("home", "playlist", "library", "settings", "player", "welcome")
        for (style in Style.entries) for (dark in listOf(true, false)) for (scene in scenes) {
            val name = "${style.key}-${if (dark) "dark" else "light"}-$scene"
            if (only.isNotEmpty() && only.none { it in name }) continue
            Nav.section(
                when (scene) {
                    "settings" -> Route.Settings
                    "playlist" -> Route.Playlist(album.id)
                    "library" -> Route.Playlists
                    else -> Route.Home
                },
            )
            Nav.panel = if (scene == "library") Nav.Panel.NONE else Nav.Panel.NOW_PLAYING
            Nav.fullPlayer = scene == "player"
            Nav.accountWelcome = scene == "welcome"
            // Through the settings, as a user would choose them, so the Aspetto group shows the choice too.
            Prefs.style.value = style.key
            Prefs.theme.value = if (dark) "dark" else "light"
            Prefs.accent.value = Accent.PINK.key
            runDesktopComposeUiTest(width = width, height = height) {
                // The clock moves by hand: the waves and banners that animate never let it settle.
                mainClock.autoAdvance = false
                setContent { SeaglassTheme { Shell() } }
                repeat(5) {
                    mainClock.advanceTimeBy(300)
                    Thread.sleep(120)
                }
                val image = onRoot().captureToImage().toAwtImage()
                val file = File(out, "$name.png")
                ImageIO.write(image, "png", file)
                assertTrue(file.length() > 0)
            }
        }
    }

    private val artists = listOf("Marea Lenta", "Costa Nord", "Vetro", "Le Onde Corte", "Sale", "Faro 9")
    private val titles = listOf("Alba sul molo", "Corrente", "Fondale", "Bassa marea", "Luce verde", "Al largo", "Sabbia", "Riflessi")

    private fun song(index: Int): Track {
        val url = "https://seaglass.invalid/shots/$index.png"
        drawCover(index, url)
        return Track("shots-$index", titles[index % titles.size] + if (index >= titles.size) " ${index / titles.size + 1}" else "",
            listOf(artists[index % artists.size]), "Disco ${index % 4 + 1}", 180.0 + index * 7, url)
    }

    /** A cover of three circles on two colours, put where the image loader keeps what it has downloaded. */
    private fun drawCover(index: Int, url: String) {
        val size = 400
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val hue = index * 0.137f
        g.paint = GradientPaint(0f, 0f, Color.getHSBColor(hue, 0.75f, 0.85f), size.toFloat(), size.toFloat(), Color.getHSBColor(hue + 0.12f, 0.8f, 0.35f))
        g.fillRect(0, 0, size, size)
        repeat(3) { circle ->
            g.color = Color.getHSBColor(hue + 0.3f * circle, 0.5f, 0.95f).let { Color(it.red, it.green, it.blue, 150) }
            val side = 90 + (index * 37 + circle * 61) % 130
            g.fillOval((index * 53 + circle * 120) % (size - side), (index * 91 + circle * 77) % (size - side), side, side)
        }
        g.dispose()
        val name = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        ImageIO.write(image, "png", File(File(Paths.cache, "Images").apply { mkdirs() }, name))
    }
}
