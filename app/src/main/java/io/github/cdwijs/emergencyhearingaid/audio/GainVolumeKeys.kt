// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.audio

import android.content.Context
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import io.github.cdwijs.emergencyhearingaid.HearingAid
import io.github.cdwijs.emergencyhearingaid.dsp.DspParams
import kotlin.math.roundToInt

/**
 * Routes the hardware volume keys to the amplifier gain while the engine runs, also
 * with the screen locked. A media session with "remote" playback receives the keys
 * instead of the media stream.
 *
 * Raising the gain only reduces dynamic range: the limiter ceiling caps the output,
 * and Android's media volume (with its hearing-protection warning and sound-dose
 * limits) still applies on top. The app never changes the media volume itself.
 */
class GainVolumeKeys(context: Context) {
    private val steps = ((DspParams.GAIN_MAX_DB - DspParams.GAIN_MIN_DB) / HearingAid.GAIN_KEY_STEP_DB).toInt()

    private val provider = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, steps, toStep(HearingAid.params.value.gainDb)) {
        override fun onAdjustVolume(direction: Int) {
            HearingAid.stepGain(direction)
        }

        override fun onSetVolumeTo(volume: Int) {
            HearingAid.setParams(
                HearingAid.params.value.copy(gainDb = DspParams.GAIN_MIN_DB + volume * HearingAid.GAIN_KEY_STEP_DB),
            )
        }
    }

    private val session = MediaSession(context, "EmergencyHearingAid").apply {
        setPlaybackToRemote(provider)
        // The system sends volume keys only to a session that reports it is playing.
        setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        isActive = true
    }

    init {
        // Keep the system volume bar in sync when the gain changes from the slider or a key.
        HearingAid.gainListener = { gain -> provider.currentVolume = toStep(gain) }
    }

    fun release() {
        HearingAid.gainListener = null
        session.isActive = false
        session.release()
    }

    private fun toStep(gainDb: Float) = ((gainDb - DspParams.GAIN_MIN_DB) / HearingAid.GAIN_KEY_STEP_DB).roundToInt()
}
