package com.onda.seaglass.recognition

import com.onda.seaglass.core.Http
import com.onda.seaglass.core.tr
import kotlinx.coroutines.CancellationException
import okhttp3.CacheControl
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

/** A song recognised, before it is looked up on YouTube Music. What isn't its title or artist may be missing. */
data class RecognizedSong(
    val title: String,
    val artist: String,
    val album: String? = null,
    val artwork: String? = null,
    val released: String? = null,
    val label: String? = null,
    val genre: String? = null,
)

/**
 * Asks Shazam's community-documented route whose song a fingerprint is, as RecognitionAPI.swift on the
 * iPhone: one request for each tap on "Ascolta", which says it is Seaglass and sends no recording. A refusal
 * or a limit stops it: no retries, no other identity, no token.
 */
object RecognitionApi {
    enum class Reason { INVALID_SAMPLE, INVALID_RESPONSE, REFUSED, RATE_LIMITED, SERVER, NETWORK }

    class Failure(val reason: Reason) : IOException(reason.name) {
        /** What the screen says: never the service's own words. */
        val text: String
            get() = when (reason) {
                Reason.INVALID_SAMPLE -> tr("Il campione audio non è valido. Riprova ad ascoltare il brano.")
                Reason.INVALID_RESPONSE -> tr("Il servizio di riconoscimento ha restituito una risposta non valida.")
                Reason.REFUSED -> tr("Shazam ha rifiutato la richiesta di riconoscimento.")
                Reason.RATE_LIMITED -> tr("Troppe richieste di riconoscimento. Attendi un minuto e riprova.")
                Reason.SERVER -> tr("Il servizio di riconoscimento non è disponibile. Riprova più tardi.")
                Reason.NETWORK -> tr("Connessione non riuscita. Controlla la rete e riprova.")
            }
    }

    private const val MOST_ANSWER = 1_048_576L
    private const val PAUSE_NS = 60_000_000_000L
    /** Not before this, after the service said "too many" (System.nanoTime). */
    @Volatile private var notBefore: Long? = null

    private val client by lazy {
        Http.client.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .cookieJar(CookieJar.NO_COOKIES).cache(null).callTimeout(45, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    /** The song, or null when Shazam doesn't know it. [milliseconds]: how long the sample is. */
    suspend fun recognize(fingerprint: ByteArray, milliseconds: Int, version: String = "0"): RecognizedSong? {
        if (milliseconds !in 1..12_000) throw Failure(Reason.INVALID_SAMPLE)
        notBefore?.let { if (System.nanoTime() - it < 0) throw Failure(Reason.RATE_LIMITED) }
        try {
            return Http.send(request(fingerprint, milliseconds, version), client) { response ->
                if (response.code == 429) notBefore = System.nanoTime() + PAUSE_NS
                val source = response.body.source()
                if (source.request(MOST_ANSWER + 1)) throw Failure(Reason.INVALID_RESPONSE)
                parse(response.code, source.readUtf8())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Failure) {
            throw failure
        } catch (_: IOException) {
            throw Failure(Reason.NETWORK)
        }
    }

    private fun request(fingerprint: ByteArray, milliseconds: Int, version: String): Request {
        // The two IDs are of this request, not of a person or a phone.
        val url = "https://amp.shazam.com/discovery/v5/en-US/GB/iphone/-/tag".toHttpUrl().newBuilder()
            .addPathSegment(UUID.randomUUID().toString().uppercase()).addPathSegment(UUID.randomUUID().toString().uppercase())
            .addQueryParameter("sync", "true").addQueryParameter("webv3", "true").addQueryParameter("sampling", "true")
            .addQueryParameter("connected", "").addQueryParameter("shazamapiversion", "v3").addQueryParameter("sharehub", "true")
            .addQueryParameter("hubv5minorversion", "v5.1").addQueryParameter("hidelb", "true").addQueryParameter("video", "v3").build()
        val body = JSONObject().put("timezone", TimeZone.getDefault().id).put("timestamp", System.currentTimeMillis())
            .put(
                "signature",
                JSONObject().put("uri", "data:audio/vnd.shazam.sig;base64," + Base64.getEncoder().encodeToString(fingerprint)).put("samplems", milliseconds),
            )
            .put("context", JSONObject()).put("geolocation", JSONObject())
        return Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", "Seaglass/$version")
            .cacheControl(CacheControl.FORCE_NETWORK).post(body.toString().toByteArray().toRequestBody("application/json".toMediaType())).build()
    }

    /** What the service answered: null for no match. Anything unexpected is a failure, never a crash. */
    internal fun parse(status: Int, text: String): RecognizedSong? {
        when (status) {
            200 -> Unit
            401, 403 -> throw Failure(Reason.REFUSED)
            429 -> throw Failure(Reason.RATE_LIMITED)
            in 500..599 -> throw Failure(Reason.SERVER)
            else -> throw Failure(Reason.INVALID_RESPONSE)
        }
        val json = runCatching { JSONObject(text) }.getOrNull()
        val matches = json?.optJSONArray("matches") ?: throw Failure(Reason.INVALID_RESPONSE)
        if (matches.length() == 0) return null
        val track = json.optJSONObject("track")
        val title = track?.text("title") ?: throw Failure(Reason.INVALID_RESPONSE)
        val artist = track.text("subtitle") ?: throw Failure(Reason.INVALID_RESPONSE)
        val images = track.optJSONObject("images")
        val about = track.optJSONArray("sections").objects().filter { it.optString("type") == "SONG" }
            .flatMap { it.optJSONArray("metadata").objects() }
        fun metadata(name: String) = about.firstOrNull { it.optString("title").equals(name, ignoreCase = true) }?.text("text")
        return RecognizedSong(
            title = title, artist = artist, album = metadata("Album"),
            artwork = listOfNotNull(images?.text("coverarthq"), images?.text("coverart")).firstOrNull { it.toHttpUrlOrNull()?.isHttps == true },
            released = metadata("Released"), label = metadata("Label"), genre = track.optJSONObject("genres")?.text("primary"),
        )
    }

    private fun JSONObject.text(name: String): String? = (opt(name) as? String)?.trim()?.takeIf { it.isNotEmpty() && it.length <= 4096 }

    private fun JSONArray?.objects(): List<JSONObject> = this?.let { all -> (0 until minOf(100, all.length())).mapNotNull(all::optJSONObject) }.orEmpty()
}
