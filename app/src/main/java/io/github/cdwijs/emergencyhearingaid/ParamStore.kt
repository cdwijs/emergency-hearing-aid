// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid

import android.content.Context
import androidx.core.content.edit
import io.github.cdwijs.emergencyhearingaid.audio.DeviceKey
import io.github.cdwijs.emergencyhearingaid.audio.MicSource
import io.github.cdwijs.emergencyhearingaid.dsp.BandParams
import io.github.cdwijs.emergencyhearingaid.dsp.DspParams

/** Persists the DSP settings in SharedPreferences, one key per value. */
class ParamStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun loadParams(): DspParams {
        val d = DspParams()
        return DspParams(
            highPassHz = prefs.getFloat("hpf", d.highPassHz),
            lowPassHz = prefs.getFloat("lpf", d.lowPassHz),
            gainDb = prefs.getFloat("gain", d.gainDb),
            crossoverHz = d.crossoverHz.mapIndexed { i, f -> prefs.getFloat("xo$i", f) },
            bands = d.bands.mapIndexed { i, b ->
                BandParams(
                    thresholdDb = prefs.getFloat("band${i}_thr", b.thresholdDb),
                    attackMs = prefs.getFloat("band${i}_att", b.attackMs),
                    releaseMs = prefs.getFloat("band${i}_rel", b.releaseMs),
                )
            },
            ceilingDb = prefs.getFloat("ceiling", d.ceilingDb),
        )
    }

    fun save(p: DspParams) = prefs.edit {
        putFloat("hpf", p.highPassHz)
        putFloat("lpf", p.lowPassHz)
        putFloat("gain", p.gainDb)
        p.crossoverHz.forEachIndexed { i, f -> putFloat("xo$i", f) }
        p.bands.forEachIndexed { i, b ->
            putFloat("band${i}_thr", b.thresholdDb)
            putFloat("band${i}_att", b.attackMs)
            putFloat("band${i}_rel", b.releaseMs)
        }
        putFloat("ceiling", p.ceilingDb)
    }

    fun loadMicSource(): MicSource =
        MicSource.entries.firstOrNull { it.name == prefs.getString("mic", null) } ?: MicSource.UNPROCESSED

    fun save(source: MicSource) = prefs.edit { putString("mic", source.name) }

    /** Selected microphone; null means automatic (the phone's own microphone). */
    var inputDevice: DeviceKey?
        get() = DeviceKey.decode(prefs.getString("input_device", null))
        set(value) = prefs.edit { putString("input_device", value?.encode()) }

    /** Selected output; null means automatic (wired/USB headphones first, then Bluetooth). */
    var outputDevice: DeviceKey?
        get() = DeviceKey.decode(prefs.getString("output_device", null))
        set(value) = prefs.edit { putString("output_device", value?.encode()) }

    var batteryHintDismissed: Boolean
        get() = prefs.getBoolean("battery_hint_dismissed", false)
        set(value) = prefs.edit { putBoolean("battery_hint_dismissed", value) }
}
