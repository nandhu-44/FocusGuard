package com.focusguard

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Per-app daily time limits. */
object Limits {
    const val WARN_MS = 5 * 60_000L

    /** Packages whose used time today has reached their limit (minutes). */
    fun overLimit(usedMs: Map<String, Long>, limitsMin: Map<String, Int>): Set<String> =
        limitsMin.filter { (pkg, min) -> (usedMs[pkg] ?: 0L) >= min * 60_000L }.keys

    fun remainingMs(usedMs: Long, limitMin: Int): Long = (limitMin * 60_000L - usedMs).coerceAtLeast(0)

    /** True once, when 5 minutes or less (but not zero) remain. */
    fun warnDue(remainingMs: Long, alreadyWarned: Boolean): Boolean =
        !alreadyWarned && remainingMs in 1..WARN_MS

    /**
     * Splits the interval [fromMs, toMs) at local midnights so each day gets its own share.
     * Returns (epochDay, milliseconds) pairs, oldest first.
     */
    fun splitByDay(fromMs: Long, toMs: Long, zone: ZoneId): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var cur = fromMs
        while (cur < toMs) {
            val date = Instant.ofEpochMilli(cur).atZone(zone).toLocalDate()
            val nextMidnight = ZonedDateTime.of(date.plusDays(1), java.time.LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli()
            val end = minOf(toMs, nextMidnight)
            out += date.toEpochDay() to (end - cur)
            cur = end
        }
        return out
    }

    fun clampLimit(min: Int) = min.coerceIn(5, 600)

    /** Raising or removing a limit loosens protection and so needs friction; lowering doesn't. */
    fun isLoosening(oldMin: Int?, newMin: Int?): Boolean = oldMin != null && (newMin == null || newMin > oldMin)
}
