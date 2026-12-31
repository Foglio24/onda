package com.onda.seaglass.room

import com.onda.seaglass.model.Track
import kotlin.math.abs

/** The app's player as a room sees it. [tracks]: the same list as long as the queue doesn't change. */
data class RoomPlayback(
    val tracks: List<Track>,
    val index: Int,
    val position: Double,
    /** Whether it means to play, and whether it can right now (not loading, not waiting for the network). */
    val playing: Boolean,
    val ready: Boolean,
    /** The playing song's own length, once known. */
    val duration: Double? = null,
    /** The song can't be played here. */
    val failed: Boolean = false,
)

/** What a room does with the app's player. */
interface RoomOutput {
    /** Asked for a few times a second. */
    fun look(): RoomPlayback
    /**
     * Makes [tracks] the queue, with the song at [index] from [position]. When that song is already playing there or
     * nearly (a second and a half), it goes on untouched and only the queue around it changes.
     */
    fun load(tracks: List<Track>, index: Int, position: Double, playing: Boolean)
    /**
     * The music is heard from the holder's device: this one stays silent and loads nothing, and only shows [tracks], the song at
     * [index] and where it is. Told a few times a second, with the same list as long as it doesn't change, until [load] or [left].
     */
    fun show(tracks: List<Track>, index: Int, position: Double, playing: Boolean)
    fun seek(position: Double)
    fun setPlaying(playing: Boolean)
    /** The song's speed, its pitch kept: 0.96 to 1.04. */
    fun setRate(rate: Double)
    /** Does what someone asked, on the player of who holds the room. */
    fun perform(ask: RoomAsk)
    /** Only the device directing the room's playback may run its own transitions. */
    fun roomHostPlayback(allowed: Boolean) {}
    /** Stops any transition from before joining. Repeat and manual tempo stay off in a room. */
    fun entered()
    fun left()
}

/** The connection to the room, which answers through [RoomBrain.opened], [RoomBrain.heard] and [RoomBrain.closed]. */
interface RoomWire {
    fun connect(code: String)
    fun send(text: String)
    /** Closes the connection, or stops trying: nothing more is heard from it. */
    fun drop()
}

/** Why a room ended here. */
enum class RoomEnd { LEFT, CLOSED, EXPIRED, LOST, ELSEWHERE, FULL, UPDATE, NOT_FOUND, BUSY, UNAVAILABLE, OFFLINE }

data class RoomInfo(
    val code: String,
    val me: Int,
    val host: Int,
    /** Everyone may choose the music, not only who holds the room. */
    val open: Boolean,
    val people: List<RoomPerson>,
    val connected: Boolean,
    /** Stopped only here: a phone call, or a pause where only the holder chooses. */
    val pausedForMe: Boolean,
    /** The holder is playing a file of the device's own, which the others can't have. */
    val onlyHere: Boolean,
    /**
     * The room's queue and which song of it plays: the same on every device, also when the holder's own is longer. What's
     * pressed on it goes through [RoomBrain.choose]. (The same list as long as it doesn't change.)
     */
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    /** Who added each song of [queue] (a [RoomPerson.id]); null when nobody in particular did. */
    val by: List<Int?> = emptyList(),
    /** False: the music is heard from the holder's device, and this one is silent (see [RoomBrain.setListens]). */
    val listens: Boolean = true,
) {
    val holds: Boolean get() = me == host
    val mayChoose: Boolean get() = holds || open
    val hostName: String get() = people.firstOrNull { it.id == host }?.name.orEmpty()
}

/**
 * "Ascolta insieme": everything a room does on this device, with no threads and no clock of its own. Its owner
 * calls it from one thread: when the connection says something, and [tick] a few times a second. One person holds
 * the room: their player is the truth and this says where it is ([announce]). Everyone else's follows ([follow]):
 * they have the same queue, so songs go on by themselves, and only drifts are corrected ([RoomSync]).
 *
 * `here` is the device's steady clock, in seconds.
 */
