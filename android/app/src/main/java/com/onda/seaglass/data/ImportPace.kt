package com.onda.seaglass.data

import kotlinx.coroutines.delay

/**
 * How an import asks YouTube Music for its songs, as on the iPhone (ImportSearch.swift). An import is hundreds
 * of searches in a row, and YouTube Music answers so many and then refuses them all for some minutes, the rest
 * of Seaglass's with them. So the first ones go out at once and the others at an even pace, and a refusal is
 * taken for what it is: nothing more is asked for a while. The songs left can be looked up again later, all
 * together, from the import's summary.
 */
class ImportPace(
    private val now: () -> Double = { System.nanoTime() / 1e9 },
    private val wait: suspend (Double) -> Unit = { delay((it * 1000).toLong()) },
) {
    /** Searches that can go out now; below zero, the ones already waiting for their turn. */
    private var allowance = BURST.toDouble()
    private var counted: Double? = null
    private var refused: Pair<BadResponse, Double>? = null

    /** The refusal in force, null when YouTube Music can be asked. */
    val refusal: BadResponse? get() = synchronized(this) { refused?.takeIf { now() < it.second }?.first }

    /** Sends one of an import's requests when its turn comes. While YouTube Music is refusing, nothing is sent and the refusal is thrown. */
    suspend fun <T> ask(request: suspend () -> T): T {
        turn()
        try {
            return request()
        } catch (e: BadResponse) {
            if (e.isRefusal) synchronized(this) { refused = e to now() + REST }
            throw e
        }
    }

    private suspend fun turn() {
        refusal?.let { throw it }
        val left = synchronized(this) {
            val time = now()
            counted?.let { allowance = minOf(BURST.toDouble(), allowance + maxOf(0.0, time - it) / INTERVAL) }
            counted = time
            allowance -= 1
            allowance
        }
        if (left >= 0) return
        wait(-left * INTERVAL)
        // Refused while this one was waiting.
        refusal?.let { throw it }
    }

    companion object {
        val shared = ImportPace()

        /** Searches that go out without waiting: most playlists have fewer songs. */
        const val BURST = 100
        /** Seconds between two searches after those. */
        const val INTERVAL = 1.0
        /** Seconds YouTube Music is left alone after a refusal. */
        const val REST = 5 * 60.0
    }
}
