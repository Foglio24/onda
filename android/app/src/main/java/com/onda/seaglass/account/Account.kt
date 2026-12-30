package com.onda.seaglass.account

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.onda.seaglass.BuildConfig
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.HttpException
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.spotify.SpotifyLink
import com.onda.seaglass.spotify.SpotifySync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/** The Premium features, as the iPhone's `PremiumFeature`. */
enum class PremiumFeature(val key: String) {
    AUTOMIX("AutoMix"),
    PLAYLIST_LINKS("Importa playlist da link"),
    RECOGNITION("Riconosci un brano"),
    LYRICS_TRANSLATION("Traduci i testi"),
    KARAOKE("Karaoke AI"),
    TEMPO("Tempo");

    val title: String get() = tr(key)
}

/**
 * The Seaglass account, as on the iPhone (Account.swift) and Windows: the app signs in through the
 * account page in the browser, which hands back a one-time code on `com.onda.player.auth:/callback`
 * that only the verifier this app made can exchange (PKCE). The token is kept with [SecureStore].
 * The library syncs with the account, merged by [LibraryMerge]. Everything else is managed on the page.
 */
object Account {
    const val ORIGIN = "https://account.mystudioappweb.com"
    const val CALLBACK = "com.onda.player.auth:/callback"

    data class Details(val email: String, val name: String?, val plan: String?, val confirmedPremium: Boolean, val emailVerified: Boolean = true, val trial: PremiumTrial? = null) {
        /** Premium now: a free trial's ends at its time, also when the service can't be asked again. */
        val premium: Boolean get() = PremiumTrial.premiumHolds(confirmedPremium, trial)
    }

    sealed interface Sync {
        data object Idle : Sync
        data object Syncing : Sync
        data class Failed(val message: String) : Sync
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private lateinit var stateFile: File

    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn
    private val _details = MutableStateFlow<Details?>(null)
    val details: StateFlow<Details?> = _details
    private val _sync = MutableStateFlow<Sync>(Sync.Idle)
    val sync: StateFlow<Sync> = _sync
    private val _lastSync = MutableStateFlow<Long?>(null)
    val lastSync: StateFlow<Long?> = _lastSync
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _premiumEnabled = MutableStateFlow(false)
    /** Premium can be bought (the service says so): only then are Premium features locked, as on the iPhone. */
    val premiumEnabled: StateFlow<Boolean> = _premiumEnabled
    private val _trialDays = MutableStateFlow(0)
    /** The free trial's days, for who has no account yet (0: none offered, or not known yet). */
    val trialDays: StateFlow<Int> = _trialDays
    private val _startingTrial = MutableStateFlow(false)
    val startingTrial: StateFlow<Boolean> = _startingTrial
    private val _trialError = MutableStateFlow<String?>(null)
    /** Shown by the trial's button when it couldn't start. */
    val trialError: StateFlow<String?> = _trialError
    private val _youtubeEnabled = MutableStateFlow(false)
    /** The service can link a YouTube account (its Google sign-in is set up): only then is the import from it offered. */
    val youtubeEnabled: StateFlow<Boolean> = _youtubeEnabled
    private val _waiting = MutableStateFlow(false)
    /** The browser is open on the sign-in page. */
    val waiting: StateFlow<Boolean> = _waiting
    /** The feature whose Premium explanation is shown (null: none). */
    val premiumPrompt = MutableStateFlow<PremiumFeature?>(null)

    private val syncLock = Mutex()
    @Volatile private var applying = false
    private var watcher: Job? = null

    private val token: String? get() = SecureStore.get("account.token")

    fun init(context: Context) {
        app = context.applicationContext
        SecureStore.init(app)
        stateFile = File(app.filesDir, "account-sync.json")
        YouTubeImport.init(app)
        _signedIn.value = token != null
        val stored = readState()
        _lastSync.value = stored.optLong("lastSync").takeIf { it > 0 }
        // The last answers, so an offline launch locks and unlocks as before.
        _premiumEnabled.value = stored.optBoolean("premiumEnabled", false)
        if (stored.optBoolean("premium", false) && _signedIn.value && recent(stored.optLong("refreshedAt"))) {
            _details.value = Details("", null, null, confirmedPremium = true, trial = storedTrial(stored))
        }
        statusCheck = scope.launch { refreshStatus() }
        if (_signedIn.value) {
            scope.launch {
                refresh()
                sync()
            }
        }
        watchLibrary()
    }

