package com.onda.seaglass.spotify

import com.onda.seaglass.core.Http
import com.onda.seaglass.core.Paths
import com.onda.seaglass.core.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.NonCancellable
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Signs in to Spotify through Microsoft Edge, which every Windows 11 computer has, and learns
 * how the web player asks for playlists.
 *
 * Edge runs with a profile of its own (in %LOCALAPPDATA%\Seaglass\Spotify, so the user's own Edge
 * is never touched) and with its DevTools port open on 127.0.0.1 only while Seaglass uses it.
 * The first time, a small Edge window shows Spotify's own sign-in page; the profile then keeps
 * the session, and later imports run Edge without a window. From the web player's traffic this
 * keeps the request headers (its token) and the two GraphQL queries it needs; Seaglass itself
 * never sees the password.
 */
object SpotifyBrowser {
    private const val HOME = "https://open.spotify.com/"
    private const val LIBRARY = "https://open.spotify.com/collection/playlists"
    /**
     * Spotify's form with email and password. Without "allow_password" its page sends a code by email first, and on Android
     * that was refused before any code went out; "Log in without password" in the form leads to the other ways in.
     */
    private val LOGIN = "https://accounts.spotify.com/login?allow_password=1&continue=" + java.net.URLEncoder.encode(HOME, Charsets.UTF_8)

    val profile: File get() = File(Paths.local, "Spotify")

    /** Whether someone signed in to Spotify on this computer before (the session may still have expired). */
    val hasProfile: Boolean get() = File(profile, "Default").isDirectory

    /** For the public playlists, when nobody signed in: apart, so that [hasProfile] keeps saying what it says. */
    private val visitor: File get() = File(Paths.local, "SpotifyVisitor")

    fun edge(): File? {
        System.getProperty("seaglass.edge")?.let { return File(it).takeIf(File::canExecute) }
        val windowsPaths = listOfNotNull(System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"), System.getenv("LOCALAPPDATA"))
            .map { File(it, "Microsoft\\Edge\\Application\\msedge.exe") }
        val others = listOf(File("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"), File("/usr/bin/microsoft-edge"))
        return (windowsPaths + others).firstOrNull { it.isFile }
    }

    /** Forgets the Spotify session (the whole Edge profile). */
    suspend fun signOut() = withContext(Dispatchers.IO) { profile.deleteRecursively() }

    /**
     * Returns a reader for the user's playlists, asking them to sign in first when needed.
     * [status] gets short texts for the dialog.
     */
    suspend fun connect(status: (String) -> Unit): SpotifyWeb {
        val edge = edge() ?: throw IOException(tr("Microsoft Edge non è installato: serve per accedere a Spotify."))
        if (hasProfile) {
            status(tr("Lettura delle playlist da Spotify…"))
            Edge.session(edge, profile, visible = false) { browser -> if (browser.signedIn()) capture(browser) else null }
                ?.let { return it }
        }
        status(tr("Completa l'accesso nella finestra di Microsoft Edge…"))
        Edge.session(edge, profile, visible = true, url = LOGIN) { browser -> browser.waitForSignIn() }
        status(tr("Lettura delle playlist da Spotify…"))
        // The window closes once signed in; the rest happens out of sight.
        return Edge.session(edge, profile, visible = false) { browser ->
            if (!browser.signedIn()) throw SpotifyLoginCancelled()
            capture(browser)
        }
    }

    /**
     * A reader for the sync, always out of sight: signed in when someone is, else for the public playlist [id] alone.
     * Never asks to sign in ([SpotifyLoginCancelled]).
     */
    suspend fun quietly(id: String?): SpotifyWeb {
        val edge = edge() ?: throw IOException(tr("Microsoft Edge non è installato: serve per accedere a Spotify."))
        if (hasProfile) Edge.session(edge, profile, visible = false) { browser -> if (browser.signedIn()) capture(browser) else null }?.let { return it }
        return Edge.session(edge, visitor, visible = false) { browser -> capture(browser, id ?: throw SpotifyLoginCancelled()) }
    }

    /** Opens the library and one playlist in the web player, noting its token and queries. [public]: only that playlist, without an account. */
    private suspend fun capture(browser: Edge, public: String? = null): SpotifyWeb = coroutineScope {
        val page = browser.page
        val opened = AtomicReference(PlayerTraffic())
        val requests = Channel<JSONObject>(Channel.UNLIMITED)
        page.onEvent = { method, params ->
            if (method == "Network.requestWillBeSent" && params.optJSONObject("request")?.optString("url").orEmpty().contains("/pathfinder/")) {
                requests.trySend(params)
            }
        }
        val reader = launch {
            for (params in requests) {
                val request = params.getJSONObject("request")
                val sent = request.optJSONObject("headers") ?: JSONObject()
                var body = request.optString("postData").ifEmpty { null }
                if (body == null && request.optBoolean("hasPostData")) {
                    body = runCatching {
                        page.send("Network.getRequestPostData", JSONObject().put("requestId", params.optString("requestId"))).optString("postData")
                    }.getOrNull()
                }
                opened.get().note(request.optString("url"), sent.keys().asSequence().associateWith { sent.optString(it) }, body)
            }
        }
        page.send("Network.enable")
        suspend fun open(id: String): PathfinderOperation? {
            page.send("Page.navigate", JSONObject().put("url", HOME + "playlist/" + id))
            return withTimeoutOrNull(30_000) {
                while (opened.get().playlist == null) delay(250)
                opened.get().playlist
            }
        }
        if (public != null) {
            val playlist = open(public)
            reader.cancel()
            requests.close()
            if (playlist == null) throw SpotifyException("fetchPlaylist: not sent by the player")
            return@coroutineScope SpotifyWeb(Direct, opened.get().headers.withAgent(browser.userAgent), null, playlist)
        }
        val library = awaitLibrary({ opened.get() }) {
            opened.set(PlayerTraffic())
            page.send("Page.navigate", JSONObject().put("url", LIBRARY))
        } ?: run {
            reader.cancel()
            throw SpotifyException("libraryV3: not sent by the player (${opened.get().summary})")
        }
        val traffic = opened.get()
        // The query for a playlist's songs only runs when a playlist opens: open the first one.
        val first = SpotifyWeb(Direct, traffic.headers.withAgent(browser.userAgent), library, null).playlists().firstOrNull()
        val playlist = first?.let { open(it.uri.substringAfterLast(':')) }
        reader.cancel()
        requests.close()
        SpotifyWeb(Direct, traffic.headers.withAgent(browser.userAgent), library, playlist)
    }

    /** The player's queries sent again by Seaglass itself, once Edge is closed. */
    private val Direct = SpotifyTransport { request ->
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        // As bytes: the content type stays the one in the headers.
        request.body?.let { builder.method(request.method, it.toByteArray().toRequestBody()) }
        Http.send(builder.build()) { SpotifyResponse(it.code, it.header("retry-after")?.toDoubleOrNull(), it.body.string()) }
    }

    private fun Map<String, String>.withAgent(agent: String?): Map<String, String> =
        if (agent == null) this else this + ("user-agent" to agent)
}

/** One run of Edge with its DevTools port, closed cleanly so the profile keeps its cookies. */
private class Edge(private val process: Process, private val port: Int, private val browserSocket: String, val page: Cdp) {
    var userAgent: String? = null
        private set

