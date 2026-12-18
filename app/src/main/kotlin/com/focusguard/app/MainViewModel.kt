package com.focusguard.app

import com.focusguard.core.model.FocusPreset
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.focusguard.app.enforce.BlockerService
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.model.AppBlocking
import com.focusguard.app.watch.BlockAcks
import com.focusguard.app.watch.AppWatchService
import com.focusguard.app.system.AppInfo
import com.focusguard.app.notify.NotificationHider
import com.focusguard.app.system.Health
import com.focusguard.app.system.HealthState
import com.focusguard.app.exam.ExamDraft
import com.focusguard.app.guard.CaptureState
import com.focusguard.app.lock.GuardianAction
import com.focusguard.app.lock.GuardianResult
import com.focusguard.app.lock.Pairing
import com.focusguard.app.ui.AppUiState
import com.focusguard.app.ui.GuardianRequest
import com.focusguard.app.ui.looseningRequest
import com.focusguard.app.ui.GuardianUi
import com.focusguard.app.ui.LockDraft
import com.focusguard.app.ui.PairingUi
import com.focusguard.app.vpn.WebStatus
import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.lock.ChangeClassifier
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.CustomDns
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import com.focusguard.core.model.Goal
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.model.ThemeMode
import com.focusguard.core.net.BlockedLookup
import com.focusguard.core.time.DayMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.UUID

class MainViewModel(private val graph: AppGraph) : ViewModel() {

    private val health = MutableStateFlow(HealthState())
    private val apps = MutableStateFlow<List<AppInfo>?>(null)
    private val servicePackages = MutableStateFlow<Map<String, String>>(emptyMap())
    private val serviceApps = MutableStateFlow<Map<String, List<AppInfo>>?>(null)
    private val installed = combine(servicePackages, serviceApps) { packages, apps -> Installed(packages, apps) }
    private val refreshTick = MutableStateFlow(0L)

    private val blockedNow = combine(graph.policyRepository.policy, graph.ledger.state, refreshTick) { policy, usage, _ ->
        policy.blockedNow(graph.now(), usage?.day(graph.ledger.currentDay())).count { graph.installedApps.isInstalled(it) }
    }.flowOn(Dispatchers.IO)

    private data class Watch(val running: Boolean, val polling: Boolean, val heldBack: Boolean, val refused: Boolean)

    private val watch = combine(AppWatchService.running, AppWatchService.polling, BlockAcks.heldBack, graph.watchController.startRefused) { running, polling, held, refused ->
        Watch(running, polling, held, refused)
    }

    private val liveHealth = combine(health, BlockerService.running, NotificationHider.listening, watch) { h, running, listening, w ->
        h.copy(
            serviceRunning = running,
            notificationListening = listening,
            watcherRunning = w.running,
            watcherPolling = w.polling,
            blockHeldBack = w.heldBack,
            watcherRefused = w.refused,
        )
    }

    private val web = combine(graph.vpnController.status, graph.vpnController.recentLookups) { status, recent -> Web(status, recent) }

    private val focus = combine(graph.ledger.state, graph.focusController.session, graph.essentials.quickApps, refreshTick) { usage, session, quick, _ ->
        val now = graph.now()
        val today = DayMath.epochDay(now, ZoneId.systemDefault())
        val days = usage?.lastDays(today, INSIGHT_DAYS) ?: emptyList()
        val active = session?.takeIf { it.isActiveAt(now) }
        val packages = days.flatMap { it.ms.keys + it.opens.keys } + active?.allowedApps.orEmpty() + quick
        Focus(active, days, quick, packages.distinct().associateWith(graph.installedApps::label))
    }.flowOn(Dispatchers.IO)

    private val extras = combine(liveHealth, apps, installed, blockedNow, web) { h, a, s, b, w -> Extras(h, a, s, b, w) }

    private val guardian = MutableStateFlow(GuardianUi())
    private val pairing = MutableStateFlow(PairingUi())

    private val locks = combine(graph.runtime, guardian, pairing, refreshTick, graph.guardCapture.state) { r, g, p, _, c -> LockExtras(r ?: RuntimeState(), g, p, graph.now(), c) }

