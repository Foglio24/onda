package com.onda.seaglass.room

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

// The rooms nearby ("Dispositivi vicini"): found by the code each says over Bluetooth, and nothing else. The same file
// on Android and Windows; the iPhone's, iPad's and Mac's is NearbyRooms.swift.

/**
 * A room's code as Bluetooth carries it. iPhone, iPad, Mac and Android say it as the end of a service UUID (the only
 * thing an iPhone may advertise), Windows as manufacturer data (it may not advertise services); everyone reads both.
 */
object RoomBeacon {
    /** The ten bytes every room's UUID starts with; the last six are the code's letters. */
    val service: UUID = UUID.fromString("5EA61A55-1157-4E70-8A9C-000000000000")
    /** The part of [service] to look for. */
    val mask: UUID = UUID.fromString("FFFFFFFF-FFFF-FFFF-FFFF-000000000000")
    /** The company reserved for uses that have none. */
    const val COMPANY = 0xFFFF
    val mark = "SGR1".toByteArray()

    fun uuid(code: String): UUID =
        UUID(service.mostSignificantBits, code.toByteArray().fold(0L) { bits, letter -> bits shl 8 or letter.toLong() } or service.leastSignificantBits)

    fun code(uuid: UUID): String? {
        if (uuid.mostSignificantBits != service.mostSignificantBits || uuid.leastSignificantBits and mask.leastSignificantBits != service.leastSignificantBits) return null
        return read(ByteArray(RoomMessages.CODE) { (uuid.leastSignificantBits shr 8 * (RoomMessages.CODE - 1 - it)).toByte() })
    }

    /** What follows the company in the manufacturer data. */
    fun data(code: String): ByteArray = mark + code.toByteArray()

    fun code(data: ByteArray): String? {
        if (data.size != mark.size + RoomMessages.CODE || !data.copyOf(mark.size).contentEquals(mark)) return null
        return read(data.copyOfRange(mark.size, data.size))
    }

    private fun read(letters: ByteArray): String? = String(letters, Charsets.ISO_8859_1).takeIf { RoomMessages.code(it) == it }
}

/** A room next door: whose it is and how many are in it, as the account service says. */
data class NearbyRoom(val code: String, val host: String, val people: Int)

/** Which of the codes heard are rooms to show, and when to ask the service about them. Times are seconds of any clock. */
class NearbyRooms {
    private class Heard(var last: Double) {
        var times = 1
        var asked: Double? = null
        var failed = false
        var room: NearbyRoom? = null
    }

    /** In the order they were first heard. */
    private val all = LinkedHashMap<String, Heard>()
    private val dismissed = mutableSetOf<String>()
    private val looks = ArrayDeque<Double>()

    fun heard(code: String, now: Double) {
        forgetOld(now)
        val known = all[code]
        if (known != null) {
            known.last = now
            known.times++
            return
        }
        // Someone filling the air with codes: those heard once make way for the others.
        if (all.size >= REMEMBERED) all.minWith(compareBy({ it.value.room != null }, { it.value.times }, { it.value.last })).let { all.remove(it.key) }
        all[code] = Heard(now)
    }

    /** The codes to ask the service about now: each once, and again from time to time only while someone is [watching] the list. */
    fun due(now: Double, watching: Boolean): List<String> {
        forgetOld(now)
        while (looks.isNotEmpty() && now - looks.first() > 60) looks.removeFirst()
        val due = all.filter { (_, heard) ->
            val asked = heard.asked
            when {
                asked == null -> true
                heard.failed -> now - asked > 20
                else -> watching && now - asked > 60
            }
        }.entries.sortedByDescending { it.value.times }.take(LOOKS - looks.size)
        for ((_, heard) in due) {
            heard.asked = now
            heard.failed = false
            looks += now
        }
        return due.map { it.key }
    }

    /** What the service said of [code]: null when there's no such room. */
    fun answered(code: String, room: RoomGlimpse?, now: Double) {
        val heard = all[code] ?: return
        heard.room = room?.takeIf { !it.full }?.let { NearbyRoom(code, it.host, it.people) }
        heard.asked = now
    }

    fun failed(code: String, now: Double) {
        val heard = all[code] ?: return
        heard.failed = true
        heard.asked = now
    }

    /** "Non ora": no longer offered until the app is closed. */
    fun dismiss(code: String) {
        dismissed += code
    }

