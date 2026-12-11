package com.focusguard.app.focus

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.focusguard.app.MainActivity
import com.focusguard.app.R
import com.focusguard.app.ui.format.TimeText
import com.focusguard.core.model.FocusSession
import java.time.ZoneId

object FocusNotifications {
    const val CHANNEL_SESSION = "focus_session"
    const val CHANNEL_DONE = "focus_done"
    private const val ONGOING_ID = 4
    private const val DONE_ID = 5

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val session = NotificationChannel(CHANNEL_SESSION, context.getString(R.string.channel_focus), NotificationManager.IMPORTANCE_LOW).apply {
            description = context.getString(R.string.channel_focus_description)
            setShowBadge(false)
        }
        val done = NotificationChannel(CHANNEL_DONE, context.getString(R.string.channel_focus_done), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_focus_done_description)
        }
        manager.createNotificationChannels(listOf(session, done))
    }

    fun ongoingText(session: FocusSession, now: Long, zone: ZoneId, is24h: Boolean): Pair<String, String> {
        val title = session.goal.ifBlank { "Focus session" }
        val mode = if (session.allowOnly) "Only your focus apps work" else "Your lists are blocked"
        return title to "$mode · ends ${TimeText.until(session.endsAt, now, zone, is24h)}"
    }

    fun doneText(session: FocusSession, focusedMs: Long): Pair<String, String> {
        val minutes = (focusedMs / 60_000L).toInt()
        val goal = session.goal.takeIf { it.isNotBlank() }?.let { " on \"$it\"" }.orEmpty()
        return "Focus session done" to "You stayed focused for ${TimeText.duration(minutes)}$goal. Your apps are back."
    }

    fun showOngoing(context: Context, session: FocusSession, now: Long = System.currentTimeMillis()) {
        if (!allowed(context)) return
        if (!session.isActiveAt(now)) return
        val (title, text) = ongoingText(session, now, ZoneId.systemDefault(), DateFormat.is24HourFormat(context))
        val notification = NotificationCompat.Builder(context, CHANNEL_SESSION)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(session.endsAt)
            .setShowWhen(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setTimeoutAfter(session.endsAt - now)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openFocus(context))
            .build()
        notify(context, ONGOING_ID, notification)
    }

    fun cancelOngoing(context: Context) {
        NotificationManagerCompat.from(context).cancel(ONGOING_ID)
    }

    fun showDone(context: Context, session: FocusSession, focusedMs: Long) {
        if (!allowed(context)) return
        val (title, text) = doneText(session, focusedMs)
        val notification = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openFocus(context))
            .build()
        notify(context, DONE_ID, notification)
    }

    private fun notify(context: Context, id: Int, notification: android.app.Notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            return
        }
    }

    private fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openFocus(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        1,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_FOCUS),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
