package com.onda.seaglass.data

import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.pow

/**
 * How an import asks YouTube Music for its songs, as on the iPhone (ImportSearch.swift). An import is hundreds
 * of searches in a row, and YouTube Music answers so many and then refuses them all for some minutes, the rest
 * of Seaglass's with them. So the first ones go out at once and the others at an even pace, and a refusal is
 * taken for what it is: nothing more is asked for a while, for longer each time it refuses again, and slowly
 * after that. The import's summary then looks up the songs left. Its numbers are careful guesses: YouTube Music
 * doesn't say its limits.
 *
 * What was asked and refused is remembered when Seaglass is closed ([remember]): opening it again isn't a way to
 * ask more.
 */
class ImportPace(
    private val now: () -> Double = { System.currentTimeMillis() / 1e3 },
    private val wait: suspend (Double) -> Unit = { delay((it * 1000).toLong()) },
) {
    /** Searches that can go out now; below zero, the ones already waiting for their turn. */
    private var allowance = BURST.toDouble()
    private var counted: Double? = null
    /** The last refusal: its HTTP status, when its rest ends, and how many came one after the other. */
    private var status = 0
    private var until: Double? = null
    private var refusals = 0
    private var save: (String) -> Unit = {}

    /** Goes on from what [kept] says (an earlier opening's), and tells [save] what to keep. */
    fun remember(kept: String?, save: (String) -> Unit) = synchronized(this) {
        this.save = save
        val values = kept?.split(";")?.map { it.toDoubleOrNull() } ?: return@synchronized
        if (values.size != 5) return@synchronized
        allowance = values[0] ?: return@synchronized
        counted = values[1]
        status = values[2]?.toInt() ?: 0
        until = values[3]
        refusals = values[4]?.toInt() ?: 0
    }

    private fun keep() = save(listOf(allowance, counted, status, until, refusals).joinToString(";") { it?.toString().orEmpty() })

    /** Seconds before YouTube Music can be asked again, null when it can be. */
    val restLeft: Double? get() = synchronized(this) { rest(now()) }

    private fun rest(time: Double): Double? = until?.minus(time)?.takeIf { it > 0 && it <= LONGEST_REST }

    /** The refusal in force, null when YouTube Music can be asked. */
    val refusal: BadResponse? get() = synchronized(this) { rest(now())?.let { BadResponse(status) } }

    /** Sends one of an import's requests when its turn comes. While YouTube Music is refusing, nothing is sent and the refusal is thrown. */
    suspend fun <T> ask(request: suspend () -> T): T {
        turn()
        try {
            return request()
        } catch (e: BadResponse) {
            if (e.isRefusal) stop(e.status)
            throw e
        }
    }

    /** A refusal is remembered for a while after its rest (a clock set back would remember it for ever). */
    private fun isCautious(time: Double) = until?.let { abs(time - it) < CAUTION } ?: false

    private suspend fun turn() {
        refusal?.let { throw it }
        val left = synchronized(this) {
            val time = now()
            val cautious = isCautious(time)
            val interval = if (cautious) SLOW_INTERVAL else INTERVAL
            counted?.let { allowance = minOf(if (cautious) SLOW_BURST else BURST.toDouble(), allowance + maxOf(0.0, time - it) / interval) }
            counted = time
            allowance -= 1
            keep()
            allowance * interval
        }
        if (left >= 0) return
        wait(-left)
        // Refused while this one was waiting.
        refusal?.let { throw it }
    }

    private fun stop(answer: Int) = synchronized(this) {
        val time = now()
        // Those that were on their way with the first one refused: the same refusal.
        if (rest(time) != null) return@synchronized
        refusals = if (isCautious(time)) refusals + 1 else 1
        status = answer
        val end = time + minOf(LONGEST_REST, REST * 2.0.pow(refusals - 1))
        until = end
        allowance = 1.0
        counted = end
        keep()
    }

    companion object {
        val shared = ImportPace()

        /** Searches that go out without waiting: most playlists have fewer songs. */
        const val BURST = 60
        /** Seconds between two searches after those. */
        const val INTERVAL = 1.5
        /** The same after a refusal, for as long as it is remembered ([CAUTION]), and how many go out together. */
        const val SLOW_INTERVAL = 3.0
        const val SLOW_BURST = 4.0
        /** Seconds YouTube Music is left alone after a refusal. Each one that follows doubles them, up to an hour. */
        const val REST = 5 * 60.0
        const val LONGEST_REST = 60 * 60.0
        /** Seconds a refusal is remembered after its rest. */
        const val CAUTION = 60 * 60.0
    }
}
