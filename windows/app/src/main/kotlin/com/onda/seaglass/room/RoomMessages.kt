package com.onda.seaglass.room

import com.onda.seaglass.model.Track
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** What plays in a room: the song at [index] of its queue was at [position] seconds at [at], the service's time in milliseconds. */
data class RoomNow(val index: Int, val position: Double, val playing: Boolean, val at: Double)

data class RoomPerson(
    val id: Int, val name: String, val here: Boolean,
    /** False: they hear the music from the holder's device, and theirs is silent. */
    val listens: Boolean = true,
)

/** What a guest asks the holder's player to do. A song of the queue is told by its place and its ID: the queue may have moved. */
sealed interface RoomAsk {
    data object Play : RoomAsk
    data object Pause : RoomAsk
    data object Next : RoomAsk
    data object Previous : RoomAsk
    data class Seek(val position: Double) : RoomAsk
    data class Jump(val index: Int, val videoId: String) : RoomAsk
    data class Remove(val index: Int, val videoId: String) : RoomAsk
    data class Move(val from: Int, val to: Int, val videoId: String) : RoomAsk
    data class Add(val tracks: List<Track>) : RoomAsk
    data class PlayNext(val tracks: List<Track>) : RoomAsk
    /** Where in the holder's queue songs asked for go: said by the room to the player only ([RoomBrain]), never sent. */
    data class Insert(val index: Int, val tracks: List<Track>) : RoomAsk
    data class Start(val tracks: List<Track>, val index: Int) : RoomAsk
}

sealed interface RoomMessage {
    data class People(val host: Int, val open: Boolean, val people: List<RoomPerson>) : RoomMessage
    data class Welcome(val me: Int, val key: String, val time: Double, val code: String, val people: People, val now: RoomNow?, val queue: List<Track>, val by: List<Int?>) : RoomMessage
    data class Time(val id: Long, val time: Double) : RoomMessage
    /** [by]: who added each song of [queue], as a person's ID; null when nobody in particular did. */
    data class Now(val now: RoomNow, val queue: List<Track>?, val by: List<Int?> = emptyList()) : RoomMessage
    data class Ask(val by: Int, val ask: RoomAsk) : RoomMessage
    data class Closed(val reason: String) : RoomMessage
    data class Error(val code: String) : RoomMessage
}

/**
 * The messages of a room (server/account/src/rooms.mjs has the other side). What comes from one was written by a
 * stranger's app: only songs of YouTube's, pictures from its hosts and short, one-line texts get through, and a
 * message that isn't right in every part is no message at all.
 */
