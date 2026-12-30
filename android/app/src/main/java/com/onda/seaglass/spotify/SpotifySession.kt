package com.onda.seaglass.spotify

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.onda.seaglass.core.tr
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.resume

/**
 * Signs in to Spotify in a web view (its own page: Seaglass never sees the password) and learns how the web
 * player asks for playlists, as on the iPhone (SpotifySession.swift). The sign-in stays in the web view's
 * cookies, which nothing else in Seaglass uses, so later imports don't ask for it again; "Esci da Spotify"
 * deletes them.
 *
 * The first time, Spotify's sign-in page is shown; later imports run on the already signed-in page behind a
 * "Lettura…" cover. From the player's traffic ([SpotifyHook]) this keeps the request headers (its token) and the
 * two queries it needs, then sends them from inside the page. Everything here runs on the main thread.
 */
object SpotifySession : SpotifyTransport {
    private const val PLAYER = "https://open.spotify.com"
    private const val HOME = "$PLAYER/"
    private const val LIBRARY = "$PLAYER/collection/playlists"
    /**
     * Spotify's own form with email and password. Without "allow_password" its page sends a code by email first, and
     * from here that was refused before any code went out ("Ops, qualcosa è andato storto": POST login/code/send, 400
     * internal_error), with no way on to the password. "Accesso senza password" in the form leads to the other ways in.
     */
    private val LOGIN = "https://accounts.spotify.com/login?allow_password=1&continue=" + Uri.encode(HOME)
    private const val SIGN_IN_TIME = 10 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _view = MutableStateFlow<WebView?>(null)
    /** The page, for the import's screen to show (or to keep under its cover: a page without a size doesn't load whole). */
    val view: StateFlow<WebView?> = _view

    private val _showsLogin = MutableStateFlow(false)
    /** Whether the page is Spotify's own sign-in (shown) or the player being read (covered). */
    val showsLogin: StateFlow<Boolean> = _showsLogin

    /** What this phone's web view calls itself, kept to go back to it (see [asComputer]). */
    private var ownAgent: String? = null
    private var ownMetadata: UserAgentMetadata? = null

    private var traffic = PlayerTraffic()
    /** The library was just asked for: what the page before is still saying isn't the new one's. */
    private var opening = false
    private val replies = HashMap<Int, CompletableDeferred<SpotifyResponse>>()
    private var lastReply = 0
    /** Changes whenever the page goes somewhere: the time to look whether someone signed in. */
    private val moves = MutableStateFlow(0)
    /** The host of the last page that loaded whole, until the next one starts. */
    private var landed: String? = null
    /** A page was asked for and nothing of it has come yet; or it failed, and why. */
    private var pending = false
    private var failure: String? = null
    /** The last page's HTTP error, for the error's text. */
    private var refusal: Int? = null

    /** The page went elsewhere, or lost the network, with a request on its way. */
    private class Interrupted : IOException()

    /** Android closed the page while it was needed (see [Client.onRenderProcessGone]). */
    private fun gone() = SpotifyException("the page was closed")

    // MARK: The page

