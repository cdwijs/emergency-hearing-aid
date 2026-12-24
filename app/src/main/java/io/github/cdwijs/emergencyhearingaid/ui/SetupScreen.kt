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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.cdwijs.emergencyhearingaid.EngineStatus
import io.github.cdwijs.emergencyhearingaid.R
import io.github.cdwijs.emergencyhearingaid.audio.CallMode
import io.github.cdwijs.emergencyhearingaid.audio.DeviceKey
import io.github.cdwijs.emergencyhearingaid.audio.MicSource
import io.github.cdwijs.emergencyhearingaid.audio.Routes

/** One row in a device list: null key = automatic. */
private data class DeviceOption(val key: DeviceKey?, val title: String, val detail: String?, val connected: Boolean)

@Composable
fun SetupScreen(
    status: EngineStatus,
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
    var btWithoutMic by remember { mutableStateOf(Routes.bluetoothWithoutMic(am)) }
    DisposableEffect(am) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
            fun refresh() {
                inputs = Routes.inputs(am)
                outputs = Routes.outputs(am)
                btWithoutMic = Routes.bluetoothWithoutMic(am)
            }
        }
        am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        onDispose { am.unregisterAudioDeviceCallback(callback) }
    }

    val notConnected = stringResource(R.string.device_not_connected)
    val nearYou = stringResource(R.string.device_mic_near_you)
    val btLatency = stringResource(R.string.device_bt_latency)
    val usbSpeaker = stringResource(R.string.device_usb_output)
    val btCallMode = stringResource(R.string.device_bt_mic)
    val btCallModeMissing = stringResource(R.string.device_bt_mic_no_call_mode)

    val inputOptions = deviceOptions(
        auto = DeviceOption(null, stringResource(R.string.device_auto), stringResource(R.string.device_auto_input), true),
        connected = inputs,
        selected = inputDevice,
        notConnected = notConnected,
    ) { d ->
        when {
            Routes.isBluetoothInput(d) -> if (CallMode.isAvailable(am, d)) btCallMode else btCallModeMissing
            d.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || d.type == AudioDeviceInfo.TYPE_USB_HEADSET -> nearYou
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

        InUseCard(status, am, inputDevice, outputDevice, inputs, outputs)

        SectionCard(stringResource(R.string.setup_microphone)) {
            DeviceList(inputOptions, inputDevice, onInputDevice)
            // Bluetooth headphones connected for media only: their microphone is not reachable.
            for (d in btWithoutMic) {
                DisabledDevice(Routes.displayName(d), stringResource(R.string.device_bt_no_mic))
            }
            Note(stringResource(R.string.setup_microphone_note))
            val anyBluetoothMic = inputs.any(Routes::isBluetoothInput) || btWithoutMic.isNotEmpty() ||
                inputDevice?.let(Routes::isBluetoothInput) == true
            if (anyBluetoothMic) Note(stringResource(R.string.bt_mic_limitations))
        }

        SectionCard(stringResource(R.string.setup_output)) {
            DeviceList(outputOptions, outputDevice, onOutputDevice)
            Note(stringResource(R.string.setup_output_note))
        }

        MediaVolumeCard(am)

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

/**
 * What is actually used. While running: the devices Android routed to. While stopped:
 * what the current selection resolves to with the devices connected now.
 */
@Composable
private fun InUseCard(
    status: EngineStatus,
    am: AudioManager,
    inputDevice: DeviceKey?,
    outputDevice: DeviceKey?,
    // Passed so the preview is recomputed when devices are plugged in or removed.
    inputs: List<AudioDeviceInfo>,
    outputs: List<AudioDeviceInfo>,
) {
    val none = stringResource(R.string.in_use_none)
    SectionCard(stringResource(if (status.running) R.string.in_use_running else R.string.in_use_stopped)) {
        if (status.running) {
            InUseRow(stringResource(R.string.setup_microphone), status.inputName ?: none)
            InUseRow(stringResource(R.string.setup_output), status.outputName ?: none)
            InUseRow(
                stringResource(R.string.in_use_latency),
                stringResource(R.string.in_use_latency_value, status.latencyMs ?: 0, status.sampleRate ?: 0),
            )
            if (status.noCallMode) {
                Warning(stringResource(R.string.warning_no_call_mode))
            } else if (status.inputFallback) {
                Warning(stringResource(R.string.warning_input_fallback))
            }
            if (status.callMode) Warning(stringResource(R.string.warning_call_mode))
            if (status.outputFallback) Warning(stringResource(R.string.warning_output_fallback))
            if (status.bluetooth) Warning(stringResource(R.string.warning_bluetooth))
        } else {
            val input = remember(inputDevice, inputs) { Routes.resolveInput(am, inputDevice) }
            val output = remember(outputDevice, outputs) { Routes.resolveOutput(am, outputDevice) }
            InUseRow(stringResource(R.string.setup_microphone), input.device?.let(Routes::displayName) ?: none)
            InUseRow(stringResource(R.string.setup_output), output.device?.let(Routes::displayName) ?: none)
            if (input.fallback) Warning(stringResource(R.string.warning_input_fallback))
            input.device?.takeIf(Routes::isBluetoothInput)?.let { mic ->
                Warning(
                    stringResource(
                        if (CallMode.isAvailable(am, mic)) R.string.warning_call_mode else R.string.warning_no_call_mode,
                    ),
                )
            }
            if (output.fallback) Warning(stringResource(R.string.warning_output_fallback))
            if (output.device?.let(Routes::isHighLatencyBluetooth) == true) {
                Warning(stringResource(R.string.warning_bluetooth))
            }
        }
    }
}

/**
 * Android's headphone (media) volume. The hardware keys control the gain while the
 * amplifier runs, so this card is the way to set it. It goes through the normal
 * volume adjustment with the system UI, so Android's hearing-protection warning
 * appears and is obeyed.
 */
@Composable
private fun MediaVolumeCard(am: AudioManager) {
    val max = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    var level by remember { mutableIntStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    fun adjust(direction: Int) {
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        level = am.getStreamVolume(AudioManager.STREAM_MUSIC)
    }
    SectionCard(stringResource(R.string.media_volume)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { adjust(AudioManager.ADJUST_LOWER) }) { Text("−") }
            Text(
                "$level / $max",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { adjust(AudioManager.ADJUST_RAISE) }) { Text("+") }
        }
        Note(stringResource(R.string.media_volume_note))
    }
}

@Composable
private fun InUseRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

@Composable
private fun Warning(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MeterAmber)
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
private fun DisabledDevice(title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = false, onClick = null, enabled = false)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MeterAmber)
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
