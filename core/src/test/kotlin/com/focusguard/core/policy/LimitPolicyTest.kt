package com.focusguard.core.policy

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class LimitPolicyTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, h: Int, m: Int = 0) = ZonedDateTime.of(LocalDateTime.of(2026, 12, day, h, m), zone).toInstant().toEpochMilli()
    private val today = LocalDate.of(2026, 12, 7).toEpochDay()
    private val minute = 60_000L
    private val essentials = Essentials.build("com.focusguard.app", setOf("com.launcher"))
    private val insta = "com.instagram.android"
    private val reddit = "com.reddit.frontpage"

    private fun limited(limit: DailyLimit, vararg extra: Blocklist) = CompiledPolicy.compile(
        Config(blocklists = listOf(Blocklist("s", "Social", services = setOf("instagram", "reddit"), activation = Activation.Limited(limit))) + extra),
        essentials,
        zone,
    )

    private fun used(vararg pairs: Pair<String, Long>, opens: Map<String, Int> = emptyMap()) = DayUsage(today, pairs.toMap(), opens)

    @Test fun theTimeBudgetIsSharedByEveryAppInTheList() {
        val p = limited(DailyLimit(minutes = 30))
        assertEquals(Verdict.Allow, p.decide(insta, at(7, 12), used(insta to 20 * minute, reddit to 9 * minute)))
        val v = p.decide(insta, at(7, 12), used(insta to 20 * minute, reddit to 10 * minute))
        assertIs<Verdict.Block>(v)
        assertEquals(BlockReason("s", "Social", BlockKind.TIME_LIMIT, 30), v.reason)
        assertEquals(at(8, 0), v.until)
        assertEquals(Verdict.Allow, p.decide(insta, at(8, 0, 1), used(insta to 40 * minute)))
        assertEquals(Verdict.Allow, p.decide(insta, at(7, 12), DayUsage(today - 1, mapOf(insta to 99 * minute))))
        assertEquals(Verdict.Allow, p.decide(insta, at(7, 12), null))
    }

    @Test fun anOpensLimitStopsTheNextOpenButNotTheOneInProgress() {
        val p = limited(DailyLimit(opens = 3))
        val usage = used(opens = mapOf(insta to 2, reddit to 1))
        assertEquals(Verdict.Allow, p.decide(insta, at(7, 12), usage))
        val v = p.decide(reddit, at(7, 12), usage, opening = true)
        assertIs<Verdict.Block>(v)
        assertEquals(BlockKind.OPENS_LIMIT, v.reason.kind)
        assertEquals(3, v.reason.limit)
        assertEquals(at(8, 0), v.until)
        assertEquals(Verdict.Allow, p.decide(reddit, at(7, 12), used(opens = mapOf(insta to 2)), opening = true))
    }

    @Test fun outsideAllowedHoursTheListBlocksUntilTheyStart() {
        val hours = WeeklySchedule(ranges = listOf(TimeRange(18 * 60, 21 * 60)))
        val p = limited(DailyLimit(minutes = 30, hours = hours))
        val v = p.decide(insta, at(7, 12))
        assertIs<Verdict.Block>(v)
        assertEquals(BlockKind.HOURS, v.reason.kind)
        assertEquals(at(7, 18), v.until)
        assertEquals(Verdict.Allow, p.decide(insta, at(7, 19)))
        assertEquals(at(7, 21), p.nextChangeAt(insta, at(7, 19)))
        val spent = p.decide(insta, at(7, 19), used(insta to 30 * minute))
        assertIs<Verdict.Block>(spent)
        assertEquals(BlockKind.TIME_LIMIT, spent.reason.kind)
        assertEquals(at(8, 18), spent.until)
        assertNull(p.tightestBudget(insta, at(7, 12), null))
    }

    @Test fun whileTheAppRunsTheNextCheckIsWhenTheBudgetRunsOut() {
        val p = limited(DailyLimit(minutes = 30))
        val usage = used(insta to 25 * minute)
        assertEquals(Budget("s", "Social", 5 * minute), p.tightestBudget(insta, at(7, 12), usage))
        assertEquals(at(7, 12, 5), p.nextChangeAt(insta, at(7, 12), usage, running = true))
        assertNull(p.nextChangeAt(insta, at(7, 12), usage, running = false))
        assertEquals(at(8, 0), p.nextChangeAt(insta, at(7, 12), used(insta to 30 * minute)))
        assertNull(p.tightestBudget("com.android.settings", at(7, 12), usage))
        assertNull(p.tightestBudget("com.notes", at(7, 12), usage))
    }

    @Test fun theTightestOfSeveralLimitsWins() {
        val reels = Blocklist("r", "Reels", services = setOf("instagram"), activation = Activation.Limited(DailyLimit(minutes = 10)))
        val p = limited(DailyLimit(minutes = 60), reels)
        assertEquals(Budget("r", "Reels", 4 * minute), p.tightestBudget(insta, at(7, 12), used(insta to 6 * minute)))
        val v = p.decide(insta, at(7, 12), used(insta to 10 * minute))
        assertIs<Verdict.Block>(v)
        assertEquals("r", v.reason.listId)
        assertEquals(Verdict.Allow, p.decide(reddit, at(7, 12), used(insta to 10 * minute)))
    }

    @Test fun aLimitedAppInAnAlwaysListStaysBlockedForGood() {
        val always = Blocklist("a", "Always", services = setOf("instagram"))
        val v = limited(DailyLimit(minutes = 30), always).decide(insta, at(7, 12), used(insta to 31 * minute))
        assertIs<Verdict.Block>(v)
        assertEquals(BlockKind.LIST, v.reason.kind)
        assertNull(v.until)
    }

    @Test fun blockedNowCountsSpentLimits() {
        val p = limited(DailyLimit(minutes = 30))
        assertEquals(emptySet(), p.blockedNow(at(7, 12), used(insta to 10 * minute)))
        assertEquals(true, p.blockedNow(at(7, 12), used(insta to 30 * minute)).containsAll(setOf(insta, reddit)))
    }
}
