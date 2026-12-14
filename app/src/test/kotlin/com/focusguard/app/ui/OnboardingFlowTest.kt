package com.focusguard.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.focusguard.core.model.Config
import com.focusguard.core.model.Goal
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.onboarding.OnboardingScreen
import com.focusguard.app.ui.theme.FocusGuardTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class OnboardingFlowTest {
    @get:Rule val compose = createComposeRule()

    private val installed = mapOf("instagram" to "com.instagram.android", "youtube" to "com.google.android.youtube")

    private fun onboarding(
        accessibilityOn: Boolean = false,
        startStep: Int = 0,
        initialGoal: Goal? = null,
        onOpenAccessibility: () -> Unit = {},
        onFinish: (Goal, Set<String>) -> Unit = { _, _ -> },
    ) = compose.setContent {
        FocusGuardTheme {
            OnboardingScreen(installed, accessibilityOn, true, onOpenAccessibility, {}, onFinish, startStep, initialGoal)
        }
    }

    @Test fun fullFlowReturnsTheGoalAndPickedServices() {
        var result: Pair<Goal, Set<String>>? = null
        onboarding(onFinish = { goal, services -> result = goal to services })

        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("Exam lock-in").performClick()
        compose.onNodeWithText("Continue").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText("What pulls you in?").assertIsDisplayed()
        compose.onNodeWithText("2 picked", substring = true).assertExists()
        compose.onNodeWithText("TikTok").performScrollTo().performClick()
        compose.onNodeWithText("YouTube").performScrollTo().performClick()
        compose.onNodeWithText("Continue").performScrollTo().performClick()
        compose.onNodeWithText("Turn on the app blocker").assertIsDisplayed()
        compose.onNodeWithText("Switch greyed out", substring = true).assertExists()
        compose.onNodeWithText("Finish, I'll turn it on later").performScrollTo().performClick()

        assertEquals(Goal.EXAM_LOCK_IN to setOf("instagram", "tiktok"), result)
    }

    @Test fun backKeepsEarlierChoices() {
        onboarding()
        compose.onNodeWithText("Guardian-controlled").performClick()
        compose.onNodeWithText("Continue").performScrollTo().performClick()
        compose.onNodeWithText("Back").performScrollTo().performClick()
        compose.onNodeWithText("Continue").assertIsEnabled()
    }

    @Test fun accessibilityButtonOpensSettings() {
        var opened = false
        onboarding(startStep = 2, initialGoal = Goal.DAILY_GUARD, onOpenAccessibility = { opened = true })
        compose.onNodeWithText("Open Accessibility settings").performScrollTo().performClick()
        assertTrue(opened)
    }

    @Test fun whenTheBlockerIsOnFinishIsPlainAndHelpIsHidden() {
        var result: Pair<Goal, Set<String>>? = null
        onboarding(accessibilityOn = true, startStep = 2, initialGoal = Goal.DAILY_GUARD, onFinish = { g, s -> result = g to s })
        compose.onNodeWithText("App blocker is on").assertIsDisplayed()
        compose.onNodeWithText("Switch greyed out", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Finish").performScrollTo().performClick()
        assertEquals(Goal.DAILY_GUARD to setOf("instagram", "youtube"), result)
    }

    @Test fun bottomTabsSwitchScreens() {
        compose.setContent {
            FocusGuardTheme { AppRoot(AppUiState(Config(onboardingDone = true, goal = Goal.DAILY_GUARD)), "2.0.0-test", AppActions()) }
        }
        compose.onNodeWithText("Today so far").assertIsDisplayed()
        compose.onNodeWithText("Goal:", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Blocks").performClick()
        compose.onNodeWithText("Nothing blocked yet").assertIsDisplayed()
        compose.onNodeWithText("Focus").performClick()
        compose.onNodeWithText("Start a focus session").assertIsDisplayed()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Appearance").performScrollTo().assertIsDisplayed()
    }

    @Test fun todayOffersToTurnProtectionOn() {
        var opened = false
        compose.setContent {
            FocusGuardTheme {
                AppRoot(AppUiState(Config(onboardingDone = true)), "t", AppActions(onOpenAccessibility = { opened = true }))
            }
        }
        compose.onNodeWithText("Protection is off").assertIsDisplayed()
        compose.onNode(hasText("Turn on") and hasClickAction()).performClick()
        assertTrue(opened)
    }

    @Test fun uninstallIsAlwaysOfferedWhenNoLockIsRunning() {
        var uninstallRequested = false
        compose.setContent {
            FocusGuardTheme {
                AppRoot(
                    AppUiState(Config(onboardingDone = true), health = HealthState(true, true, false)),
                    "t",
                    AppActions(onUninstall = { uninstallRequested = true }),
                    startTab = Tab.SETTINGS,
                )
            }
        }
        compose.onNode(hasText("Uninstall FocusGuard") and hasClickAction()).performScrollTo().performClick()
        assertTrue(uninstallRequested)
    }
}
