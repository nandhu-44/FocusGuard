package com.focusguard.app.system

import com.focusguard.core.model.AppBlocking
import com.focusguard.core.model.CustomDns
import com.focusguard.app.ui.AppUiState
import com.focusguard.app.vpn.WebState
import com.focusguard.app.vpn.WebStatus
import com.focusguard.core.exam.VaultApp
import com.focusguard.core.lock.IntegrityEvent
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.Partner
import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.core.net.BlockedLookup
import org.junit.Test
import kotlin.test.assertTrue

class DiagnosticsTest {
    private val now = 1_796_558_400_000L
    private val partner = Partner(
        sealedSecret = "plain:U0VDUkVUWFla",
        recoveryHash = "RECOVERYHASHVALUE",
        recoverySalt = "RECOVERYSALTVALUE",
        pinHash = "PINHASHVALUE",
        pinSalt = "PINSALTVALUE",
        pairedAt = now,
    )
    private val config = Config(
        onboardingDone = true,
        blocklists = listOf(
            Blocklist(
                "a", "Night sites", apps = setOf("com.private.app"), domains = setOf("secret-site.example"),
                activation = Activation.Scheduled(WeeklySchedule(WeeklySchedule.ALL_DAYS, listOf(TimeRange(1260, 1380)))),
            ),
            Blocklist("b", "Paused list", services = setOf("instagram"), enabled = false),
        ),
        alwaysAllowed = setOf("com.bank.app"),
        hideNotifications = true,
        customDns = CustomDns(listOf("10.0.0.53", "10.0.0.54"), dotHost = "secret-dot.example"),
        dynamicColor = true,
    )
    private val runtime = RuntimeState(
        locks = listOf(Lock("l", listIds = setOf("a"), startedAt = now, endsAt = now + Lock.HOUR_MS, guard = true)),
        partner = partner,
        integrity = listOf(IntegrityEvent(now, IntegrityKind.APP_REINSTALLED, "Private Label"), IntegrityEvent(now, IntegrityKind.GUARD_BLOCKED, "APP_INFO")),
        vault = listOf(VaultApp("com.vault.app", "Vault Label", now)),
    )
    private val state = AppUiState(
        config,
        health = HealthState(accessibilityEnabled = true, serviceRunning = true, notificationAccess = true),
        web = WebStatus(WebState.ON, privateDnsHost = "dns.private.example", strict = true),
        recentLookups = listOf(BlockedLookup(now, "looked-up.example", "Night sites")),
        runtime = runtime,
        now = now,
    )
    private val report = Diagnostics.report(state, "1.0.0", "Google Pixel 8", "15 (API 35)")

    @Test fun theReportSaysWhatIsOnAndHowMany() {
        listOf(
            "FocusGuard 1.0.0",
            "Android 15 (API 35) · Google Pixel 8",
            "Blocker: on",
            "Notification hiding: on · access yes",
            "private DNS set",
            "custom DNS on (2)",
            "encrypted yes",
            "Lists: 2 (1 on, 1 paused) · with sites 2 · scheduled 1 · limited 0",
            "Never-blocked apps: 1",
            "Locks: 1 running · 1 protected · 0 open-ended · guardian yes",
            "vault 1",
            "Theme: dark with wallpaper colors",
            "Blocked lookups shown: 1",
            "Lock activity: app_reinstalled, guard_blocked",
        ).forEach { assertTrue(it in report, "missing \"$it\" in\n$report") }
    }

    @Test fun theReportNeverIncludesSecretsNamesAppsSitesOrLookups() {
        listOf(
            "U0VDUkVUWFla", "RECOVERYHASHVALUE", "RECOVERYSALTVALUE", "PINHASHVALUE", "PINSALTVALUE",
            "Night sites", "Paused list", "com.private.app", "secret-site.example", "instagram", "com.bank.app",
            "Private Label", "APP_INFO", "com.vault.app", "Vault Label", "looked-up.example", "dns.private.example",
            "secret-dot.example", "10.0.0.53", "10.0.0.54",
        ).forEach { assertTrue(it !in report, "\"$it\" leaked into\n$report") }
    }

    @Test fun theUsageEngineLineTellsAStoppedWatcherFromAPausedOne() {
        val usage = state.copy(
            config = config.copy(appBlocking = AppBlocking.USAGE_ACCESS),
            health = HealthState(engine = AppBlocking.USAGE_ACCESS, usageAccess = true, overlayAllowed = true, watcherRunning = true, watcherPolling = false, notificationsAllowed = false),
        )
        val text = Diagnostics.report(usage, "1.0.0", "Samsung Galaxy M53", "16 (API 36)")
        listOf("running yes", "polling no", "notifications allowed no", "held back no").forEach { assertTrue(it in text, "missing \"$it\" in\n$text") }
    }
}
