package com.focusguard.app.watch

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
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
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowUsageStatsManager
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
        BlockAcks.reset()
    }

    @After fun clearAcks() {
        BlockAcks.reset()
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

    private fun resumed(pkg: String, at: Long) = usageEvent(pkg, at, UsageEvents.Event.ACTIVITY_RESUMED)

    private fun usageEvent(pkg: String?, at: Long, type: Int) {
        val event = ShadowUsageStatsManager.EventBuilder.buildEvent().setPackage(pkg).setTimeStamp(at).setEventType(type).build()
        shadowOf(app.getSystemService(UsageStatsManager::class.java)).addEvent(event)
    }

    private fun blockScreens(pkg: String, starts: List<Intent>) = starts.count { it.component?.className == BlockActivity::class.java.name && it.getStringExtra("pkg") == pkg }

    private fun watch(service: AppWatchService, seconds: Int, onEachSecond: () -> Unit = {}) {
        val worker = shadowOf(service.watcher.looper!!)
        repeat(seconds) {
            worker.idleFor(Duration.ofSeconds(1))
            repeat(5) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            onEachSecond()
        }
    }

    private fun screenOffAndOn(service: AppWatchService) {
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        idleUntil("polling pauses") { !service.watcher.polling }
    }

    private fun startedActivities(): List<Intent> = generateSequence { shadowOf(app).nextStartedActivity }.toList()

    @Test fun aBlockedAppSeenInUsageEventsOpensTheBlockScreen() {
        useUsageAccess(listOf(Blocklist("d", "Distractions", apps = setOf("com.example.blocked"))))
        idleUntil("the policy watches the app") { "com.example.blocked" in graph.policyRepository.policy.value.watchedPackages }
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            assertTrue(AppWatchService.running.value)
            val worker = shadowOf(service.watcher.looper!!)
            worker.idle()
            assertTrue(service.watcher.polling)
            startedActivities()
            resumed("com.example.blocked", System.currentTimeMillis())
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
        } finally {
            service.onDestroy()
        }
    }

    @Test fun anAppAlreadyOpenWhenTheWatcherStartsIsCaughtByTheColdLookback() {
        useUsageAccess(listOf(Blocklist("d", "Distractions", apps = setOf("com.example.alreadyopen"))))
        idleUntil("the policy watches the app") { "com.example.alreadyopen" in graph.policyRepository.policy.value.watchedPackages }
        resumed("com.example.alreadyopen", System.currentTimeMillis() - 12 * 60_000L)
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            shadowOf(service.watcher.looper!!).idle()
            var seen = emptyList<Intent>()
            idleUntil("the block screen opens") {
                seen = seen + startedActivities()
                seen.any { it.component?.className == BlockActivity::class.java.name }
            }
        } finally {
            service.onDestroy()
        }
    }

    @Test fun pollingStopsWhenTheScreenTurnsOffAndResumesOnUnlock() {
        useUsageAccess()
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            shadowOf(service.watcher.looper!!).idle()
            assertTrue(service.watcher.polling)
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            idleUntil("polling pauses") { !service.watcher.polling }
            app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
            idleUntil("polling resumes") { service.watcher.polling }
        } finally {
            service.onDestroy()
        }
    }

    @Test fun switchingBackToAccessibilityStopsTheWatcher() {
        useUsageAccess()
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            idleUntil("it starts") { AppWatchService.running.value }
            runBlocking { graph.configStore.update { it.copy(appBlocking = AppBlocking.ACCESSIBILITY) } }
            idleUntil("it stops itself") { shadowOf(service).isStoppedBySelf }
        } finally {
            service.onDestroy()
        }
        assertFalse(AppWatchService.running.value)
        assertFalse(graph.runtime.value?.integrity.orEmpty().any { it.kind == IntegrityKind.WATCHER_STOPPED }, "an intentional switch is not tampering")
    }

    @Test fun reopeningAnAppRightAfterItsBlockScreenShowedBlocksItAgain() {
        val launcher = BlockLauncher(app, ackMs = 200)
        launcher.show("com.example.reopened", block)
        val first = startedActivities().single { it.component?.className == BlockActivity::class.java.name }
        BlockAcks.ack(first.getLongExtra(BlockActivity.EXTRA_TOKEN, 0L))
        launcher.show("com.example.reopened", block)
        assertEquals(1, startedActivities().count { it.component?.className == BlockActivity::class.java.name }, "a block that already showed doesn't stop the next one")
        launcher.dispose()
    }

    @Test fun anEarlierAppsTimeoutDoesNotClearTheNextAppsPendingBlock() {
        val launcher = BlockLauncher(app, ackMs = 200)
        launcher.show("com.example.first", block)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        launcher.show("com.example.second", block)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
        launcher.show("com.example.second", block)
        val seconds = startedActivities().count { it.component?.className == BlockActivity::class.java.name && it.getStringExtra("pkg") == "com.example.second" }
        assertEquals(1, seconds, "the second app is still waiting for its own screen")
        launcher.dispose()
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
        while (shadowOf(app).nextStartedService != null) continue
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
        ShadowSettings.setCanDrawOverlays(true)
        val service = Robolectric.setupService(BlockerService::class.java)
        val vm = MainViewModel(graph)
        val ui = vm.viewModelScope.launch { vm.state.collect {} }
        try {
            BlockerService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
            idleUntil("the blocker runs") { BlockerService.running.value }
            vm.setAppBlocking(AppBlocking.USAGE_ACCESS)
            idleUntil("the blocker steps aside") { !BlockerService.running.value }
        } finally {
            service.onDestroy()
        }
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

    private fun lockedIn(engine: AppBlocking) = runBlocking {
        withTimeout(5_000) {
            graph.awaitClock()
            val now = graph.now()
            graph.configStore.update { it.copy(onboardingDone = true, appBlocking = engine) }
            graph.stateStore.update { it.copy(locks = listOf(Lock("p", startedAt = now - 1_000, endsAt = now + Lock.HOUR_MS))) }
            graph.runtime.first { state -> state?.locks?.isNotEmpty() == true }
        }
    }

    private fun askedBeforeSwitchingTo(engine: AppBlocking, from: AppBlocking) {
        val vm = MainViewModel(graph)
        val ui = vm.viewModelScope.launch { vm.state.collect {} }
        try {
            idleUntil("the screen loads") { vm.state.value != null }
            vm.setAppBlocking(engine)
            idleUntil("the guardian is asked") { vm.state.value?.guardian?.request != null }
            assertEquals(from, runBlocking { graph.configStore.config.first() }.appBlocking)
            vm.dismissGuardian()
        } finally {
            ui.cancel()
        }
    }

    @Test fun duringAnyLockSwitchingToAccessibilityBeforeItsOnNeedsTheGuardian() {
        lockedIn(AppBlocking.USAGE_ACCESS)
        askedBeforeSwitchingTo(AppBlocking.ACCESSIBILITY, from = AppBlocking.USAGE_ACCESS)
    }

    @Test fun duringAnyLockSwitchingToUsageAccessBeforeItsSetUpNeedsTheGuardian() {
        ShadowSettings.setCanDrawOverlays(false)
        lockedIn(AppBlocking.ACCESSIBILITY)
        askedBeforeSwitchingTo(AppBlocking.USAGE_ACCESS, from = AppBlocking.ACCESSIBILITY)
    }

    @Test fun reTappingTheChosenEngineLogsNothing() {
        runBlocking { graph.configStore.update { it.copy(onboardingDone = true, appBlocking = AppBlocking.USAGE_ACCESS) } }
        val vm = MainViewModel(graph)
        val ui = vm.viewModelScope.launch { vm.state.collect {} }
        try {
            idleUntil("the screen loads") { vm.state.value?.config?.appBlocking == AppBlocking.USAGE_ACCESS }
            vm.setAppBlocking(AppBlocking.USAGE_ACCESS)
            repeat(20) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
            assertFalse(graph.runtime.value?.integrity.orEmpty().any { it.kind == IntegrityKind.ENGINE_CHANGED })
        } finally {
            ui.cancel()
        }
    }

    @Test fun unlockingResumesPollingEvenWhileTheKeyguardStillLooksLocked() {
        useUsageAccess()
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            screenOffAndOn(service)
            shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
            app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
            idleUntil("polling resumes on unlock") { service.watcher.polling }
            assertTrue(AppWatchService.polling.value)
        } finally {
            service.onDestroy()
        }
    }

    @Test fun aScreenOnWithoutAnUnlockBroadcastIsCheckedAgainShortlyAfter() {
        useUsageAccess()
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            screenOffAndOn(service)
            val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
            keyguard.setKeyguardLocked(true)
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(service.watcher.polling, "still on the lock screen")
            keyguard.setKeyguardLocked(false)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(AppWatchService.RECHECK_MS + 100))
            assertTrue(service.watcher.polling, "a swipe unlock with no unlock broadcast still resumes polling")
        } finally {
            service.onDestroy()
        }
    }

    @Test fun openingFocusGuardRestartsAPausedWatcher() {
        useUsageAccess()
        idleUntil("the watcher is wanted") { graph.watchController.wanted }
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            screenOffAndOn(service)
            while (shadowOf(app).nextStartedService != null) continue
            graph.watchController.sync()
            val resume = generateSequence { shadowOf(app).nextStartedService }.firstOrNull { it.action == AppWatchService.ACTION_RESUME }
            assertNotNull(resume, "opening FocusGuard asks the watcher to resume")
            service.onStartCommand(resume, 0, 1)
            assertTrue(service.watcher.polling)
        } finally {
            service.onDestroy()
        }
    }

    @Test fun theWatcherPausesItselfIfTheScreenIsOff() {
        useUsageAccess()
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            assertTrue(service.watcher.polling)
            shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(false)
            watch(service, 2)
            assertFalse(service.watcher.polling, "a missed screen-off broadcast never leaves it polling")
            assertFalse(AppWatchService.polling.value)
        } finally {
            shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(true)
            service.onDestroy()
        }
    }

    @Test fun aBlockedAppStillInFrontIsBlockedAgainIfTheBlockScreenNeverShowed() {
        useUsageAccess(listOf(Blocklist("d", "Distractions", apps = setOf("com.example.stays"))))
        idleUntil("the policy watches the app") { "com.example.stays" in graph.policyRepository.policy.value.watchedPackages }
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            shadowOf(service.watcher.looper!!).idle()
            startedActivities()
            resumed("com.example.stays", System.currentTimeMillis())
            var starts = emptyList<Intent>()
            watch(service, 7) { starts = starts + startedActivities() }
            assertTrue(blockScreens("com.example.stays", starts) >= 2, "a swallowed block screen is shown again while the app stays in front")
        } finally {
            service.onDestroy()
        }
    }

    @Test fun anAppThatLeftIsNotBlockedAgain() {
        useUsageAccess(listOf(Blocklist("d", "Distractions", apps = setOf("com.example.left"))))
        idleUntil("the policy watches the app") { "com.example.left" in graph.policyRepository.policy.value.watchedPackages }
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            shadowOf(service.watcher.looper!!).idle()
            startedActivities()
            val at = System.currentTimeMillis()
            resumed("com.example.left", at)
            usageEvent("com.example.left", at + 1, UsageEvents.Event.ACTIVITY_PAUSED)
            usageEvent("com.example.left", at + 2, 23)
            var starts = emptyList<Intent>()
            watch(service, 7) { starts = starts + startedActivities() }
            assertEquals(1, blockScreens("com.example.left", starts), "once it's paused and stopped, it's no longer in front")
        } finally {
            service.onDestroy()
        }
    }

    @Test fun anEventWithNoPackageNeverStopsTheWatcher() {
        useUsageAccess(listOf(Blocklist("d", "Distractions", apps = setOf("com.example.after"))))
        idleUntil("the policy watches the app") { "com.example.after" in graph.policyRepository.policy.value.watchedPackages }
        val service = Robolectric.buildService(AppWatchService::class.java).create().get()
        try {
            shadowOf(service.watcher.looper!!).idle()
            startedActivities()
            val at = System.currentTimeMillis()
            usageEvent(null, at, UsageEvents.Event.ACTIVITY_RESUMED)
            resumed("com.example.after", at + 1)
            var starts = emptyList<Intent>()
            watch(service, 3) { starts = starts + startedActivities() }
            assertTrue(service.watcher.polling)
            assertEquals(1, blockScreens("com.example.after", starts))
        } finally {
            service.onDestroy()
        }
    }
}
