package com.focusguard.app.enforce

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.focusguard.core.enforce.EnforcementController
import com.focusguard.core.enforce.EnforcementHost
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.model.DayUsage
import com.focusguard.core.policy.Verdict
import com.focusguard.app.AppGraph
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.system.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BlockerService : AccessibilityService(), EnforcementHost {

    private val handler = Handler(Looper.getMainLooper())
    private val checkToken = Any()
    private val activityWindows = LruCache<String, Boolean>(512)
    private var scope: CoroutineScope? = null
    private lateinit var graph: AppGraph
    private lateinit var controller: EnforcementController

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    controller.onScreenOff()
                    graph.ledger.flush()
                    graph.lockController.persistClock()
                }
                Intent.ACTION_SCREEN_ON -> {
                    refreshEssentials()
                    controller.onScreenOn()
                }
                Intent.ACTION_SHUTDOWN -> {
                    graph.ledger.flush()
                    graph.lockController.persistClock(force = true)
                }
                Intent.ACTION_USER_PRESENT -> {
                    refreshEssentials()
                    controller.onUnlocked()
                }
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                    graph.policyRepository.refreshZone()
                    graph.ledger.rollToNow()
                    controller.onPolicyChanged()
                    graph.vpnController.forgetScheduledEdge()
                    graph.vpnController.sync()
                }
                Intent.ACTION_INPUT_METHOD_CHANGED -> refreshEssentials()
            }
        }
    }

    override val ownPackage: String get() = packageName

    override fun onServiceConnected() {
        graph = (application as FocusGuardApp).graph
        controller = EnforcementController(this) { graph.policyRepository.policy.value }
        val systemFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SHUTDOWN)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_INPUT_METHOD_CHANGED)
        }
        ContextCompat.registerReceiver(this, systemReceiver, systemFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = serviceScope
        serviceScope.launch { graph.policyRepository.policy.drop(1).collect { controller.onPolicyChanged() } }
        serviceScope.launch { graph.installedApps.changes.drop(1).collect { activityWindows.evictAll() } }
        serviceScope.launch {
            graph.ledger.state.filterNotNull().first()
            controller.onPolicyChanged()
        }
        refreshEssentials()
        graph.vpnController.sync()
        _running.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (!::controller.isInitialized) return
        val cls = event.className?.toString()
        controller.onWindowStateChanged(pkg, cls)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        _running.value = false
        if (::controller.isInitialized) {
            graph.lockController.record(IntegrityKind.BLOCKER_STOPPED)
            controller.onScreenOff()
            graph.ledger.visiting.value = emptySet()
            graph.ledger.flush()
        }
        handler.removeCallbacksAndMessages(null)
        attempt { unregisterReceiver(systemReceiver) }
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    override fun now(): Long = graph.now()

    override fun elapsed(): Long = SystemClock.elapsedRealtime()

    override fun isTransient(pkg: String): Boolean = pkg in graph.essentials.transient.value

    override fun isHome(pkg: String): Boolean = pkg in graph.essentials.home.value

    override fun isActivityWindow(pkg: String, className: String?): Boolean {
        if (className.isNullOrEmpty()) return false
        val key = "$pkg/$className"
        activityWindows.get(key)?.let { return it }
        val isActivity = try {
            packageManager.getActivityInfo(ComponentName.createRelative(pkg, className), 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
        activityWindows.put(key, isActivity)
        return isActivity
    }

    override fun showBlock(pkg: String, block: Verdict.Block) {
        attempt { startActivity(BlockActivity.intent(this, pkg, block)) }
    }

    override fun scheduleCheck(atMs: Long) {
        handler.removeCallbacksAndMessages(checkToken)
        val delay = (atMs - now()).coerceAtLeast(0)
        handler.postAtTime({ controller.onCheckDue() }, checkToken, SystemClock.uptimeMillis() + delay)
    }

    override fun cancelCheck() {
        handler.removeCallbacksAndMessages(checkToken)
    }

    override fun onBlocked(pkg: String) {
        graph.ledger.recordBlock(now(), pkg)
    }

    override fun usage(): DayUsage? = graph.ledger.today()

    override fun recordUsage(pkg: String, fromMs: Long, toMs: Long) = graph.ledger.recordTime(pkg, fromMs, toMs)

    override fun recordOpen(pkg: String, atMs: Long) = graph.ledger.recordOpen(pkg, atMs)

    override fun warnLimit(listName: String, minutesLeft: Int) {
        val text = if (minutesLeft <= 1) "Less than a minute left in \"$listName\" today" else "$minutesLeft minutes left in \"$listName\" today"
        attempt { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    }

    override fun onVisitingChanged(packages: Set<String>) {
        graph.ledger.visiting.value = packages
    }

    private fun refreshEssentials() {
        graph.scope.launch { graph.essentials.refresh() }
    }

    companion object {
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
    }
}
