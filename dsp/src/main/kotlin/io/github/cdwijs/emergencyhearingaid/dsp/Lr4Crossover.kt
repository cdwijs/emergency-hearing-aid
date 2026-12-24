// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.dsp

/** Linkwitz-Riley 4th-order two-way split. Low + high sums to a 2nd-order all-pass. */
class Lr4Split {
    private val lp = arrayOf(Biquad(), Biquad())
    private val hp = arrayOf(Biquad(), Biquad())

    var low = 0.0
        private set
    var high = 0.0
        private set

    fun setFrequency(sampleRate: Double, freq: Double) {
        for (s in lp) s.setLowPass(sampleRate, freq, BUTTERWORTH2_Q)
        for (s in hp) s.setHighPass(sampleRate, freq, BUTTERWORTH2_Q)
    }

    fun process(x: Double) {
        low = lp[1].process(lp[0].process(x))
        high = hp[1].process(hp[0].process(x))
    }

    fun reset() {
        lp.forEach { it.reset() }
        hp.forEach { it.reset() }
    }
}

/**
 * Four-band phase-compensated LR4 crossover tree:
 *
 *     x ─ split(f2) ─ low ── AP(f3) ─ split(f1) ─ band0, band1
 *                   └ high ─ AP(f1) ─ split(f3) ─ band2, band3
 *
 * The all-pass compensation makes both halves have the same phase,
 * so the sum of the four bands has a flat magnitude response.
 */
class Lr4Crossover4 {
    private val mid = Lr4Split()
    private val lowSplit = Lr4Split()
    private val highSplit = Lr4Split()
    private val apLow = Biquad()
    private val apHigh = Biquad()

    val bands = DoubleArray(BANDS)

    fun setFrequencies(sampleRate: Double, f1: Double, f2: Double, f3: Double) {
        mid.setFrequency(sampleRate, f2)
        lowSplit.setFrequency(sampleRate, f1)
        highSplit.setFrequency(sampleRate, f3)
        apLow.setAllPass(sampleRate, f3, BUTTERWORTH2_Q)
        apHigh.setAllPass(sampleRate, f1, BUTTERWORTH2_Q)
    }

    fun process(x: Double) {
        mid.process(x)
        lowSplit.process(apLow.process(mid.low))
        highSplit.process(apHigh.process(mid.high))
        bands[0] = lowSplit.low
        bands[1] = lowSplit.high
        bands[2] = highSplit.low
        bands[3] = highSplit.high
    }

    fun reset() {
        mid.reset(); lowSplit.reset(); highSplit.reset(); apLow.reset(); apHigh.reset()
    }

    companion object {
        const val BANDS = 4
    }
}
