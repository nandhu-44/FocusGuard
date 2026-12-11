package com.focusguard.core.model

import com.focusguard.core.time.DayMath
import java.time.ZoneId

interface Timing {
    fun isActiveAt(epochMs: Long, zone: ZoneId): Boolean
    fun nextChange(afterMs: Long, zone: ZoneId): Long?
}

data object AlwaysOn : Timing {
    override fun isActiveAt(epochMs: Long, zone: ZoneId): Boolean = true
    override fun nextChange(afterMs: Long, zone: ZoneId): Long? = null
}

data class OnSchedule(val schedule: WeeklySchedule) : Timing {
    override fun isActiveAt(epochMs: Long, zone: ZoneId): Boolean = schedule.isActiveAt(epochMs, zone)
    override fun nextChange(afterMs: Long, zone: ZoneId): Long? = schedule.nextChange(afterMs, zone)
}

data class OffSchedule(val schedule: WeeklySchedule) : Timing {
    override fun isActiveAt(epochMs: Long, zone: ZoneId): Boolean = !schedule.isActiveAt(epochMs, zone)
    override fun nextChange(afterMs: Long, zone: ZoneId): Long? = schedule.nextChange(afterMs, zone)
}

data class Window(val start: Long, val end: Long) : Timing {
    override fun isActiveAt(epochMs: Long, zone: ZoneId): Boolean = epochMs in start until end
    override fun nextChange(afterMs: Long, zone: ZoneId): Long? = when {
        afterMs < start -> start
        afterMs < end -> end
        else -> null
    }

    companion object {
        fun day(epochDay: Long, zone: ZoneId): Window =
            Window(DayMath.startOfDay(epochDay, zone), DayMath.startOfDay(epochDay + 1, zone))
    }
}

data class AnyOf(val parts: List<Timing>) : Timing {
    override fun isActiveAt(epochMs: Long, zone: ZoneId): Boolean = parts.any { it.isActiveAt(epochMs, zone) }

    override fun nextChange(afterMs: Long, zone: ZoneId): Long? {
        val current = isActiveAt(afterMs, zone)
        var t = afterMs
        repeat(Timings.MAX_STEPS) {
            val next = parts.mapNotNull { it.nextChange(t, zone) }.minOrNull() ?: return null
            if (isActiveAt(next, zone) != current) return next
            t = next
        }
        return null
    }
}

data class Except(val base: Timing, val hole: Timing) : Timing {
    override fun isActiveAt(epochMs: Long, zone: ZoneId): Boolean = base.isActiveAt(epochMs, zone) && !hole.isActiveAt(epochMs, zone)

    override fun nextChange(afterMs: Long, zone: ZoneId): Long? {
        val current = isActiveAt(afterMs, zone)
        var t = afterMs
        repeat(Timings.MAX_STEPS) {
            val next = listOfNotNull(base.nextChange(t, zone), hole.nextChange(t, zone)).minOrNull() ?: return null
            if (isActiveAt(next, zone) != current) return next
            t = next
        }
        return null
    }
}

object Timings {
    const val MAX_STEPS = 64
    private const val HORIZON_MS = 8L * 24 * 60 * 60 * 1000

    fun activeUntil(timings: Collection<Timing>, now: Long, zone: ZoneId): Long? {
        var t = now
        repeat(MAX_STEPS) {
            val active = timings.filter { it.isActiveAt(t, zone) }
            if (active.isEmpty()) return t
            if (t - now > HORIZON_MS) return null
            t = active.maxOf { it.nextChange(t, zone) ?: return null }
        }
        return null
    }

    fun nextChange(timings: Collection<Timing>, afterMs: Long, zone: ZoneId): Long? =
        timings.mapNotNull { it.nextChange(afterMs, zone) }.minOrNull()
}
