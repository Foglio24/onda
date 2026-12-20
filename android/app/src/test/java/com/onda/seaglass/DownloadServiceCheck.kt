package com.onda.seaglass

import android.content.Intent
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.playback.SeaglassDownloadService
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The download service as Android runs it: created, started and stopped. A download used to close
 * the app right here, on every phone, before a byte was read.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadServiceCheck {
    @Test
    fun theServiceStartsAndStops() {
        // What the app does as it starts (SeaglassApp).
        Downloads.init(RuntimeEnvironment.getApplication())
        val service = Robolectric.buildService(SeaglassDownloadService::class.java, Intent())
        service.create()
        service.startCommand(0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull("nothing to download, nothing in the foreground", shadowOf(service.get()).lastForegroundNotification)
        service.destroy()
    }
}
