// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid

import android.content.Context
import io.github.cdwijs.emergencyhearingaid.audio.DeviceKey
import io.github.cdwijs.emergencyhearingaid.audio.MicSource
import io.github.cdwijs.emergencyhearingaid.dsp.DspChain
import io.github.cdwijs.emergencyhearingaid.dsp.DspParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** State shown in the UI about the running engine. */
data class EngineStatus(
    val running: Boolean = false,
    val outputName: String? = null,
    val inputName: String? = null,
    val outputShort: String? = null,
    val inputShort: String? = null,
    /** The selected microphone is not connected; the phone microphone is used instead. */
    val inputFallback: Boolean = false,
    /** The selected output is not connected; automatic headphone selection is used instead. */
    val outputFallback: Boolean = false,
    /** A Bluetooth microphone is used through call mode, with its quality limits. */
    val callMode: Boolean = false,
    /** The selected Bluetooth microphone could not enter call mode; the phone microphone is used. */
    val noCallMode: Boolean = false,
    val bluetooth: Boolean = false,
    val latencyMs: Int? = null,
    val sampleRate: Int? = null,
    val error: String? = null,
) {
    /** Anything on the Setup screen the user should look at. */
    val hasWarning: Boolean get() = running && (bluetooth || inputFallback || outputFallback || callMode || noCallMode)
}

/**
 * Process-wide shared state between the UI and [audio.AudioService].
 * The service and the activity always run in the same process.
 */
object HearingAid {
    private lateinit var store: ParamStore

    private val _params = MutableStateFlow(DspParams())
    val params: StateFlow<DspParams> = _params.asStateFlow()

    private val _micSource = MutableStateFlow(MicSource.UNPROCESSED)
    val micSource: StateFlow<MicSource> = _micSource.asStateFlow()

    private val _inputDevice = MutableStateFlow<DeviceKey?>(null)
    val inputDevice: StateFlow<DeviceKey?> = _inputDevice.asStateFlow()

    private val _outputDevice = MutableStateFlow<DeviceKey?>(null)
    val outputDevice: StateFlow<DeviceKey?> = _outputDevice.asStateFlow()

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    /** The running chain, for live parameter updates and metering. Null when stopped. */
    @Volatile
    var chain: DspChain? = null
        internal set

    fun init(context: Context) {
        if (::store.isInitialized) return
        store = ParamStore(context.applicationContext)
        _params.value = store.loadParams()
        _micSource.value = store.loadMicSource()
        _inputDevice.value = store.inputDevice
        _outputDevice.value = store.outputDevice
    }

    fun setParams(params: DspParams) {
        val gainChanged = params.gainDb != _params.value.gainDb
        _params.value = params
        chain?.params = params
        store.save(params)
        if (gainChanged) gainListener?.invoke(params.gainDb)
    }

    /** Changes the gain by [steps] × [GAIN_KEY_STEP_DB], clamped to the allowed range. */
    fun stepGain(steps: Int) {
        val p = _params.value
        val gain = (p.gainDb + steps * GAIN_KEY_STEP_DB).coerceIn(DspParams.GAIN_MIN_DB, DspParams.GAIN_MAX_DB)
        setParams(p.copy(gainDb = gain))
    }

    /** Called on the main thread when the gain changes; used by the volume-key session. */
    internal var gainListener: ((Float) -> Unit)? = null

    const val GAIN_KEY_STEP_DB = 2f

    fun setMicSource(source: MicSource) {
        _micSource.value = source
        store.save(source)
    }

    fun setInputDevice(key: DeviceKey?) {
        _inputDevice.value = key
        store.inputDevice = key
    }

    fun setOutputDevice(key: DeviceKey?) {
        _outputDevice.value = key
        store.outputDevice = key
    }

    var batteryHintDismissed: Boolean
        get() = store.batteryHintDismissed
        set(value) {
            store.batteryHintDismissed = value
        }

    internal fun setStatus(status: EngineStatus) {
        _status.value = status
    }

    fun reportError(message: String) {
        _status.value = EngineStatus(error = message)
    }
}
