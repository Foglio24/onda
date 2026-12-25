package com.onda.seaglass.data

import com.onda.seaglass.core.Http
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * ListenBrainz (https://listenbrainz.org), MetaBrainz's open alternative to Last.fm: the listens the user
 * wants there, with the token of their own ListenBrainz page. What counts is decided as for Last.fm (see
 * [ListeningLog]). The token is kept in the secure store, never in the preferences or logs; listens that can't
 * go wait in a file, and go with the next one. The same file on Android and Windows.
 */
object ListenBrainz {
    /** Where things are kept, on each platform: the preferences, and the secure store. */
    interface Store {
        operator fun get(key: String): String?
        operator fun set(key: String, value: String?)
    }

    /** The page with the user's token. */
    const val TOKEN_PAGE = "https://listenbrainz.org/settings/"
    private const val MOST_AT_ONCE = 100
    private const val TOKEN = "listenbrainz.token"
    private const val NAME = "listenbrainz.username"
    private const val LAST_NAME = "listenbrainz.lastUsername"
    private const val SENDING = "listenbrainz.sending"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val outbox = Mutex()
    private lateinit var file: File
    private lateinit var preferences: Store
    private lateinit var secrets: Store
    private var client = ""
    private var version = ""
    private var server = ""
    @Volatile private var token: String? = null

    private val _username = MutableStateFlow<String?>(null)
    /** The ListenBrainz account connected, or null. */
    val username: StateFlow<String?> = _username
    private val _pending = MutableStateFlow(0)
    /** Listens waiting to be sent. */
    val pending: StateFlow<Int> = _pending
    private val _sending = MutableStateFlow(true)
    val sending: StateFlow<Boolean> = _sending

    /** True when listens are sent (connected, and not paused). */
    val canSend: Boolean get() = _sending.value && token != null

    /** Reads what was kept (the secure store too: away from the main thread). [client] and [version] sign the listens. */
    fun init(file: File, preferences: Store, secrets: Store, client: String, version: String, server: String = "https://api.listenbrainz.org") {
        this.file = file
        this.preferences = preferences
        this.secrets = secrets
        this.client = client
        this.version = version
        this.server = server
        token = secrets[TOKEN]
        _username.value = preferences[NAME]?.takeIf { token != null }
        _sending.value = preferences[SENDING] != "false"
        _pending.value = read().length()
    }

    /** What waits goes when the app opens. */
    fun start() {
        scope.launch { flush() }
    }

    /** Connects with the user's token, once ListenBrainz says whose it is. */
    suspend fun connect(text: String) {
        val given = text.trim()
        if (given.isEmpty() || given.any { it.isWhitespace() || it.code !in 33..126 }) throw IOException(tr("Token non valido: copialo di nuovo dalla pagina di ListenBrainz."))
        val request = Request.Builder().url("$server/1/validate-token").header("Authorization", "Token $given").build()
        val answer = Http.send(request) { response -> if (response.isSuccessful) runCatching { JSONObject(response.body.string()) }.getOrNull() else null }
            ?: throw IOException(tr("Risposta non valida da ListenBrainz."))
        val name = answer.optString("user_name").takeIf { answer.optBoolean("valid") && it.isNotEmpty() }
            ?: throw IOException(tr("Token non valido: copialo di nuovo dalla pagina di ListenBrainz."))
        outbox.withLock {
            // Someone else's listens never go to this account.
            if (preferences[LAST_NAME] != name) write(JSONArray())
            secrets[TOKEN] = given
            preferences[NAME] = name
            preferences[LAST_NAME] = name
            token = given
            _username.value = name
        }
        flush()
    }

    /** Disconnects, and drops what was waiting. */
    fun disconnect() {
        forget()
        preferences[LAST_NAME] = null
        write(JSONArray())
    }

    private fun forget() {
        token = null
        secrets[TOKEN] = null
        preferences[NAME] = null
        _username.value = null
    }

    fun setSending(on: Boolean) {
        _sending.value = on
        preferences[SENDING] = on.toString()
        if (on) start()
    }

    /** "Now playing", without waiting. */
    fun nowPlaying(track: Track) {
        if (canSend) scope.launch { announce(track) }
    }

    /** A song listened to, without waiting. [startedAt]: when it started, in milliseconds since 1970. */
    fun listened(track: Track, startedAt: Long) {
        if (canSend) scope.launch { submit(track, startedAt) }
    }

    internal suspend fun announce(track: Track) {
        val token = token?.takeIf { canSend } ?: return
        val about = about(track) ?: return
        // Only of the moment: when it can't go, it's of no use later.
        send(token, "playing_now", listOf(JSONObject().put("track_metadata", about)))
    }

    internal suspend fun submit(track: Track, startedAt: Long) {
        if (!canSend) return
        val about = about(track) ?: return
        outbox.withLock { if (canSend) write(read().put(JSONObject().put("listened_at", startedAt / 1000).put("track_metadata", about))) }
        flush()
    }

    /** Sends what waits. The first problem of the service or the network stops it until the next song. */
    suspend fun flush() = outbox.withLock {
        var most = MOST_AT_ONCE
        while (true) {
            val token = token?.takeIf { canSend } ?: return@withLock
            val waiting = read()
            if (waiting.length() == 0) return@withLock
            val count = minOf(most, waiting.length())
            val batch = (0 until count).mapNotNull { waiting.optJSONObject(it) }
            val status = if (batch.isEmpty()) 200 else send(token, if (batch.size == 1) "single" else "import", batch)
            // Disconnected meanwhile: nothing of it stays.
            if (this.token != token) return@withLock
            when (status) {
                in 200..299 -> write(waiting.without(count))
                // Something in it is wrong for ListenBrainz: one by one, and that one is left out rather than tried forever.
                400 -> if (count > 1) most = 1 else write(waiting.without(1))
                401 -> {
                    // The token was changed on ListenBrainz's page. The listens wait for the new one.
                    forget()
                    return@withLock
                }
                else -> return@withLock
            }
        }
    }

    private fun JSONArray.without(first: Int) = JSONArray().also { rest -> for (index in first until length()) rest.put(get(index)) }

    /** The answer's status, or 0 without an answer. */
    private suspend fun send(token: String, type: String, listens: List<JSONObject>): Int {
        val body = JSONObject().put("listen_type", type).put("payload", JSONArray(listens)).toString()
        val request = Request.Builder().url("$server/1/submit-listens").header("Authorization", "Token $token").header("User-Agent", "$client $version")
            .post(body.toByteArray().toRequestBody("application/json".toMediaType())).build()
        return try {
            Http.send(request) { it.code }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            0
        }
    }

    /** The song as ListenBrainz wants it; null without a title or an artist, which it refuses. */
    private fun about(track: Track): JSONObject? {
        val artist = track.artists.filter { it.isNotBlank() }.joinToString(", ").ifEmpty { return null }
        if (track.title.isBlank()) return null
        val more = JSONObject().put("media_player", "Seaglass").put("submission_client", client).put("submission_client_version", version)
        track.duration?.takeIf { it > 0 }?.let { more.put("duration_ms", Math.round(it * 1000)) }
        // The phone's or the computer's own songs ("local:…") aren't on YouTube.
        if (':' !in track.videoId) more.put("music_service", "music.youtube.com").put("origin_url", track.shareUrl)
        return JSONObject().put("artist_name", artist).put("track_name", track.title).put("additional_info", more)
            .apply { track.album?.takeIf { it.isNotBlank() }?.let { put("release_name", it) } }
    }

    private fun read(): JSONArray = runCatching { JSONArray(file.readText()) }.getOrElse { JSONArray() }

    private fun write(items: JSONArray) {
        runCatching {
            if (items.length() == 0) {
                file.delete()
            } else {
                val temporary = File(file.parentFile, "${file.name}.tmp")
                temporary.writeText(items.toString())
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            }
        }
        _pending.value = items.length()
    }
}
