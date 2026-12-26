package com.onda.seaglass.room

import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A program that answers as seaglass-nearby.exe does, and writes down what it is told in the file it's given. */
object MadeUpHelper {
    @JvmStatic
    fun main(args: Array<String>) {
        val log = File(args[0])
        log.appendText("start\n")
        println("radio off")
        while (true) {
            val line = readlnOrNull() ?: break
            log.appendText(line + "\n")
            when (line) {
                "scan" -> println("radio on\nheard ABC234\nheard abc234\nnonsense")
                "announce DEAD22" -> kotlin.system.exitProcess(3)
            }
        }
        log.appendText("end\n")
    }
}

/** The PC's Bluetooth is a program apart: started when needed, ended when not, and nothing breaks when it does. */
class HelperRadioTest {
    private val log = File.createTempFile("seaglass-nearby", ".txt")
    private val helper = listOf(
        File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "com.onda.seaglass.room.MadeUpHelper", log.path,
    )
    /** What the radio does on the main thread, done here in turn. */
    private val main = LinkedBlockingQueue<() -> Unit>()
    private val radio = HelperRadio(helper) { main.put(it) }
    private val heard = mutableListOf<String>()

    init {
        radio.heard = { heard += it }
    }

    @AfterTest fun close() {
        radio.close()
        log.delete()
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            assertTrue(System.nanoTime() < end, "$what: $heard ${radio.problem} ${log.readText()}")
            main.poll(20, TimeUnit.MILLISECONDS)?.invoke()
        }
    }

    private val told get() = log.readLines()

    @Test fun startsOnlyWhenThereIsSomethingToDoAndEndsAfterwards() {
        radio.announce(null)
        radio.listen(false)
        Thread.sleep(200)
        assertEquals(emptyList(), told)
        radio.listen(true)
        until("listening") { heard == listOf("ABC234") }
        assertNull(radio.problem)
        radio.announce("ZX9K2M")
        radio.listen(false)
        until("announcing") { told.lastOrNull() == "rest" }
        assertEquals(1, told.count { it == "start" })
        assertTrue("announce ZX9K2M" in told)
        radio.announce(null)
        until("ended") { told.last() == "end" }
    }

    @Test fun bluetoothOffIsSaid() {
        var changes = 0
        radio.changed = { changes++ }
        radio.announce("ZX9K2M")
        until("off") { radio.problem == NearbyProblem.OFF }
        assertEquals(1, changes)
        radio.listen(true)
        until("on again") { radio.problem == null }
        assertEquals(2, changes)
    }

    /** A driver that crashes takes the program with it, not the app; the next time it's needed it's started again. */
    @Test fun aCrashIsOnlyTheHelpers() {
        radio.announce("DEAD22")
        until("crashed") { radio.problem == NearbyProblem.MISSING }
        radio.announce("ZX9K2M")
        until("again") { told.count { it == "start" } == 2 && "announce ZX9K2M" in told }
        until("known again") { radio.problem == NearbyProblem.OFF }
    }

    @Test fun withoutTheProgramThereIsNoBluetooth() {
        for (nowhere in listOf(null, listOf("/nowhere/seaglass-nearby.exe"))) HelperRadio(nowhere) { main.put(it) }.use { none ->
            none.listen(true)
            until("missing") { none.problem == NearbyProblem.MISSING }
        }
    }

    /** Before an update the program must be gone: Windows doesn't replace a file in use. */
    @Test fun closingWaitsForItsEnd() {
        radio.listen(true)
        until("listening") { heard.isNotEmpty() }
        radio.close()
        assertEquals("end", told.last())
        radio.listen(false)
        radio.listen(true)
        Thread.sleep(300)
        assertFalse(told.count { it == "start" } > 1)
    }
}
