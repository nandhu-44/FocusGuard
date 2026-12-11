package com.focusguard.core.lock

import com.focusguard.core.model.RuntimeState
import com.focusguard.core.model.Window
import com.focusguard.core.partner.Secrets
import com.focusguard.core.partner.Totp

object LockMachine {
    const val MAX_EVENTS = 100
    val BREAK_MINUTES = listOf(15, 30)

    fun active(state: RuntimeState, now: Long): List<Lock> = state.locks.filter { it.isActiveAt(now) }

    fun scope(state: RuntimeState, lock: Lock): Set<String> {
        val session = state.session
        return if (lock.sessionId != null && session != null && lock.sessionId == session.id) lock.listIds + session.listIds else lock.listIds
    }

    fun lockedLists(state: RuntimeState, now: Long): Set<String> = active(state, now).flatMapTo(HashSet()) { scope(state, it) }

    fun lockOf(state: RuntimeState, listId: String, now: Long): Lock? =
        active(state, now).filter { listId in scope(state, it) }.maxByOrNull { it.endsAt ?: Long.MAX_VALUE }

    fun sessionLock(state: RuntimeState, now: Long): Lock? {
        val session = state.session ?: return null
        return active(state, now).firstOrNull { it.sessionId == session.id }
    }

    fun strictDns(state: RuntimeState, now: Long): Boolean = active(state, now).any { it.strictDns }

    fun guarded(state: RuntimeState, now: Long): Lock? = active(state, now).filter { it.guard }.maxByOrNull { it.endsAt ?: Long.MAX_VALUE }

    fun breakWindows(state: RuntimeState, now: Long): Map<String, Window> {
        val live = active(state, now).mapTo(HashSet()) { it.id }
        val out = HashMap<String, Window>()
        state.breaks.filter { it.lockId in live && now < it.endsAt }.forEach { b ->
            b.listIds.forEach { id ->
                val current = out[id]
                if (current == null || b.endsAt > current.end) out[id] = Window(b.startedAt, b.endsAt)
            }
        }
        return out
    }

    fun canStart(state: RuntimeState, lock: Lock, now: Long): Boolean =
        (lock.endsAt == null || lock.endsAt > now) && (lock.endsAt != null || state.partner != null) && lock.cooldownHours in Lock.COOLDOWNS

    fun emergencyDue(state: RuntimeState, now: Long): List<Lock> = active(state, now).filter { it.emergencyReady(now) && !it.emergencyNotified }

    fun markEmergencyNotified(state: RuntimeState, lockIds: Set<String>): RuntimeState =
        if (lockIds.isEmpty()) state else state.copy(locks = state.locks.map { if (it.id in lockIds) it.copy(emergencyNotified = true) else it })

    fun start(state: RuntimeState, lock: Lock, now: Long): RuntimeState {
        require(lock.endsAt == null || lock.endsAt > now) { "a lock must end in the future" }
        require(lock.endsAt != null || state.partner != null) { "an open-ended lock needs a guardian" }
        require(lock.cooldownHours in Lock.COOLDOWNS) { "unknown cooldown ${lock.cooldownHours}" }
        return record(state.copy(locks = state.locks + lock), IntegrityEvent(now, IntegrityKind.LOCK_STARTED, lock.id))
    }

    fun tidy(state: RuntimeState, now: Long): RuntimeState {
        val (live, ended) = state.locks.partition { it.isActiveAt(now) }
        val liveIds = live.mapTo(HashSet()) { it.id }
        val breaks = state.breaks.filter { it.lockId in liveIds && now < it.endsAt }
        if (ended.isEmpty() && breaks.size == state.breaks.size) return state
        return ended.fold(state.copy(locks = live, breaks = breaks)) { s, lock ->
            record(s, IntegrityEvent(lock.endsAt ?: now, IntegrityKind.LOCK_ENDED, lock.id))
        }
    }

    fun extendSession(state: RuntimeState, sessionId: String, endsAt: Long, now: Long): RuntimeState {
        val lock = state.locks.firstOrNull { it.sessionId == sessionId && it.isActiveAt(now) } ?: return state
        val current = lock.endsAt ?: return state
        return if (endsAt > current) replace(state, lock.copy(endsAt = endsAt)) else state
    }

    fun requestEmergency(state: RuntimeState, lockId: String, now: Long): RuntimeState {
        val lock = state.locks.firstOrNull { it.id == lockId && it.isActiveAt(now) } ?: return state
        if (lock.emergencyAt != null) return state
        return record(replace(state, lock.copy(emergencyAt = now, emergencyNotified = false)), IntegrityEvent(now, IntegrityKind.EMERGENCY_REQUESTED, lockId))
    }

    fun cancelEmergency(state: RuntimeState, lockId: String, now: Long): RuntimeState {
        val lock = state.locks.firstOrNull { it.id == lockId && it.emergencyAt != null } ?: return state
        return record(replace(state, lock.copy(emergencyAt = null, emergencyNotified = false)), IntegrityEvent(now, IntegrityKind.EMERGENCY_CANCELLED, lockId))
    }

