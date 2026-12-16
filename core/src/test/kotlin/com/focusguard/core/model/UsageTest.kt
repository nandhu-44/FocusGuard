package com.focusguard.core.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class UsageTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(month: Int, day: Int, h: Int, m: Int = 0) =
        ZonedDateTime.of(LocalDateTime.of(2026, month, day, h, m), berlin).toInstant().toEpochMilli()
    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day).toEpochDay()
    private val minute = 60_000L

    @Test fun dayTotalsAddUpPerApp() {
        val usage = DayUsage(day(12, 7)).addTime("a", 5 * minute).addTime("a", minute).addTime("b", 2 * minute).addTime("c", 0)
            .addOpen("a").addOpen("a").addOpen("b").addBlock().addFocus(25 * minute).addFocus(-1)
        assertEquals(mapOf("a" to 6 * minute, "b" to 2 * minute), usage.ms)
        assertEquals(8 * minute, usage.screenMs)
        assertEquals(3, usage.totalOpens)
        assertEquals(6 * minute, usage.usedMs(setOf("a", "x")))
        assertEquals(3, usage.opensOf(listOf("a", "b")))
        assertEquals(1, usage.blocks)
        assertEquals(25 * minute, usage.focusMs)
        assertTrue(DayUsage(1).isEmpty)
        assertFalse(usage.isEmpty)
        val merged = usage.merge(DayUsage(day(12, 7), mapOf("b" to minute), mapOf("c" to 1), blocks = 2, focusMs = minute))
        assertEquals(3 * minute, merged.ms["b"])
        assertEquals(1, merged.opens["c"])
        assertEquals(3, merged.blocks)
        assertEquals(26 * minute, merged.focusMs)
    }

    @Test fun aStintAcrossMidnightIsSplitBetweenDays() {
        val state = UsageState(DayUsage(day(12, 7))).addTime("a", at(12, 7, 23, 50), at(12, 8, 0, 10), berlin)
        assertEquals(day(12, 8), state.today.day)
        assertEquals(10 * minute, state.today.ms["a"])
        assertEquals(10 * minute, state.history.day(day(12, 7)).ms["a"])
        assertEquals(10 * minute, state.day(day(12, 7)).ms["a"])
        assertEquals(listOf(10 * minute, 10 * minute), state.lastDays(day(12, 8), 2).map { it.ms["a"] })
    }

    @Test fun dstNightsKeepTheirRealLength() {
        val state = UsageState(DayUsage(day(3, 28))).addTime("a", at(3, 29, 1, 0), at(3, 29, 4, 0), berlin)
        assertEquals(2 * 60 * minute, state.today.ms["a"])
        val autumn = UsageState(DayUsage(day(10, 25))).addTime("a", at(10, 25, 0, 0), at(10, 26, 0, 0), berlin)
        assertEquals(25 * 60 * minute, autumn.today.ms["a"])
    }

    @Test fun lateWritesForAPastDayGoToHistory() {
        val state = UsageState(DayUsage(day(12, 8)))
            .addTime("a", at(12, 7, 22, 0), at(12, 7, 22, 30), berlin)
            .addOpen("a", at(12, 7, 22, 0), berlin)
            .addBlock(at(12, 7, 23, 0), berlin)
            .addFocus(at(12, 7, 20, 0), at(12, 7, 20, 45), berlin)
        assertTrue(state.today.isEmpty)
        val past = state.history.day(day(12, 7))
        assertEquals(30 * minute, past.ms["a"])
        assertEquals(1, past.opens["a"])
        assertEquals(1, past.blocks)
        assertEquals(45 * minute, past.focusMs)
    }

    @Test fun movingTheClockBackRestoresThatDay() {
        val forward = UsageState(DayUsage(day(12, 7))).addTime("a", at(12, 7, 10, 0), at(12, 7, 10, 30), berlin).rollTo(day(12, 9))
        assertTrue(forward.today.isEmpty)
        val back = forward.rollTo(day(12, 7))
        assertEquals(30 * minute, back.today.ms["a"])
        assertFalse(day(12, 7) in back.history.days)
        assertSame(back, back.rollTo(day(12, 7)))
        assertFalse(day(12, 9) in back.history.days)
    }

    @Test fun historyKeepsNinetyDaysAndMigratesOldBlockCounts() {
        val today = day(12, 7)
        val old = UsageHistory(schemaVersion = 1, blocksByDay = mapOf(today - 1 to 4, today - 200 to 9))
        val normalized = old.normalized()
        assertEquals(UsageHistory.CURRENT_SCHEMA, normalized.schemaVersion)
        assertEquals(4, normalized.day(today - 1).blocks)
        assertTrue(normalized.blocksByDay.isEmpty())
        val pruned = normalized.pruned(today)
        assertEquals(setOf(today - 1), pruned.days.keys)
        assertSame(pruned, pruned.pruned(today))
        val current = UsageHistory()
        assertSame(current, current.normalized())
        val rolled = UsageState(DayUsage(today, mapOf("a" to minute)), normalized).rollTo(today + UsageHistory.KEEP_DAYS - 1)
        assertFalse(today - 1 in rolled.history.days)
        assertTrue(today in rolled.history.days)
        assertFalse(today in rolled.rollTo(today + UsageHistory.KEEP_DAYS).history.days)
    }

    @Test fun blocksAreCountedPerAppAndMergeAcrossCopies() {
        val day = DayUsage(10).addBlock("com.a").addBlock("com.a").addBlock("com.b").addBlock()
        assertEquals(4, day.blocks)
        assertEquals(2, day.blocksOf("com.a"))
        assertEquals(0, day.blocksOf("com.c"))
        val merged = day.merge(DayUsage(10).addBlock("com.a"))
        assertEquals(3, merged.blocksOf("com.a"))
        assertEquals(5, merged.blocks)
    }

    @Test fun aBlockAtNightLandsOnTheRightDayForThatApp() {
        val zone = java.time.ZoneId.of("UTC")
        val state = UsageState(DayUsage(0)).addBlock(86_400_000L + 5, zone, "com.a")
        assertEquals(1, state.today.blocksOf("com.a"))
        assertEquals(1L, state.today.day)
    }
}
