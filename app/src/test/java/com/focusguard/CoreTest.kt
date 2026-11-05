package com.focusguard

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CoreTest {
    private val ess = setOf("launcher", "dialer", "com.focusguard")
    private fun st(
        blocked: Set<String> = setOf("insta"),
        active: Boolean = false,
        allowed: Set<String> = setOf("notes"),
        gate: Boolean = false,
    ) = GuardState(blocked, active, allowed, gate)

    @Test fun blockedAppGoesHome() = assertEquals(Verdict.GO_HOME, Policy.decide("insta", st(), ess))
    @Test fun normalAppAllowedOutsideSession() = assertEquals(Verdict.ALLOW, Policy.decide("maps", st(), ess))
    @Test fun launcherAlwaysAllowedInSession() = assertEquals(Verdict.ALLOW, Policy.decide("launcher", st(active = true), ess))
    @Test fun essentialsBeatBlocklist() = assertEquals(Verdict.ALLOW, Policy.decide("launcher", st(blocked = setOf("launcher")), ess))
    @Test fun sessionAllowsOnlyChosen() {
        assertEquals(Verdict.ALLOW, Policy.decide("notes", st(active = true), ess))
        assertEquals(Verdict.GO_HOME, Policy.decide("maps", st(active = true), ess))
    }
    @Test fun sessionOverShortcutsNothingWhenInactive() = assertEquals(Verdict.ALLOW, Policy.decide("maps", st(active = false), ess))
    @Test fun checkinGateRedirects() {
        assertEquals(Verdict.CHECKIN, Policy.decide("maps", st(gate = true), ess))
        assertEquals(Verdict.ALLOW, Policy.decide("dialer", st(gate = true), ess))
    }

    @Test fun settingsTamperBounced() {
        assertTrue(ScreenRules.shouldBounce("com.android.settings", listOf("App info", "FocusGuard", "Uninstall"), emptyList(), "FocusGuard", false))
        assertFalse(ScreenRules.shouldBounce("com.android.settings", listOf("Wi-Fi", "Bluetooth"), emptyList(), "FocusGuard", false))
        assertFalse(ScreenRules.shouldBounce("com.android.settings", listOf("FocusGuard"), emptyList(), "FocusGuard", true))
    }
    @Test fun storePageForBlockedAppBounced() {
        assertTrue(ScreenRules.shouldBounce("com.android.vending", listOf("Instagram", "Install"), listOf("Instagram"), "FocusGuard", false))
        assertFalse(ScreenRules.shouldBounce("com.android.vending", listOf("Instagram Reels Tips"), listOf("Instagram"), "FocusGuard", false))
        assertFalse(ScreenRules.shouldBounce("com.android.vending", listOf("Notes"), listOf("Instagram"), "FocusGuard", false))
    }

    @Test fun pinRoundTrip() {
        val h = Pin.hash("1234")
        assertTrue(Pin.verify("1234", h)); assertFalse(Pin.verify("1235", h)); assertFalse(Pin.verify("1234", null))
        assertTrue(Pin.hash("1234") != Pin.hash("1234"))  // salted
        assertTrue(Pin.isValid("0420")); assertFalse(Pin.isValid("12")); assertFalse(Pin.isValid("12ab"))
    }

    @Test fun streakCounts() {
        assertEquals(3, Streaks.streak(setOf(8L, 9L, 10L), 10))
        assertEquals(2, Streaks.streak(setOf(8L, 9L), 10))       // today not logged yet
        assertEquals(0, Streaks.streak(setOf(5L), 10))
        assertEquals(1, Streaks.streak(setOf(10L, 8L), 10))      // gap breaks it
    }

    @Test fun gateLogic() {
        val h = 3_600_000L
        assertEquals(Gate.NeedPin, Gate.check(true, null, 0, h))
        assertEquals(Gate.StartWait, Gate.check(false, null, 0, h))
        assertEquals(Gate.Waiting(h / 2), Gate.check(false, 0, h / 2, h))
        assertEquals(Gate.Open, Gate.check(false, 0, h, h))
    }

    private val ny = ZoneId.of("America/New_York")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(LocalDateTime.of(y, mo, d, h, mi), ny).toInstant().toEpochMilli()

    @Test fun nextTriggerToday() = assertEquals(ms(2026, 5, 1, 21, 0), Schedule.nextTrigger(ms(2026, 5, 1, 9, 0), 21, 0, ny))
    @Test fun nextTriggerRollsOver() = assertEquals(ms(2026, 5, 2, 21, 0), Schedule.nextTrigger(ms(2026, 5, 1, 22, 0), 21, 0, ny))
    @Test fun nextTriggerExactlyNowGoesTomorrow() = assertEquals(ms(2026, 5, 2, 21, 0), Schedule.nextTrigger(ms(2026, 5, 1, 21, 0), 21, 0, ny))
    @Test fun nextTriggerAcrossDst() = // clocks go forward 2026-03-08; 21:00 stays 21:00 local
        assertEquals(ms(2026, 3, 8, 21, 0), Schedule.nextTrigger(ms(2026, 3, 7, 22, 0), 21, 0, ny))
    @Test fun overdue() {
        val day = Schedule.epochDay(ms(2026, 5, 1, 12, 0), ny)
        assertFalse(Schedule.isOverdue(ms(2026, 5, 1, 20, 59), 21, 0, ny, null))
        assertTrue(Schedule.isOverdue(ms(2026, 5, 1, 21, 1), 21, 0, ny, null))
        assertFalse(Schedule.isOverdue(ms(2026, 5, 1, 21, 1), 21, 0, ny, day))
    }
}
