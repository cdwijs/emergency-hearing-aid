// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.audio

import android.Manifest
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import androidx.annotation.RequiresPermission
import io.github.cdwijs.emergencyhearingaid.dsp.DspChain

/**
 * Microphone → [DspChain] → headphones, on a dedicated real-time thread.
 * Uses the platform AudioRecord/AudioTrack in low-latency float mode.
 */
class AudioEngine(
    private val am: AudioManager,
    private val input: AudioDeviceInfo?,
    private val output: AudioDeviceInfo,
    private val micSource: MicSource,
    /** True when a Bluetooth microphone is used through call mode (see [CallMode]). */
    private val callMode: Boolean,
    private val onError: (String) -> Unit,
) {
    val sampleRate: Int = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
    private val burst: Int =
        am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()?.takeIf { it > 0 } ?: 192

    val chain = DspChain(sampleRate)

    /** Estimated mic-to-ear latency in ms; grows if the output buffer has to be enlarged. */
    @Volatile
    var latencyMs: Int = 0
        private set

    /** Input Android actually routed to; a preferred device is only a hint. */
    val routedInput: AudioDeviceInfo? get() = record?.routedDevice

    /** Output Android actually routed to. */
    val routedOutput: AudioDeviceInfo? get() = track?.routedDevice

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start() {
        val rec = createRecord()
        val trk = try {
            createTrack()
        } catch (e: Exception) {
            rec.release()
            throw e
        }
        record = rec
        track = trk
        updateLatency(trk)
        chain.reset()
        running = true
        thread = Thread({ loop(rec, trk) }, "audio-engine").apply { start() }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        record?.run { runCatching { stop() }; release() }
        track?.run { runCatching { stop() }; release() }
        record = null
        track = null
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun createRecord(): AudioRecord {
        val minBytes = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        check(minBytes > 0) { "Microphone does not support float input at $sampleRate Hz" }
        val rec = AudioRecord.Builder()
            // Call-mode (SCO / LE Audio voice) input is only routed for the voice-communication source.
            .setAudioSource(if (callMode) MediaRecorder.AudioSource.VOICE_COMMUNICATION else micSource.resolve(am))
            .setAudioFormat(format(AudioFormat.CHANNEL_IN_MONO))
            .setBufferSizeInBytes(maxOf(minBytes, burst * FLOAT_BYTES * 4))
            .build()
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            error("Could not open the microphone")
        }
        // Without this, Android records from a headset microphone as soon as one is plugged in.
        input?.let { rec.preferredDevice = it }
        return rec
    }

    private fun createTrack(): AudioTrack {
        val minBytes = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        check(minBytes > 0) { "Output does not support float audio at $sampleRate Hz" }
        val trk = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(trackUsage())
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(format(AudioFormat.CHANNEL_OUT_MONO))
            .setBufferSizeInBytes(maxOf(minBytes, burst * FLOAT_BYTES * 2))
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (trk.state != AudioTrack.STATE_INITIALIZED) {
            trk.release()
            error("Could not open the audio output")
        }
        trk.preferredDevice = output
        // Start with the smallest buffer and grow it on underruns.
        trk.bufferSizeInFrames = minOf(trk.bufferCapacityInFrames, burst * 2)
        return trk
    }

    /**
     * In call mode, the same Bluetooth earbuds can only play over the call link; any
     * other output (e.g. wired earbuds) keeps normal media playback.
     */
    private fun trackUsage(): Int =
        if (callMode && input != null && Routes.sameDevice(input, output)) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_MEDIA
        }

    private fun loop(rec: AudioRecord, trk: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val buf = FloatArray(burst)
        try {
            rec.startRecording()
            trk.write(buf, 0, burst, AudioTrack.WRITE_BLOCKING) // prime with one burst of silence
            trk.play()
            var underruns = trk.underrunCount
            while (running) {
                val n = rec.read(buf, 0, burst, AudioRecord.READ_BLOCKING)
                if (n < 0) {
                    onError("Microphone read failed ($n)")
                    break
                }
                chain.process(buf, n)
                if (trk.write(buf, 0, n, AudioTrack.WRITE_BLOCKING) < 0) {
                    onError("Audio output failed")
                    break
                }
                val u = trk.underrunCount
                if (u > underruns) {
                    underruns = u
                    if (trk.bufferSizeInFrames + burst <= trk.bufferCapacityInFrames) {
                        trk.bufferSizeInFrames += burst
                        updateLatency(trk)
                    }
                }
            }
        } catch (e: Exception) {
            onError(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun updateLatency(trk: AudioTrack) {
        val frames = trk.bufferSizeInFrames + burst * 2 // output buffer + input burst + processing burst
        latencyMs = frames * 1000 / sampleRate + Routes.linkLatencyMs(output)
    }

    private fun format(channelMask: Int) = AudioFormat.Builder()
        .setSampleRate(sampleRate)
        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
        .setChannelMask(channelMask)
        .build()

    private companion object {
        const val FLOAT_BYTES = 4
    }
}
