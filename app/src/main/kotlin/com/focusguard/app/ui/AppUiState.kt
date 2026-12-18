package com.focusguard.app.ui

import com.focusguard.core.model.FocusPreset
import com.focusguard.app.exam.ExamDraft
import com.focusguard.app.guard.CaptureState
import com.focusguard.app.lock.GuardianAction
import com.focusguard.app.lock.Pairing
import com.focusguard.app.system.AppInfo
import com.focusguard.app.system.HealthState
import com.focusguard.app.vpn.WebStatus
import com.focusguard.core.model.AppBlocking
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.Config
import com.focusguard.core.model.CustomDns
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.FocusPrefs
import com.focusguard.core.model.FocusSession
import com.focusguard.core.exam.Exam
import com.focusguard.core.exam.ExamMachine
import com.focusguard.core.exam.VaultApp
import com.focusguard.core.lock.Lock
import com.focusguard.core.lock.LockMachine
import com.focusguard.core.model.Goal
import com.focusguard.core.model.RuntimeState
import com.focusguard.core.model.ThemeMode
import com.focusguard.core.net.BlockedLookup

data class AppUiState(
    val config: Config,
    val health: HealthState = HealthState(),
    val blocksToday: Int = 0,
    val blockedNow: Int = 0,
    val apps: List<AppInfo> = emptyList(),
    val appsLoaded: Boolean = false,
    val servicePackages: Map<String, String> = emptyMap(),
    val essentials: Set<String> = emptySet(),
    val showRestrictedHelp: Boolean = true,
    val web: WebStatus = WebStatus(),
    val recentLookups: List<BlockedLookup> = emptyList(),
    val session: FocusSession? = null,
    val days: List<DayUsage> = emptyList(),
    val quickApps: List<String> = emptyList(),
    val labels: Map<String, String> = emptyMap(),
    val runtime: RuntimeState = RuntimeState(),
    val now: Long = 0L,
    val guardian: GuardianUi = GuardianUi(),
    val pairing: PairingUi = PairingUi(),
    val serviceApps: Map<String, List<AppInfo>> = emptyMap(),
    val serviceAppsLoaded: Boolean = false,
    val capture: CaptureState = CaptureState.Idle,
    val debugTools: Boolean = false,
) {
    val today: DayUsage? get() = days.lastOrNull()
    val activeLocks: List<Lock> get() = LockMachine.active(runtime, now)
    val lockedLists: Set<String> get() = LockMachine.lockedLists(runtime, now)
    val hasGuardian: Boolean get() = runtime.partner != null
    val sessionLock: Lock? get() = LockMachine.sessionLock(runtime, now)

    val runningExam: Exam? get() = ExamMachine.running(runtime, now)
    val guardedLock: Lock? get() = LockMachine.guarded(runtime, now)
    val vault: List<VaultApp> get() = runtime.vault
    val examReusableListId: String? get() = ExamMachine.reusableList(config, lockedLists)?.id
    val appLabels: Map<String, String> get() = labels + serviceApps.values.flatten().associate { it.pkg to it.label } + apps.associate { it.pkg to it.label }

    fun lockOf(listId: String): Lock? = LockMachine.lockOf(runtime, listId, now)
}

data class GuardianRequest(val title: String, val body: String, val action: GuardianAction)

data class GuardianUi(
    val request: GuardianRequest? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val noGuardian: Boolean = false,
)

fun looseningRequest(title: String, reasons: List<String>, hasGuardian: Boolean, transform: (Config) -> Config): GuardianUi {
    val change = "This change ${reasons.joinToString("; ")}, and a lock is running."
    val action = GuardianAction.SaveConfig(transform)
    return if (hasGuardian) {
        GuardianUi(GuardianRequest(title, "$change Your guardian's code lets it through.", action))
    } else {
        GuardianUi(GuardianRequest(title, "$change It can wait until the lock ends, or the emergency exit can end the lock early.", action), noGuardian = true)
    }
}

data class PairingUi(val busy: Boolean = false, val recovery: String? = null, val error: String? = null)

