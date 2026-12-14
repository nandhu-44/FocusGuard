package com.focusguard.app.guard

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.FocusGuardApp
import com.focusguard.core.lock.Lock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProtectionServiceTest {
    private fun idleUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            check(System.currentTimeMillis() < deadline) { "timed out waiting until $what" }
            Thread.sleep(10)
        }
    }

    @Test fun itStaysOnThroughAProtectedLockAndTurnsItselfOffWhenItEnds() {
        val graph = ApplicationProvider.getApplicationContext<FocusGuardApp>().graph
        runBlocking {
            withTimeout(5_000) {
                graph.awaitClock()
                val now = graph.now()
                graph.stateStore.update { it.copy(locks = listOf(Lock("g", listIds = setOf("d"), startedAt = now, endsAt = now + Lock.HOUR_MS, guard = true))) }
                graph.runtime.first { state -> state?.locks?.any { it.guard } == true }
            }
        }
        val service = Robolectric.setupService(ProtectionService::class.java)
        ProtectionService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(ProtectionService.running.value, "protection must stay on while a protected lock runs")
        runBlocking {
            withTimeout(5_000) {
                graph.stateStore.update { it.copy(locks = emptyList()) }
                graph.runtime.first { state -> state?.locks?.isEmpty() == true }
            }
        }
        idleUntil("protection turns itself off") { !ProtectionService.running.value }
        service.onDestroy()
    }
}
