package com.focusguard.app.vpn

import com.focusguard.app.ui.today.webLine
import com.focusguard.app.ui.web.WebAction
import com.focusguard.app.ui.web.describe
import com.focusguard.app.ui.web.label
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebTextTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, day: Int = 7) = ZonedDateTime.of(LocalDateTime.of(2026, 12, day, h, 0), zone).toInstant().toEpochMilli()

    @Test fun notificationNamesTheActiveListsAndTheEnd() {
        val on = WebStatus(WebState.ON, until = at(14), activeLists = listOf("Morning"))
        assertEquals("Blocking websites" to "Morning · until 14:00", VpnNotifications.statusText(on, at(10), zone, true))
        val many = on.copy(activeLists = listOf("A", "B", "C", "D"), until = at(9, 8))
        assertEquals("A, B and 2 more · until tomorrow 09:00", VpnNotifications.statusText(many, at(10), zone, true).second)
        assertEquals("Starting website blocking", VpnNotifications.statusText(WebStatus(WebState.STARTING), at(10), zone, true).first)
        assertEquals("Website filter ready", VpnNotifications.statusText(WebStatus(WebState.WAITING, alwaysOn = true), at(10), zone, true).first)
    }

    @Test fun websiteBlockingTurnedOffDuringALockAsksToResume() {
        val copy = WebStatus(WebState.OFF, locked = true).describe(0, zone, true)
        assertEquals("Website blocking was paused", copy.title)
        assertEquals("Resume", copy.actionLabel)
        assertEquals(WebAction.TURN_ON, copy.action)
    }

    @Test fun everyStateHasAClearMessage() {
        WebState.entries.forEach { state ->
            val copy = WebStatus(state, nextStart = at(18), privateDnsHost = "dns.google").describe(at(10), zone, false)
            assertTrue(copy.title.isNotBlank() && copy.body.isNotBlank(), state.name)
            assertEquals(copy.action == null, copy.actionLabel == null, state.name)
        }
        assertEquals(WebAction.ALLOW, WebStatus(WebState.NEEDS_PERMISSION).describe(0, zone, true).action)
        assertEquals(WebAction.RETRY, WebStatus(WebState.FAILED).describe(0, zone, true).action)
        assertEquals(WebAction.PRIVATE_DNS, WebStatus(WebState.PRIVATE_DNS).describe(0, zone, true).action)
        assertEquals(WebAction.TURN_ON, WebStatus(WebState.OFF).describe(0, zone, true).action)
        assertNull(WebStatus(WebState.ON).describe(0, zone, true).action)
        assertEquals("Starts 6:00 PM. Nothing runs until then.", WebStatus(WebState.WAITING, nextStart = at(18)).describe(at(10), zone, false).body)
    }

    @Test fun labelsAndAttention() {
        assertEquals("On", WebStatus(WebState.ON).label())
        assertEquals("Needs permission", WebStatus(WebState.NEEDS_PERMISSION).label())
        assertTrue(WebStatus(WebState.PRIVATE_DNS).needsAction)
        assertFalse(WebStatus(WebState.WAITING).needsAction)
        assertEquals("", webLine(WebStatus(WebState.NO_RULES)))
        assertTrue(webLine(WebStatus(WebState.ON)).contains("Websites blocked"))
    }
}