object RoomMessages {
    const val VERSION = 1
    /** A code's letters, and the longest name a room takes. */
    const val CODE = 6
    const val NAME = 40
    private const val SONGS = 100
    private const val ALPHABET = "2-9A-HJ-NP-Za-hj-np-z"
    private val codePattern = Regex("[$ALPHABET]{6}")
    private val linkPattern = Regex("(?:account\\.mystudioappweb\\.com|seaglass:/)/r/([$ALPHABET]{6})(?![A-Za-z0-9])")
    private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
    private val pageIdPattern = Regex("[A-Za-z0-9_-]{2,64}")
    private val unseen = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}\\s]+")
    private val pictureHosts = listOf("googleusercontent.com", "ggpht.com", "ytimg.com")

    /** The room's code in what was typed or pasted: the code itself, or a link to the room. */
    fun code(text: String): String? {
        val trimmed = text.trim()
        val code = if (codePattern.matches(trimmed)) trimmed else linkPattern.find(trimmed)?.groupValues?.get(1)
        return code?.uppercase()
    }

    fun isSong(track: Track) = videoIdPattern.matches(track.videoId)

    // MARK: Reading

    private class Unreadable : Exception()

    private fun no(): Nothing = throw Unreadable()

    fun read(text: String): RoomMessage? = try {
        if (text.startsWith("{")) message(JSONObject(text)) else null
    } catch (_: Exception) {
        null
    }

    private fun message(json: JSONObject): RoomMessage? = when (json.optString("type")) {
        "welcome" -> {
            val room = json.getJSONObject("room")
            val array = room.optJSONArray("queue")?.takeIf { it.length() > 0 }
            val queue = array?.let(::songs).orEmpty()
            val key = json.opt("key") as? String ?: no()
            val code = code(room.optString("code")) ?: no()
            RoomMessage.Welcome(json.getInt("you"), key, number(json, "time"), code, people(room), room.optJSONObject("now")?.let { now(it, queue.size) }, queue, array?.let(::whose).orEmpty())
        }
        "time" -> RoomMessage.Time(json.getLong("id"), number(json, "time"))
        "people" -> people(json)
        "now" -> {
            val array = json.optJSONArray("queue")
            val queue = array?.let(::songs)
            RoomMessage.Now(now(json, queue?.size ?: SONGS), queue, array?.let(::whose).orEmpty())
        }
        "ask" -> RoomMessage.Ask(json.getInt("by"), ask(json))
        "closed" -> RoomMessage.Closed(json.optString("reason"))
        "error" -> RoomMessage.Error(json.optString("code"))
        else -> null
    }

    private fun number(json: JSONObject, name: String): Double =
        (json.opt(name) as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: no()

    private fun whole(json: JSONObject, name: String, below: Int): Int =
        number(json, name).takeIf { it % 1 == 0.0 && it >= 0 && it < below }?.toInt() ?: no()

    private fun place(json: JSONObject): Double = number(json, "position").takeIf { it in 0.0..86_400.0 } ?: no()

    private fun videoId(json: JSONObject): String = (json.opt("videoId") as? String)?.takeIf(videoIdPattern::matches) ?: no()

    /** One line of text, tidied and cut. */
    fun line(value: Any?, limit: Int): String {
        val text = (value as? String)?.take(limit * 4)?.replace(unseen, " ")?.trim().orEmpty()
        return if (text.codePointCount(0, text.length) <= limit) text else text.substring(0, text.offsetByCodePoints(0, limit)).trim()
    }

    private fun picture(value: Any?): String? = (value as? String)?.takeIf { it.length <= 500 }?.takeIf {
        val address = runCatching { URI(it) }.getOrNull()
        val host = address?.host?.lowercase()
        address?.scheme == "https" && address.userInfo == null && address.port == -1 && host != null &&
            pictureHosts.any { known -> host == known || host.endsWith(".$known") }
    }

    private fun song(json: JSONObject): Track {
        val artists = json.optJSONArray("artists")
        return Track(
            videoId = videoId(json),
            title = line(json.opt("title"), 200),
            artists = (0 until minOf(artists?.length() ?: 0, 10)).map { line(artists?.opt(it), 200) }.filter { it.isNotEmpty() },
            album = line(json.opt("album"), 200).ifEmpty { null },
            duration = (json.opt("duration") as? Number)?.toDouble()?.takeIf { it > 0 && it < 86_400 },
            artworkUrl = picture(json.opt("artwork")),
            artistId = (json.opt("artistId") as? String)?.takeIf(pageIdPattern::matches),
            albumId = (json.opt("albumId") as? String)?.takeIf(pageIdPattern::matches),
        )
    }

    private fun songs(array: JSONArray): List<Track> {
        if (array.length() !in 1..SONGS) no()
        return (0 until array.length()).map { song(array.getJSONObject(it)) }
    }

    /** (Apart from the songs: it's the room's business, and not part of what a song is.) */
    private fun whose(array: JSONArray): List<Int?> = (0 until array.length()).map { at ->
        (array.getJSONObject(at).opt("by") as? Number)?.toDouble()?.takeIf { it % 1 == 0.0 && it > 0 && it < 1e9 }?.toInt()
    }

    private fun now(json: JSONObject, songs: Int) =
        RoomNow(whole(json, "index", songs), place(json), json.opt("playing") as? Boolean ?: no(), number(json, "at"))

    private fun people(json: JSONObject): RoomMessage.People {
        val people = json.getJSONArray("people")
        return RoomMessage.People(
            json.getInt("host"), json.opt("open") as? Boolean ?: no(),
            (0 until minOf(people.length(), 100)).map { people.getJSONObject(it) }.map { RoomPerson(it.getInt("id"), line(it.opt("name"), NAME), it.optBoolean("here"), it.opt("listens") != false) },
        )
    }

    private fun ask(json: JSONObject): RoomAsk = when (json.optString("do")) {
        "play" -> RoomAsk.Play
        "pause" -> RoomAsk.Pause
        "next" -> RoomAsk.Next
        "previous" -> RoomAsk.Previous
        "seek" -> RoomAsk.Seek(place(json))
        "jump" -> RoomAsk.Jump(whole(json, "index", SONGS), videoId(json))
        "remove" -> RoomAsk.Remove(whole(json, "index", SONGS), videoId(json))
        "move" -> RoomAsk.Move(whole(json, "from", SONGS), whole(json, "to", SONGS), videoId(json))
        "add" -> RoomAsk.Add(songs(json.getJSONArray("tracks")))
        "playNext" -> RoomAsk.PlayNext(songs(json.getJSONArray("tracks")))
        "start" -> songs(json.getJSONArray("tracks")).let { RoomAsk.Start(it, whole(json, "index", it.size)) }
        else -> no()
    }

    // MARK: Writing

    private fun of(type: String) = JSONObject().put("type", type)

    fun hello(name: String, key: String?, listens: Boolean = true): String =
        of("hello").put("v", VERSION).put("name", line(name, NAME)).apply {
            key?.let { put("key", it) }
            if (!listens) put("listens", false)
        }.toString()

    fun time(id: Long): String = of("time").put("id", id).toString()

    fun settings(open: Boolean): String = of("settings").put("open", open).toString()

    fun listens(listens: Boolean): String = of("listens").put("listens", listens).toString()

    fun leave(): String = of("leave").toString()

    fun close(): String = of("close").toString()

    fun now(now: RoomNow, queue: List<Track>?, by: List<Int?> = emptyList()): String = of("now")
        .put("index", now.index).put("position", Math.round(now.position.coerceIn(0.0, 86_400.0) * 1000) / 1000.0)
        .put("playing", now.playing).put("at", Math.round(now.at))
        .apply {
            queue?.let { songs ->
                put("queue", written(songs).also { array -> by.forEachIndexed { at, person -> if (person != null) array.optJSONObject(at)?.put("by", person) } })
            }
        }.toString()

    /** Null when there's nothing in it for the others (only the device's own files). */
    fun ask(ask: RoomAsk): String? {
        val json = of("ask")
        fun songs(name: String, tracks: List<Track>): String? =
            tracks.filter(::isSong).let { it.slice(RoomQueue.around(it, 0)) }.takeIf { it.isNotEmpty() }?.let { json.put("do", name).put("tracks", written(it)).toString() }
        return when (ask) {
            RoomAsk.Play -> json.put("do", "play").toString()
            RoomAsk.Pause -> json.put("do", "pause").toString()
            RoomAsk.Next -> json.put("do", "next").toString()
            RoomAsk.Previous -> json.put("do", "previous").toString()
            is RoomAsk.Seek -> json.put("do", "seek").put("position", ask.position.coerceIn(0.0, 86_400.0)).toString()
            is RoomAsk.Jump -> json.put("do", "jump").put("index", ask.index).put("videoId", ask.videoId).toString()
            is RoomAsk.Remove -> json.put("do", "remove").put("index", ask.index).put("videoId", ask.videoId).toString()
            is RoomAsk.Move -> json.put("do", "move").put("from", ask.from).put("to", ask.to).put("videoId", ask.videoId).toString()
            is RoomAsk.Add -> songs("add", ask.tracks)
            is RoomAsk.PlayNext -> songs("playNext", ask.tracks)
            is RoomAsk.Insert -> null
            is RoomAsk.Start -> {
                // The song to start from, or the first one after it that the others can have.
                val shared = ask.tracks.indices.filter { isSong(ask.tracks[it]) }
                if (shared.isEmpty()) return null
                val tracks = shared.map { ask.tracks[it] }
                val index = shared.indexOfFirst { it >= ask.index }.takeIf { it >= 0 } ?: 0
                val window = RoomQueue.around(tracks, index)
                json.put("do", "start").put("tracks", written(tracks.slice(window))).put("index", index - window.first).toString()
            }
        }
    }

    private fun written(tracks: List<Track>) = JSONArray().apply { tracks.forEach { put(written(it)) } }

    /** Texts cut a little more than the service does, so that a hundred songs fit in a message. */
    fun written(track: Track): JSONObject = track.copy(
        title = line(track.title, 120),
        artists = track.artists.take(6).map { line(it, 80) },
        album = track.album?.let { line(it, 120) },
        artworkUrl = track.artworkUrl?.takeIf { it.length <= 300 },
        // (A room doesn't say what an episode is, as on the iPhone.)
        podcastId = null,
    ).toJson()
}

