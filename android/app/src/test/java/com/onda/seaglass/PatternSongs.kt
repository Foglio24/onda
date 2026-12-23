package com.onda.seaglass

import com.onda.seaglass.playback.automix.Analyzer
import com.onda.seaglass.playback.automix.WindowAnalysis
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Drum patterns made here, for AutoMix's checks. */
object PatternSongs {
    /** [seconds] of a pattern at [bpm], with silence outside [soundFrom] … [soundUntil] (song time from [offset]). */
    fun window(bpm: Double, offset: Double, seconds: Double = 60.0, soundFrom: Double = 0.0, soundUntil: Double = seconds): WindowAnalysis {
        val rate = Analyzer.SAMPLE_RATE
        val out = FloatArray((seconds * rate).toInt())
        val random = Random(bpm.toInt())
        val period = 60 / bpm
        var t = soundFrom + 0.21
        var beat = 0
        while (t < soundUntil) {
            val start = (t * rate).toInt()
            for (k in 0 until (0.1 * rate).toInt()) {
                val i = start + k
                if (i >= out.size || (i.toDouble() / rate) > soundUntil) break
                val time = k.toDouble() / rate
                out[i] += (random.nextFloat() - 0.5f) * 0.5f * exp(-time * 60).toFloat()
                if (beat % 4 == 0) out[i] += (0.9 * sin(2 * PI * 60 * time) * exp(-time * 18)).toFloat()
            }
            beat++
            t += period
        }
        for (i in out.indices) if (i.toDouble() / rate in soundFrom..soundUntil) out[i] += (random.nextFloat() - 0.5f) * 0.02f
        return Analyzer.analyze(out, offset)
    }
}
