package com.onda.seaglass.data

import com.onda.seaglass.audio.isLocal
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** A word of a line and when it's sung; [text] keeps the space after it. */
data class LyricWord(val time: Double, val text: String)

data class LyricLine(val index: Int, val time: Double, val text: String, val words: List<LyricWord> = emptyList()) {
    /** How many characters of [text] have been sung at [time]: all of them without word timing. */
    fun sungLength(time: Double): Int =
        if (words.isEmpty()) text.length else words.sumOf { if (it.time <= time) it.text.length else 0 }.coerceAtMost(text.length)
}

sealed interface LyricsState {
    data object Loading : LyricsState
    data object Unavailable : LyricsState
    data class Synced(val lines: List<LyricLine>) : LyricsState
    data class Plain(val text: String) : LyricsState
}

/** How closely lyrics follow the voice. */
enum class LyricsTiming {
    WORDS, LINES, NONE;

    val title: String
        get() = when (this) {
            WORDS -> tr("Parola per parola")
            LINES -> tr("Riga per riga")
            NONE -> tr("Solo testo")
        }
}

/** "Fonte dei testi" (Impostazioni › Testi): where lyrics come from. */
enum class LyricsSource(val key: String) {
    /** LRCLIB, then YouTube Music when LRCLIB has nothing. */
    AUTO("auto"),
    LRCLIB("lrclib"),
    YOUTUBE("youtube");

    val title: String
        get() = when (this) {
            AUTO -> tr("Automatica")
            // Names, the same in every language.
            LRCLIB -> "LRCLIB"
            YOUTUBE -> "YouTube Music"
        }