    /** The free trial running when the service last answered: its Premium ends at its time. */
    private fun storedTrial(stored: JSONObject): PremiumTrial? =
        stored.optLong("trialEndsAt", 0L).takeIf { it > 0 }?.let { PremiumTrial(available = false, active = true, endsAt = it, days = 0) }

    // MARK: Signing in

    /** [newAccount] opens the page on its sign-up. */
    fun signIn(newAccount: Boolean = false) {
        val verifier = random()
        val state = random()
        // Kept encrypted, not in memory only: Android may close the app while the browser is open.
        SecureStore.set("account.pending", JSONObject().put("verifier", verifier).put("state", state).toString())
        val challenge = base64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val url = "$ORIGIN/v1/auth/start?challenge=${encode(challenge)}&state=${encode(state)}" + if (newAccount) "&view=register" else ""
        _error.value = null
        _waiting.value = true
        if (!open(url)) {
            _waiting.value = false
            _error.value = tr("Impossibile aprire il browser.")
        }
    }

    /** The page's callback, handed to the app by Android (MainActivity's `com.onda.player.auth` link). */
    fun handleCallback(link: String) {
        if (!link.startsWith(CALLBACK)) return
        val query = link.substringAfter('?', "").split('&').mapNotNull { part ->
            val pieces = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            pieces[0] to java.net.URLDecoder.decode(pieces[1], "UTF-8")
        }.toMap()
        val pending = SecureStore.get("account.pending")?.let { runCatching { JSONObject(it) }.getOrNull() }
        val verifier = pending?.optString("verifier")?.takeIf { it.isNotEmpty() }
        // Only the sign-in this app started: its state, once.
        if (verifier == null || query["state"] != pending.optString("state")) return
        val code = query["code"] ?: return
        SecureStore.set("account.pending", null)
        scope.launch {
            try {
                val body = JSONObject().put("code", code).put("verifier", verifier).toString()
                val response = JSONObject(send("v1/auth/exchange", "POST", body, null))
                val received = response.optString("token").takeIf { it.isNotEmpty() } ?: throw IllegalStateException()
                SecureStore.set("account.token", received)
                if (SecureStore.get("account.token") != received) throw IllegalStateException()
                writeState(JSONObject().put("accountId", response.optString("accountId")).put("premiumEnabled", _premiumEnabled.value))
                _signedIn.value = true
                _waiting.value = false
                refresh()
                sync()
            } catch (e: Exception) {
                _waiting.value = false
                _error.value = tr("Accesso non riuscito. Riprova.")
            }
        }
    }

    // MARK: The welcome screen

    private val _welcome = MutableStateFlow(false)
    /** The welcome screen is due: AppRoot shows it when nothing else is open, and says so with [welcomeOffered]. */
    val welcome: StateFlow<Boolean> = _welcome
    private var statusCheck: Job? = null
    /** When the service last answered. */
    @Volatile private var answeredAt = 0L

    /** Seaglass was opened: whoever has no account is invited to make one, when it is time (see [AccountWelcome]). */
    fun appOpened() {
        if (_signedIn.value || screenshots) return
        scope.launch {
            statusCheck?.join()
            if (!answeredLately()) refreshStatus()
            _welcome.value = AccountWelcome.isDue(_signedIn.value, answeredLately(), Prefs.accountWelcomeShown.value, System.currentTimeMillis())
        }
    }

    private fun answeredLately() = System.currentTimeMillis() - answeredAt < 3_600_000

    /** [shown]: false when something else was open; it is then for the next time Seaglass is opened. */
    fun welcomeOffered(shown: Boolean) {
        if (shown) Prefs.accountWelcomeShown.set(System.currentTimeMillis())
        _welcome.value = false
    }

    /** What the account keeps and who sees it. */
    fun openPrivacyNotice() {
        open("$ORIGIN/privacy")
    }

