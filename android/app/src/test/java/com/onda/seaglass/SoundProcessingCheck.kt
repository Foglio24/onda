package com.onda.seaglass

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import com.onda.seaglass.playback.CarNames
import com.onda.seaglass.playback.CarSeat
import com.onda.seaglass.playback.Compressor
import com.onda.seaglass.playback.HeadphoneProfile
import com.onda.seaglass.playback.Sections
import com.onda.seaglass.playback.SoundParameters
import com.onda.seaglass.playback.SoundProcessor
import com.onda.seaglass.playback.SoundState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Seaglass's own sound, as the iPhone's SoundCheck: each stage does what it says and nothing else. The same
 * checks as Windows's SoundProcessingTest, on the same file (`playback/SoundProcessing.kt`).
 */
class SoundProcessingCheck {
    private fun assertTrue(condition: Boolean, message: String = "") = org.junit.Assert.assertTrue(message, condition)
    private fun assertFalse(condition: Boolean, message: String = "") = org.junit.Assert.assertFalse(message, condition)

    private val rate = 48_000.0

    @After
    fun switchOff() = SoundParameters.update { SoundState() }

    private fun sine(frequency: Double, amplitude: Double, frames: Int, channels: Int = 2) = FloatArray(frames * channels) { index ->
        (amplitude * sin(2 * PI * frequency * (index / channels) / rate)).toFloat()
    }

    private fun rms(samples: FloatArray, from: Int = 0): Double {
        var sum = 0.0
        for (index in from until samples.size) sum += samples[index].toDouble() * samples[index]
        return sqrt(sum / (samples.size - from))
    }

    /** Runs [samples] through a processor in blocks of 1024 frames, as the engine does. */
    private fun process(samples: FloatArray, channels: Int = 2): FloatArray {
        val processor = SoundProcessor().apply { configure(rate, channels) }
        val block = FloatArray(1024 * channels)
        var offset = 0
        while (offset < samples.size) {
            val count = minOf(block.size, samples.size - offset)
            System.arraycopy(samples, offset, block, 0, count)
            processor.process(block, count / channels)
            System.arraycopy(block, 0, samples, offset, count)
            offset += count
        }
        return samples
    }

    @Test
    fun theIphonesHeadphoneModelsAreThere() {
        val all = HeadphoneProfile.all
        assertEquals(53, all.size)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        for (profile in all) {
            assertTrue(profile.filters.size in 1..HeadphoneProfile.CAPACITY, profile.id)
            // A correction never adds level.
            assertTrue(profile.peakGain() < 0.6, "${profile.id}: ${profile.peakGain()}")
        }
        assertEquals("airpods-pro-2", HeadphoneProfile.match("AirPods Pro di Luca")?.id)
        assertEquals("airpods-4", HeadphoneProfile.match("AirPods di Luca")?.id)
        assertNull(HeadphoneProfile.match("Cuffie (Realtek High Definition Audio)"))
    }

    @Test
    fun carsAreRecognizedByName() {
        assertTrue(CarNames.matches("Uconnect 5170"))
        assertTrue(CarNames.matches("BMW 12345"))
        assertTrue(CarNames.matches("UConnect5170"))
        assertFalse(CarNames.matches("JBL Synchros"))
        assertFalse(CarNames.matches("WH-1000XM4"))
        assertEquals(CarSeat.RIGHT, CarSeat.standard("GB"))
        assertEquals(CarSeat.LEFT, CarSeat.standard("IT"))
    }

    @Test
    fun theNightCurveIsTheIphones() {
        val night = Compressor(Compressor.NIGHT, rate)
        assertEquals(0.0, night.reduction(-50.0), 0.0)
        assertEquals(-15.0, night.reduction(-10.0), 1e-9)
        // Within the knee the curve bends smoothly from 0.
        assertTrue(night.reduction(-30.0) < 0 && night.reduction(-30.0) > -2)
    }

