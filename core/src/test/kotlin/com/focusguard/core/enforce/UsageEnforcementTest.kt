package com.focusguard.core.enforce

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.UsageState
import com.focusguard.core.policy.BlockKind
import com.focusguard.core.policy.CompiledPolicy
import com.focusguard.core.policy.Essentials
import com.focusguard.core.policy.Verdict
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsageEnforcementTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, h: Int, m: Int = 0, s: Int = 0) =
        ZonedDateTime.of(LocalDateTime.of(2026, 12, day, h, m, s), zone).toInstant().toEpochMilli()
    private fun day(d: Int) = LocalDate.of(2026, 12, d).toEpochDay()
    private val minute = 60_000L
    private val insta = "com.instagram.android"
    private val reddit = "com.reddit.frontpage"

    private inner class Host(var time: Long) : EnforcementHost {
        override val ownPackage = "com.focusguard.app"
        var clockOffset = 0L
        override fun elapsed() = time - clockOffset
        var state = UsageState(DayUsage(day(7)))
        val blocks = mutableListOf<Pair<String, Verdict.Block>>()
        val warnings = mutableListOf<Pair<String, Int>>()
        val visits = mutableListOf<Set<String>>()
        var scheduled: Long? = null
        override fun now() = time
        override fun isTransient(pkg: String) = pkg == "com.keyboard"
        override fun isHome(pkg: String) = pkg == "com.launcher"
        override fun isActivityWindow(pkg: String, className: String?) = className != null
        override fun showBlock(pkg: String, block: Verdict.Block) { blocks += pkg to block }
        override fun scheduleCheck(atMs: Long) { scheduled = atMs }
        override fun cancelCheck() { scheduled = null }
        override fun onBlocked(pkg: String) { state = state.addBlock(time, zone) }
        override fun usage(): DayUsage = state.today
        override fun recordUsage(pkg: String, fromMs: Long, toMs: Long) { state = state.addTime(pkg, fromMs, toMs, zone) }
        override fun recordOpen(pkg: String, atMs: Long) { state = state.addOpen(pkg, atMs, zone) }
        override fun warnLimit(listName: String, minutesLeft: Int) { warnings += listName to minutesLeft }
        override fun onVisitingChanged(packages: Set<String>) { visits += packages }
    }

    private val host = Host(at(7, 12))
    private var config = Config()
    private val essentials = Essentials.build("com.focusguard.app", setOf("com.launcher"))
    private val controller = EnforcementController(host) { CompiledPolicy.compile(config, essentials, zone) }

    private fun social(limit: DailyLimit) {
        config = Config(blocklists = listOf(Blocklist("s", "Social", services = setOf("instagram", "reddit"), activation = Activation.Limited(limit))))
    }

    private fun open(pkg: String, at: Long) {
        host.time = at
        controller.onWindowStateChanged(pkg, "$pkg.Main")
    }

    @Test fun timeIsCountedPerVisitAndSplitAtMidnight() {
        open("com.notes", at(7, 23, 50))
        assertTrue(controller.isCounting)
        open("com.launcher", at(8, 0, 10))
        assertFalse(controller.isCounting)
        assertEquals(10 * minute, host.state.day(day(7)).ms["com.notes"])
        assertEquals(10 * minute, host.state.today.ms["com.notes"])
        assertEquals(listOf(setOf("com.notes"), emptySet()), host.visits)
    }

    @Test fun theScreenBeingOffOrLockedIsNotCounted() {
        open("com.notes", at(7, 10))
        host.time = at(7, 10, 5)
        controller.onScreenOff()
        host.time = at(7, 10, 20)
        controller.onScreenOn()
        assertFalse(controller.isCounting)
        host.time = at(7, 10, 21)
        controller.onUnlocked()
        open("com.launcher", at(7, 10, 30))
        assertEquals(14 * minute, host.state.today.ms["com.notes"])
        host.time = at(7, 11)
        controller.onUnlocked()
        assertFalse(controller.isCounting)
    }

    @Test fun opensAreCountedOncePerVisitWithAGraceForQuickReturns() {
        open(insta, at(7, 12))
        open(insta, at(7, 12, 1))
        open("com.android.chrome", at(7, 12, 2))
        open(insta, at(7, 12, 2, 30))
        open("com.launcher", at(7, 12, 5))
        open(insta, at(7, 12, 7))
        assertEquals(2, host.state.today.opens[insta])
        assertEquals(1, host.state.today.opens["com.android.chrome"])
        open("com.focusguard.app", at(7, 12, 8))
        assertFalse(controller.isCounting)
        assertEquals(5 * minute + 30_000L, host.state.today.ms[insta])
    }

    @Test fun theBudgetRunningOutBlocksTheAppInFront() {
        social(DailyLimit(minutes = 30))
        host.state = UsageState(DayUsage(day(7), mapOf(insta to 20 * minute)))
        open(insta, at(7, 12))
        assertEquals(at(7, 12, 5), host.scheduled)
        host.time = at(7, 12, 5)
        controller.onCheckDue()
        assertEquals(listOf("Social" to 5), host.warnings)
        assertEquals(at(7, 12, 10), host.scheduled)
        host.time = at(7, 12, 10)
        controller.onCheckDue()
        val (pkg, block) = host.blocks.single()
        assertEquals(insta, pkg)
        assertEquals(BlockKind.TIME_LIMIT, block.reason.kind)
        assertEquals(at(8, 0), block.until)
        assertEquals(30 * minute, host.state.today.ms[insta])
        assertNull(controller.foreground)
        open(reddit, at(7, 13))
        assertEquals(2, host.blocks.size)
    }

    @Test fun openingWithLittleTimeLeftWarnsAtOnceAndOnlyOnceADay() {
        social(DailyLimit(minutes = 30))
        host.state = UsageState(DayUsage(day(7), mapOf(insta to 27 * minute)))
        open(insta, at(7, 12))
        assertEquals(listOf("Social" to 3), host.warnings)
        assertEquals(at(7, 12, 3), host.scheduled)
        open("com.launcher", at(7, 12, 1))
        open(reddit, at(7, 12, 5))
        assertEquals(1, host.warnings.size)
        assertEquals(at(7, 12, 7), host.scheduled)
    }

    @Test fun switchingInsideAListKeepsTheSharedClockRunning() {
        social(DailyLimit(minutes = 30))
        open(insta, at(7, 12))
        open(reddit, at(7, 12, 29))
        assertEquals(listOf("Social" to 1), host.warnings)
        assertEquals(at(7, 12, 30), host.scheduled)
        assertTrue(host.blocks.isEmpty())
    }

    @Test fun anOpensLimitBlocksTheNextOpenButAllowsAQuickReturnFromAnotherApp() {
        social(DailyLimit(opens = 2))
        open(insta, at(7, 12))
        open("com.launcher", at(7, 12, 1))
        open(reddit, at(7, 12, 3))
        assertTrue(host.blocks.isEmpty())
        open("com.whatsapp", at(7, 12, 4))
        open(reddit, at(7, 12, 4, 30))
        assertTrue(host.blocks.isEmpty())
        open("com.launcher", at(7, 12, 5))
        open(insta, at(7, 12, 5, 20))
        assertEquals(BlockKind.OPENS_LIMIT, host.blocks.single().second.reason.kind)
        assertEquals(2, host.state.today.opensOf(listOf(insta, reddit)))
        assertEquals(1, host.state.today.blocks)
    }

    private fun jumpClock(byMs: Long) {
        host.time += byMs
        host.clockOffset += byMs
    }

    @Test fun wallClockJumpsNeitherInventNorLoseTime() {
        open("com.notes", at(7, 12))
        host.time += 10 * minute
        jumpClock(3 * 60 * minute)
        controller.onWindowStateChanged("com.launcher", "com.launcher.Main")
        assertEquals(10 * minute, host.state.today.ms["com.notes"])
        open("com.notes", host.time)
        host.time += 5 * minute
        jumpClock(-60 * minute)
        controller.onWindowStateChanged("com.launcher", "com.launcher.Main")
        assertEquals(15 * minute, host.state.today.ms["com.notes"])
    }

    @Test fun goingHomeEndsTheGraceSoVisitsCannotBeChained() {
        social(DailyLimit(opens = 1))
        open(insta, at(7, 12))
        repeat(3) { i ->
            open("com.launcher", at(7, 12, 1 + 2 * i))
            open(insta, at(7, 12, 1 + 2 * i, 50))
        }
        assertEquals(BlockKind.OPENS_LIMIT, host.blocks.first().second.reason.kind)
        assertEquals(1, host.state.today.opens[insta])
    }

    @Test fun aShareThroughTwoAppsKeepsTheGrace() {
        social(DailyLimit(opens = 1))
        open(insta, at(7, 12))
        open("com.android.intentresolver", at(7, 12, 0, 10))
        open("com.whatsapp", at(7, 12, 0, 12))
        open(insta, at(7, 12, 0, 20))
        assertTrue(host.blocks.isEmpty())
        assertEquals(1, host.state.today.opens[insta])
    }

    @Test fun aListStaysVisitedThroughAHopUntilTheGraceEnds() {
        social(DailyLimit(opens = 1))
        open(insta, at(7, 12))
        open("com.whatsapp", at(7, 12, 1))
        assertEquals(setOf(insta, "com.whatsapp"), controller.visiting)
        assertEquals(at(7, 12, 2) + 1, host.scheduled)
        host.time = at(7, 12, 2) + 1
        controller.onCheckDue()
        assertEquals(setOf("com.whatsapp"), controller.visiting)
        open(insta, at(7, 12, 3))
        assertEquals(BlockKind.OPENS_LIMIT, host.blocks.single().second.reason.kind)
        open("com.launcher", at(7, 12, 4))
        assertEquals(emptySet(), controller.visiting)
    }

    @Test fun homeAndTheScreenTurningOffEndTheVisit() {
        social(DailyLimit(opens = 2))
        open(insta, at(7, 12))
        open("com.whatsapp", at(7, 12, 0, 30))
        host.time = at(7, 12, 0, 40)
        controller.onScreenOff()
        assertEquals(setOf("com.whatsapp"), controller.visiting)
        host.time = at(7, 12, 0, 50)
        controller.onUnlocked()
        open(insta, at(7, 12, 0, 55))
        assertEquals(2, host.state.today.opens[insta])
    }
}
