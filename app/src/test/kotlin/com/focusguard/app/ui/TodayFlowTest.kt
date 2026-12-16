package com.focusguard.app.ui

import androidx.compose.ui.test.hasContentDescription
import com.focusguard.core.model.AppBlocking
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.focus.LocalFixedNow
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.app.vpn.WebState
import com.focusguard.app.vpn.WebStatus
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.Partner
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.RuntimeState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RobolectricConfig
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class TodayFlowTest {
    @get:Rule val compose = createComposeRule()

    private val now = 1_796_558_400_000L
    private val healthy = HealthState(accessibilityEnabled = true, serviceRunning = true)
    private val lists = listOf(
        Blocklist("d", "Distractions", services = setOf("instagram")),
        Blocklist("x", "Old exam", services = setOf("tiktok"), enabled = false),
    )
    private val partner = Partner("plain:AA==", "x", "y", pairedAt = now)
    private val everythingOn = AppUiState(
        Config(onboardingDone = true, blocklists = lists, hideNotifications = true),
        health = healthy.copy(deviceAdmin = true),
        web = WebStatus(WebState.ON, strict = true, alwaysOn = true, consented = true, customDns = 1),
        runtime = RuntimeState(partner = partner),
        now = now,
    )

    private fun show(state: AppUiState, tab: Tab = Tab.TODAY) = compose.setContent {
        CompositionLocalProvider(LocalFixedNow provides now) {
            FocusGuardTheme { AppRoot(state, "t", AppActions(), startTab = tab) }
        }
    }

    private fun openDetails() {
        compose.onNodeWithText("What's on").performScrollTo().performClick()
        compose.onNodeWithText("Turned on").assertIsDisplayed()
    }

    private fun openTurnedOn(title: String) {
        show(everythingOn)
        openDetails()
        compose.onNode(hasText(title) and hasClickAction() and hasAnyAncestor(isDialog())).performScrollTo().performClick()
    }

    @Test fun todayShowsEverythingThatIsOnAsPillsWithDetailsOneTapAway() {
        show(everythingOn)
        compose.onNodeWithText("Goal:", substring = true).assertDoesNotExist()
        listOf("Block lists", "Website blocking", "Hiding notifications", "Uninstall shield", "Always-on VPN", "Guardian").forEach {
            compose.onNode(hasContentDescription("$it is on", substring = true) and hasClickAction()).performScrollTo().assertIsDisplayed()
        }
        listOf("1 list", "Quiet alerts", "Shield", "Always-on").forEach { compose.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        openDetails()
        listOf(
            "Distractions · switch each one on or off in Blocks",
            "Blocks sites in every browser and app · Custom DNS · Strict mode",
            "Their code can end a lock early or give a break · in Settings",
        ).forEach { compose.onNodeWithText(it).assertExists() }
    }

    @Test fun aPillOpensItsSettingDirectly() {
        show(everythingOn)
        compose.onNode(hasContentDescription("Website blocking is on", substring = true) and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Block websites").assertIsDisplayed()
    }

    @Test fun usageAccessModeShowsAsAPillThatOpensItsSetup() {
        show(everythingOn.copy(health = healthy.copy(engine = AppBlocking.USAGE_ACCESS, usageAccess = true, overlayAllowed = true, watcherRunning = true)))
        compose.onNode(hasText("Payment-app friendly") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("How FocusGuard closes apps").assertIsDisplayed()
    }

    @Test fun nothingOnMeansNoPills() {
        show(AppUiState(Config(onboardingDone = true), health = healthy, now = now))
        compose.onNodeWithText("What's on").assertDoesNotExist()
    }

    @Test @RobolectricConfig(qualifiers = "w360dp-h640dp")
    fun startFocusAndExamModeFitAboveTheFoldOnASmallPhone() {
        show(everythingOn)
        val bar = compose.onNodeWithText("Settings").fetchSemanticsNode().boundsInRoot
        listOf("Start focus", "Exam mode").forEach {
            val tile = compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot
            kotlin.test.assertTrue(tile.bottom <= bar.top, "$it ends at ${tile.bottom}, the tab bar starts at ${bar.top}")
        }
    }

    @Test fun aProtectedLockInUsageAccessModeDoesNotAskForAccessibility() {
        val state = AppUiState(
            Config(onboardingDone = true, blocklists = lists),
            health = healthy.copy(engine = AppBlocking.USAGE_ACCESS, usageAccess = true, overlayAllowed = true, watcherRunning = true),
            runtime = RuntimeState(locks = listOf(protectedLock)),
            now = now,
        )
        show(state)
        compose.onNodeWithText("Finish protecting your lock").assertDoesNotExist()
    }

    @Test fun theListsRowOpensBlocks() {
        openTurnedOn("Block lists")
        compose.onNodeWithText("Lock lists").assertIsDisplayed()
    }

    @Test fun theWebsiteRowOpensWebsiteBlockingWhereItTurnsOff() {
        openTurnedOn("Website blocking")
        compose.onNodeWithText("Block websites").assertIsDisplayed()
    }

    @Test fun theNotificationsRowOpensTheSwitchInSettings() {
        openTurnedOn("Hiding notifications")
        compose.onNodeWithText("Hide notifications from blocked apps").performScrollTo().assertIsDisplayed()
    }

    @Test fun theShieldRowOpensLockProtectionWithTheOffButton() {
        openTurnedOn("Uninstall shield")
        compose.onNodeWithText("Uninstall shield is on").assertIsDisplayed()
        compose.onNodeWithText("Turn off").performScrollTo().assertIsDisplayed()
    }

    @Test fun theAlwaysOnRowShowsHowToTurnItOff() {
        openTurnedOn("Always-on VPN")
        compose.onNodeWithText("To turn it off:", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun withoutAGuardianTheTileOpensTheSetup() {
        show(AppUiState(Config(onboardingDone = true, blocklists = lists), health = healthy, now = now))
        compose.onNodeWithText("Guardian").performScrollTo().performClick()
        compose.onNodeWithText("Add a guardian").assertIsDisplayed()
    }

    @Test fun blocksShowsTheLockWayOutAndWebsiteSettings() {
        val lock = Lock("l1", listIds = setOf("d"), startedAt = now, endsAt = now + 24 * Lock.HOUR_MS)
        show(everythingOn.copy(web = WebStatus(WebState.OFF), runtime = RuntimeState(locks = listOf(lock))), Tab.BLOCKS)
        compose.onNodeWithText("Off, so sites in your lists still open").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Lock options").performClick()
        compose.onNodeWithText("Emergency exit (wait 1 day)").assertIsDisplayed()
    }

    @Test fun settingsGroupsBlockingAndLocksAndShowsTheShield() {
        show(everythingOn, Tab.SETTINGS)
        compose.onNodeWithText("Blocking").assertIsDisplayed()
        compose.onNodeWithText("Locks and protection").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Shield on").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("No lock is running. This turns off the uninstall shield, then uninstalls.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Old FocusGuard app found").assertDoesNotExist()
    }

    private val protectedLock = Lock("l1", listIds = setOf("d"), startedAt = now, endsAt = now + 24 * Lock.HOUR_MS, guard = true)

    @Test fun aProtectedLockWithoutProtectionAsksToSwitchItOn() {
        var opened = 0
        val state = AppUiState(Config(onboardingDone = true, blocklists = lists), health = healthy, runtime = RuntimeState(locks = listOf(protectedLock)), now = now)
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { AppRoot(state, "t", AppActions(onOpenProtectionSettings = { opened++ })) }
            }
        }
        compose.onNodeWithText("Finish protecting your lock").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Switch on FocusGuard Protection").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test fun lockProtectionExplainsTheStepAndThePaymentTradeOff() {
        var opened = 0
        val state = AppUiState(Config(onboardingDone = true, blocklists = lists), health = healthy, runtime = RuntimeState(locks = listOf(protectedLock)), now = now)
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides now) {
                FocusGuardTheme { AppRoot(state, "t", AppActions(onOpenProtectionSettings = { opened++ }), startTab = Tab.SETTINGS) }
            }
        }
        compose.onNodeWithText("Your lock needs FocusGuard Protection switched on").performScrollTo().performClick()
        compose.onNodeWithText("One more step").assertIsDisplayed()
        compose.onNodeWithText("Payment apps").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Switch on FocusGuard Protection").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test fun runningProtectionIsListedAndNoLongerNags() {
        show(AppUiState(Config(onboardingDone = true, blocklists = lists), health = healthy.copy(protectionOn = true), runtime = RuntimeState(locks = listOf(protectedLock)), now = now))
        compose.onNodeWithText("Finish protecting your lock").assertDoesNotExist()
        compose.onNode(hasContentDescription("FocusGuard Protection is on", substring = true) and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Protected until tomorrow 12:00").assertIsDisplayed()
    }
}
