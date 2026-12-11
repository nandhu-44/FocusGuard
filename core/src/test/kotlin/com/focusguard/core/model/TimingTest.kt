package com.focusguard.core.model

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimingTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(LocalDateTime.of(2026, 12, day, h, m), zone).toInstant().toEpochMilli()
    private val evenings = WeeklySchedule(ranges = listOf(TimeRange(18 * 60, 21 * 60)))

    @Test fun windowsAreHalfOpen() {
        val w = Window(at(7, 10), at(7, 11))
        assertFalse(w.isActiveAt(at(7, 9, 59), zone))
        assertTrue(w.isActiveAt(at(7, 10), zone))
        assertFalse(w.isActiveAt(at(7, 11), zone))
        assertEquals(at(7, 10), w.nextChange(at(7, 9), zone))
        assertEquals(at(7, 11), w.nextChange(at(7, 10, 30), zone))
        assertNull(w.nextChange(at(7, 11), zone))
        assertEquals(Window(at(7, 0), at(8, 0)), Window.day(java.time.LocalDate.of(2026, 12, 7).toEpochDay(), zone))
    }

    @Test fun offScheduleIsTheInverseWithTheSameEdges() {
        val off = OffSchedule(evenings)
        assertTrue(off.isActiveAt(at(7, 12), zone))
        assertFalse(off.isActiveAt(at(7, 19), zone))
        assertEquals(at(7, 18), off.nextChange(at(7, 12), zone))
        assertEquals(at(7, 21), off.nextChange(at(7, 19), zone))
        assertTrue(OffSchedule(WeeklySchedule(ranges = emptyList())).isActiveAt(at(7, 12), zone))
        assertNull(OffSchedule(WeeklySchedule(ranges = emptyList())).nextChange(at(7, 12), zone))
    }

    @Test fun anyOfSkipsEdgesThatDoNotFlipIt() {
        val spentToday = Window.day(java.time.LocalDate.of(2026, 12, 7).toEpochDay(), zone)
        val limit = AnyOf(listOf(OffSchedule(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 21 * 60)))), spentToday))
        assertTrue(limit.isActiveAt(at(7, 15), zone))
        assertEquals(at(8, 9), limit.nextChange(at(7, 15), zone))
        assertTrue(limit.isActiveAt(at(8, 3), zone))
        assertFalse(limit.isActiveAt(at(8, 10), zone))
        assertEquals(at(8, 21), limit.nextChange(at(8, 10), zone))
        assertNull(AnyOf(emptyList()).nextChange(at(7, 10), zone))
        assertFalse(AnyOf(emptyList()).isActiveAt(at(7, 10), zone))
    }

    @Test fun activeUntilChainsAcrossDifferentKindsOfTiming() {
        val session = Window(at(7, 17), at(7, 18, 30))
        assertEquals(at(7, 21), Timings.activeUntil(listOf(session, OnSchedule(evenings)), at(7, 17, 30), zone))
        assertEquals(at(7, 18, 30), Timings.activeUntil(listOf(session), at(7, 17, 30), zone))
        assertNull(Timings.activeUntil(listOf(session, AlwaysOn), at(7, 17, 30), zone))
        assertEquals(at(7, 12), Timings.activeUntil(listOf(session), at(7, 12), zone))
        assertEquals(at(7, 17), Timings.nextChange(listOf(session, OnSchedule(evenings)), at(7, 12), zone))
        assertNull(Timings.nextChange(listOf(AlwaysOn), at(7, 12), zone))
    }
}
