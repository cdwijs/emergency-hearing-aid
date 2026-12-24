// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.cdwijs.emergencyhearingaid.R
import io.github.cdwijs.emergencyhearingaid.audio.MicSource
import io.github.cdwijs.emergencyhearingaid.dsp.DspParams
import io.github.cdwijs.emergencyhearingaid.dsp.filterResponseDb
import kotlin.math.log10
import kotlin.math.pow

private const val PLOT_F_MIN = 20.0
private const val PLOT_F_MAX = 20000.0
private const val PLOT_DB_MIN = -30.0
private const val PLOT_DB_MAX = 45.0
private const val PLOT_POINTS = 160
private const val PLOT_SAMPLE_RATE = 48000

@Composable
fun FilterScreen(
    params: DspParams,
    micSource: MicSource,
    onParams: (DspParams) -> Unit,
    onMicSource: (MicSource) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.band_filter), style = MaterialTheme.typography.headlineSmall)

        SectionCard(stringResource(R.string.response)) {
            ResponsePlot(params)
        }

        SectionCard {
            LabeledSlider(
                stringResource(R.string.high_pass), params.highPassHz,
                DspParams.HIGH_PASS_MIN..DspParams.HIGH_PASS_MAX, ::formatHz, log = true,
            ) { onParams(params.copy(highPassHz = roundHz(it))) }
            LabeledSlider(
                stringResource(R.string.low_pass), params.lowPassHz,
                DspParams.LOW_PASS_MIN..DspParams.LOW_PASS_MAX, ::formatHz, log = true,
            ) { onParams(params.copy(lowPassHz = roundHz(it))) }
            Text(
                stringResource(R.string.filter_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(stringResource(R.string.mic_source)) {
            val labels = listOf(R.string.mic_unprocessed, R.string.mic_voice_recognition, R.string.mic_default)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                MicSource.entries.forEachIndexed { i, source ->
                    SegmentedButton(
                        selected = micSource == source,
                        onClick = { onMicSource(source) },
                        shape = SegmentedButtonDefaults.itemShape(i, MicSource.entries.size),
                        label = { Text(stringResource(labels[i]), maxLines = 1) },
                    )
                }
            }
            Text(
                stringResource(R.string.mic_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ResponsePlot(params: DspParams) {
    val freqs = remember {
        DoubleArray(PLOT_POINTS) { PLOT_F_MIN * (PLOT_F_MAX / PLOT_F_MIN).pow(it / (PLOT_POINTS - 1.0)) }
    }
    val response = remember(params) { filterResponseDb(params, PLOT_SAMPLE_RATE, freqs) }
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant

    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        fun x(f: Double) = (log10(f / PLOT_F_MIN) / log10(PLOT_F_MAX / PLOT_F_MIN) * size.width).toFloat()
        fun y(db: Double) = ((PLOT_DB_MAX - db.coerceIn(PLOT_DB_MIN, PLOT_DB_MAX)) /
            (PLOT_DB_MAX - PLOT_DB_MIN) * size.height).toFloat()

        for (f in listOf(100.0, 1000.0, 10000.0)) drawLine(grid, Offset(x(f), 0f), Offset(x(f), size.height))
        for (db in listOf(0.0, 20.0, 40.0)) drawLine(grid, Offset(0f, y(db)), Offset(size.width, y(db)))

        val path = Path()
        freqs.forEachIndexed { i, f ->
            if (i == 0) path.moveTo(x(f), y(response[i])) else path.lineTo(x(f), y(response[i]))
        }
        drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
    }
}

/** Round to a sensible resolution so stored values stay readable. */
private fun roundHz(hz: Float): Float = when {
    hz < 1000f -> Math.round(hz / 5f) * 5f
    else -> Math.round(hz / 50f) * 50f
}
