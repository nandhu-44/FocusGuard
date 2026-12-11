package com.focusguard.core

import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.net.DomainMatcher
import com.focusguard.core.net.Hosts
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AuditReproTest {
    private val ny = ZoneId.of("America/New_York")
    private fun edt(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).toInstant(ZoneOffset.ofHours(-4)).toEpochMilli()
    private fun est(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).toInstant(ZoneOffset.ofHours(-5)).toEpochMilli()
    private fun every(a: Int, b: Int) = WeeklySchedule(ranges = listOf(TimeRange(a, b)))

    @Test fun wwwOfATldIsNotStripped() {
        assertEquals("www.com", Hosts.normalize("www.com"))
        assertEquals("www.org", Hosts.normalize("https://www.org/x"))
    }

    @Test fun multipleTrailingDotsAreRejected() = assertNull(Hosts.extract("example.com.."))

    @Test fun springForwardRangeStartsAtTheTransition() =
        assertEquals(edt(2026, 3, 8, 3, 0), every(150, 240).nextChange(est(2026, 3, 8, 1, 55), ny))

    @Test fun springForwardRangeEndsAtTheTransition() =
        assertEquals(edt(2026, 3, 8, 3, 0), every(60, 150).nextChange(est(2026, 3, 8, 1, 30), ny))

    @Test fun fallBackRangeTurnsOffAtTheRepeatedHour() =
        assertEquals(est(2026, 11, 1, 1, 0), every(90, 150).nextChange(edt(2026, 11, 1, 1, 45), ny))

    @Test fun fallBackRangeTurnsBackOnInTheRepeatedHour() =
        assertEquals(est(2026, 11, 1, 1, 30), every(90, 150).nextChange(est(2026, 11, 1, 1, 15), ny))

    @Test fun overlappingRangesAreNotDoubleCounted() {
        assertEquals(1680, WeeklySchedule(ranges = listOf(TimeRange(540, 720), TimeRange(600, 780))).weeklyMinutes())
        assertEquals(4200, WeeklySchedule(ranges = listOf(TimeRange(1200, 240), TimeRange(1320, 360))).weeklyMinutes())
    }

    @Test fun unicodeAndPunycodeMatchEachOther() {
        assertEquals("de", DomainMatcher(mapOf("xn--bcher-kva.de" to "de")).match("bücher.de"))
        assertEquals("de", DomainMatcher(mapOf("bücher.de" to "de")).match("xn--bcher-kva.de"))
    }

    @Test fun blankRulesNeverMatch() {
        val m = DomainMatcher(mapOf("" to "blank", "." to "dot", "reddit.com" to "r"))
        assertNull(m.match("com"))
        assertEquals("r", m.match("reddit.com"))
    }
}
