package com.focusguard.core.enforce

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.policy.CompiledPolicy
import com.focusguard.core.policy.Essentials
import com.focusguard.core.policy.Verdict
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnforcementControllerTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(h: Int, m: Int = 0, s: Int = 0) =
        ZonedDateTime.of(LocalDateTime.of(2026, 12, 8, h, m, s), zone).toInstant().toEpochMilli()

    private class FakeHost(var time: Long) : EnforcementHost {
        override val ownPackage = "com.focusguard.app"
        val blocks = mutableListOf<String>()
        val counted = mutableListOf<String>()
        var scheduled: Long? = null
        var cancels = 0
        val transient = setOf("com.android.systemui", "com.keyboard")
        val nonActivityClasses = setOf("android.widget.FrameLayout")
        override fun now() = time
        override fun isTransient(pkg: String) = pkg in transient
        override fun isHome(pkg: String) = pkg == "com.launcher"
        override fun isActivityWindow(pkg: String, className: String?) = className !in nonActivityClasses
        override fun showBlock(pkg: String, block: Verdict.Block) { blocks += pkg }
        override fun scheduleCheck(atMs: Long) { scheduled = atMs }
        override fun cancelCheck() { scheduled = null; cancels++ }
        override fun onBlocked(pkg: String) { counted += pkg }
    }

    private var config = Config(
        blocklists = listOf(
            Blocklist("all", "Distractions", services = setOf("instagram")),
            Blocklist("work", "Work", apps = setOf("com.game"), activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(9 * 60, 17 * 60))))),
            Blocklist("oops", "Oops", apps = setOf("com.android.settings")),
        ),
    )
    private val essentials = Essentials.build("com.focusguard.app", setOf("com.launcher"))
    private val host = FakeHost(at(8))
    private val controller = EnforcementController(host) { CompiledPolicy.compile(config, essentials, zone) }

    @Test fun goingHomeClearsTheForegroundAppEvenWithANonActivityClass() {
        controller.onWindowStateChanged("com.game", "com.game.Main")
        assertEquals(at(9), host.scheduled)
        controller.onWindowStateChanged("com.launcher", "android.widget.FrameLayout")
        assertNull(controller.foreground)
        assertNull(host.scheduled)
        host.time = at(9)
        controller.onCheckDue()
        controller.onScreenOn()
        assertTrue(host.blocks.isEmpty(), "no phantom block after leaving the app")
    }

    @Test fun aNonActivityWindowOfAnotherAppKeepsTheForegroundApp() {
        controller.onWindowStateChanged("com.game", "com.game.Main")
        controller.onWindowStateChanged("com.chathead", "android.widget.FrameLayout")
        assertEquals("com.game", controller.foreground)
        assertEquals(at(9), host.scheduled)
    }

    @Test fun aBlockedAppStillInFrontIsBlockedAgainWithoutCountingTwice() {
        controller.onWindowStateChanged("com.instagram.android", "com.instagram.Main")
        assertEquals(listOf("com.instagram.android"), host.blocks)
        assertNull(controller.foreground)
        host.time += 2_000
        controller.onStillInFront("com.instagram.android")
        assertEquals(listOf("com.instagram.android", "com.instagram.android"), host.blocks, "a swallowed block screen is shown again")
        assertEquals(listOf("com.instagram.android"), host.counted, "the retry isn't a second block")
        controller.onStillInFront("com.launcher")
        controller.onStillInFront("com.focusguard.app")
        controller.onStillInFront("com.keyboard")
        controller.onStillInFront("com.game")
        assertEquals(2, host.blocks.size, "home, FocusGuard, transient and allowed apps are left alone")
        controller.onScreenOff()
        controller.onStillInFront("com.instagram.android")
        assertEquals(2, host.blocks.size, "nothing is re-checked with the screen off")
    }

    @Test fun anAllowedAppInFrontIsNotReCheckedOverTheTracker() {
        controller.onWindowStateChanged("com.game", "com.game.Main")
        controller.onStillInFront("com.instagram.android")
        assertTrue(host.blocks.isEmpty(), "only runs when nothing is known to be in front")
    }

    @Test fun blockedAppIsSentToTheBlockScreenOnce() {
        controller.onWindowStateChanged("com.instagram.android", "com.instagram.mainactivity.MainActivity")
        assertEquals(listOf("com.instagram.android"), host.blocks)
        assertEquals(listOf("com.instagram.android"), host.counted)
        assertNull(controller.foreground)
    }

    @Test fun aBurstOfEventsIsCountedOnceButAlwaysShowsTheBlockScreen() {
        repeat(3) { controller.onWindowStateChanged("com.instagram.android", null) }
        assertEquals(3, host.blocks.size)
        assertEquals(1, host.counted.size)
        host.time += EnforcementController.DEBOUNCE_MS
        controller.onWindowStateChanged("com.instagram.android", null)
        assertEquals(2, host.counted.size)
    }

    @Test fun essentialsAreNeverBlockedEvenIfListed() {
        controller.onWindowStateChanged("com.android.settings", "com.android.settings.SubSettings")
        assertTrue(host.blocks.isEmpty())
        assertEquals("com.android.settings", controller.foreground)
    }

    @Test fun allowedAppGetsOneTimerAtTheNextScheduleEdge() {
        controller.onWindowStateChanged("com.game", "com.game.Main")
        assertEquals("com.game", controller.foreground)
        assertEquals(at(9), host.scheduled)
        host.time = at(9)
        controller.onCheckDue()
        assertEquals(listOf("com.game"), host.blocks)
        assertNull(host.scheduled)
    }

    @Test fun appsWithoutSchedulesGetNoTimer() {
        controller.onWindowStateChanged("com.notes", "com.notes.Main")
        assertEquals("com.notes", controller.foreground)
        assertNull(host.scheduled)
    }

    @Test fun keyboardsAndSystemUiDoNotChangeTheForegroundApp() {
        controller.onWindowStateChanged("com.game", "com.game.Main")
        controller.onWindowStateChanged("com.keyboard", "android.inputmethodservice.SoftInputWindow")
        controller.onWindowStateChanged("com.android.systemui", null)
        assertEquals("com.game", controller.foreground)
        assertEquals(at(9), host.scheduled)
    }

    @Test fun nonActivityWindowsOfAllowedAppsAreIgnored() {
        controller.onWindowStateChanged("com.game", "com.game.Main")
        controller.onWindowStateChanged("com.overlay", "android.widget.FrameLayout")
        assertEquals("com.game", controller.foreground)
    }

    @Test fun ownWindowsCancelTimers() {
        controller.onWindowStateChanged("com.game", "com.game.Main")
        controller.onWindowStateChanged("com.focusguard.app", "com.focusguard.app.MainActivity")
        assertEquals("com.focusguard.app", controller.foreground)
        assertNull(host.scheduled)
        controller.onPolicyChanged()
        assertTrue(host.blocks.isEmpty())
    }

    @Test fun screenOffCancelsAndScreenOnReevaluates() {
        controller.onWindowStateChanged("com.game", "com.game.Main")
        controller.onScreenOff()
        assertNull(host.scheduled)
        host.time = at(10)
        controller.onCheckDue()
        assertTrue(host.blocks.isEmpty())
        controller.onScreenOn()
        assertEquals(listOf("com.game"), host.blocks)
    }

    @Test fun editingRulesTakesEffectOnTheAppInFront() {
        controller.onWindowStateChanged("com.notes", "com.notes.Main")
        assertTrue(host.blocks.isEmpty())
        config = config.copy(blocklists = config.blocklists + Blocklist("new", "New", apps = setOf("com.notes")))
        controller.onPolicyChanged()
        assertEquals(listOf("com.notes"), host.blocks)
    }

    @Test fun timerIsRescheduledWhileAllowed() {
        host.time = at(17, 30)
        config = config.copy(blocklists = listOf(
            Blocklist("ev", "Evening", apps = setOf("com.game"), activation = Activation.Scheduled(WeeklySchedule(ranges = listOf(TimeRange(18 * 60, 19 * 60))))),
        ))
        controller.onWindowStateChanged("com.game", "com.game.Main")
        assertEquals(at(18), host.scheduled)
        host.time = at(17, 59, 59)
        controller.onCheckDue()
        assertEquals(at(18), host.scheduled)
        assertTrue(host.blocks.isEmpty())
    }
}