    /** Back from the browser without signing in: the button works again. */
    fun browserClosed() {
        if (!_signedIn.value) _waiting.value = false
    }

    /**
     * CI's screenshots (a scene opened on the emulator, see MainActivity): the Premium features are
     * shown working, as the iPhone's LaunchScene does. Never on a real phone.
     */
    @Volatile var screenshots = false

    /**
     * Whether a Premium feature can be used: Premium isn't on sale, or this account has it as the
     * service last confirmed within 30 days (so it works offline), as on the iPhone.
     */
    fun unlocks(): Boolean = screenshots || !_premiumEnabled.value || (_signedIn.value && _details.value?.premium == true)

    private fun recent(time: Long) = time > 0 && System.currentTimeMillis() - time < 30L * 86_400_000

    /** Runs [action] when the feature is unlocked; otherwise explains Premium, as on the iPhone. */
    fun withPremium(feature: PremiumFeature, action: () -> Unit) {
        if (unlocks()) action() else premiumPrompt.value = feature
    }

    private suspend fun refreshStatus() {
        runCatching {
            val status = JSONObject(send("v1/status", "GET", null, null))
            answeredAt = System.currentTimeMillis()
            val enabled = status.optBoolean("premiumEnabled", false)
            _trialDays.value = status.optInt("trialDays", 0)
            _premiumEnabled.value = enabled
            _youtubeEnabled.value = status.optBoolean("youtubeEnabled", false)
            writeState(readState().put("premiumEnabled", enabled))
        }
    }

    suspend fun refresh() {
        val token = token ?: return
        try {
            val account = JSONObject(send("v1/account", "GET", null, token))
            val profile = account.optJSONObject("profile")
            val membership = account.optJSONObject("membership")
            val trial = PremiumTrial.read(membership)
            val name = profile?.optString("displayName")?.takeIf { it.isNotBlank() }
                ?: listOfNotNull(profile?.optString("firstName"), profile?.optString("lastName"))
                    .filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
            _details.value = Details(
                email = account.optString("email"),
                name = name,
                plan = membership?.optString("status")?.takeIf { it.isNotBlank() },
                confirmedPremium = membership?.optBoolean("premium") == true,
                trial = trial,
                emailVerified = account.optBoolean("emailVerified", true),
            )
            writeState(readState().put("premium", _details.value?.confirmedPremium == true)
                .put("trialEndsAt", trial?.takeIf { it.active }?.endsAt ?: 0L).put("refreshedAt", System.currentTimeMillis()))
        } catch (e: HttpException) {
            if (e.status == 401) endSession()
        } catch (_: Exception) {
        }
    }

    fun refreshNow() {
        scope.launch {
            refreshStatus()
            refresh()
        }
    }

    /**
     * Starts the account's free trial. Refused by the service when it was already used (on another
     * device, say): reading the account again shows how things are.
     */
    fun startTrial() {
        val token = token ?: return
        if (!_startingTrial.compareAndSet(false, true)) return
        _trialError.value = null
        scope.launch {
            try {
                send("v1/premium/trial", "POST", "{}", token)
                refresh()
            } catch (e: HttpException) {
                when (e.status) {
                    401 -> endSession()
                    409 -> refresh()
                    else -> _trialError.value = tr("La prova non è partita. Controlla la connessione e riprova.")
                }
            } catch (e: Exception) {
                _trialError.value = tr("La prova non è partita. Controlla la connessione e riprova.")
            } finally {
                _startingTrial.value = false
            }
        }
    }

    /**
     * The account page in the browser, signed in (a link that works once, within a minute); [premium] opens
     * its Premium part, [view] another part ("youtube": linking a YouTube account).
     */
    fun openAccountPage(premium: Boolean = false, view: String? = null) {
        scope.launch {
            val token = token
            val body = JSONObject().apply { (view ?: "premium".takeIf { premium })?.let { put("view", it) } }.toString()
            val url = token?.let {
                runCatching { JSONObject(send("v1/auth/web-link", "POST", body, it)).optString("url") }.getOrNull()
            }?.takeIf { it.startsWith("$ORIGIN/") } ?: "$ORIGIN/account"
            open(url)
        }
    }

