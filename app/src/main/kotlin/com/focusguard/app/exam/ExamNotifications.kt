package com.focusguard.app.exam

import android.Manifest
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
import com.focusguard.app.lock.LockNotifications
import com.focusguard.app.ui.format.TimeText
import java.time.ZoneId

object ExamNotifications {
    private const val OVER_ID = 7
    private const val REINSTALL_BASE = 1_000
    private const val REINSTALL_SPAN = 1_000

    fun reinstalled(context: Context, pkg: String, label: String, endsAt: Long?, now: Long, canUninstall: Boolean) {
        val until = endsAt?.let { "until ${TimeText.until(it, now, ZoneId.systemDefault(), DateFormat.is24HourFormat(context))}" } ?: "until your guardian ends it"
        val text = if (canUninstall) "It was installed again during your exam. Tap to uninstall it." else "It was installed again, but it stays blocked."
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_TAB, if (canUninstall) MainActivity.TAB_EXAM else MainActivity.TAB_LOCKS)
        if (canUninstall) open.putExtra(MainActivity.EXTRA_UNINSTALL, pkg)
        post(context, REINSTALL_BASE + Math.floorMod(pkg.hashCode(), REINSTALL_SPAN), "$label is locked $until", text, open)
    }

    fun examOver(context: Context, vaultSize: Int) {
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_EXAM)
        val apps = if (vaultSize == 1) "1 app" else "$vaultSize apps"
        post(context, OVER_ID, "Your exam lock ended", "Reinstall $apps from your Exam Vault whenever you're ready.", open)
    }

    private fun post(context: Context, id: Int, title: String, text: String, open: Intent) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, LockNotifications.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            return
        }
    }
}
