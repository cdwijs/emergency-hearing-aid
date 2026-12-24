// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.audio

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Bluetooth microphones are only reachable in call mode: classic Bluetooth through
 * HFP/SCO, LE Audio through its voice ("conversational") stream. This switches the
 * phone into communication mode with the Bluetooth device as call device.
 */
class CallMode(private val am: AudioManager) {
    private var active = false

    /** Returns false when the device does not offer call mode; nothing is changed then. */
    fun enter(mic: AudioDeviceInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 31) {
            val device = communicationDevice(am, mic) ?: return false
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (!am.setCommunicationDevice(device)) {
                am.mode = AudioManager.MODE_NORMAL
                return false
            }
        } else {
            @Suppress("DEPRECATION")
            if (!am.isBluetoothScoAvailableOffCall) return false
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            // SCO connects asynchronously; until then Android records from the phone mic.
            @Suppress("DEPRECATION")
            am.startBluetoothSco()
            @Suppress("DEPRECATION")
            am.isBluetoothScoOn = true
        }
        active = true
        return true
    }

    companion object {
        /** Whether [mic] can be used through call mode right now, without switching anything. */
        fun isAvailable(am: AudioManager, mic: AudioDeviceInfo): Boolean =
            if (Build.VERSION.SDK_INT >= 31) {
                communicationDevice(am, mic) != null
            } else {
                @Suppress("DEPRECATION")
                am.isBluetoothScoAvailableOffCall
            }

        @RequiresApi(31)
        private fun communicationDevice(am: AudioManager, mic: AudioDeviceInfo): AudioDeviceInfo? =
            am.availableCommunicationDevices.firstOrNull {
                (it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) &&
                    Routes.sameDevice(it, mic)
            }
    }

    fun exit() {
        if (!active) return
        active = false
        if (Build.VERSION.SDK_INT >= 31) {
            am.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            am.isBluetoothScoOn = false
            @Suppress("DEPRECATION")
            am.stopBluetoothSco()
        }
        am.mode = AudioManager.MODE_NORMAL
    }
}
