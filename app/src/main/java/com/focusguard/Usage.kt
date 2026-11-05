package com.focusguard

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.time.LocalDate
import java.time.ZoneId

object Usage {
    fun hasAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Foreground time today per package, biggest first. Empty without usage access. */
    fun today(ctx: Context): List<Pair<String, Long>> {
        if (!hasAccess(ctx)) return emptyList()
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val m = ctx.getSystemService(UsageStatsManager::class.java)
            .queryAndAggregateUsageStats(start, System.currentTimeMillis())
        return m.filter { it.key != ctx.packageName && it.value.totalTimeInForeground > 60_000 }
            .map { it.key to it.value.totalTimeInForeground }
            .sortedByDescending { it.second }
    }

    /** Foreground milliseconds today for one package (0 without usage access). */
    fun msToday(ctx: Context, pkg: String): Long {
        if (!hasAccess(ctx)) return 0
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val m = ctx.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(start, System.currentTimeMillis())
        return m[pkg]?.totalTimeInForeground ?: 0L
    }

    /** Screen minutes on a given epoch day, from system usage stats (0 if the system forgot it). */
    fun minutesForDay(ctx: Context, day: Long): Int {
        val zone = ZoneId.systemDefault()
        val start = LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = minOf(LocalDate.ofEpochDay(day + 1).atStartOfDay(zone).toInstant().toEpochMilli(), System.currentTimeMillis())
        if (end <= start) return 0
        val m = ctx.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(start, end)
        return (m.filter { it.key != ctx.packageName }.values.sumOf { it.totalTimeInForeground } / 60_000).toInt()
    }

    /** Save today's total, and fill any of the last 7 days we have never recorded. */
    fun snapshot(ctx: Context, store: Store) {
        if (!hasAccess(ctx)) return
        val today = Schedule.epochDay(System.currentTimeMillis(), ZoneId.systemDefault())
        val known = store.screenMinutes
        for (d in today - 6..today) {
            if (d == today || d !in known) {
                val m = minutesForDay(ctx, d)
                if (d == today || m > 0) store.saveScreenMinutes(d, m)
            }
        }
    }

    fun totalMinutes(list: List<Pair<String, Long>>): Int = (list.sumOf { it.second } / 60_000).toInt()
}
