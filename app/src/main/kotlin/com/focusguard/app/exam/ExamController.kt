package com.focusguard.app.exam

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.StateStore
import com.focusguard.app.lock.LockController
import com.focusguard.core.exam.Exam
import com.focusguard.core.exam.ExamMachine
import com.focusguard.core.exam.UninstallItem
import com.focusguard.core.exam.UninstallOutcome
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.RuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class ExamDraft(
    val endsAt: Long?,
    val services: Set<String>,
    val apps: Set<String>,
    val domains: Set<String>,
    val otherLists: Set<String>,
    val uninstall: Set<String>,
    val keep: Set<String>,
    val cooldownHours: Int,
    val strictDns: Boolean,
    val guard: Boolean = true,
)

class ExamConfirm(val pkg: String, val intent: Intent, val direct: Boolean = false)

class ExamController(
    private val context: Context,
    private val stateStore: StateStore,
    private val configStore: ConfigStore,
    private val lockController: LockController,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val isInstalled: (String) -> Boolean,
    private val label: (String) -> String,
    private val newId: () -> String,
    private val uninstaller: Uninstaller = SystemUninstaller(context),
    private val ready: suspend () -> Unit = {},
    private val isPreinstalled: (String) -> Boolean = { false },
    private val confirmGraceMs: Long = CONFIRM_GRACE_MS,
) {
    private val mutex = Mutex()
    private val inFlight = ConcurrentHashMap<String, String>()
    private val direct = ConcurrentHashMap.newKeySet<String>()
    private val shown = ConcurrentHashMap<String, Long>()
    private val launches = AtomicLong()
    private val _confirm = MutableStateFlow<ExamConfirm?>(null)

    val confirm: StateFlow<ExamConfirm?> = _confirm.asStateFlow()

    fun start(draft: ExamDraft): Job = scope.launch {
        mutex.withLock {
            ready()
            settleEnded()
            val current = stateStore.state.first()
            if (ExamMachine.running(current, now()) != null) return@withLock
            val locked = LockMachine.lockedLists(current, now())
            val ownTargets = draft.services.isNotEmpty() || draft.apps.isNotEmpty() || draft.domains.isNotEmpty()
            var listId = ""
            if (ownTargets) {
                listId = newId()
                configStore.update { config ->
                    val reuse = ExamMachine.reusableList(config, locked)
                    if (reuse != null) listId = reuse.id
                    config.upsert(
                        Blocklist(listId, reuse?.name ?: ExamMachine.listName(config), apps = draft.apps, services = draft.services, domains = draft.domains),
                    )
                }
            }
            val lockId = newId()
            val lists = if (ownTargets) draft.otherLists + listId else draft.otherLists
            lockController.createLock(lists, null, draft.endsAt, draft.cooldownHours, draft.strictDns, lockId, guard = draft.guard).join()
            val queue = draft.uninstall.filterNot(isPreinstalled).map { UninstallItem(it, label(it)) }
            val exam = Exam(newId(), lockId, listId, queue, keep = draft.keep.toList(), keepLabels = draft.keep.associateWith(label))
            var began = false
            stateStore.update { s -> ExamMachine.begin(s, exam, now()).also { began = it.exam?.id == exam.id } }
            if (!began) {
                if (listId.isNotEmpty()) configStore.update { it.setEnabled(listId, false) }
                return@withLock
            }
            advance()
        }
    }

    fun continueQueue(): Job = locked {
        stateStore.update(ExamMachine::resume)
        advance()
    }

    fun stopQueue(): Job = locked {
        _confirm.value = null
        inFlight.clear()
        direct.clear()
        shown.clear()
        stateStore.update(ExamMachine::stop)
    }

    fun uninstallAgain(pkg: String): Job = locked {
        if (isPreinstalled(pkg) || ExamMachine.running(stateStore.state.first(), now()) == null) return@locked
        val name = label(pkg)
        stateStore.update { ExamMachine.enqueue(it, pkg, name) }
        advance()
    }

    fun onStatus(pkg: String, status: Int, confirm: Intent?): Job = locked {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && !inFlight.containsKey(pkg)) return@locked
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> if (confirm != null) _confirm.value = ExamConfirm(pkg, confirm) else settle(pkg, UninstallOutcome.FAILED)
            PackageInstaller.STATUS_SUCCESS -> settle(pkg, UninstallOutcome.REMOVED)
            PackageInstaller.STATUS_FAILURE_ABORTED -> settle(pkg, UninstallOutcome.CANCELLED)
            else -> settle(pkg, UninstallOutcome.FAILED)
        }
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION && status != PackageInstaller.STATUS_FAILURE_ABORTED) advance()
    }

    fun launched(pkg: String) {
        if (_confirm.value?.pkg == pkg) _confirm.value = null
        if (pkg !in direct) shown[pkg] = launches.incrementAndGet()
    }

    fun launchFailed(pkg: String): Job = locked {
        launched(pkg)
        shown.remove(pkg)
        direct.remove(pkg)
        settle(pkg, UninstallOutcome.FAILED)
        advance()
    }

    fun onDirectResult(resultCode: Int): Job = locked {
        direct.toList().forEach { pkg ->
            direct.remove(pkg)
            val removed = resultCode == Activity.RESULT_OK || !isInstalled(pkg)
            settle(pkg, if (removed) UninstallOutcome.REMOVED else UninstallOutcome.CANCELLED)
        }
        advance()
    }

    fun reconcile(): Job = scope.launch {
        val returned = shown.toMap()
        if (returned.isNotEmpty()) delay(confirmGraceMs)
        mutex.withLock {
            ready()
            settleEnded()
            returned.forEach { (pkg, launch) -> if (shown.remove(pkg, launch)) inFlight.remove(pkg) }
            stateStore.update { ExamMachine.reconcile(it, isInstalled, inFlight.keys.toSet(), now()) }
            advance()
        }
    }

    fun onPackageRemoved(pkg: String): Job = locked {
        val wasInFlight = inFlight.remove(pkg) != null
        direct.remove(pkg)
        shown.remove(pkg)
        if (_confirm.value?.pkg == pkg) _confirm.value = null
        stateStore.update { ExamMachine.removed(it, pkg, now()) }
        if (wasInFlight) advance()
    }

    fun onPackageAdded(pkg: String): Job = locked {
        val at = now()
        stateStore.update { ExamMachine.installedAgain(it, pkg, at) }
        val state = stateStore.state.first()
        val lock = ExamMachine.lockFor(state, configStore.config.first(), pkg, at) ?: return@locked
        val name = label(pkg)
        stateStore.update { ExamMachine.reinstalled(it, name, at) }
        val canUninstall = ExamMachine.running(state, at) != null && !isPreinstalled(pkg)
        ExamNotifications.reinstalled(context, pkg, name, lock.endsAt, at, canUninstall)
    }

    fun finishEnded(): Job = locked { settleEnded() }

    suspend fun settleIfEnded() {
        if (ExamMachine.ended(stateStore.state.first(), now()) == null) return
        finishEnded().join()
    }

    private suspend fun settleEnded() {
        val state = stateStore.state.first()
        val exam = ExamMachine.ended(state, now()) ?: return
        if (exam.listId.isNotEmpty()) configStore.update { it.setEnabled(exam.listId, false) }
        _confirm.value = null
        stateStore.update { ExamMachine.clear(it, exam.id) }
        if (state.vault.isNotEmpty()) ExamNotifications.examOver(context, state.vault.size)
    }

    fun forget(pkg: String): Job = locked { stateStore.update { ExamMachine.forget(it, pkg) } }

    fun clearVault(): Job = locked { stateStore.update(ExamMachine::clearVault) }

    private fun locked(block: suspend () -> Unit): Job = scope.launch {
        mutex.withLock {
            ready()
            block()
        }
    }

    private suspend fun settle(pkg: String, outcome: UninstallOutcome) {
        val known = inFlight.remove(pkg)
        if (_confirm.value?.pkg == pkg) _confirm.value = null
        val state = stateStore.state.first()
        val queued = state.exam?.queue?.firstOrNull { it.pkg == pkg }
        shown.remove(pkg)
        if (known == null && queued == null) return
        stateStore.update { ExamMachine.result(it, pkg, known ?: queued?.label ?: pkg, outcome, now()) }
    }

    private suspend fun advance() {
        while (true) {
            val state: RuntimeState = stateStore.state.first()
            val item = ExamMachine.next(state, now()) ?: return
            if (!isInstalled(item.pkg)) {
                stateStore.update { ExamMachine.removed(it, item.pkg, now()) }
                continue
            }
            stateStore.update { ExamMachine.waiting(it, item.pkg) }
            inFlight[item.pkg] = item.label
            when (val started = uninstaller.uninstall(item.pkg)) {
                UninstallStart.Requested -> return
                is UninstallStart.Confirm -> {
                    direct += item.pkg
                    _confirm.value = ExamConfirm(item.pkg, started.intent, direct = true)
                    return
                }
                UninstallStart.Failed -> settle(item.pkg, UninstallOutcome.FAILED)
            }
        }
    }

    companion object {
        const val CONFIRM_GRACE_MS = 800L
    }
}
