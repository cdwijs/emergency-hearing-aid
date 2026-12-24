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

    /** Best headphone output: wired/USB first (lowest latency), then Bluetooth. Never the speaker. */
    fun findHeadphones(am: AudioManager): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in wired || it.type in bluetooth }
            .minByOrNull { if (it.type in wired) 0 else 1 }

    /** The phone's own microphone, so a headset microphone is not used by accident. */
    fun findBuiltInMic(am: AudioManager): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

    /** Classic A2DP adds 100–250 ms; LE Audio and hearing-aid profiles are much lower. */
    fun isHighLatencyBluetooth(device: AudioDeviceInfo): Boolean =
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP

    /** Rough extra latency of the output link, added to the buffer estimate. */
    fun linkLatencyMs(device: AudioDeviceInfo): Int = when {
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 200
        device.type in bluetooth -> 30
        else -> 0
    }

    fun displayName(device: AudioDeviceInfo): String {
        val kind = when (device.type) {
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
            else -> "Bluetooth LE"
        }
        val name = device.productName?.toString()?.takeIf { it.isNotBlank() && it != Build.MODEL }
        return if (name != null) "$kind · $name" else kind
    }
}
