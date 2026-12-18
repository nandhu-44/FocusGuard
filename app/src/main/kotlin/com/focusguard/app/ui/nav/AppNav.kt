package com.focusguard.app.ui.nav

import com.focusguard.core.model.Templates
import com.focusguard.core.model.ListTemplate
import android.os.Build
import com.focusguard.app.ui.theme.dynamicColorAvailable
import com.focusguard.app.system.Diagnostics
import com.focusguard.app.ui.settings.DiagnosticsScreen
import com.focusguard.app.ui.settings.AppBlockingScreen
import com.focusguard.app.ui.settings.ProtectionScreen
import com.focusguard.app.ui.exam.ExamStatusScreen
import com.focusguard.app.ui.exam.ExamSetupScreen
import com.focusguard.core.lock.LockMachine
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.focusguard.core.model.Blocklist
import com.focusguard.app.ui.AppActions
import com.focusguard.app.ui.AppUiState
import com.focusguard.app.ui.blocks.BlocklistEditorScreen
import com.focusguard.app.ui.blocks.BlocksScreen
import com.focusguard.app.ui.components.FocusApp
import com.focusguard.app.ui.focus.FocusScreen
import com.focusguard.app.ui.insights.InsightsScreen
import com.focusguard.app.ui.lock.GuardianActivityScreen
import com.focusguard.app.ui.lock.GuardianDialog
import com.focusguard.app.ui.lock.LockSetupScreen
import com.focusguard.app.ui.lock.LocksScreen
import com.focusguard.app.ui.lock.PairingScreen
import com.focusguard.app.ui.onboarding.OnboardingScreen
import com.focusguard.app.ui.settings.SettingsScreen
import com.focusguard.app.ui.today.TodayScreen
import com.focusguard.app.ui.today.TodayUi
import com.focusguard.app.ui.today.TurnedOnTarget
import com.focusguard.app.ui.web.WebAction
import com.focusguard.app.ui.web.WebsitesScreen
import kotlinx.serialization.Serializable

@Serializable data object TodayRoute
@Serializable data object BlocksRoute
@Serializable data object FocusRoute
@Serializable data object SettingsRoute
@Serializable data class EditorRoute(val id: String = "", val template: String = "")
@Serializable data object WebsitesRoute
@Serializable data object InsightsRoute
@Serializable data object LocksRoute
@Serializable data object ExamRoute
@Serializable data object ProtectionRoute
@Serializable data object DiagnosticsRoute
@Serializable data class LockSetupRoute(val listIds: String = "")
@Serializable data object PairingRoute
@Serializable data object GuardianActivityRoute
@Serializable data object AppBlockingRoute

enum class Jump { FOCUS, LOCKS, EXAM }

val LocalIs24Hour = staticCompositionLocalOf { true }

enum class Tab(val label: String, val icon: ImageVector, val route: Any) {
    TODAY("Today", Icons.Outlined.Today, TodayRoute),
    BLOCKS("Blocks", Icons.Outlined.Block, BlocksRoute),
    FOCUS("Focus", Icons.Outlined.Timer, FocusRoute),
    SETTINGS("Settings", Icons.Outlined.Settings, SettingsRoute),
}

@Composable
fun AppRoot(
    state: AppUiState,
    versionName: String,
    actions: AppActions,
    startTab: Tab = Tab.TODAY,
    jump: Jump? = null,
    onJumped: () -> Unit = {},
) {
    if (!state.config.onboardingDone) {
        OnboardingScreen(
            servicePackages = state.servicePackages,
            accessibilityOn = state.health.accessibilityEnabled,
            showRestrictedHelp = state.showRestrictedHelp,
            onOpenAccessibility = actions.onOpenAccessibility,
            onOpenAppInfo = { actions.onOpenAppInfo(null) },
            onFinish = actions.onFinishOnboarding,
            initialGoal = state.config.goal,
            webConsented = state.web.consented,
            onAllowWebBlocking = actions.onTurnOnWebBlocking,
            health = state.health,
            onChooseEngine = actions.onSetAppBlocking,
            onOpenUsageAccess = actions.onOpenUsageAccess,
            onOpenOverlay = actions.onOpenOverlaySettings,
            onBattery = actions.onRequestBatteryUnrestricted,
            onAllowNotifications = actions.onAllowNotifications,
        )
    } else {
        MainScaffold(state, versionName, actions, if (jump == Jump.FOCUS) Tab.FOCUS else startTab, jump = jump, onJumped = onJumped)
    }
}