class RoomBrain(private val output: RoomOutput, private val wire: RoomWire) {
    private companion object {
        /** The holder's place is told again when it strays this far from what was said (it had to load)… */
        const val STRAY = 0.15
        /** …and also when it's off by less, for this many readings in a row: the others follow what was said. */
        const val SLIGHT = 0.025
        const val READINGS = 4
        /** Between two announcements: the service refuses more than 4 messages a second. */
        const val PACE = 0.3
        /** A stop for the network shorter than this isn't told as a pause. */
        const val STALL = 0.4
        /** At a song's end two players change song within this of each other, each on its own. */
        const val BOUNDARY = 1.5
        const val PING = 30.0
        const val SILENCE = 45.0
        const val HELLO = 15.0
        const val TIME = 60.0
        const val GIVE_UP = 600.0
        val WAITS = listOf(1.0, 2.0, 4.0, 8.0, 16.0, 30.0)
    }

    /** The room as the screens show it; null outside one, and until it lets this device in. */
    var info: RoomInfo? = null
        private set
    /** Why the last room ended; null while in one, or entering it. */
    var end: RoomEnd? = null
        private set
    val entering: Boolean get() = code != null && info == null
    /** In a room or on the way in: [tick] has something to do. */
    val active: Boolean get() = code != null
    /** Whether anyone is looking at the app: a device that only shows the music has little to do otherwise. */
    var inFront = true
    /** Nothing moves: the room is paused, and connected. */
    val resting: Boolean get() = info?.connected == true && (pausedForMe || !listens && !inFront || now?.playing != true && !output.look().playing)
    /** Something the service refused (`host_away`, `not_open`…), for a notice. */
    var onRefused: ((String) -> Unit)? = null

    private var code: String? = null
    private var name = ""
    private var key: String? = null
    private val clock = RoomClock()
    private val sync = RoomSync()

    // The connection.
    private var linked = false
    private var trying = false
    private var retryAt = 0.0
    private var attempts = 0
    private var lostAt = 0.0
    private var heardAt = 0.0
    private var pingAt = 0.0
    private var timeAt = 0.0
    private var timeId = 0L
    private var questions = 0
    private var helloAt = 0.0
    private var lastHere = 0.0

    // What the room plays: told by the holder, who is this device or another.
    private var now: RoomNow? = null
    private var queue = listOf<Track>()
    private var queueBy = listOf<Int?>()

    // Following.
    /** The queue the player was given (the same list as [queue] once it was). */
    private var given: List<Track>? = null
    private var givenAt = Double.NEGATIVE_INFINITY
    private var pausedAt: RoomNow? = null
    /** A pause asked of the holder is heard here at once: until this moment the room's "playing" is old news. */
    private var hushedUntil = 0.0
    private var lastAsk: RoomAsk? = null
    private var pausedForMe = false
    /** Where the room was when the music stopped only here. */
    private var leftAt: RoomNow? = null
    /** The music is heard here too, and not only from the holder's device. */
    private var listens = true

    // Holding.
    /** The holder was away from their own room (a phone call) and gets back to it as a guest would. */
    private var returning = false
    private var hostPlayback = false
    private var told: List<Track>? = null
    private var toldBy = listOf<Int?>()
    /** [told] has changed since the room was last given it. */
    private var unsaid = false
    /** Songs on their way into the holder's queue, and who asked for them. */
    private val asked = mutableListOf<Pair<String, Int>>()
    /** Since when another queue is on its way in place of this one. */
    private var startingAt: Double? = null
    /** Places, in the holder's queue, of the songs the others can have, and which of those the room was given. */
    private var shared = listOf<Int>()
    private var window = IntRange.EMPTY
    private var saidAt = Double.NEGATIVE_INFINITY
    private var stalledAt: Double? = null
    private var slightly = 0

    // MARK: In and out