    /** The text for a phone whose web view is missing or too old to be read. */
    private fun outdated() = IOException(tr("Per importare da Spotify serve Android System WebView aggiornato: aggiornalo dal Play Store e riprova."))

    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    private fun open(context: Context): WebView {
        _view.value?.let { return it }
        val view = try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
            ) throw outdated()
            // The activity is lent by the import's screen (see [show]), so that a rotation doesn't lose the page.
            WebView(MutableContextWrapper(context.applicationContext))
        } catch (e: IOException) {
            throw e
        } catch (_: RuntimeException) {
            // No web view on this phone, or one being updated right now.
            throw outdated()
        }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            ownAgent = userAgentString
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) ownMetadata = WebSettingsCompat.getUserAgentMetadata(view.settings)
        view.webViewClient = Client()
        WebViewCompat.addWebMessageListener(view, SpotifyHook.HANDLER, setOf(PLAYER)) { _, message, _, mainFrame, _ ->
            if (!mainFrame || message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            val into = traffic
            message.data?.let { scope.launch { received(it, into) } }
        }
        WebViewCompat.addDocumentStartJavaScript(view, SpotifyHook.SCRIPT, setOf(PLAYER))
        _view.value = view
        return view
    }

    /**
     * Whether the page takes this for a computer: only the player, which on a phone asks to open Spotify's app instead of
     * playing. Spotify's sign-in gets the web view's own name: it looks at who is asking, and a name that doesn't fit the
     * phone is a reason to refuse.
     */
    @SuppressLint("RequiresFeature")
    private fun asComputer(view: WebView, computer: Boolean) {
        val agent = ownAgent ?: return
        view.settings.userAgentString = if (computer) desktopAgent(agent) else agent
        // Only read, and so only there, where the web view can change it.
        val metadata = ownMetadata ?: return
        WebSettingsCompat.setUserAgentMetadata(
            view.settings, if (computer) UserAgentMetadata.Builder(metadata).setMobile(false).setPlatform("Linux").build() else metadata,
        )
    }

    /** Puts the page into [container], a view of the import's screen. */
    fun show(container: ViewGroup) {
        val view = _view.value ?: return
        if (view.parent === container) return
        (view.parent as? ViewGroup)?.removeView(view)
        // The sign-in page's menus and the password manager need the activity.
        (view.context as? MutableContextWrapper)?.baseContext = container.context
        container.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** The screen showing the page is going away: only if the page is still in it (a rotation's new screen may have it already). */
    fun release(container: ViewGroup) {
        val view = _view.value ?: return
        if (view.parent !== container) return
        container.removeView(view)
        (view.context as? MutableContextWrapper)?.baseContext = container.context.applicationContext
    }

    /** Closes the page (it would keep running, and show up as a Spotify device). The sign-in stays in the cookies. */
    fun close() {
        _showsLogin.value = false
        traffic = PlayerTraffic()
        opening = false
        landed = null
        pending = false
        failure = null
        refusal = null
        interrupt()
        val view = _view.value ?: return
        _view.value = null
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.destroy()
    }

    // MARK: Signing in

    /** Spotify's session cookie: there once someone is signed in (it may have expired since). */
    val isSignedIn: Boolean
        get() = runCatching { CookieManager.getInstance().getCookie(HOME) }.getOrNull().orEmpty()
            .split(';').any { it.trim().startsWith("sp_dc=") }

    /** Forgets the Spotify sign-in: the cookies and everything else its pages kept. */
    suspend fun signOut() {
        close()
        runCatching {
            suspendCancellableCoroutine { done -> CookieManager.getInstance().removeAllCookies { done.resume(Unit) } }
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        }
    }

    /** Returns a reader for the user's playlists, asking them to sign in first when needed ([signIn] false: never). [status] gets short texts for the screen. */
    suspend fun connect(context: Context, signIn: Boolean = true, status: (String) -> Unit): SpotifyWeb {
        if (!signIn && !isSignedIn) throw SpotifyLoginCancelled()
        val view = open(context)
        if (!isSignedIn) {
            _showsLogin.value = true
            try {
                status(tr("Completa l'accesso a Spotify qui sotto."))
                asComputer(view, false)
                view.loadUrl(LOGIN)
                withTimeoutOrNull(SIGN_IN_TIME) { moves.first { isSignedIn || _view.value == null } } ?: throw SpotifyLoginCancelled()
                if (_view.value == null) throw gone()
                land()
                CookieManager.getInstance().flush()
            } finally {
                _showsLogin.value = false
            }
        }
        status(tr("Lettura delle playlist da Spotify…"))
        asComputer(view, true)
        return capture()
    }

    /**
     * The session's cookie comes before Spotify's own way back to its player: cut short by the library's page, that player
     * may open as for nobody. Goes on after 15 s, wherever the page is; a question asked on the way stays in sight.
     */
    private suspend fun land() {
        poll(15_000) {
            if (host() == Uri.parse(PLAYER).host) _showsLogin.value = false
            landed.takeIf { it == Uri.parse(PLAYER).host }
        }
    }

    private fun host(): String? = _view.value?.url?.let(Uri::parse)?.host

    // MARK: Learning the player's queries

    /** Opens the library and one playlist in the web player, noting its token and queries. */
    private suspend fun capture(): SpotifyWeb {
        val since = SystemClock.elapsedRealtime()
        val library = awaitLibrary({
            if (_view.value == null) throw gone()
            // Without a network there's nothing to wait for.
            if (failure != null && !isOnline()) throw unreachable()
            traffic
        }, arrived = { !pending && failure == null }) {
            traffic = PlayerTraffic()
            opening = true
            load(LIBRARY)
        }
        if (library == null && (pending || failure != null)) throw unreachable()
        if (library == null) throw SpotifyException("libraryV3: not sent by the player (${state((SystemClock.elapsedRealtime() - since) / 1000)})")
        settle()
        // The query for a playlist's songs only runs when a playlist opens: open the first one.
        val first = SpotifyWeb(this, traffic.headers, library, null).playlists().firstOrNull()
        return SpotifyWeb(this, traffic.headers, library, first?.let { learnPlaylist(it.uri.substringAfterLast(':')) })
    }

    /** Where the player was when it was given up, for the error's text: a photo of the screen then says why. */
    private fun state(seconds: Long): String {
        val view = _view.value
        val place = view?.url?.let(Uri::parse)?.let { if (it.host == Uri.parse(PLAYER).host) it.path else it.host }.orEmpty()
        return "${traffic.summary}; ${place.take(40)} ${view?.progress ?: 0}% ${seconds}s${refusal?.let { " HTTP $it" }.orEmpty()}"
    }

    /** Spotify's page never came, whatever the reason: that is for whoever holds the phone to look at, with what is known of its network. */
    private fun unreachable() =
        IOException(tr("La pagina di Spotify non si apre (%@). Controlla la connessione e riprova.", (failure ?: "no answer") + ", " + network()))

    private fun connectivity(): ConnectivityManager? = _view.value?.context?.applicationContext?.getSystemService(ConnectivityManager::class.java)

    /** Whether Android found the internet behind the network it's on. */
    private fun isOnline(): Boolean = runCatching {
        connectivity()?.let { it.getNetworkCapabilities(it.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
    }.getOrNull() ?: false

    /** The kind of network, and what of it can keep a page from coming: never its name. */
    private fun network(): String = runCatching {
        val manager = connectivity() ?: return "?"
        val active = manager.activeNetwork
        val can = manager.getNetworkCapabilities(active) ?: return "no network"
        val kinds = listOf(NetworkCapabilities.TRANSPORT_WIFI to "Wi-Fi", NetworkCapabilities.TRANSPORT_CELLULAR to "mobile", NetworkCapabilities.TRANSPORT_VPN to "VPN")
        listOfNotNull(
            kinds.filter { can.hasTransport(it.first) }.joinToString("+") { it.second }.ifEmpty { "network" },
            "without internet".takeUnless { can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) },
            "private DNS".takeIf { manager.getLinkProperties(active)?.isPrivateDnsActive == true && manager.getLinkProperties(active)?.privateDnsServerName != null },
        ).joinToString(", ")
    }.getOrDefault("?")

    private suspend fun learnPlaylist(id: String): PathfinderOperation? {
        repeat(2) {
            load(HOME + "playlist/" + Uri.encode(id))
            val playlist = poll(30_000) { traffic.playlist }
            // (Asked for again when nothing of the page came: see [awaitLibrary].)
            if (playlist != null || !pending) {
                // The player is still loading the playlist: a request sent now is lost when the page moves on.
                settle()
                return playlist
            }
        }
        return null
    }

    /** A reader for the public playlist [id], without signing in: the emulator's check of everything after the sign-in (see AppRoot). */
    suspend fun connectToPublic(context: Context, id: String): SpotifyWeb {
        asComputer(open(context), true)
        traffic = PlayerTraffic()
        val playlist = learnPlaylist(id) ?: throw SpotifyException("fetchPlaylist: not sent by the player")
        return SpotifyWeb(this, traffic.headers, null, playlist)
    }

    private fun load(address: String) {
        val view = _view.value ?: throw gone()
        pending = true
        failure = null
        refusal = null
        view.loadUrl(address)
    }

    /** Waits (up to 20 s) until the page has stopped loading for a second. Gives up quietly at the deadline. */
    private suspend fun settle() {
        var idle = 0
        poll(20_000) {
            idle = if ((_view.value ?: throw gone()).progress < 100) 0 else idle + 1
            if (idle >= 5) true else null
        }
    }

    /** Checks every 250 ms until [found] returns a value; null after [time] ms. */
    private suspend fun <T : Any> poll(time: Long, found: () -> T?): T? = withTimeoutOrNull(time) {
        var value = found()
        while (value == null) {
            if (_view.value == null) throw gone()
            delay(250)
            value = found()
        }
        value
    }

    // MARK: Talking to the page

    /** Sent from the signed-in page itself, so it is exactly what the player would send. */
    override suspend fun send(request: SpotifyRequest): SpotifyResponse {
        repeat(3) {
            try {
                return ask(request)
            } catch (_: Interrupted) {
                settle()
            }
        }
        throw SpotifyException("no answer from the page")
    }

    private suspend fun ask(request: SpotifyRequest): SpotifyResponse = withContext(Dispatchers.Main.immediate) {
        val view = _view.value ?: throw gone()
        val number = ++lastReply
        val reply = CompletableDeferred<SpotifyResponse>()
        replies[number] = reply
        try {
            val json = JSONObject().put("method", request.method).put("url", request.url).put("headers", JSONObject(request.headers)).put("body", request.body ?: JSONObject.NULL)
            view.evaluateJavascript(SpotifyHook.SEND + "(" + json + ", " + number + ")", null)
            withTimeoutOrNull(30_000) { reply.await() } ?: throw Interrupted()
        } finally {
            replies.remove(number)
        }
    }

    /** A message from the page: a query the player sent, or the answer to one of ours. */
    private suspend fun received(text: String, into: PlayerTraffic) {
        // An answer can hold a hundred songs: read off the main thread.
        val message = withContext(Dispatchers.Default) { runCatching { JSONObject(text) }.getOrNull() } ?: return
        if (message.has("reply")) {
            val reply = replies[message.optInt("reply")] ?: return
            if (message.has("status")) {
                reply.complete(SpotifyResponse(message.optInt("status"), message.optDouble("retryAfter").takeUnless(Double::isNaN), message.optString("body")))
            } else {
                reply.completeExceptionally(Interrupted())
            }
            return
        }
        val headers = message.optJSONObject("headers") ?: JSONObject()
        val body = if (message.isNull("body")) null else message.optString("body")
        into.note(message.optString("url"), headers.keys().asSequence().associateWith { headers.optString(it) }, body)
    }

    private fun interrupt() {
        replies.values.toList().forEach { it.completeExceptionally(Interrupted()) }
    }

    private class Client : WebViewClient() {
        /** Only web pages: Spotify's own pages try to open its app (spotify:, intent:), which would leave Seaglass. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.url.scheme?.lowercase() !in setOf("https", "about", "blob", "data")

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            interrupt()
            landed = null
            pending = false
            if (opening) {
                opening = false
                traffic = PlayerTraffic()
            }
            moves.value++
        }

        override fun onPageFinished(view: WebView, url: String?) {
            landed = url?.let(Uri::parse)?.host
            moves.value++
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            moves.value++
        }

        /** (Of the page itself: the many small failures inside it are its own.) */
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failure = error.description?.toString()?.take(40) ?: "error ${error.errorCode}"
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame) refusal = response.statusCode
        }

        /** Android closed the page's process (short of memory, or it crashed): without this it would close Seaglass too, and the music with it. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (_view.value === view) close() else view.destroy()
            moves.value++
            return true
        }
    }
}

/** A desktop browser's name, with this web view's own version: with a phone's, Spotify's page asks to open the app instead of playing. */
internal fun desktopAgent(own: String): String {
    val version = Regex("""Chrome/([\d.]+)""").find(own)?.groupValues?.get(1) ?: "140.0.0.0"
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version Safari/537.36"
}