    fun signOut() {
        val token = token
        scope.launch {
            if (token != null) runCatching { send("v1/session", "DELETE", null, token) }
            endSession()
        }
    }

    private fun endSession() {
        // Whoever signs out isn't invited back at once.
        Prefs.accountWelcomeShown.set(System.currentTimeMillis())
        SecureStore.set("account.token", null)
        _signedIn.value = false
        _details.value = null
        // The library stays on this phone; only the record of what was last agreed goes.
        writeState(JSONObject().put("premiumEnabled", _premiumEnabled.value))
    }

    // MARK: Sync

    /** Liked songs and playlists go up a few seconds after they change; the history with them. */
    @OptIn(FlowPreview::class)
    private fun watchLibrary() {
        watcher?.cancel()
        watcher = scope.launch {
            // (How the last try on a playlist linked to Spotify went is this device's own.)
            val links = SpotifySync.links.map { all -> all.mapValues { it.value.shared } }.distinctUntilChanged()
            combine(Library.liked, Library.playlists, Library.history, links) { _, _, _, _ -> }
                .drop(1)
                .debounce(4_000)
                .collect { if (!applying && _signedIn.value) sync() }
        }
    }

    fun syncNow() {
        scope.launch { sync() }
    }

    private suspend fun sync() = syncLock.withLock {
        val token = token ?: return@withLock
        _sync.value = Sync.Syncing
        try {
            val stored = readState()
            val accountId = stored.optString("accountId")
            // A write that crossed another device's is merged again with the newer library.
            for (attempt in 0 until 3) {
                val remoteRecord = JSONObject(send("v1/sync/library", "GET", null, token)).optJSONObject("record")
                // A library deleted from the account (no data) is like none: this phone's goes up again.
                val remote = remoteRecord?.let { LibrarySnapshot.fromJson(it.optJSONObject("data")) }
                val revision = remoteRecord?.optInt("revision") ?: 0
                val base = stored.optJSONObject("base")?.takeIf { stored.optString("baseAccount") == accountId }
                    ?.let { LibrarySnapshot.fromJson(it) }
                val current = withContext(Dispatchers.Main) { Library.snapshot() }
                val local = current.copy(preferences = remote?.preferences)
                val merged = LibraryMerge.merge(local, base, remote)
                // Changed on this phone while the account answered: merged again with the new library.
                if (!merged.sameAs(local) && !apply(current, merged)) continue
                val upload = LibraryMerge.uploadable(merged)
                if (remote != null && remote.sameAs(upload)) {
                    remember(remote, accountId)
                    break
                }
                val body = JSONObject().put("revision", revision).put("operationId", UUID.randomUUID().toString())
                    .put("data", upload.toJson()).toString()
                if (body.length >= 1_900_000) throw IllegalStateException(tr("La libreria è troppo grande per l'account."))
                val saved = try {
                    JSONObject(send("v1/sync/library/library", "PUT", body, token))
                } catch (e: HttpException) {
                    // Another device wrote first: merged again with its library.
                    if (e.status == 409) null else throw e
                }
                if (saved != null) {
                    remember(LibrarySnapshot.fromJson(saved.optJSONObject("data") ?: upload.toJson()), accountId)
                    break
                }
            }
            syncSpotifyLinks(token, accountId)
            finish()
        } catch (e: HttpException) {
            if (e.status == 401) endSession()
            _sync.value = Sync.Failed(tr("Sincronizzazione non riuscita."))
        } catch (e: Exception) {
            _sync.value = Sync.Failed(e.message ?: tr("Sincronizzazione non riuscita."))
        }
    }

