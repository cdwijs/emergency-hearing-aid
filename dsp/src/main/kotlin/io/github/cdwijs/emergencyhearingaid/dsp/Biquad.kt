// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Second-order IIR section (RBJ audio EQ cookbook), transposed direct form II.
 * Coefficient setters do not allocate, so they are safe to call on the audio thread.
 */
class Biquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var z1 = 0.0
    private var z2 = 0.0

    fun setLowPass(sampleRate: Double, freq: Double, q: Double) {
        val (cosW, alpha) = prewarp(sampleRate, freq, q)
        set((1 - cosW) / 2, 1 - cosW, (1 - cosW) / 2, 1 + alpha, -2 * cosW, 1 - alpha)
    }

    fun setHighPass(sampleRate: Double, freq: Double, q: Double) {
        val (cosW, alpha) = prewarp(sampleRate, freq, q)
        set((1 + cosW) / 2, -(1 + cosW), (1 + cosW) / 2, 1 + alpha, -2 * cosW, 1 - alpha)
    }

    fun setAllPass(sampleRate: Double, freq: Double, q: Double) {
        val (cosW, alpha) = prewarp(sampleRate, freq, q)
        set(1 - alpha, -2 * cosW, 1 + alpha, 1 + alpha, -2 * cosW, 1 - alpha)
    }

    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    /** Magnitude response |H(e^jw)| at [freq]; used for plots and tests, not on the audio thread. */
    fun magnitudeAt(sampleRate: Double, freq: Double): Double {
        val w = 2 * PI * freq / sampleRate
        val c1 = cos(w); val s1 = sin(w)
        val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2
        val ni = -(b1 * s1 + b2 * s2)
        val dr = 1 + a1 * c1 + a2 * c2
        val di = -(a1 * s1 + a2 * s2)
        return sqrt((nr * nr + ni * ni) / (dr * dr + di * di))
    }

    private fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0 = nb0 / na0
        b1 = nb1 / na0
        b2 = nb2 / na0
        a1 = na1 / na0
        a2 = na2 / na0
    }

    private fun prewarp(sampleRate: Double, freq: Double, q: Double): Pair<Double, Double> {
        val w = 2 * PI * freq / sampleRate
        return Pair(cos(w), sin(w) / (2 * q))
    }
}

/** Q values of the two sections of a 4th-order Butterworth filter. */
internal val BUTTERWORTH4_Q = doubleArrayOf(0.5411961001461970, 1.3065629648763766)

/** Q of a 2nd-order Butterworth section; two in cascade form one Linkwitz-Riley 4th-order filter. */
internal const val BUTTERWORTH2_Q = 0.7071067811865476
