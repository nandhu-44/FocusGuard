package com.focusguard.core.model

import com.focusguard.core.time.DayMath
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScheduleDstCrossCheckTest {
    private val minute = 60_000L
    private val zones = listOf("America/New_York", "Europe/London", "Australia/Lord_Howe", "Asia/Kolkata").map(ZoneId::of)

    private val schedules = listOf(
        WeeklySchedule(ranges = listOf(TimeRange(150, 240))),
        WeeklySchedule(ranges = listOf(TimeRange(60, 150))),
        WeeklySchedule(ranges = listOf(TimeRange(90, 150))),
        WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(TimeRange(1320, 420))),
        WeeklySchedule(0b1000001, listOf(TimeRange(0, 0))),
        WeeklySchedule(ranges = listOf(TimeRange(540, 720), TimeRange(600, 780), TimeRange(1410, 30))),
    )

    private fun bruteForceNextChange(s: WeeklySchedule, afterMs: Long, zone: ZoneId): Long? {
        val current = s.isActiveAt(afterMs, zone)
        var t = (afterMs / minute + 1) * minute
        val end = afterMs + 10 * DayMath.MINUTES_PER_DAY * minute
        while (t < end) {
            if (s.isActiveAt(t, zone) != current) return t
            t += minute
        }
        return null
    }

    private fun instantsAroundTransitions(zone: ZoneId): List<Long> {
        val starts = listOf(LocalDateTime.of(2026, 3, 5, 0, 0), LocalDateTime.of(2026, 10, 1, 0, 0), LocalDateTime.of(2026, 10, 30, 0, 0))
        return starts.flatMap { start ->
            val base = start.toInstant(ZoneOffset.UTC).toEpochMilli()
            (0 until 6 * 24 step 1).map { h -> base + h * 60 * minute + (h % 7) * 13 * minute }
        }
    }

    @Test fun nextChangeMatchesAMinuteByMinuteScanAcrossDstWeeks() {
        for (zone in zones) for (s in schedules) for (t in instantsAroundTransitions(zone)) {
            assertEquals(bruteForceNextChange(s, t, zone), s.nextChange(t, zone), "zone=$zone schedule=$s at=$t")
        }
    }

    @Test fun weekBitsAgreeWithIsActiveForEveryMinute() {
        for (s in schedules) {
            val bits = s.weekBits()
            for (dow in 1..7) for (m in 0 until DayMath.MINUTES_PER_DAY) {
                assertEquals(s.isActive(m, dow), bits.get((dow - 1) * DayMath.MINUTES_PER_DAY + m), "schedule=$s dow=$dow minute=$m")
            }
        }
    }

    @Test fun coversDetectsShiftedWindowsAsLoosening() {
        val evening = WeeklySchedule(ranges = listOf(TimeRange(1080, 1320)))
        val night = WeeklySchedule(ranges = listOf(TimeRange(120, 360)))
        val longerEvening = WeeklySchedule(ranges = listOf(TimeRange(1020, 1380)))
        assertFalse(night.covers(evening))
        assertEquals(evening.weeklyMinutes(), night.weeklyMinutes())
        assertTrue(longerEvening.covers(evening))
        assertFalse(evening.covers(longerEvening))
        assertTrue(evening.covers(evening))
        assertTrue(evening.covers(WeeklySchedule(0, listOf(TimeRange(0, 0)))))
    }

    @Test fun nextOccurrenceInTheSpringGapIsTheTransitionAndFiresOncePerDayInTheFallOverlap() {
        val ny = ZoneId.of("America/New_York")
        fun edt(d: Int, mo: Int, h: Int, mi: Int) = LocalDateTime.of(2026, mo, d, h, mi).toInstant(ZoneOffset.ofHours(-4)).toEpochMilli()
        fun est(d: Int, mo: Int, h: Int, mi: Int) = LocalDateTime.of(2026, mo, d, h, mi).toInstant(ZoneOffset.ofHours(-5)).toEpochMilli()
        assertEquals(edt(8, 3, 3, 0), DayMath.nextOccurrence(est(8, 3, 1, 0), 150, ny))
        assertEquals(edt(1, 11, 1, 30), DayMath.nextOccurrence(edt(1, 11, 0, 30), 90, ny))
        assertEquals(est(2, 11, 1, 30), DayMath.nextOccurrence(edt(1, 11, 1, 45), 90, ny))
        assertEquals(listOf(edt(1, 11, 1, 30), est(1, 11, 1, 30)), DayMath.atAll(DayMath.epochDay(edt(1, 11, 12, 0), ny), 90, ny))
    }
}
