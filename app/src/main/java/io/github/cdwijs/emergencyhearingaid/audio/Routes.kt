// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.audio

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build

/** Microphone source as passed to AudioRecord. */
enum class MicSource {
    /** Raw signal without OEM AGC/noise suppression, if the device supports it. */
    UNPROCESSED,
    VOICE_RECOGNITION,
    MIC;

    fun resolve(am: AudioManager): Int = when (this) {
        UNPROCESSED ->
            if (am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
                MediaRecorder.AudioSource.UNPROCESSED
            } else {
                MediaRecorder.AudioSource.VOICE_RECOGNITION
            }
        VOICE_RECOGNITION -> MediaRecorder.AudioSource.VOICE_RECOGNITION
        MIC -> MediaRecorder.AudioSource.MIC
    }
}

/**
 * Persistable identity of an audio device. [AudioDeviceInfo.getId] changes on every
 * reconnect, so a selection is stored as type, product name and address instead.
 */
data class DeviceKey(val type: Int, val name: String, val address: String) {
    fun encode(): String = "$type|$name|$address"

    companion object {
        fun of(d: AudioDeviceInfo) = DeviceKey(
            d.type,
            d.productName?.toString().orEmpty(),
            if (Build.VERSION.SDK_INT >= 28) d.address.orEmpty() else "",
        )

        fun decode(s: String?): DeviceKey? {
            val parts = s?.split('|', limit = 3) ?: return null
            if (parts.size != 3) return null
            val type = parts[0].toIntOrNull() ?: return null
            return DeviceKey(type, parts[1], parts[2])
        }
    }
}

/** Device chosen for a stream, and whether it is a fallback because the selected one is missing. */
data class Resolved(val device: AudioDeviceInfo?, val fallback: Boolean)

object Routes {
    private val wired = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
    )

    private val bluetooth = buildSet {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        if (Build.VERSION.SDK_INT >= 28) add(AudioDeviceInfo.TYPE_HEARING_AID)
        if (Build.VERSION.SDK_INT >= 31) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    /** Inputs that are not microphones (call audio, tuners, internal loopbacks). Everything else is offered. */
    private val nonMicInputs = buildSet {
        add(AudioDeviceInfo.TYPE_TELEPHONY)
        add(AudioDeviceInfo.TYPE_FM_TUNER)
        add(AudioDeviceInfo.TYPE_TV_TUNER)
        if (Build.VERSION.SDK_INT >= 31) add(AudioDeviceInfo.TYPE_REMOTE_SUBMIX)
    }

    /** Bluetooth microphones; they only work in call mode, see [CallMode]. */
    private val bluetoothInputs = buildSet {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        if (Build.VERSION.SDK_INT >= 31) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    /**
     * Outputs that can be selected manually. A generic USB audio device (hub, DAC) is
     * allowed here because the user picks it explicitly; automatic mode skips it since
     * it may be a loudspeaker.
     */
    private val usableOutputs = wired + bluetooth + AudioDeviceInfo.TYPE_USB_DEVICE

    fun inputs(am: AudioManager): List<AudioDeviceInfo> =
        am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .filter { it.type !in nonMicInputs }
            .sortedBy {
                when {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC -> 0
                    it.type in bluetoothInputs -> 2
                    else -> 1
                }
            }

    fun outputs(am: AudioManager): List<AudioDeviceInfo> =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in usableOutputs }
            .sortedBy { if (it.type in bluetooth) 1 else 0 }

    fun isBluetoothInput(device: AudioDeviceInfo): Boolean = device.type in bluetoothInputs

    fun isBluetoothInput(key: DeviceKey): Boolean = key.type in bluetoothInputs

    /**
     * Bluetooth headphones whose microphone Android does not offer: they are connected
     * for media only and have no call mode (HFP/SCO or LE Audio voice).
     */
    fun bluetoothWithoutMic(am: AudioManager): List<AudioDeviceInfo> {
        val mics = am.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type in bluetoothInputs }
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in bluetooth }
            .filter { out -> mics.none { sameDevice(it, out) } }
            .distinctBy { it.productName?.toString() }
    }

    /** Same physical device: equal address where available, otherwise equal product name. */
    fun sameDevice(a: AudioDeviceInfo, b: AudioDeviceInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 28 && a.address.isNotBlank() && b.address.isNotBlank()) return a.address == b.address
        return a.productName?.toString() == b.productName?.toString()
    }

    /** Selected input, or the phone's own microphone in automatic mode or when the selection is missing. */
    fun resolveInput(am: AudioManager, selection: DeviceKey?): Resolved {
        val builtIn = inputs(am).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        if (selection == null) return Resolved(builtIn, fallback = false)
        val match = find(inputs(am), selection)
        return if (match != null) Resolved(match, false) else Resolved(builtIn, fallback = true)
    }

    /** Selected output, or the best headphones in automatic mode or when the selection is missing. Never the speaker. */
    fun resolveOutput(am: AudioManager, selection: DeviceKey?): Resolved {
        val auto = findHeadphones(am)
        if (selection == null) return Resolved(auto, fallback = false)
        val match = find(outputs(am), selection)
        return if (match != null) Resolved(match, false) else Resolved(auto, fallback = true)
    }

    /** Best headphone output: wired/USB first (lowest latency), then Bluetooth. */
    private fun findHeadphones(am: AudioManager): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in wired || it.type in bluetooth }
            .minByOrNull { if (it.type in wired) 0 else 1 }

    /** Exact match first; otherwise same type and name (a USB address changes with the port). */
    private fun find(devices: List<AudioDeviceInfo>, key: DeviceKey): AudioDeviceInfo? =
        devices.firstOrNull { DeviceKey.of(it) == key }
            ?: devices.firstOrNull { it.type == key.type && it.productName?.toString().orEmpty() == key.name }

    /** Classic A2DP adds 100–250 ms; LE Audio and hearing-aid profiles are much lower. */
    fun isHighLatencyBluetooth(device: AudioDeviceInfo): Boolean =
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP

    /** Rough extra latency of the output link, added to the buffer estimate. */
    fun linkLatencyMs(device: AudioDeviceInfo): Int = when {
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 200
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 40
        device.type in bluetooth -> 30
        else -> 0
    }

    fun displayName(device: AudioDeviceInfo): String = displayName(DeviceKey.of(device))

    /** Full name for lists and details, e.g. "USB audio · Hub Mic" or "Phone microphone (back)". */
    fun displayName(key: DeviceKey): String {
        val kind = kindName(key.type)
        // The built-in mic reports the phone model as name; its address tells bottom/back mics apart.
        if (key.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
            return if (key.address.isNotBlank()) "$kind (${key.address})" else kind
        }
        val name = key.name.takeIf { it.isNotBlank() && it != Build.MODEL }
        return if (name != null) "$kind · $name" else kind
    }

    /** Compact name for the Listen screen, e.g. "USB headset". */
    fun shortName(device: AudioDeviceInfo): String = when (device.type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Phone mic"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired"
        else -> kindName(device.type)
    }

    private fun kindName(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Phone microphone"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB audio"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
        AudioDeviceInfo.TYPE_HEARING_AID -> "Hearing aid"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth (call mode)"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "Line in"
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Digital in"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_DOCK -> "Dock"
        AudioDeviceInfo.TYPE_AUX_LINE -> "Aux in"
        else -> "Audio device ($type)"
    }
}
