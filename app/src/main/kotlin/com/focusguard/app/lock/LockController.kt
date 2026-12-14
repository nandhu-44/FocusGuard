package com.focusguard.app.lock

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.StateStore
import com.focusguard.app.system.Alarms
import com.focusguard.core.lock.Attempts
import com.focusguard.core.lock.CodeCheck
import com.focusguard.core.lock.GuardianCheck
import com.focusguard.core.lock.IntegrityEvent
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.lock.Partner
import com.focusguard.core.lock.RateLimiter
import com.focusguard.core.model.Config
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.partner.Base32
import com.focusguard.core.partner.Secrets
import com.focusguard.core.partner.Totp
import com.focusguard.core.time.ClockAnchor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

sealed interface GuardianAction {
    data class EndLock(val lockId: String) : GuardianAction

    data class Break(val lockId: String, val listIds: Set<String>, val minutes: Int) : GuardianAction

    data object RemoveGuardian : GuardianAction

    class SaveConfig(val transform: (Config) -> Config) : GuardianAction

    data object StopSession : GuardianAction
}

sealed interface GuardianResult {
    data object Done : GuardianResult

    data object Recovered : GuardianResult

    data class Wrong(val triesLeft: Int, val waitMs: Long) : GuardianResult

    data class Wait(val ms: Long) : GuardianResult

    data object NoGuardian : GuardianResult
}

class Pairing(val secret: ByteArray, val uri: String, val key: String)