class LockDraft(
    val listIds: Set<String>,
    val endsAt: Long?,
    val cooldownHours: Int,
    val strictDns: Boolean,
    val guard: Boolean = true,
)

class AppActions(
    val onFinishOnboarding: (Goal, Set<String>) -> Unit = { _, _ -> },
    val onThemeChange: (ThemeMode) -> Unit = {},
    val onUninstall: () -> Unit = {},
    val onOpenAccessibility: () -> Unit = {},
    val onOpenProtectionSettings: () -> Unit = {},
    val onOpenAppInfo: (String?) -> Unit = {},
    val onSaveBlocklist: (Blocklist, () -> Unit) -> Unit = { _, done -> done() },
    val onDeleteBlocklist: (String, () -> Unit) -> Unit = { _, done -> done() },
    val onToggleBlocklist: (String, Boolean) -> Unit = { _, _ -> },
    val onLoadApps: () -> Unit = {},
    val onTurnOnWebBlocking: () -> Unit = {},
    val onSetWebBlocking: (Boolean) -> Unit = {},
    val onSetStrictDns: (Boolean) -> Unit = {},
    val onRetryWebBlocking: () -> Unit = {},
    val onClearRecentLookups: () -> Unit = {},
    val onOpenPrivateDnsSettings: () -> Unit = {},
    val onStartFocus: (FocusPrefs, String) -> Unit = { _, _ -> },
    val onStopFocus: () -> Unit = {},
    val onExtendFocus: (Int) -> Unit = {},
    val onLaunchApp: (String) -> Unit = {},
    val onGuardian: (GuardianRequest) -> Unit = {},
    val onGuardianCode: (String) -> Unit = {},
    val onGuardianDismiss: () -> Unit = {},
    val onAskGuardian: (String) -> Unit = {},
    val onCreateLock: (LockDraft) -> Unit = {},
    val onRequestEmergency: (String) -> Unit = {},
    val onCancelEmergency: (String) -> Unit = {},
    val onUseEmergency: (String) -> Unit = {},
    val onNewPairing: () -> Pairing? = { null },
    val onConfirmPairing: (Pairing, String, String?) -> Unit = { _, _, _ -> },
    val onFinishPairing: () -> Unit = {},
    val onRemoveGuardian: () -> Unit = {},
    val onStartExam: (ExamDraft) -> Unit = {},
    val onContinueUninstall: () -> Unit = {},
    val onStopUninstall: () -> Unit = {},
    val onReinstall: (String) -> Unit = {},
    val onForgetVaultApp: (String) -> Unit = {},
    val onClearVault: () -> Unit = {},
    val onOpenVpnSettings: () -> Unit = {},
    val onCaptureScreen: () -> Unit = {},
    val onShareCapture: () -> Unit = {},
    val onClearCapture: () -> Unit = {},
    val onDynamicColorChange: (Boolean) -> Unit = {},
    val onSetAlwaysAllowed: (Set<String>) -> Unit = {},
    val onShareDiagnostics: (String) -> Unit = {},
    val onHideNotificationsChange: (Boolean) -> Unit = {},
    val onOpenNotificationAccess: () -> Unit = {},
    val onSetCustomDns: (CustomDns) -> Unit = {},
    val onDismissDnsNotice: () -> Unit = {},
    val onEnableDeviceAdmin: () -> Unit = {},
    val onDisableDeviceAdmin: () -> Unit = {},
    val onSetAppBlocking: (AppBlocking) -> Unit = {},
    val onOpenUsageAccess: () -> Unit = {},
    val onOpenOverlaySettings: () -> Unit = {},
    val onRequestBatteryUnrestricted: () -> Unit = {},
    val onAllowNotifications: () -> Unit = {},
    val onRestartWatcher: () -> Unit = {},
    val onSaveFocusPreset: (FocusPreset) -> Unit = {},
    val onRenameFocusPreset: (String, String) -> Unit = { _, _ -> },
    val onDeleteFocusPreset: (String) -> Unit = {},
)
