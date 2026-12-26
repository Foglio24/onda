package com.onda.seaglass.room

import com.onda.seaglass.model.Track
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * "Ascolta insieme" without a network: the clock, the correction of a drift, the messages, and whole rooms
 * of simulated players over a simulated service. The same file on Android and Windows (Tools/RoomCheck
 * has the same cases for the iPhone).
 */
class RoomCheck {
    // MARK: The clock

    @Test
    fun theQuickestAnswerSetsTheClock() {
        val clock = RoomClock()
        assertNull("no time before an answer", clock.now(0.0))
        // The service is 1000 s ahead. A slow answer that came back late is off by half a second.
        clock.sent(1, 10.0)
        clock.received(1, 1_010_000.0, 11.0)
        assertEquals(1_010_500.0, clock.now(11.0)!!, 0.001)
        // A quick one is right to a few milliseconds, and wins.
        clock.sent(2, 12.0)
        clock.received(2, 1_012_010.0, 12.02)
        assertEquals(1_012_020.0, clock.now(12.02)!!, 0.001)
        // Another slow one doesn't move it.
        clock.sent(3, 13.0)
        clock.received(3, 1_013_000.0, 14.0)
        assertEquals(1_014_000.0, clock.now(14.0)!!, 0.001)
        // An answer to nothing asked is ignored.
        clock.received(99, 5.0, 14.0)
        assertEquals(1_014_000.0, clock.now(14.0)!!, 0.001)
    }

    @Test
    fun anOldAnswerMakesWayForANewerOne() {
        val clock = RoomClock()
        clock.sent(1, 0.0)
        clock.received(1, 0.0, 0.02)
        // An hour later this device's clock has run 100 ms fast: an answer a little slower is worth more now.
        clock.sent(2, 3600.0)
        clock.received(2, 3_599_930.0, 3600.06)
        assertEquals(3_599_960.0, clock.now(3600.06)!!, 0.001)
    }

    // MARK: Correcting a drift

    /** Runs [sync] against a player [behind] seconds behind, whose jumps take [jumpTakes]; returns how it went. */
    private class Drift(val sync: RoomSync, behind: Double, val jumpTakes: Double = 0.0) {
        var time = 0.0
        var actual = 100.0 - behind
        var expected = 100.0
        @set:JvmName("nowAt") var rate = 1.0
        var silent = 0.0
        val jumps = mutableListOf<Double>()
        val rates = mutableSetOf<Double>()
        val drift get() = actual - expected

        fun run(seconds: Double, noise: (Int) -> Double = { 0.0 }) {
            repeat((seconds / 0.25).toInt()) { step ->
                time += 0.25
                expected += 0.25
                if (silent > 0) silent = maxOf(0.0, silent - 0.25) else actual += 0.25 * rate
                val move = sync.step(time, expected, if (silent > 0) null else actual + noise(step))
                rate = move.rate
                rates += rate
                move.jump?.let {
                    jumps += time
                    // The place asked for is where it is once the jump is done.
                    actual = it
                    silent = jumpTakes
                }
            }
        }
    }

    @Test
    fun aSmallDriftIsLeftAlone() {
        val drift = Drift(RoomSync(), behind = 0.025)
        drift.run(20.0)
        assertEquals(0, drift.jumps.size)
        assertEquals(setOf(1.0), drift.rates)
        // Nor does a reading that wavers around the right place move anything.
        val wavering = Drift(RoomSync(), behind = 0.0)
        wavering.run(60.0) { if (it % 3 == 0) 0.06 else -0.02 }
        assertEquals(0, wavering.jumps.size)
        assertEquals(setOf(1.0), wavering.rates)
    }

    @Test
    fun aDriftIsCaughtUpBySpeedWithoutAJump() {
        for (behind in listOf(0.2, -0.2)) {
            val sync = RoomSync()
            val drift = Drift(sync, behind)
            drift.run(20.0)
            assertEquals("no jump for $behind", 0, drift.jumps.size)
            assertTrue("within 20 ms, from $behind: ${drift.drift}", abs(drift.drift) <= 0.02)
            assertEquals("back at the song's own speed", 1.0, drift.rate, 0.0)
            assertTrue("never by more than 4 %: ${drift.rates}", drift.rates.all { abs(it - 1) <= 0.0400001 })
        }
    }

    @Test
    fun aSongJustLoadedJumpsOnceToItsPlace() {
        val sync = RoomSync()
        sync.loaded()
        val drift = Drift(sync, behind = 0.6)
        drift.run(15.0)
        assertEquals(1, drift.jumps.size)
        assertTrue(abs(drift.drift) <= 0.04)
    }

