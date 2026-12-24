// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.dsp

import kotlin.math.abs
import kotlin.math.exp

/**
 * Feed-forward peak limiter without look-ahead. A peak envelope follower with
 * separate attack and release time constants drives the gain; following the
 * envelope instead of the raw waveform avoids gain modulation at audio rate.
 * An attack time of 0 makes it a brick-wall limiter.
 */
class PeakLimiter {
    private var threshold = 1.0
    private var attackCoef = 0.0
    private var releaseCoef = 0.0
    private var envelope = 0.0
    private var gain = 1.0

    /** Lowest gain since the last [takeMinGain] call, for metering. */
    private var minGain = 1.0

    fun configure(sampleRate: Double, thresholdDb: Double, attackMs: Double, releaseMs: Double) {
        threshold = dbToLin(thresholdDb)
        attackCoef = timeCoef(sampleRate, attackMs)
        releaseCoef = timeCoef(sampleRate, releaseMs)
    }

    fun process(x: Double): Double {
        val level = abs(x)
        val coef = if (level > envelope) attackCoef else releaseCoef
        envelope = coef * envelope + (1 - coef) * level
        gain = if (envelope > threshold) threshold / envelope else 1.0
        if (gain < minGain) minGain = gain
        return x * gain
    }

    /** Returns the deepest gain reduction (linear, ≤ 1) since the previous call and resets it. */
    fun takeMinGain(): Double {
        val g = minGain
        minGain = gain
        return g
    }

    fun reset() {
        envelope = 0.0
        gain = 1.0
        minGain = 1.0
    }

    private fun timeCoef(sampleRate: Double, ms: Double): Double =
        if (ms <= 0.0) 0.0 else exp(-1.0 / (sampleRate * ms / 1000.0))
}

/** Final safety stage: brick-wall limiter followed by a hard clamp at the ceiling. */
class CeilingLimiter {
    private val limiter = PeakLimiter()
    private var ceiling = 1.0

    fun configure(sampleRate: Double, ceilingDb: Double) {
        ceiling = dbToLin(ceilingDb)
        limiter.configure(sampleRate, ceilingDb, attackMs = 0.0, releaseMs = 50.0)
    }

    fun process(x: Double): Double {
        val y = limiter.process(x)
        return if (y > ceiling) ceiling else if (y < -ceiling) -ceiling else y
    }

    fun takeMinGain(): Double = limiter.takeMinGain()

    fun reset() = limiter.reset()
}

internal fun dbToLin(db: Double): Double = Math.pow(10.0, db / 20.0)

internal fun linToDb(lin: Double): Double = 20.0 * Math.log10(maxOf(lin, 1e-9))
