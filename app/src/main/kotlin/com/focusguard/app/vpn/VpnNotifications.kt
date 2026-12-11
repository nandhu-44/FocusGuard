package com.focusguard.app.vpn

import android.Manifest
import android.app.Notification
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
import java.time.ZoneId

object VpnNotifications {
    const val CHANNEL_STATUS = "website_blocking"
    const val CHANNEL_ALERTS = "protection_alerts"
    const val STATUS_ID = 2
    private const val ALERT_ID = 3

    enum class Alert { FAILED, TURNED_OFF }

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val status = NotificationChannel(CHANNEL_STATUS, context.getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW).apply {
            description = context.getString(R.string.channel_status_description)
            setShowBadge(false)
        }
        val alerts = NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = context.getString(R.string.channel_alerts_description)
        }
        manager.createNotificationChannels(listOf(status, alerts))
    }

    fun status(context: Context, status: WebStatus): Notification {
        val (title, text) = statusText(status, System.currentTimeMillis(), ZoneId.systemDefault(), DateFormat.is24HourFormat(context))
        return NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openApp(context))
            .build()
    }

    fun update(context: Context, status: WebStatus) {
        if (!allowed(context)) return
        try {
            NotificationManagerCompat.from(context).notify(STATUS_ID, status(context, status))
        } catch (e: SecurityException) {
            return
        }
    }

    fun alert(context: Context, alert: Alert) {
        if (!allowed(context)) return
        val (title, text) = when (alert) {
            Alert.FAILED -> "Website blocking stopped" to "Something went wrong, so FocusGuard turned it off. Your internet works normally. Tap to try again."
            Alert.TURNED_OFF -> "Website blocking is off" to "It was turned off from Android's VPN settings. Tap to turn it back on."
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ALERT_ID, notification)
        } catch (e: SecurityException) {
            return
        }
    }

    fun statusText(status: WebStatus, now: Long, zone: ZoneId, is24h: Boolean): Pair<String, String> {
        if (status.state != WebState.ON && status.state != WebState.STARTING) {
            return "Website filter ready" to "No block list is active right now. Only lookups pass through, nothing is blocked."
        }
        val lists = when (status.activeLists.size) {
            0 -> "Your block lists"
            1, 2 -> status.activeLists.joinToString(" and ")
            else -> "${status.activeLists.take(2).joinToString(", ")} and ${status.activeLists.size - 2} more"
        }
        val until = status.until?.let { " · until ${TimeText.until(it, now, zone, is24h)}" }.orEmpty()
        val title = if (status.state == WebState.STARTING) "Starting website blocking" else "Blocking websites"
        return title to "$lists$until"
    }

    private fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
    )
}