    @Test
    fun nothingSwitchedOnLeavesTheSoundAlone() {
        val input = sine(440.0, 0.5, 4_800)
        val output = process(input.copyOf())
        assertTrue(input.contentEquals(output))
    }

    @Test
    fun nightModeBringsQuietPassagesUpAndLoudOnesDown() {
        SoundParameters.update { it.copy(nightMode = true) }
        val quiet = process(sine(440.0, 0.01, 48_000))
        val loud = process(sine(440.0, 0.8, 48_000))
        // -43 dBFS is under the threshold: raised by the makeup (10 dB).
        assertEquals(10.0, 20 * kotlin.math.log10(rms(quiet, 48_000) / (0.01 / sqrt(2.0))), 0.5)
        // Loud passages come down and never pass full scale.
        assertTrue(rms(loud, 48_000) < 0.8 / sqrt(2.0))
        assertTrue(loud.all { abs(it) <= 1f && it.isFinite() })
    }

    @Test
    fun crossfeedSendsALittleOfEachSideToTheOtherEar() {
        SoundParameters.update { it.copy(crossfeed = true, plainHeadphones = true) }
        val left = FloatArray(48_000 * 2) { index -> if (index % 2 == 0) (0.5 * sin(2 * PI * 300 * (index / 2) / rate)).toFloat() else 0f }
        val output = process(left)
        val right = FloatArray(output.size / 2) { output[it * 2 + 1] }
        val leftOut = FloatArray(output.size / 2) { output[it * 2] }
        // The other ear gets it lower, the same ear about as it was.
        assertTrue(rms(right, 4_800) > 0.05 && rms(right, 4_800) < rms(leftOut, 4_800))
        // Through loudspeakers it is left as it is.
        SoundParameters.update { it.copy(plainHeadphones = false) }
        val untouched = FloatArray(4_800) { if (it % 2 == 0) 0.3f else 0f }
        assertTrue(process(untouched.copyOf()).contentEquals(untouched))
    }

    /** Tones from 200 Hz up to [top], softer as they go up as in music, with scattered phases (the iPhone's check). */
    private fun tones(top: Double, frames: Int = 144_000): FloatArray {
        val mono = DoubleArray(frames)
        var seed = 12_345L
        for (tone in 0 until 48) {
            val frequency = 200 * Math.pow(top / 200, tone / 47.0)
            seed = (seed * 1_103_515_245 + 12_345) and 0xFFFF_FFFFL
            val phase = (seed % 1_000_000) / 1_000_000.0 * 2 * PI
            val amplitude = 1 / sqrt(frequency / 200)
            for (index in 0 until frames) mono[index] += amplitude * sin(2 * PI * frequency * index / rate + phase)
        }
        val peak = mono.maxOf { abs(it) }
        return FloatArray(frames * 2) { (mono[it / 2] / peak * 0.4).toFloat() }
    }

    /** The left channel of [samples] through [sections] (written by [design]), as a level in dB from frame [from]. */
    private fun bandLevel(samples: FloatArray, from: Int, vararg design: (DoubleArray, Int) -> Unit): Double {
        val filters = DoubleArray(Sections.SIZE * design.size)
        design.forEachIndexed { index, write -> write(filters, index * Sections.SIZE) }
        val memory = DoubleArray(2 * design.size)
        var sum = 0.0
        val frames = samples.size / 2
        for (frame in 0 until frames) {
            var x = samples[frame * 2].toDouble()
            for (index in design.indices) x = Sections.run(filters, index * Sections.SIZE, memory, index * 2, x)
            if (frame >= from) sum += x * x
        }
        return 10 * kotlin.math.log10(sum / (frames - from) + 1e-30)
    }

