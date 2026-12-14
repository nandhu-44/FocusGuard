package com.focusguard.app.lock

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.StateStore
import com.focusguard.app.time.ClockService
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.FocusSession
import com.focusguard.core.partner.Base32
import com.focusguard.core.partner.Totp
import com.focusguard.core.time.ClockAnchor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertContentEquals
import java.security.ProviderException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LockControllerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val hour = Lock.HOUR_MS
    private var clock = 1_796_558_400_000L
    private var wall: Long? = null
    private var stopped = 0
    private lateinit var states: StateStore
    private lateinit var configs: ConfigStore
    private lateinit var controller: LockController

    @Before fun setUp() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        states = StateStore(StateStore.createStore(File(tmp.root, "state.json"), scope))
        configs = ConfigStore(ConfigStore.createStore(File(tmp.root, "config.json"), scope))
        controller = LockController(
            context, states, configs, PlainSealer(), scope,
            now = { clock }, toWall = { it }, anchor = { null }, stopSession = { stopped++ }, iterations = 1_000,
            ui = Dispatchers.Unconfined, wall = { wall ?: clock },
        )
        runBlocking { configs.update { it.copy(blocklists = listOf(Blocklist("d", "Distractions", services = setOf("instagram")))) } }
    }

    @After fun tearDown() = scope.cancel()

    private fun state() = runBlocking { states.state.first() }

    private fun alarmAt(): Long? = shadowOf(context.getSystemService(AlarmManager::class.java)).peekNextScheduledAlarm()?.triggerAtMs

    private fun pair(pin: String? = null): Pair<ByteArray, String> = runBlocking {
        val pairing = controller.newPairing("Pixel")
        assertTrue(pairing.uri.startsWith("otpauth://totp/FocusGuard:Pixel?secret="))
        assertContentEquals(pairing.secret, Base32.decode(pairing.key))
        assertNull(controller.confirmPairing(pairing, "000000", pin).takeIf { Totp.code(pairing.secret, Totp.step(clock)) != "000000" })
        val recovery = assertNotNull(controller.confirmPairing(pairing, Totp.code(pairing.secret, Totp.step(clock)), pin))
        pairing.secret to recovery
    }

    private fun lock(endsAt: Long? = clock + 24 * hour) = runBlocking {
        controller.createLock(setOf("d"), null, endsAt, 24, true, "l1").join()
    }

    @Test fun pairingStoresASealedSecretAndShowsTheRecoveryCodeOnce() = runBlocking {
        val (secret, recovery) = pair(pin = "042917")
        val partner = assertNotNull(state().partner)
        assertContentEquals(secret, PlainSealer().open(partner.sealedSecret))
        assertTrue(partner.hasPin)
        assertTrue(Regex("[A-Z2-7]{4}(-[A-Z2-7]{4}){3}").matches(recovery))
        assertEquals(IntegrityKind.GUARDIAN_ADDED, state().integrity.last().kind)
        val again = controller.newPairing("Pixel")
        assertNull(controller.confirmPairing(again, Totp.code(again.secret, Totp.step(clock)), null))
    }

    @Test fun aLockSetsOneAlarmAndEndsOnTimeWithANotice() = runBlocking {
        lock()
        assertEquals(clock + 24 * hour, alarmAt())
        controller.requestEmergency("l1").join()
        assertEquals(clock + 24 * hour, alarmAt())
        clock += 24 * hour
        controller.onAlarm().join()
        assertTrue(state().locks.isEmpty())
        val texts = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.title") }
        assertTrue("Your lock ended" in texts, "$texts")
    }

    @Test fun theEmergencyExitNeedsTheWholeWait() = runBlocking {
        lock(endsAt = clock + 7 * 24 * hour)
        controller.requestEmergency("l1").join()
        clock += 23 * hour
        controller.useEmergency("l1").join()
        assertEquals(1, state().locks.size)
        clock += hour
        controller.onAlarm().join()
        val titles = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.title") }
        assertTrue("Emergency exit is ready" in titles, "$titles")
        controller.useEmergency("l1").join()
        assertTrue(state().locks.isEmpty())
        assertEquals(IntegrityKind.EMERGENCY_USED, state().integrity.last().kind)
    }

    @Test fun guardianCodesEndLocksOnceAndGiveBreaks() = runBlocking {
        val (secret, _) = pair(pin = "042917")
        lock()
        val code = Totp.code(secret, Totp.step(clock) + 1)
        assertEquals(GuardianResult.Done, controller.withGuardian(code, GuardianAction.Break("l1", emptySet(), 15)))
        assertEquals(clock + 15 * 60_000L, state().breaks.single().endsAt)
        assertIs<GuardianResult.Wrong>(controller.withGuardian(code, GuardianAction.EndLock("l1")))
        assertEquals(GuardianResult.Done, controller.withGuardian("042917", GuardianAction.EndLock("l1")))
        assertTrue(state().locks.isEmpty())
        assertEquals(0, state().attempts.failures)
    }

    @Test fun wrongCodesBackOffAndAreLogged() = runBlocking {
        pair()
        lock()
        repeat(4) { assertIs<GuardianResult.Wrong>(controller.withGuardian("111111", GuardianAction.EndLock("l1"))) }
        val fifth = controller.withGuardian("111111", GuardianAction.EndLock("l1"))
        assertEquals(GuardianResult.Wrong(0, 30_000), fifth)
        assertEquals(GuardianResult.Wait(30_000), controller.withGuardian("111111", GuardianAction.EndLock("l1")))
        assertTrue(state().integrity.any { it.kind == IntegrityKind.WRONG_CODES })
        assertEquals(1, state().locks.size)
    }

    @Test fun theRecoveryCodeEndsEverything() = runBlocking {
        val (_, recovery) = pair()
        lock(endsAt = null)
        assertEquals(GuardianResult.Recovered, controller.withGuardian(recovery.lowercase(), GuardianAction.EndLock("l1")))
        assertNull(state().partner)
        assertTrue(state().locks.isEmpty())
        assertEquals(GuardianResult.NoGuardian, controller.withGuardian("123456", GuardianAction.EndLock("l1")))
    }

    @Test fun aCodeCanLetALooseningChangeThroughOrEndALockedSession() = runBlocking {
        val (secret, _) = pair()
        lock()
        val save = GuardianAction.SaveConfig { config -> config.setEnabled("d", false) }
        assertIs<GuardianResult.Wrong>(controller.withGuardian(Totp.code(secret, Totp.step(clock)), save))
        assertEquals(GuardianResult.Done, controller.withGuardian(Totp.code(secret, Totp.step(clock) + 1), save))
        assertEquals(false, configs.config.first().blocklist("d")?.enabled)
        states.update { it.copy(session = FocusSession("f", clock, clock + hour), locks = it.locks + Lock("s", sessionId = "f", startedAt = clock, endsAt = clock + hour, cooldownHours = 12)) }
        clock += 30_000
        assertEquals(GuardianResult.Done, controller.withGuardian(Totp.code(secret, Totp.step(clock) + 1), GuardianAction.StopSession))
        assertEquals(1, stopped)
        assertTrue(state().locks.none { it.id == "s" })
    }

    @Test fun aGuardianCanBeRemovedFreelyOnlyWithoutALock() = runBlocking {
        pair()
        lock()
        controller.removeGuardianWithoutLock().join()
        assertNotNull(state().partner)
        clock += 25 * hour
        controller.restore().join()
        controller.removeGuardianWithoutLock().join()
        assertNull(state().partner)
        controller.record(IntegrityKind.CLOCK_CHANGED).join()
        assertTrue(state().integrity.none { it.kind == IntegrityKind.CLOCK_CHANGED })
    }

    @Test fun restoreWaitsForTheSavedClockBeforeEndingLocks() = runBlocking {
        lock()
        val trusted = clock + hour
        val jumped = clock + 7 * 24 * hour
        val gate = CompletableDeferred<Unit>()
        val cold = LockController(
            context, states, configs, PlainSealer(), scope,
            now = { if (gate.isCompleted) trusted else jumped }, toWall = { it }, anchor = { null }, stopSession = {},
            iterations = 1_000, ui = Dispatchers.Unconfined, ready = { gate.await() },
        )
        val job = cold.restore()
        gate.complete(Unit)
        job.join()
        assertEquals(listOf("l1"), state().locks.map { it.id })
    }

    @Test fun aLockThatWouldEndInThePastIsIgnoredInsteadOfCrashing() = runBlocking {
        val job = controller.createLock(setOf("d"), null, clock - 1, 24, true, "late")
        job.join()
        assertFalse(job.isCancelled)
        assertTrue(state().locks.isEmpty())
    }

    @Test fun lockingAPausedListTurnsItOn() = runBlocking {
        configs.update { it.setEnabled("d", false) }
        lock()
        assertEquals(true, configs.config.first().blocklist("d")?.enabled)
    }

    @Test fun aLateAlarmStillAnnouncesTheEmergencyExitOnlyOnce() = runBlocking {
        lock(endsAt = clock + 7 * 24 * hour)
        controller.requestEmergency("l1").join()
        val manager = shadowOf(context.getSystemService(NotificationManager::class.java))
        clock += 24 * hour + 5_000
        controller.onAlarm().join()
        assertEquals(listOf("Emergency exit is ready"), manager.allNotifications.map { it.extras.getString("android.title") })
        context.getSystemService(NotificationManager::class.java).cancelAll()
        clock += 60_000
        controller.onAlarm().join()
        assertTrue(manager.allNotifications.isEmpty())
    }

    @Test fun endingASessionLockAlsoEndsTheSession() = runBlocking {
        val (secret, recovery) = pair()
        states.update { it.copy(session = FocusSession("f", clock, clock + hour), locks = it.locks + Lock("s", sessionId = "f", startedAt = clock, endsAt = clock + hour, cooldownHours = 12)) }
        assertEquals(GuardianResult.Done, controller.withGuardian(Totp.code(secret, Totp.step(clock) + 1), GuardianAction.EndLock("s")))
        assertEquals(1, stopped)
        states.update { it.copy(session = FocusSession("g", clock, clock + hour), locks = it.locks + Lock("t", sessionId = "g", startedAt = clock, endsAt = clock + hour, cooldownHours = 12)) }
        assertEquals(GuardianResult.Recovered, controller.withGuardian(recovery, GuardianAction.StopSession))
        assertEquals(2, stopped)
    }

    @Test fun guardianCodesFollowTheWallClockWhenTrustedTimeLagsAfterAReboot() = runBlocking {
        val (secret, _) = pair()
        lock()
        wall = clock + 6 * hour
        assertEquals(GuardianResult.Done, controller.withGuardian(Totp.code(secret, Totp.step(wall!!)), GuardianAction.EndLock("l1")))
        assertTrue(state().locks.isEmpty())
    }

    @Test fun aBrokenKeystoreFallsBackInsteadOfThrowing() {
        val broken = object : SecretSealer {
            override fun seal(bytes: ByteArray): String = throw ProviderException("keystore")
            override fun open(sealed: String): ByteArray = throw ProviderException("keystore")
        }
        val sealer = FallbackSealer(broken, PlainSealer())
        val sealed = assertNotNull(sealer.seal(byteArrayOf(4, 5)))
        assertContentEquals(byteArrayOf(4, 5), sealer.open(sealed))
    }

    @Test fun shutdownSavesTheClockEvenIfItMovedLittle() = runBlocking {
        var current = ClockAnchor(clock, 1_000, 3)
        val saving = LockController(
            context, states, configs, PlainSealer(), scope,
            now = { clock }, toWall = { it }, anchor = { current }, stopSession = {}, iterations = 1_000, ui = Dispatchers.Unconfined,
        )
        saving.createLock(setOf("d"), null, clock + hour, 24, true, "l1").join()
        current = ClockAnchor(clock + 60_000, 61_000, 3)
        saving.persistClock().join()
        assertEquals(clock, state().clock?.wallMs)
        saving.persistClock(force = true).join()
        assertEquals(clock + 60_000, state().clock?.wallMs)
    }

    @Test fun theKeystoreFallsBackToAPlainSealWhereItIsMissing() {
        val sealer = FallbackSealer(KeystoreSealer(), PlainSealer())
        val sealed = assertNotNull(sealer.seal(byteArrayOf(1, 2, 3)))
        assertContentEquals(byteArrayOf(1, 2, 3), sealer.open(sealed))
        assertNull(PlainSealer().open("ks1:x:y"))
        assertNull(KeystoreSealer().open("plain:AQID"))
    }

    @Test fun theClockServiceReadsBootCountAndNetworkTime() {
        Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 7)
        Settings.Global.putInt(context.contentResolver, Settings.Global.AUTO_TIME, 0)
        val service = ClockService(context)
        assertEquals(false, service.autoTime())
        val first = service.trusted()
        assertEquals(7, first.anchor.bootCount)
        service.restore(first.anchor.copy(wallMs = first.anchor.wallMs - hour))
        assertEquals(first.anchor.wallMs - hour, service.anchor?.wallMs)
        service.followWall()
        assertTrue(service.anchor!!.wallMs >= first.anchor.wallMs)
    }

    @Test fun releaseAdminFiresOnlyWhenTheLastGuardedLockEnds() = runBlocking {
        var released = 0
        val managed = LockController(
            context, states, configs, PlainSealer(), scope,
            now = { clock }, toWall = { it }, anchor = { null }, stopSession = {},
            iterations = 1_000, ui = Dispatchers.Unconfined, wall = { wall ?: clock },
            releaseAdmin = { released++ },
        )
        val (_, recovery) = pair()
        managed.restore().join()
        assertEquals(0, released)
        managed.createLock(setOf("d"), null, clock + hour, 24, true, "plain", guard = false).join()
        clock += hour
        managed.onAlarm().join()
        assertEquals(0, released)
        managed.createLock(setOf("d"), null, clock + hour, 24, true, "g1", guard = true).join()
        managed.createLock(setOf("d"), null, clock + 4 * hour, 24, true, "g2", guard = true).join()
        clock += hour
        managed.onAlarm().join()
        assertEquals(0, released)
        clock += 3 * hour
        managed.onAlarm().join()
        assertEquals(1, released)
        managed.createLock(setOf("d"), null, clock + 25 * hour, 24, true, "g3", guard = true).join()
        managed.requestEmergency("g3").join()
        clock += 24 * hour
        managed.useEmergency("g3").join()
        assertEquals(2, released)
        managed.createLock(setOf("d"), null, clock + 2 * hour, 24, true, "g4", guard = true).join()
        clock += 3 * hour
        managed.restore().join()
        assertEquals(3, released)
        managed.createLock(setOf("d"), null, clock + 2 * hour, 24, true, "g5", guard = true).join()
        assertEquals(GuardianResult.Recovered, managed.withGuardian(recovery, GuardianAction.EndLock("g5")))
        assertEquals(4, released)
    }
}
