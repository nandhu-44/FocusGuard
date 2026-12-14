package com.focusguard.core.guard

import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.RuntimeState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuardClassifierTest {
    @Serializable
    private data class Fixture(val expect: GuardSurface? = null, val uninstallFlow: Boolean = false, val note: String = "", val snapshot: ScreenSnapshot)

    private val json = Json { ignoreUnknownKeys = true }
    private val identity = GuardIdentity(
        label = "FocusGuard",
        description = "FocusGuard closes the apps you chose to block and tells you why. It only checks which app is opening. " +
            "While a lock you started is running, it also watches FocusGuard's own uninstall and settings screens. Nothing leaves your phone.",
        adminDescription = "Prevents FocusGuard from being uninstalled while a protected lock is running, including from the home screen. FocusGuard turns this off automatically when your lock ends.",
    )
    private val fixtures = File(javaClass.classLoader.getResource("guard")!!.toURI()).listFiles()!!.filter { it.extension == "json" }.sortedBy { it.name }

    private fun fixture(name: String) = json.decodeFromString(Fixture.serializer(), File(fixtures.first().parentFile, "$name.json").readText())

    @Test fun everyFixtureGetsItsExpectedVerdict() {
        assertTrue(fixtures.size >= 25)
        val wrong = fixtures.mapNotNull { file ->
            val f = json.decodeFromString(Fixture.serializer(), file.readText())
            val got = GuardClassifier.classify(f.snapshot, identity, f.uninstallFlow)
            if (got == f.expect) null else "${file.name}: expected ${f.expect}, got $got"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test fun positivesCoverAllThreeSurfacesAndNegativesOutnumberThem() {
        val parsed = fixtures.map { json.decodeFromString(Fixture.serializer(), it.readText()) }
        assertEquals(GuardSurface.entries.toSet(), parsed.mapNotNull { it.expect }.toSet())
        assertTrue(parsed.count { it.expect == null } > parsed.count { it.expect != null })
    }

    @Test fun onlySettingsAndInstallersAreEverRead() {
        assertTrue(GuardTargets.watches("com.android.settings"))
        assertTrue(GuardTargets.watches("com.google.android.packageinstaller"))
        GuardTargets.NEVER.forEach { assertFalse(GuardTargets.watches(it), it) }
        assertFalse(GuardTargets.watches("com.instagram.android"))
        val search = fixture("settings_search_results").snapshot
        assertNull(GuardClassifier.classify(search.copy(nodes = search.nodes.filterNot { it.editable }), identity, false))
    }

    @Test fun ourNameMustBeStaticTextNotARowOrASearchBox() {
        val appInfo = fixture("app_info_without_ids").snapshot
        assertEquals(GuardSurface.APP_INFO, GuardClassifier.classify(appInfo, identity, false))
        val asRow = appInfo.copy(nodes = appInfo.nodes.map { if (it.text == "FocusGuard") it.copy(clickable = true) else it })
        assertNull(GuardClassifier.classify(asRow, identity, false))
        val oneButton = appInfo.copy(nodes = appInfo.nodes.filterNot { it.text == "Uninstall" || it.text == "Force stop" })
        assertNull(GuardClassifier.classify(oneButton, identity, false))
        assertNull(GuardClassifier.classify(appInfo, identity.copy(label = "Focus"), false))
        val spaced = appInfo.copy(nodes = appInfo.nodes.map { if (it.text == "FocusGuard") it.copy(text = "  FocusGuard\n") else it })
        assertEquals(GuardSurface.APP_INFO, GuardClassifier.classify(spaced, identity, false))
    }

    @Test fun theAccessibilityPageNeedsTheFullDescriptionAndNoRowWithOurName() {
        val page = fixture("aosp_accessibility_detail").snapshot
        assertEquals(GuardSurface.ACCESSIBILITY, GuardClassifier.classify(page, identity, false))
        val withRow = page.copy(nodes = page.nodes + SnapNode(text = "FocusGuard", clickable = true))
        assertNull(GuardClassifier.classify(withRow, identity, false))
        val shortDescription = GuardIdentity("FocusGuard", "Blocks apps")
        assertNull(GuardClassifier.classify(page.copy(nodes = page.nodes + SnapNode(text = "Blocks apps")), shortDescription, false))
    }

    @Test fun theProtectionServicePageIsCoveredByItsOwnDescription() {
        val page = fixture("aosp_accessibility_detail").snapshot
        val protection = "Keeps a protected FocusGuard lock from being undone. It watches FocusGuard's own uninstall and settings screens while that lock runs."
        val protectionPage = page.copy(nodes = page.nodes.map { if (it.text?.startsWith("FocusGuard closes") == true) it.copy(text = protection) else it })
        assertNull(GuardClassifier.classify(protectionPage, identity, false))
        assertEquals(GuardSurface.ACCESSIBILITY, GuardClassifier.classify(protectionPage, identity.copy(protectionDescription = protection), false))
    }

    @Test fun theUninstallFlowIsRememberedBrieflyPerInstaller() {
        val session = GuardSession()
        val installer = "com.google.android.packageinstaller"
        assertFalse(session.uninstallFlow(installer, 0))
        session.onWindow(installer, "com.android.packageinstaller.UninstallerActivity", 1_000)
        session.onWindow(installer, "android.app.AlertDialog", 1_100)
        assertTrue(session.uninstallFlow(installer, 1_200))
        assertFalse(session.uninstallFlow("com.android.packageinstaller", 1_200))
        assertTrue(session.uninstallFlow(installer, 1_000 + GuardSession.UNINSTALL_WINDOW_MS))
        assertFalse(session.uninstallFlow(installer, 1_001 + GuardSession.UNINSTALL_WINDOW_MS))
        session.onWindow(installer, "com.android.packageinstaller.v2.ui.UninstallLaunch", 20_000)
        assertTrue(session.uninstallFlow(installer, 20_001))
        session.onWindow(installer, "com.android.packageinstaller.PackageInstallerActivity", 20_002)
        assertFalse(session.uninstallFlow(installer, 20_003))
        session.onWindow("com.android.settings", "com.android.settings.UninstallSomething", 30_000)
        assertFalse(session.uninstallFlow("com.android.settings", 30_001))
    }

    @Test fun oemDeleteActivitiesOpenTheFlowButStagedInstallFilesDoNot() {
        val session = GuardSession()
        val miui = "com.miui.packageinstaller"
        session.onWindow(miui, "com.miui.packageInstaller.ui.DeleteActivity", 0)
        assertTrue(session.uninstallFlow(miui, 14_000))
        assertFalse(session.uninstallFlow(miui, 15_001))
        val google = "com.google.android.packageinstaller"
        session.onWindow(google, "com.android.packageinstaller.DeleteStagedFileOnResult", 20_000)
        assertFalse(session.uninstallFlow(google, 20_001))
        session.onWindow(google, "com.android.packageinstaller.UninstallerActivity", 21_000)
        session.onWindow(google, "com.android.packageinstaller.DeleteStagedFileOnResult", 21_001)
        assertTrue(session.uninstallFlow(google, 21_002))
        session.onWindow(google, "com.android.packageinstaller.InstallStaging", 21_003)
        assertFalse(session.uninstallFlow(google, 21_004))
    }

    @Test fun theDevicesOwnHandlersJoinTheScopeButNeverTheExcludedOnes() {
        val vivo = "com.oem.appinstaller"
        assertFalse(GuardScope.DEFAULT.watches(vivo))
        val scope = GuardScope.DEFAULT.with(settings = listOf("com.oem.settings", "android"), installers = listOf(vivo, "com.android.settings", "com.android.vpndialogs", ""))
        assertTrue(scope.watches(vivo))
        assertTrue(scope.isInstaller(vivo))
        assertTrue(scope.watches("com.oem.settings"))
        assertFalse(scope.watches("android"))
        assertFalse(scope.isInstaller("com.android.settings"))
        assertFalse(scope.watches("com.android.vpndialogs"))
        val session = GuardSession(scope)
        session.onWindow(vivo, "com.oem.appinstaller.UninstallActivity", 0)
        assertTrue(session.uninstallFlow(vivo, 1))
        val dialog = fixture("oplus_uninstall_dialog").snapshot.copy(pkg = vivo)
        assertNull(GuardClassifier.classify(dialog, identity, true))
        assertEquals(GuardSurface.UNINSTALL, GuardClassifier.classify(dialog, identity, true, scope))
        listOf("com.oplus.packageinstaller", "com.coloros.packageinstaller", "com.vivo.appinstaller").forEach { assertTrue(GuardScope.DEFAULT.isInstaller(it), it) }
    }

    @Test fun onlyGuardedLocksArmTheGuard() {
        val t0 = 1_796_558_400_000L
        val plain = Lock("a", listIds = setOf("d"), startedAt = t0, endsAt = t0 + Lock.HOUR_MS)
        val guarded = Lock("b", listIds = setOf("d"), startedAt = t0, endsAt = t0 + 2 * Lock.HOUR_MS, guard = true)
        val open = guarded.copy(id = "c", endsAt = null)
        assertNull(LockMachine.guarded(RuntimeState(locks = listOf(plain)), t0))
        assertEquals(guarded, LockMachine.guarded(RuntimeState(locks = listOf(plain, guarded)), t0))
        assertEquals(open, LockMachine.guarded(RuntimeState(locks = listOf(guarded, open)), t0))
        assertNull(LockMachine.guarded(RuntimeState(locks = listOf(guarded)), t0 + 2 * Lock.HOUR_MS))
    }

    @Test fun launcherDialogsWatchOnlyUninstallConfirmationsNeverTheHomeScreen() {
        val samsung = "com.sec.android.app.launcher"
        assertFalse(GuardScope.DEFAULT.watches(samsung, "com.sec.android.app.launcher.activities.LauncherActivity"))
        assertTrue(GuardScope.DEFAULT.watches(samsung, "android.app.AlertDialog"))
        assertFalse(GuardScope.DEFAULT.watches(samsung))
        val customLauncher = "com.teslacoilsw.launcher"
        assertFalse(GuardScope.DEFAULT.watches(customLauncher, "android.app.AlertDialog"))
        val scope = GuardScope.DEFAULT.with(launchers = listOf(customLauncher, "com.android.settings", "com.android.systemui"))
        assertTrue(scope.isLauncher(customLauncher))
        assertFalse(scope.isLauncher("com.android.settings"))
        assertFalse(scope.watches("com.android.systemui", "android.app.AlertDialog"))
        val dialog = fixture("samsung_launcher_uninstall_dialog").snapshot.copy(pkg = customLauncher)
        assertEquals(GuardSurface.UNINSTALL, GuardClassifier.classify(dialog, identity, false, scope))
        assertNull(GuardClassifier.classify(dialog.copy(cls = "com.teslacoilsw.launcher.NovaLauncher"), identity, false, scope))
        val oneButton = dialog.copy(nodes = dialog.nodes.filterNot { it.text == "OK" })
        assertNull(GuardClassifier.classify(oneButton, identity, false, scope))
    }

    @Test fun deviceAdminDetailNeedsFullDescriptionAndSamsungHeaderIdMatchesAppInfo() {
        val admin = fixture("aosp_device_admin_detail").snapshot
        assertEquals(GuardSurface.DEVICE_ADMIN, GuardClassifier.classify(admin, identity, false))
        val withRow = admin.copy(nodes = admin.nodes + SnapNode(text = "FocusGuard", clickable = true))
        assertNull(GuardClassifier.classify(withRow, identity, false))
        val shortAdmin = identity.copy(adminDescription = "Prevents uninstall")
        assertNull(GuardClassifier.classify(admin.copy(nodes = admin.nodes + SnapNode(text = "Prevents uninstall")), shortAdmin, false))
        val secInfo = fixture("samsung_app_info_sec_id").snapshot
        assertEquals(GuardSurface.APP_INFO, GuardClassifier.classify(secInfo, identity, false))
        assertNull(GuardClassifier.classify(secInfo.copy(nodes = secInfo.nodes.map { if (it.text == "FocusGuard") it.copy(text = "Instagram") else it }), identity, false))
    }
}