    /** Which playlists follow one on Spotify, after the library they are in: a record of their own, as on the iPhone. */
    private suspend fun syncSpotifyLinks(token: String, accountId: String) {
        for (attempt in 0 until 3) {
            val record = JSONObject(send("v1/sync/spotify", "GET", null, token)).optJSONObject("record")
            val stored = readState()
            val base = stored.optJSONObject("spotifyBase")?.takeIf { stored.optString("spotifyAccount") == accountId }
                ?.let { links -> links.keys().asSequence().associateWith { links.optString(it) } }
            val remote = record?.optJSONObject("data")
            // As they are here once merged, for what is taken away here while the account is being told.
            val (merged, known) = withContext(Dispatchers.Main) {
                applying = true
                try {
                    SpotifySync.merge(remote, base) to SpotifySync.addresses
                } finally {
                    applying = false
                }
            }
            val told = SpotifyLink.mapFromJson(merged.optJSONObject("links"))
            if (told != SpotifyLink.mapFromJson(remote?.optJSONObject("links"))) {
                val body = JSONObject().put("revision", record?.optInt("revision") ?: 0).put("operationId", UUID.randomUUID().toString()).put("data", merged)
                try {
                    send("v1/sync/spotify", "PUT", body.toString(), token)
                } catch (e: HttpException) {
                    // Another device wrote first: merged again with its links.
                    if (e.status == 409) continue else throw e
                }
            }
            writeState(readState().put("spotifyBase", JSONObject(known.filterKeys { it in told })).put("spotifyAccount", accountId))
            // The playlists that came with their link to Spotify.
            withContext(Dispatchers.Main) { SpotifySync.syncIfDue() }
            return
        }
    }

    private fun finish() {
        val now = System.currentTimeMillis()
        _lastSync.value = now
        writeState(readState().put("lastSync", now))
        _sync.value = Sync.Idle
    }

    private suspend fun apply(expected: LibrarySnapshot, merged: LibrarySnapshot): Boolean = withContext(Dispatchers.Main) {
        applying = true
        try {
            Library.applySync(expected, merged)
        } finally {
            applying = false
        }
    }

    private fun remember(record: LibrarySnapshot, accountId: String) {
        writeState(readState().put("base", record.toJson()).put("baseAccount", accountId))
    }

    // MARK: Requests and storage

    private fun open(url: String): Boolean = runCatching {
        app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    /** A refusal from the account service, with its error code ("youtube_not_linked"); 401 when not signed in. */
    class ServiceException(val status: Int, val code: String?) : java.io.IOException("HTTP $status")

    /** A GET for the signed-in account, off the main thread and cancellable; a refusal is a [ServiceException]. */
    internal suspend fun get(path: String): JSONObject {
        val token = token ?: throw ServiceException(401, null)
        val request = request(path, token).build()
        return Http.send(request) { response ->
            val text = response.body.string()
            if (!response.isSuccessful) {
                // The session ended on the page (or the account was deleted): signed out here too, as refresh() does.
                if (response.code == 401) endSession()
                val code = runCatching { JSONObject(text).optString("error") }.getOrNull()?.takeIf { it.isNotEmpty() }
                throw ServiceException(response.code, code)
            }
            JSONObject(text)
        }
    }

    /** "android/1.2.3; look=onda": the version and the look in use, for the account's activity (server/account/src/activity.mjs). */
    internal fun appHeader(version: String, look: String) =
        "android/$version" + if (look in setOf("seaglass", "classic", "onda")) "; look=$look" else ""

    private fun request(path: String, token: String?): Request.Builder {
        val builder = Request.Builder().url("$ORIGIN/$path").header("Accept", "application/json")
        if (token != null) {
            builder.header("Authorization", "Bearer $token").header("X-Seaglass-App", appHeader(BuildConfig.VERSION_NAME, Prefs.interfaceStyle.value.key))
        }
        return builder
    }

    private fun send(path: String, method: String, body: String?, token: String?): String {
        val builder = request(path, token)
        val requestBody = body?.toRequestBody("application/json".toMediaType())
        builder.method(method, requestBody ?: if (method == "POST" || method == "PUT") "".toRequestBody() else null)
        Http.client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw HttpException(response.code)
            return response.body.string()
        }
    }

    @Synchronized private fun readState(): JSONObject = runCatching { JSONObject(stateFile.readText()) }.getOrElse { JSONObject() }

    @Synchronized private fun writeState(state: JSONObject) {
        runCatching {
            val temporary = File(stateFile.parentFile, stateFile.name + ".tmp")
            temporary.writeText(state.toString())
            java.nio.file.Files.move(temporary.toPath(), stateFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun random(): String = base64url(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private fun base64url(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
}
