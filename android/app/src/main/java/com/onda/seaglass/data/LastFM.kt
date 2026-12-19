package com.onda.seaglass.data

import android.content.Context
import android.content.SharedPreferences
import com.onda.seaglass.account.SecureStore
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.tr
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Last.fm, as on the iPhone (LastFM.swift) and Windows: the user's own API key and shared secret, a session
 * authorised on Last.fm's page in the browser, "now playing" and scrobbles after half the song or 4 minutes
 * (decided by [ListeningLog]). The secret and the session key are kept in [SecureStore], encrypted with the
 * Android Keystore (never in the preferences or logs); scrobbles that can't go now wait in a file and go in
 * batches of 50.
 */
object LastFM {
    private const val ENDPOINT = "https://ws.audioscrobbler.com/2.0/"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val outbox = Mutex()
    private var prefs: SharedPreferences? = null
    private var pendingFile: File? = null

    private val _username = MutableStateFlow<String?>(null)
    /** The Last.fm account connected, or null. */
    val username: StateFlow<String?> = _username
    private val _pending = MutableStateFlow(0)
    /** Scrobbles waiting to be sent. */
    val pending: StateFlow<Int> = _pending
    private val _scrobbling = MutableStateFlow(true)
    val scrobbling: StateFlow<Boolean> = _scrobbling

    // Read from the Keystore once, then kept in memory: it isn't asked at every song.
    @Volatile private var secret = ""
    @Volatile private var session: String? = null
    @Volatile private var pendingToken: String? = null

    val apiKey: String get() = prefs?.getString("lastfm.apiKey", null).orEmpty()
    val hasCredentials: Boolean get() = apiKey.isNotEmpty() && secret.isNotEmpty()

    /** True when songs are sent to Last.fm (connected, keys saved, Scrobbling on). */
    val canScrobble: Boolean get() = _scrobbling.value && session != null && hasCredentials

    fun init(context: Context) {
        val prefs = context.getSharedPreferences("seaglass", Context.MODE_PRIVATE)
        this.prefs = prefs
        pendingFile = File(context.filesDir, "lastfm-pending.json")
        _scrobbling.value = prefs.getBoolean("lastfm.scrobbling", true)
        scope.launch {
            secret = SecureStore.get("lastfm.secret").orEmpty()
            session = SecureStore.get("lastfm.session")
            _username.value = prefs.getString("lastfm.username", null)?.takeIf { session != null }
            outbox.withLock { _pending.value = readPending().length() }
            flush()
        }
    }

    fun setScrobbling(on: Boolean) {
        _scrobbling.value = on
        prefs?.edit()?.putBoolean("lastfm.scrobbling", on)?.apply()
        if (on) scope.launch { flush() }
    }

    fun saveCredentials(key: String, sharedSecret: String) {
        val newKey = key.trim()
        val newSecret = sharedSecret.trim()
        if (newKey != apiKey || newSecret != secret) signOut()
        prefs?.edit()?.putString("lastfm.apiKey", newKey)?.apply()
        secret = newSecret
        scope.launch { SecureStore.set("lastfm.secret", newSecret.ifEmpty { null }) }
    }

    /** Step 1: a token, and Last.fm's page where the user allows Seaglass. */
    suspend fun beginAuth(): String {
        val json = call("auth.getToken", signed = true)
        val token = json.optString("token").takeIf { it.isNotEmpty() } ?: throw IOException(tr("Risposta non valida da Last.fm."))
        pendingToken = token
        return "https://www.last.fm/api/auth/?api_key=${encode(apiKey)}&token=${encode(token)}"
    }

    /** Step 2: back from that page, the token traded for a session. */
    suspend fun completeAuth() {
        val token = pendingToken ?: return
        val json = try {
            call("auth.getSession", mapOf("token" to token), signed = true)
        } catch (e: LastFMException) {
            if (e.code == 14) throw IOException(tr("Autorizzazione non completata: nella pagina di Last.fm tocca \"Yes, allow access\" e riprova."))
            throw e
        }
        val sessionJson = json.optJSONObject("session")
        val key = sessionJson?.optString("key")?.takeIf { it.isNotEmpty() } ?: throw IOException(tr("Risposta non valida da Last.fm."))
        val name = sessionJson.optString("name")
        pendingToken = null
        session = key
        SecureStore.set("lastfm.session", key)
        prefs?.edit()?.putString("lastfm.username", name)?.apply()
        _username.value = name
        flush()
    }

