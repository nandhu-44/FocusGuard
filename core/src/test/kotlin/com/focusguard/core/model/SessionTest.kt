package com.focusguard.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionTest {
    private val minute = 60_000L

    @Test fun startClampsTheLengthAndTidiesTheGoal() {
        val s = FocusSession.start("f", 1_000, 45, setOf("d"), null, "  Finish chapter 3  ")
        assertEquals(1_000 + 45 * minute, s.endsAt)
        assertEquals("Finish chapter 3", s.goal)
        assertFalse(s.allowOnly)
        assertEquals(1_000 + FocusSession.MIN_MINUTES * minute, FocusSession.start("f", 1_000, 1, emptySet(), null, "").endsAt)
        assertEquals(FocusSession.MAX_LENGTH_MS, FocusSession.start("f", 0, 100_000, emptySet(), emptySet(), "").lengthMs)
        assertTrue(FocusSession.start("f", 0, 30, emptySet(), emptySet(), "x".repeat(200)).let { it.allowOnly && it.goal.length == FocusSession.MAX_GOAL })
    }

    @Test fun extendingAndStoppingCountOnlyRealFocus() {
        val s = FocusSession("f", 0, 30 * minute)
        assertTrue(s.isActiveAt(0))
        assertTrue(s.isActiveAt(-minute))
        assertFalse(s.isActiveAt(30 * minute))
        assertEquals(10 * minute, s.remainingMs(20 * minute))
        assertEquals(0, s.remainingMs(40 * minute))
        assertEquals(40 * minute, s.extendedBy(10 * minute, 5 * minute).endsAt)
        assertEquals(50 * minute, s.extendedBy(10 * minute, 40 * minute).endsAt)
        assertEquals(5 * minute + FocusSession.MAX_LENGTH_MS, s.extendedBy(FocusSession.MAX_LENGTH_MS * 2, 5 * minute).endsAt)
        assertEquals(12 * minute, s.focusedMs(12 * minute))
        assertEquals(30 * minute, s.focusedMs(45 * minute))
        assertEquals(0, s.focusedMs(-5))
        assertEquals(Window(Long.MIN_VALUE, 30 * minute), s.window)
        assertEquals(RuntimeState.CURRENT_SCHEMA, RuntimeState().schemaVersion)
    }

    @Test fun blockMyListsLeavesPausedListsOutUnlessTheyAreTicked() {
        val config = Config(
            blocklists = listOf(
                Blocklist("on", "Distractions", services = setOf("instagram")),
                Blocklist("off", "Old exam", services = setOf("tiktok"), enabled = false),
                Blocklist("empty", "Empty"),
            ),
        )
        assertEquals(setOf("on"), FocusPrefs().sessionLists(config))
        assertEquals(setOf("on", "off"), FocusPrefs(listIds = setOf("on", "off")).sessionLists(config))
        val onlyPaused = config.copy(blocklists = config.blocklists.filter { it.id != "on" })
        assertFalse(FocusPrefs().canStart(onlyPaused))
        assertTrue(FocusPrefs(listIds = setOf("off")).canStart(onlyPaused))
    }
}
