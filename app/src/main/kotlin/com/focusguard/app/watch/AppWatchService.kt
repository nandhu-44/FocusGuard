package com.focusguard.app.watch

import android.app.KeyguardManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.focusguard.app.AppGraph
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.enforce.AndroidEnforcementHost
import com.focusguard.app.enforce.EnforcementEvents
import com.focusguard.core.enforce.EnforcementController
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.model.AppBlocking
import com.focusguard.core.watch.ForegroundTracker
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

class AppWatchService : Service() {
    private lateinit var graph: AppGraph
    private lateinit var launcher: BlockLauncher
    private lateinit var host: AndroidEnforcementHost
    private lateinit var controller: EnforcementController
    private lateinit var events: EnforcementEvents
    internal lateinit var watcher: UsageWatcher
        private set
    private val tracker = ForegroundTracker()
    private var scope: CoroutineScope? = null
    private var accessLost = false
    private var started = false
    private var selfStopped = false
    private val main = Handler(Looper.getMainLooper())
    private val recheck = Any()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        graph = (application as FocusGuardApp).graph
        if (!promote()) {
            graph.watchController.refused()
            stopSelf()
            return
        }
        started = true
        launcher = BlockLauncher(this)
        host = AndroidEnforcementHost(this, graph, launch = launcher::show, onCheckDue = { controller.onCheckDue() }, trustClasses = true)
        controller = EnforcementController(host) { graph.policyRepository.policy.value }
        watcher = UsageWatcher(
            this,
            tracker,
            deliver = { moves -> moves.forEach { controller.onWindowStateChanged(it.pkg, it.cls) } },
            onAccess = ::onAccess,
            onStillInFront = { pkg -> if (!launcher.waiting) controller.onStillInFront(pkg) },
            onPolling = { _polling.value = it },
        )
        events = EnforcementEvents(
            this,
            graph,
            controller = { controller },
            onScreenOff = ::screenOff,
            onAwake = ::resumeIfAwake,
            onClockChanged = { watcher.clockChanged() },
            onScreenOn = ::screenOn,
            onUserPresent = { watcher.resume() },
        )
        events.register()
        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = serviceScope
        serviceScope.launch {
            graph.configStore.config.map { it.appBlocking }.distinctUntilChanged().collect { if (it != AppBlocking.USAGE_ACCESS) stepAside() }
        }
        serviceScope.launch { graph.policyRepository.policy.drop(1).collect { controller.onPolicyChanged() } }
        serviceScope.launch {
            graph.ledger.state.filterNotNull().first()
            controller.onPolicyChanged()
        }
        events.refreshEssentials()
        graph.vpnController.sync()
        watcher.start()
        _running.value = true
        resumeIfAwake()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!started) return START_NOT_STICKY
        if (!promote()) {
            graph.watchController.refused()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RESUME) resumeIfAwake()
        return START_STICKY
    }

    override fun onDestroy() {
        if (!started) {
            super.onDestroy()
            return
        }
        _running.value = false
        _polling.value = false
        main.removeCallbacksAndMessages(recheck)
        if (!selfStopped && graph.watchController.wanted) graph.lockController.record(IntegrityKind.WATCHER_STOPPED)
        watcher.quit()
        controller.onScreenOff()
        graph.ledger.flush()
        launcher.dispose()
        host.dispose()
        events.unregister()
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    private fun promote(): Boolean {
        val notification = WatchNotifications.status(this)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(WatchNotifications.STATUS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(WatchNotifications.STATUS_ID, notification)
            }
            true
        } catch (e: IllegalStateException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    private fun stepAside() {
        selfStopped = true
        stopSelf()
    }

    private fun screenOff() {
        main.removeCallbacksAndMessages(recheck)
        watcher.pause()
    }

    private fun screenOn() {
        resumeIfAwake()
        if (watcher.polling) return
        main.removeCallbacksAndMessages(recheck)
        main.postAtTime(::resumeIfAwake, recheck, SystemClock.uptimeMillis() + RECHECK_MS)
    }

    private fun resumeIfAwake() {
        val awake = getSystemService(PowerManager::class.java)?.isInteractive != false
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        if (awake && !locked) watcher.resume()
    }

    private fun onAccess(granted: Boolean) {
        if (!granted && !accessLost) graph.lockController.record(IntegrityKind.USAGE_ACCESS_OFF)
        accessLost = !granted
    }

    companion object {
        const val ACTION_RESUME = "com.focusguard.app.watch.RESUME"
        const val RECHECK_MS = 500L
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
        private val _polling = MutableStateFlow(false)
        val polling: StateFlow<Boolean> = _polling.asStateFlow()
    }
}
