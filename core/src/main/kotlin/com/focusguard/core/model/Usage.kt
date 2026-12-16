package com.focusguard.core.model

import com.focusguard.core.time.DayMath
import kotlinx.serialization.Serializable
import java.time.ZoneId

@Serializable
data class DayUsage(
    val day: Long,
    val ms: Map<String, Long> = emptyMap(),
    val opens: Map<String, Int> = emptyMap(),
    val blocks: Int = 0,
    val focusMs: Long = 0,
    val blockedApps: Map<String, Int> = emptyMap(),
) {
    val screenMs: Long get() = ms.values.sum()
    val totalOpens: Int get() = opens.values.sum()
    val isEmpty: Boolean get() = ms.isEmpty() && opens.isEmpty() && blocks == 0 && focusMs == 0L

    fun usedMs(packages: Collection<String>): Long = packages.sumOf { ms[it] ?: 0L }

    fun opensOf(packages: Collection<String>): Int = packages.sumOf { opens[it] ?: 0 }

    fun addTime(pkg: String, deltaMs: Long): DayUsage =
        if (deltaMs <= 0) this else copy(ms = ms + (pkg to (ms[pkg] ?: 0L) + deltaMs))

    fun addOpen(pkg: String): DayUsage = copy(opens = opens + (pkg to (opens[pkg] ?: 0) + 1))

    fun addBlock(pkg: String? = null): DayUsage = copy(
        blocks = blocks + 1,
        blockedApps = if (pkg == null) blockedApps else blockedApps + (pkg to (blockedApps[pkg] ?: 0) + 1),
    )

    fun blocksOf(pkg: String): Int = blockedApps[pkg] ?: 0

    fun addFocus(deltaMs: Long): DayUsage = if (deltaMs <= 0) this else copy(focusMs = focusMs + deltaMs)

    fun merge(other: DayUsage): DayUsage = DayUsage(
        day = day,
        ms = (ms.keys + other.ms.keys).associateWith { (ms[it] ?: 0L) + (other.ms[it] ?: 0L) },
        opens = (opens.keys + other.opens.keys).associateWith { (opens[it] ?: 0) + (other.opens[it] ?: 0) },
        blocks = blocks + other.blocks,
        focusMs = focusMs + other.focusMs,
        blockedApps = (blockedApps.keys + other.blockedApps.keys).associateWith { (blockedApps[it] ?: 0) + (other.blockedApps[it] ?: 0) },
    )
}

@Serializable
data class UsageHistory(
    val schemaVersion: Int = CURRENT_SCHEMA,
    val days: Map<Long, DayUsage> = emptyMap(),
    val blocksByDay: Map<Long, Int> = emptyMap(),
) {
    fun normalized(): UsageHistory {
        if (blocksByDay.isEmpty() && schemaVersion == CURRENT_SCHEMA) return this
        val merged = days.toMutableMap()
        blocksByDay.forEach { (day, count) -> merged[day] = (merged[day] ?: DayUsage(day)).copy(blocks = (merged[day]?.blocks ?: 0) + count) }
        return UsageHistory(CURRENT_SCHEMA, merged, emptyMap())
    }

    fun day(day: Long): DayUsage = days[day] ?: DayUsage(day)

    fun with(usage: DayUsage): UsageHistory = copy(days = days + (usage.day to usage))

    fun without(day: Long): UsageHistory = if (day in days) copy(days = days - day) else this

    fun pruned(today: Long): UsageHistory {
        val keep = days.filterKeys { it > today - KEEP_DAYS && it <= today + KEEP_DAYS }
        return if (keep.size == days.size) this else copy(days = keep)
    }

    companion object {
        const val CURRENT_SCHEMA = 2
        const val KEEP_DAYS = 90
    }
}

data class UsageState(val today: DayUsage, val history: UsageHistory = UsageHistory()) {

    fun day(day: Long): DayUsage = if (day == today.day) today else history.day(day)

    fun lastDays(endDay: Long, count: Int): List<DayUsage> = ((endDay - count + 1)..endDay).map(::day)

    fun rollTo(day: Long): UsageState {
        if (day == today.day) return this
        val archived = if (today.isEmpty) history else history.with(history.days[today.day]?.merge(today) ?: today)
        return UsageState(archived.day(day), archived.without(day).pruned(day))
    }

    fun addTime(pkg: String, fromMs: Long, toMs: Long, zone: ZoneId): UsageState =
        DayMath.splitByDay(fromMs, toMs, zone).fold(this) { state, (day, ms) -> state.onDay(day) { it.addTime(pkg, ms) } }

    fun addFocus(fromMs: Long, toMs: Long, zone: ZoneId): UsageState =
        DayMath.splitByDay(fromMs, toMs, zone).fold(this) { state, (day, ms) -> state.onDay(day) { it.addFocus(ms) } }

    fun addOpen(pkg: String, atMs: Long, zone: ZoneId): UsageState = onDay(DayMath.epochDay(atMs, zone)) { it.addOpen(pkg) }

    fun addBlock(atMs: Long, zone: ZoneId, pkg: String? = null): UsageState = onDay(DayMath.epochDay(atMs, zone)) { it.addBlock(pkg) }

    private fun onDay(day: Long, change: (DayUsage) -> DayUsage): UsageState = when {
        day == today.day -> copy(today = change(today))
        day > today.day -> rollTo(day).let { it.copy(today = change(it.today)) }
        else -> copy(history = history.with(change(history.day(day))))
    }
}
