package com.focusguard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EssentialsTest {
    private val set = Essentials.build("com.focusguard", listOf("launcher"), "my.dialer", "vendor.camera", listOf("my.keyboard"), false)

    @Test fun phoneAndCameraAreNeverRestricted() {
        listOf("my.dialer", "vendor.camera", "com.google.android.GoogleCamera", "com.sec.android.app.camera", "com.android.dialer",
            "com.android.contacts", "launcher", "my.keyboard", "com.focusguard").forEach { assertTrue(it in set, it) }
        val state = GuardState(blocked = set, sessionActive = true, sessionAllowed = emptySet(), checkinGate = true,
            overLimit = set, closedWindow = set)
        set.forEach { assertEquals(Verdict.ALLOW, Policy.decide(it, state, set), it) }
    }
    @Test fun installersOnlyWhenNeeded() {
        assertFalse("com.android.packageinstaller" in set)
        assertTrue("com.android.packageinstaller" in Essentials.build("x", emptyList(), null, null, emptyList(), true))
    }
    @Test fun otherAppsStillRestricted() {
        val state = GuardState(emptySet(), true, emptySet(), false)
        assertEquals(Verdict.GO_HOME, Policy.decide("com.instagram.android", state, set))
    }
    @Test fun nullDialerAndCameraAreFine() = assertTrue("com.focusguard" in Essentials.build("com.focusguard", emptyList(), null, null, emptyList(), false))
}
