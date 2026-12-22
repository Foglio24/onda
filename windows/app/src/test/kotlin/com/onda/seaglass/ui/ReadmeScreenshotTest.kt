package com.onda.seaglass.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.onda.seaglass.audio.Player
import com.onda.seaglass.audio.QueueEntry
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Paths
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.InnerTube
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.LyricLine
import com.onda.seaglass.data.LyricsState
import com.onda.seaglass.data.NowPlayingLyrics
import com.onda.seaglass.model.Playlist
import com.onda.seaglass.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The README's and the website's pictures of Seaglass for Windows, in English, drawn off screen.
 * Only with -Dseaglass.readme=<folder> (gradle: -Preadme=<folder>); otherwise it does nothing.
 *
 * The screens that show lyrics play an invented demo song with invented lines, never a real song's
 * lyrics: they are someone else's words, and these pictures are published.
 */
@OptIn(ExperimentalTestApi::class)
class ReadmeScreenshotTest {
    private val demoCover = "https://seaglass.invalid/readme/demo-cover.png"
    private val demo = Track("seaglass-demo", "Sea Glass", listOf("Seaglass Demo"), "Demo Session", 214.0, demoCover)
    private val demoLines = listOf(
        "Waves are folding into light",
        "Sea glass glowing through the night",
        "Every colour finds its tide",
        "Hold the rhythm, stay inside",
        "Turn it up and let it play",
        "Blue and green will find their way",
        "Waves are folding into light",
    )

    @Test
    fun readmePictures() {
        val folder = System.getProperty("seaglass.readme")?.takeIf { it.isNotBlank() } ?: return
        val out = File(folder).apply { mkdirs() }
        Player.headless = true
        L10n.load("en")
        Library.init()
        writeDemoCover()

        val songs = runBlocking {
            listOf(
                // The first one's cover is the playlist's, and colours the page.
                "The Weeknd Blinding Lights", "Dua Lipa Houdini", "Daft Punk Get Lucky", "Billie Eilish Birds of a Feather",
                "Calvin Harris Feel So Close", "Fred again.. Delilah", "Avicii Levels", "Disclosure Latch", "Rosalía Despechá",
            ).mapNotNull { runCatching { InnerTube.searchSongs(it).firstOrNull() }.getOrNull() }.distinctBy { it.videoId }
        }
        assertTrue(songs.size >= 4, "YouTube Music answered too few searches")
        // A library of its own, in English (the test folder's other tests leave Italian playlists in it).
        val mix = Playlist(name = "Weekend mix", tracks = songs)
        Library.applySync(
            liked = songs.take(4),
            playlists = listOf(mix, Playlist(name = "Running", tracks = songs.drop(2).take(4)), Playlist(name = "Focus", tracks = songs.takeLast(3))),
            history = songs.take(3),
        )

        // A playlist with a real song playing and the panel's artist and credits cards (no lyrics).
        show(mix.tracks, 0, "Weekend mix", position = 52.0, lyrics = LyricsState.Unavailable, playlistId = mix.id)
        shoot(out, "windows-home", Style.SEAGLASS, dark = true, route = Route.Playlist(mix.id), settle = 20)

        // The full player with the demo song's lines.
        show(listOf(demo) + mix.tracks, 0, "Weekend mix", position = 23.0, lyrics = demoLyrics())
        Nav.fullPlayerSide = Nav.FullSide.LYRICS
        shoot(out, "windows-player", Style.SEAGLASS, dark = true, route = Route.Playlist(mix.id), full = true)

        // Onda and Classico, with the lyrics' preview in the panel.
        shoot(out, "windows-onda", Style.ONDA, dark = true, route = Route.Home, settle = 16)
        shoot(out, "windows-classic-light", Style.CLASSIC, dark = false, route = Route.Playlist(mix.id), settle = 12)
    }

    private fun demoLyrics() = LyricsState.Synced(demoLines.mapIndexed { i, text -> LyricLine(i, 4.0 + i * 8.0, text) })

    /** What's playing, set directly: the demo song has no sound to load, and the pictures shouldn't wait on one. */
    @Suppress("UNCHECKED_CAST")
    private fun show(tracks: List<Track>, index: Int, source: String, position: Double, lyrics: LyricsState, playlistId: String? = null) {
        val state = field<MutableStateFlow<Player.State>>(Player, "_state")
        state.value = state.value.copy(
            queue = tracks.map { QueueEntry(it) }, index = index, isPlaying = true, isLoading = false,
            duration = tracks[index].duration ?: 200.0, source = source, playlistId = playlistId, error = null,
        )
        field<MutableStateFlow<Double>>(Player, "_position").value = position
        field<MutableStateFlow<LyricsState>>(NowPlayingLyrics, "_state").value = lyrics
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> field(owner: Any, name: String): T =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as T

    private fun shoot(out: File, name: String, style: Style, dark: Boolean, route: Route, full: Boolean = false, settle: Int = 8) {
        Nav.section(route)
        Nav.panel = Nav.Panel.NOW_PLAYING
        Nav.fullPlayer = full
        Prefs.style.value = style.key
        Prefs.theme.value = if (dark) "dark" else "light"
        Prefs.accent.value = Accent.PINK.key
        runDesktopComposeUiTest(width = 1440, height = 900) {
            mainClock.autoAdvance = false
            setContent { SeaglassTheme { Shell() } }
            repeat(settle) {
                mainClock.advanceTimeBy(500)
                Thread.sleep(500)
            }
            val file = File(out, "$name.png")
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", file)
            assertTrue(file.length() > 0)
        }
    }

    /** The demo song's cover, put where the image loader keeps what it has downloaded. */
    private fun writeDemoCover() {
        val size = 600
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = GradientPaint(0f, 0f, Color(0x0E, 0x5E, 0x6F), size.toFloat(), size.toFloat(), Color(0x3A, 0x1C, 0x71))
        g.fillRect(0, 0, size, size)
        val colours = listOf(Color(0x7F, 0xE0, 0xD0, 120), Color(0x5C, 0xB8, 0xE6, 110), Color(0xC0, 0x84, 0xFC, 100), Color(0xF4, 0x72, 0xB6, 90))
        colours.forEachIndexed { i, colour ->
            val path = Path2D.Double()
            val base = size * (0.42 + i * 0.12)
            path.moveTo(0.0, size.toDouble())
            for (x in 0..size step 6) path.lineTo(x.toDouble(), base + sin(x / size.toDouble() * 2 * PI * 1.3 + i) * 34)
            path.lineTo(size.toDouble(), size.toDouble())
            path.closePath()
            g.color = colour
            g.fill(path)
        }
        g.color = Color(255, 240, 214, 90)
        g.fillOval(size / 2 - 70, size / 4 - 70, 140, 140)
        g.color = Color(255, 255, 255, 210)
        g.stroke = BasicStroke(8f)
        g.drawOval(size / 2 - 70, size / 4 - 70, 140, 140)
        g.dispose()
        val bytes = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        val name = MessageDigest.getInstance("SHA-1").digest(demoCover.toByteArray()).joinToString("") { "%02x".format(it) }
        File(File(Paths.cache, "Images").apply { mkdirs() }, name).writeBytes(bytes)
    }
}
