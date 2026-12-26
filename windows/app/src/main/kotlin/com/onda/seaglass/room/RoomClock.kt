package com.onda.seaglass.room

/**
 * The room service's time on this device: everyone's place in a song is told in it. Worked out from a few
 * questions and answers. The time in an answer is somewhere between the question and its arrival, so the
 * quickest one is the most exact; clocks run at slightly different speeds, so an old one counts for less.
 *
 * Times "here" are seconds of the device's steady clock (never its date, which the user can change).
 */
class RoomClock {
    private companion object {
        /** How far apart two devices' clocks may run, in seconds a second. */
        const val DRIFT = 5e-5
        const val KEPT = 20
    }

    private val asked = LinkedHashMap<Long, Double>()
    /** The service's milliseconds at this device's time zero, and how uncertain that was when measured. */
    private var offset: Double? = null
    private var uncertainty = 0.0
    private var measured = 0.0

    fun sent(id: Long, here: Double) {
        asked[id] = here
        if (asked.size > KEPT) asked.remove(asked.keys.first())
    }

    fun received(id: Long, serviceTime: Double, here: Double) {
        val since = asked.remove(id) ?: return
        val half = (here - since) / 2
        if (half < 0) return
        if (offset != null && half >= uncertainty + (here - measured) * DRIFT) return
        offset = serviceTime + half * 1000 - here * 1000
        uncertainty = half
        measured = here
    }

    /** The service's time in milliseconds; null before the first answer. */
    fun now(here: Double): Double? = offset?.plus(here * 1000)

    fun clear() {
        asked.clear()
        offset = null
    }
}
