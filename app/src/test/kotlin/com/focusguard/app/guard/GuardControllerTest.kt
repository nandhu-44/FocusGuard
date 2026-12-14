package com.focusguard.app.guard

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import com.focusguard.core.guard.GuardIdentity
import com.focusguard.core.guard.GuardSurface
import com.focusguard.core.guard.ScreenSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GuardControllerTest {
    private val settings = "com.android.settings"
    private val installer = "com.google.android.packageinstaller"
    private val handler = Handler(Looper.getMainLooper())
    private val identity = GuardIdentity(
        "FocusGuard",
        "FocusGuard closes the apps you chose to block and tells you why. It only checks which app is opening.",
    )
    private var armed = true
    private var reads = 0
    private var tree: AccessibilityNodeInfo? = null
    private val hits = mutableListOf<GuardSurface>()
    private val capture = GuardCapture(scope = null)
    private val controller = GuardController(handler, root = { reads++; tree }, identity = { identity }, armed = { armed }, onHit = { hits += it }, capture = capture)

    private fun node(
        text: String? = null,
        cls: String = "android.widget.TextView",
        id: String? = null,
        clickable: Boolean = false,
        editable: Boolean = false,
        children: List<AccessibilityNodeInfo> = emptyList(),
    ): AccessibilityNodeInfo = AccessibilityNodeInfo().apply {
        this.text = text
        className = cls
        id?.let { viewIdResourceName = it }
        isClickable = clickable
        isEditable = editable
        children.forEach { shadowOf(this).addChild(it) }
    }

    private fun screen(pkg: String, vararg children: AccessibilityNodeInfo) = node(cls = "android.widget.FrameLayout", children = children.toList()).apply { packageName = pkg }

    private fun appInfo(pkg: String = settings) = screen(
        pkg,
        node("FocusGuard", id = "com.android.settings:id/entity_header_title"),
        node("Uninstall", cls = "android.widget.Button", clickable = true),
        node("Force stop", cls = "android.widget.Button", clickable = true),
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))

    @Test fun anArmedGuardStopsAtFocusGuardsAppInfoOnce() {
        tree = appInfo()
        controller.onWindow(settings, "com.android.settings.SubSettings")
        idle()
        assertEquals(listOf(GuardSurface.APP_INFO), hits)
        assertEquals(1, reads)
    }

    @Test fun nothingIsReadWhileNoGuardedLockRuns() {
        armed = false
        tree = appInfo()
        controller.onWindow(settings, "com.android.settings.SubSettings")
        idle()
        assertEquals(0, reads)
        assertTrue(hits.isEmpty())
    }

    @Test fun otherAppsSearchAndPermissionScreensAreNeverRead() {
        tree = appInfo()
        listOf("com.instagram.android", "com.google.android.settings.intelligence", "com.google.android.permissioncontroller", "com.android.vpndialogs")
            .forEach { controller.onWindow(it, "Main") }
        idle()
        assertEquals(0, reads)
    }

    @Test fun aWindowOfAnotherPackageOrANewEventStopsTheCheck() {
        tree = appInfo(pkg = "com.focusguard.app")
        controller.onWindow(settings, "com.android.settings.SubSettings")
        idle()
        assertTrue(hits.isEmpty())
        assertEquals(GuardController.RETRIES_MS.size, reads)
        reads = 0
        tree = appInfo()
        controller.onWindow(settings, "com.android.settings.SubSettings")
        controller.onWindow("com.instagram.android", "Main")
        idle()
        assertEquals(0, reads)
    }

    @Test fun anotherAppsListOrSearchBoxIsLeftAlone() {
        tree = screen(settings, node(cls = "android.widget.LinearLayout", clickable = true, children = listOf(node("FocusGuard"), node("32 MB"))), node("Instagram"))
        controller.onWindow(settings, "com.android.settings.SubSettings")
        idle()
        tree = screen(settings, node("FocusGuard", cls = "android.widget.EditText", editable = true).apply { isFocused = true }, node("FocusGuard"), node("Open", cls = "android.widget.Button", clickable = true), node("Uninstall", cls = "android.widget.Button", clickable = true))
        controller.onWindow(settings, "com.android.settings.SubSettings")
        idle()
        assertTrue(hits.isEmpty())
    }

    @Test fun theUninstallDialogCountsOnlyInsideTheUninstallFlow() {
        tree = screen(installer, node("FocusGuard"), node("Do you want to uninstall this app?"), node("Cancel", cls = "android.widget.Button", clickable = true), node("OK", cls = "android.widget.Button", clickable = true))
        controller.onWindow(installer, "android.app.AlertDialog")
        idle()
        assertTrue(hits.isEmpty())
        controller.onWindow(installer, "com.android.packageinstaller.UninstallerActivity")
        controller.onWindow(installer, "android.app.AlertDialog")
        idle()
        assertEquals(listOf(GuardSurface.UNINSTALL), hits)
    }

    @Test fun aCaptureTakesTheNextSettingsScreenEvenWithoutALock() {
        armed = false
        capture.arm()
        tree = appInfo()
        controller.onWindow("com.instagram.android", "Main")
        idle()
        assertIs<CaptureState.Waiting>(capture.state.value)
        controller.onWindow(settings, "com.android.settings.SubSettings")
        idle()
        val done = assertIs<CaptureState.Done>(capture.state.value)
        assertEquals(settings, done.snapshot.pkg)
        assertEquals(3, done.snapshot.nodes.size)
        assertEquals("com.android.settings:id/entity_header_title", done.snapshot.nodes[0].id)
        assertTrue(hits.isEmpty())
    }

    @Test fun aCaptureIsSharedInTheFixtureFormat() {
        val snapshot = GuardSensor.snapshot(appInfo(), settings, "com.android.settings.SubSettings")
        val text = CaptureJson.encode(snapshot)
        assertTrue(text.contains("\"pkg\": \"com.android.settings\""))
        assertEquals(snapshot, Json.decodeFromString(ScreenSnapshot.serializer(), text))
    }

    @Test fun deepEmptyWrappersDoNotUseUpTheNodeBudget() {
        var inner = node(
            cls = "android.widget.LinearLayout",
            children = listOf(node(identity.description), node("Use FocusGuard", cls = "android.widget.Switch", clickable = true)),
        )
        repeat(18) { inner = node(cls = "android.widget.FrameLayout", children = listOf(inner)) }
        val filler = (1..350).map { node(cls = "android.view.View") }
        val snapshot = GuardSensor.snapshot(screen(settings, node("FocusGuard"), *filler.toTypedArray(), inner), settings, "S")
        assertTrue(snapshot.nodes.any { it.text == identity.description })
        assertTrue(snapshot.nodes.none { it.text == null && it.id == null && it.cls == "android.widget.FrameLayout" })
        val endless = (1..700).map { node(cls = "android.view.View") }
        val visited = GuardSensor.snapshot(screen(settings, *endless.toTypedArray(), node("late")), settings, null)
        assertTrue(visited.truncated)
        assertTrue(visited.nodes.none { it.text == "late" })
    }

    @Test fun anUnusedCaptureExpiresByItself() {
        var clock = 0L
        val timed = GuardCapture(scope = null, elapsed = { clock })
        timed.arm(1_000)
        assertTrue(timed.waiting())
        clock = 1_001
        assertFalse(timed.waiting())
        assertEquals(CaptureState.Idle, timed.state.value)
        val scheduled = GuardCapture(scope = CoroutineScope(Dispatchers.Default))
        scheduled.arm(50)
        runBlocking { withTimeout(2_000) { scheduled.state.first { it == CaptureState.Idle } } }
        scheduled.arm(60_000)
        scheduled.done(ScreenSnapshot(settings))
        assertIs<CaptureState.Done>(scheduled.state.value)
    }

    @Test fun theDevicesOwnUninstallAndSettingsScreensAreWatched() {
        val handlers = mapOf(
            Intent.ACTION_DELETE to "com.oem.appinstaller",
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS to "com.oem.appdetails",
            Settings.ACTION_ACCESSIBILITY_SETTINGS to "android",
        )
        val scope = GuardScopes.forDevice("com.focusguard.app") { intent -> handlers[intent.action] }
        assertTrue(scope.isInstaller("com.oem.appinstaller"))
        assertTrue(scope.watches("com.oem.appdetails"))
        assertFalse(scope.watches("android"))
        val oem = GuardController(handler, root = { tree }, identity = { identity }, armed = { armed }, onHit = { hits += it }, scope = scope)
        tree = screen("com.oem.appinstaller", node("Uninstall FocusGuard?"), node("OK", cls = "android.widget.Button", clickable = true))
        oem.onWindow("com.oem.appinstaller", "com.oem.appinstaller.DeleteActivity")
        idle()
        assertEquals(listOf(GuardSurface.UNINSTALL), hits)
        assertTrue(GuardScopes.forDevice("com.focusguard.app") { throw SecurityException("x") }.watches("com.android.settings"))
    }

    @Test fun theSensorMarksRowsAndCapsLargeTrees() {
        val row = node(cls = "android.widget.LinearLayout", clickable = true, children = listOf(node("FocusGuard"), node(children = listOf(node("deep")))))
        val snapshot = GuardSensor.snapshot(screen(settings, row, node("static")), settings, "S")
        assertEquals(listOf("FocusGuard", "deep", "static"), snapshot.nodes.map { it.text })
        assertEquals(listOf(true, true, false), snapshot.nodes.map { it.clickable })
        assertEquals(listOf(2, 3, 1), snapshot.nodes.map { it.depth })
        val capped = GuardSensor.snapshot(screen(settings, *(1..10).map { node("n$it") }.toTypedArray()), settings, null, maxNodes = 4)
        assertEquals(4, capped.nodes.size)
        assertTrue(capped.truncated)
    }

    @Test fun launcherHomeIsIgnoredButUninstallDialogAndSystemUiToleranceWork() {
        val samsung = "com.sec.android.app.launcher"
        tree = screen(samsung, node("FocusGuard", clickable = true), node("Phone", clickable = true))
        controller.onWindow(samsung, "com.sec.android.app.launcher.activities.LauncherActivity")
        idle()
        assertEquals(0, reads)
        assertTrue(hits.isEmpty())
        tree = screen(samsung, node("FocusGuard"), node("Do you want to uninstall this app?"), node("Cancel", cls = "android.widget.Button", clickable = true), node("OK", cls = "android.widget.Button", clickable = true))
        controller.onWindow(samsung, "android.app.AlertDialog")
        controller.onWindow("com.android.systemui", "android.widget.FrameLayout")
        idle()
        assertEquals(listOf(GuardSurface.UNINSTALL), hits)
    }

    @Test fun resolvedDefaultHomeLauncherJoinsScope() {
        val scope = GuardScopes.forDevice("com.focusguard.app") { intent ->
            when {
                intent.hasCategory(Intent.CATEGORY_HOME) -> "com.custom.home"
                else -> null
            }
        }
        assertTrue(scope.isLauncher("com.custom.home"))
        assertFalse(scope.watches("com.custom.home"))
        assertTrue(scope.watches("com.custom.home", "android.app.AlertDialog"))
    }
}