@Composable
fun MainScaffold(
    state: AppUiState,
    versionName: String,
    actions: AppActions,
    startTab: Tab = Tab.TODAY,
    startRoute: Any? = null,
    jump: Jump? = null,
    onJumped: () -> Unit = {},
) {
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    val is24h = LocalIs24Hour.current
    LaunchedEffect(jump) {
        when (jump) {
            Jump.FOCUS -> navController.openTab(Tab.FOCUS)
            Jump.LOCKS -> navController.navigate(LocksRoute) { launchSingleTop = true }
            Jump.EXAM -> navController.navigate(ExamRoute) { launchSingleTop = true }
            null -> return@LaunchedEffect
        }
        onJumped()
    }
    GuardianDialog(state.guardian, actions.onGuardianCode, actions.onGuardianDismiss, onLocks = { navController.navigate(LocksRoute) { launchSingleTop = true } })
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { if (destination == null || destination.isTab()) BottomBar(navController, destination) },
    ) { padding ->
        NavHost(navController, startDestination = startRoute ?: startTab.route, modifier = Modifier.padding(padding)) {
            composable<TodayRoute> {
                TodayScreen(
                    ui = TodayUi(
                        health = state.health,
                        hasBlocks = state.config.blocklists.any { it.enabled && !it.isEmpty },
                        blockedNow = state.blockedNow,
                        blocksToday = state.blocksToday,
                        web = state.web,
                        session = state.session,
                        today = state.today,
                        locks = state.activeLocks,
                        lists = state.config.blocklists,
                        now = state.now,
                        vaultCount = state.vault.size,
                        examRunning = state.runningExam != null,
                        hideNotifications = state.config.hideNotifications,
                        hasGuardian = state.hasGuardian,
                    ),
                    onTurnOn = {
                        when {
                            state.health.usageEngine && state.health.needsRestart -> actions.onRestartWatcher()
                            state.health.usageEngine -> navController.navigate(AppBlockingRoute)
                            else -> actions.onOpenAccessibility()
                        }
                    },
                    onStartFocus = { navController.openTab(Tab.FOCUS) },
                    onExamMode = { navController.navigate(ExamRoute) },
                    onBlockApps = { navController.openTab(Tab.BLOCKS) },
                    onGuardian = { if (state.hasGuardian) navController.openTab(Tab.SETTINGS) else navController.navigate(PairingRoute) },
                    onWebAction = { actions.handle(it) },
                    onInsights = { navController.navigate(InsightsRoute) },
                    onLocks = { navController.navigate(LocksRoute) },
                    onOpenProtectionSettings = actions.onOpenProtectionSettings,
                    onOpen = { target ->
                        when (target) {
                            TurnedOnTarget.BLOCKS -> navController.openTab(Tab.BLOCKS)
                            TurnedOnTarget.WEBSITES -> navController.navigate(WebsitesRoute)
                            TurnedOnTarget.SETTINGS -> navController.openTab(Tab.SETTINGS)
                            TurnedOnTarget.PROTECTION -> navController.navigate(ProtectionRoute)
                            TurnedOnTarget.APP_BLOCKING -> navController.navigate(AppBlockingRoute)
                        }
                    },
                )
            }
            composable<BlocksRoute> {
                BlocksScreen(
                    lists = state.config.blocklists,
                    is24h = is24h,
                    onOpen = { navController.navigate(EditorRoute(it)) },
                    onNew = { navController.navigate(EditorRoute()) },
                    onToggle = actions.onToggleBlocklist,
                    today = state.today,
                    locks = state.lockedLists.associateWith { id -> state.lockOf(id) },
                    breaks = LockMachine.breakWindows(state.runtime, state.now).mapValues { it.value.end },
                    now = state.now,
                    onLock = { navController.navigate(LockSetupRoute()) },
                    activeLocks = state.activeLocks,
                    onLocks = { navController.navigate(LocksRoute) },
                    web = state.web,
                    onWebsites = { navController.navigate(WebsitesRoute) },
                    onNewFromTemplate = { navController.navigate(EditorRoute(template = it.name)) },
                )
            }
            composable<EditorRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<EditorRoute>()
                val existing = state.config.blocklist(route.id)
                val template = ListTemplate.entries.firstOrNull { it.name == route.template }
                val initial = existing
                    ?: template?.let { Templates.build(it, state.servicePackages.values.toSet()) }
                    ?: Blocklist(id = "", name = if (state.config.blocklists.isEmpty()) "Distractions" else "New list")
                BlocklistEditorScreen(
                    initial = initial,
                    isNew = existing == null,
                    apps = state.apps,
                    appsLoaded = state.appsLoaded,
                    servicePackages = state.servicePackages,
                    essentials = state.essentials,
                    is24h = is24h,
                    onLoadApps = actions.onLoadApps,
                    onSave = { list -> actions.onSaveBlocklist(list) { navController.popBackStack(route, inclusive = true) } },
                    onDelete = { actions.onDeleteBlocklist(route.id) { navController.popBackStack(route, inclusive = true) } },
                    onBack = { navController.popBackStack() },
                    webReady = state.config.webBlocking && state.web.consented,
                    onTurnOnWebBlocking = actions.onTurnOnWebBlocking,
                    lock = existing?.let { state.lockOf(it.id) },
                    hasGuardian = state.hasGuardian,
                    now = state.now,
                    onLock = { navController.navigate(LockSetupRoute(route.id)) },
                )
            }
            composable<FocusRoute> {
                FocusScreen(
                    config = state.config,
                    session = state.session,
                    apps = state.apps,
                    appsLoaded = state.appsLoaded,
                    essentials = state.essentials,
                    focusApps = state.focusApps(),
                    labels = state.labels,
                    onLoadApps = actions.onLoadApps,
                    onStart = actions.onStartFocus,
                    onStop = actions.onStopFocus,
                    onExtend = actions.onExtendFocus,
                    onLaunch = actions.onLaunchApp,
                    sessionLocked = state.sessionLock != null,
                    hasGuardian = state.hasGuardian,
                    onAskGuardian = actions.onAskGuardian,
                    onLocks = { navController.navigate(LocksRoute) },
                    onExam = { navController.navigate(ExamRoute) },
                    examRunning = state.runningExam != null,
                    onSavePreset = actions.onSaveFocusPreset,
                    onRenamePreset = actions.onRenameFocusPreset,
                    onDeletePreset = actions.onDeleteFocusPreset,
                )
            }
            composable<ExamRoute> {
                val exam = state.runningExam
                if (exam != null) {
                    ExamStatusScreen(
                        exam = exam,
                        lock = state.activeLocks.firstOrNull { it.id == exam.lockId },
                        lists = state.config.blocklists,
                        vault = state.vault,
                        labels = state.appLabels,
                        onBack = { navController.popBackStack() },
                        onLocks = { navController.navigate(LocksRoute) },
                        onContinue = actions.onContinueUninstall,
                        onStop = actions.onStopUninstall,
                        onOpenAppInfo = { actions.onOpenAppInfo(it) },
                    )
                } else {
                    ExamSetupScreen(
                        lists = state.config.blocklists,
                        serviceApps = state.serviceApps,
                        servicePackages = state.servicePackages,
                        apps = state.apps,
                        appsLoaded = state.appsLoaded,
                        essentials = state.essentials,
                        hasGuardian = state.hasGuardian,
                        vault = state.vault,
                        onLoadApps = actions.onLoadApps,
                        onBack = { navController.popBackStack() },
                        onStart = actions.onStartExam,
                        onAddGuardian = { navController.navigate(PairingRoute) },
                        onOpenAppInfo = { actions.onOpenAppInfo(it) },
                        onReinstall = actions.onReinstall,
                        onForget = actions.onForgetVaultApp,
                        onClearVault = actions.onClearVault,
                        serviceAppsLoaded = state.serviceAppsLoaded,
                        reusableListId = state.examReusableListId,
                        usageEngine = state.health.usageEngine,
                    )
                }
            }
            composable<InsightsRoute> {
                InsightsScreen(days = state.days, labels = state.labels, onBack = { navController.popBackStack() })
            }
            composable<LocksRoute> {
                LocksScreen(
                    locks = state.activeLocks,
                    breaks = state.runtime.breaks,
                    lists = state.config.blocklists,
                    hasGuardian = state.hasGuardian,
                    onBack = { navController.popBackStack() },
                    onNewLock = { navController.navigate(LockSetupRoute()) },
                    onAddGuardian = { navController.navigate(PairingRoute) },
                    onAskGuardian = actions.onAskGuardian,
                    onGuardian = actions.onGuardian,
                    onRequestEmergency = actions.onRequestEmergency,
                    onCancelEmergency = actions.onCancelEmergency,
                    onUseEmergency = actions.onUseEmergency,
                    usageEngine = state.health.usageEngine,
                )
            }
            composable<LockSetupRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<LockSetupRoute>()
                LockSetupScreen(
                    lists = state.config.blocklists,
                    preselected = route.listIds.split(',').filter { it.isNotEmpty() }.toSet(),
                    hasGuardian = state.hasGuardian,
                    onBack = { navController.popBackStack() },
                    onCreate = { draft ->
                        actions.onCreateLock(draft)
                        navController.popBackStack()
                        if (draft.guard && !state.health.protectionOn && !state.health.usageEngine) navController.navigate(ProtectionRoute)
                    },
                    deviceAdmin = state.health.deviceAdmin,
                    onEnableDeviceAdmin = actions.onEnableDeviceAdmin,
                    usageEngine = state.health.usageEngine,
                )
            }
            composable<PairingRoute> {
                PairingScreen(
                    ui = state.pairing,
                    onNewPairing = actions.onNewPairing,
                    onConfirm = actions.onConfirmPairing,
                    onDone = {
                        actions.onFinishPairing()
                        navController.popBackStack()
                    },
                    onBack = {
                        actions.onFinishPairing()
                        navController.popBackStack()
                    },
                )
            }
            composable<GuardianActivityRoute> {
                GuardianActivityScreen(events = state.runtime.integrity, now = state.now, onBack = { navController.popBackStack() })
            }
            composable<SettingsRoute> {
                SettingsScreen(
                    themeMode = state.config.themeMode,
                    versionName = versionName,
                    health = state.health,
                    onThemeChange = actions.onThemeChange,
                    onUninstall = actions.onUninstall,
                    onOpenAppBlocking = { navController.navigate(AppBlockingRoute) },
                    web = state.web,
                    onOpenWebsites = { navController.navigate(WebsitesRoute) },
                    hasGuardian = state.hasGuardian,
                    locks = state.activeLocks,
                    now = state.now,
                    onLocks = { navController.navigate(LocksRoute) },
                    onAddGuardian = { navController.navigate(PairingRoute) },
                    onGuardianActivity = { navController.navigate(GuardianActivityRoute) },
                    onRemoveGuardian = actions.onRemoveGuardian,
                    lockProtected = state.guardedLock != null,
                    onProtection = { navController.navigate(ProtectionRoute) },
                    dynamicColor = state.config.dynamicColor,
                    dynamicColorAvailable = dynamicColorAvailable(),
                    onDynamicColorChange = actions.onDynamicColorChange,
                    alwaysAllowed = state.config.alwaysAllowed,
                    apps = state.apps,
                    appsLoaded = state.appsLoaded,
                    essentials = state.essentials,
                    onLoadApps = actions.onLoadApps,
                    onSetAlwaysAllowed = actions.onSetAlwaysAllowed,
                    onDiagnostics = { navController.navigate(DiagnosticsRoute) },
                    hideNotifications = state.config.hideNotifications,
                    onHideNotificationsChange = actions.onHideNotificationsChange,
                    onOpenNotificationAccess = actions.onOpenNotificationAccess,
                )
            }
            composable<DiagnosticsRoute> {
                DiagnosticsScreen(
                    report = Diagnostics.report(
                        state,
                        versionName,
                        device = "${Build.MANUFACTURER} ${Build.MODEL}",
                        android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                    ),
                    onBack = { navController.popBackStack() },
                    onShare = actions.onShareDiagnostics,
                )
            }
            composable<AppBlockingRoute> {
                AppBlockingScreen(
                    health = state.health,
                    showRestrictedHelp = state.showRestrictedHelp,
                    onBack = { navController.popBackStack() },
                    onChoose = actions.onSetAppBlocking,
                    onOpenAccessibility = actions.onOpenAccessibility,
                    onOpenUsageAccess = actions.onOpenUsageAccess,
                    onOpenOverlay = actions.onOpenOverlaySettings,
                    onBattery = actions.onRequestBatteryUnrestricted,
                    onOpenAppInfo = { actions.onOpenAppInfo(null) },
                    onRestart = actions.onRestartWatcher,
                    onAllowNotifications = actions.onAllowNotifications,
                )
            }
            composable<ProtectionRoute> {
                ProtectionScreen(
                    guarded = state.guardedLock,
                    alwaysOn = state.web.alwaysOn,
                    debugTools = state.debugTools,
                    capture = state.capture,
                    onBack = { navController.popBackStack() },
                    onOpenVpnSettings = actions.onOpenVpnSettings,
                    onCapture = actions.onCaptureScreen,
                    onShareCapture = actions.onShareCapture,
                    onClearCapture = actions.onClearCapture,
                    deviceAdmin = state.health.deviceAdmin,
                    onEnableDeviceAdmin = actions.onEnableDeviceAdmin,
                    onDisableDeviceAdmin = actions.onDisableDeviceAdmin,
                    protectionOn = state.health.protectionOn,
                    onOpenProtectionSettings = actions.onOpenProtectionSettings,
                    usageEngine = state.health.usageEngine,
                    onOpenAppBlocking = { navController.navigate(AppBlockingRoute) },
                )
            }
            composable<WebsitesRoute> {
                WebsitesScreen(
                    status = state.web,
                    webBlocking = state.config.webBlocking,
                    strictDns = state.config.strictDns,
                    recent = state.recentLookups,
                    is24h = is24h,
                    onBack = { navController.popBackStack() },
                    onAction = { actions.handle(it) },
                    onSetWebBlocking = actions.onSetWebBlocking,
                    onSetStrictDns = actions.onSetStrictDns,
                    onClearRecent = actions.onClearRecentLookups,
                    customDns = state.config.customDns,
                    dnsNotice = state.config.dnsNotice,
                    onSetCustomDns = actions.onSetCustomDns,
                    onDismissDnsNotice = actions.onDismissDnsNotice,
                )
            }
        }
    }
}

fun AppUiState.focusApps(): List<FocusApp> {
    val allowed = session?.allowedApps.orEmpty().sortedBy { (labels[it] ?: it).lowercase() }
    return (allowed + quickApps).distinct().map { FocusApp(it, labels[it] ?: it) }
}

fun AppActions.handle(action: WebAction) = when (action) {
    WebAction.TURN_ON, WebAction.ALLOW -> onTurnOnWebBlocking()
    WebAction.RETRY -> onRetryWebBlocking()
    WebAction.PRIVATE_DNS -> onOpenPrivateDnsSettings()
}

private fun NavDestination.isTab(): Boolean = Tab.entries.any { tab -> hierarchy.any { it.hasRoute(tab.route::class) } }

@Composable
private fun BottomBar(navController: NavHostController, destination: NavDestination?) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(BAR_MAX_FONT_SCALE))) {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            Tab.entries.forEach { tab ->
                val selected = destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
                NavigationBarItem(
                    selected = selected,
                    onClick = { navController.openTab(tab) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(tab.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

private const val BAR_MAX_FONT_SCALE = 1.5f

private fun NavHostController.openTab(tab: Tab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
