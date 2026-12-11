package com.focusguard.core.model

import com.focusguard.core.time.DayMath
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.util.BitSet

@Serializable
data class TimeRange(val startMinute: Int, val endMinute: Int) {
    init {
        require(startMinute in 0 until DayMath.MINUTES_PER_DAY) { "startMinute out of range: $startMinute" }
        require(endMinute in 0 until DayMath.MINUTES_PER_DAY) { "endMinute out of range: $endMinute" }
    }

    val isAllDay: Boolean get() = startMinute == endMinute
    val crossesMidnight: Boolean get() = endMinute < startMinute

    val lengthMinutes: Int
        get() = when {
            isAllDay -> DayMath.MINUTES_PER_DAY
            crossesMidnight -> DayMath.MINUTES_PER_DAY - startMinute + endMinute
            else -> endMinute - startMinute
        }
}

@Serializable
data class WeeklySchedule(val days: Int = ALL_DAYS, val ranges: List<TimeRange>) {

    fun hasDay(dayOfWeek: Int): Boolean = days and (1 shl (dayOfWeek - 1)) != 0

    fun isActive(minuteOfDay: Int, dayOfWeek: Int): Boolean = ranges.any { r ->
        when {
            r.isAllDay -> hasDay(dayOfWeek)
            r.crossesMidnight ->
                (hasDay(dayOfWeek) && minuteOfDay >= r.startMinute) ||
                    (hasDay(previousDay(dayOfWeek)) && minuteOfDay < r.endMinute)
            else -> hasDay(dayOfWeek) && minuteOfDay >= r.startMinute && minuteOfDay < r.endMinute
        }
    }

    fun isActiveAt(epochMs: Long, zone: ZoneId): Boolean =
        isActive(DayMath.minuteOfDay(epochMs, zone), DayMath.dayOfWeek(epochMs, zone))

    fun nextChange(afterMs: Long, zone: ZoneId): Long? {
        if (days and ALL_DAYS == 0 || ranges.isEmpty()) return null
        val current = isActiveAt(afterMs, zone)
        val today = DayMath.epochDay(afterMs, zone)
        val candidates = sortedSetOf<Long>()
        for (offset in -1..HORIZON_DAYS) {
            val day = today + offset
            candidates += DayMath.startOfDay(day, zone)
            for (r in ranges) {
                if (r.isAllDay) continue
                candidates += DayMath.atAll(day, r.startMinute, zone)
                candidates += DayMath.atAll(day, r.endMinute, zone)
            }
        }
        candidates += DayMath.transitionsBetween(afterMs, DayMath.startOfDay(today + HORIZON_DAYS + 1, zone), zone)
        return candidates.firstOrNull { it > afterMs && isActiveAt(it, zone) != current }
    }

    fun weekBits(): BitSet {
        val bits = BitSet(WEEK_MINUTES)
        for (dow in 1..7) {
            if (!hasDay(dow)) continue
            val base = (dow - 1) * DayMath.MINUTES_PER_DAY
            val nextBase = (dow % 7) * DayMath.MINUTES_PER_DAY
            for (r in ranges) {
                when {
                    r.isAllDay -> bits.set(base, base + DayMath.MINUTES_PER_DAY)
                    r.crossesMidnight -> {
                        bits.set(base + r.startMinute, base + DayMath.MINUTES_PER_DAY)
                        bits.set(nextBase, nextBase + r.endMinute)
                    }
                    else -> bits.set(base + r.startMinute, base + r.endMinute)
                }
            }
        }
        return bits
    }

    fun weeklyMinutes(): Int = weekBits().cardinality()

    fun covers(other: WeeklySchedule): Boolean {
        val missing = other.weekBits()
        missing.andNot(weekBits())
        return missing.isEmpty
    }

    companion object {
        const val ALL_DAYS = 0x7F
        const val WEEKDAYS = 0x1F
        const val WEEKENDS = 0x60
        const val WEEK_MINUTES = 7 * DayMath.MINUTES_PER_DAY
        private const val HORIZON_DAYS = 8

        fun previousDay(dayOfWeek: Int): Int = if (dayOfWeek == 1) 7 else dayOfWeek - 1

        fun toggleDay(mask: Int, dayOfWeek: Int): Int = mask xor (1 shl (dayOfWeek - 1))
    }
}
