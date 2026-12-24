// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class DspTest {
    private val fs = 48000

    private fun sine(freq: Double, amplitude: Double, n: Int) =
        DoubleArray(n) { amplitude * sin(2 * PI * freq * it / fs) }

    private fun peak(x: DoubleArray, from: Int) = x.drop(from).maxOf { abs(it) }

    private fun rms(x: DoubleArray, from: Int) = sqrt(x.drop(from).sumOf { it * it } / (x.size - from))

    @Test
    fun butterworth4HasMinus3dBAtCutoff() {
        val sections = BUTTERWORTH4_Q.map { q -> Biquad().apply { setLowPass(fs.toDouble(), 1000.0, q) } }
        val mag = sections.fold(1.0) { acc, s -> acc * s.magnitudeAt(fs.toDouble(), 1000.0) }
        assertEquals(-3.01, linToDb(mag), 0.05)
    }

    @Test
    fun crossoverBandsSumToFlatMagnitude() {
        for (freq in listOf(60.0, 300.0, 500.0, 1000.0, 1500.0, 2500.0, 4000.0, 9000.0)) {
            val xo = Lr4Crossover4().apply { setFrequencies(fs.toDouble(), 500.0, 1500.0, 4000.0) }
            val input = sine(freq, 0.5, fs)
            val out = DoubleArray(input.size) { i -> xo.process(input[i]); xo.bands.sum() }
            // RMS over whole periods: sampled peaks miss the true peak at high frequencies.
            val gainDb = linToDb(rms(out, fs / 2) / rms(input, fs / 2))
            assertEquals("sum at $freq Hz", 0.0, gainDb, 0.05)
        }
    }

    @Test
    fun crossoverRoutesFrequenciesToTheirBand() {
        val expected = mapOf(100.0 to 0, 900.0 to 1, 2500.0 to 2, 10000.0 to 3)
        for ((freq, band) in expected) {
            val xo = Lr4Crossover4().apply { setFrequencies(fs.toDouble(), 500.0, 1500.0, 4000.0) }
            val levels = DoubleArray(4)
            sine(freq, 1.0, fs).forEachIndexed { i, x ->
                xo.process(x)
                if (i > fs / 2) for (b in 0..3) levels[b] = maxOf(levels[b], abs(xo.bands[b]))
            }
            assertEquals("loudest band for $freq Hz", band, levels.indices.maxBy { levels[it] })
        }
    }

    @Test
    fun peakLimiterHoldsThresholdAfterAttack() {
        val lim = PeakLimiter().apply { configure(fs.toDouble(), -12.0, 1.0, 80.0) }
        val out = sine(1000.0, 1.0, fs).map { lim.process(it) }.toDoubleArray()
        assertTrue(linToDb(peak(out, fs / 10)) < -11.5)
    }

    @Test
    fun outputNeverExceedsCeilingAtMaximumGain() {
        val chain = DspChain(fs)
        chain.params = DspParams(gainDb = 40f, ceilingDb = -3f, bands = List(4) { BandParams(thresholdDb = 0f) })
        val rnd = Random(42)
        val ceiling = dbToLin(-3.0)
        val buf = FloatArray(192)
        repeat(1000) {
            for (i in buf.indices) buf[i] = (rnd.nextDouble(-1.0, 1.0)).toFloat()
            chain.process(buf, buf.size)
            buf.forEach { assertTrue("sample $it above ceiling", abs(it) <= ceiling + 1e-6) }
        }
        assertTrue(chain.outputPeakDb <= -3f + 1e-3f)
    }

    @Test
    fun chainAppliesGainInPassband() {
        val chain = DspChain(fs)
        chain.params = DspParams(gainDb = 20f, ceilingDb = -1f, bands = List(4) { BandParams(thresholdDb = 0f) })
        val input = sine(1000.0, 0.01, fs * 2)
        val buf = FloatArray(input.size) { input[it].toFloat() }
        chain.process(buf, buf.size)
        val gainDb = linToDb(buf.drop(fs).maxOf { abs(it.toDouble()) } / 0.01)
        assertEquals(20.0, gainDb, 0.3)
    }

    @Test
    fun sanitizedEnforcesSafeRanges() {
        val p = DspParams(
            highPassHz = 1f, lowPassHz = 30000f, gainDb = 90f, ceilingDb = 6f,
            crossoverHz = listOf(4000f, 500f, 510f),
        ).sanitized(fs)
        assertEquals(DspParams.HIGH_PASS_MIN, p.highPassHz)
        assertEquals(DspParams.LOW_PASS_MAX, p.lowPassHz)
        assertEquals(DspParams.GAIN_MAX_DB, p.gainDb)
        assertEquals(DspParams.CEILING_MAX_DB, p.ceilingDb)
        assertTrue(p.crossoverHz.zipWithNext().all { (a, b) -> b >= a * 1.25f })
    }

    @Test
    fun filterResponseIncludesGain() {
        val db = filterResponseDb(DspParams(gainDb = 24f), fs, doubleArrayOf(1000.0, 30.0))
        assertEquals(24.0, db[0], 0.5)
        assertTrue(db[1] < 0.0)
    }
}
