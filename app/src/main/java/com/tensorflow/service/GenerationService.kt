package com.tensorflow.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.tensorflow.MainActivity
import com.tensorflow.engine.EngineState
import com.tensorflow.engine.GenEngine
import com.tensorflow.engine.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps generation running while the app is
 * backgrounded or the screen is locked. It observes the shared [GenEngine]
 * state, mirrors it into a low-priority notification and holds a partial
 * wake lock until the run finishes.
 */
class GenerationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotify = 0L
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification("Preparing…", indeterminate = true)
        if (Build.VERSION.SDK_INT >= 29) {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        started = true
        acquireWakeLock()

        scope.launch {
            GenEngine.state.collect { s ->
                when (s) {
                    is EngineState.Running -> {
                        // progress collector drives throttled notification updates
                    }
                    is EngineState.Done -> {
                        when (s.op) {
                            GenEngine.OP_GENERATE, GenEngine.OP_UPSCALE -> {
                                if (Prefs.getBoolean(this@GenerationService, Prefs.NOTIFY_COMPLETION, true)) {
                                    showResultNotification("Generation complete", s.result?.let { "${it.width}×${it.height}" } ?: "Done")
                                }
                            }
                            GenEngine.OP_LOAD -> {
                                if (Prefs.getBoolean(this@GenerationService, Prefs.NOTIFY_COMPLETION, true)) {
                                    showResultNotification("Model loaded", "Weights in memory · ready to generate")
                                }
                            }
                            // Unload needs no notification.
                        }
                        stopSelf()
                    }
                    is EngineState.Failed -> {
                        if (Prefs.getBoolean(this@GenerationService, Prefs.NOTIFY_ERROR, true)) {
                            val title = when (s.op) {
                                GenEngine.OP_LOAD -> "Model load failed"
                                else -> "Generation failed"
                            }
                            showResultNotification(title, s.message.take(140))
                        }
                        stopSelf()
                    }
                    EngineState.Idle -> stopSelf()
                }
            }
        }
        scope.launch {
            GenEngine.progress.collect { p ->
                if (Prefs.getBoolean(this@GenerationService, Prefs.NOTIFY_PROGRESS, true)) {
                    updateProgressNotification(s2(p))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun showResultNotification(title: String, text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.tensorflow.R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(RESULT_NOTIFICATION_ID, n)
    }

    private fun s2(p: com.tensorflow.engine.EngineProgress): String =
        if (p.total > 0) "${p.stage} ${p.completed}/${p.total}" else p.stage

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun updateProgressNotification(text: String) {
        if (!started) return
        val now = System.currentTimeMillis()
        if (now - lastNotify < 900) return
        lastNotify = now
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(
            NOTIFICATION_ID,
            buildNotification(text.ifBlank { "Working…" }, indeterminate = false)
        )
    }

    private fun buildNotification(text: String, indeterminate: Boolean): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Image generation", NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.tensorflow.R.drawable.ic_stat_notify)
            .setContentTitle("TensorFlow")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, indeterminate)
            .setContentIntent(pi)
            .addAction(
                com.tensorflow.R.drawable.ic_stat_notify, "Cancel",
                PendingIntent.getBroadcast(
                    this, 1, Intent(this, GenerationCancelReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock != null) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TensorFlow:generation").apply {
            setReferenceCounted(false)
            acquire(WAKELOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
    }

    companion object {
        private const val CHANNEL_ID = "tensordiff_generation"
        private const val NOTIFICATION_ID = 1001
        private const val RESULT_NOTIFICATION_ID = 1002
        private const val WAKELOCK_TIMEOUT_MS = 30L * 60L * 1000L
    }
}
