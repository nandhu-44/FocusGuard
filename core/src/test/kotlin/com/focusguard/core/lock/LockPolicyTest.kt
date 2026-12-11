package com.focusguard.core.lock

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.Except
import com.focusguard.core.model.OnSchedule
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.model.Window
import com.focusguard.core.policy.CompiledPolicy
import com.focusguard.core.policy.DnsVerdict
import com.focusguard.core.policy.DomainPolicy
import com.focusguard.core.policy.Essentials
import com.focusguard.core.policy.Verdict
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LockPolicyTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(LocalDateTime.of(2026, 12, 7, h, m), zone).toInstant().toEpochMilli()
    private val essentials = Essentials.build("com.focusguard.app", emptySet())
    private val config = Config(
        blocklists = listOf(
            Blocklist("d", "Distractions", services = setOf("instagram")),
            Blocklist("l", "Limited", services = setOf("reddit"), activation = Activation.Limited(DailyLimit(minutes = 30))),
        ),
    )
    private val breakWindow = Window(at(12), at(12, 15))

    @Test fun aBreakOpensTheListUntilItEnds() {
        val p = CompiledPolicy.compile(config, essentials, zone, breaks = mapOf("d" to breakWindow))
        assertEquals(Verdict.Allow, p.decide("com.instagram.android", at(12, 5)))
        assertEquals(at(12, 15), p.nextChangeAt("com.instagram.android", at(12, 5)))
        val after = p.decide("com.instagram.android", at(12, 15))
        assertIs<Verdict.Block>(after)
        assertNull(after.until)
        assertIs<Verdict.Block>(p.decide("com.instagram.android", at(11, 59)))
    }

    @Test fun aBreakAlsoPausesALimitAndItsBudgetWarnings() {
        val spent = DayUsage(java.time.LocalDate.of(2026, 12, 7).toEpochDay(), ms = mapOf("com.reddit.frontpage" to 40 * 60_000L))
        val p = CompiledPolicy.compile(config, essentials, zone, breaks = mapOf("l" to breakWindow))
        assertEquals(Verdict.Allow, p.decide("com.reddit.frontpage", at(12, 5), spent))
        assertNull(p.tightestBudget("com.reddit.frontpage", at(12, 5), spent))
        assertIs<Verdict.Block>(p.decide("com.reddit.frontpage", at(12, 20), spent))
    }

    @Test fun aBreakOpensTheListsWebsitesToo() {
        val p = DomainPolicy.compile(config, emptySet(), zone, breaks = mapOf("d" to breakWindow))
        assertFalse(p.decide("www.instagram.com", at(12, 5)) is DnsVerdict.Block)
        assertTrue(p.decide("www.instagram.com", at(12, 20)) is DnsVerdict.Block)
        assertEquals(at(12, 15), p.nextChangeAt(at(12, 5)))
    }

    @Test fun exceptCutsAHoleInAnyTiming() {
        val evenings = OnSchedule(WeeklySchedule(ranges = listOf(TimeRange(18 * 60, 22 * 60))))
        val hole = Window(at(19), at(19, 30))
        val t = Except(evenings, hole)
        assertTrue(t.isActiveAt(at(18, 30), zone))
        assertFalse(t.isActiveAt(at(19, 10), zone))
        assertEquals(at(19), t.nextChange(at(18, 30), zone))
        assertEquals(at(19, 30), t.nextChange(at(19, 10), zone))
        assertEquals(at(22), t.nextChange(at(19, 30), zone))
        assertNull(Except(com.focusguard.core.model.AlwaysOn, Window(at(1), at(2))).nextChange(at(3), zone))
    }
}
