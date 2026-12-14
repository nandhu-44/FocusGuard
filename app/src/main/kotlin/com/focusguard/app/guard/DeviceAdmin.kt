package com.focusguard.app.guard

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.focusguard.app.AppGraph
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.R
import com.focusguard.app.enforce.BlockActivity
import com.focusguard.app.system.attempt
import com.focusguard.core.guard.GuardSurface
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.LockMachine

class GuardAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence? {
        if (!protectedLockRunning(context)) return null
        attempt { context.startActivity(BlockActivity.guardIntent(context, GuardSurface.DEVICE_ADMIN)) }
        graphOf(context)?.lockController?.record(IntegrityKind.GUARD_BLOCKED, GuardSurface.DEVICE_ADMIN.name)
        return "A FocusGuard lock is still running. End the lock in FocusGuard with your guardian's code or the emergency exit first."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        if (protectedLockRunning(context)) graphOf(context)?.lockController?.record(IntegrityKind.ADMIN_DISABLED)
    }

    private fun graphOf(context: Context): AppGraph? = (context.applicationContext as? FocusGuardApp)?.graph

    private fun protectedLockRunning(context: Context): Boolean {
        val graph = graphOf(context) ?: return false
        return graph.runtime.value?.let { LockMachine.guarded(it, graph.now()) != null } == true
    }
}

object DeviceAdmin {
    fun component(context: Context): ComponentName = ComponentName(context, GuardAdminReceiver::class.java)

    fun isActive(context: Context): Boolean = try {
        context.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(component(context)) == true
    } catch (e: RuntimeException) {
        false
    }

    fun deactivate(context: Context): Boolean {
        if (!isActive(context)) return false
        return try {
            context.getSystemService(DevicePolicyManager::class.java)?.removeActiveAdmin(component(context))
            true
        } catch (e: RuntimeException) {
            false
        }
    }

    fun activateIntent(context: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(context))
        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, context.getString(R.string.device_admin_description))
}
