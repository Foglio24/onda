package com.onda.seaglass.room

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.PriorityQueue
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

/** The rooms nearby: what goes on the air, which ones are shown and when they're looked up. The same cases as the iPhone's RoomCheck. */
class NearbyCheck {
    // MARK: The beacon

    @Test fun theCodeIsTheEndOfTheServiceUUID() {
        val uuid = RoomBeacon.uuid("ABC234")
        assertEquals(UUID.fromString("5EA61A55-1157-4E70-8A9C-414243323334"), uuid)
        assertEquals("ABC234", RoomBeacon.code(uuid))
    }

    @Test fun otherServicesAreNotRooms() {
        // Heart rate, an iPhone's own, our own bytes with letters no code has (I and 0), lower case.
        for (other in listOf(
            "0000180D-0000-1000-8000-00805F9B34FB", "D0611E78-BBB4-4591-A5F8-487910AE4366",
            "5EA61A55-1157-4E70-8A9C-494243323334", "5EA61A55-1157-4E70-8A9C-414243303334", "5EA61A55-1157-4E70-8A9C-616263323334",
            "5EA61A55-1157-4E70-8A9D-414243323334", "5EA61A56-1157-4E70-8A9C-414243323334",
        )) assertNull(other, RoomBeacon.code(UUID.fromString(other)))
    }

    @Test fun windowsSaysItInManufacturerData() {
        val data = RoomBeacon.data("ZX9K2M")
        assertArrayEquals("SGR1ZX9K2M".toByteArray(), data)
        assertEquals("ZX9K2M", RoomBeacon.code(data))
        for (other in listOf("", "SGR1", "SGR1ZX9K2", "SGR1ZX9K2MM", "SGR2ZX9K2M", "SGR1ZX9K2o", "SGR1\u0000\u0000\u0000\u0000\u0000\u0000"))
            assertNull(other, RoomBeacon.code(other.toByteArray()))
    }

    // MARK: Which rooms

    private val rooms = NearbyRooms()
    private fun shown(now: Double, own: String? = null) = rooms.shown(now, own).map { it.host }

    @Test fun aRoomIsShownOnceTheServiceSaysWhoseItIs() {
        rooms.heard("ABC234", 0.0)
        assertEquals(emptyList<String>(), shown(0.0))
        assertEquals(listOf("ABC234"), rooms.due(0.0, watching = false))
        // Asked once, however often it's heard.
        rooms.heard("ABC234", 0.2)
        assertEquals(emptyList<String>(), rooms.due(0.2, watching = false))
        rooms.answered("ABC234", RoomGlimpse(2, "Luca", false), 0.4)
        assertEquals(listOf(NearbyRoom("ABC234", "Luca", 2)), rooms.shown(0.4, null))
    }

    @Test fun aRoomNoLongerHeardGoesAway() {
        rooms.heard("ABC234", 0.0)
        rooms.due(0.0, watching = false)
        rooms.answered("ABC234", RoomGlimpse(1, "Luca", false), 0.5)
        rooms.heard("ABC234", 20.0)
        assertEquals(listOf("Luca"), shown(49.0))
        assertEquals(emptyList<String>(), shown(50.5))
        assertTrue(rooms.isEmpty(50.5))
    }

    @Test fun noRoomAFullOneAndOnesOwnAreNotShown() {
        for (code in listOf("AAAAAA", "BBBBBB", "CCCCCC")) rooms.heard(code, 0.0)
        assertEquals(3, rooms.due(0.0, watching = false).size)
        rooms.answered("AAAAAA", null, 0.1)
        rooms.answered("BBBBBB", RoomGlimpse(20, "Anna", true), 0.1)
        rooms.answered("CCCCCC", RoomGlimpse(3, "Io", false), 0.1)
        assertEquals(listOf("Io"), shown(0.2))
        assertEquals(emptyList<String>(), shown(0.2, own = "CCCCCC"))
    }

    @Test fun notNowIsRemembered() {
        rooms.heard("ABC234", 0.0)
        rooms.due(0.0, watching = false)
        rooms.answered("ABC234", RoomGlimpse(1, "Luca", false), 0.1)
        rooms.dismiss("ABC234")
        assertEquals(emptyList<String>(), shown(0.2))
        // Also when it went and came back; the page's list still has it.
        rooms.heard("ABC234", 100.0)
        rooms.due(100.0, watching = false)
        rooms.answered("ABC234", RoomGlimpse(1, "Luca", false), 100.1)
        assertEquals(emptyList<String>(), shown(100.2))
        assertEquals(listOf("Luca"), rooms.shown(100.2, null, all = true).map { it.host })
    }

