package com.onda.seaglass.playback.automix

import com.onda.seaglass.core.tr
import com.onda.seaglass.data.PartyPhase
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * How AutoMix takes one song into the next, as the iPhone app's `TransitionPlan`. Times are in each
 * song's own seconds.
 */
data class TransitionPlan(
    val style: Style,
    /** Outgoing song's time when the next one starts, and when it has gone. */
    val outStart: Double,
    val outEnd: Double,
    /** Where the next song starts, in its own time. */
    val inStart: Double,
    /** The next song's speed while the two play together (1 unless the beats are matched). */
    val incomingRate: Double,
    /** Beat-matched: the outgoing song's bars the two play together. */
    val bars: Int? = null,
    /** Progress (0…1) over which the bass passes from one song to the other; null for none. */
    val swapStart: Double? = null,
    val swapEnd: Double? = null,
    /** Progress at which the next song starts coming in, and is fully in. */
    val fadeInFrom: Double = 0.0,
    val fadeIn: Double = 1.0,
    /** Progress at which the outgoing song starts going. */
    val fadeOutFrom: Double = 0.0,
    /** Progress from which a high-pass filter sweeps up through the outgoing song; null for none. */
    val filterOut: Double? = null,
    /** One beat of the outgoing song, in seconds (for keeping the two in step). */
    val beatLength: Double = 0.5,
) {
    enum class Style {
        /** Beats matched like a DJ: the next song comes in on a downbeat at the outgoing song's tempo. */
        BEAT_MATCHED,
        /**
         * Tempos too far apart to match: the next song's first downbeat lands on one of this song's, as
         * a DJ cuts between two records (what comes before it rises under this song, filtered, for at
         * most a bar), and this song stops there.
         */
        CUT,
        /** No beats to match: a long crossfade on the ending, filtered when the song has a beat. */
        BLEND,
        /** The song fades out on its own: the next one comes in during the fade. */
        FADE,
        /** No overlap: the next song starts as this one's sound ends, the silence between them left out. */
        GAPLESS,
    }

    val overlap: Double get() = outEnd - outStart

    /** Made from a mix rendered ahead (beats, or a downbeat, placed to the sample), not with the players' volumes. */
    val rendered: Boolean get() = style == Style.BEAT_MATCHED || style == Style.CUT

    fun progress(outgoingTime: Double): Double =
        if (overlap <= 0) (if (outgoingTime >= outStart) 1.0 else 0.0) else ((outgoingTime - outStart) / overlap).coerceIn(0.0, 1.0)

    /** The two songs' volumes, bass cuts (0 none … 1 all) and the outgoing song's high-pass (0 … 1). */
    data class Levels(val outgoing: Float, val incoming: Float, val outgoingBassCut: Float, val incomingBassCut: Float, val outgoingHighPass: Float)

    fun levels(progress: Double): Levels {
        val p = progress.coerceIn(0.0, 1.0)
        // A step (from = to) comes after its point: at 0, a cut on the next song's very first moment, the
        // outgoing song is still alone, and must keep its bass until then.
        fun ramp(from: Double, to: Double) = if (to > from) ((p - from) / (to - from)).coerceIn(0.0, 1.0) else if (p > from) 1.0 else 0.0
        // Equal-power curves: over the same stretch (the whole mix, unless the song fades out by itself)
        // the two add up to a steady loudness, with no rise or dip in the middle.
        val comeIn = ramp(fadeInFrom, fadeIn)
        val goOut = ramp(fadeOutFrom, 1.0)
        var swap = 0.0
        if (swapStart != null && swapEnd != null) {
            val x = ramp(swapStart, swapEnd)
            swap = x * x * (3 - 2 * x)
        }
        var highPass = 0.0
        if (filterOut != null && p > filterOut) {
            val x = ramp(filterOut, 1.0)
            highPass = x * x * (3 - 2 * x)
        }
        val hasSwap = swapStart != null && swapEnd != null
        // The bass passes over at equal power, so the two together have one song's bass.
        return Levels(
            outgoing = cos(goOut * PI / 2).toFloat(),
            incoming = sin(comeIn * PI / 2).toFloat(),
            outgoingBassCut = if (hasSwap) (1 - cos(swap * PI / 2)).toFloat() else 0f,
            incomingBassCut = if (hasSwap) (1 - sin(swap * PI / 2)).toFloat() else 0f,
            outgoingHighPass = highPass.toFloat(),
        )
    }

    /** "a tempo, 8 battute", "dissolvenza di 9 s", for the player and the settings. */
    val description: String
        get() = when (style) {
            Style.BEAT_MATCHED -> tr("a tempo, %lld battute", bars ?: 0)
            Style.CUT -> if (overlap >= beatLength * 3.5) tr("Sovrapposizione di 1 battuta, taglio in uscita") else tr("Taglio")
            Style.BLEND, Style.FADE -> tr("dissolvenza di %lld s", overlap.roundToInt())
            Style.GAPLESS -> tr("senza silenzio tra i brani")
        }
}

