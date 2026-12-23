package com.example.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.local.JavriesDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = JavriesDatabase.getInstance(appContext).javriesDao()
                val enabled = dao.getEnabledSchedules()
                enabled.forEach { schedule ->
                    ReminderScheduler.scheduleBriefing(
                        context = appContext,
                        requestId = schedule.id.toInt(),
                        label = schedule.label,
                        hour = schedule.hour,
                        minute = schedule.minute,
                        repeatDaily = schedule.repeatDaily,
                    )
                }
                Log.d("BootReschedule", "Restored ${enabled.size} scheduled briefing alarms after $action.")
            } catch (e: Exception) {
                Log.e("BootReschedule", "Failed to reschedule alarms after $action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
