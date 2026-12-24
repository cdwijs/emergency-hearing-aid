// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cdwijs.emergencyhearingaid.audio

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.cdwijs.emergencyhearingaid.EngineStatus
import io.github.cdwijs.emergencyhearingaid.HearingAid
import io.github.cdwijs.emergencyhearingaid.MainActivity
import io.github.cdwijs.emergencyhearingaid.R

/**
 * Foreground service (type microphone) that owns the [AudioEngine].
 * Stops itself when the headphones are unplugged or disconnected.
 */
class AudioService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var am: AudioManager
    private var engine: AudioEngine? = null
    private var volumeKeys: GainVolumeKeys? = null
    private lateinit var callMode: CallMode
    private var callModeActive = false
    private var noCallMode = false
    private var input: Resolved? = null
    private var output: Resolved? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) shutdown()
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (engine == null) return
            val ids = removed.map { it.id }
            when {
                // Losing the output must never send audio to the loudspeaker: stop.
                output?.device?.id in ids -> shutdown()
                // Losing the microphone: restart, which falls back to the phone microphone.
                input?.device?.id in ids -> restartEngine()
            }
        }

        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            // Switch back as soon as a selected device that was missing reconnects.
            if (engine == null) return
            // Not after a call-mode failure: the Bluetooth mic is present, retrying would fail again.
            val inputBack = input?.fallback == true && !noCallMode &&
                Routes.resolveInput(am, HearingAid.inputDevice.value).let { !it.fallback }
            val outputBack = output?.fallback == true && Routes.resolveOutput(am, HearingAid.outputDevice.value).let { !it.fallback }
            if (inputBack || outputBack) restartEngine()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        HearingAid.init(this)
        am = getSystemService(AudioManager::class.java)
        callMode = CallMode(am)
        ContextCompat.registerReceiver(
            this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        am.registerAudioDeviceCallback(deviceCallback, main)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> shutdown()
            ACTION_RESTART -> if (engine != null) restartEngine() else stopSelf()
            else -> if (engine == null) startEngine()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopEngine()
        am.unregisterAudioDeviceCallback(deviceCallback)
        unregisterReceiver(noisyReceiver)
        super.onDestroy()
    }

    private fun startEngine() {
        // The UI checks both conditions before starting us; this is a fallback.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            fail(getString(R.string.error_no_permission))
            return
        }
        // startForeground must be called promptly after startForegroundService().
        try {
            val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        } catch (e: RuntimeException) {
            fail(e.message ?: e.javaClass.simpleName)
            return
        }
        val out = Routes.resolveOutput(am, HearingAid.outputDevice.value)
        val outDevice = out.device
        if (outDevice == null) {
            fail(getString(R.string.error_no_headphones))
            return
        }
        var inp = Routes.resolveInput(am, HearingAid.inputDevice.value)
        val btMic = inp.device?.takeIf(Routes::isBluetoothInput)
        noCallMode = false
        if (btMic != null) {
            callModeActive = callMode.enter(btMic)
            if (!callModeActive) {
                // No HFP/SCO or LE Audio voice link: fall back to the phone microphone.
                noCallMode = true
                inp = Routes.resolveInput(am, null).copy(fallback = true)
            }
        }
        val eng = AudioEngine(am, inp.device, outDevice, HearingAid.micSource.value, callModeActive) { msg ->
            main.post { fail(msg) }
        }
        eng.chain.params = HearingAid.params.value
        try {
            eng.start()
        } catch (e: Exception) {
            fail(e.message ?: e.javaClass.simpleName)
            return
        }
        engine = eng
        input = inp
        output = out
        volumeKeys = GainVolumeKeys(this)
        HearingAid.chain = eng.chain
        publishStatus()
    }

    private fun publishStatus() {
        val eng = engine ?: return
        val out = eng.routedOutput ?: output?.device ?: return
        val inp = eng.routedInput ?: input?.device
        HearingAid.setStatus(
            EngineStatus(
                running = true,
                outputName = Routes.displayName(out),
                inputName = inp?.let(Routes::displayName),
                outputShort = Routes.shortName(out),
                inputShort = inp?.let(Routes::shortName),
                inputFallback = input?.fallback == true,
                outputFallback = output?.fallback == true,
                callMode = callModeActive,
                noCallMode = noCallMode,
                bluetooth = Routes.isHighLatencyBluetooth(out),
                latencyMs = eng.latencyMs,
                sampleRate = eng.sampleRate,
            ),
        )
        // The latency estimate grows when the buffer adapts to underruns.
        main.postDelayed(::publishStatus, STATUS_INTERVAL_MS)
    }

    private fun stopEngine() {
        main.removeCallbacksAndMessages(null)
        HearingAid.chain = null
        volumeKeys?.release()
        volumeKeys = null
        engine?.stop()
        engine = null
        callMode.exit()
        callModeActive = false
        input = null
        output = null
    }

    private fun restartEngine() {
        stopEngine()
        startEngine()
    }

    private fun fail(message: String) {
        stopEngine()
        HearingAid.reportError(message)
        stopForegroundAndSelf()
    }

    private fun shutdown() {
        stopEngine()
        HearingAid.setStatus(EngineStatus())
        stopForegroundAndSelf()
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, AudioService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setOngoing(true)
            // Show content and the Stop action on the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val ACTION_STOP = "io.github.cdwijs.emergencyhearingaid.STOP"
        private const val ACTION_RESTART = "io.github.cdwijs.emergencyhearingaid.RESTART"
        private const val CHANNEL_ID = "engine"
        private const val NOTIFICATION_ID = 1
        private const val STATUS_INTERVAL_MS = 1000L

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, AudioService::class.java))

        /** Applies changed device or microphone-source settings; does nothing when stopped. */
        fun restart(context: Context) {
            context.startService(Intent(context, AudioService::class.java).setAction(ACTION_RESTART))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, AudioService::class.java).setAction(ACTION_STOP))
        }
    }
}
