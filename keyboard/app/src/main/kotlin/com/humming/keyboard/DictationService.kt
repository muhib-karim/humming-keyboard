package com.humming.keyboard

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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/** Foreground microphone service keeping dictation alive with the screen off. */
class DictationService : Service() {
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when {
            intent?.action == ACTION_STOP -> handleStopAction()
            intent == null || !active -> abortStart()
            else -> promoteToForeground()
        }
        return START_NOT_STICKY
    }

    private fun handleStopAction() {
        active = false
        running = false
        onStopRequested?.invoke()
        stopSelf()
    }

    private fun abortStart() {
        running = false
        stopSelf()
    }

    private fun promoteToForeground() {
        val n = notification(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
        }
        if (started.isFailure) {
            val cause = started.exceptionOrNull()?.javaClass?.simpleName ?: "unknown"
            Log.w("HUMMING", "dictation service could not go foreground: $cause")
            active = false
            running = false
            stopSelf()
            return
        }
        if (wake == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "humming:dictation").apply {
                setReferenceCounted(false)
                acquire(WAKE_TIMEOUT_MS)
            }
        }
        running = true
    }

    override fun onDestroy() {
        running = false
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        runCatching { wake?.let { if (it.isHeld) it.release() } }
        wake = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "humming_dictation"
        const val NOTIFICATION_ID = 4711
        const val ACTION_STOP = "com.humming.keyboard.action.STOP_DICTATION"
        const val WAKE_TIMEOUT_MS = 12L * 60 * 60 * 1000
        private const val BRAND_COLOR = 0xFFE5486B.toInt()

        @Volatile var onStopRequested: (() -> Unit)? = null

        @Volatile private var active = false

        @Volatile var running = false
            private set

        /**
         * Uses [Context.startService] instead of [Context.startForegroundService] so Android never
         * enforces a fatal 5 s foreground-promotion deadline if microphone FGS is denied (Android
         * 14–17 while-in-use restrictions on IME windows), if dictation stops before `onStartCommand`
         * runs, or if the main thread stalls. `onStartCommand` still promotes immediately to a
         * microphone foreground service whenever permitted.
         */
        fun begin(ctx: Context): Boolean {
            active = true
            return runCatching {
                ctx.startService(Intent(ctx, DictationService::class.java))
                true
            }.getOrElse {
                active = false
                running = false
                Log.w("HUMMING", "dictation service not started: ${it.javaClass.simpleName}")
                false
            }
        }

        fun end(ctx: Context) {
            active = false
            running = false
            runCatching { ctx.stopService(Intent(ctx, DictationService::class.java)) }
        }

        private fun notification(ctx: Context): Notification {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Dictation in progress",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shown while Humming is listening, so dictation keeps going with the screen off."
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
            val stop = PendingIntent.getService(
                ctx,
                1,
                Intent(ctx, DictationService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setColor(BRAND_COLOR)
                .setContentTitle("Humming is listening")
                .setContentText("Dictation keeps going with the screen off. Tap Stop to finish.")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, "Stop", stop)
                .build()
        }
    }
}
