package com.focusguard.core.lock

import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.model.CustomDns
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChangeClassifierTest {
    private val nineToFive = WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(TimeRange(9 * 60, 17 * 60)))
    private val list = Blocklist("d", "Distractions", apps = setOf("com.game"), services = setOf("instagram", "youtube"), domains = setOf("x.com"))
    private val before = Config(blocklists = listOf(list, Blocklist("free", "Free", apps = setOf("com.a"))), alwaysAllowed = setOf("com.bank"))

    private fun check(after: Config, locked: Set<String> = setOf("d"), anyLock: Boolean = true) = ChangeClassifier.loosening(before, after, locked, anyLock)

    private fun edit(change: (Blocklist) -> Blocklist?) =
        before.copy(blocklists = before.blocklists.mapNotNull { if (it.id == "d") change(it) else it })

    @Test fun aLockedListThatIsPausedStillCannotBeWeakened() {
        val paused = before.copy(blocklists = before.blocklists.map { if (it.id == "d") it.copy(enabled = false) else it })
        val weaker = paused.copy(blocklists = paused.blocklists.map { if (it.id == "d") it.copy(activation = Activation.Scheduled(nineToFive)) else it })
        assertEquals(listOf("makes \"Distractions\" block less"), ChangeClassifier.loosening(paused, weaker, setOf("d"), true))
    }

    @Test fun tighteningAndHarmlessEditsAreFree() {
        assertTrue(check(edit { it.copy(name = "Renamed", apps = it.apps + "com.more", domains = it.domains + "y.com") }).isEmpty())
        assertTrue(check(before.copy(blocklists = before.blocklists + Blocklist("n", "New"))).isEmpty())
        assertTrue(check(before.remove("free")).isEmpty())
        assertTrue(check(before.copy(alwaysAllowed = emptySet())).isEmpty())
    }

    @Test fun looseningALockedListIsCaught() {
        assertEquals(listOf("deletes \"Distractions\""), check(edit { null }))
        assertEquals(listOf("pauses \"Distractions\""), check(edit { it.copy(enabled = false) }))
        assertEquals(listOf("removes Instagram, apps, x.com from \"Distractions\""), check(edit { it.copy(services = setOf("youtube"), apps = emptySet(), domains = emptySet()) }))
        assertEquals(listOf("makes \"Distractions\" block less"), check(edit { it.copy(activation = Activation.Scheduled(nineToFive)) }))
        assertTrue(check(edit { it.copy(enabled = false) }, locked = emptySet(), anyLock = false).isEmpty())
    }

    @Test fun globalLooseningIsCaughtWhileAnyLockRuns() {
        assertEquals(listOf("adds apps that are never blocked"), check(before.copy(alwaysAllowed = setOf("com.bank", "com.game"))))
        assertEquals(listOf("turns website blocking off"), check(before.copy(webBlocking = false)))
        assertTrue(check(before.copy(webBlocking = false), locked = setOf("free")).isEmpty())
        assertTrue(check(before.copy(alwaysAllowed = setOf("com.bank", "com.game")), locked = emptySet(), anyLock = false).isEmpty())
    }

    @Test fun leavingCustomDnsIsLooseningWhileAnyLockRuns() {
        val family = before.copy(customDns = CustomDns(listOf("10.0.0.53")))
        assertEquals(listOf("changes your custom DNS"), ChangeClassifier.loosening(family, before, emptySet(), anyLock = true))
        assertEquals(listOf("changes your custom DNS"), ChangeClassifier.loosening(family, family.copy(customDns = CustomDns(listOf("10.0.0.54"))), emptySet(), anyLock = true))
        assertEquals(listOf("changes your custom DNS"), ChangeClassifier.loosening(family, family.copy(customDns = CustomDns()), emptySet(), anyLock = true))
        assertTrue(ChangeClassifier.loosening(before, family, emptySet(), anyLock = true).isEmpty(), "adding custom DNS during a lock is fine")
        assertEquals(listOf("turns website blocking off"), ChangeClassifier.loosening(family, family.copy(webBlocking = false), emptySet(), anyLock = true))
        assertTrue(ChangeClassifier.loosening(before, family, setOf("d"), anyLock = true).isEmpty())
        assertTrue(ChangeClassifier.loosening(family, before, emptySet(), anyLock = false).isEmpty())
    }

    @Test fun stoppingNotificationHidingIsLooseningWhileAnyLockRuns() {
        val hiding = before.copy(hideNotifications = true)
        assertEquals(listOf("stops hiding notifications from blocked apps"), ChangeClassifier.loosening(hiding, before, emptySet(), anyLock = true))
        assertTrue(ChangeClassifier.loosening(hiding, before, emptySet(), anyLock = false).isEmpty())
        assertTrue(ChangeClassifier.loosening(before, hiding, setOf("d"), anyLock = true).isEmpty())
    }

    @Test fun activationsAreComparedByWhatTheyBlock() {
        val every = WeeklySchedule(WeeklySchedule.ALL_DAYS, listOf(TimeRange(8 * 60, 18 * 60)))
        assertFalse(ChangeClassifier.weaker(Activation.Scheduled(nineToFive), Activation.Always))
        assertFalse(ChangeClassifier.weaker(Activation.Scheduled(nineToFive), Activation.Scheduled(every)))
        assertTrue(ChangeClassifier.weaker(Activation.Scheduled(every), Activation.Scheduled(nineToFive)))
        assertTrue(ChangeClassifier.weaker(Activation.Always, Activation.Limited(DailyLimit(minutes = 10))))
        assertTrue(ChangeClassifier.weaker(Activation.Scheduled(every), Activation.Limited(DailyLimit(minutes = 10))))
        val limit = DailyLimit(minutes = 30, opens = 5, hours = every)
        assertFalse(ChangeClassifier.looser(limit, limit.copy(minutes = 15, opens = 3, hours = nineToFive)))
        assertTrue(ChangeClassifier.looser(limit, limit.copy(minutes = 45)))
        assertTrue(ChangeClassifier.looser(limit, limit.copy(minutes = null)))
        assertTrue(ChangeClassifier.looser(limit, limit.copy(opens = 6)))
        assertTrue(ChangeClassifier.looser(limit, limit.copy(hours = null)))
        assertTrue(ChangeClassifier.looser(limit.copy(hours = nineToFive), limit))
        assertFalse(ChangeClassifier.looser(DailyLimit(minutes = 30), DailyLimit(minutes = 30, opens = 2)))
    }

    @Test fun leavingAccessibilityDuringAProtectedLockIsLoosening() {
        val after = before.copy(appBlocking = com.focusguard.core.model.AppBlocking.USAGE_ACCESS)
        assertEquals(
            listOf("switches app blocking to Usage access, which can't protect FocusGuard's settings"),
            ChangeClassifier.loosening(before, after, setOf("d"), anyLock = true, protectedLock = true),
        )
        assertTrue(ChangeClassifier.loosening(before, after, setOf("d"), anyLock = true, protectedLock = false).isEmpty())
        assertTrue(ChangeClassifier.loosening(after, before, setOf("d"), anyLock = true, protectedLock = true).isEmpty())
    }

    @Test fun duringAnyLockSwitchingToAnEngineThatIsNotSetUpIsLoosening() {
        val usage = before.copy(appBlocking = com.focusguard.core.model.AppBlocking.USAGE_ACCESS)
        assertEquals(
            listOf("switches app blocking to Accessibility before it's set up, which stops blocking apps"),
            ChangeClassifier.loosening(usage, before, emptySet(), anyLock = true, engineReady = false),
        )
        assertEquals(
            listOf("switches app blocking to Usage access before it's set up, which stops blocking apps"),
            ChangeClassifier.loosening(before, usage, emptySet(), anyLock = true, engineReady = false),
        )
        assertTrue(ChangeClassifier.loosening(before, usage, emptySet(), anyLock = true, engineReady = true).isEmpty())
        assertTrue(ChangeClassifier.loosening(before, usage, emptySet(), anyLock = false, engineReady = false).isEmpty())
        assertEquals(1, ChangeClassifier.loosening(before, usage, setOf("d"), anyLock = true, protectedLock = true, engineReady = false).size)
    }

    @Test fun notesNeverCountAsLoosening() {
        assertTrue(check(edit { it.withNote("Finish the essay first") }).isEmpty())
    }
}
