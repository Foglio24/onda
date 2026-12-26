package com.onda.seaglass.cast

import com.onda.seaglass.model.Track
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

/** What a Google Cast device is told to play, against a made-up one. The same file on Android and Windows. */
class CastBrainCheck {
    /** A thread with a clock of its own: only [run] moves it. */
    @OptIn(InternalCoroutinesApi::class)
    private class Time : CoroutineDispatcher(), Delay {
        private class Due(val at: Double, val order: Int, val run: () -> Unit)
        private val waiting = PriorityQueue<Due>(compareBy<Due> { it.at }.thenBy { it.order })
        private var order = 0
        var now = 1_000.0
            private set

        override fun dispatch(context: CoroutineContext, block: Runnable) = at(0.0) { block.run() }
        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) =
            at(timeMillis / 1000.0) { if (continuation.isActive) continuation.resume(Unit) }
        fun at(seconds: Double, run: () -> Unit) { waiting += Due(now + seconds, order++, run) }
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

    /** A device that answers a little later, as over the network, and plays by itself what it was given. */
    private inner class Device : CastReceiver {
        val told = mutableListOf<String>()
        val loads = mutableListOf<CastSong>()
        var playing: CastSong? = null
        var next: CastSong? = null
        var state = CastState.IDLE
        /** Addresses it can't play. */
        val broken = mutableSetOf<String>()
        private var base = 0.0
        private var since = 0.0
        private var turn = 0
        val position: Double get() = base + if (state == CastState.PLAYING) time.now - since else 0.0

        fun say(idle: CastIdle? = null, delay: Double = 0.1) {
            val status = CastStatus(playing?.id, state, idle, position, playing?.track?.duration)
            time.at(delay) { brain.heard(status) }
        }
        private fun set(new: CastState, at: Double = position) {
            base = at
            since = time.now
            state = new
            val mine = ++turn
            // The end of the song: the next one, or silence.
            if (new == CastState.PLAYING) time.at(playing!!.track.duration!! - at) { if (mine == turn) over() }
        }
        fun over(error: Boolean = false) {
            val following = next
            next = null
            if (following != null) {
                playing = following
                begin(0.0, true)
            } else {
                set(CastState.IDLE)
                say(if (error) CastIdle.ERROR else CastIdle.FINISHED)
            }
        }
        private fun begin(at: Double, plays: Boolean) {
            if (playing!!.url in broken) return over(error = true)
            set(CastState.BUFFERING, at)
            say()
            val mine = turn
            time.at(0.5) {
                if (mine != turn) return@at
                set(if (plays) CastState.PLAYING else CastState.PAUSED, at)
                say()
            }
        }
        override fun load(song: CastSong, position: Double, playing: Boolean) {
            told += "load ${song.track.videoId} ${position.toInt()}${if (playing) "" else " paused"}"
            loads += song
            this.playing = song
            next = null
            begin(position, playing)
        }
        override fun follow(song: CastSong?) {
            told += "next ${song?.track?.videoId}"
            next = song
        }
        override fun play() { told += "play"; set(CastState.PLAYING); say() }
        override fun pause() { told += "pause"; set(CastState.PAUSED); say() }
        override fun seek(position: Double) { told += "seek ${position.toInt()}"; set(state, position); say() }
        override fun refresh() = say()
        /** From another remote: a tap on the television's own, "Hey Google". */
        fun otherPauses() { set(CastState.PAUSED); say() }
        fun otherPlays() { set(CastState.PLAYING); say() }
        fun otherSkips() = over()
    }

    private val time = Time()
    private val device = Device()
    private val happened = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    private var links = 0
    private var link: suspend (String) -> CastLink = { CastLink("https://a.googlevideo.com/$it/${++links}", "audio/mp4", expires = time.now + 6 * 3600) }
    private val brain: CastBrain = CastBrain(
        device, CoroutineScope(SupervisorJob() + time),
        link = { track ->
            asked += track.videoId
            link(track.videoId)
        },
        events = object : CastEvents {
            override fun advanced(key: Any) { happened += "advanced $key" }
            override fun ended() { happened += "ended" }
            override fun failed(error: Exception) { happened += "failed" }
            override fun lost() { happened += "lost" }
            override fun changed() {}
        },
        now = { time.now },
    )

    private fun song(id: String, length: Double = 200.0) = CastEntry(id, Track(id, "Song $id", listOf("Artist"), duration = length))