    fun signOut() {
        session = null
        pendingToken = null
        prefs?.edit()?.remove("lastfm.username")?.apply()
        _username.value = null
        scope.launch { SecureStore.set("lastfm.session", null) }
    }

    fun nowPlaying(track: Track) {
        if (!canScrobble) return
        scope.launch {
            val params = mutableMapOf("artist" to artistOf(track), "track" to track.title, "sk" to (session ?: return@launch))
            track.album?.let { params["album"] = it }
            track.duration?.let { params["duration"] = it.toInt().toString() }
            runCatching { call("track.updateNowPlaying", params, signed = true, post = true) }
        }
    }

    /** [startedAt]: when the song started, in milliseconds since 1970. */
    fun scrobble(track: Track, startedAt: Long) {
        if (!canScrobble) return
        scope.launch {
            outbox.withLock {
                val items = readPending()
                items.put(
                    JSONObject().put("artist", artistOf(track)).put("track", track.title).put("album", track.album ?: JSONObject.NULL)
                        .put("duration", track.duration?.toInt() ?: JSONObject.NULL).put("timestamp", startedAt / 1000),
                )
                writePending(items)
            }
            flush()
        }
    }

    /** Sends what's waiting, 50 at a time (the API's limit); on a network or session problem it waits for next time. */
    suspend fun flush() = outbox.withLock {
        if (!canScrobble) return@withLock
        var items = readPending()
        while (items.length() > 0) {
            val batch = (0 until minOf(50, items.length())).mapNotNull { items.optJSONObject(it) }
            val params = mutableMapOf("sk" to (session ?: return@withLock))
            batch.forEachIndexed { i, item ->
                params["artist[$i]"] = item.optString("artist")
                params["track[$i]"] = item.optString("track")
                params["timestamp[$i]"] = item.optLong("timestamp").toString()
                item.optString("album").takeIf { it.isNotEmpty() && it != "null" }?.let { params["album[$i]"] = it }
                item.optInt("duration").takeIf { it > 0 }?.let { params["duration[$i]"] = it.toString() }
            }
            val sent = try {
                call("track.scrobble", params, signed = true, post = true)
                true
            } catch (e: LastFMException) {
                // Rejected for good (bad data): dropped rather than retried forever. A session or service problem waits.
                e.code !in setOf(9, 11, 16, 29)
            } catch (_: Exception) {
                false
            }
            if (!sent) break
            items = JSONArray().apply { for (i in minOf(50, items.length()) until items.length()) put(items.get(i)) }
            writePending(items)
        }
    }

    class LastFMException(val code: Int, message: String) : IOException(message)

    private suspend fun call(method: String, params: Map<String, String> = emptyMap(), signed: Boolean = false, post: Boolean = false): JSONObject {
        if (apiKey.isEmpty() || (signed && secret.isEmpty())) throw IOException(tr("Inserisci API key e shared secret di Last.fm nelle impostazioni."))
        val all = params.toMutableMap()
        all["method"] = method
        all["api_key"] = apiKey
        if (signed) all["api_sig"] = signature(all, secret)
        all["format"] = "json"
        val request = if (post) {
            val form = FormBody.Builder().apply { all.forEach { (k, v) -> add(k, v) } }.build()
            Request.Builder().url(ENDPOINT).post(form)
        } else {
            Request.Builder().url(ENDPOINT + "?" + all.entries.joinToString("&") { "${it.key}=${encode(it.value)}" })
        }.header("User-Agent", "Seaglass (Android)").build()
        val text = Http.send(request) { it.body.string() }
        val json = runCatching { JSONObject(text) }.getOrElse { throw IOException(tr("Risposta non valida da Last.fm.")) }
        if (json.has("error")) {
            val code = json.optInt("error")
            if (code == 9 && params.containsKey("sk")) signOut()
            throw LastFMException(code, json.optString("message"))
        }
        return json
    }

    /** Last.fm's signature: md5 of the parameters sorted by name, as name+value, followed by the secret. */
    fun signature(params: Map<String, String>, secret: String): String {
        val base = params.keys.sorted().joinToString("") { it + params[it] } + secret
        return MessageDigest.getInstance("MD5").digest(base.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun artistOf(track: Track) = track.primaryArtist.ifEmpty { track.artist }
    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun readPending(): JSONArray = runCatching { JSONArray(pendingFile?.readText() ?: "[]") }.getOrElse { JSONArray() }

    private fun writePending(items: JSONArray) {
        runCatching { pendingFile?.writeText(items.toString()) }
        _pending.value = items.length()
    }
}
