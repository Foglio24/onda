package com.onda.seaglass.playback

import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

// Seaglass's own sound, as on the iPhone (Seaglass/Player/SoundProcessing.swift): the same stages, the
// same numbers. The file is the same in the Android and Windows apps except for its package.

/**
 * Second-order sections kept as five numbers each (b0, b1, b2, a1, a2; a0 = 1) in a DoubleArray, so the
 * audio thread designs and runs them without making objects. The designs are Robert Bristow-Johnson's
 * Audio EQ Cookbook, as the iPhone's `Biquad`.
 */
object Sections {
    const val SIZE = 5

    fun identity(into: DoubleArray, at: Int) {
        into[at] = 1.0; into[at + 1] = 0.0; into[at + 2] = 0.0; into[at + 3] = 0.0; into[at + 4] = 0.0
    }

    fun peaking(frequency: Double, gain: Double, q: Double, sampleRate: Double, into: DoubleArray, at: Int) {
        if (gain == 0.0) return identity(into, at)
        val a = 10.0.pow(gain / 40)
        val w = 2 * PI * min(frequency, sampleRate * 0.45) / sampleRate
        val c = cos(w)
        val alpha = sin(w) / (2 * q)
        val a0 = 1 + alpha / a
        set(into, at, (1 + alpha * a) / a0, -2 * c / a0, (1 - alpha * a) / a0, -2 * c / a0, (1 - alpha / a) / a0)
    }

    /** A shelf: half the gain at `frequency`, all of it well below (low) or above (high). Q 1/√2 is slope 1. */
    fun shelf(high: Boolean, frequency: Double, gain: Double, q: Double, sampleRate: Double, into: DoubleArray, at: Int) {
        if (gain == 0.0) return identity(into, at)
        val a = 10.0.pow(gain / 40)
        val w = 2 * PI * min(frequency, sampleRate * 0.45) / sampleRate
        val c = cos(w)
        val root = 2 * sqrt(a) * sin(w) / (2 * max(q, 0.05))
        if (high) {
            val a0 = (a + 1) - (a - 1) * c + root
            set(
                into, at, a * ((a + 1) + (a - 1) * c + root) / a0, -2 * a * ((a - 1) + (a + 1) * c) / a0,
                a * ((a + 1) + (a - 1) * c - root) / a0, 2 * ((a - 1) - (a + 1) * c) / a0, ((a + 1) - (a - 1) * c - root) / a0,
            )
        } else {
            val a0 = (a + 1) + (a - 1) * c + root
            set(
                into, at, a * ((a + 1) - (a - 1) * c + root) / a0, 2 * a * ((a - 1) - (a + 1) * c) / a0,
                a * ((a + 1) - (a - 1) * c - root) / a0, -2 * ((a - 1) + (a + 1) * c) / a0, ((a + 1) + (a - 1) * c - root) / a0,
            )
        }
    }

    const val SLOPE_ONE = 0.707_106_781_186_547_6

