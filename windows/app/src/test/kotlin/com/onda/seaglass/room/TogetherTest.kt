package com.onda.seaglass.room

import org.junit.Assume.assumeTrue
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Two of the app's real players, each in its own process, in a room of the real service run locally:
 *
 *     cd server/account && node test/serve.mjs      (prints the address)
 *     SEAGLASS_ROOMS=http://localhost:PORT ./gradlew test --tests '*TogetherTest'
 *
 * Without that address the check is skipped.
 */
class TogetherTest {
    private class Peer(val name: String, address: String, rhythms: Boolean = false) : AutoCloseable {
        private val home = Files.createTempDirectory("seaglass-$name").toFile()
        private val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path, "-cp", System.getProperty("java.class.path"), "-Djava.awt.headless=true",
            "-Dseaglass.home=$home", "-Dseaglass.headless=true", "-Dseaglass.rooms=$address", "com.onda.seaglass.room.RoomPeer",
            if (rhythms) "rhythms" else "tones",
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        private val output: BufferedReader = process.inputStream.bufferedReader()
        private val input: BufferedWriter = process.outputStream.bufferedWriter()

        init {
            while (checkNotNull(output.readLine()) { "$name ended before ready" } != "ready") Unit
        }

        fun tell(text: String): State {
            input.write(text + "\n")
            input.flush()
            while (true) {
                val words = output.readLine()?.split(' ') ?: error("$name ended")
                if (words.size == 16) return State(
                    words[0].toInt(), words[1].toDouble(), words[2].toDouble(), words[3] == "true", words[4], words[5] == "true", words[6].toIntOrNull() ?: 0,
                    words[7] == "true", words[8].toInt(), words[9], words[10].toDouble(),
                    words[11] == "true", words[12], words[13],
                    words[14], words[15] == "true",
                )
            }
        }

        val state get() = tell("state")

        override fun close() {
            runCatching { input.close() }
            process.destroy()
            home.deleteRecursively()
        }
    }

    /** [offset]: the place in the song less the time of day, the same for two players in step. */
    private data class State(
        val index: Int, val offset: Double, val place: Double, val playing: Boolean, val code: String, val holds: Boolean, val people: Int,
        val connected: Boolean, val queue: Int, val end: String, val rate: Double,
        /** A song is open to be heard; the queue's songs; who added each. */
        val sounds: Boolean, val songs: String, val by: String,
        val mix: String, val mixing: Boolean,
    )

    private fun until(what: String, seconds: Double, now: () -> Any = {}, condition: () -> Boolean) {
        val end = System.nanoTime() + (seconds * 1e9).toLong()
        while (!condition()) {
            assertTrue(System.nanoTime() < end, "$what ${now()}")
            Thread.sleep(50)
        }
    }

    /** The music comes from Anna's; Bruno's, next to it, only shows it, until it's asked to play too. */
    @Test
    fun oneOfTwoOnlyShowsTheMusic() {
        val address = System.getenv("SEAGLASS_ROOMS")
        assumeTrue("no local service", address != null)
        Peer("anna", address!!).use { anna ->
            Peer("bruno", address).use { bruno ->
                fun both() = "${anna.state}, ${bruno.state}"
                fun shown(what: String) = until(what, 5.0, ::both) {
                    val a = anna.state
                    val b = bruno.state
                    a.sounds && !b.sounds && a.playing == b.playing && a.index == b.index && abs(a.offset - b.offset) < 0.3 && a.songs == b.songs && a.by == b.by
                }
                anna.tell("play 1")
                bruno.tell("play 3")
                until("both have music of their own", 10.0) { anna.state.place > 1 && bruno.state.place > 1 }
                anna.tell("open Anna")
                until("the room opens", 10.0) { anna.state.code != "null" }
                val code = anna.state.code
                bruno.tell("watch $code Bruno")
                until("Bruno is in", 10.0) { bruno.state.people == 2 && bruno.state.queue == 4 }
                shown("Bruno's own music stops, and Anna's is shown")
                bruno.tell("add 0")
                until("the song is there for both, and whose it is", 4.0, ::both) { bruno.state.songs == "0,1,0,2,3" && bruno.state.by == "-,-,2,-,-" }
                shown("the same queue")
                bruno.tell("next")
                until("the next song on Anna's", 4.0, ::both) { anna.state.index == 2 && anna.state.place > 0.5 }
                shown("a guest's button moves the holder's player")
                bruno.tell("toggle")
                until("paused", 3.0, ::both) { !anna.state.playing && !bruno.state.playing }
                bruno.tell("toggle")
                shown("and on again")
                bruno.tell("listens true")
                until("heard on both", 15.0, ::both) { bruno.state.sounds && bruno.state.rate == 1.0 && abs(anna.state.offset - bruno.state.offset) < 0.06 }
                bruno.tell("listens false")
                shown("and on Anna's alone")
                // The holder goes: the room is Bruno's, silent until asked.
                val place = anna.state.place
                anna.tell("leave")
                until("Bruno holds the room", 4.0, ::both) { bruno.state.holds && bruno.state.sounds }
                assertTrue(!bruno.state.playing && abs(bruno.state.place - place) < 1.0, "paused where it was: $place, ${bruno.state}")
                bruno.tell("toggle")
                until("and it plays", 4.0, ::both) { bruno.state.playing && bruno.state.place > place + 0.5 }
            }
        }
    }