    /**
     * Goes into the room of [code]; [key] is the one its opener got with it. Without [listens] the music stays on the
     * holder's device: next to it, this one would only double it.
     */
    fun enter(code: String, name: String, key: String?, here: Double, listens: Boolean = true) {
        if (this.code != null) finish(RoomEnd.LEFT)
        this.code = code
        this.name = name
        this.key = key
        this.listens = listens
        end = null
        lostAt = here
        connect(here)
    }

    fun leave(here: Double) {
        if (code == null) return
        lastHere = here
        wire.send(RoomMessages.leave())
        finish(RoomEnd.LEFT)
    }

    /** Ends the room for everyone (only who holds it can). */
    fun close(here: Double) {
        if (info?.holds != true) return leave(here)
        wire.send(RoomMessages.close())
        finish(RoomEnd.LEFT)
    }

    fun setOpen(open: Boolean) {
        val room = info ?: return
        if (!room.holds) return
        info = room.copy(open = open)
        wire.send(RoomMessages.settings(open))
    }

    private fun finish(why: RoomEnd) {
        val inside = info != null
        wire.drop()
        code = null
        key = null
        info = null
        end = why
        linked = false
        trying = false
        attempts = 0
        clock.clear()
        now = null
        queue = emptyList()
        queueBy = emptyList()
        given = null
        pausedAt = null
        hushedUntil = 0.0
        pausedForMe = false
        listens = true
        returning = false
        told = null
        toldBy = emptyList()
        unsaid = false
        asked.clear()
        startingAt = null
        shared = emptyList()
        window = IntRange.EMPTY
        saidAt = Double.NEGATIVE_INFINITY
        stalledAt = null
        slightly = 0
        updateHostPlayback()
        if (inside) {
            output.setRate(1.0)
            output.left()
        }
    }

    // MARK: The connection

    private fun connect(here: Double) {
        trying = true
        helloAt = here
        wire.connect(code ?: return)
    }

    fun opened(here: Double) {
        if (!trying) return
        helloAt = here
        heardAt = here
        // The welcome carries the time: the first measure of the clock.
        clock.sent(0, here)
        wire.send(RoomMessages.hello(name, key, listens))
    }

    /** The connection ended, with the socket's [closing] code or the answer's [status] when it never opened. */
    fun closed(closing: Int?, status: Int?, here: Double) {
        if (code == null || !trying) return
        val inside = info != null
        val why = when {
            closing == 4000 -> RoomEnd.CLOSED
            closing == 4005 -> RoomEnd.ELSEWHERE
            closing == 4009 -> RoomEnd.FULL
            closing == 4010 -> RoomEnd.UPDATE
            status == 404 -> if (inside) RoomEnd.EXPIRED else RoomEnd.NOT_FOUND
            inside -> null
            status == 429 -> RoomEnd.BUSY
            status != null -> RoomEnd.UNAVAILABLE
            else -> RoomEnd.OFFLINE
        }
        if (why != null) return finish(why)
        if (linked) {
            lostAt = here
            attempts = 0
        }
        linked = false
        trying = false
        info = info?.copy(connected = false)
        updateHostPlayback()
        retryAt = here + WAITS[minOf(attempts, WAITS.lastIndex)]
        attempts++
        if (givesUp(here)) finish(RoomEnd.LOST)
    }

    /** (A device that slept through all that time tries again before giving up.) */
    private fun givesUp(here: Double) = here - lostAt >= GIVE_UP && attempts > 3

    private fun keepConnection(here: Double) {
        if (!trying) {
            if (givesUp(here)) return finish(RoomEnd.LOST)
            if (here >= retryAt) connect(here)
            return
        }
        if (!linked) {
            if (here - helloAt >= HELLO) {
                wire.drop()
                closed(null, null, here)
            }
            return
        }
        if (here - heardAt >= SILENCE) {
            wire.drop()
            return closed(1006, null, here)
        }
        if (here >= pingAt) {
            pingAt = here + PING
            wire.send("ping")
        }
        if (here >= timeAt) {
            // A handful on arriving, one at each tick, then one a minute.
            questions++
            timeAt = if (questions < 6) here else here + TIME
            clock.sent(++timeId, here)
            wire.send(RoomMessages.time(timeId))
        }
    }

