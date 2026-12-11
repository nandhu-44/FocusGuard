package com.focusguard.core.exam

import com.focusguard.core.lock.IntegrityEvent
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.RuntimeState
import kotlinx.serialization.Serializable

@Serializable
enum class UninstallStatus { PENDING, WAITING, REMOVED, SKIPPED, FAILED }

@Serializable
data class UninstallItem(val pkg: String, val label: String, val status: UninstallStatus = UninstallStatus.PENDING)

@Serializable
data class Exam(
    val id: String,
    val lockId: String,
    val listId: String,
    val queue: List<UninstallItem> = emptyList(),
    val paused: Boolean = false,
    val keep: List<String> = emptyList(),
    val keepLabels: Map<String, String> = emptyMap(),
) {
    val queueDone: Boolean get() = queue.none { it.status == UninstallStatus.PENDING || it.status == UninstallStatus.WAITING }
}

@Serializable
data class VaultApp(val pkg: String, val label: String, val removedAt: Long)

enum class UninstallOutcome { REMOVED, CANCELLED, FAILED }

object ExamMachine {
    fun running(state: RuntimeState, now: Long): Exam? {
        val exam = state.exam ?: return null
        return exam.takeIf { LockMachine.active(state, now).any { it.id == exam.lockId } }
    }

    fun ended(state: RuntimeState, now: Long): Exam? {
        val exam = state.exam ?: return null
        return exam.takeIf { running(state, now) == null }
    }

    fun clear(state: RuntimeState, examId: String): RuntimeState = if (state.exam?.id == examId) state.copy(exam = null) else state

    fun listName(config: Config): String {
        if (config.blocklists.none { it.name == EXAM_LIST }) return EXAM_LIST
        return generateSequence(2) { it + 1 }.map { "$EXAM_LIST $it" }.first { name -> config.blocklists.none { it.name == name } }
    }

    const val EXAM_LIST = "Exam"

    fun reusableList(config: Config, lockedLists: Set<String>): Blocklist? =
        config.blocklists.firstOrNull { it.name == EXAM_LIST && !it.enabled && it.id !in lockedLists }

    fun begin(state: RuntimeState, exam: Exam, now: Long): RuntimeState {
        if (LockMachine.active(state, now).none { it.id == exam.lockId }) return state
        return LockMachine.record(state.copy(exam = exam), IntegrityEvent(now, IntegrityKind.EXAM_STARTED, exam.id))
    }

    fun next(state: RuntimeState, now: Long): UninstallItem? {
        val exam = running(state, now) ?: return null
        if (exam.paused || exam.queue.any { it.status == UninstallStatus.WAITING }) return null
        return exam.queue.firstOrNull { it.status == UninstallStatus.PENDING }
    }

    fun waiting(state: RuntimeState, pkg: String): RuntimeState =
        mapItems(state) { if (it.pkg == pkg && it.status == UninstallStatus.PENDING) it.copy(status = UninstallStatus.WAITING) else it }

    fun result(state: RuntimeState, pkg: String, label: String, outcome: UninstallOutcome, now: Long): RuntimeState = when (outcome) {
        UninstallOutcome.REMOVED -> addToVault(markRemoved(state, pkg), pkg, label, now)
        UninstallOutcome.CANCELLED -> settleItem(state, pkg, UninstallStatus.SKIPPED).let { s -> s.exam?.let { s.copy(exam = it.copy(paused = true)) } ?: s }
        UninstallOutcome.FAILED -> settleItem(state, pkg, UninstallStatus.FAILED)
    }

    fun removed(state: RuntimeState, pkg: String, now: Long): RuntimeState {
        val item = state.exam?.queue?.firstOrNull { it.pkg == pkg && it.status != UninstallStatus.REMOVED } ?: return state
        return addToVault(markRemoved(state, pkg), pkg, item.label, now)
    }

