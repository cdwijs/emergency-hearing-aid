// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.dsp

/** Settings of one limiter band. */
data class BandParams(
    val thresholdDb: Float = -12f,
    val attackMs: Float = 1f,
    val releaseMs: Float = 80f,
)

/**
 * Immutable parameter snapshot. The UI publishes a new instance; the audio thread
 * picks it up at the next block boundary.
 */
data class DspParams(
    val highPassHz: Float = 200f,
    val lowPassHz: Float = 6000f,
    val gainDb: Float = 20f,
    val crossoverHz: List<Float> = listOf(500f, 1500f, 4000f),
    val bands: List<BandParams> = List(Lr4Crossover4.BANDS) { BandParams() },
    val ceilingDb: Float = -3f,
) {
    /** Returns a copy with every value forced into its safe range for [sampleRate]. */
    fun sanitized(sampleRate: Int): DspParams {
        val nyquistSafe = sampleRate * 0.45f
        val hp = highPassHz.coerceIn(HIGH_PASS_MIN, HIGH_PASS_MAX)
        val lp = lowPassHz.coerceIn(LOW_PASS_MIN, minOf(LOW_PASS_MAX, nyquistSafe))
        val xo = (crossoverHz + List(3) { DEFAULT_XO[it] }).take(3)
            .map { it.coerceIn(CROSSOVER_MIN, minOf(CROSSOVER_MAX, nyquistSafe)) }
            .sorted()
        // Keep at least a third of an octave between crossover points.
        val x1 = xo[0]
        val x2 = maxOf(xo[1], x1 * MIN_XO_RATIO)
        val x3 = maxOf(xo[2], x2 * MIN_XO_RATIO).coerceAtMost(nyquistSafe)
        return DspParams(
            highPassHz = hp,
            lowPassHz = lp,
            gainDb = gainDb.coerceIn(GAIN_MIN_DB, GAIN_MAX_DB),
            crossoverHz = listOf(x1, x2, x3),
            bands = (bands + List(Lr4Crossover4.BANDS) { BandParams() }).take(Lr4Crossover4.BANDS).map {
                BandParams(
                    thresholdDb = it.thresholdDb.coerceIn(THRESHOLD_MIN_DB, 0f),
                    attackMs = it.attackMs.coerceIn(ATTACK_MIN_MS, ATTACK_MAX_MS),
                    releaseMs = it.releaseMs.coerceIn(RELEASE_MIN_MS, RELEASE_MAX_MS),
                )
            },
            ceilingDb = ceilingDb.coerceIn(CEILING_MIN_DB, CEILING_MAX_DB),
        )
    }

    companion object {
        const val HIGH_PASS_MIN = 50f
        const val HIGH_PASS_MAX = 1000f
        const val LOW_PASS_MIN = 2000f
        const val LOW_PASS_MAX = 12000f
        const val GAIN_MIN_DB = 0f
        const val GAIN_MAX_DB = 40f
        const val CROSSOVER_MIN = 150f
        const val CROSSOVER_MAX = 8000f
        const val THRESHOLD_MIN_DB = -40f
        const val ATTACK_MIN_MS = 0.1f
        const val ATTACK_MAX_MS = 50f
        const val RELEASE_MIN_MS = 10f
        const val RELEASE_MAX_MS = 1000f
        const val CEILING_MIN_DB = -30f

        /** The ceiling can never be raised above this, to protect the user's hearing. */
        const val CEILING_MAX_DB = -1f
        private const val MIN_XO_RATIO = 1.26f
        private val DEFAULT_XO = listOf(500f, 1500f, 4000f)
    }
}