    /** The rooms to show; [all] of them, or without those answered "Non ora". [own] is the one the user is in. */
    fun shown(now: Double, own: String?, all: Boolean = false): List<NearbyRoom> {
        forgetOld(now)
        return this.all.values.mapNotNull { it.room }.filter { it.code != own && (all || it.code !in dismissed) }.take(SHOWN)
    }

    fun isEmpty(now: Double): Boolean {
        forgetOld(now)
        return all.isEmpty()
    }

    fun clear() = all.clear()

    private fun forgetOld(now: Double) {
        all.values.removeAll { now - it.last > KEPT }
    }

    private companion object {
        const val SHOWN = 5
        const val REMEMBERED = 30
        /** How long a room no longer heard stays. */
        const val KEPT = 30.0
        /** Questions to the service in a minute, whatever is on the air. */
        const val LOOKS = 10
    }
}

/** Why there's nothing to be heard. */
enum class NearbyProblem { MISSING, OFF, NOT_ALLOWED, LOCATION_OFF }

/** The device's Bluetooth. It does what it's told as soon as it can; everything on the main thread. */
interface NearbyRadio {
    /** A room's code was heard. */
    var heard: (String) -> Unit
    /** [problem] changed. */
    var changed: () -> Unit
    val problem: NearbyProblem?
    /** Says [code] to whoever is near; null: nothing. */
    fun announce(code: String?)
    fun listen(on: Boolean)
}

data class NearbyState(
    val rooms: List<NearbyRoom> = emptyList(),
    /** The one to offer to whoever isn't looking at the list. */
    val offered: NearbyRoom? = null,
    val looking: Boolean = false,
    val problem: NearbyProblem? = null,
)

/**
 * When to look around and when to be found. Looks only with the app in front: for a few seconds when it's opened, and as
 * long as the page is open. Whoever holds a room is found for as long as it lasts, and looks for no other.
 */
class Nearby(
    private val radio: NearbyRadio, private val look: suspend (String) -> RoomGlimpse?, private val scope: CoroutineScope, private val now: () -> Double,
) {
    private val rooms = NearbyRooms()
    private val _state = MutableStateFlow(NearbyState())
    val state: StateFlow<NearbyState> = _state

    private var on = false
    private var room: String? = null
    private var holds = false
    private var front = true
    private var watching = false
    private var glanceEnd = Double.NEGATIVE_INFINITY
    private var lastGlance = Double.NEGATIVE_INFINITY
    private var ticker: Job? = null

    init {
        radio.heard = { code ->
            if (listening) {
                rooms.heard(code, now())
                step()
            }
        }
        radio.changed = ::step
    }

    private val listening get() = on && room == null && front && (watching || now() < glanceEnd)

    /** The switch, and the [room] the user is in ([holds]: it's theirs to invite to). */
    fun update(on: Boolean, room: String?, holds: Boolean = false) {
        val left = this.room
        // Next door is where it stays: not to be offered again to whoever has just left it.
        if (left != null && left != room) rooms.dismiss(left)
        if (!on || room != null) rooms.clear()
        this.on = on
        this.room = room
        this.holds = holds
        step()
    }

    /** The app came to the front. (Not a new look each time: Android silences an app that starts looking too often.) */
    fun glance() {
        front = true
        if (now() - lastGlance >= PAUSE) {
            lastGlance = now()
            glanceEnd = now() + GLANCE
        }
        step()
    }

    /** The app is no longer in front. */
    fun away() {
        front = false
        glanceEnd = Double.NEGATIVE_INFINITY
        step()
    }

    /** The page with the list opened, or closed. */
    fun watch(open: Boolean) {
        watching = open
        step()
    }

    fun dismiss(code: String) {
        rooms.dismiss(code)
        step()
    }

    private fun step() {
        val listen = listening
        radio.announce(room?.takeIf { on && holds })
        radio.listen(listen)
        if (listen) for (code in rooms.due(now(), watching)) scope.launch {
            try {
                rooms.answered(code, look(code), now())
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                rooms.failed(code, now())
            }
            step()
        }
        _state.value = if (!on) NearbyState() else NearbyState(
            rooms.shown(now(), room, all = true), rooms.shown(now(), room).firstOrNull(), listen && radio.problem == null, radio.problem,
        )
        // Something is going to end or go away: only then is there a timer.
        if (ticker?.isActive != true && (listen || !rooms.isEmpty(now()))) ticker = scope.launch {
            while (listening || !rooms.isEmpty(now())) {
                delay(2_000)
                step()
            }
        }
    }

    private companion object {
        const val GLANCE = 10.0
        const val PAUSE = 30.0
    }
}
