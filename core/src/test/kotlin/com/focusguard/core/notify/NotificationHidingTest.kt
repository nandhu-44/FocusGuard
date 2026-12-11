package com.focusguard.core.notify

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.policy.CompiledPolicy
import com.focusguard.core.policy.Essentials
import com.focusguard.core.time.DayMath
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationHidingTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val own = "com.focusguard.app"
    private fun at(h: Int, m: Int = 0) = ZonedDateTime.of(LocalDateTime.of(2026, 12, 8, h, m), zone).toInstant().toEpochMilli()

    private var config = Config(
        blocklists = listOf(
            Blocklist("all", "Distractions", apps = setOf("com.social", "com.dialer.clone"), services = setOf("instagram")),
            Blocklist("work", "Work", apps = setOf("com.game"), activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 17 * 60))))),
            Blocklist("oops", "Oops", apps = setOf("com.android.settings", "com.bank")),
            Blocklist("limit", "Limited", apps = setOf("com.video"), activation = Activation.Limited(DailyLimit(minutes = 30, opens = 2))),
        ),
        alwaysAllowed = setOf("com.bank"),
    )
    private val essentials = Essentials.build(own, setOf("com.launcher"))
    private fun policy() = CompiledPolicy.compile(config, essentials, zone)

    private fun posted(
        pkg: String,
        key: String = "0|$pkg|1",
        category: String? = null,
        ongoing: Boolean = false,
        clearable: Boolean = true,
        group: String? = null,
        summary: Boolean = false,
        code: Boolean = false,
        read: MutableList<String>? = null,
    ) = PostedNotification(key, pkg, category, ongoing, clearable, group, summary) {
        read?.add(key)
        code
    }

    private fun hold(n: PostedNotification, now: Long = at(10), usage: DayUsage? = null) = NotificationHiding.holdFor(n, own, policy(), now, usage)

    @Test fun aBlockedAppIsHeldBackUntilItsBlockEnds() {
        assertEquals(at(17) - at(10), hold(posted("com.game")))
        assertEquals(NotificationHiding.MAX_HOLD_MS, hold(posted("com.social")))
        assertEquals(NotificationHiding.MAX_HOLD_MS, hold(posted("com.instagram.android")))
    }

    @Test fun appsThatAreNotBlockedRightNowAreLeftAlone() {
        assertNull(hold(posted("com.game"), now = at(8)))
        assertNull(hold(posted("com.other")))
        assertNull(hold(posted("com.game"), now = at(16, 59)), "a block ending within a minute lets it show")
        assertEquals(at(17) - at(16, 58), hold(posted("com.game"), now = at(16, 58)))
    }

    @Test fun essentialsNeverBlockedAppsAndFocusGuardAreNeverHeld() {
        assertNull(hold(posted("com.android.settings")))
        assertNull(hold(posted("com.bank")))
        assertNull(hold(posted(own)))
    }

    @Test fun callsAlarmsAndOtherUrgentKindsAlwaysShow() {
        NotificationHiding.ALWAYS_SHOWN.forEach { assertNull(hold(posted("com.social", category = it)), it) }
        listOf("call", "missed_call", "alarm", "reminder", "navigation", "transport").forEach { assertTrue(it in NotificationHiding.ALWAYS_SHOWN) }
        assertEquals(NotificationHiding.MAX_HOLD_MS, hold(posted("com.social", category = "msg")))
        assertEquals(NotificationHiding.MAX_HOLD_MS, hold(posted("com.social", category = "social")))
    }

    @Test fun ongoingAndUndismissableNotificationsAlwaysShow() {
        assertNull(hold(posted("com.social", ongoing = true)))
        assertNull(hold(posted("com.social", clearable = false)))
    }

    @Test fun aCodeAlwaysShowsAndTextIsOnlyReadForAppsBeingHeld() {
        val read = mutableListOf<String>()
        assertNull(hold(posted("com.social", code = true, read = read)))
        assertEquals(listOf("0|com.social|1"), read)
        hold(posted("com.other", read = read))
        hold(posted("com.bank", read = read))
        hold(posted("com.game", read = read), now = at(8))
        hold(posted("com.social", ongoing = true, read = read))
        assertEquals(listOf("0|com.social|1"), read, "text of apps that are not held is never read")
    }

    @Test fun aSpentTimeLimitHoldsUntilMidnightButAnOpensLimitDoesNot() {
        val day = DayMath.epochDay(at(10), zone)
        val spent = DayUsage(day, ms = mapOf("com.video" to 31 * 60_000L), opens = mapOf("com.video" to 5))
        assertEquals(DayMath.startOfDay(day + 1, zone) - at(10), hold(posted("com.video"), usage = spent))
        assertNull(hold(posted("com.video"), usage = DayUsage(day, opens = mapOf("com.video" to 5))))
    }

    private class FakeHost(var time: Long) : HidingHost {
        override val ownPackage = "com.focusguard.app"
        val active = mutableListOf<PostedNotification>()
        val holds = mutableListOf<Pair<String, Long>>()
        var scheduled: Long? = null
        var actives = 0
        override fun now() = time
        override fun active(): List<PostedNotification> {
            actives++
            return active.toList()
        }
        override fun hold(key: String, ms: Long) {
            holds += key to ms
            active.removeAll { it.key == key }
        }
        override fun scheduleSweep(atMs: Long) { scheduled = atMs }
        override fun cancelSweep() { scheduled = null }
    }

    private val host = FakeHost(at(10))
    private val controller = HidingController(host) { policy() }

    @Test fun nothingIsHeldUntilHidingIsSwitchedOn() {
        host.active += posted("com.social")
        controller.onPosted(posted("com.social"))
        assertTrue(host.holds.isEmpty())
        controller.setEnabled(true)
        assertEquals(listOf("0|com.social|1" to NotificationHiding.MAX_HOLD_MS), host.holds)
    }

    @Test fun aPostedNotificationFromABlockedAppIsHeldAndOthersAreNot() {
        controller.setEnabled(true)
        controller.onPosted(posted("com.game"))
        controller.onPosted(posted("com.other"))
        controller.onPosted(posted("com.social", category = "call"))
        assertEquals(listOf("0|com.game|1" to at(17) - at(10)), host.holds)
        assertEquals(setOf("0|com.game|1"), controller.heldKeys)
    }

    @Test fun aSweepAtTheNextBlockStartHoldsWhatIsAlreadyShowing() {
        host.time = at(8)
        host.active += posted("com.game")
        host.active += posted("com.other")
        controller.setEnabled(true)
        assertTrue(host.holds.isEmpty())
        assertEquals(at(9), host.scheduled)
        host.time = at(9)
        controller.sweep()
        assertEquals(listOf("0|com.game|1" to at(17) - at(9)), host.holds)
        assertNull(host.scheduled)
    }

    @Test fun anAllowedPostOnlyMovesTheSweepEarlier() {
        host.time = at(8)
        controller.setEnabled(true)
        controller.onPosted(posted("com.game"))
        assertEquals(at(9), host.scheduled)
        controller.onPosted(posted("com.other"))
        assertEquals(at(9), host.scheduled)
    }

    @Test fun heldNotificationsComeBackWhenTheBlockEndsEarly() {
        host.active += posted("com.game")
        host.active += posted("com.social")
        controller.setEnabled(true)
        assertEquals(2, host.holds.size)
        config = config.copy(blocklists = config.blocklists.map { if (it.id == "work") it.copy(enabled = false) else it })
        controller.sweep()
        assertEquals("0|com.game|1" to NotificationHiding.RETURN_MS, host.holds.last())
        assertEquals(3, host.holds.size)
        assertEquals(setOf("0|com.social|1"), controller.heldKeys)
    }

    @Test fun aShorterBlockShortensTheHold() {
        host.active += posted("com.game")
        controller.setEnabled(true)
        config = config.copy(blocklists = config.blocklists.map {
            if (it.id == "work") it.copy(activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 12 * 60))))) else it
        })
        controller.sweep()
        assertEquals("0|com.game|1" to at(12) - at(10), host.holds.last())
        controller.sweep()
        assertEquals(2, host.holds.size, "an unchanged hold is not renewed")
    }

    @Test fun aSweepInTheLastMinuteOfABlockKeepsHeldNotificationsBack() {
        controller.setEnabled(true)
        controller.onPosted(posted("com.game"))
        assertEquals(listOf("0|com.game|1" to at(17) - at(10)), host.holds)
        host.time = at(17) - 45_000
        controller.sweep()
        assertEquals(1, host.holds.size, "nothing comes back 45 s early")
        assertEquals(setOf("0|com.game|1"), controller.heldKeys)
    }

    @Test fun aBlockCutToUnderAMinuteReturnsItsNotificationsAtTheNewEnd() {
        host.active += posted("com.game")
        controller.setEnabled(true)
        host.time = at(12) - 30_000
        config = config.copy(blocklists = config.blocklists.map {
            if (it.id == "work") it.copy(activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 12 * 60))))) else it
        })
        controller.sweep()
        assertEquals("0|com.game|1" to 30_000L, host.holds.last())
        assertEquals(setOf("0|com.game|1"), controller.heldKeys)
    }

    @Test fun aBlockEndingWithinASecondStillReturnsAfterTheShortestHold() {
        host.active += posted("com.game")
        controller.setEnabled(true)
        host.time = at(12) - 400
        config = config.copy(blocklists = config.blocklists.map {
            if (it.id == "work") it.copy(activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 12 * 60))))) else it
        })
        controller.sweep()
        assertEquals("0|com.game|1" to NotificationHiding.RETURN_MS, host.holds.last())
    }

    @Test fun aRepostedNotificationIsNoLongerTrackedAsHeld() {
        controller.setEnabled(true)
        controller.onPosted(posted("com.game"))
        host.time = at(17)
        controller.onPosted(posted("com.game"))
        assertTrue(controller.heldKeys.isEmpty())
        controller.sweep()
        assertEquals(1, host.holds.size)
    }

    @Test fun switchingOffBringsHeldNotificationsBack() {
        host.time = at(8)
        host.active += posted("com.other")
        host.active += posted("com.game", key = "g")
        controller.setEnabled(true)
        host.time = at(10)
        controller.onPosted(posted("com.social"))
        assertEquals(at(9), host.scheduled)
        controller.setEnabled(false)
        assertEquals("0|com.social|1" to NotificationHiding.RETURN_MS, host.holds.last())
        assertNull(host.scheduled)
        assertTrue(controller.heldKeys.isEmpty())
        controller.sweep()
        assertEquals(2, host.holds.size)
    }

    @Test fun aGroupIsHeldThroughItsSummaryWhenEveryMemberCanBeHeld() {
        val members = listOf(
            posted("com.social", key = "s", group = "g", summary = true),
            posted("com.social", key = "a", group = "g"),
            posted("com.social", key = "b", group = "g"),
        )
        host.active += members
        controller.setEnabled(true)
        assertEquals(listOf("s" to NotificationHiding.MAX_HOLD_MS), host.holds)
        assertEquals(setOf("s", "a", "b"), controller.heldKeys)
    }

    @Test fun aGroupWithACodeKeepsItsSummaryAndTheCode() {
        host.active += posted("com.social", key = "s", group = "g", summary = true)
        host.active += posted("com.social", key = "a", group = "g")
        host.active += posted("com.social", key = "otp", group = "g", code = true)
        controller.setEnabled(true)
        assertEquals(listOf("a" to NotificationHiding.MAX_HOLD_MS), host.holds)
    }

    @Test fun aPostedGroupMemberIsJudgedWithItsGroup() {
        controller.setEnabled(true)
        val summary = posted("com.social", key = "s", group = "g", summary = true)
        val child = posted("com.social", key = "a", group = "g")
        host.active += summary
        host.active += child
        val before = host.actives
        controller.onPosted(child)
        assertEquals(before + 1, host.actives)
        assertEquals(listOf("s" to NotificationHiding.MAX_HOLD_MS), host.holds)
        controller.onPosted(posted("com.social", key = "solo"))
        assertEquals(before + 1, host.actives, "a notification outside a group needs no lookup")
    }

    @Test fun postsThatCannotBeHeldNeverLookUpTheirGroup() {
        controller.setEnabled(true)
        val before = host.actives
        controller.onPosted(posted("com.other", key = "o", group = "g"))
        controller.onPosted(posted("com.social", key = "p", group = "g", ongoing = true))
        host.time = at(8)
        controller.onPosted(posted("com.game", key = "r", group = "w"))
        assertEquals(before, host.actives)
        assertTrue(host.holds.isEmpty())
        assertEquals(at(9), host.scheduled)
    }

    @Test fun withNothingBlockedASweepNeverLooksAtNotifications() {
        config = Config()
        host.active += posted("com.social")
        controller.setEnabled(true)
        controller.sweep()
        assertEquals(0, host.actives)
        assertTrue(host.holds.isEmpty())
    }

    @Test fun trackingIsBounded() {
        controller.setEnabled(true)
        repeat(HidingController.MAX_TRACKED + 50) { controller.onPosted(posted("com.social", key = "k$it")) }
        assertEquals(HidingController.MAX_TRACKED, controller.heldKeys.size)
        assertFalse("k0" in controller.heldKeys)
    }
}
