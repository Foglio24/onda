package com.onda.seaglass.data

import com.onda.seaglass.core.J
import com.onda.seaglass.core.jsonOf
import com.onda.seaglass.model.Track
import org.json.JSONObject
import kotlin.math.roundToInt

/** A podcast on YouTube Music, opened from its "MPSP…" page. The iPhone's (Podcast.swift); this file is the same on Android and Windows. */
data class PodcastShow(
    /** The page's browse ID ("MPSP" and the show's playlist ID). */
    val id: String,
    val title: String,
    val author: String = "",
    val artworkUrl: String? = null,
) {
    fun toJson(): JSONObject = jsonOf("id" to id, "title" to title, "author" to author, "artwork" to artworkUrl)

    companion object {
        fun of(json: JSONObject?): PodcastShow? {
            val id = json.text("id") ?: return null
            return PodcastShow(id, json.text("title").orEmpty(), json.text("author").orEmpty(), json.text("artwork"))
        }
    }
}

/** An episode, as the podcast's page or a search lists it. */
data class PodcastEpisode(
    val videoId: String,
    val title: String,
    val showTitle: String,
    val showId: String? = null,
    /** As YouTube Music writes it: "3 gg fa", "22 ott", "16 giu 2025". */
    val date: String? = null,
    /** Seconds, rounded to the minute ("34 min"): for the lists only. */
    val listedLength: Double? = null,
    /** The episode's description, where the chapters are. */
    val notes: String? = null,
    /** The episode's own picture (wide, a frame of the video) and the show's square cover, when known. */
    val artworkUrl: String? = null,
    val showArtworkUrl: String? = null,
) {
    /** What the player plays: the show as the album, its square cover rather than the episode's frame. */
    val track: Track
        get() = Track(videoId, title, listOf(showTitle), showTitle, artworkUrl = showArtworkUrl ?: artworkUrl, podcastId = showId.orEmpty())

    val chapters: List<PodcastChapter> get() = PodcastChapter.chapters(notes.orEmpty())

    fun toJson(): JSONObject = jsonOf(
        "videoId" to videoId, "title" to title, "show" to showTitle, "showId" to showId, "date" to date, "length" to listedLength,
        "notes" to notes, "artwork" to artworkUrl, "showArtwork" to showArtworkUrl,
    )

    companion object {
        fun of(json: JSONObject?): PodcastEpisode? {
            val videoId = json.text("videoId") ?: return null
            return PodcastEpisode(
                videoId, json.text("title").orEmpty(), json.text("show").orEmpty(), json.text("showId"), json.text("date"),
                json?.optDouble("length")?.takeIf { it.isFinite() }, json.text("notes"), json.text("artwork"), json.text("showArtwork"),
            )
        }

        /** An episode known only as the player's song (a queue saved before, a download). */
        fun of(track: Track): PodcastEpisode? {
            val show = track.podcastId ?: return null
            return PodcastEpisode(track.videoId, track.title, track.album ?: track.artist, show.ifEmpty { null }, artworkUrl = track.artworkUrl)
        }
    }
}

private fun JSONObject?.text(key: String): String? = this?.optString(key)?.takeIf { it.isNotEmpty() }

/** A chapter of an episode, from the timestamps in its description ("00:00 Intro", "1:02:03 – Q&A"). */
data class PodcastChapter(val time: Double, val title: String) {
    companion object {
        /**
         * The description's chapters, when it lists at least three in order from the start; nothing otherwise (a single
         * timestamp in the text is a reference, not a chapter list).
         */
        fun chapters(notes: String): List<PodcastChapter> {
            val found = mutableListOf<PodcastChapter>()
            for (line in notes.lineSequence()) {
                val chapter = chapter(line.trim()) ?: continue
                // Timestamps that go back start another list (sponsors, a second part): the first one counts.
                if (found.isNotEmpty() && chapter.time <= found.last().time) break
                found += chapter
            }
            return if (found.size >= 3 && found.first().time <= 60) found else emptyList()
        }

        private val leading = Regex("""^[\[(]?((?:\d{1,2}:)?\d{1,2}:\d{2})[\])]?""")
        private val trailing = Regex("""[\[(]?((?:\d{1,2}:)?\d{1,2}:\d{2})[\])]?$""")
        private const val SEPARATORS = "-–—:|•·"

        /** "00:00 Intro", "[1:02:03] Intro", "(12:30) - Intro", "Intro - 12:30". */
        private fun chapter(line: String): PodcastChapter? {
            for (pattern in listOf(leading, trailing)) {
                val match = pattern.find(line) ?: continue
                val time = seconds(match.groupValues[1]) ?: continue
                val title = line.removeRange(match.range).trim { it in SEPARATORS || it.isWhitespace() }
                return if (title.isEmpty()) null else PodcastChapter(time, title)
            }
            return null
        }

        /** "1:02:03" or "02:03". */
        fun seconds(stamp: String): Double? {
            val parts = stamp.split(":").mapNotNull { it.toIntOrNull() }
            if (parts.size !in 2..3 || parts.drop(1).any { it >= 60 }) return null
            return parts.fold(0) { total, part -> total * 60 + part }.toDouble()
        }

        /** The chapter playing at [position] seconds: the last one begun. */
        fun at(position: Double, chapters: List<PodcastChapter>): Int = chapters.indexOfLast { it.time <= position + 0.5 }
    }
}