/** What the user chose for AutoMix (Impostazioni › Riproduzione), read once when a mix is planned. */
data class MixOptions(
    /** How far the next song's speed may change ("Variazione di tempo"). */
    val maxRateChange: Double = Planner.DEFAULT_RATE_CHANGE,
    /** The most bars a beat-matched mix takes ("Durata del mix"): 8, 16 or 32. */
    val maxBars: Int = 8,
    /** The bass passes from one song to the other half way through a mix on the beat ("Passaggio dei bassi"). */
    val bassHandover: Boolean = true,
    /** The evening's moment, with Modalità serata on: null, and AutoMix mixes as it always has. */
    val party: PartyPhase? = null,
) {
    companion object {
        /** A moment's mixes: as long, and with as much speed change, as it says, whatever is chosen for AutoMix. */
        fun of(phase: PartyPhase) = MixOptions(phase.maxRateChange, phase.maxBars, bassHandover = true, party = phase)
    }
}

/**
 * Chooses the transition between two songs from the end of one and the start of the other, as the
 * iPhone app's planner does in its main lines: beats matched over 8 or 4 bars when both have a
 * steady beat there (see [WindowAnalysis.isSteady]) at tempos the next song can reach (see [AutoMixTempoBend]), the bass passing from one
 * to the other half way; into the song's own fade-out when it has one; a cut on a shared downbeat
 * when both have a beat but their tempos are too far apart; otherwise a long crossfade, with no
 * silence left between them.
 */
object Planner {
    /** How far the next song's speed may change by default (the iPhone's "Normale"). */
    const val DEFAULT_RATE_CHANGE = 0.08
    /**
     * How long before the end of its sound (seconds) a song's beats may be left for the next one's, where
     * its last bars keep no steady beat (an ending that slows down). The iPhone weighs each 20 s left out
     * against a beat-matched mix's advantage, which comes to as much.
     */
    private const val LONGEST_SKIP = 30.0

    /** The next song's speed for its beats to fall on the outgoing song's, counting half and double time. */
    private fun rateFor(outgoing: WindowAnalysis, incoming: WindowAnalysis, maxRateChange: Double): Pair<Double, Double>? =
        listOf(1.0, 2.0, 0.5)
            .map { multiple -> outgoing.tempo / (incoming.tempo * multiple) to multiple }
            .minByOrNull { abs(it.first - 1) }
            ?.takeIf { abs(it.first - 1) <= maxRateChange }