    @Test fun aSongPlaysFromWhereItWas() {
        brain.play(song("a"), 42.0, playing = true)
        assertTrue(brain.loading)
        // The position is already the one asked for, and doesn't run before the sound.
        assertEquals(42.0, brain.position, 0.01)
        time.run(0.3)
        assertEquals(42.0, brain.position, 0.01)
        time.run(10.0)
        assertFalse(brain.loading)
        assertTrue(brain.playing)
        assertEquals(51.6, brain.position, 0.3)
        assertEquals(listOf("load a 42"), device.told)
    }

    @Test fun pausedIsPaused() {
        brain.play(song("a"), 42.0, playing = false)
        time.run(20.0)
        assertEquals(listOf("load a 42 paused"), device.told)
        assertEquals(42.0, brain.position, 0.01)
        assertFalse(brain.playing)
        assertFalse(brain.loading)
    }

    @Test fun onlyTheLastOfManySkipsIsLoaded() {
        val slow = mutableMapOf<String, CompletableDeferred<CastLink>>()
        link = { slow.getOrPut(it) { CompletableDeferred() }.await() }
        for (id in listOf("a", "b", "c", "d", "e")) {
            brain.play(song(id), 0.0, true)
            time.run(0.05)
        }
        for (id in listOf("e", "a", "c", "b", "d")) {
            slow[id]!!.complete(CastLink("https://x/$id", "audio/mp4", time.now + 9999))
            time.run(0.05)
        }
        time.run(5.0)
        assertEquals(listOf("load e 0"), device.told)
    }

    @Test fun theNextSongFollowsByItself() {
        brain.play(song("a", 30.0), 0.0, true)
        brain.next(song("b", 30.0))
        time.run(5.0)
        assertEquals(listOf("load a 0", "next b"), device.told)
        time.run(27.0)
        assertEquals(listOf("advanced b"), happened)
        assertEquals("b", brain.key)
        brain.next(song("c", 30.0))
        time.run(5.0)
        assertTrue(brain.playing)
        assertEquals(6.0, brain.position, 1.5)
        assertEquals("next c", device.told.last())
        // Links only for what plays and what comes next.
        assertEquals(listOf("a", "b", "c"), asked)
    }

    @Test fun aChangeOfTheNextSongIsToldOnce() {
        brain.play(song("a"), 0.0, true)
        brain.next(song("b"))
        time.run(5.0)
        // A queue being rearranged: the same turn, several steps.
        brain.next(null)
        brain.next(song("c"))
        brain.next(song("d"))
        time.run(5.0)
        assertEquals(listOf("load a 0", "next b", "next d"), device.told)
        // The same one again: nothing to say.
        brain.next(song("d"))
        time.run(5.0)
        assertEquals(3, device.told.size)
    }

    /** Another queue: what followed in the old one doesn't follow in this. */
    @Test fun aNewSongForgetsWhatWasToFollow() {
        brain.play(song("a"), 0.0, true)
        brain.next(song("b"))
        time.run(5.0)
        brain.play(song("x", 20.0), 0.0, true)
        time.run(30.0)
        assertEquals(listOf("load a 0", "next b", "load x 0"), device.told)
        assertEquals(listOf("ended"), happened)
    }

    @Test fun nothingNextTakesItOffTheDevice() {
        brain.play(song("a", 30.0), 0.0, true)
        brain.next(song("b"))
        time.run(5.0)
        brain.next(null)
        time.run(30.0)
        assertEquals(listOf("load a 0", "next b", "next null"), device.told)
        assertEquals(listOf("ended"), happened)
        assertFalse(brain.playing)
        assertEquals(30.0, brain.position, 0.01)
        // Asked again, the device says there's nothing there: known already.
        brain.heard(CastStatus(device.playing!!.id, CastState.IDLE, CastIdle.CANCELLED, 0.0, null))
        assertEquals(listOf("ended"), happened)
    }

    @Test fun aNextSongThatCameLateIsPlayedAllTheSame() {
        val late = CompletableDeferred<CastLink>()
        brain.play(song("a", 10.0), 0.0, true)
        time.run(3.0)
        link = { late.await() }
        brain.next(song("b"))
        time.run(10.0)
        assertEquals(listOf("advanced b"), happened)
        assertTrue(brain.loading)
        link = { CastLink("https://x/b", "audio/mp4", time.now + 9999) }
        late.complete(CastLink("https://x/b", "audio/mp4", time.now + 9999))
        time.run(3.0)
        assertEquals(listOf("load a 0", "load b 0"), device.told)
        assertTrue(brain.playing)
    }

