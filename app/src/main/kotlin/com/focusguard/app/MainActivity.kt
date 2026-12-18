package com.focusguard.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.focusguard.app.focus.FocusNotifications
import com.focusguard.app.guard.CaptureJson
import com.focusguard.app.guard.CaptureState
import com.focusguard.app.guard.DeviceAdmin
import com.focusguard.app.system.BuildIdentity
import com.focusguard.app.system.Health
import com.focusguard.app.system.attempt
import com.focusguard.app.ui.AppActions
import com.focusguard.app.ui.components.LocalAppIcons
import com.focusguard.app.ui.nav.AppRoot
import com.focusguard.app.ui.nav.LocalIs24Hour
import com.focusguard.app.ui.focus.LocalClock
import com.focusguard.app.ui.nav.Jump
import com.focusguard.app.ui.theme.FocusGuardTheme
import com.focusguard.app.ui.theme.SystemBarsEffect
import com.focusguard.app.ui.theme.isDarkTheme
import com.focusguard.app.vpn.VpnConsent
import com.focusguard.core.model.AppBlocking
import com.focusguard.core.model.FocusPrefs

class MainActivity : ComponentActivity() {

    private val graph: AppGraph get() = (application as FocusGuardApp).graph

    private val viewModel: MainViewModel by viewModels { MainViewModel.factory(graph) }

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        graph.vpnController.retry()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        askForVpnConsent()
    }

    private val watchNotificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refresh()
    }

    private val focusNotificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) graph.focusController.session.value?.let { FocusNotifications.showOngoing(this, it) }
    }

    private val directUninstall = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        graph.examController.onDirectResult(result.resultCode)
    }

    private val deviceAdminConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.refresh()
    }

    private var jump by mutableStateOf<Jump?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val actions = AppActions(
            onFinishOnboarding = viewModel::finishOnboarding,
            onThemeChange = viewModel::setTheme,
            onUninstall = ::openUninstall,
            onOpenAccessibility = { Health.openAccessibilitySettings(this) },
            onOpenProtectionSettings = { Health.openAccessibilitySettings(this, Health.protectionComponent(this)) },
            onOpenAppInfo = { pkg -> Health.openAppInfo(this, pkg ?: packageName) },
            onSaveBlocklist = viewModel::saveBlocklist,
            onDeleteBlocklist = viewModel::deleteBlocklist,
            onToggleBlocklist = viewModel::setBlocklistEnabled,
            onLoadApps = viewModel::loadApps,
            onTurnOnWebBlocking = ::turnOnWebBlocking,
            onSetWebBlocking = { on -> if (on) turnOnWebBlocking() else viewModel.setWebBlocking(false) },
            onSetStrictDns = viewModel::setStrictDns,
            onRetryWebBlocking = viewModel::retryWebBlocking,
            onClearRecentLookups = viewModel::clearRecentLookups,
            onOpenPrivateDnsSettings = ::openPrivateDnsSettings,
            onStartFocus = ::startFocus,
            onStopFocus = viewModel::stopFocus,
            onExtendFocus = viewModel::extendFocus,
            onLaunchApp = ::launchApp,
            onGuardian = viewModel::askGuardian,
            onGuardianCode = viewModel::guardianCode,
            onGuardianDismiss = viewModel::dismissGuardian,
            onAskGuardian = ::shareWithGuardian,
            onCreateLock = viewModel::createLock,
            onRequestEmergency = { viewModel.requestEmergency(it) },
            onCancelEmergency = { viewModel.cancelEmergency(it) },
            onUseEmergency = { viewModel.useEmergency(it) },
            onNewPairing = viewModel::newPairing,
            onConfirmPairing = viewModel::confirmPairing,
            onFinishPairing = viewModel::finishPairing,
            onRemoveGuardian = viewModel::removeGuardian,
            onStartExam = { viewModel.startExam(it) },
            onContinueUninstall = { viewModel.continueUninstall() },
            onStopUninstall = { viewModel.stopUninstall() },
            onReinstall = ::openStore,
            onForgetVaultApp = { viewModel.forgetVaultApp(it) },
            onClearVault = { viewModel.clearVault() },
            onOpenVpnSettings = { attempt { startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
            onCaptureScreen = { graph.guardCapture.arm() },
            onShareCapture = ::shareCapture,
            onClearCapture = { graph.guardCapture.clear() },
            onDynamicColorChange = viewModel::setDynamicColor,
            onSetAlwaysAllowed = { viewModel.setAlwaysAllowed(it) },
            onShareDiagnostics = ::shareDiagnostics,
            onHideNotificationsChange = ::setHideNotifications,
            onOpenNotificationAccess = { Health.openNotificationAccess(this) },
            onSetCustomDns = { dns ->
                viewModel.setCustomDns(dns) { if (dns.isSet) askForWebPermissions() }
            },
            onDismissDnsNotice = viewModel::dismissDnsNotice,
            onEnableDeviceAdmin = ::enableDeviceAdmin,
            onDisableDeviceAdmin = ::disableDeviceAdmin,
            onSetAppBlocking = { engine ->
                viewModel.setAppBlocking(engine)
                if (engine == AppBlocking.USAGE_ACCESS) allowNotifications()
            },
            onAllowNotifications = ::allowNotifications,
            onOpenUsageAccess = { Health.openUsageAccess(this) },
            onOpenOverlaySettings = { Health.openOverlaySettings(this) },
            onRequestBatteryUnrestricted = { Health.requestBatteryUnrestricted(this) },
            onRestartWatcher = viewModel::restartWatcher,
            onSaveFocusPreset = viewModel::saveFocusPreset,
            onRenameFocusPreset = viewModel::renameFocusPreset,
            onDeleteFocusPreset = viewModel::deleteFocusPreset,
        )
        jump = jumpFrom(intent)
        if (savedInstanceState == null) handleUninstall(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                graph.examController.confirm.collect { request ->
                    if (request == null) return@collect
                    graph.examController.launched(request.pkg)
                    try {
                        if (request.direct) directUninstall.launch(request.intent) else startActivity(request.intent)
                    } catch (e: RuntimeException) {
                        graph.examController.launchFailed(request.pkg)
                    }
                }
            }
        }
        val versionName = "${BuildConfigInfo.versionName(this)} · ${BuildIdentity.read(this).label}"
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            state?.let { current ->
                SystemBarsEffect(this, isDarkTheme(current.config.themeMode))
                FocusGuardTheme(current.config.themeMode, current.config.dynamicColor) {
                    CompositionLocalProvider(
                        LocalAppIcons provides graph.installedApps::icon,
                        LocalIs24Hour provides DateFormat.is24HourFormat(this),
                        LocalClock provides graph::now,
                    ) {
                        AppRoot(current, versionName, actions, jump = jump, onJumped = { jump = null })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        jumpFrom(intent)?.let { jump = it }
        handleUninstall(intent)
    }

    private fun jumpFrom(intent: Intent?): Jump? = when (intent?.getStringExtra(EXTRA_TAB)) {
        TAB_FOCUS -> Jump.FOCUS
        TAB_LOCKS -> Jump.LOCKS
        TAB_EXAM -> Jump.EXAM
        else -> null
    }

    private fun handleUninstall(intent: Intent?) {
        val pkg = intent?.getStringExtra(EXTRA_UNINSTALL) ?: return
        intent.removeExtra(EXTRA_UNINSTALL)
        viewModel.uninstallAgain(pkg)
    }

    private fun setHideNotifications(on: Boolean) {
        viewModel.setHideNotifications(on)
        if (on && !Health.notificationAccess(this)) Health.openNotificationAccess(this)
    }

    private fun shareDiagnostics(report: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "FocusGuard diagnostics")
            .putExtra(Intent.EXTRA_TEXT, report)
        attempt { startActivity(Intent.createChooser(send, "Share report")) }
    }

    private fun shareCapture() {
        val done = graph.guardCapture.state.value as? CaptureState.Done ?: return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "FocusGuard screen capture: ${done.snapshot.pkg}")
            .putExtra(Intent.EXTRA_TEXT, CaptureJson.encode(done.snapshot))
        attempt { startActivity(Intent.createChooser(send, "Share capture")) }
    }

    private fun openStore(pkg: String) {
        val market = Intent(Intent.ACTION_VIEW, "market://details?id=$pkg".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(market)
        } catch (e: ActivityNotFoundException) {
            attempt { startActivity(Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$pkg".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    private fun shareWithGuardian(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        attempt { startActivity(Intent.createChooser(send, "Ask your guardian")) }
    }

    private fun startFocus(prefs: FocusPrefs, goal: String) {
        viewModel.startFocus(prefs, goal)
        val needsNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotifications) attempt { focusNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    private fun launchApp(pkg: String) {
        val launch = graph.installedApps.launchIntent(pkg) ?: return
        attempt { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun allowNotifications() {
        if (Health.notificationsAllowed(this)) return
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) attempt { watchNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) } else Health.openNotificationSettings(this)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun turnOnWebBlocking() {
        viewModel.setWebBlocking(true)
        askForWebPermissions()
    }

    private fun askForWebPermissions() {
        val needsNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotifications) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else askForVpnConsent()
    }

    private fun askForVpnConsent() {
        when (val consent = VpnConsent.of(this)) {
            is VpnConsent.Needed -> attempt { vpnConsent.launch(consent.intent) }
            VpnConsent.Granted, VpnConsent.Unavailable -> graph.vpnController.retry()
        }
    }

    private fun openPrivateDnsSettings() {
        attempt { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun enableDeviceAdmin() {
        attempt { deviceAdminConsent.launch(DeviceAdmin.activateIntent(this)) }
    }

    private fun disableDeviceAdmin() {
        lifecycleScope.launch {
            deactivateAdminIfActive()
            viewModel.refresh()
        }
    }

    private fun openUninstall() {
        lifecycleScope.launch {
            deactivateAdminIfActive()
            attempt { startActivity(Intent(Intent.ACTION_DELETE, "package:$packageName".toUri())) }
        }
    }

    private suspend fun deactivateAdminIfActive() {
        if (!DeviceAdmin.isActive(this)) return
        DeviceAdmin.deactivate(this)
        repeat(10) {
            if (!DeviceAdmin.isActive(this)) return
            delay(50)
        }
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_FOCUS = "focus"
        const val TAB_LOCKS = "locks"
        const val TAB_EXAM = "exam"
        const val EXTRA_UNINSTALL = "uninstall"
    }
}
