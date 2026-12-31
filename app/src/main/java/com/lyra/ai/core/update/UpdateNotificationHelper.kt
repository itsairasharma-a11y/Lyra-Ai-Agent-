package com.lyra.ai.core.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Lightweight notification helper showing background download progress
 * and a tap-to-install notification when verification finishes.
 */
class UpdateNotificationHelper(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    init {
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.update_notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.update_notification_channel_desc)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return manager.areNotificationsEnabled()
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_UPDATE_SHEET, true)
        }
        return PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun showProgress(versionName: String, doneBytes: Long, totalBytes: Long) {
        if (!canNotify()) return
        val max = if (totalBytes > 0L) 100 else 0
        val pct = if (totalBytes > 0L) ((doneBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
        val text = if (totalBytes > 0L) {
            "${UpdateParserAndVerifier.formatBytes(doneBytes)} / ${UpdateParserAndVerifier.formatBytes(totalBytes)} ($pct%)"
        } else {
            UpdateParserAndVerifier.formatBytes(doneBytes)
        }
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading LYRA AI v$versionName")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, pct, totalBytes <= 0L)
            .setContentIntent(openAppPendingIntent())
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, n) }
    }

    fun showReadyToInstall(versionName: String) {
        if (!canNotify()) return
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("LYRA AI v$versionName ready hai")
            .setContentText("Verify ho gaya — tap karke safely update install karo.")
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent())
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, n) }
    }

    fun cancel() {
        runCatching { manager.cancel(NOTIFICATION_ID) }
    }

    companion object {
        const val CHANNEL_ID = "lyra_app_updates"
        const val NOTIFICATION_ID = 7742
        const val EXTRA_OPEN_UPDATE_SHEET = "open_update_sheet"
    }
}
