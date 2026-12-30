package com.onda.seaglass

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.onda.seaglass.account.SecureStore
import com.onda.seaglass.core.Http
import com.onda.seaglass.core.L10n
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.ListenBrainz
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.data.Recommendations
import com.onda.seaglass.playback.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class SeaglassApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.SCREENSHOT_AUDIO) com.onda.seaglass.playback.ScreenshotAudio.init(this)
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
        com.onda.seaglass.data.PodcastLibrary.init(File(filesDir, "library/podcasts.json"))
        // Before the account, which keeps the playlists' links to Spotify too.
        com.onda.seaglass.spotify.SpotifySync.init(File(filesDir, "library/spotify-links.json"), com.onda.seaglass.spotify.SpotifyPageReader(this))
        com.onda.seaglass.account.Account.init(this)
        // After the account: Last.fm keeps its secret and session in the SecureStore it sets up.
        com.onda.seaglass.data.LastFM.init(this)
        connectListenBrainz()
        com.onda.seaglass.data.Downloads.init(this)
        // New versions of the app: the twice-daily check and the notifications' channel.
        com.onda.seaglass.data.SelfUpdate.init(this)
        // "Nuove uscite": its daily look, only once the user turns it on.
        com.onda.seaglass.data.NewReleases.init(this)
        // The phone's own music, read only if the user has allowed it.
        com.onda.seaglass.data.LocalMusic.init(this)
        com.onda.seaglass.recognition.RecognizedSongs.init(File(filesDir, "recognized-songs.json"))
        com.onda.seaglass.data.NewSongDownloads.init(File(filesDir, "library/kept-playlists.json"), com.onda.seaglass.data.Downloads.forNewSongs)
        Recommendations.init(this)
        com.onda.seaglass.playback.automix.AutoMixLibrary.init(this)
        PlayerController.init(this)
    }

    /** ListenBrainz's token is in the SecureStore too, read away from the main thread. */
    private fun connectListenBrainz() {
        val preferences = getSharedPreferences("seaglass", MODE_PRIVATE)
        val settings = object : ListenBrainz.Store {
            override fun get(key: String) = preferences.getString(key, null)
            override fun set(key: String, value: String?) = preferences.edit().putString(key, value).apply()
        }
        val secrets = object : ListenBrainz.Store {
            override fun get(key: String) = SecureStore.get(key)
            override fun set(key: String, value: String?) = SecureStore.set(key, value)
        }
        CoroutineScope(Dispatchers.IO).launch {
            ListenBrainz.init(File(filesDir, "listenbrainz-pending.json"), settings, secrets, "Seaglass (Android)", BuildConfig.VERSION_NAME)
            ListenBrainz.start()
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
            .crossfade(true)
            .build()
}
