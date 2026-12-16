package com.focusguard.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.block.BlockScreen
import com.focusguard.app.ui.block.BlockUi
import com.focusguard.app.ui.blocks.BlocksScreen
import com.focusguard.app.ui.focus.LocalFixedNow
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.onboarding.OnboardingScreen
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.core.model.Activation
import com.focusguard.core.model.AppBlocking
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusPreset
import com.focusguard.core.model.ListTemplate
import com.focusguard.core.policy.BlockKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RobolectricConfig
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class PolishFlowTest {
    @get:Rule val compose = createComposeRule()

    private val social = Blocklist("s", "Social", services = setOf("instagram"), activation = Activation.Limited(DailyLimit(minutes = 30, opens = 5)))
    private val usage = DayUsage(day = 20_000, ms = mapOf("com.instagram.android" to 24 * 60_000L), opens = mapOf("com.instagram.android" to 5))

    @Test fun limitListsShowLiveBarsAndSayWhenTheyAreUsedUp() {
        compose.setContent { FocusGuardTheme { BlocksScreen(listOf(social), true, {}, {}, { _, _ -> }, today = usage) } }
        compose.onNodeWithText("24 min of 30 min").assertIsDisplayed()
        compose.onNodeWithText("5 of 5 opens").assertIsDisplayed()
        compose.onNodeWithText("Used up, back at midnight").assertIsDisplayed()
    }

    @Test fun newListOffersTemplates() {
        var picked: ListTemplate? = null
        var blank = 0
        compose.setContent { FocusGuardTheme { BlocksScreen(listOf(social), true, {}, { blank++ }, { _, _ -> }, onNewFromTemplate = { picked = it }) } }
        compose.onNodeWithText("New list").performScrollTo().performClick()
        compose.onNode(hasText("Study hours") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(ListTemplate.STUDY_HOURS, picked)
        compose.onNodeWithText("New list").performScrollTo().performClick()
        compose.onNode(hasText("Blank list") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, blank)
    }

    @Test fun aTemplateOpensTheEditorFilledInEvenWithNothingInstalled() {
        val state = AppUiState(Config(onboardingDone = true, blocklists = listOf(social)), health = HealthState(accessibilityEnabled = true, serviceRunning = true))
        compose.setContent { FocusGuardTheme { AppRoot(state, "t", AppActions(), startTab = Tab.BLOCKS) } }
        compose.onNodeWithText("New list").performScrollTo().performClick()
        compose.onNode(hasText("Night wind-down") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Night wind-down").assertIsDisplayed()
        compose.onNodeWithText("Reminder note (optional)").performScrollTo().assertIsDisplayed()
    }

    @Test fun theBlockScreenShowsYourNoteAndTodaysCount() {
        val ui = BlockUi("com.instagram.android", "Instagram", "Study hours", BlockKind.SCHEDULE, "17:00", note = "Finish the essay first", blockedToday = 3)
        compose.setContent { FocusGuardTheme { BlockScreen(ui, onHome = {}, onOpenApp = {}) } }
        compose.onNodeWithText("Finish the essay first").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Blocked 3 times today").performScrollTo().assertIsDisplayed()
    }

    private class Recorder : HapticFeedback {
        val kinds = mutableListOf<HapticFeedbackType>()
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            kinds += hapticFeedbackType
        }
    }

    @Test fun presetsApplyInOneTapSaveAndGiveHaptics() {
        val deep = FocusPreset("p", "Deep work", minutes = 90)
        val config = Config(onboardingDone = true, blocklists = listOf(social), focus = FocusPrefs(minutes = 25, presets = listOf(deep)))
        val haptics = Recorder()
        var saved: FocusPreset? = null
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics, LocalFixedNow provides 1_796_558_400_000L) {
                FocusGuardTheme {
                    AppRoot(AppUiState(config, health = HealthState(accessibilityEnabled = true, serviceRunning = true)), "t", AppActions(onSaveFocusPreset = { saved = it }), startTab = Tab.FOCUS)
                }
            }
        }
        compose.onNode(hasText("Deep work") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Start ${TimeText.duration(90)} session").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Lock this session").performScrollTo().performClick()
        assertTrue(HapticFeedbackType.ToggleOn in haptics.kinds)
        compose.onNodeWithText("Save as preset").performScrollTo().performClick()
        compose.onNode(hasText("Save") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        val preset = assertNotNull(saved)
        assertEquals(90, preset.minutes)
        assertTrue(preset.locked)
    }

    @Test fun onboardingLetsYouPickPaymentAppFriendlyBlocking() {
        var chosen: AppBlocking? = null
        var health by androidx.compose.runtime.mutableStateOf(HealthState())
        compose.setContent {
            FocusGuardTheme {
                OnboardingScreen(
                    servicePackages = emptyMap(), accessibilityOn = false, showRestrictedHelp = true, onOpenAccessibility = {}, onOpenAppInfo = {},
                    onFinish = { _, _ -> }, startStep = 2, health = health, onChooseEngine = { chosen = it },
                )
            }
        }
        compose.onNodeWithText("Payment-app friendly, uses Usage access").performScrollTo().performClick()
        assertEquals(AppBlocking.USAGE_ACCESS, chosen)
        health = HealthState(engine = AppBlocking.USAGE_ACCESS)
        compose.onNodeWithText("Allow Usage access").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Allow opening the block screen").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Finish, I'll turn it on later").performScrollTo().assertIsDisplayed()
    }
}