    fun heard(text: String, here: Double) {
        if (code == null) return
        lastHere = here
        heardAt = here
        when (val message = RoomMessages.read(text) ?: return) {
            is RoomMessage.Welcome -> welcome(message, here)
            is RoomMessage.Time -> clock.received(message.id, message.time, here)
            is RoomMessage.People -> people(message)
            is RoomMessage.Now -> {
                if (info?.holds != false) return
                message.queue?.let { receive(it, message.by) }
                if (message.now.index > queue.lastIndex) return
                val before = now
                now = message.now
                // The room itself went elsewhere in the song: a jump of everyone's, not a drift of this player's.
                if (before != null && before.index == message.now.index && abs(at(before, message.now.at) - message.now.position) > 0.3) sync.loaded()
                hushedUntil = 0.0
                act(here)
            }
            is RoomMessage.Ask -> if (info?.holds == true) {
                serve(message.ask, message.by, here)
                act(here)
            }
            is RoomMessage.Closed -> finish(if (message.reason == "expired") RoomEnd.EXPIRED else RoomEnd.CLOSED)
            is RoomMessage.Error -> refused(message.code, here)
        }
    }

    private fun welcome(message: RoomMessage.Welcome, here: Double) {
        clock.received(0, message.time, here)
        key = message.key
        val first = info == null
        linked = true
        attempts = 0
        questions = 0
        timeAt = here
        pingAt = here + PING
        now = message.now?.takeIf { it.index < message.queue.size }
        receive(message.queue, message.by)
        info = RoomInfo(message.code, message.me, message.people.host, message.people.open, message.people.people, true, pausedForMe, false, queue, now?.index ?: 0, queueBy, listens)
        if (first) {
            output.entered()
            // (One's own music stops, whether or not the room's is heard here.)
            if (info?.holds == false && (now == null || !listens)) output.setPlaying(false)
        }
        act(here)
    }

    /** The room's queue, as it was said. The same songs as before (only who added them is new) are the same list: the player keeps them. */
    private fun receive(songs: List<Track>, by: List<Int?>) {
        if (songs.map { it.videoId } != queue.map { it.videoId }) queue = songs
        queueBy = List(songs.size) { by.getOrNull(it) }
    }

    private fun people(message: RoomMessage.People) {
        val room = info ?: return
        val takesOver = !room.holds && message.host == room.me
        info = room.copy(host = message.host, open = message.open, people = message.people)
        if (takesOver) {
            // From here on this player is the truth, as it is: at the song's own speed.
            output.setRate(1.0)
            told = null
            window = IntRange.EMPTY
            if (!listens) {
                // The device the music came from is gone. It's here now, stopped where it was: no sound without being asked.
                clock.now(lastHere)?.let { place(it, output.look()) }?.let { output.load(queue, it.index, it.position, false) }
                hearHere(true)
            }
        }
        updateHostPlayback()
    }

    private fun refused(error: String, here: Double) {
        // Nobody to stop everyone: at least it stops here.
        if (error == "host_away" && lastAsk == RoomAsk.Pause) pauseForMe(true, here)
        onRefused?.invoke(error)
    }

    // MARK: Buttons