    fun reconcile(state: RuntimeState, installed: (String) -> Boolean, inFlight: Set<String>, now: Long): RuntimeState {
        val pruned = if (running(state, now) == null && state.vault.any { installed(it.pkg) }) state.copy(vault = state.vault.filterNot { installed(it.pkg) }) else state
        val exam = pruned.exam ?: return pruned
        var s = pruned
        var paused = exam.paused
        exam.queue.forEach { item ->
            if (item.pkg in inFlight) return@forEach
            when (item.status) {
                UninstallStatus.WAITING, UninstallStatus.PENDING -> if (!installed(item.pkg)) {
                    s = addToVault(markRemoved(s, item.pkg), item.pkg, item.label, now)
                } else if (item.status == UninstallStatus.WAITING) {
                    s = mapItems(s) { if (it.pkg == item.pkg) it.copy(status = UninstallStatus.PENDING) else it }
                    paused = true
                }
                else -> Unit
            }
        }
        return s.exam?.let { s.copy(exam = it.copy(paused = paused)) } ?: s
    }

    fun resume(state: RuntimeState): RuntimeState = state.exam?.let { state.copy(exam = it.copy(paused = false)) } ?: state

    fun stop(state: RuntimeState): RuntimeState {
        val s = mapItems(state) { if (it.status == UninstallStatus.PENDING || it.status == UninstallStatus.WAITING) it.copy(status = UninstallStatus.SKIPPED) else it }
        return s.exam?.let { s.copy(exam = it.copy(paused = false)) } ?: s
    }

    fun enqueue(state: RuntimeState, pkg: String, label: String): RuntimeState {
        val exam = state.exam ?: return state
        val existing = exam.queue.firstOrNull { it.pkg == pkg }
        if (existing?.status == UninstallStatus.PENDING || existing?.status == UninstallStatus.WAITING) return state
        val queue = if (existing == null) exam.queue + UninstallItem(pkg, label) else exam.queue.map { if (it.pkg == pkg) it.copy(status = UninstallStatus.PENDING) else it }
        return state.copy(exam = exam.copy(queue = queue, paused = false))
    }

    fun lockFor(state: RuntimeState, config: Config, pkg: String, now: Long): Lock? =
        LockMachine.active(state, now)
            .filter { lock -> LockMachine.scope(state, lock).any { config.blocklist(it)?.packages?.contains(pkg) == true } }
            .maxByOrNull { it.endsAt ?: Long.MAX_VALUE }

    fun reinstalled(state: RuntimeState, label: String, now: Long): RuntimeState =
        LockMachine.record(state, IntegrityEvent(now, IntegrityKind.APP_REINSTALLED, label))

    fun installedAgain(state: RuntimeState, pkg: String, now: Long): RuntimeState =
        if (running(state, now) != null) state else forget(state, pkg)

    fun forget(state: RuntimeState, pkg: String): RuntimeState = state.copy(vault = state.vault.filterNot { it.pkg == pkg })

    fun clearVault(state: RuntimeState): RuntimeState = state.copy(vault = emptyList())

    private fun markRemoved(state: RuntimeState, pkg: String): RuntimeState =
        mapItems(state) { if (it.pkg == pkg) it.copy(status = UninstallStatus.REMOVED) else it }

    private fun settleItem(state: RuntimeState, pkg: String, status: UninstallStatus): RuntimeState =
        mapItems(state) { if (it.pkg == pkg && it.status != UninstallStatus.REMOVED) it.copy(status = status) else it }

    private fun addToVault(state: RuntimeState, pkg: String, label: String, now: Long): RuntimeState =
        if (state.vault.any { it.pkg == pkg }) state else state.copy(vault = state.vault + VaultApp(pkg, label, now))

    private fun mapItems(state: RuntimeState, change: (UninstallItem) -> UninstallItem): RuntimeState {
        val exam = state.exam ?: return state
        return state.copy(exam = exam.copy(queue = exam.queue.map(change)))
    }
}
