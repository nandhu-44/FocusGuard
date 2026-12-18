package com.focusguard.core.watch

import com.focusguard.core.enforce.EnforcementController
import com.focusguard.core.enforce.EnforcementHost
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.policy.CompiledPolicy
import com.focusguard.core.policy.Essentials
import com.focusguard.core.policy.Verdict
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ForegroundTrackerTest {
    private val now = 1_800_000_000_000L
    private val tracker = ForegroundTracker()

    private fun resume(at: Long, pkg: String, cls: String? = "$pkg.Main") = UsageSignal(at, pkg, cls)

    @Test fun aColdStartLooksBackHalfAnHourAndSeedsOnlyTheAppStillInFront() {
        assertTrue(tracker.isCold)
        assertEquals(now - 30 * 60_000L, tracker.begin(now))
        val out = tracker.accept(listOf(resume(now - 20 * 60_000L, "com.chat"), resume(now - 5 * 60_000L, "com.instagram.android")), now)
        assertEquals(listOf(Transition("com.instagram.android", "com.instagram.android.Main")), out)
        assertEquals("com.instagram.android", tracker.front)
        assertFalse(tracker.isCold)
        assertEquals(now - ForegroundTracker.MAX_WINDOW_MS, tracker.cursor)
    }

    @Test fun aColdStartWithNothingRecentStaysQuietButStartsWatching() {
        assertTrue(tracker.accept(emptyList(), now).isEmpty())
        assertFalse(tracker.isCold)
        assertEquals(now - ForegroundTracker.MAX_WINDOW_MS - ForegroundTracker.OVERLAP_MS, tracker.begin(now))
    }

    @Test fun overlappingWindowsNeverReportTheSameOpenTwice() {
        tracker.accept(emptyList(), now)
        val first = listOf(resume(now + 400, "com.a"), resume(now + 900, "com.b"))
        assertEquals(listOf("com.a", "com.b"), tracker.accept(first, now + 1_000).map { it.pkg })
        val again = first + resume(now + 1_600, "com.c")
        assertEquals(listOf("com.c"), tracker.accept(again, now + 2_000).map { it.pkg })
        assertEquals(now + 1_600 - ForegroundTracker.OVERLAP_MS, tracker.begin(now + 3_000))
    }

    @Test fun eventsArriveInTimeOrderEvenWhenTheQueryDoesNot() {
        tracker.accept(emptyList(), now)
        val out = tracker.accept(listOf(resume(now + 800, "com.b"), resume(now + 200, "com.a")), now + 1_000)
        assertEquals(listOf("com.a", "com.b"), out.map { it.pkg })
        assertEquals("com.b", tracker.front)
    }

    @Test fun twoActivitiesOpeningInTheSameMillisecondAreBothSeen() {
        tracker.accept(emptyList(), now)
        val out = tracker.accept(listOf(resume(now + 5, "com.a", "com.a.One"), resume(now + 5, "com.a", "com.a.Two")), now + 1_000)
        assertEquals(2, out.size)
    }

    @Test fun reopeningTheSameAppLaterIsANewTransition() {
        tracker.accept(emptyList(), now)
        tracker.accept(listOf(resume(now + 100, "com.a")), now + 1_000)
        assertEquals(listOf("com.a"), tracker.accept(listOf(resume(now + 5_000, "com.a")), now + 6_000).map { it.pkg })
    }

    @Test fun aLongQuietGapKeepsTheWindowSmall() {
        tracker.accept(listOf(resume(now - 1_000, "com.a")), now)
        tracker.accept(emptyList(), now + 600_000)
        assertEquals(now + 600_000 - ForegroundTracker.MAX_WINDOW_MS - ForegroundTracker.OVERLAP_MS, tracker.begin(now + 601_000))
    }

    @Test fun aClockChangeRewindsTheCursorSoEarlierStampedEventsAreStillSeen() {
        tracker.accept(listOf(resume(now - 1_000, "com.a")), now)
        val back = now - 3_600_000L
        tracker.clockChanged(back)
        assertEquals(back - ForegroundTracker.MAX_WINDOW_MS - ForegroundTracker.OVERLAP_MS, tracker.begin(back))
        assertEquals(listOf("com.b"), tracker.accept(listOf(resume(back + 50, "com.b")), back + 1_000).map { it.pkg })
    }

    @Test fun aClockChangeBeforeTheFirstQueryKeepsTheColdLookback() {
        tracker.clockChanged(now)
        assertTrue(tracker.isCold)
    }

    @Test fun resetStartsCold() {
        tracker.accept(listOf(resume(now - 1_000, "com.a")), now)
        tracker.reset()
        assertTrue(tracker.isCold)
        assertEquals(null, tracker.front)
    }

    private class Host(var time: Long) : EnforcementHost {
        override val ownPackage = "com.focusguard.app"
        val blocks = mutableListOf<String>()
        override fun now() = time
        override fun isTransient(pkg: String) = false
        override fun isHome(pkg: String) = pkg == "com.launcher"
        override fun isActivityWindow(pkg: String, className: String?) = true
        override fun showBlock(pkg: String, block: Verdict.Block) { blocks += pkg }
        override fun scheduleCheck(atMs: Long) = Unit
        override fun cancelCheck() = Unit
        override fun onBlocked(pkg: String) = Unit
    }

    @Test fun usageEventsDriveTheSameBlocksAsWindowEvents() {
        val config = Config(blocklists = listOf(Blocklist("d", "Distractions", services = setOf("instagram"))))
        val policy = CompiledPolicy.compile(config, Essentials.build("com.focusguard.app", setOf("com.launcher")), ZoneId.of("UTC"))
        val fromUsage = Host(now)
        val fromWindows = Host(now)
        val usageController = EnforcementController(fromUsage) { policy }
        val windowController = EnforcementController(fromWindows) { policy }
        val opens = listOf(resume(now + 100, "com.chat"), resume(now + 300, "com.instagram.android"), resume(now + 600, "com.launcher"), resume(now + 900, "com.instagram.android"))
        tracker.accept(emptyList(), now)
        tracker.accept(opens, now + 1_000).forEach { usageController.onWindowStateChanged(it.pkg, it.cls) }
        opens.forEach { windowController.onWindowStateChanged(it.pkg, it.cls) }
        assertEquals(fromWindows.blocks, fromUsage.blocks)
        assertEquals(listOf("com.instagram.android", "com.instagram.android"), fromUsage.blocks)
    }

    @Test fun anAppAlreadyOpenBeforeARestartIsBlockedOnTheColdSeed() {
        val config = Config(blocklists = listOf(Blocklist("d", "Distractions", services = setOf("instagram"))))
        val policy = CompiledPolicy.compile(config, Essentials.build("com.focusguard.app", setOf("com.launcher")), ZoneId.of("UTC"))
        val host = Host(now)
        val controller = EnforcementController(host) { policy }
        tracker.accept(listOf(resume(now - 12 * 60_000L, "com.instagram.android")), now).forEach { controller.onWindowStateChanged(it.pkg, it.cls) }
        assertEquals(listOf("com.instagram.android"), host.blocks)
    }

    @Test fun aClockThatSlipsBackNeverAsksForAWindowThatEndsBeforeItStarts() {
        tracker.accept(listOf(resume(now + 30_000L, "com.a")), now + 30_000L)
        assertTrue(tracker.begin(now) < now)
        assertTrue(tracker.begin(now + 30_000L) < now + 30_000L)
        tracker.accept(emptyList(), now + 1_000L)
        assertTrue(tracker.begin(now + 1_000L) < now + 1_000L)
    }

    private fun leave(at: Long, pkg: String, kind: UsageKind = UsageKind.PAUSED, cls: String? = "$pkg.Main") = UsageSignal(at, pkg, cls, kind)

    @Test fun pausesAndStopsTellWhetherTheLastAppIsStillInFront() {
        tracker.accept(emptyList(), now)
        tracker.accept(listOf(resume(now + 100, "com.instagram.android")), now + 200)
        assertEquals("com.instagram.android", tracker.front)
        tracker.accept(listOf(leave(now + 300, "com.instagram.android", UsageKind.STOPPED)), now + 400)
        assertEquals(null, tracker.front)
        val moves = tracker.accept(listOf(resume(now + 500, "com.instagram.android"), leave(now + 600, "com.instagram.android"), resume(now + 700, "com.focusguard.app")), now + 800)
        assertEquals(listOf("com.instagram.android", "com.focusguard.app"), moves.map { it.pkg }, "pauses never become transitions")
        assertEquals("com.focusguard.app", tracker.front)
        tracker.accept(listOf(leave(now + 900, "com.instagram.android", UsageKind.STOPPED)), now + 1_000)
        assertEquals("com.focusguard.app", tracker.front, "another app stopping doesn't clear what's in front")
    }

    @Test fun anotherActivityOfTheSameAppStoppingKeepsItInFront() {
        tracker.accept(emptyList(), now)
        tracker.accept(listOf(resume(now + 100, "com.chat", "com.chat.List"), resume(now + 200, "com.chat", "com.chat.Thread"), leave(now + 300, "com.chat", UsageKind.STOPPED, "com.chat.List")), now + 400)
        assertEquals("com.chat", tracker.front)
        assertEquals("com.chat.Thread", tracker.frontClass)
    }

    @Test fun aColdStartSkipsAnAppThatHasAlreadyLeft() {
        val moves = tracker.accept(listOf(resume(now - 60_000, "com.instagram.android"), leave(now - 30_000, "com.instagram.android")), now)
        assertTrue(moves.isEmpty())
        assertEquals(null, tracker.front)
    }
}
