package com.focusguard.core.policy

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PolicyTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(LocalDateTime.of(2026, 12, 7, h, m), zone).toInstant().toEpochMilli()
    private val workHours = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 17 * 60))))
    private val evenings = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(18 * 60, 22 * 60))))
    private val essentials = Essentials.build("com.focusguard.app", setOf("com.launcher"))

    private fun policy(vararg lists: Blocklist, allowed: Set<String> = emptySet()) =
        CompiledPolicy.compile(Config(blocklists = lists.toList(), alwaysAllowed = allowed), essentials, zone)

    @Test fun alwaysListBlocksAppsAndServicePackages() {
        val p = policy(Blocklist("l1", "Distractions", apps = setOf("com.game"), services = setOf("instagram")))
        val verdict = p.decide("com.instagram.lite", at(12))
        assertIs<Verdict.Block>(verdict)
        assertEquals(BlockReason("l1", "Distractions", BlockKind.LIST), verdict.reason)
        assertNull(verdict.until)
        assertIs<Verdict.Block>(p.decide("com.game", at(12)))
        assertEquals(Verdict.Allow, p.decide("com.notes", at(12)))
    }

    @Test fun essentialsAndAlwaysAllowedCanNeverBeBlocked() {
        val p = policy(
            Blocklist("l1", "Everything", apps = setOf("com.android.settings", "com.launcher", "com.focusguard.app", "com.bank", "com.game")),
            allowed = setOf("com.bank"),
        )
        listOf("com.android.settings", "com.launcher", "com.focusguard.app", "com.bank", "com.google.android.dialer", "com.android.vpndialogs")
            .forEach { assertEquals(Verdict.Allow, p.decide(it, at(12)), it) }
        assertIs<Verdict.Block>(p.decide("com.game", at(12)))
        assertEquals(setOf("com.game"), p.watchedPackages)
    }

    @Test fun scheduledListBlocksOnlyInsideItsHours() {
        val p = policy(Blocklist("work", "Work", apps = setOf("com.game"), activation = workHours))
        assertEquals(Verdict.Allow, p.decide("com.game", at(8, 59)))
        val v = p.decide("com.game", at(10))
        assertIs<Verdict.Block>(v)
        assertTrue(v.reason.scheduled)
        assertEquals(at(17), v.until)
        assertEquals(Verdict.Allow, p.decide("com.game", at(17)))
    }

    @Test fun strongestBlockWins() {
        val p = policy(
            Blocklist("work", "Work", apps = setOf("com.game"), activation = workHours),
            Blocklist("long", "Long", apps = setOf("com.game"), activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(8 * 60, 20 * 60))))),
            Blocklist("ev", "Evenings", apps = setOf("com.video"), activation = evenings),
            Blocklist("all", "All", apps = setOf("com.video")),
        )
        assertEquals("long", (p.decide("com.game", at(10)) as Verdict.Block).reason.listId)
        assertEquals("all", (p.decide("com.video", at(19)) as Verdict.Block).reason.listId)
    }

    @Test fun overlappingSchedulesReportTheEndOfTheWholeBlock() {
        val morning = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 12 * 60))))
        val midday = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(11 * 60, 14 * 60))))
        val p = policy(
            Blocklist("a", "Morning", apps = setOf("com.game"), activation = morning),
            Blocklist("b", "Midday", apps = setOf("com.game"), activation = midday),
        )
        val v = p.decide("com.game", at(10))
        assertIs<Verdict.Block>(v)
        assertEquals(at(14), v.until)
        assertEquals(at(14), p.nextChangeAt("com.game", at(10)))
        assertEquals("b", (p.decide("com.game", at(11, 30)) as Verdict.Block).reason.listId)
        assertEquals(Verdict.Allow, p.decide("com.game", at(14)))
    }

    @Test fun backToBackSchedulesChainAcrossMidnight() {
        val night = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(22 * 60, 0))))
        val early = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(0, 7 * 60))))
        val p = policy(
            Blocklist("n", "Night", apps = setOf("com.game"), activation = night),
            Blocklist("e", "Early", apps = setOf("com.game"), activation = early),
        )
        val v = p.decide("com.game", at(23))
        assertIs<Verdict.Block>(v)
        assertEquals(at(7) + 24 * 60 * 60 * 1000L, v.until)
    }

    @Test fun schedulesThatCoverTheWholeWeekNeverEnd() {
        val am = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(0, 12 * 60))))
        val pm = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(12 * 60, 0))))
        val p = policy(
            Blocklist("am", "AM", apps = setOf("com.game"), activation = am),
            Blocklist("pm", "PM", apps = setOf("com.game"), activation = pm),
        )
        val v = p.decide("com.game", at(10))
        assertIs<Verdict.Block>(v)
        assertNull(v.until)
        assertNull(p.nextChangeAt("com.game", at(10)))
    }

    @Test fun disabledListsAreIgnored() {
        val p = policy(Blocklist("l1", "Off", apps = setOf("com.game"), enabled = false))
        assertEquals(Verdict.Allow, p.decide("com.game", at(12)))
        assertTrue(p.isEmpty)
    }

    @Test fun nextChangeIsTheEarliestScheduleEdge() {
        val p = policy(
            Blocklist("work", "Work", apps = setOf("com.game"), activation = workHours),
            Blocklist("ev", "Evenings", apps = setOf("com.game"), activation = evenings),
            Blocklist("all", "All", apps = setOf("com.other")),
        )
        assertEquals(at(9), p.nextChangeAt("com.game", at(7)))
        assertEquals(at(17), p.nextChangeAt("com.game", at(12)))
        assertEquals(at(18), p.nextChangeAt("com.game", at(17, 30)))
        assertNull(p.nextChangeAt("com.other", at(12)))
        assertNull(p.nextChangeAt("com.android.settings", at(12)))
        assertNull(p.nextChangeAt("com.unknown", at(12)))
    }

    @Test fun blockedNowListsOnlyActiveRules() {
        val p = policy(
            Blocklist("work", "Work", apps = setOf("com.game"), activation = workHours),
            Blocklist("all", "All", apps = setOf("com.other")),
        )
        assertEquals(setOf("com.other"), p.blockedNow(at(8)))
        assertEquals(setOf("com.game", "com.other"), p.blockedNow(at(10)))
        assertTrue(CompiledPolicy.EMPTY.isEmpty)
    }
}
