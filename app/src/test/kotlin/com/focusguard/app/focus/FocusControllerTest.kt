package com.focusguard.app.focus

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.StateStore
import com.focusguard.app.data.UsageLedger
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import com.focusguard.core.lock.Lock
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
import org.robolectric.annotation.Config as RobolectricConfig
import java.io.File
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35])
class FocusControllerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val minute = 60_000L
    private var clock = 1_796_558_400_000L
    private lateinit var states: StateStore
    private lateinit var configs: ConfigStore
    private lateinit var ledger: UsageLedger
    private lateinit var controller: FocusController
    private val config = Config(blocklists = listOf(Blocklist("d", "Distractions", services = setOf("instagram"))))

    @Before fun setUp() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        states = StateStore(StateStore.createStore(File(tmp.root, "state.json"), scope))
        configs = ConfigStore(ConfigStore.createStore(File(tmp.root, "config.json"), scope))
        ledger = UsageLedger(
            UsageLedger.historyStore(File(tmp.root, "usage.json"), scope),
            UsageLedger.todayStore(File(tmp.root, "today.json"), scope),
            scope, { ZoneId.of("UTC") }, { clock },
        )
        runBlocking { ledger.load().join() }
        controller = FocusController(context, states, configs, ledger, scope, clock = { clock }, zone = { ZoneId.of("UTC") })
    }

    @After fun tearDown() = scope.cancel()

    private fun session(): FocusSession? = runBlocking { states.state.first().session }

    private fun alarmAt(): Long? = shadowOf(context.getSystemService(AlarmManager::class.java)).peekNextScheduledAlarm()?.triggerAtMs

    private fun notifications() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun aLockedSessionCannotBeReplacedByANewOne() = runBlocking {
        val running = FocusSession("s1", clock, clock + 60 * minute, setOf("d"))
        states.update { it.copy(session = running, locks = listOf(Lock("k", sessionId = "s1", startedAt = clock, endsAt = running.endsAt, cooldownHours = 12))) }
        controller.start(FocusPrefs(minutes = 5), config, "") { "s2" }.join()
        assertEquals("s1", session()?.id)
    }

    @Test fun restoreWaitsForTheSavedClockBeforeEndingASession() = runBlocking {
        val running = FocusSession("s1", clock, clock + 60 * minute, setOf("d"))
        states.update { it.copy(session = running) }
        val gate = CompletableDeferred<Unit>()
        val cold = FocusController(
            context, states, configs, ledger, scope,
            clock = { if (gate.isCompleted) clock + minute else clock + 7 * 24 * 60 * minute }, zone = { ZoneId.of("UTC") }, ready = { gate.await() },
        )
        val job = cold.restore()
        gate.complete(Unit)
        job.join()
        assertEquals("s1", session()?.id)
    }

    @Test fun startingStoresTheSessionSetsOneAlarmAndShowsACountdown() = runBlocking {
        controller.start(FocusPrefs(minutes = 25), config, "Essay") { "s1" }.join()
        val s = assertNotNull(session())
        assertEquals(clock + 25 * minute, s.endsAt)
        assertEquals(setOf("d"), s.listIds)
        assertNull(s.allowedApps)
        assertEquals(s.endsAt, alarmAt())
        assertEquals(FocusPrefs(minutes = 25), configs.config.first().focus)
        val shown = notifications().single()
        assertTrue(shown.extras.getBoolean("android.chronometerCountDown"))
        assertEquals(s.endsAt, shown.`when`)
    }

    @Test fun focusTimeIsOnDiskAsSoonAsTheSessionEnds() = runBlocking {
        controller.start(FocusPrefs(minutes = 25), config, "") { "s1" }.join()
        clock += 25 * minute
        controller.onAlarm().join()
        assertTrue(File(tmp.root, "today.json").readText().contains("\"focusMs\":${25 * minute}"))
    }

    @Test fun stoppingEarlyCountsOnlyTheTimeSpent() = runBlocking {
        controller.start(FocusPrefs(minutes = 45, allowOnly = true, allowedApps = setOf("com.notion.id")), config, "") { "s1" }.join()
        assertEquals(setOf("com.notion.id"), session()?.allowedApps)
        clock += 10 * minute
        controller.extend(10).join()
        assertEquals(clock - 10 * minute + 55 * minute, session()?.endsAt)
        clock += 5 * minute
        controller.stop().join()
        assertNull(session())
        assertEquals(15 * minute, ledger.today()?.focusMs)
        assertTrue(notifications().isEmpty())
    }

    @Test fun theAlarmFinishesTheSessionAndSaysWellDone() = runBlocking {
        controller.start(FocusPrefs(minutes = 25), config, "Essay") { "s1" }.join()
        clock += 10 * minute
        controller.onAlarm().join()
        assertNotNull(session())
        clock += 20 * minute
        controller.onAlarm().join()
        assertNull(session())
        assertEquals(25 * minute, ledger.today()?.focusMs)
        val done = notifications().single()
        assertEquals("Focus session done", done.extras.getString("android.title"))
    }

    @Test fun anExpiredSessionIsClosedQuietlyOnRestore() = runBlocking {
        states.update { it.copy(session = FocusSession("old", clock - 60 * minute, clock - 30 * minute)) }
        controller.restore().join()
        assertNull(session())
        assertEquals(30 * minute, ledger.today()?.focusMs)
        assertTrue(notifications().isEmpty())
        states.update { it.copy(session = FocusSession("live", clock - minute, clock + 9 * minute)) }
        controller.restore().join()
        assertEquals(clock + 9 * minute, alarmAt())
        assertEquals(1, notifications().size)
    }

    @Test fun notificationTextSaysWhatIsBlockedAndWhenItEnds() {
        val s = FocusSession("f", 0, 45 * minute, allowedApps = setOf("a"), goal = "Essay")
        val (title, text) = FocusNotifications.ongoingText(s, 0, ZoneId.of("UTC"), true)
        assertEquals("Essay", title)
        assertEquals("Only your focus apps work · ends 00:45", text)
        assertEquals(
            "Focus session done" to "You stayed focused for 45 min on \"Essay\". Your apps are back.",
            FocusNotifications.doneText(s, 45 * minute),
        )
        assertEquals("Focus session", FocusNotifications.ongoingText(s.copy(goal = "", allowedApps = null), 0, ZoneId.of("UTC"), true).first)
    }
}