    /**
     * What this person wants of the music. False when it can't be asked for: only the holder chooses, or the
     * connection is lost. A pause always works: for everyone, or else only here.
     */
    fun ask(ask: RoomAsk): Boolean {
        val room = info ?: return false
        if (ask == RoomAsk.Play && pausedForMe) {
            pauseForMe(false, lastHere)
            if (now?.playing != false) return true
        }
        if (room.holds) {
            // (On the phone, their own buttons move the room as a guest's do.)
            if (pausedForMe || returning) theirs(ask)?.let { serve(it, room.me, lastHere) }
            else if (ask is RoomAsk.Add || ask is RoomAsk.PlayNext) serve(ask, room.me, lastHere)
            else output.perform(ask)
            return true
        }
        if (!room.open || !room.connected) {
            if (ask == RoomAsk.Pause) pauseForMe(true, lastHere)
            return ask == RoomAsk.Pause
        }
        wire.send(RoomMessages.ask(ask) ?: return false)
        lastAsk = ask
        if (ask == RoomAsk.Pause) {
            hushedUntil = lastHere + 2
            output.setPlaying(false)
        }
        return true
    }

    /** What was pressed on the room's own queue ([RoomInfo.queue]), whose places are the same for everyone: see [ask]. */
    fun choose(ask: RoomAsk): Boolean {
        val room = info ?: return false
        if (!room.holds) return ask(ask)
        serve(ask, room.me, lastHere)
        act(lastHere)
        return true
    }

    /** The holder starts other music here: from now on this player is the truth again, whatever the room was at. */
    fun takeOver() {
        val room = info ?: return
        if (!room.holds) return
        pausedForMe = false
        returning = false
        startsOver()
        info = room.copy(pausedForMe = false)
        updateHostPlayback()
    }

    private fun startsOver() {
        asked.clear()
        startingAt = lastHere
    }

    /** Stops the music only here, or gets it back to where the room is: a phone call, headphones pulled out. */
    fun pauseForMe(paused: Boolean, here: Double) {
        val room = info ?: return
        // (Silent, there's nothing to stop.)
        if (pausedForMe == paused || !listens) return
        lastHere = here
        pausedForMe = paused
        info = room.copy(pausedForMe = paused)
        val alone = room.holds && room.people.none { it.here && it.id != room.me }
        if (paused) {
            leftAt = now
            updateHostPlayback()
            output.setRate(1.0)
            output.setPlaying(false)
        } else if (alone && now?.playing == true && now == leftAt) {
            // Nobody went on meanwhile: the music starts again from where it was, not from where it would be by now.
            given = null
            returning = false
            output.setPlaying(true)
            act(here)
        } else {
            given = null
            returning = room.holds && now?.playing == true
            // Back to the room as it is: paused meanwhile, it stays paused, even if this player went on by itself.
            if (room.holds && now?.playing == false) output.setPlaying(false)
            act(here)
        }
    }

    /** Whether the music is heard here too, or only from the holder's device (the holder's own always plays). */
    fun setListens(listens: Boolean, here: Double) {
        val room = info ?: return
        if (room.holds || this.listens == listens) return
        lastHere = here
        pausedForMe = false
        info = room.copy(pausedForMe = false)
        given = null
        if (!listens) {
            output.setRate(1.0)
            output.setPlaying(false)
        }
        hearHere(listens)
        act(here)
    }

    private fun hearHere(listens: Boolean) {
        this.listens = listens
        info = info?.copy(listens = listens)
        wire.send(RoomMessages.listens(listens))
    }

    // MARK: A few times a second

    fun tick(here: Double) {
        if (code == null) return
        lastHere = here
        keepConnection(here)
        act(here)
    }

    private fun updateHostPlayback() {
        val room = info
        val allowed = room != null && room.connected && room.holds && !pausedForMe && !returning
        if (allowed == hostPlayback) return
        hostPlayback = allowed
        output.roomHostPlayback(allowed)
    }

    private fun act(here: Double) {
        val room = info ?: return
        updateHostPlayback()
        if (!pausedForMe) if (room.holds && !returning) announce(here) else if (listens) follow(here) else mirror(here)
        show(here)
    }

    /** What is heard from the holder's device, shown here. */
    private fun mirror(here: Double) {
        val now = now ?: return
        val place = clock.now(here)?.let { place(it, output.look()) } ?: return
        output.show(queue, place.index, minOf(place.position, queue[place.index].duration ?: place.position), now.playing)
    }