    @Test
    fun twoPlayersKeepInStep() {
        val address = System.getenv("SEAGLASS_ROOMS")
        assumeTrue("no local service", address != null)
        Peer("anna", address!!).use { anna ->
            Peer("bruno", address).use { bruno ->
                /** A second of steady playback: the middle reading must be under 45 ms. */
                fun together(what: String) {
                    val readings = ArrayDeque<Double>()
                    until("$what: never together", 15.0, { "$readings, ${anna.state}, ${bruno.state}" }) {
                        val host = anna.state
                        val guest = bruno.state
                        val distance = abs(host.offset - guest.offset)
                        if (host.playing && guest.playing && host.index == guest.index && distance < 0.06 && guest.rate == 1.0) {
                            readings.addLast(distance)
                            if (readings.size > 20) readings.removeFirst()
                        } else {
                            readings.clear()
                        }
                        readings.size == 20 && readings.sorted()[10] < 0.045
                    }
                    println("%s: %.0f ms apart (at most %.0f)".format(what, readings.sorted()[10] * 1000, readings.max() * 1000))
                }
                anna.tell("play 0")
                until("Anna's song starts", 10.0) { anna.state.place > 2 }
                anna.tell("open Anna")
                until("the room opens", 10.0) { anna.state.code != "null" }
                val code = anna.state.code
                assertTrue(anna.state.holds)
                bruno.tell("join $code Bruno")
                until("Bruno is in", 10.0) { bruno.state.people == 2 && bruno.state.queue == 4 }
                together("on joining")
                bruno.tell("toggle")
                until("both paused", 3.0) { !anna.state.playing && !bruno.state.playing }
                Thread.sleep(700)
                assertTrue(abs(anna.state.place - bruno.state.place) < 0.05, "paused at the same place: ${anna.state.place} and ${bruno.state.place}")
                bruno.tell("toggle")
                together("after a pause of the guest's")
                bruno.tell("seek 32")
                until("the jump is heard by both", 4.0) { anna.state.place > 32 && bruno.state.place > 32 }
                together("after a jump")
                until("the song ends for both", 14.0) { anna.state.index == 1 && bruno.state.index == 1 }
                together("in the next song")
                anna.tell("hiccup")
                Thread.sleep(1_500)
                anna.tell("carry-on")
                together("after the holder's network stopped for a while")
                bruno.tell("remove 3")
                until("a song less for both", 3.0) { anna.state.queue == 3 && bruno.state.queue == 3 }
                anna.tell("next")
                until("the next song for both", 4.0) { anna.state.index == 2 && bruno.state.index == 2 }
                together("after the holder's Next")
                anna.tell("leave")
                until("Bruno holds the room", 4.0) { bruno.state.holds && bruno.state.people == 1 }
                assertTrue(bruno.state.playing && anna.state.playing, "the music goes on for both")
                assertEquals("LEFT", anna.state.end)
                anna.tell("join $code Anna")
                until("Anna is back", 6.0) { anna.state.people == 2 }
                assertTrue(!anna.state.holds)
                together("the other way round")
            }
        }
    }

    @Test
    fun theHolderMixesWhileAnAudibleGuestFollowsTheSong() {
        val address = System.getenv("SEAGLASS_ROOMS")
        assumeTrue("no local service", address != null)
        Peer("anna-mix", address!!, rhythms = true).use { anna ->
            Peer("bruno-mix", address, rhythms = true).use { bruno ->
                fun both() = "${anna.state}, ${bruno.state}"
                anna.tell("play 0")
                until("Anna's song starts", 10.0, ::both) { anna.state.place > 1.0 }
                anna.tell("open Anna")
                until("Anna holds the room", 10.0, ::both) { anna.state.holds }
                bruno.tell("join ${anna.state.code} Bruno")
                until("both have music", 10.0, ::both) { bruno.state.people == 2 && bruno.state.sounds && bruno.state.playing }
                until("only the holder plans an AutoMix transition", 14.0, ::both) {
                    anna.state.mix == "BEAT_MATCHED" && bruno.state.mix == "null"
                }
                until("only the holder plays the mix", RoomPeer.LENGTH, ::both) { anna.state.mixing && !bruno.state.mixing }
                until("the mix has handed off to the next song", RoomPeer.LENGTH, ::both) { anna.state.index == 1 }
                until("the guest follows the holder's next song and position", 15.0, ::both) {
                    val host = anna.state
                    val guest = bruno.state
                    host.index == 1 && guest.index == 1 && abs(host.offset - guest.offset) < 0.15 && !guest.mixing
                }
            }
        }
    }
}
