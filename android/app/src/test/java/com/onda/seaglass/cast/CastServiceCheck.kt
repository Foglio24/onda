package com.onda.seaglass.cast

import android.app.Application
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlaybackService
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.playback.SleepTimer
import com.onda.seaglass.playback.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The service with its real session, while the music goes to a made-up Google Cast device and comes back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(UnstableApi::class)
class CastServiceCheck {
    private class Device : CastReceiver {
        val told = mutableListOf<String>()
        var song: CastSong? = null
        var next: CastSong? = null
        override fun load(song: CastSong, position: Double, playing: Boolean) {
            told += "load ${song.track.videoId} ${position.toInt()} $playing"
            this.song = song
            next = null
        }
        override fun follow(song: CastSong?) { next = song }
        override fun play() { told += "play" }
        override fun pause() { told += "pause" }
        override fun seek(position: Double) { told += "seek ${position.toInt()}" }
        override fun refresh() = Unit
    }

    private val app = RuntimeEnvironment.getApplication() as Application
    private lateinit var service: ServiceController<PlaybackService>
    private val place = GoogleCast.Place("tv", "Salotto")
    private val device = Device()

    /** What everyone reaches: the session's player. */
    private val player: Player get() = PlaybackService::class.java.getDeclaredField("session").apply { isAccessible = true }
        .get(service.get()).let { (it as androidx.media3.session.MediaSession).player }

    @Before
    fun begin() {
        PlayerController.init(app)
        Prefs.setAutoRadio(false)
        service = Robolectric.buildService(PlaybackService::class.java).create()
    }

    @After
    fun end() {
        SleepTimer.set(null)
        runCatching { service.destroy() }
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()
    private fun song(id: String) = Track(id, "Brano $id", listOf("Artista"), duration = 60.0).toMediaItem()
    private fun queue(player: Player) = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }

    private fun there(playing: Boolean = true) {
        GoogleCast.begin(place, device, playing) { CastLink("https://example.org/${it.videoId}", "audio/mp4", CastDeck.seconds() + 3600) }
        settle()
        says(if (playing) CastState.PLAYING else CastState.PAUSED, player.currentPosition / 1000.0)
    }

    private fun says(state: CastState, position: Double, idle: CastIdle? = null, song: CastSong? = device.song) {
        (deck as CastDeck).heard(CastStatus(song!!.id, state, idle, position, 60.0))
        settle()
    }

    private val deck: Player get() = PlaybackService::class.java.getDeclaredField("player").apply { isAccessible = true }.get(service.get()) as Player

    @Test
    fun thereAndBack() {
        val here = player
        here.setMediaItems(listOf(song("a"), song("b"), song("c")), 1, 20_000)
        here.repeatMode = Player.REPEAT_MODE_ALL
        there()
        assertTrue(GoogleCast.inUse)
        assertEquals("Salotto", GoogleCast.state.value.place?.name)
        assertEquals(listOf("load b 20 true"), device.told)
        assertEquals(listOf("a", "b", "c"), queue(player))
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
        assertTrue(player.isPlaying)
        assertFalse("the phone is silent", here.isPlaying)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
        player.addMediaItem(song("d"))
        player.pause()
        assertEquals("pause", device.told.last())
        player.seekTo(40_000)
        GoogleCast.disconnect()
        settle()
        assertFalse(GoogleCast.inUse)
        assertNull(GoogleCast.state.value.place)
        assertEquals(listOf("a", "b", "c", "d"), queue(player))
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(40_000, player.currentPosition)
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
        assertFalse("paused there, it stays so", player.playWhenReady)
    }

    @Test
    fun itGoesOnHereWhenItPlayedThere() {
        player.setMediaItems(listOf(song("a"), song("b")))
        there()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(12))
        GoogleCast.disconnect()
        assertTrue(player.playWhenReady)
        assertEquals(12_000, player.currentPosition)
    }

    @Test
    fun aLostDeviceLeavesItWaitingHere() {
        player.setMediaItems(listOf(song("a"), song("b")))
        there()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(7))
        GoogleCast.lost()
        assertFalse(player.playWhenReady)
        assertEquals(7_000, player.currentPosition)
        assertEquals(0, player.currentMediaItemIndex)
        // Not even a song that can't be loaded now moves the queue on.
        repeat(20) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(200))
            settle()
        }
        assertEquals(0, player.currentMediaItemIndex)
    }

    @Test
    fun theSleepTimerReachesIt() {
        player.setMediaItems(listOf(song("a"), song("b")))
        there()
        SleepTimer.set(-1)
        settle()
        assertNull("nothing after the song", device.next)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(60))
        says(CastState.IDLE, 0.0, CastIdle.FINISHED)
        assertFalse(player.playWhenReady)
        assertNull("the timer is over", SleepTimer.left.value)
        player.play()
        settle()
        assertEquals("load b 0 true", device.told.last())
        says(CastState.PLAYING, 0.0)
        SleepTimer.set(1)
        settle()
        repeat(65) {
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            settle()
        }
        assertFalse(player.playWhenReady)
        assertEquals("pause", device.told.last())
    }

    @Test
    fun aFileOfThePhoneIsPassedOver() {
        player.setMediaItems(listOf(song("local:1"), song("b")))
        val said = mutableListOf<String>()
        val listening = CoroutineScope(Dispatchers.Main.immediate).launch { GoogleCast.notices.collect(said::add) }
        GoogleCast.begin(place, device, playing = true)
        settle()
        listening.cancel()
        assertEquals("I file del dispositivo non si possono trasmettere.", said.first())
        assertEquals("the next one is asked for", 1, player.currentMediaItemIndex)
    }

    @Test
    fun theServiceEndsAndSoDoesTheMusicThere() {
        player.setMediaItems(listOf(song("a")))
        there()
        service.destroy()
        assertFalse(GoogleCast.inUse)
        assertNull(GoogleCast.state.value.place)
    }
}
