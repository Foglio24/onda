package com.onda.seaglass.room

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The rooms nearby over this PC's Bluetooth: seaglass-nearby.exe (windows/nearby/nearby.cpp) says and hears them, and
 * runs only while there is something to say or to hear. [onMain] runs what it's given on the main thread.
 */
class HelperRadio(private val command: List<String>?, private val onMain: (() -> Unit) -> Unit) : NearbyRadio, AutoCloseable {
    override var heard: (String) -> Unit = {}
    override var changed: () -> Unit = {}
    override var problem: NearbyProblem? = null
        private set

    // On the main thread.
    private var code: String? = null
    private var listens = false

    // On the worker: starting a program can take a while.
    private val worker = Executors.newSingleThreadExecutor { thread(start = false, isDaemon = true, name = "nearby", block = it::run) }
    private var helper: Process? = null

    override fun announce(code: String?) {
        if (code == this.code) return
        this.code = code
        apply()
    }

    override fun listen(on: Boolean) {
        if (on == listens) return
        listens = on
        apply()
    }

    private fun apply() {
        val code = code
        val listens = listens
        if (worker.isShutdown) return
        worker.execute {
            if (code == null && !listens) return@execute stop()
            val helper = helper?.takeIf { it.isAlive } ?: start()
            runCatching {
                helper!!.outputStream.write("${if (code != null) "announce $code" else "quiet"}\n${if (listens) "scan" else "rest"}\n".toByteArray())
                helper.outputStream.flush()
            }
        }
    }

    private fun start(): Process? {
        val started = command?.takeIf { File(it.first()).isFile }?.let { runCatching { ProcessBuilder(it).redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull() }
        helper = started
        if (started == null) {
            onMain { became(NearbyProblem.MISSING) }
            return null
        }
        thread(isDaemon = true, name = "nearby-heard") {
            runCatching { started.inputStream.bufferedReader().forEachLine { line -> onMain { read(line) } } }
            // Ended by itself: until it's needed again, there's no Bluetooth.
            val fault = started.waitFor() != 0
            onMain { if (fault && !worker.isShutdown) became(NearbyProblem.MISSING) }
        }
        return started
    }

    private fun read(line: String) {
        val words = line.split(' ')
        when (words[0]) {
            "radio" -> became(
                when (words.getOrNull(1)) {
                    "on" -> null
                    "off" -> NearbyProblem.OFF
                    "denied" -> NearbyProblem.NOT_ALLOWED
                    else -> NearbyProblem.MISSING
                },
            )
            "heard" -> words.getOrNull(1)?.takeIf { RoomMessages.code(it) == it }?.let { heard(it) }
        }
    }

    private fun became(problem: NearbyProblem?) {
        if (problem == this.problem) return
        this.problem = problem
        changed()
    }

    /** It ends when nobody talks to it any more. */
    private fun stop() {
        val ending = helper ?: return
        helper = null
        runCatching { ending.outputStream.close() }
        if (!ending.waitFor(2, TimeUnit.SECONDS)) ending.destroyForcibly()
    }

    /** The app is closing: the program is over when this returns (an update couldn't replace it otherwise). */
    override fun close() {
        if (worker.isShutdown) return
        worker.execute(::stop)
        worker.shutdown()
        worker.awaitTermination(3, TimeUnit.SECONDS)
    }

    companion object {
        /** Beside the app, where the installer puts it; null when run another way (development). */
        val installed: List<String>? = System.getProperty("compose.application.resources.dir")?.let { File(it, "seaglass-nearby.exe") }?.takeIf { it.isFile }?.let { listOf(it.path) }
    }
}
