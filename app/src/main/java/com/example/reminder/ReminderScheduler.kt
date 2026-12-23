package com.example.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.MainActivity
import java.util.Calendar

object ReminderScheduler {
    private const val TAG = "ReminderScheduler"
    const val CHANNEL_ID = "javries_briefing_calls"
    const val EXTRA_BRIEFING_ID = "extra_briefing_id"
    const val EXTRA_BRIEFING_LABEL = "extra_briefing_label"
    const val EXTRA_HOUR = "extra_hour"
    const val EXTRA_MINUTE = "extra_minute"
    const val EXTRA_REPEAT_DAILY = "extra_repeat_daily"
    const val EXTRA_INCOMING_BRIEFING = "extra_incoming_briefing"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "JAVRIES Call Briefings",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Incoming call-style reminders where JAVRIES reads today's tasks aloud."
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 350, 200, 350, 200, 450)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun scheduleBriefing(
        context: Context,
        requestId: Int,
        label: String,
        hour: Int,
        minute: Int,
        repeatDaily: Boolean = true,
    ) {
        ensureChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, BriefingAlarmReceiver::class.java).apply {
            putExtra(EXTRA_BRIEFING_ID, requestId)
            putExtra(EXTRA_BRIEFING_LABEL, label)
            putExtra(EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(EXTRA_MINUTE, minute.coerceIn(0, 59))
            putExtra(EXTRA_REPEAT_DAILY, repeatDaily)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 1_500L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                cal.timeInMillis,
                pendingIntent,
            )
            Log.d(TAG, "Scheduled briefing '$label' (#$requestId) for ${cal.time}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule briefing alarm", e)
        }
    }

    fun cancelBriefing(context: Context, requestId: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, BriefingAlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.cancel(pendingIntent)
    }

    fun buildOpenCallIntent(context: Context, requestId: Int, label: String): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_INCOMING_BRIEFING, true)
            putExtra(EXTRA_BRIEFING_LABEL, label)
            putExtra(EXTRA_BRIEFING_ID, requestId)
        }
        return PendingIntent.getActivity(
            context,
            requestId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