    @Test fun onlyThePageAsksAgain() {
        rooms.heard("ABC234", 0.0)
        rooms.due(0.0, watching = false)
        rooms.answered("ABC234", RoomGlimpse(1, "Luca", false), 0.1)
        for (at in 1..70) rooms.heard("ABC234", at.toDouble())
        assertEquals(emptyList<String>(), rooms.due(70.0, watching = false))
        assertEquals(listOf("ABC234"), rooms.due(70.0, watching = true))
        rooms.answered("ABC234", RoomGlimpse(4, "Luca", false), 70.1)
        assertEquals(4, rooms.shown(70.2, null).single().people)
        // The room closed meanwhile.
        for (at in 71..140) rooms.heard("ABC234", at.toDouble())
        rooms.due(140.0, watching = true)
        rooms.answered("ABC234", null, 140.1)
        assertEquals(emptyList<String>(), shown(140.2))
    }

    @Test fun aLookThatFailedIsTriedAgainLater() {
        rooms.heard("ABC234", 0.0)
        rooms.due(0.0, watching = false)
        rooms.failed("ABC234", 1.0)
        rooms.heard("ABC234", 5.0)
        assertEquals(emptyList<String>(), rooms.due(5.0, watching = false))
        rooms.heard("ABC234", 22.0)
        assertEquals(listOf("ABC234"), rooms.due(22.0, watching = false))
    }

    /** Someone who fills the air with made-up codes. */
    @Test fun madeUpCodesNeitherFloodTheServiceNorHideRealRooms() {
        val letters = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        var asked = 0
        for (step in 0 until 600) {
            val now = step / 10.0
            rooms.heard("AAA" + letters[step % 32] + letters[step / 32 % 32] + "A", now)
            for (code in rooms.due(now, watching = true)) {
                asked++
                rooms.answered(code, null, now)
            }
        }
        assertTrue("$asked", asked in 1..10)
        // The room next door is heard over and over: it gets its turn.
        for (step in 0 until 700) {
            val now = 60 + step / 10.0
            rooms.heard("ABC234", now)
            for (code in rooms.due(now, watching = true)) rooms.answered(code, if (code == "ABC234") RoomGlimpse(1, "Luca", false) else null, now)
        }
        assertEquals(listOf("Luca"), shown(130.0))
    }

    @Test fun fiveAtMost() {
        for ((at, code) in listOf("AAAAAA", "BBBBBB", "CCCCCC", "DDDDDD", "EEEEEE", "FFFFFF", "GGGGGG").withIndex()) {
            rooms.heard(code, at / 10.0)
            for (due in rooms.due(at / 10.0, watching = false)) rooms.answered(due, RoomGlimpse(1, due.take(1), false), at / 10.0)
        }
        // The first heard first, and the same ones as long as they're there.
        assertEquals(listOf("A", "B", "C", "D", "E"), shown(1.0))
    }

    // MARK: Looking around

    /** A radio that writes down what it's told. */
    private class MadeUpRadio : NearbyRadio {
        override var heard: (String) -> Unit = {}
        override var changed: () -> Unit = {}
        override var problem: NearbyProblem? = null
        var announced: String? = null
        var listening = false
        var starts = 0
        override fun announce(code: String?) { announced = code }
        override fun listen(on: Boolean) {
            if (on && !listening) starts++
            listening = on
        }
    }

    /** A thread with a clock of its own: only [run] moves it. */
    @OptIn(InternalCoroutinesApi::class)
    private class Time : CoroutineDispatcher(), Delay {
        private class Due(val at: Double, val order: Int, val run: () -> Unit)
        private val waiting = PriorityQueue<Due>(compareBy<Due> { it.at }.thenBy { it.order })
        private var order = 0
        var now = 1_000.0
            private set

