package com.focusguard.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.focusguard.app.lock.GuardianAction
import com.focusguard.app.lock.Pairing
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.focus.LocalFixedNow
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.test.onNodeWithContentDescription
import com.focusguard.app.guard.CaptureState
import com.focusguard.app.system.AppInfo
import com.focusguard.app.ui.block.GuardScreen
import com.focusguard.app.ui.block.GuardUi
import com.focusguard.app.ui.block.guardText
import com.focusguard.app.ui.lock.LocksScreen
import com.focusguard.app.ui.settings.ProtectionScreen
import com.focusguard.core.guard.GuardSurface
import com.focusguard.core.guard.ScreenSnapshot
import com.focusguard.core.guard.SnapNode
import com.focusguard.app.ui.lock.PairingScreen
import com.focusguard.app.ui.lock.describe
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.core.lock.IntegrityEvent
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockBreak
import com.focusguard.core.lock.Partner
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import com.focusguard.core.model.RuntimeState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class LockFlowTest {
    @get:Rule val compose = createComposeRule()

    private val now = 1_796_558_400_000L
    private val hour = Lock.HOUR_MS
    private val healthy = HealthState(accessibilityEnabled = true, serviceRunning = true)
    private val config = Config(onboardingDone = true, blocklists = listOf(Blocklist("d", "Distractions", services = setOf("instagram"))))
    private val partner = Partner("plain:AA==", "x", "y", pairedAt = now)
    private val dayLock = Lock("l1", listIds = setOf("d"), startedAt = now, endsAt = now + 24 * hour)

    private fun show(state: AppUiState, actions: AppActions, tab: Tab) = compose.setContent {
        CompositionLocalProvider(LocalFixedNow provides now) {
            FocusGuardTheme { AppRoot(state, "t", actions, startTab = tab) }
        }
    }

    @Test fun listsAreLockedFromTheBlocksTab() {
        var draft: LockDraft? = null
        show(AppUiState(config, health = healthy, now = now), AppActions(onCreateLock = { draft = it }), Tab.BLOCKS)
        compose.onNodeWithText("Lock lists").performClick()
        compose.onNodeWithText("Distractions").assertIsDisplayed()
        compose.onNodeWithText("Until my guardian ends it").assertDoesNotExist()
        compose.onNodeWithText("Start lock").performScrollTo().performClick()
        compose.onNodeWithText(
            "Until it ends: Strict mode stays on, and FocusGuard Protection covers FocusGuard's own settings once you switch it on.",
            substring = true,
        ).assertIsDisplayed()
        compose.onNode(hasText("Lock") and hasClickAction()).performClick()
        compose.onNodeWithText("Payment apps").performScrollTo().assertIsDisplayed()
        val created = draft!!
        assertEquals(setOf("d"), created.listIds)
        assertEquals(now + 24 * hour, created.endsAt)
        assertEquals(24, created.cooldownHours)
        assertTrue(created.strictDns)
        assertTrue(created.guard)
    }

    @Test fun aNewLockLeavesPausedListsUntickedAndOff() {
        var draft: LockDraft? = null
        val paused = Blocklist("x", "Old exam", services = setOf("tiktok"), enabled = false)
        show(AppUiState(config.copy(blocklists = config.blocklists + paused), health = healthy, now = now), AppActions(onCreateLock = { draft = it }), Tab.BLOCKS)
        compose.onNodeWithText("Lock lists").performClick()
        compose.onNodeWithText("Paused now. Locking turns it on.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start lock").performScrollTo().performClick()
        compose.onNode(hasText("Lock") and hasClickAction()).performClick()
        assertEquals(setOf("d"), draft!!.listIds)
    }

    @Test fun protectionCanBeTurnedOffForALock() {
        var draft: LockDraft? = null
        show(AppUiState(config, health = healthy, now = now), AppActions(onCreateLock = { draft = it }), Tab.BLOCKS)
        compose.onNodeWithText("Lock lists").performClick()
        compose.onNodeWithText("Protect FocusGuard during this lock").performScrollTo().performClick()
        compose.onNodeWithText("Start lock").performScrollTo().performClick()
        compose.onNodeWithText("Until it ends: Strict mode stays on.", substring = true).assertIsDisplayed()
        compose.onNode(hasText("Lock") and hasClickAction()).performClick()
        assertEquals(false, draft?.guard)
        compose.onNodeWithText("Payment apps").assertDoesNotExist()
        compose.onNodeWithText("Lock lists").assertIsDisplayed()
    }

    @Test fun aProtectedLockSaysSoAndSettingsOpensLockProtection() {
        var vpn = 0
        val state = AppUiState(config, health = healthy.copy(protectionOn = true), now = now, runtime = RuntimeState(locks = listOf(dayLock.copy(guard = true))))
        show(state, AppActions(onOpenVpnSettings = { vpn++ }), Tab.SETTINGS)
        compose.onNodeWithText("Lock protection").performScrollTo().performClick()
        compose.onNodeWithText("Protected until tomorrow 12:00").assertIsDisplayed()
        compose.onNodeWithText("Screen capture (debug builds)").assertDoesNotExist()
        compose.onNodeWithText("Open VPN settings").performScrollTo().performClick()
        assertEquals(1, vpn)
    }

    @Test fun settingsEditNeverBlockedAppsShareDiagnosticsAndUseWallpaperColors() {
        var allowed: Set<String>? = null
        var shared: String? = null
        var dynamic: Boolean? = null
        val state = AppUiState(config, health = healthy, now = now, apps = listOf(AppInfo("com.bank.app", "Bank")), appsLoaded = true)
        show(state, AppActions(onSetAlwaysAllowed = { allowed = it }, onShareDiagnostics = { shared = it }, onDynamicColorChange = { dynamic = it }), Tab.SETTINGS)
        compose.onNodeWithText("Never-blocked apps").performScrollTo().performClick()
        compose.onNodeWithText("Bank").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(setOf("com.bank.app"), allowed)
        compose.onNodeWithText("Wallpaper colors").performScrollTo().performClick()
        assertEquals(true, dynamic)
        compose.onNodeWithText("Diagnostics").performScrollTo().performClick()
        compose.onNodeWithText("Lists: 1 (1 on, 0 paused)", substring = true).assertExists()
        compose.onNodeWithText("Share report").performScrollTo().performClick()
        assertTrue(shared!!.startsWith("FocusGuard t"))
    }

    @Test fun neverBlockedAppsCanBeAddedAndRemovedAgain() {
        val system = setOf("com.android.settings")
        val saved = mutableListOf<Set<String>>()
        var state by mutableStateOf(
            AppUiState(
                config,
                health = healthy,
                now = now,
                apps = listOf(AppInfo("com.bank.app", "Bank"), AppInfo("com.maps.app", "Maps"), AppInfo("com.android.settings", "Settings app")),
                appsLoaded = true,
                essentials = system,
            ),
        )
        val actions = AppActions(onSetAlwaysAllowed = { chosen ->
            saved += chosen
            state = state.copy(config = state.config.copy(alwaysAllowed = chosen), essentials = system + chosen)
        })
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { AppRoot(state, "t", actions, startTab = Tab.SETTINGS) }
            }
        }
        compose.onNodeWithText("Never-blocked apps").performScrollTo().performClick()
        compose.onNodeWithText("Settings app").assertDoesNotExist()
        compose.onNodeWithText("Bank").performClick()
        compose.onNodeWithText("Maps").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(setOf("com.bank.app", "com.maps.app"), saved.last())
        compose.onNodeWithText("Never-blocked apps").performScrollTo().performClick()
        compose.onNodeWithText("Settings app").assertDoesNotExist()
        compose.onNode(hasText("Bank") and isToggleable()).assertIsOn()
        compose.onNodeWithText("Bank").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(setOf("com.maps.app"), saved.last())
        compose.onNodeWithText("Never-blocked apps").performScrollTo().performClick()
        compose.onNodeWithText("Maps").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(emptySet(), saved.last())
    }

    @Test fun settingsHideNotificationsAndAskForAccessWhenMissing() {
        var hide: Boolean? = null
        var opened = 0
        var health by mutableStateOf(healthy)
        val actions = AppActions(onHideNotificationsChange = { hide = it }, onOpenNotificationAccess = { opened++ })
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { AppRoot(AppUiState(config.copy(hideNotifications = true), health = health, now = now), "t", actions, startTab = Tab.SETTINGS) }
            }
        }
        compose.onNodeWithText("Allow notification access").performScrollTo().performClick()
        assertEquals(1, opened)
        compose.onNodeWithText("Lock protection may cover", substring = true).assertDoesNotExist()
        health = healthy.copy(notificationAccess = true)
        compose.onNodeWithText("Open notification access").performScrollTo().assertIsDisplayed()
        health = healthy.copy(notificationAccess = true, notificationListening = true)
        compose.onAllNodes(hasText("notification access", substring = true)).assertCountEquals(0)
        compose.onNodeWithText("Hide notifications from blocked apps").performScrollTo().performClick()
        assertEquals(false, hide)
    }

    @Test fun duringAProtectedLockSettingsSaysNotificationAccessMayWait() {
        val state = AppUiState(config.copy(hideNotifications = true), health = healthy, now = now, runtime = RuntimeState(locks = listOf(dayLock.copy(guard = true))))
        show(state, AppActions(), Tab.SETTINGS)
        compose.onNodeWithText("Lock protection may cover Android's page for this", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Allow notification access").performScrollTo().assertIsDisplayed()
    }

    @Test fun theDebugCaptureToolWalksThroughItsStates() {
        var captures = 0
        var shares = 0
        var state by mutableStateOf(AppUiState(config, health = healthy, now = now, debugTools = true))
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme {
                    ProtectionScreen(null, false, state.debugTools, state.capture, {}, {}, { captures++ }, { shares++ }, {})
                }
            }
        }
        compose.onNodeWithText("Not protecting right now").assertIsDisplayed()
        compose.onNodeWithText("Capture the next screen").performScrollTo().performClick()
        assertEquals(1, captures)
        state = state.copy(capture = CaptureState.Waiting(1_000))
        compose.onNodeWithText("Open the Settings screen within 30 seconds.").performScrollTo().assertIsDisplayed()
        state = state.copy(capture = CaptureState.Done(ScreenSnapshot("com.android.settings", nodes = listOf(SnapNode("A"), SnapNode("B")))))
        compose.onNodeWithText("Captured com.android.settings · 2 items").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Share capture").performScrollTo().performClick()
        assertEquals(1, shares)
    }

    @Test fun theGuardScreenShowsTheLockAndItsExits() {
        var home = 0
        var asked = 0
        var locks = 0
        compose.setContent {
            FocusGuardTheme {
                GuardScreen(GuardUi(GuardSurface.UNINSTALL, "Locked until Sat 12:00", hasGuardian = true), { home++ }, { asked++ }, { locks++ })
            }
        }
        compose.onNodeWithText("FocusGuard is protected").assertIsDisplayed()
        compose.onNodeWithText("Uninstalling FocusGuard is paused until your lock ends.").assertIsDisplayed()
        compose.onNodeWithText("Locked until Sat 12:00").assertIsDisplayed()
        compose.onNodeWithText("Ask guardian").performClick()
        compose.onNodeWithText("Lock options").performClick()
        compose.onNodeWithText("Go home").performScrollTo().performClick()
        assertEquals(Triple(1, 1, 1), Triple(home, asked, locks))
        assertEquals(GuardSurface.entries.size, GuardSurface.entries.map { it.guardText() }.toSet().size)
    }

    @Test fun aRunningLockOffersTheGuardianAndTheEmergencyExit() {
        var asked: GuardianRequest? = null
        var emergency: String? = null
        val state = AppUiState(config, health = healthy, now = now, runtime = RuntimeState(locks = listOf(dayLock), partner = partner))
        show(state, AppActions(onGuardian = { asked = it }, onRequestEmergency = { emergency = it }), Tab.SETTINGS)
        compose.onNodeWithText("See your locks").performScrollTo().performClick()
        compose.onNodeWithText("Guardian code").performClick()
        compose.onNodeWithText("15-minute break").performClick()
        assertEquals(GuardianAction.Break("l1", emptySet(), 15), asked?.action)
        compose.onNodeWithText("Emergency exit (wait 1 day)").performScrollTo().performClick()
        compose.onNodeWithText("Start the wait").performClick()
        assertEquals("l1", emergency)
    }

    @Test fun lockedListsCannotBePausedAndShowTheirBreak() {
        val pause = LockBreak("l1", setOf("d"), now, now + 15 * 60_000L)
        val state = AppUiState(config, health = healthy, now = now, runtime = RuntimeState(locks = listOf(dayLock), breaks = listOf(pause)))
        show(state, AppActions(), Tab.BLOCKS)
        compose.onNode(isToggleable()).assertIsNotEnabled()
        compose.onAllNodesWithText("Locked until tomorrow 12:00", substring = true).assertCountEquals(2)
        compose.onNodeWithText("On a break until 12:15").assertExists()
        compose.onNodeWithText("Lock options").performClick()
        compose.onNodeWithText("Emergency exit (wait 1 day)").assertIsDisplayed()
    }

    @Test fun aLockedSessionAsksForTheGuardianAndTheSetupCanLockOne() {
        var stops = 0
        val session = FocusSession("f", now, now + hour)
        val locked = Lock("s", sessionId = "f", startedAt = now, endsAt = now + hour, cooldownHours = 12)
        val state = AppUiState(config, health = healthy, now = now, session = session, runtime = RuntimeState(session = session, locks = listOf(locked), partner = partner))
        show(state, AppActions(onStopFocus = { stops++ }), Tab.FOCUS)
        compose.onNodeWithText("Guardian code").performClick()
        assertEquals(1, stops)
        compose.onNodeWithText("Ask your guardian for a code").assertIsDisplayed()
    }

    @Test fun aSessionCanBeLockedWhenItStarts() {
        var started: FocusPrefs? = null
        show(AppUiState(config, health = healthy, now = now), AppActions(onStartFocus = { p, _ -> started = p }), Tab.FOCUS)
        compose.onNodeWithText("Lock this session").performScrollTo().performClick()
        compose.onNodeWithText("Strict mode stays on until then.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Start 45 min session").performScrollTo().performClick()
        assertEquals(true, started?.locked)
    }

    @Test fun theGuardianDialogSendsTheCodeAndShowsWhatWentWrong() {
        var sent: String? = null
        val request = GuardianRequest("End the lock", "Enter the code.", GuardianAction.EndLock("l1"))
        var ui by mutableStateOf(AppUiState(config, health = healthy, now = now, runtime = RuntimeState(locks = listOf(dayLock), partner = partner), guardian = GuardianUi(request)))
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { AppRoot(ui, "t", AppActions(onGuardianCode = { sent = it }), startTab = Tab.TODAY) }
            }
        }
        compose.onNode(hasText("Guardian code or PIN")).performTextInput("123456")
        compose.onNodeWithText("Unlock").performClick()
        assertEquals("123456", sent)
        ui = ui.copy(guardian = GuardianUi(request, message = "That code didn't work. 4 more tries before a wait."))
        compose.onNodeWithText("That code didn't work. 4 more tries before a wait.").assertIsDisplayed()
        compose.onNodeWithText("I have the recovery code").performClick()
        compose.onNode(hasText("Recovery code")).assertExists()
    }

    @Test fun withoutAGuardianALooseningEditPointsToTheLockOptions() {
        val reasons = listOf("removes Instagram from \"Distractions\"")
        val withGuardian = looseningRequest("Save \"Distractions\"", reasons, hasGuardian = true) { it }
        assertIs<GuardianAction.SaveConfig>(withGuardian.request?.action)
        assertEquals(false, withGuardian.noGuardian)
        var ui by mutableStateOf(
            AppUiState(config, health = healthy, now = now, runtime = RuntimeState(locks = listOf(dayLock)), guardian = looseningRequest("Save \"Distractions\"", reasons, hasGuardian = false) { it }),
        )
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { AppRoot(ui, "t", AppActions(onGuardianDismiss = { ui = ui.copy(guardian = GuardianUi()) }), startTab = Tab.BLOCKS) }
            }
        }
        compose.onNodeWithText("emergency exit can end the lock early", substring = true).assertIsDisplayed()
        compose.onNode(hasText("Guardian code or PIN")).assertDoesNotExist()
        compose.onNode(hasText("Lock options") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Emergency exit (wait 1 day)").assertIsDisplayed()
        assertEquals(GuardianUi(), ui.guardian)
    }

    @Test fun aLockedSessionOffersToEndTheSessionInsteadOfBreaks() {
        var asked: GuardianRequest? = null
        val sessionLock = Lock("s1", sessionId = "f", startedAt = now, endsAt = now + hour, cooldownHours = 12)
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { LocksScreen(listOf(sessionLock), emptyList(), config.blocklists, true, {}, {}, {}, {}, { asked = it }, {}, {}, {}) }
            }
        }
        compose.onNodeWithText("Guardian code").performClick()
        compose.onNodeWithText("15-minute break").assertDoesNotExist()
        compose.onNodeWithText("End focus session").performClick()
        assertEquals(GuardianAction.StopSession, asked?.action)
    }

    @Test fun theRecoveryCodeCannotBeSkippedWithBack() {
        var back = 0
        var dispatcher: OnBackPressedDispatcher? = null
        compose.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            FocusGuardTheme { PairingScreen(PairingUi(recovery = "ABCD-EFGH-IJKL-MNOP"), { null }, { _, _, _ -> }, {}, { back++ }) }
        }
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.runOnIdle { dispatcher!!.onBackPressed() }
        assertEquals(0, back)
        compose.onNodeWithText("ABCD-EFGH-IJKL-MNOP").assertIsDisplayed()
    }

    @Test fun pausedListsSayLockingTurnsThemOn() {
        val paused = config.copy(blocklists = config.blocklists.map { it.copy(enabled = false) })
        show(AppUiState(paused, health = healthy, now = now), AppActions(), Tab.BLOCKS)
        compose.onNodeWithText("Lock lists").performClick()
        compose.onNodeWithText("Paused now. Locking turns it on.", substring = true).assertIsDisplayed()
    }

    @Test fun theUninstallShieldWithoutALockSaysYouCanStillUninstall() {
        var usage by mutableStateOf(false)
        compose.setContent {
            FocusGuardTheme {
                ProtectionScreen(null, false, false, CaptureState.Idle, {}, {}, {}, {}, {}, deviceAdmin = true, usageEngine = usage)
            }
        }
        compose.onNodeWithText("uninstall FocusGuard any time", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("can't be uninstalled until", substring = true).assertCountEquals(0)
        usage = true
        compose.onNodeWithText("uninstall FocusGuard any time", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Accessibility stays off for your payment apps", substring = true).assertIsDisplayed()
    }

    @Test fun aLockedSessionDoesNotPromiseAHoldToStop() {
        show(AppUiState(config.copy(focus = FocusPrefs(locked = true)), health = healthy, now = now), AppActions(), Tab.FOCUS)
        compose.onNodeWithText("You can stop early by holding the stop button for 2 seconds.").assertDoesNotExist()
        compose.onNodeWithText("A locked session runs to the end", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun pairingWalksFromTheQrCodeToTheRecoveryCode() {
        var confirmed: Pair<String, String?>? = null
        var done = 0
        var ui by mutableStateOf(PairingUi())
        val pairing = Pairing(ByteArray(20), "otpauth://totp/FocusGuard:Phone?secret=AAAA", "AAAA AAAA")
        compose.setContent {
            FocusGuardTheme { PairingScreen(ui, { pairing }, { _, code, pin -> confirmed = code to pin }, { done++ }, {}) }
        }
        compose.onNodeWithText("Start").performClick()
        compose.onNodeWithText("AAAA AAAA").assertIsDisplayed()
        compose.onNodeWithText("They've added it").performScrollTo().performClick()
        compose.onNode(hasText("Code from their app")).performTextInput("123456")
        compose.onNodeWithText("Confirm").performScrollTo().performClick()
        assertEquals("123456" to null, confirmed)
        ui = PairingUi(recovery = "ABCD-EFGH-IJKL-MNOP")
        compose.onNodeWithText("ABCD-EFGH-IJKL-MNOP").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsNotEnabled()
        compose.onNodeWithText("I saved it somewhere safe").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, done)
    }

    @Test fun settingsShowTheGuardianAndActivity() {
        val events = listOf(IntegrityEvent(now - hour, IntegrityKind.GUARDIAN_ADDED), IntegrityEvent(now, IntegrityKind.GUARDIAN_BREAK, "15"))
        val state = AppUiState(config, health = healthy, now = now, runtime = RuntimeState(partner = partner, integrity = events))
        show(state, AppActions(), Tab.SETTINGS)
        compose.onNodeWithText("Their authenticator app's code ends locks early or gives a break").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Remove guardian").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("No lock is running, so you can uninstall right now.").assertExists()
        compose.onNodeWithText("Lock activity").performScrollTo().performClick()
        compose.onNodeWithText("Guardian code gave a 15-minute break").assertIsDisplayed()
        assertEquals("A lock was ended with the emergency exit", IntegrityEvent(0, IntegrityKind.EMERGENCY_USED).describe())
        assertIs<String>(IntegrityKind.entries.map { IntegrityEvent(0, it).describe() }.last())
    }
}
