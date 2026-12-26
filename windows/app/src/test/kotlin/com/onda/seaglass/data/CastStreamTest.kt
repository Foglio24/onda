package com.onda.seaglass.data

import com.onda.seaglass.data.Streams.AudioQuality
import com.onda.seaglass.data.Streams.Rendition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which of a song's renditions goes to a Google Cast device. */
class CastStreamTest {
    private val aac = Rendition("aac", "audio/mp4; codecs=\"mp4a.40.2\"", 129_000)
    private val better = Rendition("better", "audio/mp4; codecs=\"mp4a.40.2\"", 256_000)
    private val light = Rendition("light", "audio/mp4; codecs=\"mp4a.40.5\"", 48_000)
    private val opus = Rendition("opus", "audio/webm; codecs=\"opus\"", 160_000)
    private val dolby = Rendition("dolby", "audio/mp4; codecs=\"ec-3\"", 384_000)

    @Test
    fun aacAtTheQualityChosen() {
        val all = listOf(dolby, opus, light, better, aac)
        assertEquals(better, Streams.chooseForCast(all, AudioQuality.MAX))
        assertEquals(aac, Streams.chooseForCast(all, AudioQuality.HIGH))
        assertEquals(light, Streams.chooseForCast(all, AudioQuality.MEDIUM))
        assertEquals(light, Streams.chooseForCast(all, AudioQuality.LOW))
        assertEquals(aac, Streams.chooseForCast(listOf(dolby, opus, aac), AudioQuality.MAX), "whatever the bitrate, AAC comes before Opus")
    }

    @Test
    fun opusOnlyWithNothingElseAndNeverDolby() {
        assertEquals(opus, Streams.chooseForCast(listOf(dolby, opus), AudioQuality.MAX))
        assertNull(Streams.chooseForCast(listOf(dolby), AudioQuality.MAX))
    }
}
