package com.focusguard.core.notify

import com.focusguard.core.model.DayUsage
import com.focusguard.core.policy.CompiledPolicy
import com.focusguard.core.policy.Verdict

class PostedNotification(
    val key: String,
    val pkg: String,
    val category: String? = null,
    val ongoing: Boolean = false,
    val clearable: Boolean = true,
    val group: String? = null,
    val summary: Boolean = false,
    val showsCode: () -> Boolean = { false },
)

object NotificationHiding {
    const val MIN_HOLD_MS = 60_000L
    const val MAX_HOLD_MS = 24 * 60 * 60_000L
    const val RETURN_MS = 1_000L

    val ALWAYS_SHOWN = setOf(
        "call", "missed_call", "voicemail", "alarm", "reminder", "sys", "navigation", "location_sharing", "transport", "stopwatch",
    )

    fun hideable(n: PostedNotification, own: String): Boolean =
        n.pkg != own && !n.ongoing && n.clearable && n.category !in ALWAYS_SHOWN

    fun holdMs(pkg: String, policy: CompiledPolicy, now: Long, usage: DayUsage?): Long? {
        val block = policy.decide(pkg, now, usage) as? Verdict.Block ?: return null
        val left = block.until?.let { it - now } ?: MAX_HOLD_MS
        return if (left <= MIN_HOLD_MS) null else minOf(left, MAX_HOLD_MS)
    }

    fun holdFor(n: PostedNotification, own: String, policy: CompiledPolicy, now: Long, usage: DayUsage? = null): Long? {
        if (!hideable(n, own)) return null
        val ms = holdMs(n.pkg, policy, now, usage) ?: return null
        return if (n.showsCode()) null else ms
    }
}

interface HidingHost {
    val ownPackage: String
    fun now(): Long
    fun usage(): DayUsage? = null
    fun active(): List<PostedNotification>
    fun hold(key: String, ms: Long)
    fun scheduleSweep(atMs: Long)
    fun cancelSweep()
}

class HidingController(
    private val host: HidingHost,
    private val policy: () -> CompiledPolicy,
) {
    private class Held(val pkg: String, val until: Long)

    private val held = object : LinkedHashMap<String, Held>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Held>?): Boolean = size > MAX_TRACKED
    }
    private var sweepAt: Long? = null

    var enabled: Boolean = false
        private set

    val heldKeys: Set<String> get() = held.keys.toSet()

    fun setEnabled(on: Boolean) {
        if (on == enabled) return
        enabled = on
        if (on) {
            sweep()
            return
        }
        cancelSweep()
        held.keys.toList().forEach { host.hold(it, NotificationHiding.RETURN_MS) }
        held.clear()
    }

    fun onPosted(n: PostedNotification) {
        held.remove(n.key)
        if (!enabled || !NotificationHiding.hideable(n, host.ownPackage)) return
        val now = host.now()
        val p = policy()
        val usage = host.usage()
        if (NotificationHiding.holdMs(n.pkg, p, now, usage) == null) {
            p.nextChangeAt(n.pkg, now, usage)?.takeIf { it > now }?.let(::sweepNoLaterThan)
            return
        }
        val members = n.group?.let { group -> host.active().filter { it.group == group } }.orEmpty()
        evaluate(if (members.any { it.key == n.key }) members else members + n, p, now, usage)
    }

    fun sweep() {
        cancelSweep()
        if (!enabled) return
        val now = host.now()
        val p = policy()
        val usage = host.usage()
        revisit(p, now, usage)
        if (p.isEmpty) return
        evaluate(host.active(), p, now, usage)
    }

    private fun revisit(p: CompiledPolicy, now: Long, usage: DayUsage?) {
        val entries = held.entries.iterator()
        while (entries.hasNext()) {
            val entry = entries.next()
            val current = entry.value
            if (current.until <= now) {
                entries.remove()
                continue
            }
            val block = p.decide(current.pkg, now, usage) as? Verdict.Block
            if (block == null) {
                host.hold(entry.key, NotificationHiding.RETURN_MS)
                entries.remove()
                continue
            }
            val until = block.until ?: continue
            if (until + NotificationHiding.MIN_HOLD_MS < current.until) {
                val ms = maxOf(until - now, NotificationHiding.RETURN_MS)
                host.hold(entry.key, ms)
                entry.setValue(Held(current.pkg, now + ms))
            }
        }
    }

    private fun evaluate(notifications: List<PostedNotification>, p: CompiledPolicy, now: Long, usage: DayUsage?) {
        var next: Long? = null
        for ((group, members) in notifications.groupBy { it.group }) {
            val decided = members.map { it to NotificationHiding.holdFor(it, host.ownPackage, p, now, usage) }
            val summary = decided.firstOrNull { group != null && it.first.summary }
            val summaryMs = summary?.second
            if (summaryMs != null && decided.all { it.second != null }) {
                host.hold(summary.first.key, summaryMs)
                members.forEach { record(it, now + summaryMs) }
            } else {
                for ((n, ms) in decided) {
                    if (ms == null || (group != null && n.summary)) continue
                    host.hold(n.key, ms)
                    record(n, now + ms)
                }
            }
            for ((n, ms) in decided) {
                if (ms != null || !NotificationHiding.hideable(n, host.ownPackage)) continue
                val change = p.nextChangeAt(n.pkg, now, usage) ?: continue
                if (change > now) next = next?.let { minOf(it, change) } ?: change
            }
        }
        next?.let(::sweepNoLaterThan)
    }

    private fun record(n: PostedNotification, until: Long) {
        held.remove(n.key)
        held[n.key] = Held(n.pkg, until)
    }

    private fun sweepNoLaterThan(at: Long) {
        val current = sweepAt
        if (current != null && current <= at) return
        sweepAt = at
        host.scheduleSweep(at)
    }

    private fun cancelSweep() {
        sweepAt = null
        host.cancelSweep()
    }

    companion object {
        const val MAX_TRACKED = 500
    }
}
