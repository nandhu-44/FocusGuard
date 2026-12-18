package com.focusguard.core.enforce

import com.focusguard.core.model.DayUsage
import com.focusguard.core.policy.CompiledPolicy
import com.focusguard.core.policy.Verdict
import com.focusguard.core.time.DayMath

interface EnforcementHost {
    val ownPackage: String
    fun now(): Long
    fun elapsed(): Long = now()
    fun isTransient(pkg: String): Boolean
    fun isHome(pkg: String): Boolean
    fun isActivityWindow(pkg: String, className: String?): Boolean
    fun showBlock(pkg: String, block: Verdict.Block)
    fun scheduleCheck(atMs: Long)
    fun cancelCheck()
    fun onBlocked(pkg: String)
    fun usage(): DayUsage? = null
    fun recordUsage(pkg: String, fromMs: Long, toMs: Long) = Unit
    fun recordOpen(pkg: String, atMs: Long) = Unit
    fun warnLimit(listName: String, minutesLeft: Int) = Unit
    fun onVisitingChanged(packages: Set<String>) = Unit
}

class EnforcementController(
    private val host: EnforcementHost,
    private val policy: () -> CompiledPolicy,
) {
    var foreground: String? = null
        private set
    var screenOn: Boolean = true
        private set
    var visiting: Set<String> = emptySet()
        private set

    private var stintStart: Long? = null
    private val exits = LinkedHashMap<String, Long>()
    private var lastBlockedPkg: String? = null
    private var lastBlockedAt: Long = Long.MIN_VALUE
    private val warned = HashSet<String>()

    val isCounting: Boolean get() = stintStart != null

    fun onWindowStateChanged(pkg: String, className: String?) {
        val now = host.now()
        if (pkg == host.ownPackage) {
            moveTo(pkg, now)
            reschedule(now)
            return
        }
        if (host.isTransient(pkg)) return
        if (pkg == foreground) {
            evaluate(pkg, now)
            return
        }
        val opening = !inGrace(pkg)
        when (val verdict = policy().decide(pkg, now, liveUsage(now), opening)) {
            is Verdict.Block -> block(pkg, verdict, now)
            Verdict.Allow -> when {
                host.isHome(pkg) -> {
                    moveTo(null, now)
                    exits.clear()
                    publishVisiting()
                    host.cancelCheck()
                }
                host.isActivityWindow(pkg, className) -> {
                    moveTo(pkg, now)
                    if (opening) host.recordOpen(pkg, now)
                    reschedule(now)
                }
            }
        }
    }

    fun onStillInFront(pkg: String) {
        if (!screenOn || foreground != null || pkg == host.ownPackage || host.isTransient(pkg) || host.isHome(pkg)) return
        val now = host.now()
        val verdict = policy().decide(pkg, now, liveUsage(now), false)
        if (verdict is Verdict.Block) block(pkg, verdict, now, count = pkg != lastBlockedPkg)
    }

    fun onCheckDue() {
        if (!screenOn) return
        val now = host.now()
        publishVisiting()
        val pkg = foreground
        if (pkg != null && pkg != host.ownPackage) evaluate(pkg, now) else reschedule(now)
    }

    fun onScreenOff() {
        endStint(host.now())
        screenOn = false
        exits.clear()
        publishVisiting()
        host.cancelCheck()
    }

    fun onScreenOn() {
        screenOn = true
        foreground?.let { evaluate(it, host.now()) }
    }

    fun onUnlocked() {
        screenOn = true
        val pkg = foreground ?: return
        if (pkg != host.ownPackage && stintStart == null) stintStart = host.elapsed()
        evaluate(pkg, host.now())
    }

    fun onPolicyChanged() {
        if (screenOn) foreground?.let { evaluate(it, host.now()) }
    }

    fun liveUsage(now: Long): DayUsage {
        val zone = policy().zone
        val today = DayMath.epochDay(now, zone)
        val base = host.usage()?.takeIf { it.day == today } ?: DayUsage(today)
        val pkg = foreground ?: return base
        val start = stintStart ?: return base
        val running = (host.elapsed() - start).coerceAtLeast(0)
        return base.addTime(pkg, minOf(running, now - DayMath.startOfDay(today, zone)))
    }

    private fun evaluate(pkg: String, now: Long) {
        if (pkg == host.ownPackage) return
        when (val verdict = policy().decide(pkg, now, liveUsage(now))) {
            is Verdict.Block -> block(pkg, verdict, now)
            Verdict.Allow -> reschedule(now)
        }
    }

    private fun moveTo(pkg: String?, now: Long) {
        if (pkg == foreground) return
        endStint(now)
        foreground?.takeIf { it != host.ownPackage }?.let { exits[it] = host.elapsed() }
        foreground = pkg
        if (pkg != null) exits.remove(pkg)
        stintStart = if (pkg != null && pkg != host.ownPackage && screenOn) host.elapsed() else null
        publishVisiting()
    }

    private fun endStint(now: Long) {
        val pkg = foreground ?: return
        val start = stintStart ?: return
        stintStart = null
        val ms = host.elapsed() - start
        if (ms > 0) host.recordUsage(pkg, now - ms, now)
    }

    private fun inGrace(pkg: String): Boolean = exits[pkg]?.let { host.elapsed() - it in 0..REOPEN_GRACE_MS } == true

    private fun publishVisiting() {
        val elapsed = host.elapsed()
        exits.entries.removeAll { elapsed - it.value !in 0..REOPEN_GRACE_MS }
        val next = exits.keys + listOfNotNull(foreground?.takeIf { it != host.ownPackage })
        if (next == visiting) return
        visiting = next
        host.onVisitingChanged(next)
    }

    private fun block(pkg: String, verdict: Verdict.Block, now: Long, count: Boolean = true) {
        moveTo(null, now)
        exits.remove(pkg)
        publishVisiting()
        host.cancelCheck()
        host.showBlock(pkg, verdict)
        val at = host.elapsed()
        val repeat = pkg == lastBlockedPkg && at - lastBlockedAt in 0 until DEBOUNCE_MS
        lastBlockedPkg = pkg
        lastBlockedAt = at
        if (!repeat && count) host.onBlocked(pkg)
    }

    private fun reschedule(now: Long) {
        host.cancelCheck()
        val p = policy()
        var next: Long? = null
        val pkg = foreground?.takeIf { it != host.ownPackage }
        if (pkg != null) {
            val usage = liveUsage(now)
            val running = stintStart != null
            next = p.nextChangeAt(pkg, now, usage, running)
            if (running) {
                p.tightestBudget(pkg, now, usage)?.let { budget ->
                    val day = DayMath.epochDay(now, p.zone)
                    val key = "${budget.listId}@$day"
                    if (key !in warned) {
                        if (budget.remainingMs <= WARN_MS) {
                            warned.removeAll { !it.endsWith("@$day") }
                            warned += key
                            host.warnLimit(budget.listName, ((budget.remainingMs + MINUTE_MS - 1) / MINUTE_MS).toInt())
                        } else {
                            next = minOfNotNull(next, now + budget.remainingMs - WARN_MS)
                        }
                    }
                }
            }
        }
        val elapsed = host.elapsed()
        exits.filterKeys(p::countsOpens).values.minOrNull()?.let { exit -> next = minOfNotNull(next, now + exit + REOPEN_GRACE_MS + 1 - elapsed) }
        next?.takeIf { it > now }?.let(host::scheduleCheck)
    }

    private fun minOfNotNull(a: Long?, b: Long): Long = if (a == null) b else minOf(a, b)

    companion object {
        const val DEBOUNCE_MS = 750L
        const val REOPEN_GRACE_MS = 60_000L
        const val WARN_MS = 5 * 60_000L
        private const val MINUTE_MS = 60_000L
    }
}