    val state: StateFlow<AppUiState?> =
        combine(graph.configStore.config, focus, graph.policyRepository.policy, extras, locks) { config, f, policy, x, l ->
            AppUiState(
                config = config,
                health = x.health.copy(engine = config.appBlocking),
                blocksToday = f.days.lastOrNull()?.blocks ?: 0,
                blockedNow = x.blockedNow,
                apps = x.apps.orEmpty(),
                appsLoaded = x.apps != null,
                servicePackages = x.installed.servicePackages,
                serviceApps = x.installed.serviceApps.orEmpty(),
                serviceAppsLoaded = x.installed.serviceApps != null,
                essentials = policy.allowed,
                showRestrictedHelp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                web = x.web.status,
                recentLookups = x.web.recent,
                session = f.session,
                days = f.days,
                quickApps = f.quickApps,
                labels = f.labels,
                runtime = l.runtime,
                now = l.now,
                guardian = l.guardian,
                pairing = l.pairing,
                capture = l.capture,
                debugTools = BuildConfig.DEBUG,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    init {
        viewModelScope.launch { graph.installedApps.changes.drop(1).collect { reloadPackages() } }
    }

    fun refresh() {
        refreshTick.value += 1
        graph.examController.reconcile()
        graph.vpnController.sync()
        graph.watchController.sync()
        viewModelScope.launch(Dispatchers.IO) {
            graph.essentials.refresh()
            val read = Health.read(graph.appContext)
            val hiding = graph.configStore.config.first().hideNotifications
            if (hiding && read.notificationAccess && !NotificationHider.listening.value) NotificationHider.rebind(graph.appContext)
            health.value = read
            servicePackages.value = installedServices()
            serviceApps.value = graph.installedApps.serviceApps()
        }
    }

    fun loadApps() {
        if (apps.value != null) return
        viewModelScope.launch(Dispatchers.IO) { apps.value = graph.installedApps.launchable() }
    }

    fun finishOnboarding(goal: Goal, services: Set<String>) = update { it.completeOnboarding(goal, services, ::newId) }

    fun setTheme(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    fun setDynamicColor(on: Boolean) = update { it.copy(dynamicColor = on) }

    fun setHideNotifications(on: Boolean) = guarded(
        "Stop hiding notifications?",
        onDone = { if (on && Health.notificationAccess(graph.appContext)) NotificationHider.rebind(graph.appContext) },
    ) { it.copy(hideNotifications = on) }

    fun setAlwaysAllowed(packages: Set<String>) = guarded("Change never-blocked apps?") { it.copy(alwaysAllowed = packages) }

    fun saveBlocklist(list: Blocklist, onSaved: () -> Unit = {}) = guarded("Save \"${list.name}\"?", onSaved) { it.save(list.withNote(list.note), ::newId) }

    fun deleteBlocklist(id: String, onDeleted: () -> Unit = {}) = guarded("Delete this list?", onDeleted) { it.remove(id) }

    fun setBlocklistEnabled(id: String, enabled: Boolean) = guarded("Pause this list?") { it.setEnabled(id, enabled) }

    fun setWebBlocking(enabled: Boolean) = guarded("Turn website blocking off?") { it.copy(webBlocking = enabled) }

    private var afterApproval: (() -> Unit)? = null

    fun askGuardian(request: GuardianRequest) {
        afterApproval = null
        guardian.value = GuardianUi(request = request)
    }

    fun dismissGuardian() {
        afterApproval = null
        guardian.value = GuardianUi()
    }

    fun guardianCode(code: String) {
        val request = guardian.value.request ?: return
        if (guardian.value.busy) return
        guardian.value = guardian.value.copy(busy = true, message = null)
        viewModelScope.launch {
            val result = graph.lockController.withGuardian(code, request.action)
            if (result == GuardianResult.Done) afterApproval?.invoke()
            if (result == GuardianResult.Done || result == GuardianResult.Recovered) afterApproval = null
            val message = when (result) {
                GuardianResult.Done -> null
                GuardianResult.Recovered -> null
                GuardianResult.NoGuardian -> "There's no guardian on this phone."
                is GuardianResult.Wait -> "Too many wrong codes. Try again in ${waitText(result.ms)}."
                is GuardianResult.Wrong -> when {
                    result.waitMs > 0 -> "That code didn't work. Try again in ${waitText(result.waitMs)}."
                    else -> "That code didn't work. ${result.triesLeft} more ${if (result.triesLeft == 1) "try" else "tries"} before a wait."
                }
            }
            guardian.value = if (message == null) GuardianUi() else guardian.value.copy(busy = false, message = message)
        }
    }

    fun createLock(draft: LockDraft) {
        graph.lockController.createLock(draft.listIds, null, draft.endsAt, draft.cooldownHours, draft.strictDns, newId(), guard = draft.guard)
    }

    fun requestEmergency(lockId: String) = graph.lockController.requestEmergency(lockId)

    fun cancelEmergency(lockId: String) = graph.lockController.cancelEmergency(lockId)

    fun useEmergency(lockId: String) = graph.lockController.useEmergency(lockId)

    fun newPairing(): Pairing {
        pairing.value = PairingUi()
        return graph.lockController.newPairing(Build.MODEL.ifBlank { "Phone" })
    }

    fun confirmPairing(draft: Pairing, code: String, pin: String?) {
        if (pairing.value.busy) return
        pairing.value = PairingUi(busy = true)
        viewModelScope.launch {
            val recovery = graph.lockController.confirmPairing(draft, code, pin)
            pairing.value = if (recovery != null) PairingUi(recovery = recovery) else PairingUi(error = "That code didn't match. Check the time on both phones and try the newest code.")
        }
    }

    fun finishPairing() {
        pairing.value = PairingUi()
    }

    fun removeGuardian() {
        val runtime = graph.runtime.value ?: return
        if (LockMachine.active(runtime, graph.now()).isEmpty()) {
            graph.lockController.removeGuardianWithoutLock()
        } else {
            val waiting = LockMachine.active(runtime, graph.now()).any { it.endsAt == null }
            askGuardian(GuardianRequest("Remove your guardian?", "A lock is running, so your guardian's code is needed." + if (waiting) " Locks that last until your guardian ends them end too." else "", GuardianAction.RemoveGuardian))
        }
    }

    private var guarding = false

    private fun guarded(title: String, onDone: () -> Unit = {}, transform: (Config) -> Config) {
        if (guarding) return
        guarding = true
        viewModelScope.launch {
            try {
                checkAndApply(title, onDone, transform)
            } finally {
                guarding = false
            }
        }
    }

    private suspend fun checkAndApply(title: String, onDone: () -> Unit, transform: (Config) -> Config) {
        val before = graph.configStore.config.first()
        val runtime = graph.stateStore.state.first()
        graph.awaitClock()
        val now = graph.now()
        val after = transform(before)
        val reasons = ChangeClassifier.loosening(
            before,
            after,
            LockMachine.lockedLists(runtime, now),
            LockMachine.active(runtime, now).isNotEmpty(),
            protectedLock = LockMachine.guarded(runtime, now) != null,
            engineReady = after.appBlocking == before.appBlocking || Health.engineReady(graph.appContext, after.appBlocking),
        )
        if (reasons.isEmpty()) {
            graph.configStore.update(transform)
            onDone()
        } else {
            afterApproval = onDone
            guardian.value = looseningRequest(title, reasons, runtime.partner != null, transform)
        }
    }

    private fun waitText(ms: Long): String = if (ms >= 60_000L) "${(ms + 59_999L) / 60_000L} min" else "${(ms + 999L) / 1000L} s"

    fun retryWebBlocking() = graph.vpnController.retry()

    fun setAppBlocking(engine: AppBlocking) {
        if (state.value?.config?.appBlocking == engine) return
        guarded("Change how FocusGuard closes apps?", onDone = {
            graph.lockController.record(IntegrityKind.ENGINE_CHANGED, if (engine == AppBlocking.USAGE_ACCESS) "Usage access" else "Accessibility")
            graph.watchController.sync()
            refresh()
        }) { it.copy(appBlocking = engine) }
    }

    fun restartWatcher() {
        graph.watchController.sync()
        refresh()
    }

    fun setStrictDns(enabled: Boolean) = update { it.copy(strictDns = enabled) }

    fun setCustomDns(dns: CustomDns, onDone: () -> Unit = {}) =
        guarded("Change your custom DNS?", onDone) {
            it.copy(customDns = dns, webBlocking = it.webBlocking || dns.isSet, dnsNotice = false)
        }

    fun setCustomDns(servers: List<String>, onDone: () -> Unit = {}) = setCustomDns(CustomDns(servers), onDone)

    fun dismissDnsNotice() = update { it.copy(dnsNotice = false) }

    fun saveFocusPreset(preset: FocusPreset) = update { it.copy(focus = it.focus.withPreset(preset)) }

    fun renameFocusPreset(id: String, name: String) = update { it.copy(focus = it.focus.renamePreset(id, name)) }

    fun deleteFocusPreset(id: String) = update { it.copy(focus = it.focus.withoutPreset(id)) }

    fun startFocus(prefs: FocusPrefs, goal: String) {
        viewModelScope.launch {
            val config = graph.configStore.config.first()
            if (!prefs.canStart(config)) return@launch
            val id = newId()
            graph.focusController.start(prefs, config, goal) { id }.join()
            val session = graph.stateStore.state.first().session ?: return@launch
            if (prefs.locked && session.id == id) {
                graph.lockController.createLock(emptySet(), id, session.endsAt, SESSION_COOLDOWN_HOURS, true, newId(), guard = false)
            }
        }
    }

    fun stopFocus() {
        val runtime = graph.runtime.value
        if (runtime != null && LockMachine.sessionLock(runtime, graph.now()) != null) {
            val request = GuardianRequest("End your locked session?", "Your guardian's code ends it now.", GuardianAction.StopSession)
            guardian.value = if (runtime.partner != null) GuardianUi(request) else GuardianUi(request.copy(body = "This session is locked and there's no guardian, so it runs to the end."), noGuardian = true)
        } else {
            graph.focusController.stop()
        }
    }

    fun extendFocus(minutes: Int) {
        viewModelScope.launch {
            graph.focusController.extend(minutes).join()
            val session = graph.stateStore.state.first().session ?: return@launch
            graph.lockController.extendSession(session.id, session.endsAt)
        }
    }


    fun clearRecentLookups() = graph.vpnController.clearRecent()

    fun startExam(draft: ExamDraft) = graph.examController.start(draft)

    fun continueUninstall() = graph.examController.continueQueue()

    fun stopUninstall() = graph.examController.stopQueue()

    fun uninstallAgain(pkg: String) = graph.examController.uninstallAgain(pkg)

    fun forgetVaultApp(pkg: String) = graph.examController.forget(pkg)

    fun clearVault() = graph.examController.clearVault()

    private fun reloadPackages() {
        viewModelScope.launch(Dispatchers.IO) {
            servicePackages.value = installedServices()
            serviceApps.value = graph.installedApps.serviceApps()
            if (apps.value != null) apps.value = graph.installedApps.launchable()
        }
    }

    private fun installedServices(): Map<String, String> = ServiceCatalog.services.mapNotNull { service ->
        service.packages.firstOrNull(graph.installedApps::isInstalled)?.let { service.id to it }
    }.toMap()

    private fun update(transform: (Config) -> Config) {
        viewModelScope.launch { graph.configStore.update(transform) }
    }

    private data class Web(val status: WebStatus, val recent: List<BlockedLookup>)

    private data class LockExtras(val runtime: RuntimeState, val guardian: GuardianUi, val pairing: PairingUi, val now: Long, val capture: CaptureState)

    private data class Focus(
        val session: FocusSession?,
        val days: List<DayUsage>,
        val quickApps: List<String>,
        val labels: Map<String, String>,
    )

    private data class Installed(val servicePackages: Map<String, String>, val serviceApps: Map<String, List<AppInfo>>?)

    private data class Extras(
        val health: HealthState,
        val apps: List<AppInfo>?,
        val installed: Installed,
        val blockedNow: Int,
        val web: Web,
    )

    companion object {
        const val INSIGHT_DAYS = 7
        const val SESSION_COOLDOWN_HOURS = 12
        private const val STOP_TIMEOUT_MS = 5_000L

        fun newId(): String = UUID.randomUUID().toString()

        fun factory(graph: AppGraph): ViewModelProvider.Factory = viewModelFactory {
            initializer { MainViewModel(graph) }
        }
    }
}