        override fun dispatch(context: CoroutineContext, block: Runnable) { waiting += Due(now, order++) { block.run() } }
        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
            waiting += Due(now + timeMillis / 1000.0, order++) { if (continuation.isActive) continuation.resume(Unit) }
        }
        fun run(seconds: Double) {
            val end = now + seconds
            while (waiting.isNotEmpty() && waiting.peek()!!.at <= end) {
                val due = waiting.poll()!!
                now = maxOf(now, due.at)
                due.run()
            }
            now = end
        }
    }

    private val time = Time()
    private val radio = MadeUpRadio()
    private val asked = mutableListOf<String>()
    private var answer: suspend (String) -> RoomGlimpse? = { RoomGlimpse(1, "Luca", false) }
    private val nearby = Nearby(radio, { asked += it; answer(it) }, CoroutineScope(SupervisorJob() + time)) { time.now }

    @Test fun nothingHappensWithTheSwitchOff() {
        nearby.update(on = false, room = null)
        nearby.glance()
        nearby.watch(true)
        time.run(5.0)
        assertFalse(radio.listening)
        nearby.update(on = false, room = "ABC234", holds = true)
        assertNull(radio.announced)
    }

    @Test fun openingTheAppLooksAroundForAFewSeconds() {
        nearby.update(on = true, room = null)
        nearby.glance()
        time.run(1.0)
        assertTrue(radio.listening)
        radio.heard("ABC234")
        time.run(1.0)
        assertEquals("Luca", nearby.state.value.rooms.single().host)
        time.run(10.0)
        assertFalse(radio.listening)
        // The card stays a little, then goes: nobody is listening any more.
        assertEquals(1, nearby.state.value.rooms.size)
        time.run(30.0)
        assertEquals(emptyList<NearbyRoom>(), nearby.state.value.rooms)
        assertEquals(listOf("ABC234"), asked)
    }

    @Test fun comingBackOverAndOverDoesntStartScansOverAndOver() {
        nearby.update(on = true, room = null)
        repeat(10) {
            nearby.glance()
            time.run(1.0)
            nearby.away()
            time.run(1.0)
        }
        assertEquals(1, radio.starts)
        time.run(30.0)
        nearby.glance()
        time.run(1.0)
        assertEquals(2, radio.starts)
    }

    @Test fun thePageKeepsLookingWhileItIsOpen() {
        nearby.update(on = true, room = null)
        nearby.watch(true)
        for (second in 0 until 120) {
            radio.heard("ABC234")
            time.run(1.0)
        }
        assertTrue(radio.listening)
        assertEquals(1, nearby.state.value.rooms.size)
        assertEquals(2, asked.size)
        nearby.watch(false)
        time.run(1.0)
        assertFalse(radio.listening)
    }

    @Test fun whoHoldsARoomIsFoundAndLooksForNoOther() {
        nearby.update(on = true, room = null)
        nearby.watch(true)
        time.run(1.0)
        nearby.update(on = true, room = "ZX9K2M", holds = true)
        time.run(1.0)
        assertEquals("ZX9K2M", radio.announced)
        assertFalse(radio.listening)
        assertFalse(nearby.state.value.looking)
        // A guest isn't the one who invites.
        nearby.update(on = true, room = "ZX9K2M")
        assertNull(radio.announced)
        assertFalse(radio.listening)
        nearby.update(on = true, room = null)
        time.run(1.0)
        assertTrue(radio.listening)
    }

    /** A room just left is still next door: it's in the page's list, not in one's face. */
    @Test fun theRoomJustLeftIsNotOffered() {
        nearby.update(on = true, room = "ABC234")
        nearby.update(on = true, room = null)
        nearby.watch(true)
        radio.heard("ABC234")
        radio.heard("ZX9K2M")
        time.run(1.0)
        assertEquals(listOf("ABC234", "ZX9K2M"), nearby.state.value.rooms.map { it.code })
        assertEquals("ZX9K2M", nearby.state.value.offered?.code)
        nearby.dismiss("ZX9K2M")
        assertNull(nearby.state.value.offered)
    }

    @Test fun turningItOffStopsEverything() {
        nearby.update(on = true, room = null)
        nearby.watch(true)
        radio.heard("ABC234")
        time.run(1.0)
        assertEquals(1, nearby.state.value.rooms.size)
        nearby.update(on = false, room = null)
        assertFalse(radio.listening)
        assertEquals(NearbyState(), nearby.state.value)
        // What was on its way finds nothing to show itself in.
        radio.heard("ABC234")
        time.run(5.0)
        assertEquals(NearbyState(), nearby.state.value)
    }

    @Test fun bluetoothOffIsSaidAndTriedAgainWhenItComesBack() {
        radio.problem = NearbyProblem.OFF
        nearby.update(on = true, room = null)
        nearby.watch(true)
        time.run(1.0)
        assertEquals(NearbyProblem.OFF, nearby.state.value.problem)
        assertFalse(nearby.state.value.looking)
        radio.problem = null
        radio.changed()
        time.run(1.0)
        assertNull(nearby.state.value.problem)
        assertTrue(radio.listening)
    }

    @Test fun anAnswerThatComesLateIsStillTheRooms() {
        val late = CompletableDeferred<RoomGlimpse?>()
        answer = { late.await() }
        nearby.update(on = true, room = null)
        nearby.watch(true)
        radio.heard("ABC234")
        time.run(8.0)
        radio.heard("ABC234")
        assertEquals(emptyList<NearbyRoom>(), nearby.state.value.rooms)
        late.complete(RoomGlimpse(1, "Luca", false))
        time.run(1.0)
        assertEquals("Luca", nearby.state.value.rooms.single().host)
        assertEquals(1, asked.size)
    }
}
