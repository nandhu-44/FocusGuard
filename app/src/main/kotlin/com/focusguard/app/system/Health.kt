package com.focusguard.app.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri
import androidx.core.app.NotificationManagerCompat
import com.focusguard.app.enforce.BlockerService
import com.focusguard.app.guard.DeviceAdmin
import com.focusguard.app.guard.ProtectionService
import com.focusguard.app.notify.NotificationHider
import com.focusguard.app.watch.AppWatchService
import com.focusguard.app.watch.BlockAcks
import com.focusguard.core.model.AppBlocking

data class HealthState(
    val accessibilityEnabled: Boolean = false,
    val serviceRunning: Boolean = false,
    val notificationAccess: Boolean = false,
    val notificationListening: Boolean = false,
    val deviceAdmin: Boolean = false,
    val protectionOn: Boolean = false,
    val protectionEnabled: Boolean = false,
    val engine: AppBlocking = AppBlocking.ACCESSIBILITY,
    val usageAccess: Boolean = false,
    val overlayAllowed: Boolean = false,
    val watcherRunning: Boolean = false,
    val blockHeldBack: Boolean = false,
    val watcherRefused: Boolean = false,
    val watcherPolling: Boolean = false,
    val notificationsAllowed: Boolean = true,
    val batteryUnrestricted: Boolean = false,
) {
    val usageEngine: Boolean get() = engine == AppBlocking.USAGE_ACCESS
    val engineReady: Boolean get() = if (usageEngine) usageAccess && overlayAllowed else accessibilityEnabled
    val engineRunning: Boolean get() = if (usageEngine) watcherRunning else serviceRunning
    val protecting: Boolean get() = engineReady && engineRunning
    val needsRestart: Boolean get() = engineReady && !engineRunning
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
        protectionEnabled = enabled(context, protectionComponent(context)),
        usageAccess = usageAccess(context),
        overlayAllowed = overlayAllowed(context),
        watcherRunning = AppWatchService.running.value,
        blockHeldBack = BlockAcks.heldBack.value,
        batteryUnrestricted = batteryUnrestricted(context),
        watcherPolling = AppWatchService.polling.value,
        notificationsAllowed = notificationsAllowed(context),
    )

    fun notificationsAllowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (!launch(context, intent)) openAppInfo(context)
    }

    @Suppress("DEPRECATION")
    fun usageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
        } catch (e: SecurityException) {
            return false
        }
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    fun overlayAllowed(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun engineReady(context: Context, engine: AppBlocking): Boolean = when (engine) {
        AppBlocking.ACCESSIBILITY -> accessibilityEnabled(context)
        AppBlocking.USAGE_ACCESS -> usageAccess(context) && overlayAllowed(context)
    }

    fun batteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    fun openUsageAccess(context: Context) {
        val opened = launch(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:${context.packageName}".toUri()))
        if (!opened) launch(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    fun openOverlaySettings(context: Context) {
        val opened = launch(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()))
        if (!opened) launch(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
    }

    @SuppressLint("BatteryLife")
    fun requestBatteryUnrestricted(context: Context) {
        val opened = launch(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri()))
        if (!opened) launch(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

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
