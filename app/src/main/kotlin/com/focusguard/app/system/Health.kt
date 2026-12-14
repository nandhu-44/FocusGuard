package com.focusguard.app.system

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import androidx.core.app.NotificationManagerCompat
import com.focusguard.app.enforce.BlockerService
import com.focusguard.app.guard.DeviceAdmin
import com.focusguard.app.guard.ProtectionService
import com.focusguard.app.notify.NotificationHider

data class HealthState(
    val accessibilityEnabled: Boolean = false,
    val serviceRunning: Boolean = false,
    val notificationAccess: Boolean = false,
    val notificationListening: Boolean = false,
    val deviceAdmin: Boolean = false,
    val protectionOn: Boolean = false,
) {
    val protecting: Boolean get() = accessibilityEnabled && serviceRunning
    val needsRestart: Boolean get() = accessibilityEnabled && !serviceRunning
}

object Health {
    fun serviceComponent(context: Context) = ComponentName(context, BlockerService::class.java)

    fun protectionComponent(context: Context) = ComponentName(context, ProtectionService::class.java)

    fun accessibilityEnabled(context: Context): Boolean = enabled(context, serviceComponent(context))

    private fun enabled(context: Context, component: ComponentName): Boolean {
        val masterSwitch = try {
            Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        } catch (e: SecurityException) {
            true
        }
        if (!masterSwitch) return false
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(':').any {
            it.equals(component.flattenToString(), ignoreCase = true) || it.equals(component.flattenToShortString(), ignoreCase = true)
        }
    }

    fun read(context: Context): HealthState = HealthState(
        accessibilityEnabled = accessibilityEnabled(context),
        serviceRunning = BlockerService.running.value,
        notificationAccess = notificationAccess(context),
        notificationListening = NotificationHider.listening.value,
        deviceAdmin = DeviceAdmin.isActive(context),
        protectionOn = ProtectionService.running.value && enabled(context, protectionComponent(context)),
    )

    fun notificationAccess(context: Context): Boolean = try {
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    } catch (e: SecurityException) {
        false
    }

    fun openNotificationAccess(context: Context) {
        val component = NotificationHider.component(context).flattenToString()
        val opened = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            launch(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component))
        if (!opened) launch(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun openAccessibilitySettings(context: Context, service: ComponentName = serviceComponent(context)) {
        val component = service.flattenToString()
        val details = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, component)
        val opened = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && launch(context, details)
        if (!opened) launch(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openAppInfo(context: Context, pkg: String = context.packageName) {
        launch(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$pkg".toUri()))
    }

    private fun launch(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
