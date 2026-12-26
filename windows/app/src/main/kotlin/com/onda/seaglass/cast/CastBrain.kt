package com.onda.seaglass.cast

import com.onda.seaglass.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** A song of the queue: [key] tells its place apart from the same song elsewhere in it. */
class CastEntry(val key: Any, val track: Track)

/** Where a device gets a song's sound from, until [expires] (on the brain's clock, in seconds). */
class CastLink(val url: String, val mime: String, val expires: Double)

/** A song as the device is given it. Its [id] comes back in what the device says. */
class CastSong(val id: String, val track: Track, val url: String, val mime: String)

enum class CastState { IDLE, BUFFERING, PLAYING, PAUSED }

/** Why nothing plays: the song is over, couldn't be played, or was taken off by someone. */
enum class CastIdle { FINISHED, ERROR, CANCELLED, INTERRUPTED }

/** What a device says it's doing; [id] null when it doesn't say with which song. */
data class CastStatus(val id: String?, val state: CastState, val idle: CastIdle?, val position: Double, val duration: Double?)

/** A Google Cast device as the brain speaks to it. */
interface CastReceiver {
    /** This song, and nothing after it. */
    fun load(song: CastSong, position: Double, playing: Boolean)
    /** What comes by itself after the one playing, in place of what was to come before. */
    fun follow(song: CastSong?)
    fun play()
    fun pause()
    fun seek(position: Double)
    /** To say again how it is. */
    fun refresh()
}

interface CastEvents {
    /** The device went on to this one. */
    fun advanced(key: Any)
    /** The song is over, and nothing comes after it. */
    fun ended()
    /** The song can't be played there. */
    fun failed(error: Exception)
    /** Something else plays there now: nothing of the app's does. */
    fun lost()
    /** Playing, loading, the position or the length. */
    fun changed()
}

class CastRefused : Exception()

/**
 * The songs of a Google Cast device: it's given the one playing and the next one, so that they follow each other
 * without a wait, each with a link asked for when its turn comes. What it says is weighed against what was asked:
 * a status can be older than the last command, about a song already left, or someone else's. The same file on
 * Android and Windows; everything on one thread.
 */
