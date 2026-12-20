package com.onda.seaglass.data

import com.onda.seaglass.core.Http
import com.onda.seaglass.core.J
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.jsonOf
import com.onda.seaglass.core.tr
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * A song's general data for "Informazioni sul brano", as the iPhone app reads it (SongDetails.swift): what
 * YouTube knows about the video (from the player data of YouTube's iOS client, as on the iPhone: it includes
 * the loudness) and, for songs of YouTube Music's catalogue, what the label sent with it, which YouTube writes
 * in the description ("Provided to YouTube by …", the album, ℗, "Released on: …", credits). Anything
 * missing is left out; a response that can't be read gives empty details, never a crash.
 */
data class SongDetails(
    val views: Long? = null,
    /** Seconds. */
    val length: Double? = null,
    /** Who delivered the song to YouTube, usually the label or distributor. */
    val label: String? = null,
    /** "℗ 2001 Daft Life Ltd. …" */
    val copyright: String? = null,
    val album: String? = null,
    val releaseDate: LocalDate? = null,
    /** When the video was put on YouTube. */
    val published: LocalDate? = null,
    /** As YouTube writes the roles ("Composer"), in its order; see [roleTitle] for the shown name. */
    val credits: List<Pair<String, List<String>>> = emptyList(),
    /** The text of videos without catalogue data (official videos, uploads). */
    val description: String? = null,
    /** Decibels above YouTube's reference level (-14 LUFS). */
    val loudness: Double? = null,
) {
    /** Someone who made the song, with everything they did on it (in the app's language). */
    data class Person(val name: String, val roles: List<String>)

    /**
     * Everyone in the credits once, as the iPhone's player cards list them: the song's [artists] first as
     * "Artista principale", then the credits in YouTube's order, each name with all of its roles.
     */
    fun people(artists: List<String>): List<Person> {
        val people = mutableListOf<Person>()
        fun add(name: String, roles: List<String>) {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return
            val index = people.indexOfFirst { it.name.equals(trimmed, ignoreCase = true) }
            if (index < 0) {
                people += Person(trimmed, roles.distinct())
            } else {
                people[index] = people[index].copy(roles = (people[index].roles + roles).distinct())
            }
        }
        val main = tr("Artista principale")
        artists.forEach { add(it, listOf(main)) }
        credits.forEach { (role, names) -> names.forEach { add(it, roleTitles(role)) } }
        return people
    }

    companion object {
        private const val ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        private const val VERSION = "20.10.4"
        private const val PROVIDED = "Provided to YouTube by "
        private const val RELEASED = "Released on:"

        suspend fun load(videoId: String): SongDetails {
            val body = jsonOf(
                "videoId" to videoId,
                "contentCheckOk" to true,
                "racyCheckOk" to true,
                "context" to jsonOf(
                    "client" to jsonOf(
                        "clientName" to "IOS", "clientVersion" to VERSION, "deviceMake" to "Apple", "deviceModel" to "iPhone16,2",
                        "osName" to "iPhone", "osVersion" to "18.3.2.22D82", "hl" to L10n.locale.language.ifEmpty { "en" },
                    ),
                ),
            )
            val request = Request.Builder().url(ENDPOINT)
                .header("User-Agent", "com.google.ios.youtube/$VERSION (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)")
                .header("X-YouTube-Client-Name", "5")
                .header("X-YouTube-Client-Version", VERSION)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            return parse(JSONObject(Http.text(request)))
        }

        fun parse(json: JSONObject): SongDetails {
            val read = read(J.string(json, "videoDetails", "shortDescription").orEmpty())
            return read.copy(
                views = J.string(json, "videoDetails", "viewCount")?.toLongOrNull(),
                length = J.string(json, "videoDetails", "lengthSeconds")?.toDoubleOrNull()?.takeIf { it > 0 },
                published = J.string(json, "microformat", "playerMicroformatRenderer", "publishDate")?.let(::date),
                loudness = loudness(json),
            )
        }

        private fun loudness(json: JSONObject): Double? {
            val config = J.obj(json, "playerConfig", "audioConfig") ?: return null
            config.optDouble("loudnessDb").takeIf { !it.isNaN() }?.let { return it }
            val absolute = config.optDouble("trackAbsoluteLoudnessLkfs").takeIf { !it.isNaN() } ?: return null
            return absolute - config.optDouble("loudnessTargetLkfs", -14.0)
        }

        /** Reads the description YouTube generates for catalogue songs; other descriptions are kept as text. */
        fun read(text: String): SongDetails {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val first = lines.firstOrNull()
            if (first == null || !first.startsWith(PROVIDED)) return SongDetails(description = text.trim().ifEmpty { null })
            var copyright: String? = null
            var album: String? = null
            var released: LocalDate? = null
            var sawTitle = false
            val credits = LinkedHashMap<String, MutableList<String>>()
            for (line in lines.drop(1)) {
                when {
                    line.startsWith("℗") || line.startsWith("©") -> if (copyright == null) copyright = line
                    line.startsWith(RELEASED) -> released = date(line.removePrefix(RELEASED).trim())
                    line.startsWith("Auto-generated by YouTube") -> Unit
                    // "One More Time · Daft Punk": the title and artists, already shown.
                    !sawTitle && " · " in line -> sawTitle = true
                    // The line right after the title is the album, even with a colon in its name.
                    sawTitle && album == null && copyright == null && credits.isEmpty() -> album = line
                    ": " in line -> {
                        val role = line.substringBefore(": ").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
                        val name = line.substringAfter(": ").trim()
                        if (role.isNotEmpty() && role.length <= 40 && name.isNotEmpty()) {
                            val names = credits.getOrPut(role) { mutableListOf() }
                            if (name !in names) names += name
                        }
                    }
                }
            }
            return SongDetails(
                label = first.removePrefix(PROVIDED).trim().ifEmpty { null },
                copyright = copyright,
                album = album,
                releaseDate = released,
                credits = credits.map { (role, names) -> role to names.toList() },
            )
        }

        /** "2001-03-07", or a full timestamp that starts with it. */
        private fun date(text: String): LocalDate? = runCatching { LocalDate.parse(text.take(10)) }.getOrNull()

        /** A calendar day in the app's language ("7 marzo 2001"). */
        fun format(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(L10n.locale))

        /** The role in the app's language; combined roles ("Producer, Synthesizer") part by part; uncommon ones as YouTube writes them. */
        fun roleTitle(role: String): String = roleTitles(role).joinToString(", ")

        /** The role's parts in the app's language: "Producer, Synthesizer" is two, "Composer, Lyricist" (said as one) is one. */
        fun roleTitles(role: String): List<String> =
            translate(role)?.let { listOf(it) } ?: role.split(", ").filter { it.isNotEmpty() }.map { translate(it) ?: it }

        private fun translate(role: String): String? = when (role.lowercase()) {
            "composer" -> tr("Compositore")
            "lyricist" -> tr("Autore del testo")
            "composer lyricist", "composer, lyricist", "composer & lyricist" -> tr("Compositore e autore del testo")
            "writer", "author", "songwriter" -> tr("Autore")
            "producer" -> tr("Produttore")
            "co-producer" -> tr("Coproduttore")
            "executive producer" -> tr("Produttore esecutivo")
            "arranger" -> tr("Arrangiatore")
            "mixer", "mixing engineer" -> tr("Missaggio")
            "masterer", "mastering engineer" -> tr("Mastering")
            "recording engineer", "engineer" -> tr("Tecnico del suono")
            "associated performer", "performer" -> tr("Interprete")
            "main artist", "primary artist" -> tr("Artista principale")
            "featured artist" -> tr("Artista ospite")
            "studio personnel" -> tr("Personale di studio")
            "programmer", "programming" -> tr("Programmazione")
            "synthesizer", "synth" -> tr("Sintetizzatore")
            "vocals", "vocalist", "lead vocalist", "background vocalist" -> tr("Voce")
            "guitar", "guitarist" -> tr("Chitarra")
            "bass", "bass guitar", "bassist" -> tr("Basso")
            "drums", "drummer" -> tr("Batteria")
            "keyboards", "keyboard" -> tr("Tastiere")
            "piano", "pianist" -> tr("Pianoforte")
            "unknown" -> tr("Altro")
            else -> null
        }
    }
}