    fun useEmergency(state: RuntimeState, lockId: String, now: Long): RuntimeState? {
        val lock = state.locks.firstOrNull { it.id == lockId } ?: return null
        if (!lock.emergencyReady(now)) return null
        return record(remove(state, lockId), IntegrityEvent(now, IntegrityKind.EMERGENCY_USED, lockId))
    }

    fun guardianEnd(state: RuntimeState, lockId: String, now: Long): RuntimeState =
        record(remove(state, lockId), IntegrityEvent(now, IntegrityKind.GUARDIAN_UNLOCKED, lockId))

    fun guardianBreak(state: RuntimeState, lockId: String, listIds: Set<String>, minutes: Int, now: Long): RuntimeState {
        val lock = state.locks.firstOrNull { it.id == lockId && it.isActiveAt(now) } ?: return state
        require(minutes in BREAK_MINUTES) { "unknown break length $minutes" }
        val scope = if (listIds.isEmpty()) lock.listIds else listIds intersect lock.listIds
        if (scope.isEmpty()) return state
        val pause = LockBreak(lockId, scope, now, now + minutes * 60_000L)
        return record(state.copy(breaks = state.breaks + pause), IntegrityEvent(now, IntegrityKind.GUARDIAN_BREAK, "$minutes"))
    }

    fun removeGuardian(state: RuntimeState, now: Long): RuntimeState {
        val waiting = state.locks.filter { it.endsAt == null }.mapTo(HashSet()) { it.id }
        val left = state.copy(
            locks = state.locks.filterNot { it.id in waiting },
            breaks = state.breaks.filterNot { it.lockId in waiting },
            partner = null,
            attempts = Attempts(),
        )
        return record(left, IntegrityEvent(now, IntegrityKind.GUARDIAN_REMOVED))
    }

    fun recover(state: RuntimeState, now: Long): RuntimeState = record(
        state.copy(locks = emptyList(), breaks = emptyList(), partner = null, attempts = Attempts()),
        IntegrityEvent(now, IntegrityKind.RECOVERY_USED),
    )

    fun nextEvent(state: RuntimeState, now: Long): Long? {
        val times = buildList {
            active(state, now).forEach { lock ->
                lock.endsAt?.let(::add)
                lock.emergencyReadyAt?.let(::add)
            }
            state.breaks.forEach { add(it.endsAt) }
        }
        return times.filter { it > now }.minOrNull()
    }

    fun record(state: RuntimeState, event: IntegrityEvent): RuntimeState =
        state.copy(integrity = (state.integrity + event).takeLast(MAX_EVENTS))

    private fun replace(state: RuntimeState, lock: Lock) = state.copy(locks = state.locks.map { if (it.id == lock.id) lock else it })

    private fun remove(state: RuntimeState, lockId: String) =
        state.copy(locks = state.locks.filterNot { it.id == lockId }, breaks = state.breaks.filterNot { it.lockId == lockId })
}

sealed interface CodeCheck {
    data class TotpCode(val step: Long) : CodeCheck

    data object PinCode : CodeCheck

    data object RecoveryCode : CodeCheck

    data class Wrong(val attempts: Attempts) : CodeCheck

    data class Wait(val ms: Long) : CodeCheck

    data object NoGuardian : CodeCheck
}

object GuardianCheck {
    private const val MIN_RECOVERY_LENGTH = 12

    fun check(
        partner: Partner?,
        secret: ByteArray?,
        attempts: Attempts,
        code: String,
        now: Long,
        iterations: Int = Secrets.PIN_ITERATIONS,
        wall: Long = now,
    ): CodeCheck {
        if (partner == null) return CodeCheck.NoGuardian
        if (!RateLimiter.canTry(attempts, now)) return CodeCheck.Wait(RateLimiter.waitMs(attempts, now))
        val recovery = Secrets.normalizeRecovery(code)
        if (recovery.length >= MIN_RECOVERY_LENGTH) {
            val salt = Secrets.unb64(partner.recoverySalt)
            val hash = Secrets.unb64(partner.recoveryHash)
            if (salt != null && hash != null && Secrets.matches(recovery, salt, hash, iterations)) return CodeCheck.RecoveryCode
            return CodeCheck.Wrong(RateLimiter.failed(attempts, now))
        }
        if (secret != null) {
            val step = Totp.matchStep(secret, code, now, after = partner.lastStep)
                ?: if (wall != now) Totp.matchStep(secret, code, wall, after = partner.lastStep) else null
            step?.let { return CodeCheck.TotpCode(it) }
        }
        val pinSalt = partner.pinSalt?.let(Secrets::unb64)
        val pinHash = partner.pinHash?.let(Secrets::unb64)
        val pin = code.trim()
        if (pinSalt != null && pinHash != null && Secrets.isValidPin(pin) && Secrets.matches(pin, pinSalt, pinHash, iterations)) {
            return CodeCheck.PinCode
        }
        return CodeCheck.Wrong(RateLimiter.failed(attempts, now))
    }
}