    @Test
    fun aJumpLearnsHowLongItTakes() {
        val sync = RoomSync()
        // Each jump takes three quarters of a second to be heard: the first lands late, the next doesn't.
        val first = Drift(sync, behind = 5.0, jumpTakes = 0.75)
        first.run(30.0)
        assertTrue("settled: ${first.drift} after ${first.jumps}", abs(first.drift) <= 0.04)
        assertTrue(first.jumps.size <= 2)
        val second = Drift(sync, behind = 5.0, jumpTakes = 0.75)
        second.time = first.time
        second.run(4.0)
        assertEquals(1, second.jumps.size)
        assertTrue("on the spot the second time: ${second.drift}", abs(second.drift) <= 0.1)
    }

    @Test
    fun aConnectionThatKeepsStoppingDoesntJumpOverAndOver() {
        val sync = RoomSync()
        val drift = Drift(sync, behind = 0.0)
        // Every three seconds the sound stops for one.
        repeat(40) {
            drift.silent = 1.0
            drift.run(3.0)
        }
        assertTrue("jumps: ${drift.jumps}", drift.jumps.size in 2..8)
        val gaps = drift.jumps.zipWithNext { a, b -> b - a }
        assertTrue("never two within three seconds: $gaps", gaps.all { it >= 3.0 })
    }

    // MARK: Messages

    private fun song(index: Int, duration: Double? = 60.0) =
        Track("song%07d".format(index), "Song $index", listOf("Someone"), "Album", duration, "https://lh3.googleusercontent.com/a=w226-h226", "UCabc", "MPREabc")

    @Test
    fun whatARoomSaysIsReadWithCare() {
        val message = RoomMessages.read(
            """{"type":"now","rev":3,"index":0,"videoId":"song0000001","position":12.5,"playing":true,"at":1000,"queue":[
              {"videoId":"song0000001","title":"  One\nline ${"x".repeat(400)}","artists":["A\u202eB",7,null],"duration":1e12,"artwork":"http://evil.example/a.jpg","artistId":"../../x","albumId":"MPREabc"},
              {"videoId":"song0000002","title":"Two","artists":[],"artwork":"https://googleusercontent.com.evil.example/a"},
              {"videoId":"song0000003","title":"Three","artists":["C"],"artwork":"https://i.ytimg.com/vi/x.jpg","duration":61}]}""",
        ) as RoomMessage.Now
        assertEquals(RoomNow(0, 12.5, true, 1000.0), message.now)
        val songs = message.queue!!
        assertEquals(3, songs.size)
        assertEquals("song0000001", songs[0].videoId)
        assertTrue(songs[0].title.startsWith("One line x"))
        assertEquals(200, songs[0].title.length)
        assertEquals(listOf("A B"), songs[0].artists)
        assertNull(songs[0].duration)
        assertNull(songs[0].artworkUrl)
        assertNull(songs[0].artistId)
        assertEquals("MPREabc", songs[0].albumId)
        assertNull("a host that only looks like YouTube's", songs[1].artworkUrl)
        assertEquals("https://i.ytimg.com/vi/x.jpg", songs[2].artworkUrl)
        assertEquals(61.0, songs[2].duration!!, 0.0)
    }

    @Test
    fun aBrokenMessageIsNoMessage() {
        val song = """{"videoId":"song0000001","title":"One","artists":[]}"""
        for (text in listOf(
            "", "pong", "[]", "{}", """{"type":"other"}""", """{"type":"now"}""",
            """{"type":"now","index":0,"position":-1,"playing":true,"at":0}""",
            """{"type":"now","index":5,"position":1,"playing":true,"at":0,"queue":[$song]}""",
            """{"type":"now","index":0,"position":1,"playing":true,"at":0,"queue":[{"videoId":"local:abcde"}]}""",
            """{"type":"now","index":0,"position":1,"playing":true,"at":0,"queue":[${List(101) { song }.joinToString()}]}""",
            """{"type":"ask","by":2,"do":"delete"}""", """{"type":"ask","by":2,"do":"seek","position":"x"}""",
            """{"type":"ask","by":2,"do":"add","tracks":[]}""", """{"type":"welcome","you":1}""",
        )) assertNull(text, RoomMessages.read(text))
    }

