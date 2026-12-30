package com.onda.seaglass.data

import com.onda.seaglass.core.tr
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What "Ordina per il mix" knows of a song, as on the iPhone: what AutoMix's analysis measured reliably, and nothing
 * else. A tempo the beat didn't hold steady, or a key that didn't come out clearly, is left out (null), never guessed.
 */
data class MixFeatures(
    /** BPM, when the beat was steady enough to mix on. */
    val tempo: Double? = null,
    /** The key on the Camelot wheel (1…12, [minor] for the A ring), when it was heard clearly. */
    val camelot: Int? = null,
    val minor: Boolean = false,
    /** How loud the song's main parts are (dB). */
    val energy: Double? = null,
) {
    val camelotCode: String? get() = camelot?.let { "$it${if (minor) "A" else "B"}" }

    companion object {
        /** The fit from which the beat is steady enough to mix on, and the clarity from which a key is told (the iPhone's). */
        private const val STEADY = 0.65
        private const val CLEAR = 0.6

        /**
         * What is known of a song from its two ends: the tempo of the ends whose beat is steady (none when they disagree,
         * half and double time apart), the key of both together, and how loud their louder part is.
         */
        fun of(ends: List<SongEnd>): MixFeatures {
            val tempos = ends.filter { it.tempo > 0 && it.gridFit >= STEADY }.map { it.tempo }
            val agree = tempos.zipWithNext().all { (a, b) -> MixOrder.tempoDistance(a, b) <= ln(1.02) }
            val chroma = ends.map { it.chroma }.filter { it.size == 12 }
            val key = if (chroma.isEmpty()) null else KeyProfile.key(DoubleArray(12) { pitch -> chroma.sumOf { it[pitch].toDouble() } })
            val clear = key?.takeIf { it.clarity >= CLEAR }
            val levels = ends.flatMap { it.energy }.sorted()
            return MixFeatures(
                tempo = tempos.lastOrNull().takeIf { agree },
                camelot = clear?.let { camelot(it.tonic, it.minor) },
                minor = clear?.minor == true,
                energy = if (levels.isEmpty()) null else levels[((levels.size - 1) * 0.7).toInt()].toDouble(),
            )
        }

        /** The place on the Camelot wheel of a key (0 = C … 11 = B). */
        fun camelot(key: Int, minor: Boolean): Int = (((if (minor) key + 3 else key) % 12) * 7 + 8).mod(12).let { if (it == 0) 12 else it }
    }
}

/** What AutoMix measured of one end of a song, as [MixFeatures.of] needs it. [chroma] is empty in analyses made before the key was measured. */
class SongEnd(val tempo: Double, val gridFit: Double, val energy: List<Float>, val chroma: List<Float>)

/** Keys from pitch classes (C first), by the Krumhansl–Kessler profiles, as on the iPhone. */
object KeyProfile {
    private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    data class Key(val tonic: Int, val minor: Boolean, val clarity: Double)

    /** The key whose profile best matches the pitch classes, with how well it does (0…1). */
    fun key(profile: DoubleArray): Key {
        var best = Key(0, false, -2.0)
        for (tonic in 0 until 12) for ((minor, shape) in listOf(false to MAJOR, true to MINOR)) {
            val value = correlation(profile, DoubleArray(12) { shape[(it - tonic).mod(12)] })
            if (value > best.clarity) best = Key(tonic, minor, value)
        }
        return best.copy(clarity = maxOf(0.0, best.clarity))
    }

    private fun correlation(a: DoubleArray, b: DoubleArray): Double {
        val meanA = a.average()
        val meanB = b.average()
        var together = 0.0
        var spreadA = 0.0
        var spreadB = 0.0
        for (i in a.indices) {
            together += (a[i] - meanA) * (b[i] - meanB)
            spreadA += (a[i] - meanA) * (a[i] - meanA)
            spreadB += (b[i] - meanB) * (b[i] - meanB)
        }
        return together / (sqrt(spreadA * spreadB) + 1e-12)
    }
}

enum class MixOrderMode {
    /** Each song next to the ones closest in tempo, key and energy. */
    SMOOTH,
    /** From the calmest song to the most energetic. */
    RISING;

    val title: String get() = if (this == SMOOTH) tr("Fluido") else tr("Energia crescente")
}

/**
 * The order "Ordina per il mix" suggests for a playlist, the iPhone's. Songs are given by their place in it (a song that
 * appears twice is two songs), with their features when they have been analysed: those without can't be placed by what
 * they sound like and keep their playlist order after the others, so no song is lost and none is placed on invented values.
 */
object MixOrder {
    data class Item(val position: Int, val features: MixFeatures?)

    /** Places in the playlist, in the suggested order: the songs ordered by their analysis, then the others. */
    data class Result(val placed: List<Int>, val unplaced: List<Int>) {
        val order: List<Int> get() = placed + unplaced
    }

    /** How close two tempos are, as a ratio (0 the same): half and double tempo count as the same beat. */
    fun tempoDistance(a: Double, b: Double): Double =
        if (a > 0 && b > 0) listOf(0.5, 1.0, 2.0).minOf { abs(ln(b * it / a)) } else Double.POSITIVE_INFINITY

    /** Steps apart on the Camelot wheel: 0 the same key, 1 a neighbour (one number on, or the relative major or minor). */
    fun camelotDistance(a: Int, aMinor: Boolean, b: Int, bMinor: Boolean): Int {
        val around = abs(a - b) % 12
        return min(around, 12 - around) + if (aMinor == bMinor) 0 else 1
    }

