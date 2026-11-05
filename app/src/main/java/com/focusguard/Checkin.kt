package com.focusguard

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.ZoneId

/** Two daily alarms share this code: the evening check-in and the morning plan. */
object CheckinAlarm {
    const val KIND = "kind"
    const val CHECKIN = "checkin"
    const val PLAN = "plan"

    private fun code(kind: String) = if (kind == PLAN) 3 else 1

    private fun pending(ctx: Context, kind: String) = PendingIntent.getBroadcast(
        ctx, code(kind), Intent(ctx, CheckinReceiver::class.java).putExtra(KIND, kind),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun schedule(ctx: Context) { schedule(ctx, CHECKIN); schedule(ctx, PLAN) }

    fun schedule(ctx: Context, kind: String) {
        val s = Store(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)
        val enabled = if (kind == PLAN) s.planEnabled else s.checkinEnabled
        if (!enabled) { am.cancel(pending(ctx, kind)); return }
        val h = if (kind == PLAN) s.planHour else s.checkinHour
        val m = if (kind == PLAN) s.planMinute else s.checkinMinute
        val at = Schedule.nextTrigger(System.currentTimeMillis(), h, m, ZoneId.systemDefault())
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(ctx, kind))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(ctx, kind))
    }

    /** Opens the Today tab on the Tasks (plan) or Check-in segment. */
    fun openIntent(ctx: Context, kind: String = CHECKIN) = Intent(ctx, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_TODAY)
        .putExtra(MainActivity.EXTRA_SEG, if (kind == PLAN) 0 else 1)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun notifyNow(ctx: Context, kind: String = CHECKIN) {
        val plan = kind == PLAN
        val channel = if (plan) "plan" else "checkin"
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channel, if (plan) "Morning plan" else "Daily check-in", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(ctx, code(kind) + 1, openIntent(ctx, kind), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle(if (plan) "Plan your day" else "Daily check-in")
            .setContentText(if (plan) "Pick today's top 3 and set your tasks." else "How did today go? Log it in 30 seconds.")
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
            .setAutoCancel(true)
            .build()
        nm.notify(code(kind), n)
    }
}

class CheckinReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val kind = intent.getStringExtra(CheckinAlarm.KIND) ?: CheckinAlarm.CHECKIN
        if (kind == CheckinAlarm.CHECKIN) runCatching { Usage.snapshot(ctx, Store(ctx)) }
        runCatching { Store(ctx).syncTasks(Schedule.epochDay(System.currentTimeMillis(), ZoneId.systemDefault())) }
        CheckinAlarm.notifyNow(ctx, kind)
        GuardService.instance?.launchToday(kind)
        CheckinAlarm.schedule(ctx, kind)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        CheckinAlarm.schedule(ctx)
        DeviceOwner.apply(ctx)
    }
}
