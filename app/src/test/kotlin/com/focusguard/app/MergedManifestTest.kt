package com.focusguard.app

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import android.content.pm.ServiceInfo
import com.focusguard.app.enforce.BlockerService
import com.focusguard.app.exam.UninstallResultReceiver
import com.focusguard.app.focus.SessionAlarmReceiver
import com.focusguard.app.guard.GuardAdminReceiver
import com.focusguard.app.guard.ProtectionService
import com.focusguard.app.lock.LockAlarmReceiver
import com.focusguard.app.notify.NotificationHider
import com.focusguard.app.vpn.DnsVpnService
import com.focusguard.app.vpn.SystemEventReceiver
import com.focusguard.app.vpn.VpnAlarmReceiver
import com.focusguard.app.watch.AppWatchService
import com.focusguard.app.tile.FocusTileService
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MergedManifestTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val forbidden = setOf(
        "android.permission.WRITE_SECURE_SETTINGS", "android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.MANAGE_EXTERNAL_STORAGE",
        "android.permission.READ_EXTERNAL_STORAGE", "android.permission.USE_FULL_SCREEN_INTENT", "android.permission.BIND_DEVICE_ADMIN",
        "android.permission.READ_SMS", "android.permission.RECEIVE_SMS", "android.permission.SEND_SMS", "android.permission.READ_CONTACTS",
        "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.RECORD_AUDIO",
        "android.permission.CAMERA", "android.permission.READ_CALL_LOG", "android.permission.READ_PHONE_STATE",
    )

    @Suppress("DEPRECATION")
    private fun info() = context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS,
    )

    @Test fun mergedManifestRequestsNothingInvasive() {
        val requested = info().requestedPermissions.orEmpty().toSet()
        assertTrue((requested intersect forbidden).isEmpty(), "invasive permissions: ${requested intersect forbidden}")
        val expected = setOf(
            "android.permission.QUERY_ALL_PACKAGES", "android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
            "android.permission.POST_NOTIFICATIONS", "android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.USE_EXACT_ALARM",
            "android.permission.PACKAGE_USAGE_STATS", "android.permission.SYSTEM_ALERT_WINDOW", "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
        )
        assertTrue(requested.containsAll(expected), "missing: ${expected - requested}")
    }

    @Test fun vpnServiceIsBoundOnlyByTheSystemAndRunsAsSpecialUse() {
        val service = info().services.orEmpty().single { it.name == DnsVpnService::class.java.name }
        assertEquals("android.permission.BIND_VPN_SERVICE", service.permission)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.foregroundServiceType)
    }

    @Test fun receiversAreNotExportedExceptSystemBoundAdmin() {
        val receivers = info().receivers.orEmpty().filter { it.name.startsWith("com.focusguard.app") }
        val internal = receivers.filterNot { it.name == GuardAdminReceiver::class.java.name }
        assertEquals(
            setOf(
                VpnAlarmReceiver::class.java.name, SystemEventReceiver::class.java.name, SessionAlarmReceiver::class.java.name,
                LockAlarmReceiver::class.java.name, UninstallResultReceiver::class.java.name,
            ),
            internal.map { it.name }.toSet(),
        )
        assertTrue(internal.none { it.exported })
        val admin = receivers.single { it.name == GuardAdminReceiver::class.java.name }
        assertTrue(admin.exported)
        assertEquals("android.permission.BIND_DEVICE_ADMIN", admin.permission)
    }

    @Test fun theUsageWatcherIsInternalAndRunsAsSpecialUse() {
        val service = info().services.orEmpty().single { it.name == AppWatchService::class.java.name }
        assertFalse(service.exported)
        assertEquals(null, service.permission)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.foregroundServiceType)
    }

    @Test fun theFocusTileIsBoundOnlyByTheSystem() {
        val service = info().services.orEmpty().single { it.name == FocusTileService::class.java.name }
        assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", service.permission)
        assertTrue(service.exported)
    }

    @Test fun notificationHidingIsBoundOnlyByTheSystem() {
        val service = info().services.orEmpty().single { it.name == NotificationHider::class.java.name }
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", service.permission)
        assertTrue(service.exported)
    }

    @Test fun blockerServiceIsBoundOnlyByTheSystem() {
        val service = info().services.orEmpty().single { it.name == BlockerService::class.java.name }
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", service.permission)
        assertEquals(listOf(GuardAdminReceiver::class.java.name), info().receivers.orEmpty().filter { it.permission == "android.permission.BIND_DEVICE_ADMIN" }.map { it.name })
    }

    @Test fun lockProtectionIsASeparateServiceBoundOnlyByTheSystem() {
        val service = info().services.orEmpty().single { it.name == ProtectionService::class.java.name }
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", service.permission)
        val accessibility = info().services.orEmpty().filter { it.permission == "android.permission.BIND_ACCESSIBILITY_SERVICE" }.map { it.name }.toSet()
        assertEquals(setOf(BlockerService::class.java.name, ProtectionService::class.java.name), accessibility)
    }
}