/** A podcast's page: what it is about and its episodes, newest first, a page at a time. */
data class PodcastPage(
    val show: PodcastShow,
    val about: String?,
    val episodes: List<PodcastEpisode>,
    /** Asks for the next (older) episodes; null after the last. */
    val continuation: String?,
)

/** A row of podcasts YouTube Music suggests ("Podcast per iniziare"). */
data class PodcastShelf(val title: String, val shows: List<PodcastShow>)

/**
 * YouTube Music's podcasts, as a visitor without an account sees them: the shows of the Home's "Podcast" filter, search, and
 * each show's page with its episodes (the iPhone's InnerTube+Podcasts.swift).
 */
object Podcasts {
    /** The Home's "Podcast" chip. */
    private const val CHIP = "ggNCSgQIDBADSgQICRABSgQICBABSgQIDhABSgQIBxABSgQIBBABSgQIAxAB"
    private const val SHOWS_FILTER = "EgWKAQJQAWoIEBEQEBAEEBU="
    private const val EPISODES_FILTER = "EgWKAQJIAWoIEBEQEBAEEBU="

    suspend fun shelves(): List<PodcastShelf> = parseShelves(InnerTube.post("browse", jsonOf("browseId" to "FEmusic_home", "params" to CHIP)))

    suspend fun searchShows(query: String): List<PodcastShow> =
        parseShows(InnerTube.post("search", jsonOf("query" to query, "params" to SHOWS_FILTER)))

    suspend fun searchEpisodes(query: String): List<PodcastEpisode> =
        parseEpisodes(InnerTube.post("search", jsonOf("query" to query, "params" to EPISODES_FILTER)))

    /** A podcast's page: its header and its first episodes (newest first). */
    suspend fun page(id: String): PodcastPage = parsePage(id, InnerTube.post("browse", jsonOf("browseId" to id))) ?: throw NotFoundException()

    /** The podcast's page with its next (older) episodes. */
    suspend fun more(page: PodcastPage): PodcastPage {
        val token = page.continuation ?: return page
        val (episodes, next) = parseMore(page.show, InnerTube.post("browse", jsonOf("continuation" to token)))
        val known = page.episodes.mapTo(HashSet()) { it.videoId }
        return page.copy(episodes = page.episodes + episodes.filter { known.add(it.videoId) }, continuation = next.takeIf { it != token })
    }

    // MARK: Parsing

    fun parseShelves(json: JSONObject): List<PodcastShelf> {
        val seen = HashSet<String>()
        return J.findAll("musicCarouselShelfRenderer", json.opt("contents")).mapNotNull { shelf ->
            val shows = J.objects(shelf, "contents").mapNotNull { J.obj(it, "musicTwoRowItemRenderer") }.mapNotNull(::card).filter { seen.add(it.id) }
            val title = J.text(J.value(shelf, "header", "musicCarouselShelfBasicHeaderRenderer", "title")).orEmpty()
            if (shows.isEmpty()) null else PodcastShelf(title, shows)
        }
    }

    fun parseShows(json: JSONObject): List<PodcastShow> =
        J.findAll("musicResponsiveListItemRenderer", json.opt("contents")).mapNotNull(::showRow).distinctBy { it.id }

    fun parseEpisodes(json: JSONObject): List<PodcastEpisode> =
        J.findAll("musicResponsiveListItemRenderer", json.opt("contents")).mapNotNull(::episodeRow).distinctBy { it.videoId }

    fun parsePage(id: String, json: JSONObject): PodcastPage? {
        val header = J.first("musicResponsiveHeaderRenderer", json.opt("contents")) ?: return null
        val title = J.text(header.opt("title")) ?: return null
        // The page's own description has the biggest cover (544 pixels, the header's 226).
        val artwork = InnerTube.lastThumbnail(J.value(json, "microformat", "microformatDataRenderer", "thumbnail", "thumbnails"))
            ?: thumbnail(header, "thumbnail")
        val show = PodcastShow(id, title, J.text(header.opt("straplineTextOne")).orEmpty(), artwork)
        val about = J.text(J.value(J.first("musicDescriptionShelfRenderer", header), "description"))
        val shelf = J.first("musicShelfRenderer", json.opt("contents"))
        return PodcastPage(show, about, episodes(J.objects(shelf, "contents"), show).distinctBy { it.videoId }, nextToken(shelf))
    }

