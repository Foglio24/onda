package com.onda.seaglass

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.onda.seaglass.account.Account
import com.onda.seaglass.core.L10n
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.ui.AppRoot
import com.onda.seaglass.ui.Launch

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
        if (!signInCallback(intent)) launch.value = Launch.from(intent)
        allowScreenshots(launch.value)
        setContent { AppRoot(launch) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!signInCallback(intent)) launch.value = Launch.from(intent)
        allowScreenshots(launch.value)
    }

    /** CI's screenshot scenes show the Premium features at work, on the emulator only (see Account.screenshots). */
    private fun allowScreenshots(request: Launch?) {
        if (request?.scene == null) return
        val emulator = android.os.Build.HARDWARE in setOf("ranchu", "goldfish") || android.os.Build.PRODUCT.startsWith("sdk_gphone")
        if (emulator) Account.screenshots = true
    }

    override fun onStart() {
        super.onStart()
        com.onda.seaglass.data.Downloads.setVisible(true)
    }

    override fun onStop() {
        com.onda.seaglass.data.Downloads.setVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Back from the browser without signing in: "Accedi" can be tapped again.
        if (!returnedFromSignIn) Account.browserClosed()
        returnedFromSignIn = false
    }

    /** The account page's hand-back after signing in (`com.onda.player.auth:/callback`). */
    private fun signInCallback(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != "com.onda.player.auth") return false
        returnedFromSignIn = true
        Account.handleCallback(data.toString())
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
