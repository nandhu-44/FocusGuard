package com.focusguard.app.system

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.focusguard.core.catalog.ServiceCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppInfo(val pkg: String, val label: String, val preinstalled: Boolean = false)

class InstalledApps(private val context: Context) {
    private val pm: PackageManager = context.packageManager
    private val icons = LruCache<String, ImageBitmap>(160)
    private val labels = LruCache<String, String>(512)
    private val _changes = MutableStateFlow(0L)
    private val _catalogPackages = MutableStateFlow<Set<String>>(emptySet())
    private val _launchablePackages = MutableStateFlow<Set<String>>(emptySet())

    val changes: StateFlow<Long> = _changes.asStateFlow()
    val catalogPackages: StateFlow<Set<String>> = _catalogPackages.asStateFlow()
    val launchablePackages: StateFlow<Set<String>> = _launchablePackages.asStateFlow()

    fun invalidate() {
        icons.evictAll()
        labels.evictAll()
        _changes.value += 1
    }

    fun refreshCatalog() {
        _catalogPackages.value = ServiceCatalog.services.flatMap { it.packages }.filterTo(HashSet(), ::isInstalled)
        _launchablePackages.value = launcherPackages().toSet()
    }

    fun launchable(): List<AppInfo> = launcherPackages().map { AppInfo(it, label(it), isPreinstalled(it)) }.sortedBy { it.label.lowercase() }

    fun serviceApps(): Map<String, List<AppInfo>> = ServiceCatalog.services.associate { service ->
        service.id to service.packages.filter(::isInstalled).map { AppInfo(it, label(it), isPreinstalled(it)) }
    }.filterValues { it.isNotEmpty() }

    fun isPreinstalled(pkg: String): Boolean = runCatching {
        pm.getApplicationInfo(pkg, 0).flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }.getOrDefault(false)

    fun launchIntent(pkg: String): Intent? = runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()

    private fun launcherPackages(): List<String> = runCatching {
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }
    }.getOrDefault(emptyList())

    fun isInstalled(pkg: String): Boolean = runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess

    fun label(pkg: String): String {
        labels.get(pkg)?.let { return it }
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() ?: pkg
        labels.put(pkg, label)
        return label
    }

    fun icon(pkg: String, sizePx: Int): ImageBitmap? {
        val key = "$pkg@$sizePx"
        icons.get(key)?.let { return it }
        val bitmap = runCatching { pm.getApplicationIcon(pkg).toBitmap(sizePx, sizePx).asImageBitmap() }.getOrNull() ?: return null
        icons.put(key, bitmap)
        return bitmap
    }
}
