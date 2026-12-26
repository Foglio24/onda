package com.onda.seaglass.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.model.Track
import com.onda.seaglass.room.NearbyProblem
import com.onda.seaglass.room.NearbyRoom
import com.onda.seaglass.room.NearbyState
import com.onda.seaglass.room.RoomAsk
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
    private val people = listOf(RoomPerson(1, "Anna", true), RoomPerson(2, "Bruno", true), RoomPerson(3, "Un nome piuttosto lungo, di quaranta car", true), RoomPerson(4, "🎧 Dario", false, listens = false))
    private val shared = listOf("Mare di vetro", "Corrente", "Scogliera al tramonto con un titolo molto lungo", "Bassa marea", "Faro spento", "Onda lunga").mapIndexed { at, title ->
        Track(videoId = "song$at", title = title, artists = listOf("Le Onde"))
    }
    private val room = RoomInfo("K7M2QX", me = 1, host = 1, open = true, people = people, connected = true, pausedForMe = false, onlyHere = false,
        queue = shared, index = 0, by = listOf(null, 2, 1, 4, null, null))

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
                RoomDialog(state.value, "", onOpen = { did += "open $it" }, onJoin = { code, name -> did += "join $code $name" }, onLeave = { did += "leave" }, onDismiss = {})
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

    private fun ComposeUiTest.window(name: String) {
        waitForIdle()
        val folder = System.getenv("SEAGLASS_RENDERS")?.takeIf { it.isNotBlank() } ?: return
        ImageIO.write(onNode(isRoot()).captureToImage().toAwtImage(), "png", File(File(folder).apply { mkdirs() }, "$name.png"))
    }

    /** The panel on the right, as wide as given, in every look. */
    @Test
    fun insideARoom() = runDesktopComposeUiTest(width = 340, height = 860) {
        val did = mutableListOf<String>()
        val shown = mutableStateOf(room)
        setContent {
            SeaglassTheme {
                Column(Modifier.fillMaxSize().background(LocalPalette.current.page).padding(top = 16.dp)) {
                    RoomPanel(
                        shown.value,
                        RoomActions(
                            onInvite = { did += "invite" }, onLeave = { did += "leave" }, onPeople = { did += "people" }, onDevice = { did += "device" }, onAdd = { did += "add" },
                            onEveryone = { did += "everyone $it" }, onResume = { did += "resume" }, onChoose = { did += "$it" },
                        ),
                    )
                }
            }
        }
        onNodeWithText("La tua stanza").assertIsDisplayed()
        window("room-panel-holder")
        for (text in listOf("Invita", "Esci dalla stanza", "Tutti possono scegliere la musica", "Aggiungi brani")) onNodeWithText(text).performClick()
        onNodeWithText("Su questo dispositivo").performClick()
        assertEquals(listOf("invite", "leave", "everyone false", "add"), did)
        did.clear()
        for (style in Style.entries) for (theme in listOf("dark", "light")) {
            Prefs.style.value = style.key
            Prefs.theme.value = theme
            shown.value = room.copy(me = 2, listens = false)
            onNodeWithText("Stanza di Anna").assertIsDisplayed()
            window("room-panel-${style.key}-$theme")
        }
        onNodeWithText("Sul dispositivo di Anna").performClick()
        onNodeWithContentDescription("Chi c'è nella stanza: Anna, Bruno, Un nome piuttosto lungo, di quaranta car, 🎧 Dario").performClick()
        assertEquals(listOf("device", "people"), did)
        // A guest where only the holder chooses: the same queue, and nothing to change in it.
        did.clear()
        shown.value = room.copy(me = 2, open = false, pausedForMe = true)
        onNodeWithText("In questa stanza la musica la sceglie solo Anna.").assertIsDisplayed()
        onNodeWithText("Riprendi con gli altri").performClick()
        onNodeWithText("Corrente").performClick()
        for (gone in listOf("Tutti possono scegliere la musica", "Aggiungi brani")) onNodeWithText(gone).assertDoesNotExist()
        onAllNodesWithContentDescription("Sposta", useUnmergedTree = true).assertCountEquals(0)
        assertEquals(listOf("resume"), did)
        shown.value = room.copy(queue = emptyList(), by = emptyList(), people = people.take(1))
        onNodeWithText("La coda è vuota.").assertIsDisplayed()
        onNodeWithText("Stanza aperta: manda il link per ascoltare insieme.").assertIsDisplayed()
    }

    /** The queue everyone shares: who added each song, and what a click, the cross and the handle ask of the room. */
    @Test
    fun theRoomsQueue() = runDesktopComposeUiTest(width = 340, height = 900) {
        val info = mutableStateOf(room.copy(me = 2))
        val asked = ArrayList<RoomAsk>()
        setContent { SeaglassTheme { Column(Modifier.fillMaxSize().background(LocalPalette.current.page)) { RoomPanel(info.value, RoomActions(onChoose = { asked += it })) } } }
        for (name in listOf("Bruno", "Anna", "🎧 Dario")) onNodeWithContentDescription("Aggiunto da $name").assertIsDisplayed()
        onNodeWithText("Bassa marea").performClick()
        onNodeWithText("Corrente").performMouseInput { moveTo(center) }
        onNodeWithContentDescription("Rimuovi", useUnmergedTree = true).performClick()
        assertEquals(listOf<RoomAsk>(RoomAsk.Jump(3, "song3"), RoomAsk.Remove(1, "song1")), asked)

        // The first one to come goes two places down: said once, when it's left.
        asked.clear()
        fun titles() = shared.map { it.title }.filter { onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }.sortedBy { onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
        val handle = onAllNodesWithContentDescription("Sposta", useUnmergedTree = true)[0]
        handle.performTouchInput { down(center) }
        repeat(24) {
            handle.performTouchInput { moveBy(Offset(0f, 5.6f)) }
            waitForIdle()
        }
        window("room-panel-moving")
        assertEquals(emptyList<RoomAsk>(), asked)
        handle.performTouchInput { up() }
        waitForIdle()
        assertEquals(listOf<RoomAsk>(RoomAsk.Move(1, 3, "song1")), asked)
        assertEquals(listOf(0, 2, 3, 1, 4, 5).map { shared[it].title }, titles())
        // A move the room never answers (refused, or lost) doesn't leave this computer with an order of its own.
        mainClock.advanceTimeBy(3_500)
        assertEquals(shared.map { it.title }, titles())
        info.value = info.value.copy(queue = shared.take(3), by = listOf(null, 2, 1))
        waitForIdle()
        assertEquals(shared.take(3).map { it.title }, titles())
    }

    /** The invitation: its link, the devices nearby (only of who holds the room) and a code a camera reads. */
    @Test
    fun invitingToTheRoom() = runDesktopComposeUiTest(width = 900, height = 820) {
        val did = mutableListOf<String>()
        val shown = mutableStateOf(room)
        val link = "https://account.mystudioappweb.com/r/K7M2QX"
        setContent { SeaglassTheme { RoomBox({}) { InviteContent(shown.value, link, { did += "copy" }, NearbyPart(on = true, onSwitch = { did += "nearby $it" })) } } }
        onNodeWithText("Copia link").performClick()
        onNodeWithText("Dispositivi vicini").performClick()
        assertEquals(listOf("copy", "nearby false"), did)
        picture("room-invite")
        val drawn = onNode(isDialog()).captureToImage().toAwtImage()
        val pixels = drawn.getRGB(0, 0, drawn.width, drawn.height, null, 0, drawn.width)
        val image = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(com.google.zxing.RGBLuminanceSource(drawn.width, drawn.height, pixels)))
        assertEquals(link, com.google.zxing.qrcode.QRCodeReader().decode(image, mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true)).text)
        shown.value = room.copy(me = 2)
        onNodeWithText("Dispositivi vicini").assertDoesNotExist()
    }

    @Test
    fun whosInTheRoomAndHowToLeave() = runDesktopComposeUiTest(width = 900, height = 820) {
        val did = mutableListOf<String>()
        setContent {
            SeaglassTheme {
                RoomBox({}) {
                    PeopleContent(room.copy(me = 2, people = people.map { it.copy(here = it.id != 3) }))
                    LeaveContent({ did += "leave" }, { did += "close" })
                }
            }
        }
        for (text in listOf("Bruno · tu", "Tiene la stanza", "Si sta ricollegando…", "Ascolta dal dispositivo di Anna")) onNodeWithText(text).assertExists()
        picture("room-people")
        onNodeWithText("Esci e lascia la stanza agli altri").performClick()
        onNodeWithText("Chiudi la stanza per tutti").performClick()
        assertEquals(listOf("leave", "close"), did)
    }

    /** A link opened from outside only asks: heard here, unless one says otherwise. */
    @Test
    fun aLinkOnlyAsks() = runDesktopComposeUiTest(width = 900, height = 860) {
        val did = mutableListOf<String>()
        val glimpse = mutableStateOf<Result<RoomGlimpse?>?>(null)
        setContent {
            SeaglassTheme { RoomBox({}) { JoinContent("K7M2QX", glimpse.value, nearby = false, "Bruno", inRoom = false, onJoin = { name, listens -> did += "$name $listens" }, onDismiss = { did += "no" }) } }
        }
        onNodeWithText("Cerco la stanza K7M2QX…").assertIsDisplayed()
        onNodeWithText("Entra").assertDoesNotExist()
        glimpse.value = Result.success(RoomGlimpse(2, "Anna", false))
        onNodeWithText("Vuoi entrare nella stanza di Anna?").assertIsDisplayed()
        onNodeWithText("Su questo dispositivo").assertIsSelected()
        assertEquals(emptyList(), did)
        onNodeWithText("Entra").performClick()
        onNodeWithText("Sul dispositivo di Anna").performClick()
        onNodeWithText("Entra").performClick()
        assertEquals(listOf("Bruno true", "Bruno false"), did)
        for ((found, text) in listOf(
            Result.success(null) to "Questa stanza non c'è più: chiedi un nuovo link.", Result.success(RoomGlimpse(20, "Anna", true)) to "Questa stanza è al completo.",
            Result.failure<RoomGlimpse?>(java.io.IOException("offline")) to "Connessione non riuscita. Controlla la rete e riprova.",
        )) {
            glimpse.value = found
            onNodeWithText(text).assertIsDisplayed()
            onNodeWithText("Entra").assertDoesNotExist()
        }
    }

    /** A room next door: nothing is joined by itself, and the music would be heard twice, so it stays on the other device. */
    @Test
    fun aRoomNextDoorAsks() = runDesktopComposeUiTest(width = 900, height = 860) {
        val did = mutableListOf<String>()
        setContent {
            SeaglassTheme { RoomBox({}) { JoinContent("K7M2QX", Result.success(RoomGlimpse(3, "Anna", false)), nearby = true, "Bruno", inRoom = true, onJoin = { name, listens -> did += "$name $listens" }, onDismiss = { did += "no" }) } }
        }
        onNodeWithText("Sul dispositivo di Anna").assertIsSelected()
        onNodeWithText("Se entri, esci dalla stanza in cui sei ora.", substring = true).assertExists()
        picture("room-nearby-asks")
        onNodeWithText("Entra").performClick()
        onNodeWithText("Non ora").performClick()
        assertEquals(listOf("Bruno false", "no"), did)
    }

    /** "Aggiungi brani": first what's like the song playing, then what one looks for; a click adds. */
    @Test
    fun addingSongsToTheRoom() = runDesktopComposeUiTest(width = 900, height = 820) {
        val added = mutableListOf<String>()
        setContent {
            SeaglassTheme { RoomBox({}, 520.dp) { AddSongs(shared[0], { added += it.videoId }, similar = { shared.drop(1) }, search = { words -> listOf(shared[4].copy(title = "Trovato: $words")) }) } }
        }
        waitForIdle()
        onNodeWithText("Simili a quello che ascoltate").assertIsDisplayed()
        onNodeWithText("Corrente").performClick()
        picture("room-add")
        onNodeWithContentDescription("Aggiunto alla coda").assertIsDisplayed()
        onNodeWithText("Cerca su YouTube Music").performTextInput("faro")
        mainClock.advanceTimeBy(500)
        waitForIdle()
        onNodeWithText("Trovato: faro").performClick()
        assertEquals(listOf("song1", "song4"), added)
    }

    /** "Dispositivi vicini": the switch, the rooms next door and what keeps it from working. */
    @Test
    fun roomsNextDoor() = runDesktopComposeUiTest(width = 900, height = 900) {
        val did = mutableListOf<String>()
        val state = mutableStateOf(RoomState())
        val on = mutableStateOf(false)
        val around = mutableStateOf(NearbyState())
        setContent {
            SeaglassTheme {
                RoomDialog(state.value, "Anna", onOpen = {}, onJoin = { _, _ -> }, onLeave = {}, onDismiss = {},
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
