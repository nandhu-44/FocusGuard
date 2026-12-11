package com.focusguard.app.system

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import androidx.core.net.toUri
import com.focusguard.core.policy.Essentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class EssentialsProvider(private val context: Context) {
    private val pm: PackageManager = context.packageManager
    private val _packages = MutableStateFlow(Essentials.build(context.packageName, emptySet()))
    private val _transient = MutableStateFlow(setOf("com.android.systemui", "android"))
    private val _home = MutableStateFlow<Set<String>>(emptySet())
    private val _quickApps = MutableStateFlow<List<String>>(emptyList())
    private val _pickers = MutableStateFlow<Set<String>>(emptySet())

    val packages: StateFlow<Set<String>> = _packages.asStateFlow()
    val transient: StateFlow<Set<String>> = _transient.asStateFlow()
    val home: StateFlow<Set<String>> = _home.asStateFlow()
    val quickApps: StateFlow<List<String>> = _quickApps.asStateFlow()
    val pickers: StateFlow<Set<String>> = _pickers.asStateFlow()

    fun refresh() {
        val imes = runCatching {
            context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.map { it.packageName }
        }.getOrNull().orEmpty().toSet()
        val launchers = resolveAll(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).toSet()
        _transient.value = imes + setOf("com.android.systemui", "android")
        _home.value = launchers
        _packages.value = Essentials.build(context.packageName, dynamic() + imes + launchers)
        _quickApps.value = listOfNotNull(dialer(), sms(), resolve(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))).distinct()
        _pickers.value = pickerApps()
    }

    private fun pickerApps(): Set<String> = buildSet {
        addAll(resolveAll(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")))
        addAll(resolveAll(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")))
        addAll(resolveAll(Intent(Intent.ACTION_PICK).setType("image/*")))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) addAll(resolveAll(Intent(MediaStore.ACTION_PICK_IMAGES)))
        addAll(resolveAll(Intent(Intent.ACTION_CHOOSER)))
        remove(context.packageName)
    }

    private fun dialer(): String? = runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()

    private fun sms(): String? = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()

    private fun dynamic(): Set<String> = buildSet {
        dialer()?.let(::add)
        sms()?.let(::add)
        resolve(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))?.let(::add)
        resolve(Intent(Settings.ACTION_SETTINGS))?.let(::add)
        resolve(Intent(AlarmClock.ACTION_SHOW_ALARMS))?.let(::add)
        resolve(Intent(Intent.ACTION_DELETE, "package:${context.packageName}".toUri()))?.let(::add)
        resolveAll(Intent(REQUEST_PERMISSIONS)).forEach(::add)
    }

    private fun resolve(intent: Intent): String? = runCatching {
        pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }.getOrNull()?.takeIf { it != "android" }

    private fun resolveAll(intent: Intent): List<String> = runCatching {
        pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }
    }.getOrDefault(emptyList())

    companion object {
        const val REQUEST_PERMISSIONS = "android.content.pm.action.REQUEST_PERMISSIONS"
    }
}
