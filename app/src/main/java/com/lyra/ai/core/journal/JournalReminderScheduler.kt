package com.lyra.ai.core.journal

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.lyra.ai.LyraApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Schedules a real daily journal reminder via AlarmManager (inexact repeating to stay
 * Google Play compliant without SCHEDULE_EXACT_ALARM) and re-schedules after device reboot.
 */
object JournalReminderScheduler {
    private const val CHANNEL_ID = "lyra_journal_reminders"
    private const val NOTIFICATION_ID = 3010
    private const val REQUEST_CODE = 3010
    const val ACTION_JOURNAL_REMINDER = "com.lyra.ai.ACTION_JOURNAL_REMINDER"

    fun schedule(context: Context, timeHhMm: String) {
        val (hour, minute) = parseTime(timeHhMm)
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = reminderPendingIntent(context)
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            cal.timeInMillis,
            AlarmManager.INTERVAL_DAY,
            pi
        )
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(reminderPendingIntent(context))
    }

    fun parseTime(timeHhMm: String): Pair<Int, Int> {
        val parts = timeHhMm.trim().split(':')
        val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 21
        val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return h to m
    }

    private fun reminderPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, JournalReminderReceiver::class.java).apply {
            action = ACTION_JOURNAL_REMINDER
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    internal fun showReminderNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Journal Reminders", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val openPi = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("LYRA Journal Reminder")
            .setContentText("Aaj ka din kaisa raha? Ek chhota voice ya text note likh lo.")
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notif) }
    }
}

class JournalReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            JournalReminderScheduler.ACTION_JOURNAL_REMINDER -> {
                JournalReminderScheduler.showReminderNotification(context)
            }
            Intent.ACTION_BOOT_COMPLETED -> {
                val app = context.applicationContext as? LyraApplication ?: return
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val prefs = app.container.prefsRepo.getSnapshot()
                        if (prefs.journalReminderEnabled) {
                            JournalReminderScheduler.schedule(context, prefs.journalReminderTime)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