    /** The queue as the screens show it, with the song everyone is at: also for who is away from it for a while. */
    private fun show(here: Double) {
        val room = info ?: return
        val index = (if (room.holds && !pausedForMe && !returning) null else clock.now(here)?.let { place(it, output.look()) }?.index) ?: now?.index ?: 0
        if (room.queue !== queue || room.by != queueBy || room.index != index) info = room.copy(queue = queue, by = queueBy, index = index)
    }

    // MARK: Following

    private class Place(val index: Int, val position: Double, val guessed: Boolean)

    /**
     * Where the room is now. Past a song's end it's in the next one, as the players go on by themselves:
     * roughly, because lengths are the catalogue's ([Place.guessed]), until the holder says so.
     */
    private fun place(time: Double, look: RoomPlayback): Place? {
        val now = now ?: return null
        var index = now.index
        var position = at(now, time)
        while (now.playing && index < queue.lastIndex) {
            val length = length(index, look) ?: break
            if (position < length) break
            position -= length
            index++
        }
        return Place(index, position, index != now.index)
    }

    /** Where in its song [now] is at [time]. */
    private fun at(now: RoomNow, time: Double) = now.position + if (now.playing) maxOf(0.0, time - now.at) / 1000 else 0.0

    private fun length(index: Int, look: RoomPlayback): Double? =
        (if (look.index == mine(index)) look.duration else null) ?: queue.getOrNull(index)?.duration

    /** The place, in this player's queue, of the room's song at [index] (the same, except for a holder with more songs). */
    private fun mine(index: Int): Int = if (info?.holds == true) shared.getOrElse(window.first + index) { index } else index

    private fun follow(here: Double) {
        val now = now ?: return
        val time = clock.now(here) ?: return
        if (here < hushedUntil) return
        val look = output.look()
        val place = place(time, look) ?: return
        val index = mine(place.index)
        val tracks = if (info?.holds == true) told ?: return else queue
        val length = length(place.index, look)
        val there = look.index == index && look.tracks.getOrNull(look.index)?.videoId == queue[place.index].videoId
        if (given !== queue) return give(tracks, index, place.position, now.playing, here, untouched = there && abs(look.position - place.position) < BOUNDARY)
        if (!there) {
            val left = (look.duration ?: Double.MAX_VALUE) - look.position
            val lastMoments = look.index == index - 1 && look.playing && left < BOUNDARY && place.position < BOUNDARY
            val firstMoments = look.index == index + 1 && look.position < 2 * BOUNDARY && length != null && place.position > length - BOUNDARY
            if (!lastMoments && !firstMoments && here - givenAt >= 1) give(tracks, index, place.position, now.playing, here, untouched = false)
            return
        }
        // The queue's end, or a song this device can't play: silent here until the room goes on.
        if (look.failed || now.playing && length != null && place.position >= length - 0.5) return
        if (!now.playing) {
            if (look.playing) output.setPlaying(false)
            // Where the holder stopped, to start from there together.
            if (pausedAt !== now && look.ready) {
                pausedAt = now
                if (abs(look.position - place.position) > 0.03) output.seek(place.position)
            }
            return
        }
        if (!look.playing) {
            output.setPlaying(true)
            sync.loaded()
            return
        }
        // Songs went by and the holder hasn't said so yet: a length of the catalogue's is right to a second or two.
        if (place.guessed && !returning && look.ready && abs(look.position - place.position) < 2) return output.setRate(1.0)
        val step = sync.step(here, place.position, look.position.takeIf { look.ready })
        output.setRate(step.rate)
        step.jump?.let { if (length == null || it < length - 0.5) output.seek(it) }
        if (returning && step.jump == null && look.ready && abs(look.position - place.position) < SLIGHT) {
            // The holder is following the room to catch up. Imported drift must not become the next mix's speed.
            output.setRate(1.0)
            returning = false
            updateHostPlayback()
        }
    }