    /** A second-order high-pass (Butterworth with the default `q`): nothing below `frequency`. */
    fun highPass(frequency: Double, sampleRate: Double, into: DoubleArray, at: Int, q: Double = 0.707_1) {
        val w = 2 * PI * min(frequency, sampleRate * 0.45) / sampleRate
        val c = cos(w)
        val alpha = sin(w) / (2 * q)
        val a0 = 1 + alpha
        set(into, at, (1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
    }

    /** A second-order low-pass (Butterworth with the default `q`): nothing above `frequency`. */
    fun lowPass(frequency: Double, sampleRate: Double, into: DoubleArray, at: Int, q: Double = 0.707_1) {
        val w = 2 * PI * min(frequency, sampleRate * 0.45) / sampleRate
        val c = cos(w)
        val alpha = sin(w) / (2 * q)
        val a0 = 1 + alpha
        set(into, at, (1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
    }

    /** One sample through the section at `at`, its memory at `z[m]` and `z[m + 1]` (transposed direct form II). */
    @Suppress("NOTHING_TO_INLINE")
    inline fun run(c: DoubleArray, at: Int, z: DoubleArray, m: Int, x: Double): Double {
        val y = c[at] * x + z[m]
        z[m] = c[at + 1] * x - c[at + 3] * y + z[m + 1]
        z[m + 1] = c[at + 2] * x - c[at + 4] * y
        return y
    }

    /** The section's gain in decibels at a frequency. */
    fun response(c: DoubleArray, at: Int, frequency: Double, sampleRate: Double): Double {
        val w = 2 * PI * frequency / sampleRate
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nRe = c[at] + c[at + 1] * c1 + c[at + 2] * c2
        val nIm = -(c[at + 1] * s1 + c[at + 2] * s2)
        val dRe = 1 + c[at + 3] * c1 + c[at + 4] * c2
        val dIm = -(c[at + 3] * s1 + c[at + 4] * s2)
        return 10 * log10((nRe * nRe + nIm * nIm) / (dRe * dRe + dIm * dIm))
    }

    private fun set(into: DoubleArray, at: Int, b0: Double, b1: Double, b2: Double, a1: Double, a2: Double) {
        into[at] = b0; into[at + 1] = b1; into[at + 2] = b2; into[at + 3] = a1; into[at + 4] = a2
    }
}

/**
 * "Loudness dinamica": quiet music sounds thin, as the ear hears less bass and treble at a low level than at
 * a high one (the equal-loudness contours). The lower the volume, the more the bass (a shelf at 120 Hz, up to
 * 10 dB) and a little the treble (8 kHz, up to 4 dB) are brought up against the middle; at full volume nothing
 * changes. The whole is lowered by the larger lift, so nothing clips.
 */
object LoudnessCompensation {
    const val BASS_FREQUENCY = 120.0
    const val TREBLE_FREQUENCY = 8_000.0

    /** How much quieter than full volume the device plays, in decibels, from its volume (0…1). */
    fun attenuation(volume: Float): Double {
        val level = volume.coerceIn(0.02f, 1f).toDouble()
        return (-30 * log10(level)).coerceIn(0.0, 40.0)
    }

    fun bassGain(volume: Float): Double = min(10.0, attenuation(volume) / 3)
    fun trebleGain(volume: Float): Double = min(4.0, attenuation(volume) / 8)
}

/**
 * "Crossfeed per cuffie": a record mixed for loudspeakers puts some instruments in one ear only on
 * headphones, which tires on long listening. As from loudspeakers, each ear also gets the other channel, low
 * and a little late: Bauer's stereophonic-to-binaural crossfeed as libbs2b does it (700 Hz, 4.5 dB), the
 * direct path lifted a little in the treble so a centred sound stays about the same. Two channels only.
 */
class Crossfeed(sampleRate: Double, cutoff: Double = 700.0, feed: Double = 4.5) {
    private val a0Low: Double
    private val b1Low: Double
    private val a0High: Double
    private val a1High: Double
    private val b1High: Double
    private val gain: Double
    private var low0 = 0.0; private var low1 = 0.0
    private var high0 = 0.0; private var high1 = 0.0
    private var previous0 = 0.0; private var previous1 = 0.0
    /** The last frame's result. */
    var left = 0.0; private set
    var right = 0.0; private set

    init {
        val lowGainDb = feed * -5 / 6 - 3
        val highGainDb = feed / 6 - 3
        val lowGain = 10.0.pow(lowGainDb / 20)
        val highGain = 1 - 10.0.pow(highGainDb / 20)
        val highCutoff = cutoff * 2.0.pow((lowGainDb - 20 * log10(highGain)) / 12)
        var x = exp(-2 * PI * cutoff / sampleRate)
        a0Low = lowGain * (1 - x)
        b1Low = x
        x = exp(-2 * PI * highCutoff / sampleRate)
        a0High = 1 - highGain * (1 - x)
        a1High = -x
        b1High = x
        gain = 1 / (1 - highGain + lowGain)
    }

    fun reset() {
        low0 = 0.0; low1 = 0.0; high0 = 0.0; high1 = 0.0; previous0 = 0.0; previous1 = 0.0
    }

    /** One frame: its crossfed samples are in [left] and [right] after. */
    fun run(l: Double, r: Double) {
        low0 = a0Low * l + b1Low * low0
        low1 = a0Low * r + b1Low * low1
        high0 = a0High * l + a1High * previous0 + b1High * high0
        high1 = a0High * r + a1High * previous1 + b1High * high1
        previous0 = l
        previous1 = r
        left = (high0 + low1) * gain
        right = (high1 + low0) * gain
    }
}

/**
 * A compressor on the level of all channels together (so the image doesn't shift): over a threshold the level
 * rises slower, with a soft knee, and the whole is raised. It reacts within a few milliseconds; the peaks it
 * can't catch in time are rounded by [softClip].
 */
class Compressor(val curve: Curve, sampleRate: Double) {
    /** Over `threshold` (dBFS, as a sine's RMS) the level rises `1/ratio` as fast, with a knee `knee` dB wide; the whole is raised `makeup` dB, and a reduction is let go over `release` seconds. */
    data class Curve(val threshold: Double, val ratio: Double, val knee: Double, val makeup: Double, val release: Double)

    companion object {
        /** "Modalità notte": 4:1 over -30 dBFS, raised 10 dB, let go over a quarter of a second. */
        val NIGHT = Curve(threshold = -30.0, ratio = 4.0, knee = 8.0, makeup = 10.0, release = 0.25)
        /** "Rumore della strada" in "Modalità auto": gentler (2:1, raised 8 dB) and slower (0.4 s), so it doesn't pump. */
        val ROAD = Curve(threshold = -30.0, ratio = 2.0, knee = 10.0, makeup = 8.0, release = 0.4)
    }

    private val attack = exp(-1 / (0.003 * sampleRate))
    private val release = exp(-1 / (curve.release * sampleRate))
    private val fall = exp(-1 / (0.02 * sampleRate))
    private var power = 0.0
    /** The gain reduction now, in decibels (0 or less). */
    var reduction = 0.0
        private set

    fun reset() {
        power = 0.0
        reduction = 0.0
    }

    /** The static curve: how much a level (dBFS, as a sine's RMS) is turned down, in decibels. */
    fun reduction(level: Double): Double {
        val over = level - curve.threshold
        val knee = curve.knee
        val slope = 1 / curve.ratio - 1
        if (2 * over < -knee) return 0.0
        if (2 * abs(over) <= knee) return slope * (over + knee / 2) * (over + knee / 2) / (2 * knee)
        return slope * over
    }

    /** The gain for one frame, from its loudest channel's square. */
    fun gain(peakSquare: Double): Double {
        // Rises at once, falls over 20 ms: a sudden loud passage is seen in time.
        power = if (peakSquare > power) peakSquare else fall * power + (1 - fall) * peakSquare
        // A sine's peak power is 3 dB over its RMS level, which the curve is drawn for.
        val target = reduction(10 * log10(power + 1e-12) - 3)
        val coefficient = if (target < reduction) attack else release
        reduction = coefficient * reduction + (1 - coefficient) * target
        return 10.0.pow((reduction + curve.makeup) / 20)
    }
}

/**
 * "Restauro alti": an AAC stream at 128 kbps (YouTube's usual one) has nothing above about 16 kHz, cut by the
 * encoder. When the octave above 18.5 kHz is empty while the one under it isn't, that cut is there: the top
 * octave is made again from the one below (8-10.5 kHz, rectified, which doubles its frequencies, then kept
 * above 16 kHz) and added about 9 dB under the 10-15 kHz band, following its level. Streams with their whole
 * band (Opus) are left as they are. Detection and level move over a second.
 */
class TrebleRestorer(sampleRate: Double) {
    companion object {
        /** Filters per channel: the source band (2), the new octave (3), the band under the cut (4), the octave over it (4). */
        const val SECTION_COUNT = 13
        /** -9 dB and -32 dB as power ratios. */
        private const val RELATIVE = 0.125_892_541
        private const val CUT_RATIO = 0.000_630_957_344

        /** Below 40 kHz there is no octave to restore. */
        fun isAvailable(sampleRate: Double) = sampleRate >= 40_000

        /** Writes the filters: the source band (0-1), the new octave (2-4), the band under the cut (5-8), the octave over it (9-12). */
        fun design(sampleRate: Double, into: DoubleArray) {
            val s = Sections.SIZE
            Sections.highPass(8_000.0, sampleRate, into, 0 * s)
            Sections.lowPass(10_500.0, sampleRate, into, 1 * s)
            Sections.highPass(16_000.0, sampleRate, into, 2 * s)
            Sections.highPass(16_000.0, sampleRate, into, 3 * s)
            Sections.lowPass(19_500.0, sampleRate, into, 4 * s)
            Sections.highPass(10_000.0, sampleRate, into, 5 * s)
            Sections.highPass(10_000.0, sampleRate, into, 6 * s)
            Sections.lowPass(15_000.0, sampleRate, into, 7 * s)
            Sections.lowPass(15_000.0, sampleRate, into, 8 * s)
            for (index in 9..12) Sections.highPass(18_500.0, sampleRate, into, index * s)
        }
    }

    private val slow = 0.3 * sampleRate
    private val fadeTime = 1.0 * sampleRate
    private var middle = 0.0
    private var made = 0.0
    private var top = 0.0
    /** How much of the new octave goes in (0…1), and its level against the source. */
    var amount = 0.0; private set
    var level = 0.0; private set

    fun reset() {
        middle = 0.0; made = 0.0; top = 0.0; amount = 0.0; level = 0.0
    }

    /** After a block: its mean squares (the band under the cut, the new octave, the octave over the cut). */
    fun update(blockMiddle: Double, blockMade: Double, blockTop: Double, frames: Int) {
        if (frames <= 0) return
        val k = exp(-frames / slow)
        middle = k * middle + (1 - k) * blockMiddle
        made = k * made + (1 - k) * blockMade
        top = k * top + (1 - k) * blockTop
        // Silence or a song without treble says nothing about a cut: the last verdict holds.
        if (middle > 1e-9) {
            val missing = if (top < middle * CUT_RATIO) 1.0 else 0.0
            val f = exp(-frames / fadeTime)
            amount = f * amount + (1 - f) * missing
        }
        val wanted = if (made > 1e-14) min(4.0, sqrt(middle * RELATIVE / made)) else 0.0
        level = k * level + (1 - k) * wanted
    }
}

/** Keeps a sample within full scale: untouched up to 0.9, then bent smoothly towards 1. */
fun softClip(x: Float): Float {
    val magnitude = abs(x)
    if (magnitude <= 0.9f) return x
    val bent = 0.9f + 0.1f * tanh((magnitude - 0.9f) / 0.1f)
    return if (x < 0) -bent else bent
}

/** One filter of a headphone correction curve, as AutoEq gives it. */
class ParametricFilter(val kind: Kind, val frequency: Double, val gain: Double, val q: Double) {
    enum class Kind { PEAKING, LOW_SHELF, HIGH_SHELF }

    fun design(sampleRate: Double, into: DoubleArray, at: Int) = when (kind) {
        Kind.PEAKING -> Sections.peaking(frequency, gain, q, sampleRate, into, at)
        Kind.LOW_SHELF -> Sections.shelf(false, frequency, gain, q, sampleRate, into, at)
        Kind.HIGH_SHELF -> Sections.shelf(true, frequency, gain, q, sampleRate, into, at)
    }
}

/**
 * "Correzione cuffie": a headphone model and the equalizer that brings it to the Harman target, computed by
 * AutoEq from a published measurement. The models are the iPhone app's, in `headphone-profiles.json` (written
 * by `Tools/headphone_profiles.py`).
 */
class HeadphoneProfile(
    val id: String,
    val brand: String,
    val model: String,
    /** Whose measurement the curve comes from, as AutoEq names it. */
    val source: String,
    /** Matched in the name the headphones give (see [match]). */
    val keys: List<String>,
    /** Lowers the whole so the boosts don't clip, in decibels. */
    val preamp: Double,
    val filters: List<ParametricFilter>,
) {
    /** Brand and model, shown as they are (product names aren't translated). */
    val name: String get() = "$brand $model"

    /** The highest gain of the whole curve, preamp included, in decibels. */
    fun peakGain(sampleRate: Double = 48_000.0): Double {
        val sections = DoubleArray(filters.size * Sections.SIZE)
        filters.forEachIndexed { index, filter -> filter.design(sampleRate, sections, index * Sections.SIZE) }
        var peak = Double.NEGATIVE_INFINITY
        var frequency = 20.0
        while (frequency <= 20_000) {
            var total = preamp
            for (index in filters.indices) total += Sections.response(sections, index * Sections.SIZE, frequency, sampleRate)
            peak = max(peak, total)
            frequency *= 1.02
        }
        return peak
    }

    companion object {
        /** At most this many filters per curve (AutoEq gives ten). */
        const val CAPACITY = 16

        /** The models, by brand. A file that can't be read gives none, never a crash. */
        val all: List<HeadphoneProfile> by lazy { load() }

        fun profile(id: String): HeadphoneProfile? = all.firstOrNull { it.id == id }

        /** The brands, in the order of the list. */
        val brands: List<String> get() = all.map { it.brand }.distinct()

        /**
         * The model a name gives ("AirPods Pro di Luca", "WH-1000XM5", "Cuffie (Galaxy Buds2 Pro)"): the profile
         * with the longest key found in it, so "AirPods Pro" isn't taken for "AirPods". A name that says nothing
         * about the model gives none.
         */
        fun match(name: String): HeadphoneProfile? {
            val folded = normalized(name)
            var best: HeadphoneProfile? = null
            var length = 0
            for (profile in all) for (key in profile.keys) {
                if (key.length > length && folded.contains(key)) {
                    best = profile
                    length = key.length
                }
            }
            return best
        }

        /** Lower case, letters, digits and "+" only. */
        fun normalized(name: String): String = buildString {
            for (char in name.lowercase()) if (char == '+' || char.isLetterOrDigit()) append(char)
        }

        private fun load(): List<HeadphoneProfile> = runCatching {
            val text = HeadphoneProfile::class.java.getResourceAsStream("/headphone-profiles.json")?.use { it.readBytes().decodeToString() }
                ?: return emptyList()
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                val id = entry.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val list = entry.optJSONArray("filters") ?: return@mapNotNull null
                val filters = (0 until min(list.length(), CAPACITY)).mapNotNull { i ->
                    val f = list.optJSONArray(i) ?: return@mapNotNull null
                    val kind = when (f.optString(0)) {
                        "lowShelf" -> ParametricFilter.Kind.LOW_SHELF
                        "highShelf" -> ParametricFilter.Kind.HIGH_SHELF
                        "peaking" -> ParametricFilter.Kind.PEAKING
                        else -> return@mapNotNull null
                    }
                    ParametricFilter(kind, f.optDouble(1, 1_000.0), f.optDouble(2, 0.0), f.optDouble(3, 0.7))
                }
                val keys = entry.optJSONArray("keys")?.let { k -> (0 until k.length()).map { k.optString(it) }.filter { it.isNotEmpty() } } ?: emptyList()
                HeadphoneProfile(id, entry.optString("brand"), entry.optString("model"), entry.optString("source"), keys, entry.optDouble("preamp", 0.0), filters)
            }
        }.getOrDefault(emptyList())
    }
}

/** Where the driver sits, for "Posto di guida" in "Modalità auto". */
enum class CarSeat(val key: Int) {
    /** No alignment: the same for every seat. */
    ALL(0),
    /** The driver sits on the left (traffic on the right, as in Italy): the left speakers are nearer. */
    LEFT(1),
    /** The driver sits on the right (traffic on the left, as in the UK and Japan). */
    RIGHT(2);

    companion object {
        /**
         * How much sooner the nearer side's sound reaches the driver, in seconds: the front doors are about
         * 0.8 m and 1.3 m away, half a metre apart at 343 m/s. Delaying the nearer side by as much brings a
         * voice from the driver's door back to the middle of the dashboard.
         */
        const val DELAY = 0.001_4

        fun of(key: Int?): CarSeat? = entries.firstOrNull { it.key == key }

        /** Where the driver sits in a region: on the right where traffic keeps left. */
        fun standard(region: String?): CarSeat = if (region != null && region.uppercase() in KEEPS_LEFT) RIGHT else LEFT

        /** The regions where traffic keeps left (their cars have the wheel on the right). */
        val KEEPS_LEFT = setOf(
            "AG", "AI", "AU", "BB", "BD", "BM", "BN", "BS", "BT", "BW", "CC", "CK", "CX", "CY", "DM", "FJ", "FK", "GB",
            "GD", "GG", "GY", "HK", "ID", "IE", "IM", "IN", "JE", "JM", "JP", "KE", "KI", "KN", "KY", "LC", "LK", "LS",
            "MO", "MS", "MT", "MU", "MV", "MW", "MY", "MZ", "NA", "NF", "NP", "NR", "NU", "NZ", "PG", "PK", "SB", "SC",
            "SG", "SH", "SR", "SZ", "TC", "TH", "TL", "TO", "TT", "TV", "TZ", "UG", "VC", "VG", "VI", "WS", "ZA", "ZM",
            "ZW",
        )
    }
}

/**
 * Recognizes a car's Bluetooth by the name it gives ("Uconnect 5170", "Audi MMI 3815", "VW BT 1234", "My
 * Car"). Short or common words count only as whole words, so JBL's "Synchros" isn't a Ford; long names count
 * anywhere. A car this misses, or headphones it takes for a car, are set right in Settings, per device.
 */
object CarNames {
    val words = setOf(
        "abarth", "acura", "alfa", "audi", "bmw", "buick", "byd", "cadillac", "car", "chevrolet", "chevy", "cupra",
        "dacia", "dodge", "fiat", "ford", "honda", "infiniti", "jaguar", "jeep", "kia", "lancia", "lexus", "lincoln",
        "mazda", "mbux", "mmi", "nissan", "opel", "pcm", "polestar", "porsche", "seat", "skoda", "subaru", "suzuki",
        "sync", "tesla", "toyota", "volvo", "vw",
    )
    val fragments = listOf(
        "blueme", "caraudio", "carkit", "carmultimedia", "carstereo", "chrysler", "citroen", "handsfreelink",
        "hondalink", "hyundai", "intellilink", "landrover", "maserati", "mbbluetooth", "medianav", "mercedes",
        "mitsubishi", "nissanconnect", "peugeot", "rangerover", "renault", "uconnect", "volkswagen",
    )

    fun matches(name: String): Boolean {
        val folded = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase()
        val joined = StringBuilder()
        val parts = mutableListOf<String>()
        val part = StringBuilder()
        var partIsDigits = false
        for (char in folded) {
            if (!char.isLetterOrDigit()) {
                if (part.isNotEmpty()) parts += part.toString()
                part.clear()
                continue
            }
            joined.append(char)
            // "UConnect5170" is the word "uconnect" and a number.
            val isDigit = char.isDigit()
            if (part.isNotEmpty() && isDigit != partIsDigits) {
                parts += part.toString()
                part.clear()
            }
            part.append(char)
            partIsDigits = isDigit
        }
        if (part.isNotEmpty()) parts += part.toString()
        val all = joined.toString()
        return parts.any { it in words } || fragments.any { all.contains(it) }
    }
}

/**
 * What the sound processing reads: the switches from Settings and what the device says (volume, headphones,
 * car). A new value replaces the whole (written off the audio thread), so the audio thread reads one
 * reference and never waits.
 */
data class SoundState(
    val loudness: Boolean = false,
    val volume: Float = 1f,
    val crossfeed: Boolean = false,
    /** Headphones are what plays (on Windows, where that can't always be seen, true while unknown). */
    val plainHeadphones: Boolean = false,
    val nightMode: Boolean = false,
    val restoreTreble: Boolean = false,
    val headphoneCorrection: Boolean = false,
    /** The connected headphones' correction (null with none, or none recognized). */
    val correction: HeadphoneProfile? = null,
    /** "Modalità auto", switched on; it applies while [inCar]. */
    val carMode: Boolean = false,
    val inCar: Boolean = false,
    val carSeat: CarSeat = CarSeat.LEFT,
    val roadNoise: Boolean = true,
) {
    val crossfeedActive: Boolean get() = crossfeed && plainHeadphones
    /** Not in the car: the car's own volume knob sets the level there, which the device doesn't know. */
    val loudnessActive: Boolean get() = loudness && !carActive && LoudnessCompensation.attenuation(volume) >= 0.5
    val correctionActive: Boolean get() = headphoneCorrection && correction != null
    val carActive: Boolean get() = carMode && inCar
    /** "Rumore della strada"; "Modalità notte", stronger, takes its place when both are on. */
    val roadNoiseActive: Boolean get() = carActive && roadNoise && !nightMode
    /** Switched on in Settings, whatever the route. */
    val anySwitchedOn: Boolean get() = loudness || crossfeed || nightMode || restoreTreble || headphoneCorrection || carMode
}

/** The one [SoundState] the audio thread reads. */
object SoundParameters {
    @Volatile var state = SoundState()
        private set

    @Synchronized
    fun update(change: (SoundState) -> SoundState) {
        state = change(state)
    }
}

/**
 * Runs Seaglass's own sound on interleaved float samples, after the equalizer: "Restauro alti", "Modalità
 * notte" (or the road's compression in "Modalità auto"), Loudness dinamica, "Correzione cuffie", then where
 * the sound sits (the crossfeed on headphones, the driver's seat in the car), in that order: what the song
 * lacks first, then its dynamics, then the tone for the volume and the headphones. Nothing in [process]
 * waits or allocates: all memory is made in [configure].
 */
class SoundProcessor {
    companion object {
        const val MAX_CHANNELS = 8
        /** "Modalità auto" leaves 1 dB under full scale: the car's Bluetooth compresses the sound again. */
        private const val HEADROOM = 0.891_250_938f
        /** The car's alignment: room for the delay at any sample rate (0.0014 s is 269 frames at 192 kHz). */
        private const val DELAY_CAPACITY = 512
    }

    private var state = SoundState()
    private var sampleRate = 48_000.0
    private var channels = 2

    // Loudness dinamica: two shelves; two values of filter memory per shelf and channel.
    private val loudnessSections = DoubleArray(2 * Sections.SIZE)
    private var loudnessPreamp = 1.0
    private val loudnessMemory = DoubleArray(MAX_CHANNELS * 4)
    private var designedVolume = -1f

    // Correzione cuffie: up to 16 sections, the same on every channel.
    private val correctionSections = DoubleArray(HeadphoneProfile.CAPACITY * Sections.SIZE)
    private val correctionMemory = DoubleArray(MAX_CHANNELS * HeadphoneProfile.CAPACITY * 2)
    private var correctionCount = 0
    private var correctionGain = 1.0
    private var designedCorrection: HeadphoneProfile? = null

    // Modalità notte and the road's compression: one gain per frame, from all channels.
    private var night = Compressor(Compressor.NIGHT, 48_000.0)
    private var road = Compressor(Compressor.ROAD, 48_000.0)

    // Posto di guida: a delay line per channel; a change of delay crossfades between the two readings.
    private val delayLine = FloatArray(2 * DELAY_CAPACITY)
    private var delayWrite = 0
    private var seatDelay = 0
    private var delayLeft = 0; private var delayRight = 0
    private var previousLeft = 0; private var previousRight = 0
    private var delayFade = 1.0
    private var delayFadeStep = 1.0
    private var alignmentIdle = true
    /** The car's headroom as applied at the end of the last block: it ramps in and out. */
    private var headroomGain = 1f

    // Restauro alti: the filters' memory per channel, and the new octave's level, ramped per block.
    private var restorer = TrebleRestorer(48_000.0)
    private val restorerSections = DoubleArray(TrebleRestorer.SECTION_COUNT * Sections.SIZE)
    private val restorerMemory = DoubleArray(MAX_CHANNELS * TrebleRestorer.SECTION_COUNT * 2)
    private var restoreApplied = 0.0

    private var crossfeed = Crossfeed(48_000.0)

    init {
        configure(48_000.0, 2)
    }

    /** Before audio flows in a format (it makes objects, so never on the audio thread's hot path). */
    fun configure(sampleRate: Double, channels: Int) {
        this.sampleRate = if (sampleRate > 0) sampleRate else 48_000.0
        this.channels = channels.coerceIn(1, MAX_CHANNELS)
        crossfeed = Crossfeed(this.sampleRate)
        designedVolume = -1f
        loudnessMemory.fill(0.0)
        designedCorrection = null
        correctionCount = 0
        correctionMemory.fill(0.0)
        night = Compressor(Compressor.NIGHT, this.sampleRate)
        road = Compressor(Compressor.ROAD, this.sampleRate)
        seatDelay = min(DELAY_CAPACITY - 1, Math.round(CarSeat.DELAY * this.sampleRate).toInt())
        delayFadeStep = 1 / (0.05 * this.sampleRate)
        resetAlignment()
        headroomGain = 1f
        restorer = TrebleRestorer(this.sampleRate)
        TrebleRestorer.design(this.sampleRate, restorerSections)
        restorerMemory.fill(0.0)
        restoreApplied = 0.0
        state = SoundParameters.state
    }

    /** Forgets what it heard (a seek, a new song): the filters start from silence. */
    fun reset() {
        loudnessMemory.fill(0.0)
        correctionMemory.fill(0.0)
        restorerMemory.fill(0.0)
        crossfeed.reset()
        night.reset()
        road.reset()
        delayLine.fill(0f)
    }

    /** `frames` frames of [channels] interleaved samples, in place. */
    fun process(samples: FloatArray, frames: Int) {
        val current = SoundParameters.state
        if (current !== state) {
            if (current.crossfeedActive && !state.crossfeedActive) crossfeed.reset()
            if (current.loudnessActive && !state.loudnessActive) loudnessMemory.fill(0.0)
            if (current.nightMode && !state.nightMode) night.reset()
            if (current.roadNoiseActive && !state.roadNoiseActive) road.reset()
            if (current.restoreTreble && !state.restoreTreble) {
                restorer.reset()
                restoreApplied = 0.0
                restorerMemory.fill(0.0)
            }
            state = current
        }
        val s = state
        val restoring = s.restoreTreble && TrebleRestorer.isAvailable(sampleRate)
        if (restoring) restoreTreble(samples, frames)
        val car = s.carActive
        if (s.nightMode) compress(samples, frames, night) else if (s.roadNoiseActive) compress(samples, frames, road)
        if (s.loudnessActive) {
            if (s.volume != designedVolume) designLoudness(s.volume)
            lift(samples, frames)
        }
        val profile = s.correction
        if (s.headphoneCorrection && profile != null) {
            if (profile !== designedCorrection) designCorrection(profile)
            correct(samples, frames)
        }
        // Out of the car (or with every seat chosen) the delay fades out before it stops.
        val seat = if (car) s.carSeat else CarSeat.ALL
        if (seat != CarSeat.ALL || !alignmentIdle) align(samples, frames, seat)
        val headroom = if (car) HEADROOM else 1f
        when {
            s.crossfeedActive -> {
                applyCrossfeed(samples, frames)
                headroomGain = 1f
            }
            car || headroomGain != 1f -> {
                limit(samples, frames, headroomGain, headroom)
                headroomGain = headroom
            }
            restoring || s.nightMode || s.correctionActive -> limit(samples, frames, 1f, 1f)
        }
    }

    // Loudness dinamica

    private fun designLoudness(volume: Float) {
        designedVolume = volume
        val bass = LoudnessCompensation.bassGain(volume)
        val treble = LoudnessCompensation.trebleGain(volume)
        Sections.shelf(false, LoudnessCompensation.BASS_FREQUENCY, bass, Sections.SLOPE_ONE, sampleRate, loudnessSections, 0)
        Sections.shelf(true, LoudnessCompensation.TREBLE_FREQUENCY, treble, Sections.SLOPE_ONE, sampleRate, loudnessSections, Sections.SIZE)
        loudnessPreamp = 10.0.pow(-max(bass, treble) / 20)
    }

    private fun lift(samples: FloatArray, frames: Int) {
        val c = loudnessSections
        for (channel in 0 until channels) {
            val m = channel * 4
            var index = channel
            for (frame in 0 until frames) {
                var y = samples[index] * loudnessPreamp
                y = Sections.run(c, 0, loudnessMemory, m, y)
                y = Sections.run(c, Sections.SIZE, loudnessMemory, m + 2, y)
                samples[index] = y.toFloat()
                index += channels
            }
        }
    }

    // Correzione cuffie

    private fun designCorrection(profile: HeadphoneProfile) {
        designedCorrection = profile
        correctionCount = min(profile.filters.size, HeadphoneProfile.CAPACITY)
        for (index in 0 until correctionCount) profile.filters[index].design(sampleRate, correctionSections, index * Sections.SIZE)
        correctionGain = 10.0.pow(profile.preamp / 20)
        correctionMemory.fill(0.0)
    }

    private fun correct(samples: FloatArray, frames: Int) {
        val c = correctionSections
        for (channel in 0 until channels) {
            val base = channel * HeadphoneProfile.CAPACITY * 2
            var index = channel
            for (frame in 0 until frames) {
                var y = samples[index] * correctionGain
                for (section in 0 until correctionCount) y = Sections.run(c, section * Sections.SIZE, correctionMemory, base + section * 2, y)
                samples[index] = y.toFloat()
                index += channels
            }
        }
    }

    // Modalità notte, Rumore della strada

    private fun compress(samples: FloatArray, frames: Int, compressor: Compressor) {
        // The loudest channel of each frame sets that frame's gain.
        var index = 0
        for (frame in 0 until frames) {
            var peak = 0.0
            for (channel in 0 until channels) {
                val value = samples[index + channel].toDouble()
                val square = value * value
                if (square > peak) peak = square
            }
            val gain = compressor.gain(peak)
            for (channel in 0 until channels) samples[index + channel] = (samples[index + channel] * gain).toFloat()
            index += channels
        }
    }

    // Restauro alti

    private fun restoreTreble(samples: FloatArray, frames: Int) {
        // This block's level and amount are those worked out from the blocks before it, ramped from where the
        // last block ended, so nothing steps.
        val target = restorer.amount * restorer.level
        val from = restoreApplied
        val c = restorerSections
        val z = restorerMemory
        val s = Sections.SIZE
        var middleSum = 0.0
        var madeSum = 0.0
        var topSum = 0.0
        val step = if (frames > 0) (target - from) / frames else 0.0
        for (channel in 0 until channels) {
            val m = channel * TrebleRestorer.SECTION_COUNT * 2
            var mix = from
            var index = channel
            for (frame in 0 until frames) {
                val x = samples[index].toDouble()
                // The band under the cut and the octave over it, for the detection.
                var middle = Sections.run(c, 5 * s, z, m + 10, x)
                middle = Sections.run(c, 6 * s, z, m + 12, middle)
                middle = Sections.run(c, 7 * s, z, m + 14, middle)
                middle = Sections.run(c, 8 * s, z, m + 16, middle)
                var top = Sections.run(c, 9 * s, z, m + 18, x)
                top = Sections.run(c, 10 * s, z, m + 20, top)
                top = Sections.run(c, 11 * s, z, m + 22, top)
                top = Sections.run(c, 12 * s, z, m + 24, top)
                // 8-10.5 kHz, rectified (its frequencies doubled), kept from 16 to 19.5 kHz.
                var source = Sections.run(c, 0, z, m, x)
                source = Sections.run(c, 1 * s, z, m + 2, source)
                var made = Sections.run(c, 2 * s, z, m + 4, abs(source))
                made = Sections.run(c, 3 * s, z, m + 6, made)
                made = Sections.run(c, 4 * s, z, m + 8, made)
                middleSum += middle * middle
                madeSum += made * made
                topSum += top * top
                mix += step
                samples[index] = (x + mix * made).toFloat()
                index += channels
            }
        }
        restoreApplied = target
        val count = max(1, frames * channels).toDouble()
        restorer.update(middleSum / count, madeSum / count, topSum / count, frames)
    }

    // Posto di guida

    /**
     * Delays the side nearer the driver by [seatDelay], so both sides reach them together. A change (another
     * seat, the car mode coming or going) crossfades over 50 ms from the old delay to the new one. Two
     * channels only.
     */
    private fun align(samples: FloatArray, frames: Int, seat: CarSeat) {
        // A mono episode has no left and right to line up.
        if (channels != 2) {
            resetAlignment()
            return
        }
        val wantedLeft = if (seat == CarSeat.LEFT) seatDelay else 0
        val wantedRight = if (seat == CarSeat.RIGHT) seatDelay else 0
        if (wantedLeft != delayLeft || wantedRight != delayRight) {
            // Coming back after a pause: what the line holds is old, so it starts from silence.
            if (alignmentIdle) delayLine.fill(0f)
            previousLeft = delayLeft
            previousRight = delayRight
            delayLeft = wantedLeft
            delayRight = wantedRight
            delayFade = 0.0
            alignmentIdle = false
        }
        val mask = DELAY_CAPACITY - 1
        val start = delayWrite
        for (channel in 0 until 2) {
            val offset = channel * DELAY_CAPACITY
            val delay = if (channel == 0) delayLeft else delayRight
            val oldDelay = if (channel == 0) previousLeft else previousRight
            var write = start
            var fade = delayFade
            var index = channel
            for (frame in 0 until frames) {
                delayLine[offset + write] = samples[index]
                val current = delayLine[offset + ((write - delay) and mask)]
                if (fade < 1) {
                    val old = delayLine[offset + ((write - oldDelay) and mask)]
                    samples[index] = old + (current - old) * fade.toFloat()
                    fade = min(1.0, fade + delayFadeStep)
                } else {
                    samples[index] = current
                }
                write = (write + 1) and mask
                index += 2
            }
        }
        delayWrite = (start + frames) and mask
        delayFade = min(1.0, delayFade + frames * delayFadeStep)
        if (delayFade >= 1 && delayLeft == 0 && delayRight == 0) alignmentIdle = true
    }

    private fun resetAlignment() {
        delayLeft = 0; delayRight = 0; previousLeft = 0; previousRight = 0
        delayFade = 1.0
        alignmentIdle = true
    }

    // Output

    /** Rounds what the stages above pushed over full scale, after a gain ramped from [from] to [to] over the block. */
    private fun limit(samples: FloatArray, frames: Int, from: Float, to: Float) {
        val step = if (frames > 0) (to - from) / frames else 0f
        var index = 0
        var gain = from
        for (frame in 0 until frames) {
            gain += step
            for (channel in 0 until channels) {
                samples[index] = softClip(samples[index] * gain)
                index++
            }
        }
    }

    private fun applyCrossfeed(samples: FloatArray, frames: Int) {
        if (channels != 2) return limit(samples, frames, 1f, 1f)
        var index = 0
        for (frame in 0 until frames) {
            crossfeed.run(samples[index].toDouble(), samples[index + 1].toDouble())
            samples[index] = softClip(crossfeed.left.toFloat())
            samples[index + 1] = softClip(crossfeed.right.toFloat())
            index += 2
        }
    }
}
