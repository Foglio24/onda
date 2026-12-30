package com.onda.seaglass

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.onda.seaglass.account.Account
import com.onda.seaglass.core.L10n
import com.onda.seaglass.data.SelfUpdate
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.playback.Widgets
import com.onda.seaglass.room.ListenTogether
import com.onda.seaglass.ui.AppRoot
import com.onda.seaglass.ui.Launch
import com.onda.seaglass.spotify.SpotifySync

class MainActivity : ComponentActivity() {
    /** What the app was opened for: the player, a link, or (for screenshots) a scene. */
    private val launch = mutableStateOf<Launch?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        L10n.load(this)
        PlayerController.connect()
        ListenTogether.startNearby(this)
        askedFor = open(intent)
        allowScreenshots(launch.value)
        // (Not when the system only makes the activity again.)
        if (savedInstanceState == null) ListenTogether.appOpened()
        setContent { AppRoot(launch) }
        updateRequest(intent)
        // Once, so a new version can be announced (never in CI's screenshot scenes).
        if (launch.value?.scene == null && SelfUpdate.shouldAskForNotifications()) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    /** Whether the intent asks for something: a sign-in's answer, the player, a link or a scene. */
    private fun open(intent: Intent?): Boolean {
        if (signInCallback(intent) || roomLink(intent)) return true
        launch.value = Launch.from(intent)
        return launch.value != null || intent?.getBooleanExtra(SelfUpdate.EXTRA_INSTALL, false) == true
    }

    /** The update notification's "tocca per aggiornare". */
    private fun updateRequest(intent: Intent?) {
        if (intent?.getBooleanExtra(SelfUpdate.EXTRA_INSTALL, false) == true) {
            intent.removeExtra(SelfUpdate.EXTRA_INSTALL)
            SelfUpdate.dismissNotification()
            SelfUpdate.installNow(null)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        askedFor = open(intent)
        allowScreenshots(launch.value)
        updateRequest(intent)
    }

    /** CI's screenshot scenes show the Premium features at work, on the emulator only (see Account.screenshots). */
    private fun allowScreenshots(request: Launch?) {
        if (request?.scene == null) return
        val emulator = android.os.Build.HARDWARE in setOf("ranchu", "goldfish") || android.os.Build.PRODUCT.startsWith("sdk_gphone")
        if (emulator) Account.screenshots = true
    }

    /** What onResume tells the account's welcome screen: opened (not just back from the browser or a dialog of the system), and for nothing in particular. */
    private var justOpened = false
    private var askedFor = false
    private var leftAt = 0L

    override fun onStart() {
        super.onStart()
        if (leftAt == 0L || SystemClock.elapsedRealtime() - leftAt > 5 * 60_000) justOpened = true
        com.onda.seaglass.playback.PlaybackService.appClosed = false
        PlayerController.connect()
        com.onda.seaglass.data.Downloads.setVisible(true)
        com.onda.seaglass.data.NewSongDownloads.appInFront()
        SelfUpdate.appOpened()
        ListenTogether.appInFront(true)
        SpotifySync.appInFront(true)
    }

    override fun onStop() {
        leftAt = SystemClock.elapsedRealtime()
        com.onda.seaglass.data.Downloads.setVisible(false)
        SelfUpdate.appClosed()
        ListenTogether.appInFront(false)
        SpotifySync.appInFront(false)
        // Back to the Home screen, where the widgets are: the theme or the language may be another now.
        Widgets.refresh(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Back from the browser without signing in: "Accedi" can be tapped again.
        if (!returnedFromSignIn) Account.browserClosed()
        returnedFromSignIn = false
        // Back from allowing Seaglass to install apps: the update the user asked for goes on.
        SelfUpdate.resumed()
        // The player, a link or the account page's answer comes first: the welcome waits for another time.
        if (justOpened && !askedFor) Account.appOpened()
        justOpened = false
        askedFor = false
    }

    /** The account page's hand-back after signing in (`com.onda.player.auth:/callback`). */
    private fun signInCallback(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != "com.onda.player.auth") return false
        returnedFromSignIn = true
        Account.handleCallback(data.toString())
        return true
    }

    /** A room's link (`seaglass://r/<code>`, from the room's page): it only opens the question whether to join. */
    private fun roomLink(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != ListenTogether.SCHEME) return false
        ListenTogether.invite(data.toString().take(100))
        // Asked once: the same intent comes back when the activity is made again.
        intent.data = null
        return true
    }

    private var returnedFromSignIn = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        L10n.load(this)
    }

    companion object {
        const val OPEN_PLAYER = "openPlayer"
    }
}
