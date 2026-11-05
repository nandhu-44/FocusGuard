package com.focusguard

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArmedTest {
    private val adminScreen = listOf("Activate this device admin app?", "FocusGuard", "Activate")
    private fun bounce(pkg: String, armed: Boolean, unlocked: Boolean = false, texts: List<String> = adminScreen) =
        ScreenRules.shouldBounce(pkg, texts, emptyList(), "FocusGuard", unlocked, armed)

    @Test fun adminActivationNotClosedBeforeArmed() = assertFalse(bounce("com.android.settings", armed = false))
    @Test fun accessibilityScreenNotClosedBeforeArmed() =
        assertFalse(bounce("com.android.settings", armed = false, texts = listOf("Downloaded apps", "FocusGuard", "Off")))
    @Test fun protectedOnceArmed() {
        assertTrue(bounce("com.android.settings", armed = true))
        assertTrue(bounce("com.google.android.packageinstaller", armed = true, texts = listOf("Do you want to uninstall this app?", "FocusGuard")))
    }
    @Test fun unlockedStillWinsWhenArmed() = assertFalse(bounce("com.android.settings", armed = true, unlocked = true))
    @Test fun unrelatedSettingsScreensNeverClosed() {
        assertFalse(bounce("com.android.settings", armed = true, texts = listOf("Wi-Fi", "Bluetooth")))
    }
    @Test fun storeProtectionIgnoresArmedFlag() =
        assertTrue(ScreenRules.shouldBounce("com.android.vending", listOf("Instagram"), listOf("Instagram"), "FocusGuard", false, armed = false))
}