class LockController(
    private val context: Context,
    private val stateStore: StateStore,
    private val configStore: ConfigStore,
    private val sealer: SecretSealer,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val toWall: (Long) -> Long,
    private val anchor: () -> ClockAnchor?,
    private val stopSession: suspend () -> Unit,
    private val onChanged: () -> Unit = {},
    private val iterations: Int = Secrets.PIN_ITERATIONS,
    private val ui: CoroutineContext = Dispatchers.Main,
    private val wall: () -> Long = System::currentTimeMillis,
    private val ready: suspend () -> Unit = {},
    private val settle: suspend () -> Unit = {},
    private val releaseAdmin: () -> Unit = {},
) {
    private val mutex = Mutex()

    fun createLock(listIds: Set<String>, sessionId: String?, endsAt: Long?, cooldownHours: Int, strictDns: Boolean, id: String, guard: Boolean = false): Job = scope.launch {
        ready()
        var started = false
        update { s ->
            val start = now()
            val lock = Lock(id, listIds, sessionId, start, endsAt, cooldownHours, strictDns, guard = guard)
            if (!LockMachine.canStart(s, lock, start)) return@update s
            started = true
            LockMachine.start(s, lock, start).copy(clock = anchor() ?: s.clock)
        }
        if (!started) return@launch
        if (listIds.isNotEmpty()) configStore.update { config -> listIds.fold(config) { c, listId -> if (c.blocklist(listId)?.enabled == false) c.setEnabled(listId, true) else c } }
        afterChange()
    }

    fun extendSession(sessionId: String, endsAt: Long): Job = scope.launch {
        ready()
        update { LockMachine.extendSession(it, sessionId, endsAt, now()) }
        afterChange()
    }

    fun requestEmergency(lockId: String): Job = scope.launch {
        ready()
        update { LockMachine.requestEmergency(it, lockId, now()) }
        afterChange()
    }

    fun cancelEmergency(lockId: String): Job = scope.launch {
        ready()
        update { LockMachine.cancelEmergency(it, lockId, now()) }
        afterChange()
    }

    fun useEmergency(lockId: String): Job = scope.launch {
        ready()
        var stop = false
        val before = stateStore.state.first()
        val at = now()
        val after = update { state ->
            val lock = state.locks.firstOrNull { it.id == lockId }
            val next = LockMachine.useEmergency(state, lockId, at) ?: return@update state
            stop = lock?.sessionId != null && lock.sessionId == state.session?.id
            next
        }
        if (stop) stopSession()
        maybeReleaseAdmin(before, after, at)
        afterChange()
    }

    suspend fun withGuardian(code: String, action: GuardianAction): GuardianResult = mutex.withLock {
        ready()
        val state = stateStore.state.first()
        val at = now()
        val partner = state.partner ?: return GuardianResult.NoGuardian
        val check = withContext(Dispatchers.Default) {
            GuardianCheck.check(partner, sealer.open(partner.sealedSecret), state.attempts, code, at, iterations, wall())
        }
        when (check) {
            CodeCheck.NoGuardian -> GuardianResult.NoGuardian
            is CodeCheck.Wait -> GuardianResult.Wait(check.ms)
            is CodeCheck.Wrong -> {
                update { s ->
                    val next = s.copy(attempts = check.attempts)
                    if (check.attempts.failures == RateLimiter.FREE_TRIES) LockMachine.record(next, IntegrityEvent(at, IntegrityKind.WRONG_CODES)) else next
                }
                GuardianResult.Wrong((RateLimiter.FREE_TRIES - check.attempts.failures).coerceAtLeast(0), RateLimiter.waitMs(check.attempts, at))
            }
            CodeCheck.RecoveryCode -> {
                var stop = action == GuardianAction.StopSession
                val after = update { s ->
                    if (LockMachine.sessionLock(s, at) != null) stop = true
                    LockMachine.recover(s, at)
                }
                if (stop) stopSession()
                maybeReleaseAdmin(state, after, at)
                afterChange()
                GuardianResult.Recovered
            }
            is CodeCheck.TotpCode, CodeCheck.PinCode -> {
                val step = (check as? CodeCheck.TotpCode)?.step
                var stop = false
                val after = update { s ->
                    val trusted = s.copy(attempts = Attempts(), partner = s.partner?.let { p -> step?.let { p.copy(lastStep = it) } ?: p })
                    when (action) {
                        is GuardianAction.EndLock -> {
                            if (LockMachine.sessionLock(trusted, at)?.id == action.lockId) stop = true
                            LockMachine.guardianEnd(trusted, action.lockId, at)
                        }
                        is GuardianAction.Break -> LockMachine.guardianBreak(trusted, action.lockId, action.listIds, action.minutes, at)
                        GuardianAction.RemoveGuardian -> LockMachine.removeGuardian(trusted, at)
                        is GuardianAction.SaveConfig -> LockMachine.record(trusted, IntegrityEvent(at, IntegrityKind.GUARDIAN_UNLOCKED, "edit"))
                        GuardianAction.StopSession -> {
                            stop = true
                            val sessionLock = LockMachine.sessionLock(trusted, at)
                            if (sessionLock == null) trusted else LockMachine.guardianEnd(trusted, sessionLock.id, at)
                        }
                    }
                }
                if (action is GuardianAction.SaveConfig) configStore.update(action.transform)
                if (stop) stopSession()
                maybeReleaseAdmin(state, after, at)
                afterChange()
                GuardianResult.Done
            }
        }
    }

    fun newPairing(account: String): Pairing {
        val secret = Secrets.randomBytes(Totp.SECRET_BYTES)
        return Pairing(secret, Totp.uri(secret, account), Base32.encode(secret).chunked(4).joinToString(" "))
    }

    suspend fun confirmPairing(pairing: Pairing, code: String, pin: String?): String? = mutex.withLock {
        ready()
        val at = now()
        val step = Totp.matchStep(pairing.secret, code, at) ?: Totp.matchStep(pairing.secret, code, wall()) ?: return null
        val sealed = sealer.seal(pairing.secret) ?: return null
        val recovery = Secrets.newRecoveryCode()
        val partner = withContext(Dispatchers.Default) {
            val recoverySalt = Secrets.randomBytes(Secrets.SALT_BYTES)
            val pinSalt = Secrets.randomBytes(Secrets.SALT_BYTES)
            val validPin = pin?.takeIf(Secrets::isValidPin)
            Partner(
                sealedSecret = sealed,
                recoveryHash = Secrets.b64(Secrets.hash(Secrets.normalizeRecovery(recovery), recoverySalt, iterations)),
                recoverySalt = Secrets.b64(recoverySalt),
                pinHash = validPin?.let { Secrets.b64(Secrets.hash(it, pinSalt, iterations)) },
                pinSalt = validPin?.let { Secrets.b64(pinSalt) },
                lastStep = step,
                pairedAt = at,
            )
        }
        var added = false
        update { s ->
            if (s.partner != null) return@update s
            added = true
            LockMachine.record(s.copy(partner = partner, attempts = Attempts()), IntegrityEvent(at, IntegrityKind.GUARDIAN_ADDED))
        }
        if (added) recovery else null
    }

    fun removeGuardianWithoutLock(): Job = scope.launch {
        ready()
        update { s ->
            val at = now()
            if (s.partner == null || LockMachine.active(s, at).isNotEmpty()) s else LockMachine.removeGuardian(s, at)
        }
        afterChange()
    }

    fun record(kind: IntegrityKind, detail: String = "", onlyWhileLocked: Boolean = true): Job = scope.launch {
        ready()
        update { s ->
            val at = now()
            if (onlyWhileLocked && LockMachine.active(s, at).isEmpty()) s else LockMachine.record(s, IntegrityEvent(at, kind, detail))
        }
    }

    fun persistClock(force: Boolean = false): Job = scope.launch {
        ready()
        val current = anchor() ?: return@launch
        update { s ->
            val saved = s.clock
            val moved = force || saved == null || saved.bootCount != current.bootCount || abs(saved.wallMs - current.wallMs) > CLOCK_SAVE_MS
            if (moved && s.locks.isNotEmpty()) s.copy(clock = current) else s
        }
    }

    fun onAlarm(): Job = scope.launch {
        ready()
        val before = stateStore.state.first()
        val at = now()
        var due = emptyList<Lock>()
        val after = update { s ->
            val tidied = LockMachine.tidy(s, at)
            due = LockMachine.emergencyDue(tidied, at)
            LockMachine.markEmergencyNotified(tidied, due.mapTo(HashSet()) { it.id })
        }
        val ended = before.locks.filter { lock -> after.locks.none { it.id == lock.id } }
        val examWithVault = before.exam?.lockId?.takeIf { before.vault.isNotEmpty() }
        val plain = ended.filter { it.id != examWithVault }
        if (plain.isNotEmpty()) LockNotifications.ended(context, plain.size)
        if (due.isNotEmpty()) LockNotifications.emergencyReady(context)
        maybeReleaseAdmin(before, after, at)
        persistClock().join()
        afterChange()
    }

    fun restore(): Job = scope.launch {
        ready()
        val before = stateStore.state.first()
        val at = now()
        val after = update { LockMachine.tidy(it, at) }
        maybeReleaseAdmin(before, after, at)
        afterChange()
    }

    private fun maybeReleaseAdmin(before: RuntimeState, after: RuntimeState, at: Long) {
        val endedGuarded = before.locks.any { it.guard && after.locks.none { live -> live.id == it.id } }
        if (endedGuarded && LockMachine.guarded(after, at) == null) releaseAdmin()
    }

    private suspend fun update(transform: (RuntimeState) -> RuntimeState): RuntimeState = stateStore.update(transform)

    private suspend fun afterChange() {
        val state = stateStore.state.first()
        val next = LockMachine.nextEvent(state, now())
        if (next == null) Alarms.cancel(context, alarmIntent()) else Alarms.setExact(context, toWall(next), alarmIntent())
        withContext(ui) { onChanged() }
        settle()
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, 2, Intent(context, LockAlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CLOCK_SAVE_MS = 5 * 60_000L
    }
}

class LockAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as FocusGuardApp).graph
        val result = goAsync()
        graph.lockController.onAlarm().invokeOnCompletion { result.finish() }
    }
}