    @Test fun pausePlayAndSeek() {
        brain.play(song("a"), 0.0, true)
        time.run(10.0)
        brain.pause()
        assertFalse(brain.playing)
        val at = brain.position
        time.run(10.0)
        assertEquals(at, brain.position, 0.2)
        brain.resume()
        assertTrue(brain.playing)
        time.run(5.0)
        assertEquals(at + 5, brain.position, 0.3)
        brain.seek(100.0)
        assertEquals(100.0, brain.position, 0.01)
        time.run(5.0)
        assertEquals(105.0, brain.position, 0.3)
        assertEquals(listOf("load a 0", "pause", "play", "seek 100"), device.told)
    }

    /** A status that left before the command arrived doesn't take it back. */
    @Test fun anOldStatusDoesntUndoWhatWasJustPressed() {
        brain.play(song("a"), 0.0, true)
        time.run(10.0)
        val before = CastStatus(device.playing!!.id, CastState.PLAYING, null, 9.0, 200.0)
        brain.seek(100.0)
        brain.pause()
        brain.heard(before)
        assertFalse(brain.playing)
        assertEquals(100.0, brain.position, 0.01)
        time.run(3.0)
        assertFalse(brain.playing)
        assertEquals(100.0, brain.position, 0.01)
    }

    @Test fun whatIsPressedWhileItLoadsCounts() {
        brain.play(song("a"), 0.0, true)
        time.run(0.05)
        brain.pause()
        brain.seek(60.0)
        assertEquals(60.0, brain.position, 0.01)
        time.run(5.0)
        assertFalse(brain.playing)
        assertEquals(60.0, brain.position, 0.01)
        assertEquals(CastState.PAUSED, device.state)
        assertEquals(60.0, device.position, 0.01)
    }

    @Test fun anotherRemoteIsFollowed() {
        brain.play(song("a"), 0.0, true)
        brain.next(song("b"))
        time.run(10.0)
        device.otherPauses()
        time.run(3.0)
        assertFalse(brain.playing)
        device.otherPlays()
        time.run(3.0)
        assertTrue(brain.playing)
        device.otherSkips()
        time.run(3.0)
        assertEquals(listOf("advanced b"), happened)
        assertEquals("b", brain.key)
    }

    @Test fun bufferingStopsTheClockAndTheEndIsTheEnd() {
        brain.play(song("a", 30.0), 0.0, true)
        time.run(10.0)
        brain.heard(CastStatus(device.playing!!.id, CastState.BUFFERING, null, 9.0, 30.0))
        time.run(2.0)
        assertEquals(9.0, brain.position, 0.01)
        brain.heard(CastStatus(device.playing!!.id, CastState.PLAYING, null, 29.0, 30.0))
        assertTrue(brain.playing)
        time.run(0.0)
        time.run(1.9)
        assertEquals(30.0, brain.position, 0.01)
    }

    @Test fun anEndedSongStartsAgain() {
        brain.play(song("a", 20.0), 0.0, true)
        time.run(30.0)
        assertEquals(listOf("ended"), happened)
        brain.resume()
        time.run(5.0)
        assertEquals(listOf("load a 0", "load a 0"), device.told)
        assertTrue(brain.playing)
        time.run(30.0)
        // Moved back first, then played.
        brain.seek(12.0)
        assertEquals(12.0, brain.position, 0.01)
        assertFalse(brain.playing)
        brain.resume()
        time.run(3.0)
        assertEquals("load a 12", device.told.last { it.startsWith("load") })
        assertTrue(brain.playing)
    }

    // MARK: What goes wrong

    @Test fun aRefusedSongIsAskedForOnceMoreWithANewLink() {
        device.broken += "https://a.googlevideo.com/a/1"
        brain.play(song("a"), 50.0, true)
        time.run(5.0)
        assertEquals(listOf("a", "a"), asked)
        assertEquals(listOf("load a 50", "load a 50"), device.told)
        assertTrue(brain.playing)
        assertEquals(emptyList<String>(), happened)
    }

