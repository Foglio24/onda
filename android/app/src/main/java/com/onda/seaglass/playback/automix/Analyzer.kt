package com.onda.seaglass.playback.automix

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What AutoMix knows of one end of a song (its first or last minute): the tempo, where the beats
 * and the bars' downbeats fall, and where the sound starts and ends. Times are in the song's own
 * seconds.
 */
data class WindowAnalysis(
    val start: Double,
    val end: Double,
    /** Beats per minute; 0 when there's no steady beat. */
    val tempo: Double,
    val beats: List<Double>,
    val downbeats: List<Double>,
    /** How sure the beat is: 0 none … 1 a drum machine. */
    val confidence: Double,
    /** The first and last moments with sound (silence at the edges left out). */
    val soundStart: Double,
    val soundEnd: Double,
    /** Level in dB, one value every [ENERGY_STEP] seconds from [start]. */
    val energy: List<Float>,
    /**
     * Share of the strong onsets within 15 ms of a straight grid (the iPhone's `gridFit`): near 1
     * for music made to a click, low for music played freely. From [USABLE_FIT] on, [beats] are that grid.
     */
    val gridFit: Double = 0.0,
    /** For each beat, how strongly it is marked: 1 is a typical strong beat, near 0 no beat at all. */
    val beatPulse: List<Float> = emptyList(),
    /** For each beat, how far (ms, up to 100 either way) the strongest onset near it falls from it. */
    val beatOffset: List<Int> = emptyList(),
    /** For each beat, its level below 150 Hz (dB) against the part the grid was measured on. */
    val beatBass: List<Float> = emptyList(),
    /** The part of the window the grid was measured on: the rest of [beats] carries it on. */
    val gridFrom: Double = start,
    val gridTo: Double = end,
    /** How present each of the twelve notes is (C first, the strongest near 1), for the key; empty in analyses made before it was measured. */
    val chroma: List<Float> = emptyList(),
) {
    val hasBeat: Boolean get() = tempo > 0 && confidence >= MIN_CONFIDENCE && beats.size >= 16

    /**
     * Whether another song's beats can be matched to these between two times, as the iPhone decides
     * it (`isGridLocked`, `stableLocalGrid`): the sound follows the grid all through, or on a weaker
     * grid the beats of this very stretch are marked and in time. Beats merely tracked through a
     * song that doesn't follow a grid can be anywhere, and matching them puts the songs out of step.
     *
     * A grid measured on half of the window (an intro without drums before it) is carried on into the
     * other half where that has no drums or bass either, so nothing there can clash with it.
     */
    fun isSteady(from: Double, to: Double): Boolean {
        if (!hasBeat || gridFit < USABLE_FIT) return false
        val inside = beats.indices.filter { beats[it] >= from - 0.01 && beats[it] <= to + 0.01 }
        val doubtful = if (gridFit >= LOCKED_FIT) inside.filter { beats[it] < gridFrom - 0.5 || beats[it] > gridTo + 0.5 } else inside
        if (gridFit >= LOCKED_FIT) {
            if (doubtful.isEmpty()) return true
            val bass = doubtful.map { 10.0.pow((beatBass.getOrNull(it) ?: 0f) / 10.0) }.average()
            if (10 * log10(bass + 1e-10) <= NO_DRUMS) return true
        }
        val marked = doubtful.filter { (beatPulse.getOrNull(it) ?: 0f) >= 0.5f }
        if (marked.size < 4 || marked.size < 0.45 * doubtful.size) return false
        return marked.count { abs(beatOffset.getOrElse(it) { 100 }) <= 20 } >= 0.8 * marked.size
    }

    /** The level at a time, in dB. */
    fun level(at: Double): Float {
        if (energy.isEmpty()) return -90f
        val index = ((at - start) / ENERGY_STEP).toInt().coerceIn(0, energy.size - 1)
        return energy[index]
    }

    fun toJson(): JSONObject = JSONObject()
        .put("start", start).put("end", end).put("tempo", tempo).put("confidence", confidence)
        .put("soundStart", soundStart).put("soundEnd", soundEnd)
        .put("beats", JSONArray(beats.map { (it * 1000).roundToInt() }))
        .put("downbeats", JSONArray(downbeats.map { (it * 1000).roundToInt() }))
        .put("energy", JSONArray(energy.map { it.roundToInt() }))
        .put("gridFit", gridFit)
        .put("beatPulse", JSONArray(beatPulse.map { (it * 100).roundToInt() }))
        .put("beatOffset", JSONArray(beatOffset))
        .put("beatBass", JSONArray(beatBass.map { it.roundToInt() }))
        .put("gridFrom", gridFrom).put("gridTo", gridTo)
        .put("chroma", JSONArray(chroma.map { (it * 1000).roundToInt() }))

    companion object {
        const val ENERGY_STEP = 0.25
        const val MIN_CONFIDENCE = 0.35
        /** The grid fits the song all through (the iPhone's `isGridLocked`). */
        const val LOCKED_FIT = 0.65
        /** The grid fits enough for some stretches of the song to be steady on it. */
        const val USABLE_FIT = 0.25
        /** Bass this far (dB) under the song's groove: no drums and no bass line. */
        const val NO_DRUMS = -10.0

        fun fromJson(json: JSONObject): WindowAnalysis {
            fun times(key: String) = json.getJSONArray(key).let { a -> (0 until a.length()).map { a.getInt(it) / 1000.0 } }
            fun whole(key: String) = json.getJSONArray(key).let { a -> (0 until a.length()).map { a.getInt(it) } }
            return WindowAnalysis(
                json.getDouble("start"), json.getDouble("end"), json.getDouble("tempo"),
                times("beats"), times("downbeats"), json.getDouble("confidence"),
                json.getDouble("soundStart"), json.getDouble("soundEnd"), whole("energy").map { it.toFloat() },
                json.getDouble("gridFit"), whole("beatPulse").map { it / 100f }, whole("beatOffset"),
                whole("beatBass").map { it.toFloat() }, json.getDouble("gridFrom"), json.getDouble("gridTo"),
                if (json.has("chroma")) whole("chroma").map { it / 1000f } else emptyList(),
            )
        }
    }
}

