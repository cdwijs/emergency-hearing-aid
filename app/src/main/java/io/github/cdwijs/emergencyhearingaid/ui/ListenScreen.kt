// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.cdwijs.emergencyhearingaid.EngineStatus
import io.github.cdwijs.emergencyhearingaid.HearingAid
import io.github.cdwijs.emergencyhearingaid.R
import io.github.cdwijs.emergencyhearingaid.audio.AudioService
import io.github.cdwijs.emergencyhearingaid.audio.Routes
import io.github.cdwijs.emergencyhearingaid.dsp.DspParams
import kotlinx.coroutines.delay

private val BAND_LABELS = listOf("Low", "Low-mid", "High-mid", "High")

@Composable
fun ListenScreen(params: DspParams, status: EngineStatus, onParams: (DspParams) -> Unit) {
    val context = LocalContext.current
    var hint by remember { mutableStateOf<String?>(null) }
    val noHeadphones = stringResource(R.string.error_no_headphones)
    val noPermission = stringResource(R.string.error_no_permission)

    fun startIfPossible() {
        hint = null
        val am = context.getSystemService(AudioManager::class.java)
        if (Routes.resolveOutput(am, HearingAid.outputDevice.value).device == null) {
            hint = noHeadphones
        } else {
            AudioService.start(context)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.RECORD_AUDIO] == true) startIfPossible() else hint = noPermission
    }

    // Poll the meters while running; the audio thread writes them once per block.
    var inDb by remember { mutableFloatStateOf(-120f) }
    var outDb by remember { mutableFloatStateOf(-120f) }
    var reduction by remember { mutableStateOf(List(4) { 0f }) }
    LaunchedEffect(status.running) {
        while (status.running) {
            HearingAid.chain?.let { c ->
                inDb = c.inputPeakDb
                outDb = c.outputPeakDb
                reduction = c.bandReductionDb.toList()
            }
            delay(33)
        }
        inDb = -120f
        outDb = -120f
        reduction = List(4) { 0f }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.tab_listen), style = MaterialTheme.typography.headlineSmall)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.running && status.inputName != null) {
                AssistChip(onClick = {}, label = { Text("🎤 ${status.inputName}") })
            }
            if (status.running && status.outputName != null) {
                AssistChip(onClick = {}, label = {
                    Text("🎧 ${status.outputName} · ~${status.latencyMs} ms · ${status.sampleRate} Hz")
                })
            }
            if (status.running && status.inputFallback) {
                AssistChip(
                    onClick = {},
                    label = { Text(stringResource(R.string.warning_input_fallback)) },
                    colors = AssistChipDefaults.assistChipColors(labelColor = MeterAmber),
                )
            }
            if (status.running && status.outputFallback) {
                AssistChip(
                    onClick = {},
                    label = { Text(stringResource(R.string.warning_output_fallback)) },
                    colors = AssistChipDefaults.assistChipColors(labelColor = MeterAmber),
                )
            }
            if (status.running && status.bluetooth) {
                AssistChip(
                    onClick = {},
                    label = { Text(stringResource(R.string.warning_bluetooth)) },
                    colors = AssistChipDefaults.assistChipColors(labelColor = MeterAmber),
                )
            }
        }

        Button(
            onClick = {
                if (status.running) {
                    AudioService.stop(context)
                } else {
                    val needed = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }.filter { !context.hasPermission(it) }
                    if (needed.isEmpty()) startIfPossible() else permissionLauncher.launch(needed.toTypedArray())
                }
            },
            shape = CircleShape,
            modifier = Modifier.size(168.dp).align(Alignment.CenterHorizontally),
            colors = if (status.running) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
        ) {
            Text(stringResource(if (status.running) R.string.stop else R.string.start), fontSize = 22.sp)
        }

        (hint ?: status.error)?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        SectionCard {
            LabeledSlider(
                stringResource(R.string.gain), params.gainDb,
                DspParams.GAIN_MIN_DB..DspParams.GAIN_MAX_DB, ::formatSignedDb,
            ) { onParams(params.copy(gainDb = Math.round(it).toFloat())) }
            LevelMeter("IN", inDb)
            LevelMeter("OUT", outDb)
        }

        SectionCard(stringResource(R.string.gain_reduction)) {
            Row(Modifier.fillMaxWidth().height(96.dp)) {
                BAND_LABELS.forEachIndexed { b, label ->
                    ReductionBar(label, reduction[b], Modifier.weight(1f))
                }
            }
        }

        BatteryHint()

        Text(
            stringResource(R.string.disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun Context.hasPermission(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