    fun parseMore(show: PodcastShow, json: JSONObject): Pair<List<PodcastEpisode>, String?> {
        val shelf = J.obj(json, "continuationContents", "musicShelfContinuation")
        if (shelf != null) return episodes(J.objects(shelf, "contents"), show) to nextToken(shelf)
        // The newer form of continuations.
        val items = J.objects(J.first("appendContinuationItemsAction", json), "continuationItems")
        val next = items.firstNotNullOfOrNull { J.string(it, "continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token") }
        return episodes(items, show) to next
    }

    private fun nextToken(shelf: JSONObject?) = J.string(shelf, "continuations", 0, "nextContinuationData", "continuation")

    private fun thumbnail(item: JSONObject, key: String) =
        InnerTube.lastThumbnail(J.value(item, key, "musicThumbnailRenderer", "thumbnail", "thumbnails"))

    private fun showId(node: JSONObject) = J.string(node, "navigationEndpoint", "browseEndpoint", "browseId")?.takeIf { it.startsWith("MPSP") }

    private fun card(item: JSONObject): PodcastShow? {
        return PodcastShow(showId(item) ?: return null, J.text(item.opt("title")) ?: return null, J.text(item.opt("subtitle")).orEmpty(), thumbnail(item, "thumbnailRenderer"))
    }

    private fun columns(row: JSONObject) = J.objects(row, "flexColumns").mapNotNull { J.obj(it, "musicResponsiveListItemFlexColumnRenderer") }

    /** A search row of the podcasts filter: the show's title, then who makes it. */
    private fun showRow(row: JSONObject): PodcastShow? {
        val id = showId(row) ?: return null
        val columns = columns(row)
        val title = J.text(J.value(columns.firstOrNull(), "text")) ?: return null
        val byline = columns.drop(1).mapNotNull { J.text(J.value(it, "text")) }.joinToString(" • ").split(" • ")
        return PodcastShow(id, title, byline.last(), thumbnail(row, "thumbnail"))
    }

    /** A search row of the episodes filter: the title, then "16 giu 2025 • Show". */
    private fun episodeRow(row: JSONObject): PodcastEpisode? {
        val videoId = J.string(J.first("watchEndpoint", row), "videoId") ?: return null
        val columns = columns(row)
        val title = J.text(J.value(columns.firstOrNull(), "text")) ?: return null
        val runs = J.objects(columns.getOrNull(1), "text", "runs")
        val show = runs.lastOrNull { showId(it) != null }
        val parts = runs.mapNotNull { J.string(it, "text") }.joinToString("").split(" • ").map(String::trim).filter(String::isNotEmpty)
        return PodcastEpisode(
            videoId, title, show?.let { J.string(it, "text") } ?: parts.lastOrNull().orEmpty(), show?.let(::showId),
            date = parts.firstOrNull()?.takeIf { parts.size > 1 }, artworkUrl = thumbnail(row, "thumbnail"),
        )
    }

    private fun episodes(items: List<JSONObject>, show: PodcastShow) =
        items.mapNotNull { J.obj(it, "musicMultiRowListItemRenderer") }.mapNotNull { episode(it, show) }

    /** An episode of a podcast's page: "85K visualizzazioni • 3 gg fa", its length to the minute and its description. */
    private fun episode(row: JSONObject, show: PodcastShow): PodcastEpisode? {
        val videoId = J.string(row, "onTap", "watchEndpoint", "videoId") ?: J.string(J.first("watchEndpoint", row), "videoId") ?: return null
        val title = J.text(row.opt("title")) ?: return null
        val parts = J.text(row.opt("subtitle")).orEmpty().split("•").map(String::trim).filter(String::isNotEmpty)
        val length = J.text(J.value(row, "playbackProgress", "musicPlaybackProgressRenderer", "durationText"))?.let(::listedLength)
        return PodcastEpisode(
            videoId, title, show.title, show.id, parts.lastOrNull(), length, J.text(row.opt("description")), thumbnail(row, "thumbnail"), show.artworkUrl,
        )
    }

    /** "34 min", "1 h 5 min": how long an episode is, or how much of it is left. */
    fun lengthText(seconds: Double): String {
        val minutes = (seconds / 60).roundToInt().coerceAtLeast(1)
        return if (minutes < 60) "$minutes min" else listOfNotNull("${minutes / 60} h", (minutes % 60).takeIf { it > 0 }?.let { "$it min" }).joinToString(" ")
    }

    private val lengthPart = Regex("""(\d+)\s*([^\d\s•]+)""")

    /** "34 min", "2 h 43 min", "1 hr 5 min", "45 sec" (to the minute or so). */
    fun listedLength(text: String): Double? {
        var total = 0.0
        var found = false
        for (match in lengthPart.findAll(text)) {
            val value = match.groupValues[1].toDoubleOrNull() ?: continue
            val unit = match.groupValues[2].lowercase()
            total += value * when {
                unit.startsWith("h") || unit.startsWith("or") || unit.startsWith("st") -> 3600
                unit.startsWith("m") -> 60
                unit.startsWith("s") -> 1
                else -> continue
            }
            found = true
        }
        return total.takeIf { found }
    }
}
