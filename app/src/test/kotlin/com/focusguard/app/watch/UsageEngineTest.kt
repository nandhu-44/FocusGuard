package com.focusguard.app.watch

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.MainViewModel
import com.focusguard.app.enforce.BlockActivity
import com.focusguard.app.enforce.BlockerService
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.model.AppBlocking
import com.focusguard.core.model.Blocklist
import com.focusguard.core.policy.BlockKind
import com.focusguard.core.policy.BlockReason
import com.focusguard.core.policy.Verdict
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UsageEngineTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val graph = (app as FocusGuardApp).graph
    private val block = Verdict.Block(BlockReason("d", "Distractions", BlockKind.LIST), null)

    @Before fun grantUsageAccess() {
        shadowOf(app).grantPermissions(Manifest.permission.PACKAGE_USAGE_STATS)
    }

    private fun idleUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            check(System.currentTimeMillis() < deadline) { "timed out waiting until $what" }
            Thread.sleep(10)
        }
    }

    private fun useUsageAccess(lists: List<Blocklist> = listOf(Blocklist("d", "Distractions", services = setOf("instagram")))) = runBlocking {
        withTimeout(5_000) {
            graph.configStore.update { it.copy(onboardingDone = true, appBlocking = AppBlocking.USAGE_ACCESS, blocklists = lists) }
            graph.configStore.config.first { it.appBlocking == AppBlocking.USAGE_ACCESS }
        }
    }

    private fun startedActivities(): List<Intent> = generateSequence { shadowOf(app).nextStartedActivity }.toList()

    @Test fun aBlockedAppSeenInUsageEventsOpensTheBlockScreen() {
        useUsageAccess(listOf(Blocklist("d", "Distractions", apps = setOf("com.example.blocked"))))
        idleUntil("the policy watches the app") { "com.example.blocked" in graph.policyRepository.policy.value.watchedPackages }
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        assertTrue(AppWatchService.running.value)
        val worker = shadowOf(service.watcher.looper!!)
        worker.idle()
        assertTrue(service.watcher.polling)
        startedActivities()
        shadowOf(app.getSystemService(UsageStatsManager::class.java)).addEvent("com.example.blocked", System.currentTimeMillis(), UsageEvents.Event.ACTIVITY_RESUMED)
        var opened = false
        repeat(10) {
            if (opened) return@repeat
            worker.idleFor(Duration.ofSeconds(1))
            repeat(5) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            opened = startedActivities().any { it.component?.className == BlockActivity::class.java.name && it.getStringExtra("pkg") == "com.example.blocked" }
        }
        assertTrue(opened, "the block screen opens")
        service.onDestroy()
    }

    @Test fun anAppAlreadyOpenWhenTheWatcherStartsIsCaughtByTheColdLookback() {
        useUsageAccess(listOf(Blocklist("d", "Distractions", apps = setOf("com.example.alreadyopen"))))
        idleUntil("the policy watches the app") { "com.example.alreadyopen" in graph.policyRepository.policy.value.watchedPackages }
        shadowOf(app.getSystemService(UsageStatsManager::class.java)).addEvent("com.example.alreadyopen", System.currentTimeMillis() - 12 * 60_000L, UsageEvents.Event.ACTIVITY_RESUMED)
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        shadowOf(service.watcher.looper!!).idle()
        var seen = emptyList<Intent>()
        idleUntil("the block screen opens") {
            seen = seen + startedActivities()
            seen.any { it.component?.className == BlockActivity::class.java.name }
        }
        service.onDestroy()
    }

    @Test fun pollingStopsWhenTheScreenTurnsOffAndResumesOnUnlock() {
        useUsageAccess()
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        shadowOf(service.watcher.looper!!).idle()
        assertTrue(service.watcher.polling)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        idleUntil("polling pauses") { !service.watcher.polling }
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        idleUntil("polling resumes") { service.watcher.polling }
        service.onDestroy()
    }

    @Test fun switchingBackToAccessibilityStopsTheWatcher() {
        useUsageAccess()
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        idleUntil("it starts") { AppWatchService.running.value }
        runBlocking { graph.configStore.update { it.copy(appBlocking = AppBlocking.ACCESSIBILITY) } }
        idleUntil("it stops itself") { shadowOf(service).isStoppedBySelf }
        service.onDestroy()
        assertFalse(AppWatchService.running.value)
    }

    @Test fun aHeldBackBlockScreenFallsBackToANotification() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(NotificationManager::class.java)
        val launcher = BlockLauncher(app, ackMs = 200)
        launcher.show("com.instagram.android", block)
        launcher.show("com.instagram.android", block)
        val starts = startedActivities().filter { it.component?.className == BlockActivity::class.java.name }
        assertEquals(1, starts.size, "a second block while the first waits for its screen is dropped")
        assertTrue(starts.single().getLongExtra(BlockActivity.EXTRA_TOKEN, 0L) > 0)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertTrue(BlockAcks.heldBack.value)
        assertNotNull(shadowOf(manager).getNotification(WatchNotifications.NUDGE_ID))
        launcher.dispose()
    }

    @Test fun withoutNotificationPermissionTheNudgeIsSkippedQuietly() {
        val launcher = BlockLauncher(app, ackMs = 200)
        launcher.show("com.instagram.android", block)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertTrue(BlockAcks.heldBack.value)
        assertNull(shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(WatchNotifications.NUDGE_ID))
        launcher.dispose()
    }

    @Test fun aBlockScreenThatOpensClearsTheHeldBackWarning() {
        val launcher = BlockLauncher(app, ackMs = 200)
        launcher.show("com.instagram.android", block)
        val token = startedActivities().single { it.component?.className == BlockActivity::class.java.name }.getLongExtra(BlockActivity.EXTRA_TOKEN, 0L)
        BlockAcks.ack(token)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertFalse(BlockAcks.heldBack.value)
        assertNull(shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(WatchNotifications.NUDGE_ID))
        launcher.dispose()
    }

    @Test fun theWatcherStartsOnlyWhenUsageAccessIsChosen() {
        runBlocking { graph.configStore.update { it.copy(onboardingDone = true, appBlocking = AppBlocking.ACCESSIBILITY) } }
        idleUntil("the controller settles") { !graph.watchController.wanted }
        generateSequence { shadowOf(app).nextStartedService }.toList()
        useUsageAccess()
        idleUntil("the watcher is wanted") { graph.watchController.wanted }
        val started = generateSequence { shadowOf(app).nextStartedService }.toList()
        assertTrue(started.any { it.component?.className == AppWatchService::class.java.name })
    }

    @Test fun choosingUsageAccessMakesTheAccessibilityBlockerStepAsideWithoutATamperEntry() {
        runBlocking {
            withTimeout(5_000) {
                graph.awaitClock()
                val now = graph.now()
                graph.configStore.update { it.copy(onboardingDone = true, appBlocking = AppBlocking.ACCESSIBILITY) }
                graph.stateStore.update { it.copy(locks = listOf(Lock("l", startedAt = now - 1_000, endsAt = now + Lock.HOUR_MS)), integrity = emptyList()) }
                graph.runtime.first { state -> state?.locks?.isNotEmpty() == true }
            }
        }
        val service = Robolectric.setupService(BlockerService::class.java)
        BlockerService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
        idleUntil("the blocker runs") { BlockerService.running.value }
        val vm = MainViewModel(graph)
        val ui = vm.viewModelScope.launch { vm.state.collect {} }
        vm.setAppBlocking(AppBlocking.USAGE_ACCESS)
        idleUntil("the blocker steps aside") { !BlockerService.running.value }
        service.onDestroy()
        idleUntil("the engine change is logged") { graph.runtime.value?.integrity?.any { it.kind == IntegrityKind.ENGINE_CHANGED } == true }
        val kinds = graph.runtime.value!!.integrity.map { it.kind }
        assertFalse(IntegrityKind.BLOCKER_STOPPED in kinds, "an intentional switch is not tampering")
        assertEquals("Usage access", graph.runtime.value!!.integrity.last { it.kind == IntegrityKind.ENGINE_CHANGED }.detail)
        ui.cancel()
    }

    @Test fun leavingAccessibilityDuringAProtectedLockNeedsTheGuardian() {
        runBlocking {
            withTimeout(5_000) {
                graph.awaitClock()
                val now = graph.now()
                graph.configStore.update { it.copy(onboardingDone = true, appBlocking = AppBlocking.ACCESSIBILITY) }
                graph.stateStore.update { it.copy(locks = listOf(Lock("g", startedAt = now - 1_000, endsAt = now + Lock.HOUR_MS, guard = true))) }
                graph.runtime.first { state -> state?.locks?.any { it.guard } == true }
            }
        }
        val vm = MainViewModel(graph)
        val ui = vm.viewModelScope.launch { vm.state.collect {} }
        vm.setAppBlocking(AppBlocking.USAGE_ACCESS)
        idleUntil("the guardian is asked") { vm.state.value?.guardian?.request != null }
        assertEquals(AppBlocking.ACCESSIBILITY, runBlocking { graph.configStore.config.first() }.appBlocking)
        vm.dismissGuardian()
        ui.cancel()
    }
}
