package com.focusguard.core.policy

import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LimitProgressTest {
    private val apps = setOf("com.a", "com.b")
    private val usage = DayUsage(day = 20_000, ms = mapOf("com.a" to 12 * 60_000L, "com.b" to 12 * 60_000L, "com.c" to 99 * 60_000L), opens = mapOf("com.a" to 2, "com.c" to 9))

    @Test fun timeAndOpensAddUpAcrossTheListsAppsOnly() {
        val p = LimitProgress.of(DailyLimit(minutes = 30, opens = 5), apps, usage)
        assertEquals(24 * 60_000L, p.usedMs)
        assertEquals(0.8f, p.timeFraction)
        assertEquals(2, p.opens)
        assertEquals(0.4f, p.opensFraction)
        assertTrue(p.nearlyUsedUp)
        assertFalse(p.usedUp)
    }

    @Test fun reachingEitherLimitIsUsedUpAndBarsStopAtFull() {
        val p = LimitProgress.of(DailyLimit(minutes = 20, opens = 2), apps, usage)
        assertTrue(p.timeUsedUp)
        assertTrue(p.opensUsedUp)
        assertTrue(p.usedUp)
        assertFalse(p.nearlyUsedUp)
        assertEquals(1f, p.timeFraction)
    }

    @Test fun hoursOnlyLimitsHaveNoBars() {
        val p = LimitProgress.of(DailyLimit(hours = WeeklySchedule(ranges = listOf(TimeRange(18 * 60, 20 * 60)))), apps, usage)
        assertFalse(p.hasBars)
        assertNull(p.timeFraction)
        assertNull(p.opensFraction)
        assertFalse(p.usedUp)
    }

    @Test fun noUsageYetIsAnEmptyBar() {
        val p = LimitProgress.of(DailyLimit(minutes = 30), apps, null)
        assertEquals(0f, p.timeFraction)
        assertFalse(p.nearlyUsedUp)
    }
}
