package com.focusguard.app

import com.focusguard.core.model.CustomDns
import android.content.Context
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.focusguard.core.lock.Lock
import com.focusguard.core.model.Config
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

    @Test fun customDnsAsksForWebPermissionsOnlyOnceItIsSaved() {
        runBlocking { graph.configStore.update { it.copy(webBlocking = false) } }
        val vm = MainViewModel(graph)
        var asked = 0
        vm.setCustomDns(listOf("10.0.0.53")) { asked++ }
        idleUntil { asked > 0 }
        assertEquals(1, asked)
        assertEquals(CustomDns(listOf("10.0.0.53")), config().customDns)
        assertTrue(config().webBlocking)
    }

    @Test fun aCustomDnsChangeWaitingForTheGuardianAsksForNothing() {
        runBlocking {
            graph.configStore.update { it.copy(customDns = CustomDns(listOf("10.0.0.53"))) }
            val now = graph.now()
            graph.stateStore.update { it.copy(locks = listOf(Lock("l", startedAt = now - 1_000, endsAt = now + Lock.HOUR_MS))) }
        }
        val vm = MainViewModel(graph)
        val ui = vm.viewModelScope.launch { vm.state.collect {} }
        var asked = 0
        vm.setCustomDns(listOf("10.0.0.54")) { asked++ }
        idleUntil { vm.state.value?.guardian?.request != null }
        assertEquals(0, asked)
        assertEquals(CustomDns(listOf("10.0.0.53")), config().customDns)
        vm.dismissGuardian()
        idleUntil { vm.state.value?.guardian?.request == null }
        assertEquals(0, asked)
        ui.cancel()
    }
}
