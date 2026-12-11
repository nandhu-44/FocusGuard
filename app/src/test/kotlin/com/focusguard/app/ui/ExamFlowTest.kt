package com.focusguard.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.focusguard.app.exam.ExamDraft
import com.focusguard.app.system.AppInfo
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.exam.ExamSetupScreen
import com.focusguard.app.ui.exam.ExamStatusScreen
import com.focusguard.app.ui.focus.LocalFixedNow
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.core.exam.Exam
import com.focusguard.core.exam.UninstallItem
import com.focusguard.core.exam.UninstallStatus
import com.focusguard.core.exam.VaultApp
import com.focusguard.core.lock.Lock
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.time.DayMath
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import kotlin.test.assertEquals
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ExamFlowTest {
    @get:Rule val compose = createComposeRule()

    private val now = 1_796_558_400_000L
    private val hour = Lock.HOUR_MS
    private val healthy = HealthState(accessibilityEnabled = true, serviceRunning = true)
    private val lists = listOf(Blocklist("d", "Distractions", services = setOf("instagram")))
    private val serviceApps = mapOf(
        "instagram" to listOf(AppInfo("com.instagram.android", "Instagram")),
        "youtube" to listOf(AppInfo("com.google.android.youtube", "YouTube", preinstalled = true)),
    )
    private val servicePackages = mapOf("instagram" to "com.instagram.android", "youtube" to "com.google.android.youtube")

    private fun setup(vault: List<VaultApp> = emptyList(), onStart: (ExamDraft) -> Unit = {}, onReinstall: (String) -> Unit = {}, onAppInfo: (String) -> Unit = {}) =
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme {
                    ExamSetupScreen(lists, serviceApps, servicePackages, emptyList(), true, emptySet(), false, vault, {}, {}, onStart, {}, onAppInfo, onReinstall, {}, {})
                }
            }
        }

    @Test fun anExamIsSetUpFromYourListsWithOptionalUninstalls() {
        var draft: ExamDraft? = null
        var info: String? = null
        setup(onStart = { draft = it }, onAppInfo = { info = it })
        compose.onNodeWithText("Ends", substring = true).assertIsDisplayed()
        compose.onNodeWithText("YouTube").performScrollTo().performClick()
        compose.onNodeWithText("Preinstalled · stays blocked").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("App info") and hasClickAction()).performScrollTo().performClick()
        assertEquals("com.google.android.youtube", info)
        compose.onNodeWithText("Start exam lock").performScrollTo().performClick()
        compose.onNodeWithText("Start your exam lock?").assertIsDisplayed()
        compose.onNode(hasText("Start") and hasClickAction()).performClick()
        val created = draft!!
        assertEquals(DayMath.at(DayMath.epochDay(now, ZoneId.systemDefault()) + 7, 18 * 60, ZoneId.systemDefault()), created.endsAt)
        assertEquals(setOf("instagram", "youtube"), created.services)
        assertEquals(setOf("d"), created.otherLists)
        assertEquals(setOf("com.google.android.youtube"), created.keep)
        assertEquals(emptySet(), created.uninstall)
        assertEquals(48, created.cooldownHours)
        assertEquals(true, created.guard)
    }

    @Test fun protectionCanBeTurnedOffForAnExam() {
        var draft: ExamDraft? = null
        setup(onStart = { draft = it })
        compose.onNodeWithText("Protect FocusGuard during this lock").performScrollTo().performClick()
        compose.onNodeWithText("Start exam lock").performScrollTo().performClick()
        compose.onNode(hasText("Start") and hasClickAction()).performClick()
        assertEquals(false, draft?.guard)
    }

    @Test fun choosingAnAppToUninstallPutsItInTheDraft() {
        var draft: ExamDraft? = null
        setup(onStart = { draft = it })
        compose.onNodeWithText("3 · Uninstall for the exam (optional)").performScrollTo()
        compose.onAllNodes(hasText("Instagram") and hasClickAction()).onLast().performScrollTo().performClick()
        compose.onNodeWithText("Start exam lock").performScrollTo().performClick()
        compose.onNodeWithText("Then Android asks you to confirm uninstalling 1 app.", substring = true).assertExists()
        compose.onNode(hasText("Start") and hasClickAction()).performClick()
        assertEquals(setOf("com.instagram.android"), draft?.uninstall)
    }

    @Test fun defaultsAppearOnceInstalledAppsAreKnown() {
        var draft: ExamDraft? = null
        var known by mutableStateOf(emptyMap<String, List<AppInfo>>())
        var loaded by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme {
                    ExamSetupScreen(
                        lists, known, servicePackages, emptyList(), true, emptySet(), false, emptyList(), {}, {}, { draft = it }, {}, {}, {}, {}, {},
                        serviceAppsLoaded = loaded,
                    )
                }
            }
        }
        known = serviceApps
        loaded = true
        compose.onNodeWithText("Start exam lock").performScrollTo().performClick()
        compose.onNode(hasText("Start") and hasClickAction()).performClick()
        assertEquals(setOf("instagram"), draft?.services)
    }

    @Test fun lockedListsAddTheirAppsToStepThreeAndPausedOnesSaySo() {
        var draft: ExamDraft? = null
        val game = Blocklist("g", "Games", apps = setOf("com.game"), enabled = false)
        val oldExam = Blocklist("old", "Exam", apps = setOf("com.old"), enabled = false)
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme {
                    ExamSetupScreen(
                        listOf(game, oldExam), serviceApps, servicePackages, listOf(AppInfo("com.game", "Pixel Quest")), true, emptySet(), false, emptyList(),
                        {}, {}, { draft = it }, {}, {}, {}, {}, {},
                        reusableListId = "old",
                    )
                }
            }
        }
        compose.onNodeWithText("Paused now. Locking turns it on.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("com.old", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Pixel Quest").assertDoesNotExist()
        compose.onNodeWithText("Games").performScrollTo().performClick()
        compose.onNodeWithText("Pixel Quest").performScrollTo().performClick()
        compose.onNodeWithText("Start exam lock").performScrollTo().performClick()
        compose.onNodeWithText("Your exam list and \"Games\" stay locked", substring = true).assertExists()
        compose.onNode(hasText("Start") and hasClickAction()).performClick()
        assertEquals(setOf("g"), draft?.otherLists)
        assertEquals(setOf("com.game"), draft?.uninstall)
    }

    @Test fun aSingleExamListStaysLocked() {
        setup()
        compose.onNodeWithText("Distractions").performScrollTo().performClick()
        compose.onNodeWithText("Start exam lock").performScrollTo().performClick()
        compose.onNodeWithText("Your exam list stays locked", substring = true).assertExists()
    }

    @Test fun preinstalledAppsKeepTheirNamesAfterARestart() {
        val exam = Exam("e", "l", "x", keep = listOf("com.oem.gallery"), keepLabels = mapOf("com.oem.gallery" to "Gallery Pro"))
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { ExamStatusScreen(exam, null, emptyList(), emptyList(), emptyMap(), {}, {}, {}, {}, {}) }
            }
        }
        compose.onNodeWithText("Gallery Pro").performScrollTo().assertIsDisplayed()
    }

    @Test fun aRunningExamShowsTheQueueWithContinueAndStop() {
        var continued = 0
        var stopped = 0
        val exam = Exam(
            "e", "l", "x",
            queue = listOf(UninstallItem("com.a", "Alpha", UninstallStatus.REMOVED), UninstallItem("com.b", "Beta", UninstallStatus.SKIPPED), UninstallItem("com.c", "Gamma")),
            paused = true, keep = listOf("com.google.android.youtube"),
        )
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme {
                    ExamStatusScreen(
                        exam, Lock("l", listIds = setOf("x"), startedAt = now, endsAt = now + 72 * hour), listOf(Blocklist("x", "Exam")),
                        listOf(VaultApp("com.a", "Alpha", now)), mapOf("com.google.android.youtube" to "YouTube"), {}, {}, { continued++ }, { stopped++ }, {},
                    )
                }
            }
        }
        compose.onNodeWithText("Removed · in your Exam Vault").assertIsDisplayed()
        compose.onNodeWithText("Skipped · stays blocked").assertIsDisplayed()
        compose.onNodeWithText("Continue").performScrollTo().performClick()
        compose.onNodeWithText("Stop uninstalling").performScrollTo().performClick()
        assertEquals(1 to 1, continued to stopped)
        compose.onNodeWithText("YouTube").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Reinstall").assertDoesNotExist()
    }

    @Test fun afterTheExamTheVaultOffersReinstallLinks() {
        var reinstalled: String? = null
        setup(vault = listOf(VaultApp("com.instagram.android", "Instagram", now)), onReinstall = { reinstalled = it })
        compose.onNodeWithText("Your exam is over. Reinstall what you need from the Play Store.").assertIsDisplayed()
        compose.onNodeWithText("Reinstall").performClick()
        assertEquals("com.instagram.android", reinstalled)
    }

    @Test fun todayPointsToTheVaultAndExamMode() {
        val state = AppUiState(
            Config(onboardingDone = true, blocklists = lists), health = healthy, now = now,
            runtime = RuntimeState(vault = listOf(VaultApp("com.instagram.android", "Instagram", now))), serviceApps = serviceApps,
        )
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) { FocusGuardTheme { AppRoot(state, "t", AppActions(), startTab = Tab.TODAY) } }
        }
        compose.onNodeWithText("Your exam is over. 1 app to reinstall").performScrollTo().performClick()
        compose.onNodeWithText("1 · When does your exam end?").assertIsDisplayed()
    }

    @Test fun theFocusTabOpensExamMode() {
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { AppRoot(AppUiState(Config(onboardingDone = true, blocklists = lists), health = healthy, now = now), "t", AppActions(), startTab = Tab.FOCUS) }
            }
        }
        compose.onNodeWithText("Set up exam mode").performScrollTo().performClick()
        compose.onNodeWithText("Start exam lock").performScrollTo().assertIsDisplayed()
    }
}
