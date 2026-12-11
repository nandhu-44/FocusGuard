package com.focusguard.app.lock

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
import com.focusguard.app.MainActivity
import com.focusguard.app.R

object LockNotifications {
    const val CHANNEL = "locks"
    private const val ID = 6

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_locks), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_locks_description)
        }
        manager.createNotificationChannel(channel)
    }

    fun ended(context: Context, count: Int) = post(
        context,
        if (count == 1) "Your lock ended" else "$count locks ended",
        "Locked lists can be changed again. They keep blocking until you pause them.",
    )

    fun emergencyReady(context: Context) = post(
        context,
        "Emergency exit is ready",
        "The waiting time is over. Open FocusGuard to end the lock, or cancel the request to keep it.",
    )

    private fun post(context: Context, title: String, text: String) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        val open = PendingIntent.getActivity(
            context, 3,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_LOCKS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID, notification)
        } catch (e: SecurityException) {
            return
        }
    }
}
