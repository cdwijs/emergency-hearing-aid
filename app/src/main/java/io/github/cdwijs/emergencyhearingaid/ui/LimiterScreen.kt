// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.cdwijs.emergencyhearingaid.R
import io.github.cdwijs.emergencyhearingaid.dsp.BandParams
import io.github.cdwijs.emergencyhearingaid.dsp.DspParams

@Composable
fun LimiterScreen(params: DspParams, onParams: (DspParams) -> Unit) {
    var band by rememberSaveable { mutableIntStateOf(0) }

    fun setCrossover(i: Int, hz: Float) =
        onParams(params.copy(crossoverHz = params.crossoverHz.toMutableList().also { it[i] = Math.round(hz / 10f) * 10f }))

    fun setBand(update: (BandParams) -> BandParams) =
        onParams(params.copy(bands = params.bands.toMutableList().also { it[band] = update(it[band]) }))

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.tab_limiter), style = MaterialTheme.typography.headlineSmall)

        SectionCard(stringResource(R.string.crossovers)) {
            val labels = listOf(R.string.xo_1, R.string.xo_2, R.string.xo_3)
            params.crossoverHz.forEachIndexed { i, hz ->
                LabeledSlider(
                    stringResource(labels[i]), hz,
                    DspParams.CROSSOVER_MIN..DspParams.CROSSOVER_MAX, ::formatHz, log = true,
                ) { setCrossover(i, it) }
            }
        }

        SectionCard {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                for (i in 0 until 4) {
                    SegmentedButton(
                        selected = band == i,
                        onClick = { band = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 4),
                        label = { Text("${i + 1}") },
                    )
                }
            }
            val b = params.bands[band]
            LabeledSlider(
                stringResource(R.string.threshold), b.thresholdDb,
                DspParams.THRESHOLD_MIN_DB..0f, { formatDb(it) + "FS" },
            ) { v -> setBand { it.copy(thresholdDb = Math.round(v).toFloat()) } }
            LabeledSlider(
                stringResource(R.string.attack), b.attackMs,
                DspParams.ATTACK_MIN_MS..DspParams.ATTACK_MAX_MS, ::formatMs, log = true,
            ) { v -> setBand { it.copy(attackMs = v) } }
            LabeledSlider(
                stringResource(R.string.release), b.releaseMs,
                DspParams.RELEASE_MIN_MS..DspParams.RELEASE_MAX_MS, ::formatMs, log = true,
            ) { v -> setBand { it.copy(releaseMs = v) } }
        }

        SectionCard {
            LabeledSlider(
                stringResource(R.string.ceiling), params.ceilingDb,
                DspParams.CEILING_MIN_DB..DspParams.CEILING_MAX_DB, { formatDb(it) + "FS" },
            ) { onParams(params.copy(ceilingDb = Math.round(it).toFloat())) }
            Text(
                stringResource(R.string.ceiling_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedButton(onClick = { onParams(DspParams()) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.reset_defaults))
        }
    }
}
