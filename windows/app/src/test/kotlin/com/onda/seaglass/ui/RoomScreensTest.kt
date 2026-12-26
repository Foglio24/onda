package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.room.NearbyProblem
import com.onda.seaglass.room.NearbyRoom
import com.onda.seaglass.room.NearbyState
import com.onda.seaglass.room.RoomEnd
import com.onda.seaglass.room.RoomGlimpse
import com.onda.seaglass.room.RoomInfo
import com.onda.seaglass.room.RoomPerson
import com.onda.seaglass.room.RoomState
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** "Ascolta insieme" on screen, with invented people and without the network. SEAGLASS_RENDERS=<folder> saves the pictures. */
@OptIn(ExperimentalTestApi::class)
class RoomScreensTest {
    private val people = listOf(RoomPerson(1, "Anna", true), RoomPerson(2, "Bruno", true), RoomPerson(3, "Un nome piuttosto lungo, di quaranta car", true), RoomPerson(4, "🎧 Dario", false))
    private val room = RoomInfo("K7M2QX", me = 1, host = 1, open = true, people = people, connected = true, pausedForMe = false, onlyHere = false)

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
        ImageIO.write(onNode(isDialog()).captureToImage().toAwtImage(), "png", File(File(folder).apply { mkdirs() }, "$name.png"))
    }

    @Test
    fun aRoomIsOpenedOrJoined() = runDesktopComposeUiTest(width = 900, height = 820) {
        val did = mutableListOf<String>()
        val state = mutableStateOf(RoomState())
        setContent {
            SeaglassTheme {
                RoomDialog(state.value, "", "https://account.seaglass.test", onOpen = { did += "open $it" }, onJoin = { code, name -> did += "join $code $name" },
                    onLeave = { did += "leave" }, onCloseRoom = { did += "close" }, onEveryone = { did += "everyone $it" }, onCopy = { did += "copy $it" }, onDismiss = {})
            }
        }
        onNodeWithText("Apri una stanza").assertIsNotEnabled()
        onNodeWithText("Il tuo nome").performTextInput("Anna")
        onNodeWithText("Apri una stanza").assertIsEnabled().performClick()
        picture("room-outside")
        onNodeWithText("Codice o link di una stanza").performTextInput("https://account.mystudioappweb.com/r/k7m2qx")
        onNodeWithText("Entra nella stanza").assertIsEnabled().performClick()
        assertEquals(listOf("open Anna", "join K7M2QX Anna"), did)
        state.value = RoomState(entering = true)
        onNodeWithText("Connessione alla stanza…").assertIsDisplayed()
        state.value = RoomState(end = RoomEnd.NOT_FOUND)
        onNodeWithText("Questa stanza non c'è più: chiedi un nuovo link.").assertIsDisplayed()
        picture("room-not-found")
    }

    @Test
    fun insideARoom() = runDesktopComposeUiTest(width = 900, height = 820) {
        val did = mutableListOf<String>()
        val state = mutableStateOf(RoomState(room))
        setContent {
            SeaglassTheme {
                RoomDialog(state.value, "Anna", "https://account.seaglass.test", onOpen = {}, onJoin = { _, _ -> }, onLeave = { did += "leave" }, onCloseRoom = { did += "close" },
                    onEveryone = { did += "everyone $it" }, onCopy = { did += "copy $it" }, onDismiss = {})
            }
        }
        onNodeWithText("K7M2QX").assertIsDisplayed()
        onNodeWithText("Ascoltate insieme in 3.").assertIsDisplayed()
        picture("room-holder")
        onNodeWithText("Copia link").performClick()
        onNodeWithText("Tutti possono scegliere la musica").performClick()
        onNodeWithText("Esci dalla stanza").performClick()
        assertEquals(listOf("copy K7M2QX", "everyone false", "leave"), did)
        // A guest where only the holder chooses.
        Prefs.theme.value = "light"
        state.value = RoomState(room.copy(me = 2, open = false, people = people.take(2)))
        onNodeWithText("In questa stanza la musica la sceglie solo Anna.").assertIsDisplayed()
        onNodeWithText("Tutti possono scegliere la musica").assertDoesNotExist()
        onNodeWithText("Chiudi la stanza per tutti").assertDoesNotExist()
        onNodeWithText("Ascolti insieme a Anna.").assertIsDisplayed()
        picture("room-guest")
    }

    @Test
    fun aLinkOnlyAsks() = runDesktopComposeUiTest(width = 900, height = 820) {
        val did = mutableListOf<String>()
        val glimpse = mutableStateOf<Result<RoomGlimpse?>?>(null)
        setContent { SeaglassTheme { RoomInvitation("K7M2QX", glimpse.value, "Bruno", inRoom = false, onJoin = { did += it }, onDismiss = { did += "no" }) } }
        onNodeWithText("Cerco la stanza K7M2QX…").assertIsDisplayed()
        onNodeWithText("Entra nella stanza").assertDoesNotExist()
        glimpse.value = Result.success(RoomGlimpse(2, "Anna", false))
        onNodeWithText("Anna ti invita ad ascoltare insieme.").assertIsDisplayed()
        picture("room-invitation")
        assertEquals(emptyList(), did)
        onNodeWithText("Entra nella stanza").performClick()
        assertEquals(listOf("Bruno"), did)
        glimpse.value = Result.success(null)
        onNodeWithText("Questa stanza non c'è più: chiedi un nuovo link.").assertIsDisplayed()
        onNodeWithText("Entra nella stanza").assertDoesNotExist()
        glimpse.value = Result.success(RoomGlimpse(20, "Anna", true))
        onNodeWithText("Questa stanza è al completo.").assertIsDisplayed()
        onNodeWithText("Entra nella stanza").assertDoesNotExist()
    }

    /** "Dispositivi vicini": the switch, the rooms next door, what keeps it from working, and the card over the pages. */
    @Test
    fun roomsNextDoor() = runDesktopComposeUiTest(width = 900, height = 900) {
        val did = mutableListOf<String>()
        val state = mutableStateOf(RoomState())
        val on = mutableStateOf(false)
        val around = mutableStateOf(NearbyState())
        setContent {
            SeaglassTheme {
                RoomDialog(state.value, "Anna", "https://account.seaglass.test", onOpen = {}, onJoin = { _, _ -> }, onLeave = {}, onCloseRoom = {}, onEveryone = {}, onCopy = {}, onDismiss = {},
                    nearby = NearbyPart(on.value, around.value, onSwitch = { did += "switch $it" }, onEnter = { did += "enter ${it.code}" }, onSettings = { did += "settings" }))
            }
        }
        onNodeWithText("Cerco stanze qui vicino…").assertDoesNotExist()
        onNodeWithText("Dispositivi vicini").performScrollTo().performClick()
        assertEquals(listOf("switch true"), did)
        on.value = true
        around.value = NearbyState(looking = true)
        onNodeWithText("Cerco stanze qui vicino…").performScrollTo().assertIsDisplayed()
        around.value = NearbyState(problem = NearbyProblem.OFF)
        onNodeWithText("Il Bluetooth è spento: accendilo per trovarvi.").performScrollTo().assertIsDisplayed()
        onNodeWithText("Apri impostazioni Bluetooth").performScrollTo().performClick()
        around.value = NearbyState(problem = NearbyProblem.MISSING)
        onNodeWithText("Apri impostazioni Bluetooth").assertDoesNotExist()
        around.value = NearbyState(listOf(NearbyRoom("ABC234", "Luca", 3), NearbyRoom("ZX9K2M", "", 1)), looking = true)
        onNodeWithText("Persone nella stanza: 3").performScrollTo().assertIsDisplayed()
        onNodeWithText("C'è una stanza qui vicino").assertIsDisplayed()
        picture("room-nearby")
        onNodeWithText("Luca ascolta musica qui vicino").performClick()
        assertEquals(listOf("switch true", "settings", "enter ABC234"), did)
        // Whoever holds a room has the switch too; a guest isn't the one who invites.
        state.value = RoomState(room)
        onNodeWithText("Dispositivi vicini").performScrollTo().assertIsDisplayed()
        picture("room-holder-nearby")
        state.value = RoomState(room.copy(me = 2))
        onNodeWithText("Dispositivi vicini").assertDoesNotExist()
    }

    @Test
    fun aRoomNextDoorIsOnlyOffered() = runDesktopComposeUiTest(width = 900, height = 300) {
        val did = mutableListOf<String>()
        setContent {
            SeaglassTheme {
                Column(Modifier.fillMaxSize().background(LocalPalette.current.page).padding(40.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    NearbyCard(NearbyRoom("ABC234", "Luca", 2), onEnter = { did += "enter" }, onDismiss = { did += "no" })
                    NearbyCard(NearbyRoom("ZX9K2M", "Un nome piuttosto lungo, di quaranta car", 2), onEnter = {}, onDismiss = {})
                }
            }
        }
        onNodeWithText("Luca ascolta musica qui vicino").assertIsDisplayed()
        onAllNodesWithText("Entra")[0].performClick()
        onAllNodesWithText("Non ora")[0].performClick()
        assertEquals(listOf("enter", "no"), did)
        waitForIdle()
        System.getenv("SEAGLASS_RENDERS")?.takeIf { it.isNotBlank() }?.let {
            ImageIO.write(onNode(androidx.compose.ui.test.isRoot()).captureToImage().toAwtImage(), "png", File(File(it).apply { mkdirs() }, "room-card.png"))
        }
    }

    @Test
    fun theBannerSaysHowTheRoomIs() = runDesktopComposeUiTest(width = 900, height = 420) {
        var resumed = false
        setContent {
            SeaglassTheme {
                Column(Modifier.fillMaxSize().background(LocalPalette.current.page)) {
                    listOf(room, room.copy(people = people.take(1)), room.copy(me = 2, pausedForMe = true, people = people.take(2)), room.copy(connected = false), room.copy(onlyHere = true)).forEach {
                        RoomBanner(it, onOpen = {}, onResume = { resumed = true })
                    }
                }
            }
        }
        listOf("Ascoltate insieme in 3.", "Stanza aperta: manda il link per ascoltare insieme.", "In pausa solo per te: gli altri continuano.",
            "Connessione alla stanza persa: sto riprovando.", "Questo brano è un file del tuo dispositivo: gli altri non lo sentono.").forEach { onNodeWithText(it).assertIsDisplayed() }
        onNodeWithText("Riprendi con gli altri").performClick()
        assertEquals(true, resumed)
        waitForIdle()
        System.getenv("SEAGLASS_RENDERS")?.takeIf { it.isNotBlank() }?.let {
            ImageIO.write(onNode(androidx.compose.ui.test.isRoot()).captureToImage().toAwtImage(), "png", File(it, "room-banner.png"))
        }
    }
}