    /** Two songs whose tempos are within 6 % of each other (or of half or double); null when one isn't known. */
    fun tempoClose(a: MixFeatures, b: MixFeatures): Boolean? {
        return tempoDistance(a.tempo ?: return null, b.tempo ?: return null) <= ln(1.06)
    }

    /** Two songs whose keys sit together on the wheel (the same or neighbours); null when one isn't known. */
    fun keysMatch(a: MixFeatures, b: MixFeatures): Boolean? {
        return camelotDistance(a.camelot ?: return null, a.minor, b.camelot ?: return null, b.minor) <= 1
    }

    /**
     * The cost of going from one song to the other (0 a perfect fit, 1 nothing in common): tempo first, then key, then
     * energy. A part that isn't known costs a middle value whichever the song is beside, so it never decides.
     */
    fun cost(a: MixFeatures, b: MixFeatures): Double {
        var tempo = 0.5
        var key = 0.5
        var energy = 0.5
        if (a.tempo != null && b.tempo != null) tempo = min(1.0, tempoDistance(a.tempo, b.tempo) / ln(1.08))
        if (a.camelot != null && b.camelot != null) key = when (camelotDistance(a.camelot, a.minor, b.camelot, b.minor)) {
            0 -> 0.0
            1 -> 0.25
            2 -> 0.6
            else -> 1.0
        }
        if (a.energy != null && b.energy != null) energy = min(1.0, abs(a.energy - b.energy) / 6)
        return 0.45 * tempo + 0.35 * key + 0.2 * energy
    }

    fun suggest(items: List<Item>, mode: MixOrderMode): Result = when (mode) {
        MixOrderMode.SMOOTH -> {
            val (usable, others) = items.partition { it.features != null }
            Result(smooth(usable), others.map { it.position })
        }
        MixOrderMode.RISING -> {
            val (usable, others) = items.partition { it.features?.energy != null }
            // Strictly by energy (between equals, the playlist's order): never a step down.
            Result(usable.sortedWith(compareBy({ it.features?.energy }, { it.position })).map { it.position }, others.map { it.position })
        }
    }

    /**
     * A chain from the playlist's first analysed song, always on to the closest song left, then improved by turning
     * stretches of it around where that makes the whole smoother (2-opt); the playlist's own order improved the same way,
     * and the smoother of the two. The same songs always give the same order.
     */
    private fun smooth(items: List<Item>): List<Int> {
        val n = items.size
        if (n <= 2) return items.map { it.position }
        val features = items.map { it.features ?: MixFeatures() }
        val costs = Array(n) { DoubleArray(n) }
        for (i in 0 until n) for (j in i + 1 until n) {
            val c = cost(features[i], features[j])
            costs[i][j] = c
            costs[j][i] = c
        }
        val chain = IntArray(n)
        val left = (1 until n).toMutableList()
        for (at in 1 until n) {
            // The closest; between equals, the one earlier in the playlist.
            val next = left.minBy { costs[chain[at - 1]][it] }
            chain[at] = next
            left.remove(next)
        }
        val passes = if (n <= 200) 40 else if (n <= 600) 6 else 0
        fun improve(path: IntArray): IntArray {
            for (pass in 0 until passes) {
                var improved = false
                for (i in 1 until n - 1) for (j in i + 1 until n) {
                    val before = costs[path[i - 1]][path[i]] + if (j + 1 < n) costs[path[j]][path[j + 1]] else 0.0
                    val after = costs[path[i - 1]][path[j]] + if (j + 1 < n) costs[path[i]][path[j + 1]] else 0.0
                    if (after < before - 1e-9) {
                        path.reverse(i, j + 1)
                        improved = true
                    }
                }
                if (!improved) break
            }
            return path
        }
        fun total(path: IntArray) = (1 until n).sumOf { costs[path[it - 1]][path[it]] }
        val fromChain = improve(chain)
        val fromPlaylist = improve(IntArray(n) { it })
        return (if (total(fromChain) < total(fromPlaylist) - 1e-9) fromChain else fromPlaylist).map { items[it].position }
    }

    /** How an order's neighbours go together, counting only the pairs where both songs are known. */
    data class Summary(val tempoPairs: Int, val tempoClose: Int, val keyPairs: Int, val keysMatch: Int)

    fun summary(order: List<Int>, features: Map<Int, MixFeatures>): Summary {
        val pairs = order.zipWithNext().mapNotNull { (a, b) -> features[a]?.let { fa -> features[b]?.let { fa to it } } }
        val tempos = pairs.mapNotNull { (a, b) -> tempoClose(a, b) }
        val keys = pairs.mapNotNull { (a, b) -> keysMatch(a, b) }
        return Summary(tempos.size, tempos.count { it }, keys.size, keys.count { it })
    }

    /** The order's total cost (lower: smoother), over the pairs where both songs are known. */
    fun totalCost(order: List<Int>, features: Map<Int, MixFeatures>): Double =
        order.zipWithNext().sumOf { (a, b) -> features[a]?.let { fa -> features[b]?.let { cost(fa, it) } } ?: 0.0 }

    /** A song's energy from 1 to 5 among [all]: the quietest 1, the loudest 5, 3 when they are all alike. */
    fun energyLevel(energy: Double, all: List<Double>): Int {
        val low = all.minOrNull() ?: return 3
        val high = all.max()
        return if (high - low > 0.5) 1 + ((energy - low) / (high - low) * 4).roundToInt().coerceIn(0, 4) else 3
    }
}
