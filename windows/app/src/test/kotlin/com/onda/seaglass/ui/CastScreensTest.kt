package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.cast.Cast
import com.onda.seaglass.cast.CastDevice
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.model.Track
import java.io.File
import java.net.InetAddress
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Ascolta su" and the player's bars with its button, with invented devices. SEAGLASS_RENDERS=<folder> saves the pictures. */
@OptIn(ExperimentalTestApi::class)
class CastScreensTest {
    private fun device(id: String, name: String, model: String) = CastDevice(id, name, model, InetAddress.getLoopbackAddress(), 8009)
    private val tv = device("tv", "TV del soggiorno", "Chromecast Ultra")
    private val speaker = device("speaker", "Un altoparlante dal nome piuttosto lungo, in cucina", "Google Home Mini")
    private val group = device("group", "Tutta casa", "Google Cast Group")
    private val song = Track(videoId = "cast-screens", title = "Mare di vetro, con un titolo che non sta su una riga", artists = listOf("Le Onde"), duration = 200.0)

    @BeforeTest
    fun start() {
        L10n.load("it")
        Player.headless = true
        Prefs.style.value = Style.SEAGLASS.key
        Prefs.theme.value = "dark"
    }

    @AfterTest
    fun end() {
        Prefs.style.value = Style.SEAGLASS.key
        Prefs.theme.value = "dark"
    }

    private fun ComposeUiTest.picture(name: String) {
        waitForIdle()
        val folder = System.getenv("SEAGLASS_RENDERS")?.takeIf { it.isNotBlank() } ?: return
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(File(folder).apply { mkdirs() }, "$name.png"))
    }

    @Test
    fun theDevicesAreChosen() = runDesktopComposeUiTest(width = 360, height = 420) {
        val did = mutableListOf<String>()
        setContent {
            SeaglassTheme {
                Column(Modifier.background(LocalPalette.current.card)) {
                    CastList(Cast.State(devices = listOf(tv, speaker, group), device = tv), true, onHere = { did += "here" }, onDevice = { did += it.id })
                }
            }
        }
        onNodeWithText("Questo computer").performClick()
        onNodeWithText("Tutta casa").performClick()
        assertEquals(listOf("here", "group"), did)
        onNodeWithText("Su un dispositivo Google Cast", substring = true).assertExists()
        picture("cast-list-on-tv")
    }

    @Test
    fun theListInEveryStyleAndState() {
        val states = listOf(
            "looking" to (Cast.State() to false),
            "none" to (Cast.State() to true),
            "connecting" to (Cast.State(devices = listOf(tv, speaker, group), connecting = speaker) to true),
        )
        listOf("it" to Style.CLASSIC, "de" to Style.ONDA, "ar" to Style.SEAGLASS, "ru" to Style.CLASSIC).forEachIndexed { at, (language, style) ->
            L10n.load(language)
            Prefs.style.value = style.key
            Prefs.theme.value = if (at % 2 == 0) "light" else "dark"
            for ((name, state) in states) runDesktopComposeUiTest(width = 360, height = 300) {
                setContent { SeaglassTheme { Column(Modifier.background(LocalPalette.current.card)) { CastList(state.first, state.second, {}, {}) } } }
                picture("cast-list-$name-$language")
            }
        }
        L10n.load("it")
    }

    /** Whether the player's controls and the buttons beside them are apart, and all inside the window. */
    private fun ComposeUiTest.checkApart(what: String, width: Int, last: String, first: String) {
        val left = onAllNodesWithContentDescription(last)[0].getUnclippedBoundsInRoot()
        val right = onAllNodesWithContentDescription(first)[0].getUnclippedBoundsInRoot()
        val apart = left.right <= right.left || left.bottom <= right.top || right.bottom <= left.top
        assertTrue(apart, "$what at $width: \"$last\" ends at ${left.right}, \"$first\" starts at ${right.left}")
        for (name in listOf("Ascolta su", "Testo", "Coda")) {
            val bounds = onAllNodesWithContentDescription(name)[0].getUnclippedBoundsInRoot()
            assertTrue(bounds.left >= 0.dp && bounds.right <= width.dp, "$what at $width: \"$name\" is from ${bounds.left} to ${bounds.right}")
        }
    }

    @Test
    fun theBarHasRoomForEveryButton() {
        for (style in Style.entries) for (width in listOf(980, 1149, 1180, 1400)) runDesktopComposeUiTest(width = width, height = 110) {
            Prefs.style.value = style.key
            Player.play(listOf(song), 0, "Prova")
            waitUntil(timeoutMillis = 5_000) { Player.state.value.current?.videoId == song.videoId }
            setContent { SeaglassTheme { Box(Modifier.fillMaxWidth().background(LocalPalette.current.window), contentAlignment = Alignment.BottomCenter) { PlayerBar() } } }
            picture("cast-bar-${style.key}-$width")
            checkApart("${style.key}'s bar", width, "Ripeti", if (style == Style.SEAGLASS) "Testo" else "In riproduzione")
        }
    }

    @Test
    fun theFullPlayerHasRoomForEveryButton() {
        for (style in Style.entries) for (width in listOf(980, 1130, 1190, 1280, 1340, 1420, 1470, 1600)) runDesktopComposeUiTest(width = width, height = 190) {
            Prefs.style.value = style.key
            Player.play(listOf(song), 0, "Prova")
            waitUntil(timeoutMillis = 5_000) { Player.state.value.current?.videoId == song.videoId }
            setContent {
                SeaglassTheme {
                    Box(Modifier.fillMaxWidth().background(Color(0xFF303050)).padding(horizontal = 32.dp)) {
                        if (style == Style.SEAGLASS) SeaglassControls("8 battute, a tempo") else RowControls("8 battute, a tempo", Color.White, light = true)
                    }
                }
            }
            picture("cast-full-${style.key}-$width")
            // (Seaglass's keeps repeat and shuffle in the capsule with the rest.)
            checkApart("${style.key}'s full player", width, if (style == Style.SEAGLASS) "Successivo" else "Ripeti", "Testo")
        }
    }
}
