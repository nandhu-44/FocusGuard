package com.focusguard.app.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

class PackageMonitor(private val context: Context, private val onChange: (PackageEvent?) -> Unit) {
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onChange(PackageEvent.of(intent))
    }

    fun start() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}

sealed interface PackageEvent {
    val pkg: String

    data class Added(override val pkg: String) : PackageEvent

    data class Removed(override val pkg: String) : PackageEvent

    companion object {
        fun of(intent: Intent): PackageEvent? {
            val pkg = intent.data?.schemeSpecificPart ?: return null
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return null
            return when (intent.action) {
                Intent.ACTION_PACKAGE_ADDED -> Added(pkg)
                Intent.ACTION_PACKAGE_REMOVED -> Removed(pkg)
                else -> null
            }
        }
    }
}
