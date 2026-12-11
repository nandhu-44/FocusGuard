package com.focusguard.core.time

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DayMathTest {
    private val ny = ZoneId.of("America/New_York")
    private val minute = 60_000L

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(LocalDateTime.of(y, mo, d, h, mi), ny).toInstant().toEpochMilli()

    @Test fun splitWithinOneDay() {
        val r = DayMath.splitByDay(ms(2026, 5, 1, 10, 0), ms(2026, 5, 1, 10, 25), ny)
        assertEquals(listOf(25 * minute), r.map { it.second })
    }

    @Test fun splitAcrossMidnight() {
        val r = DayMath.splitByDay(ms(2026, 5, 1, 23, 50), ms(2026, 5, 2, 0, 20), ny)
        assertEquals(listOf(10 * minute, 20 * minute), r.map { it.second })
        assertEquals(r[0].first + 1, r[1].first)
    }

    @Test fun splitEmptyAndReversedIntervals() {
        assertTrue(DayMath.splitByDay(100, 100, ny).isEmpty())
        assertTrue(DayMath.splitByDay(200, 100, ny).isEmpty())
    }

    @Test fun springForwardDayIs23Hours() {
        val r = DayMath.splitByDay(ms(2026, 3, 8, 0, 0), ms(2026, 3, 9, 0, 0), ny)
        assertEquals(listOf(23 * 60 * minute), r.map { it.second })
    }

    @Test fun fallBackDayIs25Hours() {
        val r = DayMath.splitByDay(ms(2026, 11, 1, 0, 0), ms(2026, 11, 2, 0, 0), ny)
        assertEquals(listOf(25 * 60 * minute), r.map { it.second })
    }

    @Test fun nextOccurrenceLaterToday() =
        assertEquals(ms(2026, 5, 1, 21, 0), DayMath.nextOccurrence(ms(2026, 5, 1, 9, 0), 21 * 60, ny))

    @Test fun nextOccurrenceRollsToTomorrow() =
        assertEquals(ms(2026, 5, 2, 21, 0), DayMath.nextOccurrence(ms(2026, 5, 1, 22, 0), 21 * 60, ny))

    @Test fun nextOccurrenceExactlyNowIsTomorrow() =
        assertEquals(ms(2026, 5, 2, 21, 0), DayMath.nextOccurrence(ms(2026, 5, 1, 21, 0), 21 * 60, ny))

    @Test fun nextOccurrenceKeepsLocalTimeAcrossDst() =
        assertEquals(ms(2026, 3, 8, 21, 0), DayMath.nextOccurrence(ms(2026, 3, 7, 22, 0), 21 * 60, ny))

    @Test fun minuteAndDayOfWeek() {
        val t = ms(2026, 5, 1, 13, 45)
        assertEquals(13 * 60 + 45, DayMath.minuteOfDay(t, ny))
        assertEquals(5, DayMath.dayOfWeek(t, ny))
    }

    @Test fun startOfDayRoundTrip() {
        val day = DayMath.epochDay(ms(2026, 5, 1, 13, 45), ny)
        assertEquals(ms(2026, 5, 1, 0, 0), DayMath.startOfDay(day, ny))
    }
}
