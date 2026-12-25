package com.onda.seaglass

import android.os.Looper
import com.onda.seaglass.data.ListenEvent
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.toJson
import com.onda.seaglass.model.Track
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** A log grown full: its oldest plays move to the archive, and the recap still finds them all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ListeningLogCheck {
    private fun until(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            Thread.sleep(5)
        }
        assertTrue(condition())
    }

    @Test
    fun nothingIsLostWhenTheLogIsFull() {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.filesDir, "listening.json")
        // As an earlier version left it: full.
        val before = (1..3200).map { ListenEvent("v$it", "Artista", it * 1000L, 100.0, 200.0, false, "Brano $it") }
        file.writeText(JSONArray(before.map { it.toJson() }).toString())
        ListeningLog.init(context)
        assertEquals("read as it was", before, ListeningLog.events.value)
        ListeningLog.start(Track("nuovo", "Nuovo", listOf("Artista"), duration = 200.0), resuming = false)
        until { ListeningLog.events.value.size == 3000 }
        assertEquals("nuovo", ListeningLog.events.value.last().videoId)
        val all = runBlocking { ListeningLog.everything() }
        assertEquals("every play, once, in order", before.map { it.videoId } + "nuovo", all.map { it.videoId })
        until { JSONArray(file.readText()).length() == 3000 }
        ListeningLog.remove(setOf("v1", "v3200"))
        assertEquals("removed from the history: from the archive too", 3199, runBlocking { ListeningLog.everything() }.size)
        ListeningLog.remove()
        assertEquals(0, runBlocking { ListeningLog.everything() }.size)
    }
}
