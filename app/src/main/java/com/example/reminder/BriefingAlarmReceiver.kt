package com.example.reminder

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R

class BriefingAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val requestId = intent.getIntExtra(ReminderScheduler.EXTRA_BRIEFING_ID, 1001)
        val label = intent.getStringExtra(ReminderScheduler.EXTRA_BRIEFING_LABEL)
            ?: "Daily Task Briefing"
        val hour = intent.getIntExtra(ReminderScheduler.EXTRA_HOUR, 8)
        val minute = intent.getIntExtra(ReminderScheduler.EXTRA_MINUTE, 0)
        val repeatDaily = intent.getBooleanExtra(ReminderScheduler.EXTRA_REPEAT_DAILY, true)

        ReminderScheduler.ensureChannel(context)
        val contentIntent = ReminderScheduler.buildOpenCallIntent(context, requestId, label)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val canFullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            nm.canUseFullScreenIntent()

        val builder = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("JAVRIES Calling • $label")
            .setContentText("Tap to answer and hear today's tasks and reminders.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .addAction(0, "ANSWER BRIEFING", contentIntent)

        if (canFullScreen) {
            builder.setFullScreenIntent(contentIntent, true)
        }

        val notification = builder.build()

        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

        if (canNotify) {
            try {
                NotificationManagerCompat.from(context).notify(requestId, notification)
            } catch (e: SecurityException) {
                Log.w("BriefingReceiver", "Notification permission missing", e)
            }
        }

        if (repeatDaily) {
            ReminderScheduler.scheduleBriefing(
                context = context,
                requestId = requestId,
                label = label,
                hour = hour,
                minute = minute,
                repeatDaily = true,
            )
        }
    }
}
