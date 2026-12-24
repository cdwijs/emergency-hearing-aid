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
    private var output: AudioDeviceInfo? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) shutdown()
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.id == output?.id }) shutdown()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        HearingAid.init(this)
        am = getSystemService(AudioManager::class.java)
        ContextCompat.registerReceiver(
            this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        am.registerAudioDeviceCallback(deviceCallback, main)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> shutdown()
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
        val out = Routes.findHeadphones(am)
        if (out == null) {
            fail(getString(R.string.error_no_headphones))
            return
        }
        val eng = AudioEngine(am, out, HearingAid.micSource.value) { msg -> main.post { fail(msg) } }
        eng.chain.params = HearingAid.params.value
        try {
            eng.start()
        } catch (e: Exception) {
            fail(e.message ?: e.javaClass.simpleName)
            return
        }
        engine = eng
        output = out
        HearingAid.chain = eng.chain
        publishStatus()
    }

    private fun publishStatus() {
        val eng = engine ?: return
        val out = output ?: return
        HearingAid.setStatus(
            EngineStatus(
                running = true,
                outputName = Routes.displayName(out),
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
        engine?.stop()
        engine = null
        output = null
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
        private const val CHANNEL_ID = "engine"
        private const val NOTIFICATION_ID = 1
        private const val STATUS_INTERVAL_MS = 1000L

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, AudioService::class.java))

        fun stop(context: Context) {
            context.startService(Intent(context, AudioService::class.java).setAction(ACTION_STOP))
        }
    }
}
