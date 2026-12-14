package com.focusguard.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsActions
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.focus.LocalFixedNow
import com.focusguard.app.ui.insights.InsightsScreen
import com.focusguard.app.ui.insights.compactDuration
import com.focusguard.app.ui.insights.dayName
import com.focusguard.app.ui.insights.topApps
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import kotlin.test.assertEquals
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class FocusFlowTest {
    @get:Rule val compose = createComposeRule()

    private val now = 1_796_600_000_000L
    private val healthy = HealthState(accessibilityEnabled = true, serviceRunning = true)
    private val lists = listOf(Blocklist("d", "Distractions", services = setOf("instagram")), Blocklist("g", "Games", services = setOf("bgmi")))
    private val config = Config(onboardingDone = true, blocklists = lists)

    private fun focus(state: AppUiState, actions: AppActions, tab: Tab = Tab.FOCUS) = compose.setContent {
        CompositionLocalProvider(LocalFixedNow provides now) {
            FocusGuardTheme { AppRoot(state, "t", actions, startTab = tab) }
        }
    }

    @Test fun startingASessionUsesTheChosenLengthListsAndGoal() {
        var started: Pair<FocusPrefs, String>? = null
        focus(AppUiState(config, health = healthy), AppActions(onStartFocus = { p, g -> started = p to g }))
        compose.onNodeWithText("25 min").performClick()
        compose.onNodeWithContentDescription("5 minutes more").performClick()
        compose.onNodeWithText("Games").performScrollTo().performClick()
        compose.onNode(hasText("What will you work on? (optional)")).performScrollTo().performTextInput("Essay")
        compose.onNodeWithText("Start 30 min session").performScrollTo().performClick()
        val (prefs, goal) = started!!
        assertEquals(30, prefs.minutes)
        assertEquals(setOf("d"), prefs.listIds)
        assertEquals(false, prefs.allowOnly)
        assertEquals("Essay", goal)
    }

    @Test fun aSessionLeavesPausedListsOutUnlessTicked() {
        var started: FocusPrefs? = null
        val paused = Blocklist("x", "Old exam", services = setOf("tiktok"), enabled = false)
        val withPaused = config.copy(blocklists = lists + paused)
        focus(AppUiState(withPaused, health = healthy), AppActions(onStartFocus = { p, _ -> started = p }))
        compose.onNodeWithText("Paused now. Ticking it blocks it for this session only.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start 45 min session").performScrollTo().performClick()
        assertEquals(setOf("d", "g"), started!!.sessionLists(withPaused))
    }

    @Test fun aSessionNeedsAListUnlessItAllowsOnlyChosenApps() {
        focus(AppUiState(config.copy(focus = FocusPrefs(listIds = emptySet())), health = healthy), AppActions())
        compose.onNodeWithText("Start 45 min session").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Allow only…").performScrollTo().performClick()
        compose.onNodeWithText("Choose focus apps").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start 45 min session").performScrollTo().assertIsEnabled()
    }

    @Test fun focusAppsThatAListBlocksAreFlagged() {
        val prefs = FocusPrefs(allowOnly = true, allowedApps = setOf("com.instagram.android"))
        val state = AppUiState(
            config.copy(focus = prefs), health = healthy, appsLoaded = true,
            apps = listOf(com.focusguard.app.system.AppInfo("com.instagram.android", "Instagram"), com.focusguard.app.system.AppInfo("com.notion.id", "Notion")),
        )
        focus(state, AppActions())
        compose.onNodeWithText("Instagram stays blocked by \"Distractions\" during the session.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Change focus apps").performScrollTo().performClick()
        compose.onNodeWithText("Blocked by \"Distractions\"").assertIsDisplayed()
    }

    @Test fun theActiveSessionCountsDownAndStopsOnlyOnPurpose() {
        var stopped = 0
        var extended = 0
        val session = FocusSession("f", now - 60_000, now + 25 * 60_000, allowedApps = setOf("com.notion.id"), goal = "Essay")
        val state = AppUiState(config, health = healthy, session = session, quickApps = listOf("com.dialer"), labels = mapOf("com.notion.id" to "Notion", "com.dialer" to "Phone"))
        focus(state, AppActions(onStopFocus = { stopped++ }, onExtendFocus = { extended += it }))
        compose.onNodeWithText("25:00").assertIsDisplayed()
        compose.onNodeWithText("Essay").assertIsDisplayed()
        compose.onNodeWithText("Notion").assertIsDisplayed()
        compose.onNodeWithText("Phone").assertIsDisplayed()
        compose.onNodeWithText("10 min").performClick()
        assertEquals(10, extended)
        compose.onNodeWithText("Hold to stop").performClick()
        assertEquals(0, stopped)
        compose.onNode(hasContentDescription("Stop session")).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Keep focusing").performClick()
        assertEquals(0, stopped)
        compose.onNode(hasContentDescription("Stop session")).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText("Stop") and hasClickAction()).performClick()
        assertEquals(1, stopped)
    }

    @Test fun todayShowsTheRunningSessionAndTodaysUsage() {
        val session = FocusSession("f", now - 60_000, now + 25 * 60_000, listIds = setOf("d"))
        val today = DayUsage(0, ms = mapOf("a" to 90 * 60_000L), opens = mapOf("a" to 4), focusMs = 30 * 60_000L)
        focus(AppUiState(config, health = healthy, session = session, days = listOf(today)), AppActions(), Tab.TODAY)
        compose.onNodeWithText("Focus · 25:00 left").assertIsDisplayed()
        compose.onNodeWithText("Your chosen lists are blocked").assertIsDisplayed()
        compose.onNodeWithText("1 h 30 min").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("30 min").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("See insights").performScrollTo().performClick()
        compose.onNodeWithText("Insights").assertIsDisplayed()
    }

    @Test fun todayShowsAnAllowOnlySessionEvenWithoutLists() {
        val session = FocusSession("f", now - 60_000, now + 25 * 60_000, allowedApps = setOf("com.notion.id"))
        focus(AppUiState(Config(onboardingDone = true), health = healthy, session = session), AppActions(), Tab.TODAY)
        compose.onNodeWithText("Focus · 25:00 left").assertIsDisplayed()
    }

    @Test fun insightsLetYouPickADayAndReadTheNumbers() {
        val days = listOf(
            DayUsage(20_000, ms = mapOf("a" to 120 * 60_000L), opens = mapOf("a" to 3)),
            DayUsage(20_001, ms = mapOf("b" to 45 * 60_000L, "c" to 30_000L), opens = mapOf("b" to 2, "c" to 1), blocks = 4),
        )
        compose.setContent { FocusGuardTheme { InsightsScreen(days, mapOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma")) {} } }
        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithText("Beta").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Gamma").performScrollTo().assertIsDisplayed()
        compose.onNode(hasContentDescription("Yesterday, 2 h")).performClick().assertIsSelected()
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.onNodeWithText("Alpha").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Show numbers").performScrollTo().performClick()
        compose.onNodeWithText("Hide numbers").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("b", "c"), days[1].topApps(emptyMap()).map { it.pkg })
        assertEquals("2h 5m", compactDuration(125 * 60_000L))
        assertEquals("45m", compactDuration(45 * 60_000L))
        assertEquals("Monday", dayName(java.time.LocalDate.of(2026, 12, 7).toEpochDay(), 30_000, Locale.US))
        compose.onNode(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, true)).assertExists()
    }
}
