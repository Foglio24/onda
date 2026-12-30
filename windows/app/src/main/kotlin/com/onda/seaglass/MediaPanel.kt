package com.onda.seaglass

import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.Log
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * What Windows's media panel is told, line by line (see windows/media/media.cpp): the song when it changes, and where it
 * is when that isn't what the panel would work out by itself (played, paused, moved), or every few seconds, as Windows asks.
 */
internal class PanelNews {
    private var song: String? = null
    private var playing = false
    private var length = 0L
    private var position = 0.0
    private var at = 0L

    /** The lines for how things are at [now] (milliseconds of a clock that only goes on). Nothing is said until a song plays. */
    fun lines(track: Track?, isPlaying: Boolean, seconds: Double, duration: Double, now: Long): List<String> {
        if (track == null) return if (song == null) emptyList() else listOf("none").also { song = null }
        if (song == null && !isPlaying) return emptyList()
        val lines = mutableListOf<String>()
        val cover = track.resized(544)?.takeIf { it.startsWith("https://") }.orEmpty()
        val shown = listOf("song", track.title, track.artist, track.album.orEmpty(), cover).joinToString("\t", transform = ::plain)
        val changed = shown != song
        if (changed) lines += shown
        val milliseconds = (duration * 1000).toLong().coerceAtLeast(0)
        val expected = position + if (playing) (now - at) / 1000.0 else 0.0
        val told = !changed && isPlaying == playing && milliseconds == length && abs(seconds - expected) < 1 && (!isPlaying || now - at < EVERY)
        if (!told) {
            lines += "${if (isPlaying) "playing" else "paused"} ${(seconds * 1000).toLong().coerceAtLeast(0)} $milliseconds"
            playing = isPlaying
            length = milliseconds
            position = seconds
            at = now
        }
        song = shown
        return lines
    }

    /** The program started again knows nothing. */
    fun forget() {
        song = null
    }

    /** One line, whatever a title has in it. */
    private fun plain(text: String) = text.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(400)

    companion object {
        const val EVERY = 5_000L
    }
}

/**
 * The song in Windows's media panel (the volume flyout, the lock screen), with its buttons: seaglass-media.exe shows it,
 * started with the first song. Without the program (development), or when Windows refuses, there is only no panel.
 * [press] gets what the user pressed there.
 */
internal class MediaPanel(private val command: List<String>?, private val press: (String) -> Unit) : AutoCloseable {
    private val news = PanelNews()

    // On the worker: starting a program can take a while.
    private val worker = Executors.newSingleThreadExecutor { thread(start = false, isDaemon = true, name = "media-panel", block = it::run) }
    private var helper: Process? = null
    private var starts = 0

    fun show(track: Track?, isPlaying: Boolean, seconds: Double, duration: Double, now: Long = System.nanoTime() / 1_000_000) {
        if (command == null || worker.isShutdown) return
        runCatching { worker.execute { tell(track, isPlaying, seconds, duration, now) } }
    }

    private fun tell(track: Track?, isPlaying: Boolean, seconds: Double, duration: Double, now: Long) {
        if (starts > 0 && helper?.isAlive != true) {
            // It ended by itself: started again with what plays, a few times at most.
            if (starts >= MOST_STARTS) return
            news.forget()
        }
        val lines = news.lines(track, isPlaying, seconds, duration, now).ifEmpty { return }
        val helper = helper?.takeIf { it.isAlive } ?: start() ?: return
        runCatching {
            helper.outputStream.write(lines.joinToString("") { it + "\n" }.toByteArray())
            helper.outputStream.flush()
        }
    }

    private fun start(): Process? {
        starts++
        val started = command?.takeIf { File(it.first()).isFile }?.let { runCatching { ProcessBuilder(it).redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull() }
        helper = started
        if (started == null) {
            Log.warn("Media panel: its program didn't start")
            return null
        }
        thread(isDaemon = true, name = "media-panel-pressed") {
            runCatching {
                started.inputStream.bufferedReader().forEachLine { line ->
                    when {
                        line == "ready" -> Log.info("Media panel: Windows shows it")
                        line.startsWith("error") -> Log.warn("Media panel: $line")
                        else -> press(line)
                    }
                }
            }
        }
        return started
    }

    /** The app is closing: the program is over when this returns (an update couldn't replace it otherwise). */
    override fun close() {
        if (worker.isShutdown) return
        worker.execute {
            val ending = helper ?: return@execute
            runCatching { ending.outputStream.close() }
            if (!ending.waitFor(2, TimeUnit.SECONDS)) ending.destroyForcibly()
        }
        worker.shutdown()
        worker.awaitTermination(3, TimeUnit.SECONDS)
    }

    companion object {
        const val MOST_STARTS = 3

        /** Beside the app, where the installer puts it; null when run another way (development). */
        val installed: List<String>? =
            System.getProperty("compose.application.resources.dir")?.let { File(it, "seaglass-media.exe") }?.takeIf { it.isFile }?.let { listOf(it.path) }

        private var panel: MediaPanel? = null

        fun start() {
            val program = installed ?: return
            val panel = MediaPanel(program) { SwingUtilities.invokeLater { pressed(it) } }
            this.panel = panel
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                // (The position is told four times a second while a song plays, and not at all while it's paused.)
                combine(Player.state, Player.position) { state, _ -> state }.collect { state ->
                    panel.show(state.current, state.isPlaying, Player.position.value, state.duration)
                }
            }
        }

        fun shutdown() {
            panel?.close()
        }

        private fun pressed(what: String) {
            if (what.startsWith("seek ")) {
                what.substring(5).toLongOrNull()?.let { Player.seek(it / 1000.0) }
                return
            }
            // With the panel, Windows also hands it the keyboard's media keys, which the hook has taken already.
            if (WindowsIntegration.hookTookAMediaKey()) return
            when (what) {
                "play" -> if (!Player.state.value.isPlaying) Player.resume()
                "pause", "stop" -> Player.pause()
                "next" -> Player.next()
                "previous" -> Player.previous()
            }
        }
    }
}
