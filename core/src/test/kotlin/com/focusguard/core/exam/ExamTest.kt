package com.focusguard.core.exam

import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.lock.Partner
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.RuntimeState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExamTest {
    private val hour = Lock.HOUR_MS
    private val t0 = 1_796_558_400_000L
    private val lock = Lock("l1", listIds = setOf("exam"), startedAt = t0, endsAt = t0 + 72 * hour)
    private val items = listOf(UninstallItem("com.a", "Alpha"), UninstallItem("com.b", "Beta"), UninstallItem("com.c", "Gamma"))
    private val exam = Exam("e1", lockId = "l1", listId = "exam", queue = items, keep = listOf("com.youtube"))
    private val running = RuntimeState(locks = listOf(lock))

    private fun started() = ExamMachine.begin(running, exam, t0)

    private fun status(s: RuntimeState) = s.exam?.queue?.map { it.status }

    @Test fun anExamNeedsItsLockToBeRunning() {
        assertNull(ExamMachine.begin(RuntimeState(), exam, t0).exam)
        val s = started()
        assertEquals(exam, ExamMachine.running(s, t0))
        assertNull(ExamMachine.running(s, t0 + 72 * hour))
        assertEquals(IntegrityKind.EXAM_STARTED, s.integrity.last().kind)
    }

    @Test fun theQueueAsksForOneAppAtATime() {
        var s = started()
        assertEquals("com.a", ExamMachine.next(s, t0)?.pkg)
        s = ExamMachine.waiting(s, "com.a")
        assertNull(ExamMachine.next(s, t0))
        s = ExamMachine.result(s, "com.a", "Alpha", UninstallOutcome.REMOVED, t0 + 1)
        assertEquals(listOf(VaultApp("com.a", "Alpha", t0 + 1)), s.vault)
        assertEquals("com.b", ExamMachine.next(s, t0)?.pkg)
        s = ExamMachine.result(ExamMachine.waiting(s, "com.b"), "com.b", "Beta", UninstallOutcome.CANCELLED, t0 + 2)
        assertEquals(true, s.exam?.paused)
        assertNull(ExamMachine.next(s, t0))
        s = ExamMachine.resume(s)
        assertEquals("com.c", ExamMachine.next(s, t0)?.pkg)
        s = ExamMachine.result(ExamMachine.waiting(s, "com.c"), "com.c", "Gamma", UninstallOutcome.FAILED, t0 + 3)
        assertEquals(listOf(UninstallStatus.REMOVED, UninstallStatus.SKIPPED, UninstallStatus.FAILED), status(s))
        assertNull(ExamMachine.next(s, t0))
        assertTrue(s.exam!!.queueDone)
        assertEquals(1, s.vault.size)
    }

    @Test fun stoppingSkipsWhatIsLeftIncludingTheAppAndroidIsAskingAbout() {
        val s = ExamMachine.stop(ExamMachine.waiting(started(), "com.a"))
        assertEquals(listOf(UninstallStatus.SKIPPED, UninstallStatus.SKIPPED, UninstallStatus.SKIPPED), status(s))
        assertTrue(s.exam!!.queueDone)
        val late = ExamMachine.result(s, "com.a", "Alpha", UninstallOutcome.REMOVED, t0)
        assertEquals(UninstallStatus.REMOVED, late.exam!!.queue[0].status)
        assertEquals(listOf("com.a"), late.vault.map { it.pkg })
        assertNull(ExamMachine.next(late, t0))
    }

    @Test fun afterAProcessDeathWaitingAppsAreCheckedAgainstWhatIsInstalled() {
        var s = ExamMachine.waiting(started(), "com.a")
        s = s.copy(exam = s.exam!!.copy(queue = s.exam.queue.map { if (it.pkg == "com.b") it.copy(status = UninstallStatus.WAITING) else it }))
        val installed = setOf("com.b")
        val reconciled = ExamMachine.reconcile(s, installed::contains, inFlight = emptySet(), now = t0 + 5)
        assertEquals(listOf(UninstallStatus.REMOVED, UninstallStatus.PENDING, UninstallStatus.REMOVED), status(reconciled))
        assertEquals(true, reconciled.exam?.paused)
        assertEquals(setOf("com.a", "com.c"), reconciled.vault.map { it.pkg }.toSet())
        val busy = ExamMachine.reconcile(s, { true }, inFlight = setOf("com.a", "com.b"), now = t0 + 5)
        assertEquals(s.exam, busy.exam)
    }

    @Test fun anAppRemovedAnotherWayCountsOnce() {
        var s = ExamMachine.removed(started(), "com.b", t0 + 7)
        s = ExamMachine.removed(s, "com.b", t0 + 8)
        assertEquals(UninstallStatus.REMOVED, s.exam!!.queue[1].status)
        assertEquals(listOf(VaultApp("com.b", "Beta", t0 + 7)), s.vault)
        assertEquals(s, ExamMachine.removed(s, "com.unrelated", t0))
    }

    @Test fun aReinstalledAppCanBeQueuedAgain() {
        var s = ExamMachine.result(ExamMachine.waiting(started(), "com.a"), "com.a", "Alpha", UninstallOutcome.REMOVED, t0)
        s = ExamMachine.stop(s)
        s = ExamMachine.enqueue(s, "com.a", "Alpha")
        assertEquals("com.a", ExamMachine.next(s, t0)?.pkg)
        s = ExamMachine.enqueue(s, "com.new", "New")
        assertEquals(UninstallItem("com.new", "New"), s.exam!!.queue.last())
        assertEquals(s, ExamMachine.enqueue(s, "com.new", "New"))
        assertNull(ExamMachine.enqueue(RuntimeState(), "com.a", "Alpha").exam)
    }

    @Test fun endingTheLockEarlyEndsTheExamButKeepsTheVault() {
        val s = ExamMachine.result(ExamMachine.waiting(started(), "com.a"), "com.a", "Alpha", UninstallOutcome.REMOVED, t0)
        val partnered = s.copy(partner = Partner("plain:AA==", "x", "y", pairedAt = t0))
        val emergency = LockMachine.requestEmergency(s, "l1", t0)
        val endings = listOf(
            LockMachine.guardianEnd(s, "l1", t0) to t0,
            LockMachine.recover(partnered, t0) to t0,
            LockMachine.tidy(s, t0 + 72 * hour) to t0 + 72 * hour,
            assertNotNull(LockMachine.useEmergency(emergency, "l1", t0 + 24 * hour)) to t0 + 24 * hour,
        )
        for ((ended, at) in endings) {
            assertNull(ExamMachine.running(ended, at))
            assertNull(ExamMachine.next(ended, at))
            assertEquals("e1", ExamMachine.ended(ended, at)?.id)
            assertNull(ExamMachine.clear(ended, "e1").exam)
            assertEquals(ended, ExamMachine.clear(ended, "other"))
            assertEquals(listOf("com.a"), ended.vault.map { it.pkg })
        }
        assertNull(ExamMachine.ended(s, t0))
        val late = ExamMachine.result(LockMachine.guardianEnd(ExamMachine.waiting(s, "com.b"), "l1", t0), "com.b", "Beta", UninstallOutcome.REMOVED, t0 + 9)
        assertEquals(listOf("com.a", "com.b"), late.vault.map { it.pkg })
    }

    @Test fun theExamListGetsAFreeName() {
        assertEquals("Exam", ExamMachine.listName(Config()))
        val taken = Config(blocklists = listOf(Blocklist("1", "Exam"), Blocklist("2", "Exam 2")))
        assertEquals("Exam 3", ExamMachine.listName(taken))
    }

    @Test fun reinstallsAreNoticedOnlyForLockedApps() {
        val config = Config(blocklists = listOf(Blocklist("exam", "Exam", apps = setOf("com.a"), services = setOf("instagram")), Blocklist("free", "Free", apps = setOf("com.z"))))
        val s = started()
        assertEquals(lock, ExamMachine.lockFor(s, config, "com.instagram.android", t0))
        assertEquals(lock, ExamMachine.lockFor(s, config, "com.a", t0))
        assertNull(ExamMachine.lockFor(s, config, "com.z", t0))
        assertNull(ExamMachine.lockFor(s, config, "com.a", t0 + 72 * hour))
        val noticed = ExamMachine.reinstalled(s, "Alpha", t0)
        assertEquals(IntegrityKind.APP_REINSTALLED, noticed.integrity.last().kind)
        assertEquals("Alpha", noticed.integrity.last().detail)
    }

    @Test fun theLongestLockIsNamedInAReinstallNotice() {
        val config = Config(blocklists = listOf(Blocklist("exam", "Exam", apps = setOf("com.a")), Blocklist("other", "Other", apps = setOf("com.a"))))
        val short = Lock("short", listIds = setOf("other"), startedAt = t0, endsAt = t0 + hour)
        val s = started().copy(locks = listOf(short, lock))
        assertEquals(lock, ExamMachine.lockFor(s, config, "com.a", t0))
        val open = Lock("open", listIds = setOf("other"), startedAt = t0, endsAt = null)
        assertEquals(open, ExamMachine.lockFor(s.copy(locks = listOf(lock, open)), config, "com.a", t0))
    }

    @Test fun appsReinstalledWhileNothingWatchedLeaveTheVaultAfterTheExam() {
        val s = ExamMachine.result(ExamMachine.waiting(started(), "com.a"), "com.a", "Alpha", UninstallOutcome.REMOVED, t0)
        val b = ExamMachine.result(ExamMachine.waiting(ExamMachine.resume(s), "com.b"), "com.b", "Beta", UninstallOutcome.REMOVED, t0)
        val installed = setOf("com.a", "com.c")
        assertEquals(listOf("com.a", "com.b"), ExamMachine.reconcile(b, installed::contains, emptySet(), t0).vault.map { it.pkg })
        val after = ExamMachine.clear(LockMachine.tidy(b, t0 + 72 * hour), "e1")
        assertEquals(listOf("com.b"), ExamMachine.reconcile(after, installed::contains, emptySet(), t0 + 73 * hour).vault.map { it.pkg })
    }

    @Test fun onlyAPausedUnlockedExamListIsReused() {
        val old = Blocklist("old", "Exam", enabled = false)
        val config = Config(blocklists = listOf(Blocklist("mine", "Exam"), old))
        assertEquals(old, ExamMachine.reusableList(config, emptySet()))
        assertNull(ExamMachine.reusableList(config, setOf("old")))
        assertNull(ExamMachine.reusableList(Config(blocklists = listOf(Blocklist("mine", "Exam"))), emptySet()))
    }

    @Test fun theVaultForgetsAppsReinstalledAfterTheExam() {
        val s = ExamMachine.result(ExamMachine.waiting(started(), "com.a"), "com.a", "Alpha", UninstallOutcome.REMOVED, t0)
        assertEquals(s.vault, ExamMachine.installedAgain(s, "com.a", t0).vault)
        val after = ExamMachine.clear(LockMachine.tidy(s, t0 + 72 * hour), "e1")
        assertTrue(ExamMachine.installedAgain(after, "com.a", t0 + 73 * hour).vault.isEmpty())
        assertTrue(ExamMachine.clearVault(after).vault.isEmpty())
        assertEquals(listOf<VaultApp>(), ExamMachine.forget(after, "com.a").vault)
    }
}
