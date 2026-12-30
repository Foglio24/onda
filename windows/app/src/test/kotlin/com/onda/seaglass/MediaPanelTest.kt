package com.onda.seaglass

import com.onda.seaglass.model.Track
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A program that answers as seaglass-media.exe does, and writes down what it is told in the file it's given. */
object MadeUpPanel {
    @JvmStatic
    fun main(args: Array<String>) {
        val log = File(args[0])
        log.appendText("start\n")
        println("ready")
        val input = System.`in`.bufferedReader(Charsets.UTF_8)
        while (true) {
            val line = input.readLine() ?: break
            log.appendText(line + "\n")
            if ("crash" in line) kotlin.system.exitProcess(3)
            if (line.startsWith("song")) println("next\nseek 61000")
        }
        log.appendText("end\n")
    }
}

/** Windows's media panel: told what it needs and no more, and a fault of its program is only its own. */
class MediaPanelTest {
    private val log = File.createTempFile("seaglass-media", ".txt")
    private val program = listOf(
        File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "com.onda.seaglass.MadeUpPanel", log.path,
    )
    private val pressed = CopyOnWriteArrayList<String>()
    private val panel = MediaPanel(program) { pressed += it }

    private fun track(title: String, cover: String? = null) = Track("video", title, listOf("Ada", "Bea"), album = "Uno", artworkUrl = cover)
    private val told get() = log.readLines()

    @AfterTest fun close() {
        panel.close()
        log.delete()
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            assertTrue(System.nanoTime() < end, "$what: $pressed ${log.readText()}")
            Thread.sleep(20)
        }
    }

    @Test fun onlyWhatChangesIsTold() {
        val news = PanelNews()
        val song = track("Perché\tno\n", "https://lh3.googleusercontent.com/x=w60-h60-l90")
        assertEquals(emptyList(), news.lines(song, false, 0.0, 200.0, 0), "the last time's queue, before anything plays")
        assertEquals(
            listOf("song\tPerché no\tAda, Bea\tUno\thttps://lh3.googleusercontent.com/x=w544-h544-l90", "playing 0 200000"),
            news.lines(song, true, 0.0, 200.0, 1_000),
        )
        for (step in 1..19) assertEquals(emptyList(), news.lines(song, true, step * 0.25, 200.0, 1_000L + step * 250), "it goes on by itself")
        assertEquals(listOf("playing 5000 200000"), news.lines(song, true, 5.0, 200.0, 6_000), "every five seconds")
        assertEquals(listOf("playing 90000 200000"), news.lines(song, true, 90.0, 200.0, 6_250), "moved by the user")
        assertEquals(listOf("paused 91000 200000"), news.lines(song, false, 91.0, 200.0, 7_250))
        assertEquals(emptyList(), news.lines(song, false, 91.0, 200.0, 99_000), "paused, nothing changes")
        assertEquals(listOf("paused 10000 200000"), news.lines(song, false, 10.0, 200.0, 99_250))
        assertEquals(listOf("song\tDue\tAda, Bea\tUno\t", "playing 0 100000"), news.lines(track("Due", "C:\\covers\\a.jpg"), true, 0.0, 100.0, 100_000))
        assertEquals(listOf("none"), news.lines(null, false, 0.0, 0.0, 101_000))
        assertEquals(emptyList(), news.lines(null, false, 0.0, 0.0, 102_000))
    }

    @Test fun startsWithTheFirstSongAndEndsWithTheApp() {
        panel.show(track("Uno"), false, 0.0, 100.0)
        Thread.sleep(200)
        assertEquals(emptyList(), told)
        panel.show(track("Uno"), true, 0.0, 100.0)
        until("pressed") { pressed == listOf("next", "seek 61000") }
        assertEquals(1, told.count { it == "start" })
        panel.close()
        assertEquals("end", told.last())
        panel.show(track("Due"), true, 0.0, 100.0)
        Thread.sleep(200)
        assertEquals("end", told.last())
    }

    @Test fun aCrashIsOnlyThePanels() {
        panel.show(track("crash"), true, 0.0, 100.0)
        until("crashed") { told.any { "crash" in it } }
        Thread.sleep(500)
        panel.show(track("Due"), true, 0.0, 100.0)
        until("again") { told.count { it == "start" } == 2 && told.any { it.startsWith("song\tDue") } && told.last().startsWith("playing") }
        // One that always ends isn't started for ever.
        repeat(6) {
            panel.show(track("crash $it"), true, 0.0, 100.0)
            Thread.sleep(400)
        }
        assertEquals(MediaPanel.MOST_STARTS, told.count { it == "start" })
    }

    @Test fun withoutTheProgramNothingHappens() {
        for (nowhere in listOf(null, listOf("/nowhere/seaglass-media.exe"))) MediaPanel(nowhere) { pressed += it }.use { it.show(track("Uno"), true, 0.0, 100.0) }
        assertTrue(pressed.isEmpty())
    }
}
