package com.focusguard.core.lock

import com.focusguard.core.model.FocusSession
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.model.Window
import com.focusguard.core.partner.Secrets
import com.focusguard.core.partner.Totp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LockTest {
    private val hour = Lock.HOUR_MS
    private val minute = 60_000L
    private val t0 = 1_796_558_400_000L
    private val secret = "12345678901234567890".encodeToByteArray()
    private val iterations = 1_000

    private fun partner(pin: String? = "042917", recovery: String = "ABCD-EFGH-IJKL-MNOP"): Partner {
        val recoverySalt = Secrets.randomBytes(16)
        val pinSalt = Secrets.randomBytes(16)
        return Partner(
            sealedSecret = "sealed",
            recoveryHash = Secrets.b64(Secrets.hash(Secrets.normalizeRecovery(recovery), recoverySalt, iterations)),
            recoverySalt = Secrets.b64(recoverySalt),
            pinHash = pin?.let { Secrets.b64(Secrets.hash(it, pinSalt, iterations)) },
            pinSalt = pin?.let { Secrets.b64(pinSalt) },
            pairedAt = t0,
        )
    }

    private val day = Lock("l1", listIds = setOf("d"), startedAt = t0, endsAt = t0 + 24 * hour)

    @Test fun rateLimiterBacksOffAfterFiveWrongTries() {
        var a = Attempts()
        repeat(4) { a = RateLimiter.failed(a, t0) }
        assertTrue(RateLimiter.canTry(a, t0))
        a = RateLimiter.failed(a, t0)
        assertEquals(30_000, RateLimiter.waitMs(a, t0))
        a = RateLimiter.failed(a, t0 + 30_000)
        assertEquals(2 * minute, RateLimiter.waitMs(a, t0 + 30_000))
        a = RateLimiter.failed(a, t0 + 3 * minute)
        assertEquals(10 * minute, RateLimiter.waitMs(a, t0 + 3 * minute))
        a = RateLimiter.failed(a, t0 + 13 * minute)
        assertEquals(30 * minute, RateLimiter.waitMs(a, t0 + 13 * minute))
        a = RateLimiter.failed(a, t0 + 43 * minute)
        assertEquals(30 * minute, RateLimiter.waitMs(a, t0 + 43 * minute))
        assertEquals(Attempts(), RateLimiter.succeeded())
        val quiet = RateLimiter.failed(Attempts(failures = 4, lastFailureAt = t0), t0 + 16 * minute)
        assertEquals(1, quiet.failures)
    }

    @Test fun startingALockChecksItsShape() {
        val s = LockMachine.start(RuntimeState(), day, t0)
        assertEquals(listOf(day), s.locks)
        assertEquals(IntegrityKind.LOCK_STARTED, s.integrity.single().kind)
        assertFailsWith<IllegalArgumentException> { LockMachine.start(RuntimeState(), day.copy(endsAt = t0), t0) }
        assertFailsWith<IllegalArgumentException> { LockMachine.start(RuntimeState(), day.copy(endsAt = null), t0) }
        assertFailsWith<IllegalArgumentException> { LockMachine.start(RuntimeState(), day.copy(cooldownHours = 5), t0) }
        val open = LockMachine.start(RuntimeState(partner = partner()), day.copy(endsAt = null), t0)
        assertTrue(LockMachine.active(open, t0 + 1_000 * hour).isNotEmpty())
    }

    @Test fun locksScopeListsSessionsAndStrictDnsUntilTheyEnd() {
        val session = FocusSession("f", t0, t0 + hour)
        val sessionLock = Lock("l2", sessionId = "f", startedAt = t0, endsAt = t0 + hour, strictDns = false)
        val s = RuntimeState(session = session, locks = listOf(day, sessionLock))
        assertEquals(setOf("d"), LockMachine.lockedLists(s, t0))
        assertEquals(day, LockMachine.lockOf(s, "d", t0))
        assertNull(LockMachine.lockOf(s, "x", t0))
        assertEquals(sessionLock, LockMachine.sessionLock(s, t0))
        assertNull(LockMachine.sessionLock(s, t0 + hour))
        assertTrue(LockMachine.strictDns(s, t0))
        assertFalse(LockMachine.strictDns(s, t0 + 24 * hour))
        val tidied = LockMachine.tidy(s, t0 + 2 * hour)
        assertEquals(listOf(day), tidied.locks)
        assertEquals(IntegrityKind.LOCK_ENDED, tidied.integrity.single().kind)
        assertEquals(tidied, LockMachine.tidy(tidied, t0 + 2 * hour))
    }

    @Test fun extendingALockedSessionExtendsItsLock() {
        val sessionLock = Lock("s", sessionId = "f", startedAt = t0, endsAt = t0 + hour, cooldownHours = 12, strictDns = false)
        val s = RuntimeState(locks = listOf(sessionLock))
        assertEquals(t0 + 2 * hour, LockMachine.extendSession(s, "f", t0 + 2 * hour, t0).locks.single().endsAt)
        assertEquals(s, LockMachine.extendSession(s, "f", t0 + hour / 2, t0))
        assertEquals(s, LockMachine.extendSession(s, "other", t0 + 2 * hour, t0))
        assertEquals(s, LockMachine.extendSession(s, "f", t0 + 3 * hour, t0 + 2 * hour))
    }

    @Test fun theEmergencyExitWorksOnlyAfterTheCooldown() {
        var s = RuntimeState(locks = listOf(day))
        assertNull(LockMachine.useEmergency(s, "l1", t0))
        s = LockMachine.requestEmergency(s, "l1", t0)
        assertEquals(t0 + 24 * hour, s.locks.single().emergencyReadyAt)
        assertEquals(s, LockMachine.requestEmergency(s, "l1", t0 + hour))
        assertNull(LockMachine.useEmergency(s, "l1", t0 + 23 * hour))
        val cancelled = LockMachine.cancelEmergency(s, "l1", t0 + hour)
        assertNull(cancelled.locks.single().emergencyAt)
        val ended = LockMachine.useEmergency(s, "l1", t0 + 24 * hour)
        assertTrue(ended!!.locks.isEmpty())
        assertEquals(
            listOf(IntegrityKind.EMERGENCY_REQUESTED, IntegrityKind.EMERGENCY_USED),
            ended.integrity.map { it.kind },
        )
        assertEquals(t0 + 24 * hour, LockMachine.nextEvent(s, t0))
        assertNull(LockMachine.useEmergency(s, "missing", t0))
    }

    @Test fun aGuardianCanEndALockOrGiveABreak() {
        val two = day.copy(listIds = setOf("d", "g"))
        var s = RuntimeState(locks = listOf(two), partner = partner())
        s = LockMachine.guardianBreak(s, "l1", setOf("g", "other"), 15, t0)
        assertEquals(mapOf("g" to Window(t0, t0 + 15 * minute)), LockMachine.breakWindows(s, t0))
        assertEquals(t0 + 15 * minute, LockMachine.nextEvent(s, t0))
        val whole = LockMachine.guardianBreak(s, "l1", emptySet(), 30, t0)
        assertEquals(setOf("d", "g"), LockMachine.breakWindows(whole, t0).keys)
        assertEquals(t0 + 30 * minute, LockMachine.breakWindows(whole, t0).getValue("g").end)
        assertFailsWith<IllegalArgumentException> { LockMachine.guardianBreak(s, "l1", emptySet(), 45, t0) }
        assertTrue(LockMachine.tidy(s, t0 + 16 * minute).breaks.isEmpty())
        val ended = LockMachine.guardianEnd(s, "l1", t0)
        assertTrue(ended.locks.isEmpty() && ended.breaks.isEmpty())
        assertEquals(IntegrityKind.GUARDIAN_UNLOCKED, ended.integrity.last().kind)
        val recovered = LockMachine.recover(s, t0)
        assertNull(recovered.partner)
        assertTrue(recovered.locks.isEmpty())
        val many = (1..150).fold(RuntimeState()) { acc, i -> LockMachine.record(acc, IntegrityEvent(i.toLong(), IntegrityKind.CLOCK_CHANGED)) }
        assertEquals(LockMachine.MAX_EVENTS, many.integrity.size)
        assertEquals(51L, many.integrity.first().at)
    }

    @Test fun removingTheGuardianEndsOnlyTheLocksThatWaitForThem() {
        val open = Lock("open", listIds = setOf("g"), startedAt = t0, endsAt = null)
        var s = RuntimeState(locks = listOf(day, open), partner = partner(), attempts = Attempts(failures = 3, lastFailureAt = t0))
        s = LockMachine.guardianBreak(s, "open", emptySet(), 15, t0)
        val removed = LockMachine.removeGuardian(s, t0 + minute)
        assertNull(removed.partner)
        assertEquals(listOf(day), removed.locks)
        assertTrue(removed.breaks.isEmpty())
        assertEquals(Attempts(), removed.attempts)
        assertEquals(IntegrityKind.GUARDIAN_REMOVED, removed.integrity.last().kind)
        assertEquals(setOf("d"), LockMachine.lockedLists(removed, t0 + minute))
    }

    @Test fun aSessionLockCoversTheListsOfItsSession() {
        val session = FocusSession("f", t0, t0 + hour, listIds = setOf("d", "s"))
        val locked = Lock("s1", sessionId = "f", startedAt = t0, endsAt = t0 + hour, cooldownHours = 12)
        val s = RuntimeState(session = session, locks = listOf(locked))
        assertEquals(setOf("d", "s"), LockMachine.lockedLists(s, t0))
        assertEquals(locked, LockMachine.lockOf(s, "s", t0))
        assertEquals(emptySet(), LockMachine.lockedLists(s.copy(session = session.copy(id = "other")), t0))
        assertEquals(emptySet(), LockMachine.lockedLists(s, t0 + hour))
    }

    @Test fun aBreakWithNothingToOpenChangesNothing() {
        val sessionLock = Lock("s1", sessionId = "f", startedAt = t0, endsAt = t0 + hour, cooldownHours = 12)
        val s = RuntimeState(locks = listOf(sessionLock))
        assertEquals(s, LockMachine.guardianBreak(s, "s1", emptySet(), 15, t0))
        val other = RuntimeState(locks = listOf(day))
        assertEquals(other, LockMachine.guardianBreak(other, "l1", setOf("not-locked"), 15, t0))
    }

    @Test fun aLockThatWouldEndInThePastCannotStart() {
        assertFalse(LockMachine.canStart(RuntimeState(), day.copy(endsAt = t0), t0))
        assertFalse(LockMachine.canStart(RuntimeState(), day.copy(endsAt = null), t0))
        assertFalse(LockMachine.canStart(RuntimeState(), day.copy(cooldownHours = 5), t0))
        assertTrue(LockMachine.canStart(RuntimeState(partner = partner()), day.copy(endsAt = null), t0))
        assertTrue(LockMachine.canStart(RuntimeState(), day, t0))
    }

    @Test fun theEmergencyExitIsAnnouncedOnceEvenWhenTheAlarmIsLate() {
        var s = LockMachine.requestEmergency(RuntimeState(locks = listOf(day.copy(endsAt = t0 + 72 * hour))), "l1", t0)
        val readyAt = t0 + 24 * hour
        assertTrue(LockMachine.emergencyDue(s, readyAt - 1).isEmpty())
        assertEquals(listOf("l1"), LockMachine.emergencyDue(s, readyAt + 5_000).map { it.id })
        s = LockMachine.markEmergencyNotified(s, setOf("l1"))
        assertTrue(LockMachine.emergencyDue(s, readyAt + 10_000).isEmpty())
        s = LockMachine.requestEmergency(LockMachine.cancelEmergency(s, "l1", readyAt + hour), "l1", readyAt + hour)
        assertTrue(LockMachine.emergencyDue(s, readyAt + 2 * hour).isEmpty())
        assertEquals(listOf("l1"), LockMachine.emergencyDue(s, readyAt + 25 * hour).map { it.id })
    }

    @Test fun guardianCodesWorkAgainstTheWallClockWhenTrustedTimeLags() {
        val p = partner()
        val wall = 1_234_567_890_000L
        val trusted = wall - 6 * hour
        val code = Totp.code(secret, Totp.step(wall))
        assertEquals(CodeCheck.TotpCode(Totp.step(wall)), GuardianCheck.check(p, secret, Attempts(), code, trusted, iterations, wall = wall))
        val old = Totp.code(secret, Totp.step(trusted))
        assertEquals(CodeCheck.TotpCode(Totp.step(trusted)), GuardianCheck.check(p, secret, Attempts(), old, trusted, iterations, wall = wall))
        assertIs<CodeCheck.Wrong>(GuardianCheck.check(p.copy(lastStep = Totp.step(wall)), secret, Attempts(), code, trusted, iterations, wall = wall))
    }

    @Test fun anAllDigitRecoveryCodeStillWorks() {
        val p = partner(recovery = "2345-6723-4567-2345")
        assertEquals(CodeCheck.RecoveryCode, GuardianCheck.check(p, secret, Attempts(), "2345 6723 4567 2345", t0, iterations))
    }

    @Test fun guardianCodesAreCheckedWithReplayProtectionAndBackoff() {
        val p = partner()
        val t = 1_234_567_890_000L
        val code = Totp.code(secret, Totp.step(t))
        val ok = GuardianCheck.check(p, secret, Attempts(), code, t, iterations)
        assertEquals(CodeCheck.TotpCode(Totp.step(t)), ok)
        assertIs<CodeCheck.Wrong>(GuardianCheck.check(p.copy(lastStep = Totp.step(t)), secret, Attempts(), code, t, iterations))
        assertEquals(CodeCheck.PinCode, GuardianCheck.check(p, secret, Attempts(), "042917", t, iterations))
        assertEquals(CodeCheck.RecoveryCode, GuardianCheck.check(p, secret, Attempts(), "abcd efgh ijkl mnop", t, iterations))
        val wrongRecovery = GuardianCheck.check(p, secret, Attempts(), "ABCD-EFGH-IJKL-MNOQ", t, iterations)
        assertEquals(1, (wrongRecovery as CodeCheck.Wrong).attempts.failures)
        val wrong = GuardianCheck.check(p.copy(pinHash = null, pinSalt = null), secret, Attempts(), "042917", t, iterations)
        assertEquals(1, (wrong as CodeCheck.Wrong).attempts.failures)
        assertEquals(CodeCheck.Wait(30_000), GuardianCheck.check(p, secret, Attempts(5, t + 30_000, t), code, t, iterations))
        assertEquals(CodeCheck.NoGuardian, GuardianCheck.check(null, secret, Attempts(), code, t, iterations))
        assertIs<CodeCheck.Wrong>(GuardianCheck.check(p, null, Attempts(), code, t, iterations))
    }
}
