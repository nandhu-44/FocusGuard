package com.focusguard.core.model

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WeeklyScheduleTest {
    private val ny = ZoneId.of("America/New_York")
    private fun m(h: Int, mi: Int = 0) = h * 60 + mi
    private fun range(a: Int, b: Int) = TimeRange(a, b)
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(LocalDateTime.of(y, mo, d, h, mi), ny).toInstant().toEpochMilli()

    private val evening = WeeklySchedule(ranges = listOf(range(m(18), m(19))))
    private val night = WeeklySchedule(ranges = listOf(range(m(22), m(1))))
    private val weekdayMorning = WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(range(m(9), m(10))))

    @Test fun insideAndOutsideARange() {
        assertTrue(evening.isActive(m(18), 3))
        assertTrue(evening.isActive(m(18, 59), 3))
        assertFalse(evening.isActive(m(19), 3))
        assertFalse(evening.isActive(m(17, 59), 3))
    }

    @Test fun crossingMidnight() {
        assertTrue(night.isActive(m(23), 2))
        assertTrue(night.isActive(m(0, 30), 3))
        assertFalse(night.isActive(m(1), 3))
        assertFalse(night.isActive(m(12), 3))
    }

    @Test fun morningPartOfAnOvernightRangeBelongsToThePreviousDay() {
        val fridayNight = WeeklySchedule(0b0010000, listOf(range(m(22), m(1))))
        assertTrue(fridayNight.isActive(m(23), 5))
        assertTrue(fridayNight.isActive(m(0, 30), 6))
        assertFalse(fridayNight.isActive(m(0, 30), 5))
        assertFalse(fridayNight.isActive(m(23), 6))
    }

    @Test fun dayMask() {
        assertTrue(weekdayMorning.isActive(m(9, 30), 1))
        assertFalse(weekdayMorning.isActive(m(9, 30), 6))
        assertFalse(WeeklySchedule(0, listOf(range(m(9), m(10)))).isActive(m(9, 30), 3))
    }

    @Test fun allDayRange() {
        assertTrue(WeeklySchedule(ranges = listOf(range(0, 0))).isActive(m(3), 2))
        assertFalse(WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(range(0, 0))).isActive(m(3), 6))
    }

    @Test fun severalRangesInOneDay() {
        val study = WeeklySchedule(ranges = listOf(range(m(9), m(12)), range(m(14), m(17))))
        assertTrue(study.isActive(m(10), 1))
        assertFalse(study.isActive(m(13), 1))
        assertTrue(study.isActive(m(16, 59), 1))
    }

    @Test fun nextChangeToStartAndEnd() {
        assertEquals(ms(2026, 5, 4, 18, 0), evening.nextChange(ms(2026, 5, 4, 12, 0), ny))
        assertEquals(ms(2026, 5, 4, 19, 0), evening.nextChange(ms(2026, 5, 4, 18, 30), ny))
        assertEquals(ms(2026, 5, 5, 18, 0), evening.nextChange(ms(2026, 5, 4, 19, 0), ny))
    }

    @Test fun nextChangeSkipsDaysOutsideTheMask() =
        assertEquals(ms(2026, 5, 11, 9, 0), weekdayMorning.nextChange(ms(2026, 5, 8, 10, 30), ny))

    @Test fun nextChangeForOvernightRange() {
        assertEquals(ms(2026, 5, 5, 1, 0), night.nextChange(ms(2026, 5, 4, 23, 0), ny))
        assertEquals(ms(2026, 5, 4, 22, 0), night.nextChange(ms(2026, 5, 4, 1, 0), ny))
    }

    @Test fun nextChangeForAllDayWeekdays() {
        val workdays = WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(range(0, 0)))
        assertEquals(ms(2026, 5, 9, 0, 0), workdays.nextChange(ms(2026, 5, 8, 12, 0), ny))
        assertEquals(ms(2026, 5, 11, 0, 0), workdays.nextChange(ms(2026, 5, 9, 12, 0), ny))
    }

    @Test fun nextChangeAcrossSpringForward() =
        assertEquals(ms(2026, 3, 8, 18, 0), evening.nextChange(ms(2026, 3, 7, 19, 30), ny))

    @Test fun neverChanges() {
        assertNull(WeeklySchedule(ranges = listOf(range(0, 0))).nextChange(ms(2026, 5, 4, 12, 0), ny))
        assertNull(WeeklySchedule(0, listOf(range(m(9), m(10)))).nextChange(ms(2026, 5, 4, 12, 0), ny))
        assertNull(WeeklySchedule(ranges = emptyList()).nextChange(ms(2026, 5, 4, 12, 0), ny))
    }

    @Test fun weeklyMinutes() {
        assertEquals(7 * 60, evening.weeklyMinutes())
        assertEquals(5 * 60, weekdayMorning.weeklyMinutes())
        assertEquals(7 * 180, night.weeklyMinutes())
        assertEquals(7 * 1440, WeeklySchedule(ranges = listOf(range(0, 0), range(m(1), m(2)))).weeklyMinutes())
    }

    @Test fun toggleAndPreviousDay() {
        assertEquals(0b0000101, WeeklySchedule.toggleDay(0b0000001, 3))
        assertEquals(7, WeeklySchedule.previousDay(1))
        assertEquals(3, WeeklySchedule.previousDay(4))
    }

    @Test fun rejectsInvalidMinutes() {
        assertFailsWith<IllegalArgumentException> { TimeRange(-1, 10) }
        assertFailsWith<IllegalArgumentException> { TimeRange(10, 1440) }
    }
}
