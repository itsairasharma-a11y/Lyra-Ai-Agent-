package com.lyra.ai.core.coding

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.lyra.ai.LyraApplication

/**
 * Foreground dataSync service keeping autonomous Termux coding builds alive
 * while the user switches apps or turns the screen off, with a live Stop action.
 */
class CodingAgentService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_TASK -> {
                (application as? LyraApplication)?.container?.codingAssistant?.stop()
                releaseAndStop()
                return START_NOT_STICKY
            }
            ACTION_FINISH -> {
                releaseAndStop()
                return START_NOT_STICKY
            }
            else -> {
                val label = intent?.getStringExtra(EXTRA_STATUS_TEXT)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Autonomous Termux build chal raha hai..."
                ensureChannel()
                acquireWakeLock()
                runCatching {
                    startForeground(NOTIFICATION_ID, buildNotification(label))
                }
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun releaseAndStop() {
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lyra:coding_agent").apply {
            setReferenceCounted(false)
            runCatching { acquire(MAX_WAKELOCK_MS) }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Autonomous Coding Agent",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this,
            1,
            Intent(this, CodingAgentService::class.java).apply { action = ACTION_STOP_TASK },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("LYRA Dev Agent")
            .setContentText(statusText.take(120))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(0, "STOP", stopPi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "lyra_coding_agent"
        private const val NOTIFICATION_ID = 3020
        private const val MAX_WAKELOCK_MS = 20 * 60 * 1000L

        const val ACTION_START_OR_UPDATE = "com.lyra.ai.CODING_START_OR_UPDATE"
        const val ACTION_STOP_TASK = "com.lyra.ai.CODING_STOP_TASK"
        const val ACTION_FINISH = "com.lyra.ai.CODING_FINISH"
        const val EXTRA_STATUS_TEXT = "extra_status_text"

        fun startOrUpdate(context: Context, statusText: String) {
            val intent = Intent(context, CodingAgentService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_STATUS_TEXT, statusText)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, CodingAgentService::class.java).apply {
                action = ACTION_FINISH
            }
            runCatching { context.startService(intent) }
        }
    }
}
