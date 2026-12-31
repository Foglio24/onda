package com.onda.seaglass.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource

/** The screenshot APK uses this generated asset for every stream, including playback and downloads. */
@OptIn(UnstableApi::class)
internal object ScreenshotAudio {
    const val duration = 213.0
    const val firstMixId = "AutoMixA124"
    const val nextMixId = "AutoMixB132"
    const val karaokeId = "KaraokeTest"
    const val karaokeDuration = 180.0
    private lateinit var context: Context

    fun init(application: Context) {
        context = application.applicationContext
    }

    val source: DataSource.Factory = ResolvingDataSource.Factory({ AssetDataSource(context) }) { spec ->
        val file = when (spec.uri.host) {
            nextMixId -> "ci-audio-next.webm"
            karaokeId -> "ci-audio-karaoke.webm"
            else -> "ci-audio.webm"
        }
        spec.withUri(Uri.parse("asset:///$file"))
    }
}
