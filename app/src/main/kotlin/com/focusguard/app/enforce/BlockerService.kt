package com.focusguard.app.enforce

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.focusguard.app.AppGraph
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.system.attempt
import com.focusguard.core.enforce.EnforcementController
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.model.AppBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class BlockerService : AccessibilityService() {

    private var scope: CoroutineScope? = null
    private lateinit var graph: AppGraph
    private lateinit var host: AndroidEnforcementHost
    private lateinit var controller: EnforcementController
    private lateinit var events: EnforcementEvents
    private var selfDisabled = false

    override fun onServiceConnected() {
        graph = (application as FocusGuardApp).graph
        host = AndroidEnforcementHost(
            this,
            graph,
            launch = { pkg, block -> attempt { startActivity(BlockActivity.intent(this, pkg, block)) } },
            onCheckDue = { controller.onCheckDue() },
        )
        controller = EnforcementController(host) { graph.policyRepository.policy.value }
        events = EnforcementEvents(this, graph, controller = { controller })
        events.register()
        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = serviceScope
        serviceScope.launch {
            graph.configStore.config.map { it.appBlocking }.distinctUntilChanged().collect { if (it == AppBlocking.USAGE_ACCESS) stepAside() }
        }
        serviceScope.launch { graph.policyRepository.policy.drop(1).collect { controller.onPolicyChanged() } }
        serviceScope.launch { graph.installedApps.changes.drop(1).collect { host.forgetActivities() } }
        serviceScope.launch {
            graph.ledger.state.filterNotNull().first()
            controller.onPolicyChanged()
        }
        events.refreshEssentials()
        graph.vpnController.sync()
        if (!selfDisabled) _running.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (selfDisabled) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (!::controller.isInitialized) return
        controller.onWindowStateChanged(pkg, event.className?.toString())
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        _running.value = false
        if (::controller.isInitialized) {
            if (!selfDisabled) graph.lockController.record(IntegrityKind.BLOCKER_STOPPED)
            controller.onScreenOff()
            if (!selfDisabled) graph.ledger.visiting.value = emptySet()
            graph.ledger.flush()
            host.dispose()
            events.unregister()
        }
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    private fun stepAside() {
        if (selfDisabled) return
        selfDisabled = true
        _running.value = false
        if (::controller.isInitialized) controller.onScreenOff()
        disableSelf()
    }

    companion object {
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
    }
}