    private fun give(tracks: List<Track>, index: Int, position: Double, playing: Boolean, here: Double, untouched: Boolean) {
        given = queue
        givenAt = here
        if (!untouched) sync.loaded()
        output.load(tracks, index, position, playing)
    }

    // MARK: Holding

    /** Says what plays here when it isn't what the room was told: another song, a pause, a jump, another queue. */
    private fun announce(here: Double) {
        val time = clock.now(here) ?: return
        if (info?.connected != true || here - saidAt < PACE) return
        val look = output.look()
        val said = now
        learn(look.tracks, here)
        val at = shared.binarySearch(look.index).let { if (it >= 0) it else -it - 1 }
        val onlyHere = look.tracks.isNotEmpty() && shared.getOrNull(at) != look.index
        info?.let { if (it.onlyHere != onlyHere) info = it.copy(onlyHere = onlyHere) }
        if (at > shared.lastIndex) {
            // Nothing the others can hear from here on.
            if (said != null && said.playing) say(said.copy(position = at(said, time), playing = false, at = time), null, here)
            return
        }
        var songs: List<Track>? = null
        if (unsaid || at !in window || at > window.last - 5 && window.last < shared.lastIndex) {
            songs = part(at).takeIf { part -> part.map { it.videoId } != queue.map { it.videoId } || partBy() != queueBy }
            unsaid = false
        }
        val index = at - window.first
        val position = if (onlyHere) 0.0 else look.position
        val moved = said == null || songs != null || index != said.index
        val strayed = if (said == null) 0.0 else abs(position - at(said, time))
        val sounds = look.playing && look.ready && !onlyHere
        if (look.playing && !look.ready && !moved && strayed < BOUNDARY) {
            // Waiting for the network: a moment isn't worth stopping everyone.
            val since = stalledAt ?: here.also { stalledAt = it }
            if (here - since < STALL) return
        } else {
            stalledAt = null
        }
        slightly = if (strayed > SLIGHT) slightly + 1 else 0
        if (moved || sounds != said.playing || strayed > STRAY || slightly >= READINGS) say(RoomNow(index, position, sounds, time), songs, here)
    }

    private fun say(now: RoomNow, songs: List<Track>?, here: Double) {
        this.now = now
        songs?.let { receive(it, partBy()) }
        saidAt = here
        slightly = 0
        wire.send(RoomMessages.now(now, songs, if (songs != null) queueBy else emptyList()))
    }

    /** The holder's queue is [tracks] now: which of its songs the others can have, and who added each. */
    private fun learn(tracks: List<Track>, here: Double) {
        if (tracks === told) {
            // (The same music started again: nothing new is coming.)
            startingAt?.let { if (here - it > 2) startingAt = null }
            return
        }
        val before = told
        toldBy = if (startingAt != null) List(tracks.size) { null }
            else RoomQueue.whose(before ?: queue, if (before != null) toldBy else queueBy, tracks, asked)
        startingAt = null
        told = tracks
        shared = tracks.indices.filter { RoomMessages.isSong(tracks[it]) }
        unsaid = true
    }

    /** The songs the room gets, around the one at [at] of [shared]. */
    private fun part(at: Int): List<Track> {
        val all = shared.map { told.orEmpty()[it] }
        window = RoomQueue.around(all, at)
        return all.slice(window)
    }

    private fun partBy(): List<Int?> = window.map { toldBy.getOrNull(shared[it]) }

    /** Does what [by] asked, in the room's places: here, or, with the holder on the phone, for the others only. */
    private fun serve(ask: RoomAsk, by: Int, here: Double) {
        when (ask) {
            is RoomAsk.Add -> asked += ask.tracks.map { it.videoId to by }
            is RoomAsk.PlayNext -> asked += ask.tracks.map { it.videoId to by }
            is RoomAsk.Start -> startsOver()
            else -> {}
        }
        if (pausedForMe || returning) performAway(ask, here) else own(ask, here)?.let(output::perform)
    }

