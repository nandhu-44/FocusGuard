package com.focusguard.app.guard

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.focusguard.core.guard.GuardScope

object GuardScopes {
    fun forDevice(ownPackage: String, handler: (Intent) -> String?): GuardScope {
        val own = Uri.fromParts("package", ownPackage, null)
        val installers = listOfNotNull(safely(handler, Intent(Intent.ACTION_DELETE, own)))
        val settings = listOfNotNull(
            safely(handler, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, own)),
            safely(handler, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
        )
        val launchers = listOfNotNull(safely(handler, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)))
        return GuardScope.DEFAULT.with(settings, installers, launchers)
    }

    fun handlerOf(pm: PackageManager): (Intent) -> String? = { intent -> resolve(pm, intent)?.activityInfo?.packageName }

    private fun safely(handler: (Intent) -> String?, intent: Intent): String? = try {
        handler(intent)
    } catch (e: RuntimeException) {
        null
    }

    private fun resolve(pm: PackageManager, intent: Intent): ResolveInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            resolveLegacy(pm, intent)
        }

    @Suppress("DEPRECATION")
    private fun resolveLegacy(pm: PackageManager, intent: Intent): ResolveInfo? = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
}
