package com.focusguard.app.guard

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.enforce.BlockActivity
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceAdminTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun activateIntentTargetsGuardAdminReceiverWithExplanation() {
        val intent = DeviceAdmin.activateIntent(context)
        assertEquals(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN, intent.action)
        @Suppress("DEPRECATION")
        val admin = intent.getParcelableExtra<android.content.ComponentName>(DevicePolicyManager.EXTRA_DEVICE_ADMIN)
        assertEquals(DeviceAdmin.component(context), admin)
        val explanation = intent.getStringExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION)
        assertFalse(explanation.isNullOrBlank())
    }

    @Test fun isActiveAndDeactivateReflectDevicePolicyManagerState() {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        assertFalse(DeviceAdmin.isActive(context))
        assertFalse(DeviceAdmin.deactivate(context))
        shadowOf(dpm).setActiveAdmin(DeviceAdmin.component(context))
        assertTrue(DeviceAdmin.isActive(context))
        assertTrue(DeviceAdmin.deactivate(context))
        assertFalse(DeviceAdmin.isActive(context))
    }

    @Test fun disablePromptAndIntegrityLogOnlyWhileProtectedLockRuns() {
        runBlocking {
            withTimeout(5_000) {
                val app = ApplicationProvider.getApplicationContext<FocusGuardApp>()
                val receiver = GuardAdminReceiver()
                app.graph.awaitClock()
                assertNull(receiver.onDisableRequested(context, Intent()))
                val now = app.graph.now()
                val plain = Lock("p1", listIds = setOf("d"), startedAt = now, endsAt = now + Lock.HOUR_MS, guard = false)
                app.graph.stateStore.update { it.copy(locks = it.locks + plain) }
                app.graph.runtime.first { state -> state?.locks?.any { it.id == "p1" } == true }
                assertNull(receiver.onDisableRequested(context, Intent()))
                receiver.onDisabled(context, Intent())
                delay(500)
                assertTrue(app.graph.runtime.value!!.integrity.none { it.kind == IntegrityKind.ADMIN_DISABLED })
                val lock = Lock("g1", listIds = setOf("d"), startedAt = now, endsAt = now + Lock.HOUR_MS, guard = true)
                app.graph.stateStore.update { it.copy(locks = it.locks + lock) }
                app.graph.runtime.first { state -> state?.locks?.any { it.id == "g1" } == true }
                assertNotNull(receiver.onDisableRequested(context, Intent()))
                assertEquals(BlockActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
                receiver.onDisabled(context, Intent())
                val state = app.graph.runtime.first { state -> state?.integrity?.any { it.kind == IntegrityKind.ADMIN_DISABLED } == true }
                assertEquals(1, state!!.integrity.count { it.kind == IntegrityKind.ADMIN_DISABLED })
            }
        }
    }
}