    fun plan(
        outgoing: WindowAnalysis,
        duration: Double,
        incoming: WindowAnalysis,
        options: MixOptions = MixOptions(),
    ): TransitionPlan {
        val soundEnd = min(outgoing.soundEnd, duration)
        val soundStart = max(0.0, incoming.soundStart)
        beatMatched(outgoing, duration, soundEnd, incoming, soundStart, options)?.let { return it }

        val fade = fadeOut(outgoing, soundEnd)
        if (fade != null) {
            // The song fades out by itself: the next one comes in during the fade.
            val (fadeStart, fadeEnd) = fade
            val start = fadeStart + (fadeEnd - fadeStart) * 0.35
            return TransitionPlan(
                style = TransitionPlan.Style.FADE,
                outStart = start, outEnd = fadeEnd, inStart = soundStart, incomingRate = 1.0,
                fadeInFrom = 0.0, fadeIn = 0.6, fadeOutFrom = 0.3,
            )
        }
        // Aperitivo and Pista never stop a song short: a cut is for the evening's peak (and for AutoMix by itself).
        val cuts = options.party == null || options.party == PartyPhase.PEAK
        if (cuts) cutOnBeat(outgoing, soundEnd, incoming, soundStart)?.let { return it }
        // A blend: up to 10 s, on the last of the sound, filtered when the song has a beat.
        val length = min(if (options.party == PartyPhase.PEAK) 6.0 else 10.0, max(4.0, (soundEnd - outgoing.start) / 3))
        if (soundEnd - length < outgoing.start) {
            return TransitionPlan(TransitionPlan.Style.GAPLESS, soundEnd, soundEnd, soundStart, 1.0)
        }
        return TransitionPlan(
            style = TransitionPlan.Style.BLEND,
            outStart = soundEnd - length, outEnd = soundEnd, inStart = soundStart, incomingRate = 1.0,
            filterOut = if (outgoing.hasBeat) 0.5 else null,
        )
    }

    private fun beatMatched(
        outgoing: WindowAnalysis,
        duration: Double,
        soundEnd: Double,
        incoming: WindowAnalysis,
        soundStart: Double,
        options: MixOptions,
    ): TransitionPlan? {
        val maxRateChange = options.maxRateChange
        if (!outgoing.hasBeat || !incoming.hasBeat) return null
        // The next song's tempo as heard against this one's (a song at half or double tempo has the same pulse).
        val (windowRate, multiple) = rateFor(outgoing, incoming, maxRateChange) ?: return null
        val beat = 60 / outgoing.tempo
        val bar = beat * 4
        // The last downbeat before the sound ends (one beat of margin) ends the mix, or an earlier one.
        val downbeats = outgoing.downbeats.filter { it <= soundEnd - beat * 0.5 }
        if (downbeats.size < 5) return null
        // The next song's first downbeat with sound, and enough of its beats to keep in step.
        val entry = incoming.downbeats.firstOrNull { it >= soundStart - beat * 0.25 } ?: return null
        for (endIndex in downbeats.indices.reversed()) for (bars in listOf(32, 16, 8, 4).filter { it <= options.maxBars }) {
            val startIndex = endIndex - bars
            if (startIndex < 0) continue
            val outStart = downbeats[startIndex]
            val outEnd = downbeats[endIndex]
            // Ending early never cuts deep into the song, nor into the first part of a short one.
            if (endIndex < downbeats.size - 1 && (outEnd < soundEnd - LONGEST_SKIP || outStart < max(30.0, duration * 0.45))) continue
            // A long mix leaves the song at least its first half.
            if (bars > 8 && outStart < duration * 0.5) continue
            // The whole mix inside the analysed minute, and the next song's part too.
            if (outStart < outgoing.start + 2 || outEnd - outStart < bar * bars * 0.9) continue
            // The speed from the beats the two play together (a line through each song's beats there):
            // a whole minute's tempo can be out by a percent where the song's intro or ending
            // wanders, and over eight bars that puts the beats a third of a beat apart.
            val outPeriod = period(outgoing.beats, outStart, outEnd) ?: beat
            val roughNeeded = (outEnd - outStart) / windowRate
            val inPeriod = period(incoming.beats, entry, entry + roughNeeded) ?: (60 / incoming.tempo)
            val localRate = inPeriod / (outPeriod * multiple)
            val incomingRate = localRate.takeIf { abs(it / windowRate - 1) <= 0.03 && abs(it - 1) <= maxRateChange } ?: windowRate
            val incomingNeeded = (outEnd - outStart) / incomingRate
            if (entry + incomingNeeded > incoming.end) continue
            // Only where both songs' beats are sure: matched on doubtful ones they clash all through.
            if (!outgoing.isSteady(outStart, outEnd) || !incoming.isSteady(entry, entry + incomingNeeded)) continue
            return TransitionPlan(
                style = TransitionPlan.Style.BEAT_MATCHED,
                outStart = outStart, outEnd = outEnd, inStart = entry, incomingRate = incomingRate,
                bars = bars,
                // Aperitivo hands the bass over slowly; Picco filters the song that leaves from half way.
                swapStart = if (options.bassHandover) (if (options.party == PartyPhase.WARM_UP) 0.35 else 0.45) else null,
                swapEnd = if (options.bassHandover) (if (options.party == PartyPhase.WARM_UP) 0.7 else 0.6) else null,
                filterOut = if (options.party == PartyPhase.PEAK) 0.5 else 0.75,
                beatLength = beat,
            )
        }
        return null
    }

