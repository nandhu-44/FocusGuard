package com.focusguard.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.app.ui.blocks.budgetLeft
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.theme.FocusGuardTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class BlocksFlowTest {
    @get:Rule val compose = createComposeRule()

    private val healthy = HealthState(accessibilityEnabled = true, serviceRunning = true)
    private val study = Blocklist(
        "study", "Study", services = setOf("youtube"), apps = setOf("com.game"),
        activation = Activation.Scheduled(WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(TimeRange(540, 1020)))),
    )

    private fun blocks(config: Config, actions: AppActions) = compose.setContent {
        FocusGuardTheme { AppRoot(AppUiState(config, health = healthy), "t", actions, startTab = Tab.BLOCKS) }
    }

    private val save get() = compose.onNode(hasText("Save") and hasClickAction())

    @Test fun creatingAListFromTheEmptyState() {
        var saved: Blocklist? = null
        blocks(Config(onboardingDone = true), AppActions(onSaveBlocklist = { list, done -> saved = list; done() }))
        compose.onNodeWithText("Add distractions").performClick()
        compose.onNodeWithText("New block list").assertIsDisplayed()
        save.assertIsNotEnabled()
        compose.onNodeWithText("Reddit").performScrollTo().performClick()
        save.assertIsEnabled().performClick()
        assertEquals("Distractions", saved?.name)
        assertEquals(setOf("reddit"), saved?.services)
        assertEquals(Activation.Always, saved?.activation)
        assertEquals("", saved?.id)
        compose.onNodeWithText("Nothing blocked yet").assertIsDisplayed()
    }

    @Test fun theEditorStaysOpenUntilTheChangeIsSaved() {
        var pending: (() -> Unit)? = null
        blocks(Config(onboardingDone = true, blocklists = listOf(study)), AppActions(onSaveBlocklist = { _, done -> pending = done }))
        compose.onNodeWithText("Study").performClick()
        compose.onNodeWithText("Reddit").performScrollTo().performClick()
        save.performClick()
        compose.onNodeWithText("Edit block list").assertIsDisplayed()
        compose.runOnIdle { pending!!.invoke() }
        compose.onNodeWithText("Weekdays, 09:00 – 17:00").assertIsDisplayed()
    }

    @Test fun scheduleUsesPresetsAndDays() {
        var saved: Blocklist? = null
        blocks(Config(onboardingDone = true), AppActions(onSaveBlocklist = { list, done -> saved = list; done() }))
        compose.onNodeWithText("Add distractions").performClick()
        compose.onNodeWithText("Instagram").performScrollTo().performClick()
        compose.onNodeWithText("Schedule").performScrollTo().performClick()
        compose.onNodeWithText("Weekdays").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("17:00").assertExists()
        compose.onNodeWithText("Evenings").performScrollTo().performClick()
        compose.onNodeWithText("Every day").assertExists()
        save.performClick()
        assertEquals(Activation.Scheduled(WeeklySchedule(WeeklySchedule.ALL_DAYS, listOf(TimeRange(1080, 1320)))), saved?.activation)
    }

    @Test fun aDailyLimitIsBuiltFromChips() {
        var saved: Blocklist? = null
        blocks(Config(onboardingDone = true), AppActions(onSaveBlocklist = { list, done -> saved = list; done() }))
        compose.onNodeWithText("Add distractions").performClick()
        compose.onNodeWithText("Instagram").performScrollTo().performClick()
        compose.onNodeWithText("Limit").performScrollTo().performClick()
        compose.onNodeWithText("Time a day").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1 h").performScrollTo().performClick()
        compose.onNode(hasText("5") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("No limit") and hasClickAction() and isSelected()).assertDoesNotExist()
        save.assertIsEnabled().performClick()
        assertEquals(Activation.Limited(DailyLimit(minutes = 60, opens = 5)), saved?.activation)
    }

    @Test fun aLimitNeedsSomethingToCount() {
        blocks(Config(onboardingDone = true), AppActions())
        compose.onNodeWithText("Add distractions").performClick()
        compose.onNodeWithText("Instagram").performScrollTo().performClick()
        compose.onNodeWithText("Limit").performScrollTo().performClick()
        compose.onAllNodes(hasText("No limit") and hasClickAction())[0].performScrollTo().performClick()
        compose.onNodeWithText("Pick a daily time, a number of opens, or set times.").performScrollTo().assertIsDisplayed()
        save.assertIsNotEnabled()
        compose.onNode(isToggleable() and hasClickAction()).performScrollTo().performClick()
        save.assertIsEnabled()
    }

    @Test fun limitedListsShowTheirLimitAndWhatIsLeft() {
        val social = Blocklist("s", "Social", services = setOf("reddit"), activation = Activation.Limited(DailyLimit(minutes = 30, opens = 5)))
        val today = DayUsage(0, ms = mapOf("com.reddit.frontpage" to 18 * 60_000L), opens = mapOf("com.reddit.frontpage" to 4))
        compose.setContent {
            FocusGuardTheme {
                AppRoot(AppUiState(Config(onboardingDone = true, blocklists = listOf(social)), health = healthy, days = listOf(today)), "t", AppActions(), startTab = Tab.BLOCKS)
            }
        }
        compose.onNodeWithText("30 min a day · 5 opens").assertIsDisplayed()
        compose.onNodeWithText("12 min left today · 1 open left").assertIsDisplayed()
        assertEquals("Time used up today · No opens left today", social.budgetLeft(today.copy(ms = mapOf("com.reddit.frontpage" to 31 * 60_000L), opens = mapOf("com.reddit.frontpage" to 5))))
        assertEquals(null, study.budgetLeft(today))
    }

    @Test fun aSitesOnlyLimitWarnsThatBrowserTimeIsNotCounted() {
        blocks(Config(onboardingDone = true), AppActions())
        compose.onNodeWithText("Add distractions").performClick()
        compose.onNode(hasText("Add a site")).performScrollTo().performTextInput("example.com")
        compose.onNodeWithContentDescription("Add site").performScrollTo().performClick()
        compose.onNodeWithText("Limit").performScrollTo().performClick()
        compose.onNodeWithText("Time spent in a browser isn't counted, so these sites never run out. Use \"Only at set times\" for websites.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test fun existingListShowsItsSummaryAndCanBeDeleted() {
        var deleted: String? = null
        blocks(Config(onboardingDone = true, blocklists = listOf(study)), AppActions(onDeleteBlocklist = { id, done -> deleted = id; done() }))
        compose.onNodeWithText("Study").assertIsDisplayed()
        compose.onNodeWithText("YouTube · 1 other app").assertIsDisplayed()
        compose.onNodeWithText("Weekdays, 09:00 – 17:00").assertIsDisplayed()
        compose.onNodeWithText("Study").performClick()
        compose.onNodeWithText("Edit block list").assertIsDisplayed()
        compose.onNodeWithText("Delete list").performScrollTo().performClick()
        compose.onNode(hasText("Delete") and hasClickAction()).performClick()
        assertEquals("study", deleted)
    }

    @Test fun switchPausesAList() {
        var toggled: Pair<String, Boolean>? = null
        blocks(Config(onboardingDone = true, blocklists = listOf(study)), AppActions(onToggleBlocklist = { id, on -> toggled = id to on }))
        compose.onNode(isToggleable()).performClick()
        assertEquals("study" to false, toggled)
    }
}
