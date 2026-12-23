package com.onda.seaglass

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.L10n
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.playback.PlayerController

class SeaglassApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        // Before anything else, so a crash at launch is written down too.
        com.onda.seaglass.core.CrashLog.install(this)
        L10n.load(this)
        Prefs.init(this)
        com.onda.seaglass.data.RecentSearches.init(this)
        com.onda.seaglass.playback.Equalizer.init(this)
        com.onda.seaglass.playback.SoundSettings.init(this)
        com.onda.seaglass.data.Network.init(this)
        Library.init(this)
        com.onda.seaglass.data.ListeningLog.init(this)
        com.onda.seaglass.account.Account.init(this)
        // After the account: Last.fm keeps its secret and session in the SecureStore it sets up.
        com.onda.seaglass.data.LastFM.init(this)
        com.onda.seaglass.data.Downloads.init(this)
        // New versions of the app: the twice-daily check and the notifications' channel.
        com.onda.seaglass.data.SelfUpdate.init(this)
        // "Nuove uscite": its daily look, only once the user turns it on.
        com.onda.seaglass.data.NewReleases.init(this)
        // The phone's own music, read only if the user has allowed it.
        com.onda.seaglass.data.LocalMusic.init(this)
        Recommendations.init(this)
        com.onda.seaglass.playback.automix.AutoMixLibrary.init(this)
        PlayerController.init(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
            .crossfade(true)
            .build()
}
