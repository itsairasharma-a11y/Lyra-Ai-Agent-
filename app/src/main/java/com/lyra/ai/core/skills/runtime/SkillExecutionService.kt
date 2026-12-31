package com.lyra.ai.core.skills.runtime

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
 * Foreground dataSync service keeping active Skill Engine executions alive safely
 * with a live progress notification and an immediate Emergency Stop action.
 */
class SkillExecutionService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALL -> {
                (application as? LyraApplication)?.container?.skillEngineCoordinator?.executionController?.emergencyStopAll()
                releaseAndStop()
                return START_NOT_STICKY
            }
            ACTION_FINISH -> {
                releaseAndStop()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_SKILL_TITLE)?.takeIf { it.isNotBlank() }
                    ?: "LYRA Skill Engine"
                val status = intent?.getStringExtra(EXTRA_STATUS_TEXT)?.takeIf { it.isNotBlank() }
                    ?: "Executing approved skill..."
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, -1) ?: -1
                ensureChannel()
                acquireWakeLock()
                runCatching {
                    startForeground(NOTIFICATION_ID, buildNotification(title, status, progress))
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
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lyra:skill_engine").apply {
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
                "LYRA Skill Execution Monitor",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(title: String, statusText: String, progress: Int): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this,
            1,
            Intent(this, SkillExecutionService::class.java).apply { action = ACTION_STOP_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title.take(60))
            .setContentText(statusText.take(120))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(0, "EMERGENCY STOP", stopPi)
        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "lyra_skill_execution"
        private const val NOTIFICATION_ID = 3044
        private const val MAX_WAKELOCK_MS = 15 * 60 * 1000L

        const val ACTION_START_OR_UPDATE = "com.lyra.ai.SKILL_EXEC_START_OR_UPDATE"
        const val ACTION_STOP_ALL = "com.lyra.ai.SKILL_EXEC_STOP_ALL"
        const val ACTION_FINISH = "com.lyra.ai.SKILL_EXEC_FINISH"
        const val EXTRA_SKILL_TITLE = "extra_skill_title"
        const val EXTRA_STATUS_TEXT = "extra_status_text"
        const val EXTRA_PROGRESS = "extra_progress"

        fun startOrUpdate(context: Context, title: String, statusText: String, progress: Int = -1) {
            val intent = Intent(context, SkillExecutionService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_SKILL_TITLE, title)
                putExtra(EXTRA_STATUS_TEXT, statusText)
                putExtra(EXTRA_PROGRESS, progress)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SkillExecutionService::class.java).apply {
                action = ACTION_FINISH
            }
            runCatching { context.startService(intent) }
        }
    }
}
