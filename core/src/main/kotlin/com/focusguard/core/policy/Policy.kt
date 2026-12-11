package com.focusguard.core.policy

import com.focusguard.core.model.Activation
import com.focusguard.core.model.AlwaysOn
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.Except
import com.focusguard.core.model.FocusSession
import com.focusguard.core.model.OffSchedule
import com.focusguard.core.model.OnSchedule
import com.focusguard.core.model.Timing
import com.focusguard.core.model.Timings
import com.focusguard.core.model.Window
import com.focusguard.core.time.DayMath
import java.time.ZoneId

enum class BlockKind { FOCUS_ONLY, FOCUS, LIST, SCHEDULE, HOURS, TIME_LIMIT, OPENS_LIMIT }

data class BlockReason(val listId: String, val listName: String, val kind: BlockKind, val limit: Int? = null) {
    val scheduled: Boolean get() = kind != BlockKind.LIST
}

sealed interface Verdict {
    data object Allow : Verdict

    data class Block(val reason: BlockReason, val until: Long?) : Verdict
}

data class ListRule(
    val listId: String,
    val listName: String,
    val activation: Activation,
    val packages: Set<String>,
    val pause: Window? = null,
)

data class Budget(val listId: String, val listName: String, val remainingMs: Long)

class CompiledPolicy(
    val allowed: Set<String>,
    private val rules: Map<String, List<ListRule>>,
    val zone: ZoneId,
    val session: FocusSession? = null,
    private val sessionPackages: Set<String> = emptySet(),
    private val launchable: Set<String> = emptySet(),
    helpers: Set<String> = emptySet(),
) {
    private val focusExempt: Set<String> = session?.allowedApps.orEmpty() + Essentials.HELPERS + helpers

    private class Part(val reason: BlockReason, val timing: Timing)

    val watchedPackages: Set<String> get() = (rules.keys + sessionPackages) - allowed

    val isEmpty: Boolean get() = watchedPackages.isEmpty() && session?.allowOnly != true

    fun decide(pkg: String, now: Long, usage: DayUsage? = null, opening: Boolean = false): Verdict {
        if (pkg in allowed) return Verdict.Allow
        val parts = parts(pkg, now, usage, opening)
        val active = parts.filter { it.timing.isActiveAt(now, zone) }
        if (active.isEmpty()) return Verdict.Allow
        val lead = active.minWith(
            compareByDescending<Part> { it.timing.nextChange(now, zone) ?: Long.MAX_VALUE }.thenBy { it.reason.kind.ordinal },
        )
        return Verdict.Block(lead.reason, Timings.activeUntil(parts.map { it.timing }, now, zone))
    }

    fun nextChangeAt(pkg: String, now: Long, usage: DayUsage? = null, running: Boolean = false): Long? {
        if (pkg in allowed) return null
        return when (val verdict = decide(pkg, now, usage)) {
            is Verdict.Block -> verdict.until
            Verdict.Allow -> {
                val edge = Timings.nextChange(parts(pkg, now, usage, opening = false).map { it.timing }, now, zone)
                val spent = if (running) tightestBudget(pkg, now, usage)?.let { now + it.remainingMs } else null
                listOfNotNull(edge, spent).minOrNull()
            }
        }
    }

    fun tightestBudget(pkg: String, now: Long, usage: DayUsage?): Budget? {
        if (pkg in allowed) return null
        val day = today(now, usage)
        return rules[pkg].orEmpty().mapNotNull { rule ->
            if (rule.pause?.isActiveAt(now, zone) == true) return@mapNotNull null
            val limit = (rule.activation as? Activation.Limited)?.limit ?: return@mapNotNull null
            val budget = limit.budgetMs ?: return@mapNotNull null
            if (limit.hours?.isActiveAt(now, zone) == false) return@mapNotNull null
            Budget(rule.listId, rule.listName, budget - day.usedMs(rule.packages))
        }.minByOrNull { it.remainingMs }
    }

    fun countsOpens(pkg: String): Boolean =
        rules[pkg].orEmpty().any { (it.activation as? Activation.Limited)?.limit?.opensPerDay != null }

    fun blockedNow(now: Long, usage: DayUsage? = null): Set<String> {
        val candidates = if (session?.let { it.allowOnly && it.isActiveAt(now) } == true) watchedPackages + launchable else watchedPackages
        return candidates.filterTo(HashSet()) { decide(it, now, usage) is Verdict.Block }
    }

    private fun parts(pkg: String, now: Long, usage: DayUsage?, opening: Boolean): List<Part> {
        val out = ArrayList<Part>()
        session?.let { s ->
            if (s.allowOnly && pkg in launchable && pkg !in focusExempt) out += Part(BlockReason(s.id, FOCUS_NAME, BlockKind.FOCUS_ONLY), s.window)
            if (pkg in sessionPackages) out += Part(BlockReason(s.id, FOCUS_NAME, BlockKind.FOCUS), s.window)
        }
        for (rule in rules[pkg].orEmpty()) {
            val ruleParts = ArrayList<Part>(3)
            when (val activation = rule.activation) {
                Activation.Always -> ruleParts += Part(rule.reason(BlockKind.LIST), AlwaysOn)
                is Activation.Scheduled -> ruleParts += Part(rule.reason(BlockKind.SCHEDULE), OnSchedule(activation.schedule))
                is Activation.Limited -> limitParts(rule, activation.limit, now, usage, opening, ruleParts)
            }
            val pause = rule.pause
            out += if (pause == null) ruleParts else ruleParts.map { Part(it.reason, Except(it.timing, pause)) }
        }
        return out
    }

    private fun limitParts(rule: ListRule, limit: DailyLimit, now: Long, usage: DayUsage?, opening: Boolean, out: MutableList<Part>) {
        limit.hours?.let { out += Part(rule.reason(BlockKind.HOURS), OffSchedule(it)) }
        val day = today(now, usage)
        val budget = limit.budgetMs
        if (budget != null && day.usedMs(rule.packages) >= budget) {
            out += Part(rule.reason(BlockKind.TIME_LIMIT, limit.minutes), Window.day(day.day, zone))
        }
        val opens = limit.opensPerDay
        if (opening && opens != null && day.opensOf(rule.packages) >= opens) {
            out += Part(rule.reason(BlockKind.OPENS_LIMIT, opens), Window.day(day.day, zone))
        }
    }

    private fun today(now: Long, usage: DayUsage?): DayUsage {
        val day = DayMath.epochDay(now, zone)
        return usage?.takeIf { it.day == day } ?: DayUsage(day)
    }

    private fun ListRule.reason(kind: BlockKind, limit: Int? = null) = BlockReason(listId, listName, kind, limit)

    companion object {
        const val FOCUS_NAME = "Focus session"

        val EMPTY = CompiledPolicy(emptySet(), emptyMap(), ZoneId.of("UTC"))

        fun compile(
            config: Config,
            essentials: Set<String>,
            zone: ZoneId,
            session: FocusSession? = null,
            launchable: Set<String> = emptySet(),
            helpers: Set<String> = emptySet(),
            breaks: Map<String, Window> = emptyMap(),
        ): CompiledPolicy {
            val rules = HashMap<String, MutableList<ListRule>>()
            for (list in config.blocklists) {
                if (!list.enabled) continue
                val packages = list.packages
                val rule = ListRule(list.id, list.name, list.activation, packages, breaks[list.id])
                for (pkg in packages) rules.getOrPut(pkg) { mutableListOf() } += rule
            }
            val sessionPackages = session?.let { s ->
                config.blocklists.filter { it.id in s.listIds }.flatMapTo(HashSet()) { it.packages }
            }.orEmpty()
            return CompiledPolicy(essentials + config.alwaysAllowed, rules, zone, session, sessionPackages, launchable, helpers)
        }
    }
}
