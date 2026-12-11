package com.focusguard.app.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build

object Alarms {
    fun setExact(context: Context, atMs: Long, intent: PendingIntent) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        try {
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
        }
    }

    fun cancel(context: Context, intent: PendingIntent) {
        context.getSystemService(AlarmManager::class.java)?.cancel(intent)
    }
}