/** The part of a long queue that a room gets: mostly what comes next, as many songs as a message takes. */
object RoomQueue {
    private const val SONGS = 100
    private const val BYTES = 58_000

    fun around(tracks: List<Track>, index: Int): IntRange {
        if (tracks.isEmpty()) return IntRange.EMPTY
        val at = index.coerceIn(tracks.indices)
        var first = at
        var last = at
        var bytes = size(tracks[at])
        while (last - first + 1 < SONGS) {
            // Four after for each one before, and all of one side once the other has run out.
            val before = first > 0 && (last == tracks.lastIndex || (last - at) >= 4 * (at - first + 1))
            val next = if (before) first - 1 else if (last < tracks.lastIndex) last + 1 else break
            bytes += size(tracks[next])
            if (bytes > BYTES) break
            if (before) first = next else last = next
        }
        return first..last
    }

    /** (With room for who added it.) */
    private fun size(track: Track) = RoomMessages.written(track).toString().toByteArray().size + 16

    /**
     * Who added each song of a queue that was [before] with [by] and is [now]: a song that was there keeps its person (alike
     * ones in their order), one of [asked] is who asked's, and is taken from there. Any other is nobody's in particular: the
     * holder's player adds songs by itself too, when the queue is about to end.
     */
    fun whose(before: List<Track>, by: List<Int?>, now: List<Track>, asked: MutableList<Pair<String, Int>>): List<Int?> {
        val whose = arrayOfNulls<Int>(now.size)
        // What didn't move, at the beginning and at the end; between them, song by song.
        val shorter = minOf(before.size, now.size)
        var first = 0
        while (first < shorter && before[first].videoId == now[first].videoId) whose[first] = by.getOrNull(first++)
        var last = 0
        while (last < shorter - first && before[before.lastIndex - last].videoId == now[now.lastIndex - last].videoId) {
            whose[now.lastIndex - last] = by.getOrNull(before.lastIndex - last)
            last++
        }
        val left = HashMap<String, ArrayDeque<Int?>>()
        for (at in first until before.size - last) left.getOrPut(before[at].videoId) { ArrayDeque() }.addLast(by.getOrNull(at))
        for (at in first until now.size - last) {
            val known = left[now[at].videoId]?.takeIf { it.isNotEmpty() }
            val found = if (known == null) asked.indexOfFirst { it.first == now[at].videoId } else -1
            whose[at] = if (known != null) known.removeFirst() else if (found >= 0) asked.removeAt(found).second else null
        }
        return whose.toList()
    }
}
