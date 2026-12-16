package com.focusguard.app.watch

import android.Manifest
import android.app.Notification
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
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.MainActivity
import com.focusguard.app.R
import com.focusguard.app.enforce.BlockActivity
import com.focusguard.core.policy.Verdict

object WatchNotifications {
    const val STATUS_CHANNEL = "watch"
    const val NUDGE_CHANNEL = "nudges"
    const val STATUS_ID = 41
    const val NUDGE_ID = 42

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(STATUS_CHANNEL, "App blocking without Accessibility", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Android shows this while FocusGuard checks for blocked apps using Usage access"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(NUDGE_CHANNEL, "Blocked app reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "When your phone stops FocusGuard from opening its block screen"
                setShowBadge(false)
            },
        )
    }

    fun status(context: Context): Notification =
        NotificationCompat.Builder(context, STATUS_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("App blocking is on")
            .setContentText("Checks the app in front while your screen is on")
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    fun nudge(context: Context, pkg: String, block: Verdict.Block) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        val label = (context.applicationContext as? FocusGuardApp)?.graph?.installedApps?.label(pkg) ?: "This app"
        val open = PendingIntent.getActivity(
            context,
            NUDGE_ID,
            BlockActivity.intent(context, pkg, block),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, NUDGE_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$label is blocked")
            .setContentText("Tap to see why. Your phone didn't let FocusGuard open its block screen.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NUDGE_ID, notification)
        } catch (e: SecurityException) {
            return
        }
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        STATUS_ID,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )
}
