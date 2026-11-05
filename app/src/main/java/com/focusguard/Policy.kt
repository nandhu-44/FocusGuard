package com.focusguard

enum class Verdict { ALLOW, GO_HOME, LIMIT_REACHED, WINDOW_CLOSED, CHECKIN }

/** Snapshot of everything the foreground-app decision depends on. */
data class GuardState(
    val blocked: Set<String>,
    val sessionActive: Boolean,
    val sessionAllowed: Set<String>,
    /** True when the daily check-in is overdue and the "gate" option is on. */
    val checkinGate: Boolean,
    /** Apps that have used up today's time limit. */
    val overLimit: Set<String> = emptySet(),
    /** Apps that are outside their allowed time window right now. */
    val closedWindow: Set<String> = emptySet(),
)

object Policy {
    /**
     * Decide what to do when [pkg] comes to the foreground.
     * Essentials (launcher, dialer, keyboard, system UI, this app) always win, so the
     * phone can never be bricked by a bad blocklist.
     */
    fun decide(pkg: String, s: GuardState, essentials: Set<String>): Verdict = when {
        pkg in essentials -> Verdict.ALLOW
        pkg in s.blocked -> Verdict.GO_HOME
        pkg in s.overLimit -> Verdict.LIMIT_REACHED
        pkg in s.closedWindow -> Verdict.WINDOW_CLOSED
        s.sessionActive && pkg !in s.sessionAllowed -> Verdict.GO_HOME
        s.checkinGate -> Verdict.CHECKIN
        else -> Verdict.ALLOW
    }
}

/** Rules about what is shown on screen (Settings, installers, app stores). */
object ScreenRules {
    val SETTINGS = setOf(
        "com.android.settings", "com.samsung.android.settings", "com.miui.securitycenter",
        "com.google.android.permissioncontroller", "com.android.permissioncontroller",
    )
    val INSTALLERS = setOf(
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
    )
    val STORES = setOf("com.android.vending", "com.sec.android.app.samsungapps")

    val WATCHED: Set<String> = SETTINGS + INSTALLERS + STORES

    /**
     * True if the visible [texts] mean the user is trying to tamper with this app
     * (uninstall, force stop, disable, switch off accessibility/admin) or is looking at a
     * store page / search result for a blocked app.
     */
    fun shouldBounce(
        pkg: String,
        texts: Collection<String>,
        blockedLabels: Collection<String>,
        ownLabel: String,
        unlocked: Boolean,
        /** Self-protection only applies once device admin is active, so setup is never blocked. */
        armed: Boolean = true,
    ): Boolean {
        if (pkg in SETTINGS || pkg in INSTALLERS) {
            if (armed && !unlocked && texts.any { it.contains(ownLabel, ignoreCase = true) }) return true
        }
        if (pkg in STORES) {
            val labels = blockedLabels.filter { it.isNotBlank() }
            if (texts.any { t -> labels.any { it.equals(t.trim(), ignoreCase = true) } }) return true
        }
        return false
    }
}
