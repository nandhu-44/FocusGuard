package com.focusguard.app.exam

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.StateStore
import com.focusguard.app.lock.LockController
import com.focusguard.app.lock.LockNotifications
import com.focusguard.app.lock.PlainSealer
import com.focusguard.app.system.PackageEvent
import com.focusguard.core.exam.UninstallStatus
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.model.Blocklist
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
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExamControllerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val hour = Lock.HOUR_MS
    private var clock = 1_796_558_400_000L
    private var ids = 0
    private val installed = mutableSetOf("com.alpha", "com.beta", "com.instagram.android", "com.google.android.youtube")
    private val preinstalled = mutableSetOf("com.google.android.youtube")
    private val requested = mutableListOf<String>()
    private var start: (String) -> UninstallStart = { UninstallStart.Requested }
    private lateinit var states: StateStore
    private lateinit var configs: ConfigStore
    private lateinit var locks: LockController
    private lateinit var exams: ExamController

    @Before fun setUp() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        states = StateStore(StateStore.createStore(File(tmp.root, "state.json"), scope))
        configs = ConfigStore(ConfigStore.createStore(File(tmp.root, "config.json"), scope))
        locks = LockController(
            context, states, configs, PlainSealer(), scope,
            now = { clock }, toWall = { it }, anchor = { null }, stopSession = {}, iterations = 1_000, ui = Dispatchers.Unconfined,
        )
        runBlocking { configs.update { it.copy(blocklists = listOf(Blocklist("other", "Games", apps = setOf("com.game")))) } }
        exams = controller()
    }

    @After fun tearDown() = scope.cancel()

    private fun controller(grace: Long = 0, lockController: LockController = locks) = ExamController(
        context, states, configs, lockController, scope,
        now = { clock }, isInstalled = { it in installed }, label = { if (it == "com.instagram.android") "Instagram" else it.substringAfterLast('.').replaceFirstChar(Char::uppercase) },
        newId = { "id${++ids}" }, uninstaller = { pkg -> requested += pkg; start(pkg) },
        isPreinstalled = { it in preinstalled }, confirmGraceMs = grace,
    )

    private fun state() = runBlocking { states.state.first() }

    private fun statuses() = state().exam?.queue?.associate { it.pkg to it.status }

    private fun titles() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.title") }

    private fun begin(uninstall: Set<String> = setOf("com.alpha", "com.beta")) = runBlocking {
        exams.start(
            ExamDraft(
                endsAt = clock + 72 * hour, services = setOf("instagram"), apps = setOf("com.alpha", "com.beta"), domains = setOf("reddit.com"),
                otherLists = setOf("other"), uninstall = uninstall, keep = setOf("com.google.android.youtube"), cooldownHours = 24, strictDns = true,
            ),
        ).join()
    }

    private fun status(pkg: String, code: Int, confirm: Intent? = null) = runBlocking { exams.onStatus(pkg, code, confirm).join() }

    @Test fun startingAnExamLocksAnExamListAndAsksForTheFirstApp() = runBlocking {
        begin()
        val list = assertNotNull(configs.config.first().blocklists.firstOrNull { it.name == "Exam" })
        assertEquals(setOf("instagram"), list.services)
        assertEquals(setOf("reddit.com"), list.domains)
        val lock = state().locks.single()
        assertEquals(setOf(list.id, "other"), lock.listIds)
        assertEquals(clock + 72 * hour, lock.endsAt)
        assertEquals(listOf("com.google.android.youtube"), state().exam?.keep)
        assertEquals(mapOf("com.alpha" to UninstallStatus.WAITING, "com.beta" to UninstallStatus.PENDING), statuses())
        assertEquals(listOf("com.alpha"), requested)
        assertEquals(IntegrityKind.EXAM_STARTED, state().integrity.last().kind)
        assertTrue(lock.guard)
    }

    @Test fun eachResultMovesTheQueueOn() {
        begin()
        val confirm = Intent("android.content.pm.action.CONFIRM_UNINSTALL")
        status("com.alpha", PackageInstaller.STATUS_PENDING_USER_ACTION, confirm)
        assertEquals("com.alpha", exams.confirm.value?.pkg)
        exams.launched("com.alpha")
        assertNull(exams.confirm.value)
        installed -= "com.alpha"
        status("com.alpha", PackageInstaller.STATUS_SUCCESS)
        assertEquals(listOf("com.alpha"), state().vault.map { it.pkg })
        assertEquals(listOf("com.alpha", "com.beta"), requested)
        status("com.beta", PackageInstaller.STATUS_FAILURE)
        assertEquals(UninstallStatus.FAILED, statuses()?.get("com.beta"))
        assertTrue(state().exam!!.queueDone)
    }

    @Test fun cancellingPausesUntilTheUserContinuesOrStops() = runBlocking {
        begin(setOf("com.alpha", "com.beta", "com.instagram.android"))
        status("com.alpha", PackageInstaller.STATUS_FAILURE_ABORTED)
        assertEquals(UninstallStatus.SKIPPED, statuses()?.get("com.alpha"))
        assertEquals(true, state().exam?.paused)
        assertEquals(listOf("com.alpha"), requested)
        exams.continueQueue().join()
        assertEquals(listOf("com.alpha", "com.beta"), requested)
        status("com.beta", PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("confirm"))
        exams.stopQueue().join()
        assertNull(exams.confirm.value)
        assertEquals(listOf(UninstallStatus.SKIPPED, UninstallStatus.SKIPPED, UninstallStatus.SKIPPED), state().exam?.queue?.map { it.status })
        status("com.beta", PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("late"))
        assertNull(exams.confirm.value)
    }

    @Test fun afterTheAppIsKilledTheQueueIsCheckedAgainstWhatIsInstalled() = runBlocking {
        begin()
        installed -= "com.alpha"
        val fresh = controller()
        fresh.reconcile().join()
        assertEquals(UninstallStatus.REMOVED, statuses()?.get("com.alpha"))
        assertEquals(listOf("com.alpha", "com.beta"), requested)
        val again = controller()
        again.reconcile().join()
        assertEquals(UninstallStatus.PENDING, statuses()?.get("com.beta"))
        assertEquals(true, state().exam?.paused)
        assertEquals(listOf("com.alpha", "com.beta"), requested)
    }

    @Test fun olderAndroidWaitsForTheDeleteScreensOwnResult() = runBlocking {
        start = { pkg -> UninstallStart.Confirm(SystemUninstaller.deleteIntent(pkg)) }
        begin()
        val first = assertNotNull(exams.confirm.value)
        assertTrue(first.direct)
        assertTrue(first.intent.getBooleanExtra(Intent.EXTRA_RETURN_RESULT, false))
        exams.launched("com.alpha")
        exams.reconcile().join()
        assertEquals(UninstallStatus.WAITING, statuses()?.get("com.alpha"))
        installed -= "com.alpha"
        exams.onDirectResult(Activity.RESULT_OK).join()
        assertEquals(UninstallStatus.REMOVED, statuses()?.get("com.alpha"))
        assertEquals("com.beta", exams.confirm.value?.pkg)
        exams.launched("com.beta")
        exams.reconcile().join()
        assertEquals(UninstallStatus.WAITING, statuses()?.get("com.beta"))
        exams.onDirectResult(Activity.RESULT_CANCELED).join()
        assertEquals(UninstallStatus.SKIPPED, statuses()?.get("com.beta"))
        assertEquals(true, state().exam?.paused)
    }

    @Test fun stoppingAfterTheConfirmWasShownClearsTheWaitingApp() = runBlocking {
        begin()
        status("com.alpha", PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("confirm"))
        exams.launched("com.alpha")
        exams.stopQueue().join()
        assertEquals(mapOf("com.alpha" to UninstallStatus.SKIPPED, "com.beta" to UninstallStatus.SKIPPED), statuses())
        assertTrue(state().exam!!.queueDone)
        installed -= "com.alpha"
        status("com.alpha", PackageInstaller.STATUS_SUCCESS)
        assertEquals(UninstallStatus.REMOVED, statuses()?.get("com.alpha"))
        assertEquals(listOf("com.alpha"), state().vault.map { it.pkg })
        assertEquals(listOf("com.alpha"), requested)
    }

    @Test fun comingBackFromAConfirmWithoutAResultDoesNotWedgeTheQueue() = runBlocking {
        begin()
        status("com.alpha", PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("confirm"))
        exams.launched("com.alpha")
        exams.reconcile().join()
        assertEquals(UninstallStatus.PENDING, statuses()?.get("com.alpha"))
        assertEquals(true, state().exam?.paused)
        exams.continueQueue().join()
        assertEquals(listOf("com.alpha", "com.alpha"), requested)
    }

    @Test fun aResultThatLandsDuringTheGraceIsKept() = runBlocking {
        exams = controller(grace = 300)
        begin()
        status("com.alpha", PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("confirm"))
        exams.launched("com.alpha")
        val job = exams.reconcile()
        installed -= "com.alpha"
        status("com.alpha", PackageInstaller.STATUS_SUCCESS)
        job.join()
        assertEquals(mapOf("com.alpha" to UninstallStatus.REMOVED, "com.beta" to UninstallStatus.WAITING), statuses())
        assertEquals(listOf("com.alpha", "com.beta"), requested)
    }

    @Test fun aStaleGraceWakeupKeepsAFreshConfirmForTheSameApp() = runBlocking {
        exams = controller(grace = 300)
        begin()
        status("com.alpha", PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("first"))
        exams.launched("com.alpha")
        val job = exams.reconcile()
        status("com.alpha", PackageInstaller.STATUS_FAILURE_ABORTED)
        exams.uninstallAgain("com.alpha").join()
        status("com.alpha", PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("second"))
        exams.launched("com.alpha")
        job.join()
        assertEquals(UninstallStatus.WAITING, statuses()?.get("com.alpha"))
        status("com.alpha", PackageInstaller.STATUS_FAILURE_ABORTED)
        assertEquals(UninstallStatus.SKIPPED, statuses()?.get("com.alpha"))
    }

    @Test fun preinstalledAppsAreNeverQueuedAgain() = runBlocking {
        configs.update { it.upsert(Blocklist("other", "Games", apps = setOf("com.game", "com.google.android.youtube"))) }
        begin(emptySet())
        exams.uninstallAgain("com.google.android.youtube").join()
        assertTrue(requested.isEmpty())
        assertTrue(state().exam!!.queue.none { it.pkg == "com.google.android.youtube" })
        exams.onPackageAdded("com.google.android.youtube").join()
        val text = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.last().extras.getString("android.text")
        assertEquals("It was installed again, but it stays blocked.", text)
        assertEquals(mapOf("com.google.android.youtube" to "Youtube"), state().exam?.keepLabels)
    }

    @Test fun aLockThatEndsSettlesTheExamBeforeTheAlarmIsDone() = runBlocking {
        lateinit var hooked: ExamController
        val hookedLocks = LockController(
            context, states, configs, PlainSealer(), scope,
            now = { clock }, toWall = { it }, anchor = { null }, stopSession = {}, iterations = 1_000, ui = Dispatchers.Unconfined,
            settle = { hooked.settleIfEnded() },
        )
        hooked = controller(lockController = hookedLocks)
        exams = hooked
        begin()
        installed -= "com.alpha"
        status("com.alpha", PackageInstaller.STATUS_SUCCESS)
        val listId = state().exam!!.listId
        clock += 72 * hour
        hookedLocks.onAlarm().join()
        assertNull(state().exam)
        assertEquals(false, configs.config.first().blocklist(listId)?.enabled)
        assertTrue("Your exam lock ended" in titles(), "${titles()}")
        assertTrue("Your lock ended" !in titles(), "${titles()}")
        LockNotifications.emergencyReady(context)
        assertTrue("Your exam lock ended" in titles() && "Emergency exit is ready" in titles(), "${titles()}")
    }

    @Test fun resumingAlsoSettlesAnExamThatEnded() = runBlocking {
        begin()
        val listId = state().exam!!.listId
        states.update { it.copy(locks = emptyList()) }
        exams.reconcile().join()
        assertNull(state().exam)
        assertEquals(false, configs.config.first().blocklist(listId)?.enabled)
    }

    @Test fun anExamOfOnlyOtherListsAddsNoExamList() = runBlocking {
        exams.start(ExamDraft(clock + 72 * hour, emptySet(), emptySet(), emptySet(), setOf("other"), emptySet(), emptySet(), 24, true)).join()
        assertEquals("", state().exam?.listId)
        assertEquals(setOf("other"), state().locks.single().listIds)
        assertTrue(configs.config.first().blocklists.none { it.name == "Exam" })
    }

    @Test fun anAppRemovedFromSettingsCountsAndTheQueueMovesOn() = runBlocking {
        begin()
        installed -= "com.alpha"
        exams.onPackageRemoved("com.alpha").join()
        assertEquals(UninstallStatus.REMOVED, statuses()?.get("com.alpha"))
        assertEquals(listOf("com.alpha", "com.beta"), requested)
        status("com.alpha", PackageInstaller.STATUS_SUCCESS)
        assertEquals(listOf("com.alpha", "com.beta"), requested)
        assertEquals(1, state().vault.size)
    }

    @Test fun aReinstalledAppIsNoticedOnceAndCanBeRemovedAgain() = runBlocking {
        begin(emptySet())
        exams.onPackageAdded("com.instagram.android").join()
        assertTrue(titles().single()!!.startsWith("Instagram is locked until"), "${titles()}")
        assertEquals("Instagram", state().integrity.last { it.kind == IntegrityKind.APP_REINSTALLED }.detail)
        exams.onPackageAdded("com.unrelated").join()
        assertEquals(1, titles().size)
        exams.uninstallAgain("com.instagram.android").join()
        assertEquals(listOf("com.instagram.android"), requested)
        val update = Intent(Intent.ACTION_PACKAGE_ADDED, Uri.fromParts("package", "com.alpha", null)).putExtra(Intent.EXTRA_REPLACING, true)
        assertNull(PackageEvent.of(update))
        assertEquals(PackageEvent.Removed("com.alpha"), PackageEvent.of(Intent(Intent.ACTION_PACKAGE_REMOVED, Uri.fromParts("package", "com.alpha", null))))
    }

    @Test fun anExamThatEndsEarlyStopsTheQueueKeepsTheVaultAndPausesItsList() = runBlocking {
        begin()
        installed -= "com.alpha"
        status("com.alpha", PackageInstaller.STATUS_SUCCESS)
        val listId = state().exam!!.listId
        states.update { it.copy(locks = emptyList()) }
        exams.finishEnded().join()
        assertNull(state().exam)
        assertEquals(listOf("com.alpha"), state().vault.map { it.pkg })
        assertEquals(false, configs.config.first().blocklist(listId)?.enabled)
        assertEquals("Your exam lock ended", titles().last())
        status("com.beta", PackageInstaller.STATUS_SUCCESS)
        assertEquals(listOf("com.alpha", "com.beta"), state().vault.map { it.pkg })
        exams.continueQueue().join()
        assertEquals(listOf("com.alpha", "com.beta"), requested)
        installed += "com.alpha"
        exams.onPackageAdded("com.alpha").join()
        assertEquals(listOf("com.beta"), state().vault.map { it.pkg })
        begin(emptySet())
        assertEquals(listId, state().exam?.listId)
        exams.clearVault().join()
        assertTrue(state().vault.isEmpty())
    }

    @Test fun aNewExamSettlesTheOneThatJustEndedFirst() = runBlocking {
        begin(emptySet())
        val first = state().exam!!
        states.update { it.copy(locks = emptyList()) }
        begin(emptySet())
        val second = state().exam!!
        assertTrue(second.id != first.id)
        assertEquals(first.listId, second.listId)
        assertEquals(true, configs.config.first().blocklist(second.listId)?.enabled)
        assertEquals(1, configs.config.first().blocklists.count { it.name.startsWith("Exam") })
    }

    @Test fun anExamWithAnEndInThePastNeverStarts() = runBlocking {
        exams.start(ExamDraft(clock - 1, setOf("instagram"), emptySet(), emptySet(), emptySet(), setOf("com.alpha"), emptySet(), 24, true)).join()
        assertNull(state().exam)
        assertTrue(state().locks.isEmpty())
        assertTrue(requested.isEmpty())
        assertEquals(false, configs.config.first().blocklists.first { it.name == "Exam" }.enabled)
    }
}
