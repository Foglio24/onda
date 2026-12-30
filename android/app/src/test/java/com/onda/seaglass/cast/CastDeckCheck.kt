package com.onda.seaglass.cast

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.IOException
import java.time.Duration

/** The player that stands for a Google Cast device ([CastDeck]), with a made-up device under it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(UnstableApi::class)
class CastDeckCheck {
    /** What the device was told, and the songs it has. */
    private class Device : CastReceiver {
        val told = mutableListOf<String>()
        var song: CastSong? = null
        var next: CastSong? = null
        var from = 0.0
        var plays = false

        override fun load(song: CastSong, position: Double, playing: Boolean) {
            told += "load ${song.track.videoId}"
            this.song = song
            next = null
            from = position
            plays = playing
        }
        override fun follow(song: CastSong?) { told += "follow ${song?.track?.videoId}"; next = song }
        override fun play() { told += "play"; plays = true }
        override fun pause() { told += "pause"; plays = false }
        override fun seek(position: Double) { told += "seek ${position.toInt()}"; from = position }
        override fun refresh() = Unit
    }

    private val device = Device()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lost = 0
    private var level: Double? = 0.5
    private val refused = mutableSetOf<String>()
    private val deck = CastDeck(
        Looper.getMainLooper(), device, scope,
        link = { if (it.videoId in refused) throw IOException("Niente") else CastLink("https://example.org/${it.videoId}", "audio/mp4", CastDeck.seconds() + 3600) },
        lost = { lost++ },
        volume = object : CastDeck.Volume {
            override val level get() = this@CastDeckCheck.level
            override val isFixed = false
            override fun set(level: Double) { this@CastDeckCheck.level = level }
        },
    )
    private val events = mutableListOf<String>()

    init {
        deck.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { events += "song ${mediaItem?.mediaId} $reason" }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { events += "plays $playWhenReady $reason" }
            override fun onIsPlayingChanged(isPlaying: Boolean) { events += "sounds $isPlaying" }
            override fun onPlayerError(error: PlaybackException) { events += "error ${error.cause?.message}" }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) events += "ended" }
        })
    }

    @After
    fun end() {
        deck.release()
        scope.cancel()
    }

    private fun song(id: String) = Track(id, "Brano $id", listOf("Artista"), duration = 60.0).toMediaItem()
    private fun passes(seconds: Long) = ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds))
    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    /** The device says how it's doing with a song it has. */
    private fun says(state: CastState, position: Double = device.from, idle: CastIdle? = null, song: CastSong? = device.song) {
        deck.heard(CastStatus(song!!.id, state, idle, position, 60.0))
        settle()
    }

    private fun given(vararg ids: String, index: Int = 0, position: Long = 0, playing: Boolean = true, repeat: Int = Player.REPEAT_MODE_OFF) {
        deck.take(ids.map(::song), index, position, playing, repeat)
        settle()
        if (device.song != null) says(if (playing) CastState.PLAYING else CastState.PAUSED)
        passes(5)
        events.clear()
        device.told.clear()
    }

    /** The song runs out and the one after it begins, as the device does by itself. */
    private fun goesOn() {
        val next = device.next!!
        device.song = next
        device.next = null
        device.from = 0.0
        passes(60)
        says(CastState.PLAYING, 0.0)
        passes(5)
    }

    private fun queue() = (0 until deck.mediaItemCount).map { deck.getMediaItemAt(it).mediaId }

    @Test
    fun theMusicIsTakenWhereItWas() {
        deck.take(listOf(song("a"), song("b"), song("c")), 1, 30_000, playing = true, repeatMode = Player.REPEAT_MODE_OFF)
        settle()
        assertEquals(listOf("load b"), device.told)
        assertEquals(30.0, device.from, 0.01)
        assertEquals(Player.STATE_BUFFERING, deck.playbackState)
        assertTrue(deck.playWhenReady)
        assertEquals(30_000, deck.currentPosition)
        says(CastState.PLAYING, 30.0)
        assertEquals(listOf("load b", "follow c"), device.told)
        assertTrue(deck.isPlaying)
        passes(2)
        assertEquals(32_000, deck.currentPosition)
        assertEquals(60_000, deck.duration)
        assertEquals("an episode's buttons, as on the phone", listOf(15_000L, 30_000L), listOf(deck.seekBackIncrement, deck.seekForwardIncrement))
        assertEquals(DeviceInfo.PLAYBACK_TYPE_REMOTE, deck.deviceInfo.playbackType)
        // Nothing new is played: the song was already counted.
        assertFalse(events.any { it.startsWith("song") && "AUTO" in it })
    }

    @Test
    fun onePauseOrSeekAndTheOther() {
        given("a", "b")
        deck.pause()
        assertFalse(deck.isPlaying)
        deck.seekTo(20_000)
        assertEquals(20_000, deck.currentPosition)
        deck.play()
        assertEquals(listOf("pause", "seek 20", "play"), device.told)
        // Paused from the television's own remote.
        passes(5)
        says(CastState.PAUSED, 25.0)
        assertFalse(deck.playWhenReady)
        assertEquals("plays false ${Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE}", events.last { it.startsWith("plays") })
        assertEquals(25_000, deck.currentPosition)
    }

    @Test
    fun songsFollowOneAnother() {
        given("a", "b", "c")
        assertEquals("b", device.next?.track?.videoId)
        goesOn()
        assertEquals(1, deck.currentMediaItemIndex)
        assertEquals(listOf("song b ${Player.MEDIA_ITEM_TRANSITION_REASON_AUTO}"), events.filter { it.startsWith("song") })
        assertEquals("c", device.next?.track?.videoId)
        goesOn()
        assertNull(device.next)
        passes(60)
        says(CastState.IDLE, 0.0, CastIdle.FINISHED)
        assertEquals(Player.STATE_ENDED, deck.playbackState)
        assertEquals("ended", events.last { it == "ended" })
        // The radio brings more songs, and goes on with them.
        deck.addMediaItems(listOf(song("d")))
        deck.seekToNextMediaItem()
        deck.prepare()
        deck.play()
        settle()
        assertEquals("d", device.song?.track?.videoId)
        assertTrue(device.plays)
        assertEquals("song d ${Player.MEDIA_ITEM_TRANSITION_REASON_SEEK}", events.last { it.startsWith("song") })
    }

    @Test
    fun theQueueChangesUnderIt() {
        given("a", "b", "c")
        deck.addMediaItem(1, song("x"))
        settle()
        assertEquals(listOf("a", "x", "b", "c"), queue())
        assertEquals("follow x", device.told.last())
        deck.moveMediaItem(1, 3)
        settle()
        assertEquals(listOf("a", "b", "c", "x"), queue())
        assertEquals("follow b", device.told.last())
        deck.replaceMediaItems(1, 4, listOf(song("c"), song("b")))
        settle()
        assertEquals(listOf("a", "c", "b"), queue())
        assertEquals("follow c", device.told.last())
        deck.removeMediaItem(1)
        settle()
        assertEquals("follow b", device.told.last())
        // The song itself goes on all along.
        assertFalse(device.told.any { it.startsWith("load") })
        assertFalse(events.any { it.startsWith("song") })
        assertTrue(deck.isPlaying)
        // The one playing is taken away: the one after it plays.
        deck.removeMediaItem(0)
        settle()
        assertEquals("load b", device.told.last())
        assertEquals(listOf("b"), queue())
    }

    @Test
    fun anotherQueue() {
        given("a", "b")
        deck.setMediaItems(listOf(song("p"), song("q")), 1, 10_000)
        deck.prepare()
        deck.play()
        settle()
        assertEquals("load q", device.told.last())
        assertEquals(10.0, device.from, 0.01)
        assertTrue(device.plays)
        assertEquals("song q ${Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED}", events.last { it.startsWith("song") })
        deck.clearMediaItems()
        settle()
        assertEquals(0, deck.mediaItemCount)
        assertEquals(Player.STATE_ENDED, deck.playbackState)
    }

    @Test
    fun nextPreviousAndJumps() {
        given("a", "b", "c", index = 1)
        deck.seekToNext()
        settle()
        assertEquals("load c", device.told.last())
        says(CastState.PLAYING)
        assertFalse(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM in deck.availableCommands)
        passes(10)
        // Past its first seconds: back to its start. Then to the one before.
        deck.seekToPrevious()
        assertEquals("seek 0", device.told.last())
        deck.seekToPrevious()
        settle()
        assertEquals("load b", device.told.last())
        deck.seekToDefaultPosition(0)
        settle()
        assertEquals("load a", device.told.last())
        assertEquals(0, deck.currentMediaItemIndex)
    }

    @Test
    fun repeated() {
        given("a", "b", repeat = Player.REPEAT_MODE_ONE)
        assertEquals("a", device.next?.track?.videoId)
        goesOn()
        assertEquals(0, deck.currentMediaItemIndex)
        assertEquals("song a ${Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT}", events.last { it.startsWith("song") })
        assertEquals("again and again", "a", device.next?.track?.videoId)
        deck.repeatMode = Player.REPEAT_MODE_ALL
        settle()
        assertEquals("b", device.next?.track?.videoId)
        goesOn()
        assertEquals("a", device.next?.track?.videoId)
        goesOn()
        assertEquals(0, deck.currentMediaItemIndex)
        deck.repeatMode = Player.REPEAT_MODE_OFF
        settle()
        assertEquals("b", device.next?.track?.videoId)
    }

    @Test
    fun theSleepTimerAtTheSongsEnd() {
        given("a", "b")
        deck.pausesAtSongEnd = true
        settle()
        assertEquals("follow null", device.told.last())
        passes(60)
        says(CastState.IDLE, 0.0, CastIdle.FINISHED)
        assertFalse(deck.playWhenReady)
        assertTrue("plays false ${Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM}" in events)
        assertFalse("ended" in events)
        assertEquals(0, deck.currentMediaItemIndex)
        // Off by then, as the timer sets itself; "play" goes on with the song after it.
        deck.pausesAtSongEnd = false
        deck.play()
        settle()
        assertEquals("load b", device.told.last())
        assertTrue(device.plays)
        assertEquals(1, deck.currentMediaItemIndex)
    }

    @Test
    fun aSongThatCantBeHadIsSaidAndCanBeSkipped() {
        given("a", "b", "c")
        refused += "b"
        deck.seekToNextMediaItem()
        settle()
        assertEquals("error Niente", events.last { it.startsWith("error") })
        assertEquals(Player.STATE_IDLE, deck.playbackState)
        assertTrue(deck.playWhenReady)
        deck.seekToNextMediaItem()
        deck.prepare()
        settle()
        assertEquals("load c", device.told.last())
        assertTrue(device.plays)
        assertNull(deck.playerError)
    }

    @Test
    fun theDeviceIsLost() {
        given("a", "b")
        passes(10)
        deck.heard(CastStatus("other", CastState.PLAYING, null, 0.0, null))
        settle()
        assertEquals(1, lost)
        // Where it was is still known, to go on from here.
        assertEquals(15_000, deck.currentPosition)
        assertEquals(0, deck.currentMediaItemIndex)
    }

    @Test
    fun stoppedAndTakenUpAgain() {
        given("a", "b")
        passes(5)
        deck.stop()
        assertEquals("pause", device.told.last())
        assertEquals(Player.STATE_IDLE, deck.playbackState)
        assertEquals(10_000, deck.currentPosition)
        deck.prepare()
        settle()
        assertEquals("load a", device.told.last())
        assertEquals(10.0, device.from, 0.01)
    }

    @Test
    fun aQueueNotStartedYet() {
        given("a", playing = false)
        deck.stop()
        deck.setMediaItems(listOf(song("p"), song("q")), 0, C.TIME_UNSET)
        assertEquals(Player.STATE_IDLE, deck.playbackState)
        deck.seekTo(1, 7_000)
        assertEquals("pause", device.told.lastOrNull() ?: "pause")
        deck.prepare()
        settle()
        assertEquals("load q", device.told.last())
        assertEquals(7.0, device.from, 0.01)
        assertFalse(device.plays)
        // An empty one plays the first songs it's given.
        deck.clearMediaItems()
        deck.addMediaItems(listOf(song("r")))
        settle()
        assertEquals("load r", device.told.last())
    }

    @Test
    fun itsVolume() {
        given("a")
        assertEquals(10, deck.deviceVolume)
        deck.increaseDeviceVolume(0)
        assertEquals(0.55, level!!, 0.001)
        deck.setDeviceVolume(20, 0)
        assertEquals(1.0, level!!, 0.001)
        level = 0.25
        deck.volumeChanged()
        assertEquals(5, deck.deviceVolume)
    }
}
