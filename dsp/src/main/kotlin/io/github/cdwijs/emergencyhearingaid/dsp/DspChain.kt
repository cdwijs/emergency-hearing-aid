// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.dsp

import kotlin.math.abs

/**
 * Complete processing chain: band filter → amplifier → 4-band limiter → ceiling.
 *
 * [process] is real-time safe: no allocation, no locks. Parameters are swapped by
 * assigning [params] from any thread; the change is applied at the next block.
 * Meter values are written by the audio thread and may be read from any thread.
 */
class DspChain(val sampleRate: Int) {
    @Volatile
    var params: DspParams = DspParams()

    @Volatile
    var inputPeakDb: Float = -120f
        private set

    @Volatile
    var outputPeakDb: Float = -120f
        private set

    /** Gain reduction per band in dB (≤ 0), the deepest since the last read. */
    val bandReductionDb = FloatArray(Lr4Crossover4.BANDS)

    private val fs = sampleRate.toDouble()
    private val highPass = arrayOf(Biquad(), Biquad())
    private val lowPass = arrayOf(Biquad(), Biquad())
    private val crossover = Lr4Crossover4()
    private val limiters = Array(Lr4Crossover4.BANDS) { PeakLimiter() }
    private val ceiling = CeilingLimiter()

    private var applied: DspParams? = null
    private var gainTarget = 0.0
    private var gain = 0.0
    private val gainSmoothing = Math.exp(-1.0 / (fs * GAIN_SMOOTHING_MS / 1000.0))
    private var fadeIn = 0.0
    private val fadeInStep = 1.0 / (fs * FADE_IN_MS / 1000.0)

    /** Clears filter state and restarts the fade-in. Call when (re)starting audio. */
    fun reset() {
        highPass.forEach { it.reset() }
        lowPass.forEach { it.reset() }
        crossover.reset()
        limiters.forEach { it.reset() }
        ceiling.reset()
        gain = 0.0
        fadeIn = 0.0
    }

    /** Processes [frames] mono samples of [buffer] in place. */
    fun process(buffer: FloatArray, frames: Int) {
        val p = params
        if (p !== applied) apply(p)

        var inPeak = 0.0
        var outPeak = 0.0
        for (i in 0 until frames) {
            var x = buffer[i].toDouble()
            inPeak = maxOf(inPeak, abs(x))

            x = highPass[1].process(highPass[0].process(x))
            x = lowPass[1].process(lowPass[0].process(x))

            gain = gainSmoothing * gain + (1 - gainSmoothing) * gainTarget
            if (fadeIn < 1.0) fadeIn = minOf(1.0, fadeIn + fadeInStep)
            x *= gain * fadeIn

            crossover.process(x)
            var sum = 0.0
            for (b in 0 until Lr4Crossover4.BANDS) sum += limiters[b].process(crossover.bands[b])

            val y = ceiling.process(sum)
            outPeak = maxOf(outPeak, abs(y))
            buffer[i] = y.toFloat()
        }

        inputPeakDb = linToDb(inPeak).toFloat()
        outputPeakDb = linToDb(outPeak).toFloat()
        for (b in 0 until Lr4Crossover4.BANDS) {
            bandReductionDb[b] = linToDb(limiters[b].takeMinGain()).toFloat()
        }
    }

    private fun apply(raw: DspParams) {
        val p = raw.sanitized(sampleRate)
        for (i in 0..1) {
            highPass[i].setHighPass(fs, p.highPassHz.toDouble(), BUTTERWORTH4_Q[i])
            lowPass[i].setLowPass(fs, p.lowPassHz.toDouble(), BUTTERWORTH4_Q[i])
        }
        crossover.setFrequencies(
            fs,
            p.crossoverHz[0].toDouble(),
            p.crossoverHz[1].toDouble(),
            p.crossoverHz[2].toDouble(),
        )
        for (b in 0 until Lr4Crossover4.BANDS) {
            val band = p.bands[b]
            limiters[b].configure(
                fs,
                band.thresholdDb.toDouble(),
                band.attackMs.toDouble(),
                band.releaseMs.toDouble(),
            )
        }
        ceiling.configure(fs, p.ceilingDb.toDouble())
        gainTarget = dbToLin(p.gainDb.toDouble())
        applied = raw
    }

    companion object {
        const val GAIN_SMOOTHING_MS = 20.0
        const val FADE_IN_MS = 500.0
    }
}

/**
 * Combined magnitude response in dB of the band filter and amplifier for [params],
 * at each frequency in [freqs]. Intended for UI plots; allocates.
 */
fun filterResponseDb(params: DspParams, sampleRate: Int, freqs: DoubleArray): DoubleArray {
    val p = params.sanitized(sampleRate)
    val fs = sampleRate.toDouble()
    val sections = (0..1).flatMap { i ->
        listOf(
            Biquad().apply { setHighPass(fs, p.highPassHz.toDouble(), BUTTERWORTH4_Q[i]) },
            Biquad().apply { setLowPass(fs, p.lowPassHz.toDouble(), BUTTERWORTH4_Q[i]) },
        )
    }
    return DoubleArray(freqs.size) { k ->
        var mag = 1.0
        for (s in sections) mag *= s.magnitudeAt(fs, freqs[k])
        linToDb(mag) + p.gainDb
    }
}