    @Test fun thenItFails() {
        device.broken += listOf("https://a.googlevideo.com/a/1", "https://a.googlevideo.com/a/2")
        brain.play(song("a"), 0.0, true)
        time.run(20.0)
        assertEquals(listOf("failed"), happened)
        assertEquals(2, device.told.size)
        assertFalse(brain.loading)
        // Pressed again, it's tried again.
        device.broken.clear()
        brain.resume()
        time.run(5.0)
        assertTrue(brain.playing)
        // Another song starts anew.
        brain.play(song("b"), 0.0, true)
        time.run(5.0)
        assertTrue(brain.playing)
    }

    @Test fun noLinkIsAFailure() {
        link = { throw IOException("no") }
        brain.play(song("a"), 0.0, true)
        time.run(1.0)
        assertEquals(listOf("failed"), happened)
        assertEquals(emptyList<String>(), device.told)
    }

    /** Paused overnight: the link is no longer good, so the song is loaded again where it was, with a new one. */
    @Test fun aLinkTooOldIsAskedForAgainFromTheSamePlace() {
        brain.play(song("a"), 0.0, true)
        brain.next(song("b"))
        time.run(80.0)
        brain.pause()
        time.run(8 * 3600.0)
        val at = brain.position
        brain.resume()
        time.run(5.0)
        assertEquals(2, asked.count { it == "a" })
        assertEquals("load a ${at.toInt()}", device.told.last { it.startsWith("load") })
        assertTrue(brain.playing)
        assertEquals(at + 4.4, brain.position, 0.5)
        // The next one too gets a new link.
        assertEquals("next b", device.told.last())
        assertEquals(2, asked.count { it == "b" })
        assertEquals(emptyList<String>(), happened)
    }

    /** The device gives up on the song whose link has run out, and goes on to the next one: that isn't its end. */
    @Test fun aSongThatBreaksOffWithAnOldLinkGoesOn() {
        link = { CastLink("https://x/$it/${++links}", "audio/mp4", expires = time.now + 60) }
        brain.play(song("a"), 0.0, true)
        brain.next(song("b"))
        time.run(100.0)
        device.over(error = true)
        time.run(5.0)
        assertEquals(emptyList<String>(), happened)
        assertEquals("a", brain.key)
        assertEquals("load a 99", device.told.last { it.startsWith("load") })
        assertTrue(brain.playing)
    }

    @Test fun aNextSongThatCantBePlayedIsSkippedLikeAnyOther() {
        brain.play(song("a", 20.0), 0.0, true)
        time.run(5.0)
        device.broken += listOf("https://a.googlevideo.com/b/2", "https://a.googlevideo.com/b/3")
        brain.next(song("b"))
        time.run(40.0)
        assertEquals(listOf("advanced b", "failed"), happened)
    }

    // MARK: Someone else's

    @Test fun anotherAppOnTheDeviceMeansItIsLost() {
        brain.play(song("a"), 0.0, true)
        time.run(20.0)
        brain.heard(CastStatus("someone-else", CastState.PLAYING, null, 3.0, 100.0))
        assertEquals(listOf("lost"), happened)
        assertFalse(brain.playing)
        assertEquals(19.4, brain.position, 0.3)
        // Nothing of ours is fought for.
        brain.next(song("b"))
        time.run(20.0)
        assertEquals(listOf("load a 0"), device.told)
    }

    @Test fun stoppedFromTheTelevisionIsLostToo() {
        brain.play(song("a"), 0.0, true)
        time.run(20.0)
        brain.heard(CastStatus(device.playing!!.id, CastState.IDLE, CastIdle.CANCELLED, 0.0, null))
        assertEquals(listOf("lost"), happened)
        assertEquals(19.4, brain.position, 0.3)
    }

    @Test fun theSongLeftBehindSaysNothingAnyMore() {
        brain.play(song("a"), 0.0, true)
        time.run(20.0)
        val old = device.playing!!.id
        brain.play(song("b"), 0.0, true)
        time.run(0.01)
        brain.heard(CastStatus(old, CastState.IDLE, CastIdle.INTERRUPTED, 0.0, null))
        brain.heard(CastStatus(null, CastState.IDLE, CastIdle.INTERRUPTED, 0.0, null))
        time.run(5.0)
        assertEquals(emptyList<String>(), happened)
        assertEquals("b", brain.key)
        assertTrue(brain.playing)
    }

    @Test fun letGoOfItSaysNothingMore() {
        brain.play(song("a", 10.0), 0.0, true)
        brain.next(song("b"))
        time.run(5.0)
        brain.stop()
        time.run(30.0)
        assertEquals(emptyList<String>(), happened)
        assertNull(brain.key)
        assertFalse(brain.playing)
    }
}
