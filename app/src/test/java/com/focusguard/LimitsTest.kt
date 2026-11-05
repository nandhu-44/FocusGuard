package com.focusguard

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LimitsTest {
    private val min = 60_000L
    private val ny = ZoneId.of("America/New_York")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(LocalDateTime.of(y, mo, d, h, mi), ny).toInstant().toEpochMilli()

    @Test fun overLimitOnlyAtOrAbove() {
        val used = mapOf("a" to 29 * min, "b" to 30 * min, "c" to 90 * min)
        assertEquals(setOf("b", "c"), Limits.overLimit(used, mapOf("a" to 30, "b" to 30, "c" to 60, "d" to 10)))
    }
    @Test fun noUsageIsNotOver() = assertEquals(emptySet(), Limits.overLimit(emptyMap(), mapOf("a" to 5)))
    @Test fun remainingNeverNegative() {
        assertEquals(10 * min, Limits.remainingMs(20 * min, 30)); assertEquals(0, Limits.remainingMs(99 * min, 30))
    }
    @Test fun warnOnceInLastFiveMinutes() {
        assertTrue(Limits.warnDue(5 * min, false)); assertTrue(Limits.warnDue(1, false))
        assertFalse(Limits.warnDue(5 * min + 1, false)); assertFalse(Limits.warnDue(0, false)); assertFalse(Limits.warnDue(3 * min, true))
    }
    @Test fun looseningNeedsFriction() {
        assertTrue(Limits.isLoosening(30, 45)); assertTrue(Limits.isLoosening(30, null))
        assertFalse(Limits.isLoosening(30, 15)); assertFalse(Limits.isLoosening(null, 30)); assertFalse(Limits.isLoosening(30, 30))
    }
    @Test fun clamp() { assertEquals(5, Limits.clampLimit(0)); assertEquals(600, Limits.clampLimit(9999)) }

    @Test fun splitWithinOneDay() {
        val r = Limits.splitByDay(ms(2026, 5, 1, 10, 0), ms(2026, 5, 1, 10, 25), ny)
        assertEquals(1, r.size); assertEquals(25 * min, r[0].second)
    }
    @Test fun splitAcrossMidnight() {
        val r = Limits.splitByDay(ms(2026, 5, 1, 23, 50), ms(2026, 5, 2, 0, 20), ny)
        assertEquals(listOf(10 * min, 20 * min), r.map { it.second })
        assertEquals(r[0].first + 1, r[1].first)
    }
    @Test fun splitEmptyInterval() = assertTrue(Limits.splitByDay(100, 100, ny).isEmpty())
    @Test fun splitAcrossDstDayLength() { // clocks go forward on 2026-03-08: that day is 23h long
        val r = Limits.splitByDay(ms(2026, 3, 8, 0, 0), ms(2026, 3, 9, 0, 0), ny)
        assertEquals(1, r.size); assertEquals(23 * 60 * min, r[0].second)
    }

    @Test fun policyLimitReached() {
        val s = GuardState(emptySet(), false, emptySet(), false, overLimit = setOf("insta"))
        val ess = setOf("launcher")
        assertEquals(Verdict.LIMIT_REACHED, Policy.decide("insta", s, ess))
        assertEquals(Verdict.ALLOW, Policy.decide("maps", s, ess))
        assertEquals(Verdict.ALLOW, Policy.decide("launcher", s.copy(overLimit = setOf("launcher")), ess))
        // a fully blocked app reports GO_HOME even if it is also over limit
        assertEquals(Verdict.GO_HOME, Policy.decide("insta", s.copy(blocked = setOf("insta")), ess))
    }
}
