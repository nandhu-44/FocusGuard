package com.focusguard.app.guard

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.focusguard.app.AppGraph
import com.focusguard.app.BuildConfig
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.R
import com.focusguard.app.enforce.BlockActivity
import com.focusguard.app.system.attempt
import com.focusguard.core.guard.GuardIdentity
import com.focusguard.core.guard.GuardSurface
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.model.AppBlocking
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.RuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class ProtectionService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    private lateinit var graph: AppGraph
    private lateinit var guard: GuardController
    private val recorded = HashMap<GuardSurface, Long>()

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (::guard.isInitialized) guard.stop()
        }
    }

    override fun onServiceConnected() {
        graph = (application as FocusGuardApp).graph
        guard = GuardController(
            handler = handler,
            root = { GuardSensor.activeRoot(this) },
            identity = ::identity,
            armed = ::armed,
            onHit = ::onHit,
            capture = graph.guardCapture.takeIf { BuildConfig.DEBUG },
            onCaptured = { attempt { Toast.makeText(this, "FocusGuard captured this screen. Share it from Lock protection.", Toast.LENGTH_LONG).show() } },
            scope = GuardScopes.forDevice(packageName, GuardScopes.handlerOf(packageManager)),
        )
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = serviceScope
        _running.value = true
        serviceScope.launch {
            combine(graph.runtime.filterNotNull(), graph.guardCapture.state, graph.configStore.config) { state, capture, config ->
                config.appBlocking == AppBlocking.ACCESSIBILITY && needed(state, capture)
            }
                .distinctUntilChanged()
                .collect { on -> if (on) GuardSensor.setViewIds(this@ProtectionService, true) else turnOff() }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!::guard.isInitialized) return
        val pkg = event.packageName?.toString() ?: return
        guard.onWindow(pkg, event.className?.toString())
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        _running.value = false
        if (::guard.isInitialized) guard.stop()
        handler.removeCallbacksAndMessages(null)
        attempt { unregisterReceiver(screenOff) }
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    private fun needed(state: RuntimeState, capture: CaptureState): Boolean =
        LockMachine.guarded(state, graph.now()) != null || (BuildConfig.DEBUG && capture is CaptureState.Waiting)

    private fun turnOff() {
        if (::guard.isInitialized) guard.stop()
        _running.value = false
        disableSelf()
    }

    private fun identity(): GuardIdentity = GuardIdentity(
        label = applicationInfo.loadLabel(packageManager).toString(),
        description = getString(R.string.accessibility_description),
        adminDescription = getString(R.string.device_admin_description),
        protectionDescription = getString(R.string.protection_description),
    )

    private fun armed(): Boolean = graph.runtime.value?.let { LockMachine.guarded(it, graph.now()) != null } == true

    private fun onHit(surface: GuardSurface) {
        attempt { startActivity(BlockActivity.guardIntent(this, surface)) }
        val at = SystemClock.elapsedRealtime()
        val last = recorded[surface]
        if (last == null || at - last > LOG_GAP_MS) {
            recorded[surface] = at
            graph.lockController.record(IntegrityKind.GUARD_BLOCKED, surface.name)
        }
    }

    companion object {
        private const val LOG_GAP_MS = 60_000L
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
    }
}