    @Test
    fun whatIsAskedComesBackTheSame() {
        for (ask in listOf(
            RoomAsk.Play, RoomAsk.Pause, RoomAsk.Next, RoomAsk.Previous, RoomAsk.Seek(12.25), RoomAsk.Jump(3, "song0000003"),
            RoomAsk.Remove(2, "song0000002"), RoomAsk.Move(1, 4, "song0000001"), RoomAsk.Add(listOf(song(1))),
            RoomAsk.PlayNext(listOf(song(1), song(2))), RoomAsk.Start(listOf(song(1), song(2)), 1),
        )) {
            val sent = JSONObject(RoomMessages.ask(ask)!!).put("by", 7).toString()
            assertEquals(RoomMessage.Ask(7, ask), RoomMessages.read(sent))
        }
        // The device's own files stay on it.
        val mixed = RoomMessages.ask(RoomAsk.Start(listOf(song(1).copy(videoId = "local:1"), song(2), song(3)), 2))!!
        assertEquals(RoomAsk.Start(listOf(song(2), song(3)), 1), (RoomMessages.read(JSONObject(mixed).put("by", 1).toString()) as RoomMessage.Ask).ask)
        assertNull(RoomMessages.ask(RoomAsk.Add(listOf(song(1).copy(videoId = "local:1")))))
        // More than a room takes: the first hundred, or those around the one to start from.
        val many = RoomMessages.read(JSONObject(RoomMessages.ask(RoomAsk.Start(List(300) { song(it) }, 250))!!).put("by", 1).toString()) as RoomMessage.Ask
        val start = many.ask as RoomAsk.Start
        assertEquals(song(250), start.tracks[start.index])
        assertTrue(start.tracks.size <= 100)
    }

    @Test
    fun aQueueOfLongTitlesFitsInAMessage() {
        val long = List(400) { song(it).copy(title = "漢".repeat(300), artists = List(20) { "字".repeat(100) }, album = "本".repeat(300)) }
        val window = RoomQueue.around(long, 200)
        val text = RoomMessages.now(RoomNow(200 - window.first, 1.0, true, 5.0), long.slice(window))
        assertTrue("bytes: ${text.toByteArray().size}", text.toByteArray().size < 65_000)
        assertTrue(200 in window)
        assertTrue("some songs after the one playing: $window", window.last > 205)
    }

    @Test
    fun aLinkGivesItsCode() {
        for (text in listOf(
            "ABC234", " abc234 ", "https://account.mystudioappweb.com/r/ABC234", "account.mystudioappweb.com/r/abc234?x=1",
            "seaglass://r/ABC234", "Vieni! https://account.mystudioappweb.com/r/ABC234 ciao",
        )) assertEquals(text, "ABC234", RoomMessages.code(text))
        for (text in listOf("", "ABC23", "ABC2345", "ABC10O", "https://example.com/r/ABC234", "seaglass://x/ABC234", "hello!")) {
            assertNull(text, RoomMessages.code(text))
        }
    }

    // MARK: Whole rooms

    /** A player: loads for a while, then plays at a rate, and goes to the next song by itself. */
    private class FakePlayer(var loadTakes: Double = 0.3) : RoomOutput {
        var tracks = listOf<Track>()
        var index = 0
        var position = 0.0
        @set:JvmName("nowPlaying") var playing = false
        @set:JvmName("nowAt") var rate = 1.0
        var loading = 0.0
        var inRoom = false
        var broken = setOf<String>()
        /** Times the sound heard went to another place, songs following one another aside. */
        var jumps = 0
        val loads = mutableListOf<Int>()
        val refused = mutableListOf<RoomAsk>()

        override fun look() = RoomPlayback(
            tracks, index, position, playing, ready = loading <= 0 && tracks.getOrNull(index)?.videoId !in broken,
            duration = tracks.getOrNull(index)?.duration, failed = tracks.getOrNull(index)?.videoId in broken,
        )

        override fun load(tracks: List<Track>, index: Int, position: Double, playing: Boolean) {
            val same = this.tracks.getOrNull(this.index)?.videoId == tracks[index].videoId && abs(position - this.position) < 1.5
            this.tracks = tracks
            this.index = index
            this.playing = playing
            loads += index
            if (same) return
            this.position = position
            loading = loadTakes
            jumps++
        }

        override fun seek(position: Double) {
            this.position = position
            loading = loadTakes / 2
            jumps++
        }

        override fun setPlaying(playing: Boolean) { this.playing = playing }
        override fun setRate(rate: Double) { this.rate = rate }
        override fun entered() { inRoom = true }
        override fun left() { inRoom = false }

        override fun perform(ask: RoomAsk) {
            when (ask) {
                RoomAsk.Play -> playing = true
                RoomAsk.Pause -> playing = false
                RoomAsk.Next -> go(index + 1)
                RoomAsk.Previous -> go(index - 1)
                is RoomAsk.Seek -> seek(ask.position)
                is RoomAsk.Jump -> go(ask.index)
                // (As the apps' players: the song playing stays.)
                is RoomAsk.Remove -> if (ask.index != index) {
                    tracks = tracks.filterIndexed { i, _ -> i != ask.index }
                    if (ask.index < index) index--
                }
                is RoomAsk.Move -> tracks = tracks.toMutableList().apply { add(ask.to, removeAt(ask.from)) }
                is RoomAsk.Add -> tracks = tracks + ask.tracks
                is RoomAsk.PlayNext -> tracks = tracks.toMutableList().apply { addAll(index + 1, ask.tracks) }
                is RoomAsk.Start -> { tracks = ask.tracks; go(ask.index); playing = true }
            }
        }

