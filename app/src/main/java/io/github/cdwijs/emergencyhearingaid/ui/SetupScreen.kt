// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.ui

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.cdwijs.emergencyhearingaid.R
import io.github.cdwijs.emergencyhearingaid.audio.DeviceKey
import io.github.cdwijs.emergencyhearingaid.audio.MicSource
import io.github.cdwijs.emergencyhearingaid.audio.Routes

/** One row in a device list: null key = automatic. */
private data class DeviceOption(val key: DeviceKey?, val title: String, val detail: String?, val connected: Boolean)

@Composable
fun SetupScreen(
    inputDevice: DeviceKey?,
    outputDevice: DeviceKey?,
    micSource: MicSource,
    onInputDevice: (DeviceKey?) -> Unit,
    onOutputDevice: (DeviceKey?) -> Unit,
    onMicSource: (MicSource) -> Unit,
) {
    val context = LocalContext.current
    val am = remember { context.getSystemService(AudioManager::class.java) }

    // Re-read the device lists whenever something is plugged in or removed.
    var inputs by remember { mutableStateOf(Routes.inputs(am)) }
    var outputs by remember { mutableStateOf(Routes.outputs(am)) }
    DisposableEffect(am) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
            fun refresh() {
                inputs = Routes.inputs(am)
                outputs = Routes.outputs(am)
            }
        }
        am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        onDispose { am.unregisterAudioDeviceCallback(callback) }
    }

    val notConnected = stringResource(R.string.device_not_connected)
    val nearYou = stringResource(R.string.device_mic_near_you)
    val btLatency = stringResource(R.string.device_bt_latency)
    val usbSpeaker = stringResource(R.string.device_usb_output)

    val inputOptions = deviceOptions(
        auto = DeviceOption(null, stringResource(R.string.device_auto), stringResource(R.string.device_auto_input), true),
        connected = inputs,
        selected = inputDevice,
        notConnected = notConnected,
    ) { d ->
        when (d.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET -> nearYou
            else -> null
        }
    }
    val outputOptions = deviceOptions(
        auto = DeviceOption(null, stringResource(R.string.device_auto), stringResource(R.string.device_auto_output), true),
        connected = outputs,
        selected = outputDevice,
        notConnected = notConnected,
    ) { d ->
        when {
            Routes.isHighLatencyBluetooth(d) -> btLatency
            d.type == AudioDeviceInfo.TYPE_USB_DEVICE -> usbSpeaker
            else -> null
        }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.tab_setup), style = MaterialTheme.typography.headlineSmall)

        SectionCard(stringResource(R.string.setup_microphone)) {
            DeviceList(inputOptions, inputDevice, onInputDevice)
            Note(stringResource(R.string.setup_microphone_note))
        }

        SectionCard(stringResource(R.string.setup_output)) {
            DeviceList(outputOptions, outputDevice, onOutputDevice)
            Note(stringResource(R.string.setup_output_note))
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
            Note(stringResource(R.string.mic_note))
        }
    }
}

/** Automatic first, then connected devices, then the saved selection if it is not connected. */
private fun deviceOptions(
    auto: DeviceOption,
    connected: List<AudioDeviceInfo>,
    selected: DeviceKey?,
    notConnected: String,
    detail: (AudioDeviceInfo) -> String?,
): List<DeviceOption> {
    val present = connected.map { DeviceOption(DeviceKey.of(it), Routes.displayName(it), detail(it), true) }
        .distinctBy { it.key }
    val missing = selected?.takeIf { sel -> present.none { it.key == sel } }
        ?.let { listOf(DeviceOption(it, Routes.displayName(it), notConnected, false)) }
        .orEmpty()
    return listOf(auto) + present + missing
}

@Composable
private fun DeviceList(options: List<DeviceOption>, selected: DeviceKey?, onSelect: (DeviceKey?) -> Unit) {
    Column(Modifier.selectableGroup()) {
        for (option in options) {
            Row(
                Modifier.fillMaxWidth()
                    .selectable(selected = option.key == selected, role = Role.RadioButton) { onSelect(option.key) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option.key == selected, onClick = null)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(
                        option.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (option.connected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    option.detail?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
