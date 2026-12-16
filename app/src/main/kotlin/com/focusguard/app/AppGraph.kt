package com.focusguard.app

import android.content.Context
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.PolicyRepository
import com.focusguard.app.data.SpentLists
import com.focusguard.app.data.StateStore
import com.focusguard.app.data.UsageLedger
import com.focusguard.app.exam.ExamController
import com.focusguard.app.focus.FocusController
import com.focusguard.app.guard.DeviceAdmin
import com.focusguard.app.guard.GuardCapture
import com.focusguard.app.focus.FocusNotifications
import com.focusguard.app.lock.FallbackSealer
import com.focusguard.app.lock.KeystoreSealer
import com.focusguard.app.lock.LockController
import com.focusguard.app.lock.LockNotifications
import com.focusguard.app.lock.PlainSealer
import com.focusguard.app.system.EssentialsProvider
import com.focusguard.app.system.InstalledApps
import com.focusguard.app.system.PackageEvent
import com.focusguard.app.system.PackageMonitor
import com.focusguard.app.time.ClockService
import com.focusguard.app.vpn.VpnController
import com.focusguard.app.vpn.VpnNotifications
import com.focusguard.app.watch.WatchController
import com.focusguard.app.watch.WatchNotifications
import com.focusguard.core.exam.ExamMachine
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.time.ClockAnchor
import com.focusguard.core.policy.Limits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.UUID

class AppGraph(context: Context) {
    val appContext: Context = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val configStore: ConfigStore = ConfigStore.create(appContext, scope)
    val stateStore: StateStore = StateStore.create(appContext, scope)
    val clock = ClockService(appContext)
    val guardCapture = GuardCapture(scope)
    @Volatile private var clockRestored = false
    val runtime: StateFlow<RuntimeState?> = stateStore.state
        .onEach { state ->
            if (!clockRestored) {
                clockRestored = true
                clock.restore(state.clock)
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, null)
    val ledger: UsageLedger = UsageLedger.create(appContext, scope, { ZoneId.systemDefault() }, ::now)
    val installedApps = InstalledApps(appContext)
    val essentials = EssentialsProvider(appContext)
    val focusController = FocusController(appContext, stateStore, configStore, ledger, scope, clock = ::now, toWall = ::toWall, ready = ::awaitClock)
    val spent = combine(configStore.config, ledger.state.filterNotNull(), ledger.visiting) { config, usage, visiting ->
        val day = ledger.currentDay()
        SpentLists(day, Limits.spent(config, usage.day(day), visiting))
    }.distinctUntilChanged()
    val policyRepository = PolicyRepository(
        configStore.config,
        essentials.packages,
        essentials.pickers,
        installedApps.catalogPackages,
        installedApps.launchablePackages,
        runtime.filterNotNull(),
        spent,
        scope,
        ::now,
    )
    val lockController: LockController = LockController(
        context = appContext,
        stateStore = stateStore,
        configStore = configStore,
        sealer = FallbackSealer(KeystoreSealer(), PlainSealer()),
        scope = scope,
        now = ::now,
        toWall = ::toWall,
        anchor = { trustedAnchor() },
        stopSession = { focusController.stop().join() },
        onChanged = { vpnController.sync() },
        ready = ::awaitClock,
        settle = { examController.settleIfEnded() },
        releaseAdmin = { DeviceAdmin.deactivate(appContext) },
    )
    val vpnController = VpnController(
        appContext, policyRepository.domain, configStore, scope,
        clock = ::now,
        toWall = ::toWall,
        onIntegrity = { kind -> lockController.record(kind) },
    )
    val examController = ExamController(
        context = appContext,
        stateStore = stateStore,
        configStore = configStore,
        lockController = lockController,
        scope = scope,
        now = ::now,
        isInstalled = installedApps::isInstalled,
        label = installedApps::label,
        newId = { UUID.randomUUID().toString() },
        ready = ::awaitClock,
        isPreinstalled = installedApps::isPreinstalled,
    )
    val watchController = WatchController(appContext, configStore.config, scope)
    private val packageMonitor = PackageMonitor(appContext) { event ->
        installedApps.invalidate()
        refreshPackages()
        when (event) {
            is PackageEvent.Added -> examController.onPackageAdded(event.pkg)
            is PackageEvent.Removed -> examController.onPackageRemoved(event.pkg)
            null -> Unit
        }
    }

    init {
        VpnNotifications.createChannels(appContext)
        FocusNotifications.createChannels(appContext)
        LockNotifications.createChannel(appContext)
        WatchNotifications.createChannels(appContext)
        ledger.load()
        packageMonitor.start()
        refreshPackages()
        vpnController.start()
        watchController.start()
        focusController.restore()
        lockController.restore()
        scope.launch {
            runtime.filterNotNull().collect { state -> if (state.exam != null && ExamMachine.ended(state, now()) != null) examController.finishEnded() }
        }
    }

    fun now(): Long {
        val state = runtime.value ?: return System.currentTimeMillis()
        if (state.locks.isEmpty()) {
            clock.followWall()
            return System.currentTimeMillis()
        }
        val trusted = clock.trusted().now
        if (state.locks.any { it.isActiveAt(trusted) }) return trusted
        clock.followWall()
        return System.currentTimeMillis()
    }

    fun toWall(at: Long): Long = at + (System.currentTimeMillis() - now())

    private fun trustedAnchor(): ClockAnchor? {
        now()
        return clock.anchor
    }

    suspend fun awaitClock() {
        runtime.filterNotNull().first()
    }

    private fun refreshPackages() {
        scope.launch {
            essentials.refresh()
            installedApps.refreshCatalog()
        }
    }
}