/**
 * Beat tracking in the way of Ellis (2007), as the iPhone's `TrackAnalyzer`: an onset envelope from
 * the spectral flux (the kick counting extra), the tempo from its autocorrelation (weighted towards
 * 120 BPM), the beats by dynamic programming (a beat where the onsets are strong, about one period
 * after the previous one), a straight grid through them checked against the onsets, the bars' first
 * beats where the bass hits hardest. Runs on mono samples at [SAMPLE_RATE].
 */
object Analyzer {
    const val SAMPLE_RATE = 12_000
    private const val HOP = 120 // 100 frames a second
    private const val FFT = 1024
    private const val CHROMA_FFT = 4096
    private const val FRAME_RATE = SAMPLE_RATE.toDouble() / HOP
    /** How much the kick and the bass count in the onsets, beside the whole sound (as on the iPhone). */
    private const val LOW_WEIGHT = 0.5

    fun analyze(samples: FloatArray, offset: Double): WindowAnalysis {
        val frames = max(0, (samples.size - FFT) / HOP)
        val duration = samples.size.toDouble() / SAMPLE_RATE
        if (frames < 200) return silent(offset, duration)

        // Spectral flux (all of it, and below 150 Hz for the kick) and the level of each frame.
        val window = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / FFT)).toFloat() }
        val re = DoubleArray(FFT)
        val im = DoubleArray(FFT)
        val bins = FFT / 2
        val maxBin = (4_000.0 * FFT / SAMPLE_RATE).toInt()
        val bassBin = (150.0 * FFT / SAMPLE_RATE).toInt()
        var previous = DoubleArray(bins)
        val flux = DoubleArray(frames)
        val bass = DoubleArray(frames)
        val bassPower = DoubleArray(frames)
        val levels = DoubleArray(frames)
        for (f in 0 until frames) {
            val base = f * HOP
            var power = 0.0
            for (i in 0 until FFT) {
                val s = samples[base + i]
                re[i] = (s * window[i]).toDouble()
                im[i] = 0.0
                if (i < HOP) power += s * s
            }
            levels[f] = 10 * log10(power / HOP + 1e-10)
            fft(re, im)
            val current = DoubleArray(bins)
            var total = 0.0
            var low = 0.0
            for (k in 1 until maxBin) {
                val magnitude = ln(1 + 100 * sqrt(re[k] * re[k] + im[k] * im[k]))
                current[k] = magnitude
                if (k <= bassBin) bassPower[f] += re[k] * re[k] + im[k] * im[k]
                val rise = magnitude - previous[k]
                if (rise > 0) {
                    total += rise
                    if (k <= bassBin) low += rise
                }
            }
            flux[f] = total
            bass[f] = low
            previous = current
        }
        val full = normalize(flux)
        val kick = normalize(bass)
        val onset = DoubleArray(frames) { full[it] + LOW_WEIGHT * kick[it] }

        // Where the sound is: within 35 dB of the window's loud parts.
        val sorted = levels.sorted()
        val loud = sorted[(sorted.size * 0.9).toInt().coerceAtMost(sorted.size - 1)]
        val threshold = loud - 35
        val first = levels.indexOfFirst { it > threshold }.coerceAtLeast(0)
        val last = levels.indexOfLast { it > threshold }.coerceAtLeast(first)

        // The flux of a frame rises most when an attack is three quarters into its window (where
        // the Hann window grows fastest from one frame to the next).
        fun seconds(frame: Double) = offset + (frame * HOP + 0.75 * FFT) / SAMPLE_RATE
        // The beats on one straight grid when the sound follows it: the tracker follows each onset, a
        // few tens of milliseconds early or late and, in a syncopated groove or an intro with no
        // drums, onto the off-beat, while a song made to a click keeps one tempo and one phase. The
        // grid is judged on the onsets, not on the tracked beats: a line drawn through beats that
        // strayed is just as straight, and wrong. Songs that follow no grid keep the tracked beats,
        // which `isSteady` never lets be matched.
        val (windowPeriod, windowConfidence) = tempo(onset)
        val tracked = if (windowPeriod > 0) track(onset, windowPeriod, first, last) else DoubleArray(0)
        val grid = grid(onset, bassPower, tracked, windowPeriod, windowConfidence, first, last)
        val period = grid?.period ?: windowPeriod
        val confidence = grid?.confidence ?: windowConfidence
        val beats = if (grid != null && grid.fit >= WindowAnalysis.USABLE_FIT) {
            val from = ceil((first - 0.25 * grid.period - grid.start) / grid.period).toInt()
            val to = floor((last - grid.start) / grid.period).toInt()
            // Never before the window: the next song can't start before its own beginning.
            (from..to).map { grid.start + it * grid.period }.filter { seconds(it) >= offset }
        } else {
            tracked.toList()
        }
        val finalTimes = beats.map { seconds(it) }
        val finalFrames = beats.map { it.roundToInt().coerceIn(0, frames - 1) }
        val hits = finalFrames.map { f -> (max(0, f - 2)..min(frames - 1, f + 2)).maxOf { onset[it] } }
        val gridFirst = grid?.first ?: first
        val gridLast = grid?.last ?: last
        val groove = (gridFirst..gridLast).sumOf { bassPower[it] } / (gridLast - gridFirst + 1) + 1e-9
        val beatBass = beats.map { beat ->
            val from = beat.roundToInt().coerceIn(0, frames - 1)
            val to = min(frames - 1, from + period.toInt())
            (10 * log10((from..to).sumOf { bassPower[it] } / (to - from + 1) / groove + 1e-9)).toFloat()
        }
        val typical = if (hits.isEmpty()) 1.0 else max(1e-6, hits.sorted()[((hits.size - 1) * 0.75).roundToInt()])
        // Where the strongest onset near each beat falls: within a tenth of a second, or a quarter of a beat.
        val reach = max(1, min((0.1 * FRAME_RATE).toInt(), (0.25 * period).toInt()))
        val beatOffset = beats.map { beat ->
            val centre = beat.roundToInt()
            val peak = (max(1, centre - reach)..min(frames - 2, centre + reach)).maxByOrNull { onset[it] }
            if (peak == null) 100 else ((peak + peakShift(onset, peak) - beat) / FRAME_RATE * 1000).roundToInt().coerceIn(-100, 100)
        }
        // Downbeats: of the four places in a bar, the one whose beats have the strongest kick.
        var phase = 0
        if (finalFrames.size >= 8) {
            var best = -1.0
            for (p in 0 until 4) {
                var sum = 0.0
                var count = 0
                for (i in p until finalFrames.size step 4) {
                    // The strongest onset within 30 ms of the beat: a grid point can fall a frame or two off the hit.
                    var k = 0.0
                    var o = 0.0
                    for (f in max(0, finalFrames[i] - 3)..min(frames - 1, finalFrames[i] + 3)) {
                        k = max(k, kick[f])
                        o = max(o, onset[f])
                    }
                    sum += k + 0.5 * o
                    count++
                }
                val score = if (count > 0) sum / count else 0.0
                if (score > best) {
                    best = score
                    phase = p
                }
            }
        }
        val downbeats = finalTimes.filterIndexed { index, _ -> index % 4 == phase }

        val step = (WindowAnalysis.ENERGY_STEP * FRAME_RATE).toInt()
        val energy = (0 until frames step step).map { start ->
            val end = min(frames, start + step)
            var power = 0.0
            for (f in start until end) power += Math.pow(10.0, levels[f] / 10)
            (10 * log10(power / (end - start) + 1e-10)).toFloat()
        }
        // The tempo from the beats themselves (a straight line through them, least squares): far
        // more exact than the autocorrelation's peak, which matters over eight bars.
        var tempo = if (period > 0) 60 * FRAME_RATE / period else 0.0
        if (finalTimes.size >= 8) {
            val n = finalTimes.size
            val meanIndex = (n - 1) / 2.0
            val meanTime = finalTimes.average()
            var num = 0.0
            var den = 0.0
            for (i in 0 until n) {
                num += (i - meanIndex) * (finalTimes[i] - meanTime)
                den += (i - meanIndex) * (i - meanIndex)
            }
            val fitted = num / den
            if (fitted > 0 && abs(60 / fitted - tempo) < tempo * 0.05) tempo = 60 / fitted
        }
        return WindowAnalysis(
            start = offset,
            end = offset + duration,
            tempo = tempo,
            beats = finalTimes,
            downbeats = downbeats,
            confidence = confidence,
            soundStart = offset + first / FRAME_RATE,
            soundEnd = offset + (last + 1) / FRAME_RATE,
            energy = energy,
            gridFit = grid?.fit ?: 0.0,
            beatPulse = hits.map { (it / typical).toFloat() },
            beatOffset = beatOffset,
            beatBass = beatBass,
            gridFrom = seconds(gridFirst.toDouble()),
            gridTo = seconds(gridLast.toDouble()),
            chroma = chroma(samples, first * HOP, min(samples.size, (last + 1) * HOP)),
        )
    }

    /**
     * How present each note is between two samples: the sound from 80 to 2,000 Hz gathered by note, in frames of a third of a
     * second (long enough to tell the low notes apart) each scaled to its strongest, averaged. As the iPhone's `Chroma`.
     */
    private fun chroma(samples: FloatArray, from: Int, to: Int): List<Float> {
        val count = (to - from) / CHROMA_FFT
        if (count < 4) return emptyList()
        val window = DoubleArray(CHROMA_FFT) { 0.5 - 0.5 * cos(2 * PI * it / CHROMA_FFT) }
        val note = IntArray(CHROMA_FFT / 2) { bin ->
            val frequency = bin.toDouble() * SAMPLE_RATE / CHROMA_FFT
            if (frequency < 80 || frequency > 2_000) -1 else (12 * log2(frequency / 440) + 69).roundToInt().mod(12)
        }
        val re = DoubleArray(CHROMA_FFT)
        val im = DoubleArray(CHROMA_FFT)
        val sum = DoubleArray(12)
        var heard = 0
        for (frame in 0 until count) {
            for (i in 0 until CHROMA_FFT) {
                re[i] = samples[from + frame * CHROMA_FFT + i] * window[i]
                im[i] = 0.0
            }
            fft(re, im)
            val notes = DoubleArray(12)
            for (bin in note.indices) if (note[bin] >= 0) notes[note[bin]] += sqrt(re[bin] * re[bin] + im[bin] * im[bin])
            val strongest = notes.max()
            if (strongest < 1e-6) continue
            for (i in 0 until 12) sum[i] += notes[i] / strongest
            heard++
        }
        return if (heard == 0) emptyList() else sum.map { (it / heard).toFloat() }
    }

    /**
     * Beat n at frame [start] + n × [period], the share of the strong onsets that follow it, how clear
     * the pulse is, and the frames it was measured on.
     */
    private class Grid(val start: Double, val period: Double, val fit: Double, val confidence: Double, val first: Int, val last: Int)

    /**
     * The window's grid. The iPhone fits one to the whole song; a minute of it can be half intro, so
     * when the whole window doesn't lock, each half is tried alone.
     */
    private fun grid(
        onset: DoubleArray, bassPower: DoubleArray, tracked: DoubleArray, period: Double, confidence: Double, first: Int, last: Int,
    ): Grid? {
        val middle = (first + last) / 2
        val halves = listOf(first to middle, middle to last)
        var best = fitGrid(tracked, onset, period, confidence, first, last)
        fun locked() = (best?.fit ?: 0.0) >= WindowAnalysis.LOCKED_FIT
        fun offer(grid: Grid?) {
            if (grid != null && grid.fit >= WindowAnalysis.LOCKED_FIT && grid.fit > (best?.fit ?: 0.0)) best = grid
        }
        fun pulse(from: Int, to: Int) = tempo(onset.copyOfRange(from, to + 1)).takeIf { it.first > 0 && it.second >= WindowAnalysis.MIN_CONFIDENCE }
        if (!locked()) for ((from, to) in halves) {
            val (length, clear) = pulse(from, to) ?: continue
            val beats = track(onset.copyOfRange(from, to + 1), length, 0, to - from)
            offer(fitGrid(DoubleArray(beats.size) { beats[it] + from }, onset, length, clear, from, to))
        }
        best = best?.let { onTheBeat(it, bassPower) }
        // A groove whose snare and hi-hat are louder off the beat than the kick on it (a dembow) leaves
        // no clear place for a beat, but its eighth notes line up: they give the tempo and two places
        // half a beat apart, of which the beat is where the bass starts, when that is clear.
        if (!locked()) for ((from, to) in listOf(first to last) + halves) {
            val (length, clear) = pulse(from, to) ?: continue
            val (eighth, start) = comb(onset, length / 2, from, to)
            val places = listOf(start, start + eighth)
            val (one, other) = places.map { bassRise(bassPower, it, 2 * eighth, from, to) }
            if (max(one, other) < 1.5 * min(one, other)) continue
            val fit = places.maxOf { onsetFit(onset, 2 * eighth, it, from, to) }
            offer(Grid(if (one >= other) start else start + eighth, 2 * eighth, fit, clear, from, to))
        }
        return best
    }

    /**
     * The same grid, moved by half a beat when it is clearly on the off-beat: the onsets of the whole
     * sound can be strongest there, while the kick and the bass start on the beat.
     */
    private fun onTheBeat(grid: Grid, bassPower: DoubleArray): Grid {
        val half = grid.start + grid.period / 2
        val here = bassRise(bassPower, grid.start, grid.period, grid.first, grid.last)
        val there = bassRise(bassPower, half, grid.period, grid.first, grid.last)
        return if (here < 0.4 * there) Grid(half, grid.period, grid.fit, grid.confidence, grid.first, grid.last) else grid
    }

    /** How much the bass grows at the beats of a grid: the 80 ms from each against the 80 ms before. */
    private fun bassRise(bassPower: DoubleArray, start: Double, period: Double, first: Int, last: Int): Double {
        var total = 0.0
        var beat = start + ceil((first - start) / period) * period
        while (beat < last) {
            val f = beat.roundToInt()
            if (f >= 8 && f + 8 < bassPower.size) {
                var rise = 0.0
                for (k in 0 until 8) rise += bassPower[f + k] - bassPower[f - 1 - k]
                total += max(0.0, rise)
            }
            beat += period
        }
        return total
    }

    /**
     * A constant-tempo grid through the strong beats, as the iPhone's `fitGrid`: three starting points
     * (the beats' own spacing, and the onsets' repetition with two ways of placing it) are each refined
     * by least squares, and the one the strong onsets follow most closely wins. Null for too few beats.
     */
    private fun fitGrid(beats: DoubleArray, onset: DoubleArray, period: Double, confidence: Double, first: Int, last: Int): Grid? {
        if (beats.size < 16) return null
        val strength = beats.map { beat ->
            val f = beat.toInt()
            (max(0, f - 1)..min(onset.size - 1, f + 1)).maxOf { onset[it] }
        }
        val middle = median(strength)
        val strong = beats.indices.filter { strength[it] >= middle }
        val spacing = median(beats.toList().zipWithNext { a, b -> b - a })
        if (spacing <= 0) return null

        /** Where the strong beats fall on average in a period. */
        fun phase(of: Double): Double {
            var re = 0.0
            var im = 0.0
            for (i in strong) {
                val angle = 2 * PI * beats[i] / of
                re += strength[i] * cos(angle)
                im += strength[i] * sin(angle)
            }
            return (atan2(im, re) / (2 * PI) * of).mod(of)
        }

        val (combPeriod, combStart) = comb(onset, period, first, last)
        val starts = listOf(spacing to phase(spacing), combPeriod to phase(combPeriod), combPeriod to combStart)
        return starts.map { (from, at) ->
            val (length, start) = refine(strong.map { beats[it] }, from, at)
            Grid(start, length, onsetFit(onset, length, start, first, last), confidence, first, last)
        }.maxByOrNull { it.fit }
    }

    /** The period (within 3 % of [around]) at which the onsets repeat most strongly, and where that lands. */
    private fun comb(onset: DoubleArray, around: Double, first: Int, last: Int): Pair<Double, Double> {
        fun sum(period: Double): Pair<Double, Double> {
            // One turn a frame, by rotation: a sine and a cosine per frame and candidate would be slow on a phone.
            val turn = -2 * PI / period
            val cosine = cos(turn)
            val sine = sin(turn)
            var x = cos(turn * first)
            var y = sin(turn * first)
            var re = 0.0
            var im = 0.0
            for (f in first..last) {
                re += onset[f] * x
                im += onset[f] * y
                val next = x * cosine - y * sine
                y = x * sine + y * cosine
                x = next
            }
            return re to im
        }
        val candidates = 601
        fun candidate(position: Double) = around * (0.97 + 0.06 * position / (candidates - 1))
        val strengths = DoubleArray(candidates) { i -> sum(candidate(i.toDouble())).let { (re, im) -> sqrt(re * re + im * im) } }
        var best = 0
        for (i in 1 until candidates) if (strengths[i] > strengths[best]) best = i
        val period = candidate(best + peakShift(strengths, best))
        val (re, im) = sum(period)
        return period to (-atan2(im, re) / (2 * PI) * period).mod(period)
    }

    /** Least squares through the strong beats within a tenth of a beat of the grid, four times over: period and start. */
    private fun refine(beats: List<Double>, period: Double, start: Double): Pair<Double, Double> {
        var b = period
        var a = start
        repeat(4) {
            var count = 0
            var sumN = 0.0
            var sumT = 0.0
            var sumNN = 0.0
            var sumNT = 0.0
            for (beat in beats) {
                val n = round((beat - a) / b)
                if (abs(beat - (a + n * b)) >= 0.1 * b) continue
                count++
                sumN += n
                sumT += beat
                sumNN += n * n
                sumNT += n * beat
            }
            val denominator = count * sumNN - sumN * sumN
            if (count < 16 || denominator == 0.0) return b to a
            b = (count * sumNT - sumN * sumT) / denominator
            a = (sumT - b * sumN) / count
        }
        return b to a
    }

    /** Share of the strong onsets near each beat of a grid that fall within 15 ms of it. */
    private fun onsetFit(onset: DoubleArray, period: Double, start: Double, first: Int, last: Int): Double {
        if (!(period > 1)) return 0.0
        val deviations = ArrayList<Double>()
        val strengths = ArrayList<Double>()
        for (beat in ceil((first - start) / period).toInt() until floor((last - start) / period).toInt()) {
            val centre = start + beat * period
            val lower = floor(centre - 0.25 * period).toInt()
            val upper = floor(centre + 0.25 * period).toInt()
            if (lower < 1 || upper >= onset.size - 1) continue
            var peak = lower
            for (f in lower..upper) if (onset[f] > onset[peak]) peak = f
            deviations += (peak + peakShift(onset, peak) - centre) / FRAME_RATE
            strengths += onset[peak]
        }
        if (strengths.isEmpty()) return 0.0
        val middle = median(strengths)
        val strong = strengths.indices.filter { strengths[it] >= middle }
        return strong.count { abs(deviations[it]) < 0.015 }.toDouble() / strong.size
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2 else sorted[middle]
    }

    /** Where the true peak lies between frames, from a parabola through the peak and its neighbours. */
    private fun peakShift(values: DoubleArray, at: Int): Double {
        if (at <= 0 || at >= values.size - 1) return 0.0
        val curve = values[at - 1] - 2 * values[at] + values[at + 1]
        return if (curve < 0) (0.5 * (values[at - 1] - values[at + 1]) / curve).coerceIn(-0.5, 0.5) else 0.0
    }

    private fun silent(offset: Double, duration: Double) =
        WindowAnalysis(offset, offset + duration, 0.0, emptyList(), emptyList(), 0.0, offset, offset + duration, emptyList())

    /** Onsets above their local average, in units of their spread. */
    private fun normalize(values: DoubleArray): DoubleArray {
        val n = values.size
        val out = DoubleArray(n)
        val half = FRAME_RATE.toInt() / 2
        var sum = 0.0
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + values[i]
        for (i in 0 until n) {
            val a = max(0, i - half)
            val b = min(n, i + half + 1)
            val mean = (prefix[b] - prefix[a]) / (b - a)
            out[i] = max(0.0, values[i] - mean)
            sum += out[i] * out[i]
        }
        val spread = sqrt(sum / n) + 1e-9
        for (i in 0 until n) out[i] /= spread
        return out
    }

    /** The beat period in frames (with a fraction), and how clear it is. */
    private fun tempo(onset: DoubleArray): Pair<Double, Double> {
        val minLag = (60 * FRAME_RATE / 180).toInt() // 180 BPM
        val maxLag = (60 * FRAME_RATE / 70).toInt() + 1 // 70 BPM
        val n = onset.size
        if (n < maxLag * 4) return 0.0 to 0.0
        val raw = DoubleArray(maxLag * 2 + 2)
        for (lag in minLag / 2..min(maxLag * 2 + 1, n - 1)) {
            var sum = 0.0
            for (t in 0 until n - lag) sum += onset[t] * onset[t + lag]
            raw[lag] = sum / (n - lag)
        }
        var bestLag = 0
        var bestScore = 0.0
        for (lag in minLag..maxLag) {
            val bpm = 60 * FRAME_RATE / lag
            // A beat also shows at twice its period; prefer tempos near 120 BPM, as listeners do.
            val weight = exp(-0.5 * (log2(bpm / 120) / 0.9).let { it * it })
            val score = (raw[lag] + 0.5 * raw[lag * 2] + 0.25 * raw[lag / 2]) * weight
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }
        if (bestLag == 0) return 0.0 to 0.0
        // Parabolic interpolation around the peak.
        val a = raw[bestLag - 1]
        val b = raw[bestLag]
        val c = raw[bestLag + 1]
        val shift = if (a - 2 * b + c != 0.0) 0.5 * (a - c) / (a - 2 * b + c) else 0.0
        val period = bestLag + shift.coerceIn(-0.5, 0.5)
        val mean = (minLag..maxLag).map { raw[it] }.average()
        // How clear the pulse is: at its period, or at twice it (a half-tempo song heard at double).
        val peak = max(raw[bestLag], raw[min(raw.size - 1, bestLag * 2)])
        val confidence = ((peak / (mean + 1e-9) - 1) / 2).coerceIn(0.0, 1.0)
        return period to confidence
    }

    /**
     * Beats (frames, with a fraction) by dynamic programming, as the iPhone's `trackBeats`: strong onsets
     * about one period apart, from the first beat to the last that are clearly marked. The weak ones
     * outside those are guesses through silence or an intro without rhythm, down to the window's very
     * first frame, and a bar counted from one of them is out by a fraction of a beat.
     */
    private fun track(onset: DoubleArray, period: Double, first: Int, last: Int): DoubleArray {
        val n = onset.size
        val mean = onset.average()
        val scale = sqrt(onset.sumOf { (it - mean) * (it - mean) } / n) + 1e-9
        // The onsets around each frame, the nearest counting most.
        val radius = period.toInt()
        val kernel = DoubleArray(2 * radius + 1) { exp(-0.5 * ((it - radius) * 32 / period).let { x -> x * x }) }
        val local = DoubleArray(n) { t ->
            var sum = 0.0
            for (f in max(0, t - radius)..min(n - 1, t + radius)) sum += onset[f] * kernel[f - t + radius]
            sum / scale
        }
        val shortest = (period / 2).roundToInt() + 1
        val longest = (period * 2).roundToInt()
        val penalty = DoubleArray(longest + 1) { gap -> if (gap == 0) 0.0 else 100 * ln(gap / period).let { it * it } }
        val score = DoubleArray(n)
        val back = IntArray(n) { -1 }
        for (t in 0 until n) {
            var best = 0.0
            var from = -1
            for (gap in shortest..min(longest, t)) {
                val value = score[t - gap] - penalty[gap]
                if (from < 0 || value > best) {
                    best = value
                    from = t - gap
                }
            }
            score[t] = local[t] + if (from >= 0) best else 0.0
            back[t] = from
        }
        // The last beat: the last peak of the score that is at least half a typical one.
        val peaks = (1 until n - 1).filter { score[it] > score[it - 1] && score[it] >= score[it + 1] }
        val typical = median(peaks.map { score[it] })
        var t = peaks.lastOrNull { score[it] >= 0.5 * typical } ?: return DoubleArray(0)
        val beats = ArrayList<Int>()
        while (t >= 0) {
            beats += t
            t = back[t]
        }
        beats.reverse()
        val marked = 0.5 * sqrt(local.sumOf { it * it } / n)
        val from = beats.indexOfFirst { local[it] >= marked }
        val to = beats.indexOfLast { local[it] >= marked }
        if (from < 0) return DoubleArray(0)
        val margin = 0.05 * FRAME_RATE
        return beats.subList(from, to + 1).map { it + peakShift(local, it) }
            .filter { it >= first - margin && it <= last + margin }.toDoubleArray()
    }

    /** In-place radix-2 FFT. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var tmp = re[i]; re[i] = re[j]; re[j] = tmp
                tmp = im[i]; im[i] = im[j]; im[j] = tmp
            }
        }
        var length = 2
        while (length <= n) {
            val angle = -2 * PI / length
            val wr = cos(angle)
            val wi = sin(angle)
            var start = 0
            while (start < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until length / 2) {
                    val a = start + k
                    val b = a + length / 2
                    val tr = re[b] * cr - im[b] * ci
                    val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                    val next = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = next
                }
                start += length
            }
            length = length shl 1
        }
    }
}