    /**
     * A cut on a shared downbeat, for two songs with a beat at tempos too far apart to match: the
     * next song's first downbeat lands on this song's last full one, what comes before it (up to a
     * bar) rises under this song while this song is filtered thin and neither has its bass, and this
     * song stops on the downbeat within a quarter of a beat. No beats overlap, so their tempos never clash.
     */
    private fun cutOnBeat(outgoing: WindowAnalysis, soundEnd: Double, incoming: WindowAnalysis, soundStart: Double): TransitionPlan? {
        if (!outgoing.hasBeat || !incoming.hasBeat) return null
        val beat = 60 / outgoing.tempo
        val incomingBar = 4 * 60 / incoming.tempo
        // This song's last downbeat with a beat of sound after it, past the analysed minute's first bars.
        val alignment = outgoing.downbeats.lastOrNull { it <= soundEnd - beat && it >= outgoing.start + 8 * beat } ?: return null
        val entry = incoming.downbeats.firstOrNull { it >= soundStart - incomingBar / 16 } ?: return null
        if (entry > incoming.start + 30) return null
        // From the downbeat itself when that comes just before the sound: a start after it would put the
        // cut before the mix, and take the outgoing song's bass away while it still plays alone.
        val inStart = min(entry, max(0.0, max(soundStart - 0.01, entry - incomingBar)))
        val lead = entry - inStart
        val outStart = alignment - lead
        val outEnd = alignment + beat * 0.25
        if (outStart < outgoing.start + 2) return null
        val at = lead / (outEnd - outStart)
        return TransitionPlan(
            style = TransitionPlan.Style.CUT,
            outStart = outStart, outEnd = outEnd, inStart = inStart, incomingRate = 1.0,
            swapStart = at, swapEnd = at,
            fadeInFrom = 0.0, fadeIn = at, fadeOutFrom = at,
            filterOut = if (lead >= beat) 0.0 else null,
            beatLength = beat,
        )
    }

    /** One beat in seconds from the beats between [from] and [to] (a least-squares line); null for too few. */
    private fun period(beats: List<Double>, from: Double, to: Double): Double? {
        val inside = beats.filter { it >= from - 0.05 && it <= to + 0.05 }
        if (inside.size < 6) return null
        val n = inside.size
        val meanIndex = (n - 1) / 2.0
        val meanTime = inside.average()
        var num = 0.0
        var den = 0.0
        for (i in 0 until n) {
            num += (i - meanIndex) * (inside[i] - meanTime)
            den += (i - meanIndex) * (i - meanIndex)
        }
        return (num / den).takeIf { it > 0 }
    }

    /** Where the song's own fade-out starts and ends, when the level falls steadily by 12 dB or more. */
    private fun fadeOut(outgoing: WindowAnalysis, soundEnd: Double): Pair<Double, Double>? {
        if (outgoing.energy.size < 40) return null
        // The level a few seconds before the end, against the last 30 s's loud parts.
        val step = WindowAnalysis.ENERGY_STEP
        val endIndex = ((soundEnd - outgoing.start) / step).toInt().coerceAtMost(outgoing.energy.size - 1)
        val from = max(0, endIndex - (30 / step).toInt())
        val body = outgoing.energy.subList(from, max(from + 1, endIndex - (10 / step).toInt())).sorted()
        if (body.isEmpty()) return null
        val loud = body[(body.size * 0.8).toInt().coerceAtMost(body.size - 1)]
        // Walk back from the end while it's quieter than the body by 2 dB or more.
        var start = endIndex
        while (start > from && outgoing.energy[start] < loud - 2) start--
        val fadeStart = outgoing.start + start * step
        val length = soundEnd - fadeStart
        val depth = loud - outgoing.energy[max(0, endIndex - 4)]
        return if (length in 5.0..20.0 && depth >= 12) fadeStart to soundEnd else null
    }
}
