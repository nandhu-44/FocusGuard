package com.focusguard.app

import android.content.Context
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.focusguard.core.lock.Lock
import com.focusguard.core.model.Config
import com.focusguard.core.net.DnsProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as RobolectricConfig
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35])
class MainViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val graph = (context as FocusGuardApp).graph

    private fun config(): Config = runBlocking { graph.configStore.config.first() }

    private fun idleUntil(check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!check() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(check(), "timed out")
    }

    @Test fun aFamilyFilterAsksForWebPermissionsOnlyOnceItIsSaved() {
        runBlocking { graph.configStore.update { it.copy(webBlocking = false) } }
        val vm = MainViewModel(graph)
        var asked = 0
        vm.setDnsProvider(DnsProvider.CLOUDFLARE_FAMILY) { asked++ }
        idleUntil { asked > 0 }
        assertEquals(1, asked)
        assertEquals(DnsProvider.CLOUDFLARE_FAMILY, config().dnsProvider)
        assertTrue(config().webBlocking)
    }

    @Test fun aFamilyFilterChangeWaitingForTheGuardianAsksForNothing() {
        runBlocking {
            graph.configStore.update { it.copy(dnsProvider = DnsProvider.CLOUDFLARE_FAMILY) }
            val now = graph.now()
            graph.stateStore.update { it.copy(locks = listOf(Lock("l", startedAt = now - 1_000, endsAt = now + Lock.HOUR_MS))) }
        }
        val vm = MainViewModel(graph)
        val ui = vm.viewModelScope.launch { vm.state.collect {} }
        var asked = 0
        vm.setDnsProvider(DnsProvider.ADGUARD_FAMILY) { asked++ }
        idleUntil { vm.state.value?.guardian?.request != null }
        assertEquals(0, asked)
        assertEquals(DnsProvider.CLOUDFLARE_FAMILY, config().dnsProvider)
        vm.dismissGuardian()
        idleUntil { vm.state.value?.guardian?.request == null }
        assertEquals(0, asked)
        ui.cancel()
    }
}