    @Test
    fun trebleIsRestoredOnlyWhereTheStreamCutIt() {
        SoundParameters.update { it.copy(restoreTreble = true) }
        val from = 120_000
        val aboveCut = Array<(DoubleArray, Int) -> Unit>(4) { { f, at -> Sections.highPass(16_500.0, rate, f, at) } }
        val underCut = arrayOf<(DoubleArray, Int) -> Unit>(
            { f, at -> Sections.highPass(10_000.0, rate, f, at) }, { f, at -> Sections.highPass(10_000.0, rate, f, at) },
            { f, at -> Sections.lowPass(15_000.0, rate, f, at) }, { f, at -> Sections.lowPass(15_000.0, rate, f, at) },
        )
        // A stream cut at 15 kHz gets its top octave back, well under the octave below it.
        val cut = tones(15_000.0)
        val restored = process(cut.copyOf())
        val added = FloatArray(cut.size) { restored[it] - cut[it] }
        val below = bandLevel(cut, from, *underCut)
        val newOctave = bandLevel(added, from, *aboveCut) - below
        assertTrue(newOctave in -22.0..-8.0, "the new octave is $newOctave dB under the one below")
        // What was there is barely touched.
        val underChange = bandLevel(added, from, *underCut) - below
        assertTrue(underChange < -20, "the band under the cut changes by $underChange dB")
        // A stream with its whole band is left alone.
        val full = tones(20_000.0)
        val fullOut = process(full.copyOf())
        val untouched = FloatArray(full.size) { fullOut[it] - full[it] }
        assertTrue(bandLevel(untouched, from) < bandLevel(full, from) - 60, "a full-band stream changes")
        // A song without treble gets none made up.
        val lone = sine(1_000.0, 0.5, 144_000)
        val loneOut = process(lone.copyOf())
        assertTrue(bandLevel(FloatArray(lone.size) { loneOut[it] - lone[it] }, from) < -80, "a lone tone gets treble")
    }

    @Test
    fun theDriversSeatDelaysTheNearerSide() {
        SoundParameters.update { it.copy(carMode = true, inCar = true, carSeat = CarSeat.LEFT, roadNoise = false) }
        val click = FloatArray(4_800 * 2).also { it[2_000 * 2] = 0.5f; it[2_000 * 2 + 1] = 0.5f }
        val output = process(click)
        val delay = Math.round(CarSeat.DELAY * rate).toInt()
        // After the 50 ms fade in, the left side comes 67 frames later; the car's headroom is 1 dB.
        val leftAt = (0 until 4_800).maxByOrNull { abs(output[it * 2]) } ?: -1
        val rightAt = (0 until 4_800).maxByOrNull { abs(output[it * 2 + 1]) } ?: -1
        assertEquals(2_000, rightAt)
        assertEquals(2_000 + delay, leftAt)
        assertEquals(0.5 * 0.891, output[rightAt * 2 + 1].toDouble(), 0.01)
    }

    @Test
    fun theHeadphoneCorrectionFollowsItsCurve() {
        val profile = requireNotNull(HeadphoneProfile.profile("airpods-pro-2"))
        SoundParameters.update { it.copy(headphoneCorrection = true, correction = profile) }
        val sections = DoubleArray(profile.filters.size * Sections.SIZE)
        profile.filters.forEachIndexed { index, filter -> filter.design(rate, sections, index * Sections.SIZE) }
        for (frequency in listOf(100.0, 1_000.0, 6_000.0)) {
            var expected = profile.preamp
            for (index in profile.filters.indices) expected += Sections.response(sections, index * Sections.SIZE, frequency, rate)
            val output = process(sine(frequency, 0.1, 48_000))
            val gain = 20 * kotlin.math.log10(rms(output, 48_000) / (0.1 / sqrt(2.0)))
            assertEquals("at $frequency Hz", expected, gain, 0.3)
        }
    }

    @Test
    fun loudnessLiftsTheBassAtALowVolume() {
        SoundParameters.update { it.copy(loudness = true, volume = 0.1f) }
        val bass = process(sine(60.0, 0.1, 48_000))
        val middle = process(sine(1_000.0, 0.1, 48_000))
        assertTrue(rms(bass, 48_000) > rms(middle, 48_000) * 2)
        // Never louder than it came in: the lift is paid for by the preamp.
        assertTrue(rms(middle, 48_000) <= 0.1 / sqrt(2.0))
    }
}