    /** A guest's request in this player's terms: the song is found again by its ID, as near as it was. Null when it's gone. */
    private fun own(ask: RoomAsk, here: Double): RoomAsk? {
        val look = output.look()
        learn(look.tracks, here)
        fun place(index: Int, videoId: String): Int? {
            val tracks = told ?: return null
            val near = mine(index)
            return tracks.indices.filter { tracks[it].videoId == videoId }.minByOrNull { abs(it - near) }
        }
        return when (ask) {
            is RoomAsk.Jump -> place(ask.index, ask.videoId)?.let { ask.copy(index = it) }
            is RoomAsk.Remove -> place(ask.index, ask.videoId)?.let { ask.copy(index = it) }
            is RoomAsk.Move -> place(ask.from, ask.videoId)?.let { ask.copy(from = it, to = mine(ask.to)) }
            is RoomAsk.PlayNext -> if (look.tracks.isEmpty()) RoomAsk.Start(ask.tracks, 0) else RoomAsk.Insert(look.index + 1, ask.tracks)
            is RoomAsk.Add -> {
                // After those added before it and ahead of the rest: not at the end of an album, where nobody would see it.
                var at = look.index + 1
                while (at < look.tracks.size && toldBy.getOrNull(at) != null) at++
                if (look.tracks.isEmpty()) RoomAsk.Start(ask.tracks, 0) else RoomAsk.Insert(at, ask.tracks)
            }
            else -> ask
        }
    }

    /** The holder's own request, in the terms of the queue the room was given; null for a song the room doesn't have. */
    private fun theirs(ask: RoomAsk): RoomAsk? {
        fun place(index: Int): Int? = (shared.binarySearch(index) - window.first).takeIf { it in queue.indices }
        return when (ask) {
            is RoomAsk.Jump -> place(ask.index)?.let { ask.copy(index = it) }
            is RoomAsk.Remove -> place(ask.index)?.let { ask.copy(index = it) }
            is RoomAsk.Move -> place(ask.from)?.let { from -> place(ask.to)?.let { ask.copy(from = from, to = it) } }
            else -> ask
        }
    }

    /** A guest's request while the holder is on the phone: the room moves, and this player stays silent. */
    private fun performAway(ask: RoomAsk, here: Double) {
        val time = clock.now(here) ?: return
        val said = now ?: return
        val look = output.look()
        val place = place(time, look) ?: return
        fun go(index: Int, position: Double = 0.0, playing: Boolean = true) =
            say(RoomNow(index.coerceIn(0, queue.lastIndex), position, playing, time), null, here)
        when (ask) {
            RoomAsk.Play -> go(place.index, place.position)
            RoomAsk.Pause -> go(place.index, place.position, playing = false)
            RoomAsk.Next -> if (place.index < queue.lastIndex) go(place.index + 1, playing = said.playing)
            RoomAsk.Previous -> go(if (place.position > 3) place.index else place.index - 1, playing = said.playing)
            is RoomAsk.Seek -> go(place.index, ask.position, said.playing)
            is RoomAsk.Jump -> if (queue.getOrNull(ask.index)?.videoId == ask.videoId) go(ask.index)
            else -> {
                // The queue changes in the player, brought first to the song the room is at.
                val current = mine(place.index)
                val song = queue[place.index]
                if (look.index != current) output.load(told ?: return, current, place.position, false)
                output.perform(own(ask, here) ?: return)
                output.setPlaying(false)
                val after = output.look()
                learn(after.tracks, here)
                val at = shared.binarySearch(after.index).takeIf { it >= 0 } ?: return
                val songs = part(at)
                unsaid = false
                val goesOn = ask !is RoomAsk.Start && after.tracks[after.index].videoId == song.videoId
                say(RoomNow(at - window.first, if (goesOn) place.position else 0.0, if (goesOn) said.playing else true, time), songs, here)
            }
        }
    }
}