    companion object {
        fun of(key: String): LyricsSource = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

/** One of the lyrics found for a song, to pick from in "Fonte del testo". */
data class LyricsVersion(
    /** "lrclib:<record>", "youtube" or [OWN]: what is remembered when the user picks it. */
    val id: String,
    val source: LyricsSource,
    val timing: LyricsTiming,
    val state: LyricsState,
    /** The length of the recording they were written for, in seconds. */
    val duration: Double? = null,
) {
    val title: String get() = if (id == OWN) tr("Il tuo testo") else source.title

    companion object {
        /** The id of the user's own (see [LyricsEditing]). */
        const val OWN = "own"

        /** The user's own words. */
        fun written(state: LyricsState): LyricsVersion {
            val lines = (state as? LyricsState.Synced)?.lines
            val timing = if (lines == null) LyricsTiming.NONE else if (lines.any { it.words.isNotEmpty() }) LyricsTiming.WORDS else LyricsTiming.LINES
            return LyricsVersion(OWN, LyricsSource.AUTO, timing, state)
        }
    }
}

/**
 * Lyrics from LRCLIB (https://lrclib.net), a free and open lyrics database, and from the song's own
 * lyrics tab on YouTube Music, as on the iPhone. The ones timed word by word come first, then line by
 * line, as long as they were written for a recording of the same length.
 */
object Lyrics {
    /** The lyrics kept with the downloads; null in the tests. */
    var saved: SavedLyrics? = null

    /** The lyrics the user wrote or corrected: kept until the user deletes them, whatever happens to the downloads. */
    var written: SavedLyrics? = null

    /** The most versions "Fonte del testo" offers from LRCLIB. */
    private const val MOST_VERSIONS = 8
    /** Lyrics written for a recording this much longer or shorter (seconds) are another edit's. */
    private const val SAME_LENGTH = 4.0

    suspend fun lyrics(track: Track): LyricsState {
        // Talk has none: a search by its title could only find some song's.
        if (track.isPodcastEpisode) return LyricsState.Unavailable
        // The user's own come first, unless another version was picked after them.
        if ((Prefs.lyricsChoice(track.videoId) ?: LyricsVersion.OWN) == LyricsVersion.OWN) withContext(Dispatchers.IO) { own(track) }?.let { return it.state }
        val kept = withContext(Dispatchers.IO) { saved?.load(track.videoId) }
        // Kept plain text can still find timed lyrics added later; the timed ones play from this computer.
        if (kept is LyricsState.Synced) return kept
        val found = find(track)
        if (found is LyricsState.Unavailable) return kept ?: found
        keep(track, found)
        return found
    }

    private suspend fun find(track: Track): LyricsState {
        chosen(track)?.let { return it.state }
        val source = LyricsSource.of(Prefs.lyricsSource.value)
        val fromLrclib = if (source == LyricsSource.YOUTUBE) null else best(track)
        if (fromLrclib != null) return fromLrclib.state
        val fromYouTube = if (source == LyricsSource.LRCLIB) null else youTube(track)
        return fromYouTube?.state ?: LyricsState.Unavailable
    }

    /** Keeps [state] with the song when it's downloaded ("Scarica anche i testi"). */
    private fun keep(track: Track, state: LyricsState) {
        val saved = saved ?: return
        if (Prefs.saveLyrics.value && Downloads.isComplete(track.videoId)) saved.save(track.videoId, state)
    }

    // MARK: Versions

    /** Every version of the song's lyrics, the best first. */
    suspend fun versions(track: Track): List<LyricsVersion> =
        listOfNotNull(withContext(Dispatchers.IO) { own(track) }) + ranked(records(track, all = true), track.duration) + listOfNotNull(youTube(track))

    /** The version the user wrote. */
    fun own(track: Track): LyricsVersion? = written?.load(track.videoId)?.let(LyricsVersion::written)

    /** Keeps [state] as the user's own lyrics of the song, and uses them; null: deletes them, and Seaglass chooses again. */
    fun write(track: Track, state: LyricsState?) {
        if (state != null) written?.save(track.videoId, state) else written?.remove(track.videoId)
        choose(track, state?.let(LyricsVersion::written))
    }

    /** The version picked for this song, when there is one and it still exists. */
    private suspend fun chosen(track: Track): LyricsVersion? {
        val id = Prefs.lyricsChoice(track.videoId) ?: return null
        if (id == LyricsSource.YOUTUBE.key) return youTube(track)
        val record = id.substringAfter("lrclib:", "").toLongOrNull() ?: return null
        val json = runCatching { fetch("get/$record", emptyMap())?.let(::JSONObject) }.getOrNull() ?: return null
        return ranked(JSONArray().put(json), track.duration).firstOrNull()
    }

    /** Uses [version] for this song from now on (null: Seaglass chooses again). */
    fun choose(track: Track, version: LyricsVersion?) {
        Prefs.setLyricsChoice(track.videoId, version?.id)
        saved?.remove(track.videoId)
        version?.let { keep(track, it.state) }
    }

    private suspend fun best(track: Track): LyricsVersion? = ranked(records(track, all = false), track.duration).firstOrNull()

    private suspend fun youTube(track: Track): LyricsVersion? {
        // The computer's own songs aren't on YouTube.
        if (track.isLocal) return null
        val text = runCatching { InnerTube.lyrics(track.videoId) }.getOrNull() ?: return null
        return LyricsVersion(LyricsSource.YOUTUBE.key, LyricsSource.YOUTUBE, LyricsTiming.NONE, LyricsState.Plain(text), track.duration)
    }

    // MARK: LRCLIB

    /** LRCLIB's records of the song: the exact match and, unless it's timed word by word, what a search finds. */
    private suspend fun records(track: Track, all: Boolean): JSONArray {
        val records = JSONArray()
        // The exact-match endpoint needs album and duration.
        if (track.album != null && track.duration != null) {
            val exact = runCatching {
                fetch(
                    "get",
                    mapOf(
                        "artist_name" to track.primaryArtist,
                        "track_name" to track.title,
                        "album_name" to track.album,
                        "duration" to Math.round(track.duration).toString(),
                    ),
                )?.let(::JSONObject)
            }.getOrNull()
            if (exact != null) records.put(exact)
            if (!all && exact != null && ranked(records, track.duration).firstOrNull()?.timing == LyricsTiming.WORDS) return records
        }
        val found = runCatching {
            fetch("search", mapOf("artist_name" to track.primaryArtist, "track_name" to cleanTitle(track.title)))?.let(::JSONArray)
        }.getOrNull()
        if (found != null) for (i in 0 until found.length()) found.optJSONObject(i)?.let(records::put)
        return records
    }

    /** The lyrics in LRCLIB's [records], each once, the best for a song of [duration] seconds first. */
    fun ranked(records: JSONArray, duration: Double?): List<LyricsVersion> {
        val seen = HashSet<Any>()
        return (0 until records.length()).mapNotNull { records.optJSONObject(it)?.let(::version) }
            .sortedBy { rank(it, duration) }
            .filter { seen.add(it.state) }
            .take(MOST_VERSIONS)
    }

    private fun version(json: JSONObject): LyricsVersion? {
        fun text(key: String) = if (json.isNull(key)) null else json.optString(key).takeIf { it.isNotBlank() }
        val id = "lrclib:${json.optLong("id")}"
        val length = json.optDouble("duration").takeIf { it.isFinite() }
        fun version(timing: LyricsTiming, state: LyricsState) = LyricsVersion(id, LyricsSource.LRCLIB, timing, state, length)
        if (json.optBoolean("instrumental")) return version(LyricsTiming.NONE, LyricsState.Plain(tr("♪ Brano strumentale")))
        val file = text("lyricsfile")?.let(::parseLyricsFile).orEmpty()
        val spoken = file.count { it.text.isNotEmpty() }
        if (spoken > 0 && file.count { it.words.isNotEmpty() } * 2 >= spoken) return version(LyricsTiming.WORDS, LyricsState.Synced(file))
        val lines = text("syncedLyrics")?.let(::parseLrc).orEmpty().ifEmpty { file }
        if (lines.isNotEmpty()) {
            val timing = if (lines.any { it.words.isNotEmpty() }) LyricsTiming.WORDS else LyricsTiming.LINES
            return version(timing, LyricsState.Synced(lines))
        }
        return text("plainLyrics")?.let { version(LyricsTiming.NONE, LyricsState.Plain(it.trimEnd())) }
    }

    /**
     * Lower is better: timed for a recording of this length (word by word before line by line), then timed
     * for another edit, then plain text; the closest length first among equals.
     */
    private fun rank(version: LyricsVersion, duration: Double?): Double {
        val off = if (version.duration != null && duration != null) abs(version.duration - duration) else 30.0
        return off + when (version.timing) {
            LyricsTiming.WORDS -> if (off > SAME_LENGTH) 100.0 else 0.0
            LyricsTiming.LINES -> if (off > SAME_LENGTH) 110.0 else 10.0
            LyricsTiming.NONE -> 100_000.0
        }
    }

    private suspend fun fetch(path: String, query: Map<String, String>): String? {
        val url = "https://lrclib.net/api/$path".toHttpUrl().newBuilder().apply {
            query.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        val request = Request.Builder().url(url).header("User-Agent", "Seaglass/1.0 (personal Android build)").build()
        return Http.send(request) { if (it.code == 200) it.body.string() else null }
    }

    /** "Song (feat. X) [Remastered]" -> "Song", which LRCLIB matches more reliably. */
    private fun cleanTitle(title: String): String =
        title.replace(Regex("""\s*[(\[][^)\]]*[)\]]"""), "").trim().ifEmpty { title }

    // MARK: Parsing

    private val lineStamp = Regex("""\[(\d+):(\d+(?:[.:]\d+)?)]""")
    private val wordStamp = Regex("""<(\d+):(\d+(?:[.:]\d+)?)>""")

    private fun seconds(stamp: MatchResult): Double {
        val minutes = stamp.groupValues[1].toDoubleOrNull() ?: 0.0
        val seconds = stamp.groupValues[2].replace(':', '.').toDoubleOrNull() ?: 0.0
        return Math.round((minutes * 60 + seconds) * 1000) / 1000.0
    }

    /** Parses "[mm:ss.xx] text" lines; a line may carry several timestamps, and its words their own ("<mm:ss.xx>word"). */
    fun parseLrc(lrc: String): List<LyricLine> {
        val timed = mutableListOf<LyricLine>()
        for (line in lrc.lines()) {
            val stamps = lineStamp.findAll(line).toList()
            val last = stamps.lastOrNull() ?: continue
            val text = line.substring(last.range.last + 1)
            val marks = wordStamp.findAll(text).toList()
            val words = marks.mapIndexed { i, mark ->
                LyricWord(seconds(mark), text.substring(mark.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: text.length))
            }
            // Several times for one line (a chorus): its words are timed for one of them only.
            timed += stamps.map { line(seconds(it), text.replace(wordStamp, ""), if (stamps.size == 1) words else emptyList()) }
        }
        return numbered(timed)
    }

    /** A line with its text trimmed, and its words when they add up to it. */
    private fun line(time: Double, text: String, words: List<LyricWord>): LyricLine {
        val spoken = words.filter { it.text.isNotEmpty() }.toMutableList()
        if (spoken.isNotEmpty()) {
            spoken[0] = spoken[0].let { it.copy(text = it.text.trimStart()) }
            spoken[spoken.lastIndex] = spoken.last().let { it.copy(text = it.text.trimEnd()) }
        }
        val trimmed = text.trim()
        return LyricLine(0, time, trimmed, if (spoken.joinToString("") { it.text } == trimmed) spoken else emptyList())
    }

    private fun numbered(lines: List<LyricLine>) = lines.sortedBy { it.time }.mapIndexed { index, line -> line.copy(index = index) }

    /**
     * The lines of LRCLIB's `lyricsfile`, a small YAML document: under `lines:`, each line's text and
     * `start_ms`, with its `words:` when timed one by one. Only that part is read, loosely: what doesn't
     * read is skipped.
     */
    fun parseLyricsFile(source: String): List<LyricLine> {
        class Entry(var text: String? = null, var start: Double? = null, val words: MutableList<Entry> = mutableListOf())
        val entries = mutableListOf<Entry>()
        val rows = source.lines()
        var at = rows.indexOfFirst { it.trimEnd() == "lines:" }
        if (at < 0) return emptyList()
        var indent = -1
        var entry: Entry? = null
        while (++at < rows.size) {
            val row = rows[at]
            if (row.isBlank()) continue
            // The next key of the document ends the lines.
            if (!row.startsWith(" ") && !row.startsWith("-")) break
            var body = row.trimStart()
            val depth = row.length - body.length
            if (body.startsWith("- ")) {
                if (indent < 0) indent = depth
                entry = Entry().also { if (depth <= indent) entries += it else entries.lastOrNull()?.words?.add(it) }
                body = body.drop(2).trimStart()
            }
            val key = body.substringBefore(':')
            val value = body.substringAfter(':', "").trim()
            when (key) {
                "start_ms" -> entry?.start = value.toDoubleOrNull()?.let { it / 1000 }
                "text" -> entry?.text = if (value.startsWith("|") || value.startsWith(">")) {
                    // A text on lines of its own, further in than its key.
                    val block = rows.drop(at + 1).takeWhile { it.isBlank() || it.length - it.trimStart().length > depth }
                    at += block.size
                    block.joinToString(" ") { it.trim() }.trim()
                } else {
                    yamlText(value)
                }
            }
        }
        return numbered(
            entries.mapNotNull { found ->
                line(
                    found.start ?: return@mapNotNull null, found.text ?: return@mapNotNull null,
                    found.words.mapNotNull { word -> LyricWord(word.start ?: return@mapNotNull null, word.text ?: return@mapNotNull null) },
                )
            },
        )
    }

    /** A YAML scalar: plain, 'quoted' or "quoted" (null when its quote isn't closed). */
    private fun yamlText(value: String): String? = when {
        value.startsWith("'") -> if (value.length > 1 && value.endsWith("'")) value.substring(1, value.length - 1).replace("''", "'") else null
        value.startsWith("\"") -> if (value.length > 1 && value.endsWith("\"")) unescaped(value.substring(1, value.length - 1)) else null
        value == "~" || value == "null" -> ""
        else -> value
    }

    private fun unescaped(text: String): String = buildString {
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c != '\\' || i >= text.length) { append(c); continue }
            when (val escape = text[i++]) {
                'n', 't', 'r' -> append(' ')
                'x', 'u' -> {
                    val digits = if (escape == 'x') 2 else 4
                    text.substring(i, minOf(i + digits, text.length)).toIntOrNull(16)?.let { append(it.toChar()) }
                    i += digits
                }
                else -> append(escape)
            }
        }
    }
}