        fun go(to: Int) {
            index = to.coerceIn(tracks.indices)
            position = 0.0
            loading = loadTakes
        }

        fun advance(seconds: Double) {
            if (loading > 0) { loading -= seconds; return }
            if (!playing || tracks.isEmpty() || tracks[index].videoId in broken) return
            position += seconds * rate
            val length = tracks[index].duration ?: 60.0
            if (position >= length && index + 1 < tracks.size) {
                index++
                position -= length
            }
        }
    }

    /** One app in the room: its brain, its player, its clock (off from the service's) and its connection (with a delay). */
    private inner class Device(val room: World, val name: String, val delay: Double, val clockOffset: Double, loadTakes: Double = 0.3) : RoomWire {
        val player = FakePlayer(loadTakes)
        val brain = RoomBrain(player, this)
        var id = 0
        var online = true
        var connected = false
        /** What the last connection was for (messages of an older one are lost). */
        var line = 0

        val mono get() = room.time + clockOffset

        override fun connect(code: String) {
            line++
            val mine = line
            room.later(delay) {
                if (mine != line) return@later
                if (!online) brain.closed(null, null, mono) else { connected = true; brain.opened(mono) }
            }
        }

        override fun send(text: String) {
            // (What was sent before closing arrives; a lost connection loses it.)
            if (connected) room.later(delay) { if (online) room.receive(this, text) }
        }

        override fun drop() {
            line++
            if (connected) { connected = false; room.gone(this) }
        }

        fun hear(text: String) {
            val mine = line
            room.later(delay) { if (mine == line && connected && online) brain.heard(text, mono) }
        }

        fun lose() {
            online = false
            connected = false
            line++
            room.gone(this)
            brain.closed(1006, null, mono)
        }
    }

    /** A service that passes messages on as the real one does (tests against the real one are in server/account). */
    private inner class World {
        var time = 0.0
        val serverTime get() = 5_000_000.0 + time * 1000
        val devices = mutableListOf<Device>()
        private val events = mutableListOf<Triple<Double, Int, () -> Unit>>()
        private var order = 0
        private var ticked = 0.0
        val people = mutableListOf<Pair<Int, String>>()
        var next = 1
        var host = 1
        var open = true
        var now: JSONObject? = null
        var queue = JSONArray()
        val announced = mutableListOf<JSONObject>()

        fun device(name: String, delay: Double, offset: Double, loadTakes: Double = 0.3) = Device(this, name, delay, offset, loadTakes).also { devices += it }

        fun later(seconds: Double, run: () -> Unit) {
            events += Triple(time + seconds, order++, run)
        }

        fun run(seconds: Double, each: () -> Unit = {}) {
            val end = time + seconds
            while (time < end - 1e-9) {
                time += 0.01
                devices.forEach { it.player.advance(0.01) }
                while (true) {
                    val due = events.filter { it.first <= time }.minWithOrNull(compareBy({ it.first }, { it.second })) ?: break
                    events.remove(due)
                    due.third()
                }
                if (time - ticked >= 0.25) {
                    ticked = time
                    devices.forEach { it.brain.tick(it.mono) }
                }
                each()
            }
        }

        fun who() = JSONObject().put("host", host).put("open", open)
            .put("people", JSONArray(people.map { (id, name) -> JSONObject().put("id", id).put("name", name).put("here", devices.any { it.id == id && it.connected }) }))

        fun tell(message: JSONObject, except: Device? = null) = devices.filter { it.connected && it.id != 0 && it !== except }.forEach { it.hear(message.toString()) }

        fun gone(device: Device) {
            tell(who().put("type", "people"), device)
        }

        fun handOver() {
            people.removeAll { it.first == host }
            host = people.first().first
            tell(who().put("type", "people"))
        }

        fun receive(device: Device, text: String) {
            if (text == "ping") return device.hear("pong")
            val message = JSONObject(text)
            when (message.getString("type")) {
                "hello" -> {
                    if (message.optString("key") != "key${device.id}" || device.id == 0) { device.id = next++; people += device.id to message.getString("name") }
                    val room = who().put("code", "ABC234").put("now", now ?: JSONObject.NULL).put("queue", queue)
                    device.hear(JSONObject().put("type", "welcome").put("v", 1).put("you", device.id).put("key", "key${device.id}").put("time", serverTime).put("room", room).toString())
                    tell(who().put("type", "people"), device)
                }
                "time" -> device.hear(JSONObject().put("type", "time").put("id", message.getLong("id")).put("time", serverTime).toString())
                "now" -> {
                    assertEquals("only the holder says what plays", host, device.id)
                    message.optJSONArray("queue")?.let { queue = it }
                    val said = JSONObject(text).put("rev", 1).put("videoId", queue.getJSONObject(message.getInt("index")).getString("videoId"))
                    announced += said
                    now = JSONObject(said.toString()).apply { remove("queue"); remove("type") }
                    tell(said, device)
                }
                "ask" -> if (open || device.id == host) devices.first { it.id == host }.hear(message.put("by", device.id).toString())
                    else device.hear("""{"type":"error","code":"not_open"}""")
                "settings" -> { open = message.getBoolean("open"); tell(who().put("type", "people")) }
                "leave" -> { people.removeAll { it.first == device.id }; device.id = 0; if (people.none { it.first == host } && people.isNotEmpty()) host = people.first().first; tell(who().put("type", "people")) }
            }
        }
    }