    /** Spotify's session cookie: present once someone is signed in. */
    suspend fun signedIn(): Boolean {
        val cookies = page.send("Network.getCookies", JSONObject().put("urls", JSONArray().put("https://open.spotify.com/")))
            .optJSONArray("cookies") ?: return false
        return (0 until cookies.length()).any { cookies.optJSONObject(it)?.optString("name") == "sp_dc" }
    }

    /** Waits (up to ten minutes) for the sign-in to finish, or for the window to be closed. */
    suspend fun waitForSignIn() {
        val deadline = System.currentTimeMillis() + 10 * 60_000
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) throw SpotifyLoginCancelled()
            // The page's connection breaks when its window is closed, even if Edge stays in the background.
            if (runCatching { signedIn() }.getOrElse { throw SpotifyLoginCancelled() }) return
            delay(1000)
        }
        throw SpotifyLoginCancelled()
    }

    suspend fun shutdown() = withContext(Dispatchers.IO + NonCancellable) {
        // Browser.close lets Edge write its cookies to disk; killing it could lose the session.
        withTimeoutOrNull(5_000) {
            runCatching {
                val browser = Cdp.connect("ws://127.0.0.1:$port$browserSocket")
                runCatching { browser.send("Browser.close", timeoutMs = 3_000) }
                browser.close()
            }
        }
        page.close()
        if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
    }

    companion object {
        /** Runs [block] with Edge open, then always closes it. */
        suspend fun <T> session(edge: File, profile: File, visible: Boolean, url: String = "about:blank", block: suspend (Edge) -> T): T {
            val browser = launch(edge, profile, visible, url)
            try {
                return block(browser)
            } finally {
                browser.shutdown()
            }
        }

        private suspend fun launch(edge: File, profile: File, visible: Boolean, url: String = "about:blank"): Edge = withContext(Dispatchers.IO) {
            profile.mkdirs()
            val portFile = File(profile, "DevToolsActivePort").apply { delete() }
            val arguments = mutableListOf(
                edge.path,
                "--user-data-dir=${profile.path}",
                // Port 0: Edge picks a free one and writes it to DevToolsActivePort.
                "--remote-debugging-port=0",
                "--remote-debugging-address=127.0.0.1",
                "--no-first-run",
                "--no-default-browser-check",
                "--disable-sync",
            )
            if (visible) arguments += listOf("--app=$url", "--window-size=520,760") else arguments += listOf("--headless=new", url)
            val process = ProcessBuilder(arguments)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            try {
                val lines = withTimeoutOrNull(20_000) {
                    while (!portFile.isFile || portFile.readLines().size < 2) {
                        // Edge exits at once when another Edge already uses this profile (a previous run left open).
                        if (!process.isAlive) throw IOException(tr("Importazione non riuscita"))
                        delay(200)
                    }
                    portFile.readLines()
                } ?: throw IOException("Edge: DevTools did not start")
                val port = lines[0].trim().toInt()
                val targets = JSONArray(Http.text(Request.Builder().url("http://127.0.0.1:$port/json/list").build()))
                val target = (0 until targets.length()).map { targets.getJSONObject(it) }.first { it.optString("type") == "page" }
                val page = Cdp.connect(target.getString("webSocketDebuggerUrl"))
                val edgeInstance = Edge(process, port, lines[1].trim(), page)
                if (!visible) {
                    // Headless Edge says so in its user agent; Spotify should see an ordinary Edge.
                    val agent = page.send("Browser.getVersion").optString("userAgent")
                        .replace("HeadlessChrome", "Chrome").replace("HeadlessEdg", "Edg")
                    if (agent.isNotEmpty()) {
                        page.send("Network.setUserAgentOverride", JSONObject().put("userAgent", agent))
                        edgeInstance.userAgent = agent
                    }
                }
                edgeInstance
            } catch (error: Throwable) {
                process.destroyForcibly()
                throw error
            }
        }
    }
}
