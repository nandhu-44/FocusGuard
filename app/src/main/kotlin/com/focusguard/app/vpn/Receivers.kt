package com.focusguard.app.vpn

import com.focusguard.core.lock.IntegrityKind
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.focusguard.app.AppGraph
import com.focusguard.app.FocusGuardApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class VpnAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as FocusGuardApp).graph
        graph.vpnController.forgetScheduledEdge()
        graph.watchController.sync()
        val result = goAsync()
        graph.scope.launch {
            syncWhenLoaded(graph)
            result.finish()
        }
    }
}

class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as FocusGuardApp).graph
        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
            graph.policyRepository.refreshZone()
            graph.ledger.rollToNow()
        }
        graph.vpnController.forgetScheduledEdge()
        graph.watchController.sync()
        val result = goAsync()
        val manualClock = intent.action == Intent.ACTION_TIME_CHANGED && !graph.clock.autoTime()
        graph.scope.launch {
            if (manualClock) graph.lockController.record(IntegrityKind.CLOCK_CHANGED).join()
            graph.focusController.restore().join()
            graph.lockController.restore().join()
            syncWhenLoaded(graph)
            result.finish()
        }
    }
}

private const val LOAD_TIMEOUT_MS = 8_000L

private suspend fun syncWhenLoaded(graph: AppGraph) {
    val config = withTimeoutOrNull(LOAD_TIMEOUT_MS) { graph.configStore.config.first() }
    withTimeoutOrNull(LOAD_TIMEOUT_MS) { graph.policyRepository.domain.first { it != null } }
    withContext(Dispatchers.Main) {
        graph.vpnController.sync()
        if (config != null) graph.watchController.sync(config) else graph.watchController.sync()
    }
}