    private fun drift(a: Device, b: Device): Double =
        if (a.player.index == b.player.index) abs(a.player.position - b.player.position)
        else abs((a.player.index - b.player.index) * 60 + a.player.position - b.player.position)

    /** A room of two, the holder already playing the third of five songs. */
    private fun room(guestDelay: Double = 0.08, guestLoads: Double = 0.4): Triple<World, Device, Device> {
        val world = World()
        val anna = world.device("Anna", 0.03, 100.0)
        val bruno = world.device("Bruno", guestDelay, 9000.0, guestLoads)
        anna.player.tracks = List(5) { song(it) }
        anna.player.index = 2
        anna.player.position = 20.0
        anna.player.playing = true
        anna.brain.enter("ABC234", "Anna", "key0", anna.mono)
        world.run(2.0)
        bruno.brain.enter("ABC234", "Bruno", null, bruno.mono)
        world.run(12.0)
        return Triple(world, anna, bruno)
    }

    @Test
    fun whoJoinsHearsTheSameMoment() {
        val (world, anna, bruno) = room()
        assertEquals("the holder's music went on untouched", 0, anna.player.jumps)
        assertEquals(anna.player.tracks, bruno.player.tracks)
        assertEquals(2, bruno.player.index)
        assertTrue(bruno.player.playing)
        assertTrue("together: ${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
        assertTrue(anna.brain.info!!.holds)
        assertFalse(bruno.brain.info!!.holds)
        assertEquals(listOf("Anna", "Bruno"), bruno.brain.info!!.people.map { it.name })
        // Nothing moves any more, and the holder has nothing to say.
        val jumps = bruno.player.jumps
        val said = world.announced.size
        world.run(15.0) { assertTrue("${drift(anna, bruno)} at ${world.time}", drift(anna, bruno) <= 0.06) }
        assertEquals(jumps, bruno.player.jumps)
        assertEquals(said, world.announced.size)
    }

    @Test
    fun songsFollowOneAnotherForEveryone() {
        val (world, anna, bruno) = room()
        val jumps = bruno.player.jumps
        world.run(60.0) { assertTrue("${drift(anna, bruno)} at ${world.time}", drift(anna, bruno) <= 0.1) }
        assertEquals(3, anna.player.index)
        assertEquals(3, bruno.player.index)
        assertEquals("no jump at the song's end", jumps, bruno.player.jumps)
    }

    @Test
    fun aGuestsButtonsMoveEveryone() {
        val (world, anna, bruno) = room()
        assertTrue(bruno.brain.ask(RoomAsk.Pause))
        world.run(1.0)
        assertFalse(anna.player.playing)
        assertFalse(bruno.player.playing)
        assertTrue("paused at the same place: ${drift(anna, bruno)}", drift(anna, bruno) <= 0.05)
        bruno.brain.ask(RoomAsk.Play)
        world.run(5.0)
        assertTrue(anna.player.playing && bruno.player.playing)
        assertTrue("together again: ${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
        bruno.brain.ask(RoomAsk.Seek(5.0))
        world.run(8.0)
        assertTrue(anna.player.position in 12.0..14.0)
        assertTrue("after a jump: ${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
        bruno.brain.ask(RoomAsk.Start(listOf(song(40), song(41)), 1))
        world.run(8.0)
        assertEquals(song(41), anna.player.tracks[anna.player.index])
        assertEquals(song(41), bruno.player.tracks[bruno.player.index])
        assertTrue(drift(anna, bruno) <= 0.045)
        // A song added doesn't touch what plays.
        val before = anna.player.jumps to bruno.player.jumps
        bruno.brain.ask(RoomAsk.Add(listOf(song(50))))
        world.run(3.0)
        assertEquals(3, bruno.player.tracks.size)
        assertEquals(before, anna.player.jumps to bruno.player.jumps)
    }

    @Test
    fun jumpAfterJumpIsFollowedAtOnce() {
        val (world, anna, bruno) = room()
        // (A holder whose player jumps without a moment of silence, so that no pause announces it.)
        anna.player.loadTakes = 0.0
        for (place in listOf(5.0, 30.0, 12.0, 40.0, 8.0)) {
            anna.player.perform(RoomAsk.Seek(place))
            world.run(2.0)
            assertTrue("after going to $place: ${drift(anna, bruno)}", drift(anna, bruno) <= 0.3)
        }
        world.run(4.0)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
    }

    @Test
    fun theHoldersSlowLoadIsAPauseForAll() {
        val (world, anna, bruno) = room()
        anna.player.loadTakes = 3.0
        anna.player.perform(RoomAsk.Next)
        world.run(1.0)
        assertEquals("the guest gets the song ready meanwhile", 3, bruno.player.index)
        assertFalse(bruno.player.playing)
        world.run(8.0)
        assertTrue(bruno.player.playing)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
    }

    @Test
    fun aPhoneCallStopsOnlyWhoGotIt() {
        val (world, anna, bruno) = room()
        bruno.player.playing = false
        bruno.brain.pauseForMe(true, bruno.mono)
        world.run(10.0)
        assertTrue(anna.player.playing)
        assertFalse(bruno.player.playing)
        bruno.brain.pauseForMe(false, bruno.mono)
        world.run(8.0)
        assertTrue(bruno.player.playing)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
        // The holder's too: the others go on, into the next song, and the holder finds them there.
        anna.player.playing = false
        anna.brain.pauseForMe(true, anna.mono)
        world.run(30.0)
        assertTrue(bruno.player.playing)
        assertEquals(3, bruno.player.index)
        val before = bruno.player.position
        anna.brain.pauseForMe(false, anna.mono)
        world.run(8.0)
        assertTrue(anna.player.playing)
        assertEquals(3, anna.player.index)
        assertTrue("the others didn't go back: $before → ${bruno.player.position}", bruno.player.position > before + 6)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
    }

    @Test
    fun aRoomPausedMeanwhileStaysPausedForWhoComesBack() {
        val (world, anna, bruno) = room()
        anna.player.playing = false
        anna.brain.pauseForMe(true, anna.mono)
        world.run(2.0)
        bruno.brain.ask(RoomAsk.Pause)
        world.run(2.0)
        assertFalse(bruno.player.playing)
        // The call ends, and the phone's player had started again by itself.
        anna.player.playing = true
        anna.brain.pauseForMe(false, anna.mono)
        world.run(3.0)
        assertFalse(anna.player.playing)
        assertFalse(bruno.player.playing)
        anna.brain.ask(RoomAsk.Play)
        world.run(8.0)
        assertTrue(anna.player.playing && bruno.player.playing)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
        // Coming back with the play button instead is for everyone.
        anna.brain.pauseForMe(true, anna.mono)
        bruno.brain.ask(RoomAsk.Pause)
        world.run(2.0)
        anna.brain.ask(RoomAsk.Play)
        world.run(8.0)
        assertTrue(anna.player.playing && bruno.player.playing)
    }

    @Test
    fun theRoomGoesOnWhileItsHolderIsOnThePhone() {
        val (world, anna, bruno) = room()
        anna.player.playing = false
        anna.brain.pauseForMe(true, anna.mono)
        world.run(2.0)
        bruno.brain.ask(RoomAsk.Next)
        world.run(3.0)
        assertEquals(3, bruno.player.index)
        assertTrue(bruno.player.playing)
        bruno.brain.ask(RoomAsk.PlayNext(listOf(song(70))))
        world.run(3.0)
        assertEquals(song(70), bruno.player.tracks[4])
        assertFalse("silent all along", anna.player.playing)
        val before = bruno.player.position
        anna.brain.ask(RoomAsk.Play)
        world.run(8.0)
        assertTrue(anna.player.playing)
        assertEquals(song(3), anna.player.tracks[anna.player.index])
        assertTrue("$before → ${bruno.player.position}", bruno.player.position > before + 6)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
        assertEquals(anna.player.tracks, bruno.player.tracks)
    }

    @Test
    fun aHolderOnThePhoneStillHasTheirButtons() {
        val world = World()
        val anna = world.device("Anna", 0.03, 0.0)
        val bruno = world.device("Bruno", 0.05, 0.0)
        // A queue longer than the room's part of it, so that places differ.
        anna.player.tracks = List(300) { song(it) }
        anna.player.index = 200
        anna.player.playing = true
        anna.brain.enter("ABC234", "Anna", null, anna.mono)
        world.run(1.0)
        bruno.brain.enter("ABC234", "Bruno", null, bruno.mono)
        world.run(6.0)
        anna.player.playing = false
        anna.brain.pauseForMe(true, anna.mono)
        anna.brain.ask(RoomAsk.Jump(203, song(203).videoId))
        world.run(4.0)
        assertEquals(song(203), bruno.player.tracks[bruno.player.index])
        assertFalse(anna.player.playing)
        // Other music started here is heard here, and by everyone.
        anna.brain.takeOver()
        anna.player.perform(RoomAsk.Start(listOf(song(7), song(8)), 0))
        world.run(12.0)
        assertTrue(anna.player.playing && bruno.player.playing)
        assertEquals(song(7), bruno.player.tracks[bruno.player.index])
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
    }

    @Test
    fun aLostConnectionComesBackWithoutStoppingTheMusic() {
        val (world, anna, bruno) = room()
        val jumps = bruno.player.jumps
        bruno.lose()
        world.run(20.0)
        assertFalse(bruno.brain.info!!.connected)
        assertTrue("it plays on by itself", bruno.player.playing)
        bruno.online = true
        world.run(40.0)
        assertTrue(bruno.brain.info!!.connected)
        assertEquals("the same person", 2, bruno.id)
        assertEquals(2, world.people.size)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
        assertEquals("without a jump", jumps, bruno.player.jumps)
        // Ten minutes without: the room is lost, and the music is one's own again.
        bruno.lose()
        world.run(620.0)
        assertEquals(RoomEnd.LOST, bruno.brain.end)
        assertNull(bruno.brain.info)
        assertFalse(bruno.player.inRoom)
    }

    @Test
    fun theHolderLeavesAndTheNextOneTakesOver() {
        val (world, anna, bruno) = room()
        val carla = world.device("Carla", 0.05, 50.0)
        carla.brain.enter("ABC234", "Carla", null, carla.mono)
        world.run(8.0)
        val jumps = bruno.player.jumps
        anna.brain.leave(anna.mono)
        assertEquals(RoomEnd.LEFT, anna.brain.end)
        assertFalse(anna.player.inRoom)
        world.run(3.0)
        assertTrue(bruno.brain.info!!.holds)
        assertTrue(bruno.player.playing && carla.player.playing)
        assertEquals("the music went on", jumps, bruno.player.jumps)
        // Now Bruno's player is the one the others follow.
        bruno.player.perform(RoomAsk.Next)
        world.run(8.0)
        assertEquals(3, carla.player.index)
        assertTrue("${drift(bruno, carla)}", drift(bruno, carla) <= 0.045)
    }

    @Test
    fun aRoomWhereOnlyTheHolderChooses() {
        val (world, anna, bruno) = room()
        anna.brain.setOpen(false)
        world.run(1.0)
        assertFalse(bruno.brain.info!!.open)
        assertFalse(bruno.brain.info!!.mayChoose)
        assertFalse("not even sent", bruno.brain.ask(RoomAsk.Next))
        world.run(2.0)
        assertEquals(2, anna.player.index)
    }

    @Test
    fun aSongIsMissedByWhoCantPlayIt() {
        val (world, anna, bruno) = room()
        bruno.player.broken = setOf(song(3).videoId)
        anna.player.perform(RoomAsk.Next)
        world.run(10.0)
        assertTrue(anna.player.playing)
        assertEquals("asked once, not over and over: ${bruno.player.loads}", 1, bruno.player.loads.count { it == 3 })
        assertEquals("and it doesn't go to the next by itself", 3, bruno.player.index)
        anna.player.perform(RoomAsk.Next)
        world.run(8.0)
        assertEquals(4, bruno.player.index)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
    }

    @Test
    fun whateverHappensTheyEndUpTogether() {
        for (seed in 1..6) {
            val chance = Random(seed)
            val world = World()
            val all = List(5) { world.device("P$it", 0.02 + 0.05 * it, 100.0 * it, 0.2 + 0.2 * it) }
            all[0].player.tracks = List(12) { song(it) }
            all[0].player.playing = true
            all.forEach { it.brain.enter("ABC234", it.name, null, it.mono); world.run(1.0) }
            world.run(5.0)
            repeat(60) {
                val who = all.random(chance)
                val tracks = who.player.tracks
                val at = tracks.indices.random(chance)
                when (chance.nextInt(12)) {
                    0 -> who.brain.ask(RoomAsk.Pause)
                    1, 2 -> who.brain.ask(RoomAsk.Play)
                    3 -> who.brain.ask(RoomAsk.Next)
                    4 -> who.brain.ask(RoomAsk.Previous)
                    5 -> who.brain.ask(RoomAsk.Seek(chance.nextDouble(55.0)))
                    6 -> who.brain.ask(RoomAsk.Jump(at, tracks[at].videoId))
                    7 -> who.brain.ask(RoomAsk.PlayNext(listOf(song(100 + chance.nextInt(100)))))
                    8 -> if (at != who.player.index) who.brain.ask(RoomAsk.Remove(at, tracks[at].videoId))
                    9 -> who.brain.ask(RoomAsk.Start(List(8) { song(chance.nextInt(90)) }, chance.nextInt(8)))
                    10 -> { who.brain.pauseForMe(true, who.mono); who.player.playing = false; world.run(3.0); who.brain.pauseForMe(false, who.mono) }
                    11 -> { who.lose(); world.run(6.0); who.online = true }
                }
                world.run(chance.nextDouble(0.1, 5.0))
            }
            world.run(35.0)
            val holder = all.first { it.brain.info!!.holds }
            holder.brain.ask(RoomAsk.Play)
            // (Away from the queue's end, where everyone just stops.)
            holder.brain.ask(RoomAsk.Start(List(5) { song(it) }, 1))
            world.run(25.0)
            for (other in all) {
                assertEquals("seed $seed: ${other.name}", holder.player.tracks, other.player.tracks)
                assertTrue("seed $seed: ${other.name} connected", other.brain.info!!.connected)
                assertTrue("seed $seed: ${other.name} plays", other.player.playing)
                assertTrue("seed $seed: ${other.name} off by ${drift(holder, other)}", drift(holder, other) <= 0.06)
            }
        }
    }

    @Test
    fun aLongQueueWithTheDevicesOwnFiles() {
        val world = World()
        val anna = world.device("Anna", 0.03, 0.0)
        val bruno = world.device("Bruno", 0.05, 0.0)
        anna.player.tracks = List(300) { if (it % 10 == 3) song(it).copy(videoId = "local:$it") else song(it) }
        anna.player.index = 155
        anna.player.playing = true
        anna.brain.enter("ABC234", "Anna", "key0", anna.mono)
        world.run(1.0)
        bruno.brain.enter("ABC234", "Bruno", null, bruno.mono)
        world.run(10.0)
        assertEquals(song(155), bruno.player.tracks[bruno.player.index])
        assertTrue(bruno.player.tracks.size in 50..100)
        assertTrue(bruno.player.tracks.none { it.videoId.startsWith("local:") })
        // A guest's place in the queue is found again in the holder's own, longer one.
        bruno.brain.ask(RoomAsk.Jump(bruno.player.index + 3, bruno.player.tracks[bruno.player.index + 3].videoId))
        world.run(8.0)
        assertEquals(bruno.player.tracks[bruno.player.index], anna.player.tracks[anna.player.index])
        assertEquals(song(158), anna.player.tracks[anna.player.index])
    }

    @Test
    fun anEmptyRoomWaitsForItsFirstSong() {
        val world = World()
        val anna = world.device("Anna", 0.03, 0.0)
        val bruno = world.device("Bruno", 0.05, 0.0)
        anna.brain.enter("ABC234", "Anna", "key0", anna.mono)
        bruno.player.tracks = listOf(song(9))
        bruno.player.playing = true
        world.run(1.0)
        bruno.brain.enter("ABC234", "Bruno", null, bruno.mono)
        world.run(2.0)
        assertFalse("one's own music stops on joining", bruno.player.playing)
        bruno.brain.ask(RoomAsk.Start(listOf(song(1)), 0))
        world.run(6.0)
        assertTrue(anna.player.playing && bruno.player.playing)
        assertTrue("${drift(anna, bruno)}", drift(anna, bruno) <= 0.045)
    }

    @Test
    fun theRoomsEndsAreToldApart() {
        fun ending(event: (Device) -> Unit): RoomEnd? {
            val (_, _, bruno) = room()
            event(bruno)
            assertNotNull(bruno.brain.end)
            assertNull(bruno.brain.info)
            assertFalse(bruno.player.inRoom)
            assertEquals("at the song's own speed again", 1.0, bruno.player.rate, 0.0)
            return bruno.brain.end
        }
        assertEquals(RoomEnd.CLOSED, ending { it.brain.heard("""{"type":"closed","reason":"host"}""", it.mono) })
        assertEquals(RoomEnd.EXPIRED, ending { it.brain.heard("""{"type":"closed","reason":"expired"}""", it.mono) })
        assertEquals(RoomEnd.ELSEWHERE, ending { it.brain.closed(4005, null, it.mono) })
        assertEquals(RoomEnd.UPDATE, ending { it.brain.closed(4010, null, it.mono) })
        assertEquals(RoomEnd.FULL, ending { it.brain.closed(4009, null, it.mono) })
        assertEquals(RoomEnd.EXPIRED, ending { it.brain.closed(null, 404, it.mono) })

        // Never got in: said at once, not after ten minutes of trying.
        fun refused(status: Int?): RoomEnd? {
            val world = World()
            val carla = world.device("Carla", 0.05, 0.0)
            carla.brain.enter("ABC234", "Carla", null, carla.mono)
            carla.brain.closed(null, status, carla.mono)
            return carla.brain.end
        }
        assertEquals(RoomEnd.NOT_FOUND, refused(404))
        assertEquals(RoomEnd.BUSY, refused(429))
        assertEquals(RoomEnd.UNAVAILABLE, refused(503))
        assertEquals(RoomEnd.OFFLINE, refused(null))
    }
}