class CastBrain(
    private val device: CastReceiver,
    private val scope: CoroutineScope,
    /** A song's link, a new one each time. */
    private val link: suspend (Track) -> CastLink,
    private val events: CastEvents,
    /** Seconds, never going back. */
    private val now: () -> Double,
) {
    private companion object {
        /** How long a status may still be from before a command. */
        const val SETTLE = 1.5
        /** Closer than this to its end, a song that stops is over. */
        const val END = 8.0
    }

    private class Item(val entry: CastEntry, val id: String) {
        var link: CastLink? = null
        var isGiven = false
        var isRetried = false
    }

    private val mine = "seaglass-" + UUID.randomUUID().toString().take(8)
    private var count = 0
    private fun item(entry: CastEntry) = Item(entry, "$mine-${++count}")

    private var current: Item? = null
    private var following: Item? = null
    /** What comes next as the app wants it; [following] is what the device was given. */
    private var wanted: CastEntry? = null
    private var loadJob: Job? = null
    private var nextJob: Job? = null
    private var settleJob: Job? = null

    private var from = 0.0
    private var since: Double? = null
    private var length = 0.0
    private var commanded = Double.NEGATIVE_INFINITY
    /** Asked while the song was on its way: told once it's there. */
    private var changedOnTheWay = false
    /** The next song's link is as old as the one that no longer answers. */
    private var nextIsOld = false
    /** The song is over, or couldn't be played: there's nothing on the device to go on with. */
    private var isOver = false

    /** The song there now. */
    val key: Any? get() = current?.entry?.key
    /** It plays, or will as soon as it can. */
    var playing = false
        private set
    var loading = false
        private set
    val duration: Double get() = length
    val position: Double
        get() = (from + (since?.let { now() - it } ?: 0.0)).let { if (length > 0) it.coerceAtMost(length) else it }.coerceAtLeast(0.0)

    private fun place(position: Double, runs: Boolean) {
        from = position
        since = if (runs) now() else null
    }

    // MARK: What the app asks

    fun play(entry: CastEntry, position: Double, playing: Boolean) {
        wanted = null
        nextIsOld = false
        start(item(entry), position, playing)
    }

    private fun start(item: Item, position: Double, playing: Boolean) {
        loadJob?.cancel()
        nextJob?.cancel()
        following = null
        current = item
        this.playing = playing
        isOver = false
        loading = true
        changedOnTheWay = false
        length = item.entry.track.duration ?: 0.0
        place(position, runs = false)
        events.changed()
        loadJob = scope.launch {
            val link = linkOf(item) { fail(it) } ?: return@launch
            if (current !== item) return@launch
            item.isGiven = true
            commanded = now()
            device.load(CastSong(item.id, item.entry.track, link.url, link.mime), from, this@CastBrain.playing)
        }
    }

    private suspend fun linkOf(item: Item, failed: (Exception) -> Unit): CastLink? {
        try {
            return link(item.entry.track).also { item.link = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(e)
            return null
        }
    }

    /** What follows, or nothing. A queue being rearranged says it several times: only the last counts. */
    fun next(entry: CastEntry?) {
        if (current == null) return
        wanted = entry
        giveNext()
    }

    private fun giveNext(anew: Boolean = false) {
        nextJob?.cancel()
        if (loading) return
        nextJob = scope.launch {
            val entry = wanted
            if (following?.entry?.key == entry?.key && !anew) return@launch
            if (entry == null) {
                following = null
                return@launch device.follow(null)
            }
            val item = item(entry)
            // (A song without a link is found out when its turn comes.)
            val link = linkOf(item) {} ?: return@launch
            following = item
            item.isGiven = true
            device.follow(CastSong(item.id, entry.track, link.url, link.mime))
        }
    }

    fun resume() {
        val item = current ?: return
        if (playing) return
        if (isOver) return start(item(item.entry), if (length > 0 && position >= length) 0.0 else position, playing = true)
        playing = true
        val old = item.link
        if (!loading && old != null && old.expires <= now()) {
            // Paused for hours: the address no longer answers.
            start(item(item.entry), position, playing = true)
            nextIsOld = wanted != null
            return
        }
        command { device.play() }
        if (!loading) place(position, runs = true)
        events.changed()
    }

    fun pause() {
        if (current == null || !playing) return
        playing = false
        place(position, runs = false)
        command { device.pause() }
        events.changed()
    }

    fun seek(position: Double) {
        if (current == null) return
        place(position, runs = since != null)
        command { device.seek(position) }
        events.changed()
    }

    private fun command(tell: () -> Unit) {
        if (isOver) return
        if (loading) {
            // Not on its way yet: it goes as it is by then.
            if (current?.isGiven == true) changedOnTheWay = true
            return
        }
        tell()
        settle()
    }

    /** What the device says right after a command may be from before it: it's asked again a little later. */
    private fun settle() {
        commanded = now()
        settleJob?.cancel()
        settleJob = scope.launch {
            delay((SETTLE * 1000).toLong() + 200)
            device.refresh()
        }
    }

    /** The device is let go: nothing more is said of it. The position stays, to go on from here. */
    fun stop() {
        place(position, runs = false)
        listOf(loadJob, nextJob, settleJob).forEach { it?.cancel() }
        current = null
        following = null
        wanted = null
        playing = false
        loading = false
    }

    // MARK: What the device says

    fun heard(status: CastStatus) {
        val item = current ?: return
        when (status.id) {
            item.id -> about(item, status)
            null -> Unit
            following?.id -> advanced(status)
            // A song left behind says nothing any more; another app's means the device is no longer ours.
            else -> if (!status.id.startsWith(mine) && status.state != CastState.IDLE) lose()
        }
    }

    private fun about(item: Item, status: CastStatus) {
        when (status.state) {
            CastState.IDLE -> return stopped(item, status.idle ?: return)
            CastState.BUFFERING -> {
                if (loading || isUnsettled) return
                place(status.position, runs = false)
            }
            CastState.PLAYING, CastState.PAUSED -> {
                val plays = status.state == CastState.PLAYING
                if (loading) {
                    loading = false
                    if (changedOnTheWay) {
                        // Paused, resumed or moved while it was on its way.
                        changedOnTheWay = false
                        if (plays != playing) if (playing) device.play() else device.pause()
                        if (kotlin.math.abs(status.position - from) > 1) device.seek(from)
                        place(from, runs = playing)
                        settle()
                    } else {
                        playing = plays
                        place(status.position, runs = plays)
                    }
                    giveNext(nextIsOld)
                    nextIsOld = false
                } else if (!isUnsettled) {
                    playing = plays
                    place(status.position, runs = plays)
                }
            }
        }
        status.duration?.let { if (it > 0) length = it }
        events.changed()
    }

    private val isUnsettled: Boolean get() = now() - commanded < SETTLE

    private fun stopped(item: Item, why: CastIdle) {
        if (isOver) return
        when (why) {
            CastIdle.FINISHED -> over()
            CastIdle.ERROR -> broken(item)
            CastIdle.CANCELLED, CastIdle.INTERRUPTED -> lose()
        }
    }

    /** The song is over with nothing after it on the device: what should follow may just have been late. */
    private fun over() {
        val next = wanted
        if (next != null) {
            wanted = null
            start(item(next), 0.0, playing = true)
            return events.advanced(next.key)
        }
        playing = false
        loading = false
        isOver = true
        place(length, runs = false)
        events.ended()
    }

    private fun advanced(status: CastStatus) {
        val left = current ?: return
        val item = following ?: return
        val link = left.link
        if (link != null && link.expires <= now() && length - position > END) {
            // Not its end: its address ran out, and the device went on.
            return retry(left)
        }
        current = item
        following = null
        wanted = null
        playing = true
        // What follows this one goes to the device once this one plays there.
        loading = true
        changedOnTheWay = false
        length = item.entry.track.duration ?: 0.0
        place(0.0, runs = false)
        events.advanced(item.entry.key)
        if (current === item) about(item, status)
    }

    /** A link may have been refused only because it was old: one more try, from the same place, with a new one. */
    private fun broken(item: Item) {
        if (item.isRetried) fail(CastRefused()) else retry(item)
    }

    private fun retry(item: Item) {
        start(item(item.entry).also { it.isRetried = true }, position, playing)
        nextIsOld = wanted != null
    }

    private fun fail(error: Exception) {
        isOver = true
        playing = false
        loading = false
        place(position, runs = false)
        events.failed(error)
    }

    private fun lose() {
        stop()
        events.lost()
    }
}
