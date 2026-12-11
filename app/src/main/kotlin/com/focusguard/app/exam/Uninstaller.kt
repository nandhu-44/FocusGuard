package com.focusguard.app.exam

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import androidx.core.content.IntentCompat
import com.focusguard.app.FocusGuardApp

sealed interface UninstallStart {
    data object Requested : UninstallStart

    class Confirm(val intent: Intent) : UninstallStart

    data object Failed : UninstallStart
}

fun interface Uninstaller {
    fun uninstall(pkg: String): UninstallStart
}

class SystemUninstaller(private val context: Context) : Uninstaller {
    override fun uninstall(pkg: String): UninstallStart {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return UninstallStart.Confirm(deleteIntent(pkg))
        return try {
            context.packageManager.packageInstaller.uninstall(pkg, statusSender(pkg))
            UninstallStart.Requested
        } catch (e: RuntimeException) {
            UninstallStart.Failed
        }
    }

    private fun statusSender(pkg: String): IntentSender {
        val intent = Intent(context, UninstallResultReceiver::class.java).putExtra(UninstallResultReceiver.EXTRA_PKG, pkg)
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, pkg.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender
    }

    companion object {
        fun deleteIntent(pkg: String): Intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null)).putExtra(Intent.EXTRA_RETURN_RESULT, true)
    }
}

class UninstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME) ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        val graph = (context.applicationContext as FocusGuardApp).graph
        val result = goAsync()
        graph.examController.onStatus(pkg, status, confirm).invokeOnCompletion { result.finish() }
    }

    companion object {
        const val EXTRA_PKG = "com.focusguard.app.extra.UNINSTALL_PACKAGE"
    }
}
