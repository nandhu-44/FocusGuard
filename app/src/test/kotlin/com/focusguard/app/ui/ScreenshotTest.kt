package com.focusguard.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.focusguard.core.model.Activation
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.DailyLimit
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import com.focusguard.core.model.Goal
import com.focusguard.core.model.ThemeMode
import com.focusguard.core.model.TimeRange
import com.focusguard.core.model.WeeklySchedule
import com.focusguard.app.system.AppInfo
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.block.BlockScreen
import com.focusguard.app.ui.block.BlockUi
import com.focusguard.app.ui.blocks.BlocklistEditorScreen
import com.focusguard.app.ui.components.FocusApp
import com.focusguard.app.ui.focus.LocalFixedNow
import com.focusguard.app.ui.insights.InsightsScreen
import com.focusguard.app.lock.GuardianAction
import com.focusguard.app.ui.lock.GuardianActivityScreen
import com.focusguard.app.ui.lock.LockSetupScreen
import com.focusguard.app.ui.lock.LocksScreen
import com.focusguard.app.ui.lock.PairingScreen
import com.focusguard.app.ui.exam.ExamSetupScreen
import com.focusguard.app.ui.exam.ExamStatusScreen
import com.focusguard.app.ui.exam.VaultCard
import com.focusguard.core.exam.Exam
import com.focusguard.core.exam.UninstallItem
import com.focusguard.core.exam.UninstallStatus
import com.focusguard.core.exam.VaultApp
import com.focusguard.app.guard.CaptureState
import com.focusguard.app.ui.block.GuardScreen
import com.focusguard.app.ui.block.GuardUi
import com.focusguard.app.ui.settings.ProtectionScreen
import com.focusguard.core.guard.GuardSurface
import com.focusguard.core.guard.ScreenSnapshot
import com.focusguard.core.guard.SnapNode
import com.focusguard.core.lock.IntegrityEvent
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockBreak
import com.focusguard.core.lock.Partner
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.policy.BlockKind
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.Tab
import com.focusguard.app.ui.onboarding.OnboardingScreen
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.app.ui.web.WebsitesScreen
import com.focusguard.app.vpn.WebState
import com.focusguard.app.vpn.WebStatus
import com.focusguard.core.net.BlockedLookup
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.focusguard.app.system.Diagnostics
import com.focusguard.app.ui.settings.DiagnosticsScreen
import com.focusguard.core.net.DnsProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RobolectricConfig(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val installed = mapOf(
        "instagram" to "com.instagram.android", "youtube" to "com.google.android.youtube",
        "snapchat" to "com.snapchat.android", "reddit" to "com.reddit.frontpage",
    )
    private val distractions = Blocklist("d", "Distractions", services = setOf("instagram", "youtube", "snapchat", "reddit"))
    private val study = Blocklist(
        "s", "Study hours", services = setOf("bgmi", "netflix"), apps = setOf("com.example.game"),
        activation = Activation.Scheduled(WeeklySchedule(WeeklySchedule.WEEKDAYS, listOf(TimeRange(9 * 60, 13 * 60), TimeRange(14 * 60, 17 * 60)))),
    )
    private val healthy = HealthState(accessibilityEnabled = true, serviceRunning = true)

    private val webOn = WebStatus(WebState.ON, activeLists = listOf("Distractions"), consented = true)

    private val labels = mapOf(
        "com.instagram.android" to "Instagram", "com.google.android.youtube" to "YouTube", "com.android.chrome" to "Chrome",
        "com.whatsapp" to "WhatsApp", "com.example.game" to "Pixel Quest", "com.google.android.apps.maps" to "Maps",
        "com.google.android.dialer" to "Phone", "com.google.android.apps.messaging" to "Messages",
        "com.google.android.GoogleCamera" to "Camera", "com.notion.id" to "Notion", "com.amazon.kindle" to "Kindle",
    )
    private val quick = listOf("com.google.android.dialer", "com.google.android.apps.messaging", "com.google.android.GoogleCamera")
    private val todayEpoch = LocalDate.of(2026, 12, 10).toEpochDay()
    private val minute = 60_000L
    private val todayUsage = DayUsage(
        todayEpoch,
        ms = mapOf(
            "com.instagram.android" to 38 * minute, "com.google.android.youtube" to 31 * minute, "com.android.chrome" to 24 * minute,
            "com.whatsapp" to 18 * minute, "com.example.game" to 12 * minute, "com.google.android.apps.maps" to 8 * minute,
        ),
        opens = mapOf(
            "com.instagram.android" to 12, "com.google.android.youtube" to 6, "com.android.chrome" to 9,
            "com.whatsapp" to 15, "com.example.game" to 3, "com.google.android.apps.maps" to 2,
        ),
        blocks = 7,
        focusMs = 50 * minute,
    )
    private val week = listOf(95, 140, 62, 180, 120, 75).mapIndexed { i, minutes ->
        DayUsage(todayEpoch - 6 + i, ms = mapOf("com.instagram.android" to minutes * minute), opens = mapOf("com.instagram.android" to minutes / 8))
    } + todayUsage

    private fun state(config: Config, health: HealthState = healthy, web: WebStatus = webOn, session: FocusSession? = null) = AppUiState(
        config = config, health = health, blocksToday = 7, blockedNow = 5, servicePackages = installed,
        apps = listOf(AppInfo("com.example.game", "Pixel Quest")), appsLoaded = true, web = web,
        session = session, days = week, quickApps = quick, labels = labels,
    )

    private fun shoot(name: String, mode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides noon) {
                FocusGuardTheme(mode) { Surface(color = MaterialTheme.colorScheme.background) { content() } }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private fun main(
        name: String,
        tab: Tab,
        config: Config,
        mode: ThemeMode = ThemeMode.DARK,
        health: HealthState = healthy,
        web: WebStatus = webOn,
        session: FocusSession? = null,
    ) = shoot(name, mode) { AppRoot(state(config.copy(themeMode = mode), health, web, session), "1.0.0", AppActions(), tab) }


    private val ready = Config(onboardingDone = true, goal = Goal.EXAM_LOCK_IN, blocklists = listOf(distractions, study))
    private val utc = ZoneId.of("UTC")
    private val noon = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, utc).toInstant().toEpochMilli()
    private val untilFive = noon + 5 * 60 * 60 * 1000L
    private val allowOnly = FocusSession(
        "f", noon - 20 * minute, noon + 25 * minute, listIds = setOf("d"),
        allowedApps = setOf("com.notion.id", "com.amazon.kindle"), goal = "Finish chapter 3",
    )
    private val recent = listOf(
        BlockedLookup(noon - 60_000, "www.instagram.com", "Distractions"),
        BlockedLookup(noon - 300_000, "rr4---sn-h557sn66.googlevideo.com", "Distractions"),
        BlockedLookup(noon - 900_000, "dns.google", null),
    )

    @Test fun onboardingGoal() = shoot("01_onboarding_goal") {
        OnboardingScreen(installed, false, true, {}, {}, { _, _ -> }, 0, Goal.EXAM_LOCK_IN)
    }
    @Test fun onboardingDistractions() = shoot("02_onboarding_distractions") {
        OnboardingScreen(installed, false, true, {}, {}, { _, _ -> }, 1, Goal.EXAM_LOCK_IN)
    }
    @Test fun onboardingProtect() = shoot("03_onboarding_protect") {
        OnboardingScreen(installed, false, true, {}, {}, { _, _ -> }, 2, Goal.EXAM_LOCK_IN)
    }
    @Test fun onboardingProtectLight() = shoot("03_onboarding_protect_light", ThemeMode.LIGHT) {
        OnboardingScreen(installed, true, true, {}, {}, { _, _ -> }, 2, Goal.EXAM_LOCK_IN)
    }
    @Test fun todayOn() = main("04_today_on", Tab.TODAY, ready)
    @Test fun todayOff() = main("04_today_off", Tab.TODAY, ready, health = HealthState(legacyInstalled = true))
    @Test fun todayLight() = main("04_today_on_light", Tab.TODAY, ready, ThemeMode.LIGHT)
    @Test fun blocks() = main("05_blocks", Tab.BLOCKS, ready)
    @Test fun blocksEmpty() = main("05_blocks_empty", Tab.BLOCKS, Config(onboardingDone = true))
    @Test fun blocksLight() = main("05_blocks_light", Tab.BLOCKS, ready, ThemeMode.LIGHT)
    @Test fun editor() = shoot("06_editor_schedule") {
        BlocklistEditorScreen(study, false, state(ready).apps, true, installed, emptySet(), true, {}, {}, {}, {})
    }
    @Test fun editorLight() = shoot("06_editor_always_light", ThemeMode.LIGHT) {
        BlocklistEditorScreen(distractions, false, emptyList(), true, installed, emptySet(), false, {}, {}, {}, {})
    }
    @Test @RobolectricConfig(qualifiers = "w411dp-h1500dp-xhdpi")
    fun editorWebsites() = shoot("06_editor_websites") {
        BlocklistEditorScreen(
            Blocklist("w", "Evening sites", services = setOf("youtube"), domains = setOf("example.com", "news.example.org")),
            false, emptyList(), true, installed, emptySet(), true, {}, {}, {}, {}, webReady = false,
        )
    }
    @Test fun websitesOn() = shoot("10_websites_on") {
        WebsitesScreen(
            webOn.copy(until = untilFive, strict = true), webBlocking = true, strictDns = true, recent = recent, is24h = true,
            onBack = {}, onAction = {}, onSetWebBlocking = {}, onSetStrictDns = {}, onClearRecent = {}, now = noon, zone = utc,
        )
    }
    @Test fun websitesPermissionLight() = shoot("10_websites_permission_light", ThemeMode.LIGHT) {
        WebsitesScreen(
            WebStatus(WebState.NEEDS_PERMISSION), webBlocking = true, strictDns = false, recent = emptyList(), is24h = false,
            onBack = {}, onAction = {}, onSetWebBlocking = {}, onSetStrictDns = {}, onClearRecent = {}, now = noon, zone = utc,
        )
    }
    @Test fun todayPrivateDns() = main("04_today_private_dns", Tab.TODAY, ready, web = WebStatus(WebState.PRIVATE_DNS, privateDnsHost = "dns.adguard.com"))
    @Test fun blockScreen() = shoot("07_block_always") {
        BlockScreen(BlockUi("com.instagram.android", "Instagram", "Distractions", BlockKind.LIST, null), {}, {})
    }
    @Test fun blockScreenScheduled() = shoot("07_block_scheduled_light", ThemeMode.LIGHT) {
        BlockScreen(BlockUi("com.example.game", "Pixel Quest", "Study hours", BlockKind.SCHEDULE, "17:00"), {}, {})
    }
    @Test fun blockScreenLimit() = shoot("07_block_time_limit") {
        BlockScreen(BlockUi("com.instagram.android", "Instagram", "Social", BlockKind.TIME_LIMIT, "midnight", 30), {}, {})
    }
    @Test fun blockScreenFocusHome() = shoot("07_block_focus_home") {
        BlockScreen(
            BlockUi(
                "com.instagram.android", "Instagram", "Focus session", BlockKind.FOCUS_ONLY, "12:25",
                focusApps = (listOf("com.amazon.kindle", "com.notion.id") + quick).map { FocusApp(it, labels.getValue(it)) },
            ),
            {}, {},
        )
    }
    @Test fun focus() = main("08_focus", Tab.FOCUS, ready)
    @Test @RobolectricConfig(qualifiers = "w411dp-h1100dp-xhdpi")
    fun focusAllowOnlyLight() = shoot("08_focus_allow_only_light", ThemeMode.LIGHT) {
        AppRoot(
            state(ready.copy(themeMode = ThemeMode.LIGHT, focus = FocusPrefs(minutes = 90, allowOnly = true, allowedApps = setOf("com.notion.id", "com.amazon.kindle")))),
            "1.0.0", AppActions(), Tab.FOCUS,
        )
    }
    @Test fun focusActive() = main("08_focus_active", Tab.FOCUS, ready, session = allowOnly)
    @Test fun todayFocus() = main("04_today_focus", Tab.TODAY, ready, session = allowOnly)
    @Test @RobolectricConfig(qualifiers = "w411dp-h1500dp-xhdpi")
    fun editorLimit() = shoot("06_editor_limit") {
        BlocklistEditorScreen(
            Blocklist(
                "l", "Social", services = setOf("instagram", "reddit"),
                activation = Activation.Limited(DailyLimit(minutes = 30, opens = 10, hours = WeeklySchedule(WeeklySchedule.ALL_DAYS, listOf(TimeRange(18 * 60, 21 * 60))))),
            ),
            false, emptyList(), true, installed, emptySet(), true, {}, {}, {}, {},
        )
    }
    private val lockState = RuntimeState(
        locks = listOf(Lock("l1", listIds = setOf("d", "s"), startedAt = noon, endsAt = noon + 2 * 24 * Lock.HOUR_MS, emergencyAt = noon - 3 * Lock.HOUR_MS)),
        breaks = listOf(LockBreak("l1", setOf("d"), noon - 5 * 60_000L, noon + 10 * 60_000L)),
        partner = Partner("plain:AA==", "x", "y", pairedAt = noon),
        integrity = listOf(
            IntegrityEvent(noon - 26 * Lock.HOUR_MS, IntegrityKind.GUARDIAN_ADDED),
            IntegrityEvent(noon - 25 * Lock.HOUR_MS, IntegrityKind.LOCK_STARTED),
            IntegrityEvent(noon - 3 * Lock.HOUR_MS, IntegrityKind.EMERGENCY_REQUESTED),
            IntegrityEvent(noon - 2 * Lock.HOUR_MS, IntegrityKind.CLOCK_CHANGED),
            IntegrityEvent(noon - 5 * 60_000L, IntegrityKind.GUARDIAN_BREAK, "15"),
        ),
    )

    private fun locked(name: String, tab: Tab, mode: ThemeMode = ThemeMode.DARK) = shoot(name, mode) {
        AppRoot(state(ready.copy(themeMode = mode)).copy(runtime = lockState, now = noon), "1.0.0", AppActions(), tab)
    }

    @Test fun lockedBlocks() = locked("05_blocks_locked", Tab.BLOCKS)
    @Test fun settingsGuardian() = locked("09_settings_guardian", Tab.SETTINGS)
    @Test @RobolectricConfig(qualifiers = "w411dp-h1100dp-xhdpi")
    fun locks() = shoot("12_locks") {
        LocksScreen(lockState.locks, lockState.breaks, ready.blocklists, true, {}, {}, {}, {}, {}, {}, {}, {})
    }
    @Test fun locksLightNoGuardian() = shoot("12_locks_no_guardian_light", ThemeMode.LIGHT) {
        LocksScreen(listOf(lockState.locks.single().copy(emergencyAt = null)), emptyList(), ready.blocklists, false, {}, {}, {}, {}, {}, {}, {}, {})
    }
    @Test @RobolectricConfig(qualifiers = "w411dp-h1500dp-xhdpi")
    fun lockSetup() = shoot("12_lock_setup") { LockSetupScreen(ready.blocklists, setOf("d"), true, {}, {}) }
    @Test fun pairingRecovery() = shoot("13_pairing_recovery") {
        PairingScreen(PairingUi(recovery = "K7QZ-M2PX-4TRA-9WHC".replace('9', 'J')), { null }, { _, _, _ -> }, {}, {})
    }
    @Test fun lockActivity() = shoot("14_lock_activity") { GuardianActivityScreen(lockState.integrity, noon) {} }
    @OptIn(ExperimentalRoborazziApi::class)
    private fun guardianDialogShot(name: String) {
        val request = GuardianRequest("15-minute break", "Enter the code your guardian's app shows, or their in-person PIN.", GuardianAction.Break("l1", emptySet(), 15))
        val ui = state(ready.copy(themeMode = ThemeMode.LIGHT)).copy(runtime = lockState, now = noon, guardian = GuardianUi(request, message = "That code didn't work. 4 more tries before a wait."))
        compose.setContent {
            CompositionLocalProvider(LocalFixedNow provides noon) {
                FocusGuardTheme(ThemeMode.LIGHT) { AppRoot(ui, "1.0.0", AppActions(), Tab.TODAY) }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun guardianDialog() = guardianDialogShot("14_guardian_dialog_light")

    @Test @RobolectricConfig(qualifiers = "w900dp-h1200dp-xhdpi")
    fun guardianDialogTablet() = guardianDialogShot("14_guardian_dialog_tablet_light")
    @Test fun blockScreenLocked() = shoot("07_block_locked") {
        BlockScreen(BlockUi("com.instagram.android", "Instagram", "Distractions", BlockKind.LIST, null, lockText = "Locked until Sat 12:00", hasGuardian = true), {}, {})
    }

    private val examApps = mapOf(
        "instagram" to listOf(AppInfo("com.instagram.android", "Instagram")),
        "reddit" to listOf(AppInfo("com.reddit.frontpage", "Reddit")),
        "youtube" to listOf(AppInfo("com.google.android.youtube", "YouTube", preinstalled = true)),
    )

    @Test @RobolectricConfig(qualifiers = "w411dp-h2400dp-xhdpi")
    fun examSetup() = shoot("15_exam_setup") {
        ExamSetupScreen(ready.blocklists, examApps, installed, emptyList(), true, emptySet(), true, emptyList(), {}, {}, {}, {}, {}, {}, {}, {})
    }

    @Test @RobolectricConfig(qualifiers = "w411dp-h1300dp-xhdpi")
    fun examRunning() = shoot("15_exam_running") {
        val exam = Exam(
            "e", "l1", "x",
            queue = listOf(
                UninstallItem("com.instagram.android", "Instagram", UninstallStatus.REMOVED),
                UninstallItem("com.reddit.frontpage", "Reddit", UninstallStatus.SKIPPED),
                UninstallItem("com.snapchat.android", "Snapchat"),
            ),
            paused = true,
            keep = listOf("com.google.android.youtube"),
        )
        ExamStatusScreen(
            exam, Lock("l1", listIds = setOf("x", "d"), startedAt = noon, endsAt = noon + 9 * 24 * Lock.HOUR_MS),
            ready.blocklists + Blocklist("x", "Exam"), listOf(VaultApp("com.instagram.android", "Instagram", noon)),
            mapOf("com.google.android.youtube" to "YouTube"), {}, {}, {}, {}, {},
        )
    }

    @Test fun examVaultLight() = shoot("15_exam_vault_light", ThemeMode.LIGHT) {
        VaultCard(listOf(VaultApp("com.instagram.android", "Instagram", noon), VaultApp("com.reddit.frontpage", "Reddit", noon)), false, {}, {}, {})
    }

    @Test fun guardScreen() = shoot("16_guard") {
        GuardScreen(GuardUi(GuardSurface.APP_INFO, "Locked until Sat 12:00", hasGuardian = true), {}, {}, {})
    }

    @Test fun guardScreenLight() = shoot("16_guard_uninstall_light", ThemeMode.LIGHT) {
        GuardScreen(GuardUi(GuardSurface.UNINSTALL, "Locked until your guardian ends it", hasGuardian = false), {}, {}, {})
    }

    @Test @RobolectricConfig(qualifiers = "w411dp-h1800dp-xhdpi")
    fun protection() = shoot("17_protection") {
        ProtectionScreen(
            lockState.locks.single().copy(guard = true), false, true,
            CaptureState.Done(ScreenSnapshot("com.android.settings", nodes = List(132) { SnapNode("n$it") })), {}, {}, {}, {}, {},
        )
    }

    @Test @RobolectricConfig(qualifiers = "w411dp-h1300dp-xhdpi")
    fun insights() = shoot("11_insights") { InsightsScreen(week, labels) {} }
    @Test @RobolectricConfig(qualifiers = "w411dp-h1300dp-xhdpi")
    fun insightsLight() = shoot("11_insights_light", ThemeMode.LIGHT) { InsightsScreen(week, labels) {} }
    private val polished = ready.copy(hideNotifications = true, alwaysAllowed = setOf("com.bank.app", "com.google.android.apps.maps"))

    @Test @RobolectricConfig(qualifiers = "w411dp-h2300dp-xhdpi")
    fun settingsPolish() = main("18_settings_m7", Tab.SETTINGS, polished)

    @Test @RobolectricConfig(qualifiers = "w411dp-h2300dp-xhdpi")
    fun settingsPolishLight() = main("18_settings_m7_light", Tab.SETTINGS, polished, ThemeMode.LIGHT, health = healthy.copy(notificationAccess = true, notificationListening = true))

    @Test @RobolectricConfig(qualifiers = "w411dp-h1000dp-xhdpi")
    fun diagnostics() = shoot("19_diagnostics") {
        val ui = state(polished.copy(dnsProvider = DnsProvider.CLEANBROWSING_FAMILY)).copy(runtime = lockState, now = noon)
        DiagnosticsScreen(Diagnostics.report(ui, "1.0.0", "Google Pixel 8", "15 (API 35)"), {}, {})
    }

    @Test @RobolectricConfig(qualifiers = "w411dp-h1500dp-xhdpi")
    fun websitesFamily() = shoot("10_websites_family") {
        WebsitesScreen(
            webOn.copy(provider = DnsProvider.CLEANBROWSING_FAMILY), webBlocking = true, strictDns = false, recent = recent.take(2), is24h = true,
            onBack = {}, onAction = {}, onSetWebBlocking = {}, onSetStrictDns = {}, onClearRecent = {}, now = noon, zone = utc,
            provider = DnsProvider.CLEANBROWSING_FAMILY,
        )
    }

    @Test fun settings() = main("09_settings", Tab.SETTINGS, ready, health = healthy.copy(legacyInstalled = true))
    @Test fun settingsLight() = main("09_settings_light", Tab.SETTINGS, ready, ThemeMode.LIGHT)
}
