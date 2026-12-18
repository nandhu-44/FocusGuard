package com.focusguard.app.ui

import androidx.compose.ui.test.performTextReplacement
import com.focusguard.core.model.CustomDns
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.blocks.BlocklistEditorScreen
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.onboarding.OnboardingScreen
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.app.ui.web.WebAction
import com.focusguard.app.ui.web.WebsitesScreen
import com.focusguard.app.vpn.WebState
import com.focusguard.app.vpn.WebStatus
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.Goal
import com.focusguard.core.net.BlockedLookup
import com.focusguard.app.ui.web.describe
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class WebsitesFlowTest {
    @get:Rule val compose = createComposeRule()

    private val healthy = HealthState(accessibilityEnabled = true, serviceRunning = true)

    private fun editor(initial: Blocklist, webReady: Boolean = true, onTurnOn: () -> Unit = {}, onSave: (Blocklist) -> Unit = {}) =
        compose.setContent {
            FocusGuardTheme {
                BlocklistEditorScreen(initial, false, emptyList(), true, emptyMap(), emptySet(), true, {}, onSave, {}, {}, webReady, onTurnOn)
            }
        }

    private val siteField get() = compose.onNode(hasSetTextAction() and hasText("Add a site"))

    @Test fun sitesAreNormalisedValidatedAndRemovable() {
        var saved: Blocklist? = null
        editor(Blocklist("s", "Sites"), onSave = { saved = it })
        siteField.performScrollTo().performTextInput("https://www.Example.com/watch?v=1")
        compose.onNodeWithContentDescription("Add site").performClick()
        compose.onNodeWithContentDescription("Remove example.com").assertIsDisplayed()
        siteField.performTextInput("not a site")
        siteField.performImeAction()
        compose.onNodeWithText("Enter a site like example.com").assertIsDisplayed()
        compose.onNode(hasText("Save") and hasClickAction()).performClick()
        assertEquals(setOf("example.com"), saved?.domains)
        compose.onNodeWithContentDescription("Remove example.com").performClick()
        compose.onNodeWithContentDescription("Remove example.com").assertDoesNotExist()
    }

    @Test fun servicesStartWithThePopularOnesAndExpand() {
        editor(Blocklist("s", "Sites", services = setOf("instagram")))
        compose.onNodeWithText("Threads").assertDoesNotExist()
        compose.onNodeWithText("Show all", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Threads").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Games are blocked as apps", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Show fewer").performScrollTo().performClick()
        compose.onNodeWithText("Threads").assertDoesNotExist()
    }

    @Test fun editorOffersToTurnWebsiteBlockingOn() {
        var turnedOn = false
        editor(Blocklist("s", "Sites", domains = setOf("example.com")), webReady = false, onTurnOn = { turnedOn = true })
        compose.onNodeWithText("Website blocking is off", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Turn on") and hasClickAction()).performScrollTo().performClick()
        assertTrue(turnedOn)
    }

    @Test fun scheduleDaysAreCompactTogglesNamedForScreenReaders() {
        editor(Blocklist("s", "Sites", services = setOf("instagram")))
        compose.onNodeWithText("Schedule").performClick()
        compose.onNodeWithContentDescription("Saturday").performClick()
        compose.onNodeWithText("Mon, Tue, Wed, Thu, Fri, Sat").assertIsDisplayed()
    }

    @Test fun websitesScreenShowsStatusSwitchesAndRecentBlocks() {
        var action: WebAction? = null
        var strict: Boolean? = null
        var cleared = false
        val recent = listOf(BlockedLookup(0, "www.instagram.com", "Distractions"), BlockedLookup(0, "dns.google", null))
        compose.setContent {
            FocusGuardTheme {
                WebsitesScreen(
                    WebStatus(WebState.NEEDS_PERMISSION), webBlocking = true, strictDns = false, recent = recent, is24h = true,
                    onBack = {}, onAction = { action = it }, onSetWebBlocking = {}, onSetStrictDns = { strict = it },
                    onClearRecent = { cleared = true }, now = 0, zone = ZoneId.of("UTC"),
                )
            }
        }
        compose.onNodeWithText("Allow website blocking").assertIsDisplayed()
        compose.onNode(hasText("Allow") and hasClickAction()).performClick()
        assertEquals(WebAction.ALLOW, action)
        compose.onNodeWithText("Strict mode").performClick()
        assertEquals(true, strict)
        compose.onNodeWithText("www.instagram.com").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Encrypted DNS bypass").assertIsDisplayed()
        compose.onNode(hasText("Clear") and hasClickAction()).performScrollTo().performClick()
        assertTrue(cleared)
    }

    @Test fun customDnsIsTypedCheckedAndSaved() {
        var saved: CustomDns? = null
        var custom by mutableStateOf(CustomDns())
        compose.setContent {
            FocusGuardTheme {
                WebsitesScreen(
                    WebStatus(WebState.ON, activeLists = listOf("Distractions"), customDns = custom.servers.size), webBlocking = true, strictDns = false, recent = emptyList(),
                    is24h = true, onBack = {}, onAction = {}, onSetWebBlocking = {}, onSetStrictDns = {}, onClearRecent = {},
                    now = 0, zone = ZoneId.of("UTC"), customDns = custom, onSetCustomDns = { saved = it },
                )
            }
        }
        compose.onNodeWithText("your network's own DNS server", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Server IP addresses").performScrollTo().performTextInput("one.one.one.one")
        compose.onNode(hasText("Save") and hasClickAction()).performScrollTo().performClick()
        assertEquals(null, saved)
        compose.onNodeWithText("not its name", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Server IP addresses").performTextReplacement("192.168.1.2, 2001:DB8::53")
        compose.onNode(hasText("Save") and hasClickAction()).performScrollTo().performClick()
        assertEquals(CustomDns(listOf("192.168.1.2", "2001:db8::53")), saved)
        custom = saved!!
        compose.onNodeWithText("Distractions · Custom DNS").assertIsDisplayed()
        compose.onNodeWithText("go to your Custom DNS instead", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Use network DNS") and hasClickAction()).performScrollTo().performClick()
        assertEquals(CustomDns(), saved)
    }

    @Test fun encryptedDnsTakesAServerNameAndOptionalAddresses() {
        var saved: CustomDns? = null
        var custom by mutableStateOf(CustomDns())
        var status by mutableStateOf(WebStatus(WebState.ON, activeLists = listOf("Distractions")))
        compose.setContent {
            FocusGuardTheme {
                WebsitesScreen(
                    status, webBlocking = true, strictDns = false, recent = emptyList(),
                    is24h = true, onBack = {}, onAction = {}, onSetWebBlocking = {}, onSetStrictDns = {}, onClearRecent = {},
                    now = 0, zone = ZoneId.of("UTC"), customDns = custom, onSetCustomDns = { saved = it },
                )
            }
        }
        compose.onNode(hasText("Encrypted") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Server name").performScrollTo().performTextInput("192.168.1.2")
        compose.onNode(hasText("Save") and hasClickAction()).performScrollTo().performClick()
        assertEquals(null, saved)
        compose.onNodeWithText("field below", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Server name").performTextReplacement("tls://DNS.Example.com")
        compose.onNode(hasText("Save") and hasClickAction()).performScrollTo().performClick()
        assertEquals(CustomDns(dotHost = "dns.example.com"), saved)
        custom = saved!!
        status = status.copy(encryptedDns = true, encryptedDnsFailing = true)
        compose.onNodeWithText("Distractions · Custom DNS").assertIsDisplayed()
        compose.onNodeWithText("can't reach dns.example.com on port 853", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Server IP addresses (optional)").performScrollTo().performTextInput("10.0.0.53")
        compose.onNode(hasText("Save") and hasClickAction()).performScrollTo().performClick()
        assertEquals(CustomDns(listOf("10.0.0.53"), "dns.example.com"), saved)
    }

    @Test fun aCancelledUseNetworkDnsKeepsTheEncryptedSettingsOnScreen() {
        var asked = 0
        compose.setContent {
            FocusGuardTheme {
                WebsitesScreen(
                    WebStatus(WebState.ON, activeLists = listOf("Distractions"), encryptedDns = true, encryptedDnsFailing = true, locked = true),
                    webBlocking = true, strictDns = false, recent = emptyList(), is24h = true, onBack = {}, onAction = {}, onSetWebBlocking = {},
                    onSetStrictDns = {}, onClearRecent = {}, now = 0, zone = ZoneId.of("UTC"),
                    customDns = CustomDns(dotHost = "dns.example.com"), onSetCustomDns = { asked++ },
                )
            }
        }
        compose.onNodeWithText("needs your guardian's code or the emergency exit", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("mobile data", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Use network DNS") and hasClickAction()).performScrollTo().performClick()
        assertEquals(1, asked)
        compose.onNodeWithText("dns.example.com").performScrollTo().assertIsDisplayed()
    }

    @Test fun customDnsAloneReadsAsCustomDns() {
        val copy = WebStatus(WebState.ON, customDns = 1).describe(0, ZoneId.of("UTC"), true)
        assertEquals("Custom DNS", copy.body)
        val lists = WebStatus(WebState.ON, until = 3_600_000, activeLists = listOf("Distractions")).describe(0, ZoneId.of("UTC"), true)
        assertEquals("Distractions · until 01:00", lists.body)
    }

    @Test fun strictModeNeedsWebsiteBlockingOn() {
        compose.setContent {
            FocusGuardTheme {
                WebsitesScreen(WebStatus(WebState.OFF), false, false, emptyList(), true, {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithText("Website blocking is off").assertIsDisplayed()
        compose.onNode(hasText("Strict mode")).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Strict mode", substring = true)).assertIsNotEnabled()
    }

    @Test fun settingsLeadsToTheWebsitesScreenAndTodayFlagsProblems() {
        var privateDns = false
        val state = AppUiState(
            Config(onboardingDone = true, goal = Goal.DAILY_GUARD, blocklists = listOf(Blocklist("d", "Distractions", services = setOf("instagram")))),
            health = healthy,
            web = WebStatus(WebState.PRIVATE_DNS, privateDnsHost = "dns.adguard.com"),
        )
        compose.setContent {
            FocusGuardTheme { AppRoot(state, "t", AppActions(onOpenPrivateDnsSettings = { privateDns = true }), startTab = Tab.TODAY) }
        }
        compose.onNodeWithText("Private DNS is in the way").assertIsDisplayed()
        compose.onNodeWithText("Open network settings").performScrollTo().performClick()
        assertTrue(privateDns)
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Website blocking").performClick()
        compose.onNodeWithText("Private DNS is set to dns.adguard.com", substring = true).assertIsDisplayed()
    }

    @Test fun onboardingOffersWebsiteBlocking() {
        var allowed = false
        compose.setContent {
            FocusGuardTheme {
                OnboardingScreen(emptyMap(), true, false, {}, {}, { _, _ -> }, 2, Goal.DAILY_GUARD, webConsented = false, onAllowWebBlocking = { allowed = true })
            }
        }
        compose.onNodeWithText("Allow website blocking").performScrollTo().performClick()
        assertTrue(allowed)
    }
}
