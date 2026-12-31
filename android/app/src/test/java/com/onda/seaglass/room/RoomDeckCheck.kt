package com.onda.seaglass.room

import android.app.Application
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.RoomDeck
import com.onda.seaglass.playback.toMediaItem
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.math.abs

/**
 * "Ascolta insieme" on the app's own kind of player: two ExoPlayers (silent songs of a minute, on Robolectric's clock)
 * joined by [RoomDeck] and [RoomBrain], with a connection that only passes messages on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(UnstableApi::class)
class RoomDeckCheck {
    private val app = RuntimeEnvironment.getApplication() as Application
    private val phones = mutableListOf<Phone>()

    private fun song(index: Int) = Track("song${"%07d".format(index)}", "Brano $index", listOf("Artista"), duration = 60.0)
    private fun here() = SystemClock.elapsedRealtime() / 1000.0

    private object Silence : MediaSource.Factory {
        override fun createMediaSource(mediaItem: MediaItem): MediaSource =
            SilenceMediaSource.Factory().setDurationUs(60_000_000).createMediaSource().apply { updateMediaItem(mediaItem) }
        override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = this
        override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = this
        override fun getSupportedTypes() = intArrayOf(C.CONTENT_TYPE_OTHER)
    }

    /** Takes the sound as an audio output would, and plays it nowhere: the player's own clock tells the time. */
    private class Deaf : BaseRenderer(C.TRACK_TYPE_AUDIO) {
        private val buffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
        private var waiting = false
        private var ended = false

        override fun getName() = "Deaf"
        override fun supportsFormat(format: Format) = RendererCapabilities.create(C.FORMAT_HANDLED)
        override fun isReady() = true
        override fun isEnded() = ended
        override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) { waiting = false; ended = false }
        override fun onStreamChanged(formats: Array<out Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) { ended = false }

        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            while (!ended) {
                if (!waiting) {
                    buffer.clear()
                    when (readSource(formatHolder, buffer, 0)) {
                        C.RESULT_FORMAT_READ -> continue
                        C.RESULT_NOTHING_READ -> return
                    }
                    if (buffer.isEndOfStream) { ended = isCurrentStreamFinal; return }
                    waiting = true
                }
                if (buffer.timeUs > positionUs + 300_000) return
                waiting = false
            }
        }
    }

    private inner class Phone(val name: String) : RoomWire {
        val player = ExoPlayer.Builder(app, { _, _, _, _, _ -> arrayOf<Renderer>(Deaf()) }, Silence)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        /** Times the music went to another place, songs following one another aside. */
        var jumps = 0
        var audibleMixPosition: Pair<Int, Double>? = null
        val deck: RoomDeck = RoomDeck(
            player, pausesHere = { brain.pauseForMe(it, here()) }, transitionPosition = { audibleMixPosition },
        )
        val brain: RoomBrain by lazy { RoomBrain(deck, this) }
        var id = 0

        init {
            phones += this
            player.addListener(object : Player.Listener {
                override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                    if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION && reason != Player.DISCONTINUITY_REASON_REMOVE) jumps++
                }
            })
        }

        val position get() = player.currentPosition / 1000.0
        val title get() = player.currentMediaItem?.mediaMetadata?.title?.toString()

        override fun connect(code: String) = later { brain.opened(here()) }
        override fun drop() = Unit
        override fun send(text: String) = later { receive(this, text) }
        fun hear(message: JSONObject) = later { brain.heard(message.toString(), here()) }
    }

    // MARK: A service that passes messages on, a twentieth of a second later

    private val pending = mutableListOf<Pair<Double, () -> Unit>>()
    private fun later(run: () -> Unit) { pending += here() + 0.05 to run }
    private var now: JSONObject? = null
    private var queue = JSONArray()
    private val time get() = 5_000_000.0 + here() * 1000
    private fun who() = JSONObject().put("host", 1).put("open", true)
        .put("people", JSONArray(phones.filter { it.id > 0 }.map { JSONObject().put("id", it.id).put("name", it.name).put("here", true) }))

    private fun receive(from: Phone, text: String) {
        if (text == "ping") return
        val message = JSONObject(text)
        when (message.getString("type")) {
            "hello" -> {
                from.id = phones.count { it.id > 0 } + 1
                val room = who().put("code", "ABC234").put("now", now ?: JSONObject.NULL).put("queue", queue)
                from.hear(JSONObject().put("type", "welcome").put("v", 1).put("you", from.id).put("key", "k").put("time", time).put("room", room))
            }
            "time" -> from.hear(JSONObject().put("type", "time").put("id", message.getLong("id")).put("time", time))
            "now" -> {
                message.optJSONArray("queue")?.let { queue = it }
                val said = message.put("rev", 1).put("videoId", queue.getJSONObject(message.getInt("index")).getString("videoId"))
                now = JSONObject(said.toString()).apply { remove("queue"); remove("type") }
                phones.filter { it !== from && it.id > 0 }.forEach { it.hear(said) }
            }
            "ask" -> phones.first { it.id == 1 }.hear(message.put("by", from.id))
        }
    }

    /** Lets [seconds] go by, the players' own threads keeping up. */
    private fun run(seconds: Double) {
        val end = here() + seconds
        var ticked = 0.0
        while (here() < end) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(10))
            shadowOf(android.os.Looper.getMainLooper()).idle()
            phones.forEach { shadowOf(it.player.playbackLooper).idle() }
            while (true) pending.firstOrNull { it.first <= here() }?.let { pending.remove(it); it.second() } ?: break
            if (here() - ticked >= 0.25) {
                ticked = here()
                phones.forEach { it.brain.tick(here()) }
            }
        }
    }

    private fun together(): Pair<Phone, Phone> {
        val anna = Phone("Anna")
        val bruno = Phone("Bruno")
        anna.player.setMediaItems(List(5) { song(it).toMediaItem() }, 1, 20_000)
        anna.player.prepare()
        anna.player.play()
        run(1.0)
        anna.brain.enter("ABC234", "Anna", "key", here())
        run(2.0)
        bruno.brain.enter("ABC234", "Bruno", null, here())
        run(6.0)
        return anna to bruno
    }

    private fun assertTogether(anna: Phone, bruno: Phone) {
        assertEquals(anna.title, bruno.title)
        assertEquals(anna.player.isPlaying, bruno.player.isPlaying)
        assertTrue("Anna ${anna.position}, Bruno ${bruno.position}", abs(anna.position - bruno.position) < 0.06)
    }

    @After
    fun end() = phones.forEach { it.player.release() }

    @Test
    fun twoPhonesPlayTheSameMoment() {
        val (anna, bruno) = together()
        assertTrue(anna.player.isPlaying)
        assertTogether(anna, bruno)
        assertEquals("the music already playing isn't touched", 0, anna.jumps)
        // The queue around the song changes, and what plays goes on.
        val before = bruno.jumps
        bruno.brain.ask(RoomAsk.Add(listOf(song(70))))
        bruno.brain.ask(RoomAsk.PlayNext(listOf(song(80))))
        run(2.0)
        assertEquals(7, bruno.player.mediaItemCount)
        assertEquals("Brano 80", bruno.player.getMediaItemAt(2).mediaMetadata.title)
        assertEquals("Brano 70", bruno.player.getMediaItemAt(3).mediaMetadata.title)
        assertEquals(before, bruno.jumps)
        assertEquals(0, anna.jumps)
        assertTogether(anna, bruno)
        // Into the next song.
        run(35.0)
        assertEquals("Brano 80", anna.title)
        assertTogether(anna, bruno)
        assertEquals(0, anna.jumps)
        assertEquals(before, bruno.jumps)
        // Each song goes at its own speed again once they're together.
        assertEquals(1f, anna.player.playbackParameters.speed)
        run(5.0)
        assertEquals(1f, bruno.player.playbackParameters.speed)
    }

    @Test
    fun theButtonsOfAGuestMoveBoth() {
        val (anna, bruno) = together()
        bruno.brain.ask(RoomAsk.Pause)
        assertFalse("heard at once", bruno.player.playWhenReady)
        run(1.0)
        assertFalse(anna.player.playWhenReady)
        assertTogether(anna, bruno)
        bruno.brain.ask(RoomAsk.Seek(42.0))
        run(1.0)
        assertEquals(42.0, anna.position, 0.01)
        bruno.brain.ask(RoomAsk.Play)
        run(3.0)
        assertTrue(anna.player.isPlaying)
        assertTogether(anna, bruno)
        bruno.brain.ask(RoomAsk.Next)
        run(3.0)
        assertEquals("Brano 2", anna.title)
        assertTogether(anna, bruno)
        bruno.brain.ask(RoomAsk.Jump(4, song(4).videoId))
        run(3.0)
        assertEquals("Brano 4", bruno.title)
        bruno.brain.ask(RoomAsk.Remove(3, song(3).videoId))
        bruno.brain.ask(RoomAsk.Start(listOf(song(50), song(51)), 1))
        run(3.0)
        assertEquals("Brano 51", anna.title)
        assertEquals(2, bruno.player.mediaItemCount)
        assertTogether(anna, bruno)
    }

    @Test
    fun aPhoneCallStopsOnePhoneAndThenItFindsTheOthers() {
        val (anna, bruno) = together()
        assertEquals(0, bruno.player.playbackSuppressionReason)
        focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        run(5.0)
        assertFalse(bruno.player.isPlaying)
        assertTrue(bruno.brain.info!!.pausedForMe)
        assertTrue(anna.player.isPlaying)
        val gap = anna.position - bruno.position
        assertTrue("$gap", gap > 4)
        focus(AudioManager.AUDIOFOCUS_GAIN)
        run(4.0)
        assertFalse(bruno.brain.info!!.pausedForMe)
        assertTrue(bruno.player.isPlaying)
        assertTogether(anna, bruno)
        // Headphones pulled out: silent here until the play button, which finds the others too.
        shadowOf(android.os.Looper.getMainLooper()).idle()
        anna.player.setHandleAudioBecomingNoisy(false)
        run(0.2)
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        run(3.0)
        assertFalse(bruno.player.playWhenReady)
        assertTrue(anna.player.isPlaying)
        assertTrue(bruno.brain.info!!.pausedForMe)
        bruno.brain.ask(RoomAsk.Play)
        run(4.0)
        assertTogether(anna, bruno)
        assertTrue(bruno.player.isPlaying)
    }

    @Test
    fun aPhoneThatOnlyShowsTheRoomLoadsNothing() {
        val anna = Phone("Anna")
        val bruno = Phone("Bruno")
        anna.player.setMediaItems(List(5) { song(it).toMediaItem() }, 1, 20_000)
        anna.player.prepare()
        anna.player.play()
        run(1.0)
        anna.brain.enter("ABC234", "Anna", "key", here())
        run(2.0)
        bruno.player.setMediaItems(listOf(song(9).toMediaItem()))
        bruno.player.prepare()
        bruno.player.play()
        run(1.0)
        bruno.brain.enter("ABC234", "Bruno", null, here(), listens = false)
        run(2.0)
        fun silent() {
            assertEquals(Player.STATE_IDLE, bruno.player.playbackState)
            assertFalse(bruno.player.playWhenReady)
        }
        silent()
        assertEquals("Brano 1", bruno.title)
        assertEquals(5, bruno.player.mediaItemCount)
        bruno.brain.ask(RoomAsk.Next)
        run(2.0)
        assertEquals("Brano 2", anna.title)
        assertEquals("Brano 2", bruno.title)
        bruno.brain.ask(RoomAsk.Add(listOf(song(70))))
        run(1.0)
        assertEquals("Brano 70", bruno.player.getMediaItemAt(3).mediaMetadata.title)
        silent()
        // A song later, and then heard here after all.
        run(62.0)
        assertEquals("Brano 70", bruno.title)
        silent()
        bruno.brain.setListens(true, here())
        run(5.0)
        assertTogether(anna, bruno)
        assertTrue(bruno.player.isPlaying)
        bruno.brain.setListens(false, here())
        silent()
        assertTrue(anna.player.isPlaying)
        // Its own music is there again once it leaves: the room's queue, stopped.
        bruno.brain.leave(here())
        bruno.deck.setPlaying(true)
        run(1.0)
        assertTrue(bruno.player.isPlaying)
    }

    /** What the system says to the last app that asked for the sound: Bruno's. */
    private fun focus(change: Int) {
        shadowOf(app.getSystemService(AudioManager::class.java)).lastAudioFocusRequest.audioFocusRequest.let { request ->
            val listener = request.javaClass.getDeclaredMethod("getOnAudioFocusChangeListener").invoke(request) as AudioManager.OnAudioFocusChangeListener
            listener.onAudioFocusChange(change)
        }
    }

    @Test
    fun roomTransportUsesTheAudibleSongWhenTheMutedPlayerHasMoved() {
        val (anna, bruno) = together()
        // The rendered file still has song 1 while the muted player prepares song 2.
        anna.player.seekTo(2, 500)
        anna.audibleMixPosition = 1 to 58.0
        assertEquals(1, anna.deck.look().index)
        anna.brain.ask(RoomAsk.Next)
        anna.audibleMixPosition = null
        run(6.0)
        assertEquals(2, anna.player.currentMediaItemIndex)
        assertTogether(anna, bruno)

        anna.audibleMixPosition = 1 to 58.0
        anna.brain.ask(RoomAsk.Seek(24.0))
        anna.audibleMixPosition = null
        run(6.0)
        assertEquals(1, anna.player.currentMediaItemIndex)
        assertTogether(anna, bruno)
    }

    @Test
    fun aRoomHasNoRepeatAndGivesItBack() {
        val anna = Phone("Anna")
        anna.player.setMediaItems(List(3) { song(it).toMediaItem() })
        anna.player.prepare()
        anna.player.repeatMode = Player.REPEAT_MODE_ONE
        anna.brain.enter("ABC234", "Anna", "key", here())
        run(1.0)
        assertEquals(Player.REPEAT_MODE_OFF, anna.player.repeatMode)
        anna.brain.leave(here())
        run(0.5)
        assertEquals(Player.REPEAT_MODE_ONE, anna.player.repeatMode)
        assertEquals("what was in the queue stays", 3, anna.player.mediaItemCount)
    }
}
