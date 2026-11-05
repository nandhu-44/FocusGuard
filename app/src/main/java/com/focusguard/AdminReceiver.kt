package com.focusguard

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserManager

/**
 * Device admin. While active, Android won't let the app be uninstalled from Settings.
 * If the app is also Device Owner (set once over adb) we additionally apply hard policies.
 */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = DeviceOwner.apply(context)
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "Disabling admin lets FocusGuard be uninstalled. Your focus protection ends."

    companion object {
        fun component(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)
    }
}

object DeviceOwner {
    fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)
    fun isAdmin(ctx: Context) = dpm(ctx).isAdminActive(AdminReceiver.component(ctx))
    fun isOwner(ctx: Context) = dpm(ctx).isDeviceOwnerApp(ctx.packageName)

    private val RESTRICTIONS = listOf(
        UserManager.DISALLOW_SAFE_BOOT,
        UserManager.DISALLOW_FACTORY_RESET,
        UserManager.DISALLOW_APPS_CONTROL,          // no force-stop / clear data
        UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
        UserManager.DISALLOW_CONFIG_DATE_TIME,      // stops resetting daily limits by changing the clock
    )

    /**
     * Gives everything back so the app can be uninstalled: lifts the restrictions, unhides and
     * unsuspends blocked apps, gives up Device Owner, and drops device admin.
     */
    @Suppress("DEPRECATION")
    fun release(ctx: Context) {
        val d = dpm(ctx); val a = AdminReceiver.component(ctx)
        if (isOwner(ctx)) {
            runCatching {
                RESTRICTIONS.forEach { d.clearUserRestriction(a, it) }
                d.setUninstallBlocked(a, ctx.packageName, false)
                val blocked = Store(ctx).blocked.keys.filter { isInstalled(ctx, it) }
                if (blocked.isNotEmpty()) d.setPackagesSuspended(a, blocked.toTypedArray(), false)
                blocked.forEach { d.setApplicationHidden(a, it, false) }
            }
            runCatching { d.clearDeviceOwnerApp(ctx.packageName) }
        }
        runCatching { if (isAdmin(ctx)) d.removeActiveAdmin(a) }
    }

    /** Hard policies; no-op unless we are Device Owner. Safe to call repeatedly. */
    fun apply(ctx: Context) {
        if (!isOwner(ctx)) return
        val d = dpm(ctx); val a = AdminReceiver.component(ctx)
        runCatching {
            d.setUninstallBlocked(a, ctx.packageName, true)
            RESTRICTIONS.forEach { d.addUserRestriction(a, it) }
            val installed = Store(ctx).blocked.keys.filter { isInstalled(ctx, it) }
            if (installed.isNotEmpty()) d.setPackagesSuspended(a, installed.toTypedArray(), true)
        }
    }

    fun isInstalled(ctx: Context, pkg: String) =
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess
}
