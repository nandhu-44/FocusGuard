package com.focusguard.app.ui.settings

import com.focusguard.app.ui.blocks.AppPickerDialog
import com.focusguard.app.system.AppInfo
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.focusguard.app.ui.lock.untilText
import com.focusguard.app.ui.nav.LocalIs24Hour
import com.focusguard.core.lock.Lock
import java.time.ZoneId
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.focusguard.core.model.ThemeMode
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.web.label
import com.focusguard.app.vpn.WebStatus
import com.focusguard.app.ui.components.NavRow
import com.focusguard.app.ui.components.ScreenHeader
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.components.SwitchRow

fun HealthState.blockerStatus(): String = when {
    !engineReady -> "Off"
    !engineRunning -> "Stopped"
    else -> "On"
}

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    versionName: String,
    health: HealthState,
    onThemeChange: (ThemeMode) -> Unit,
    onUninstall: () -> Unit,
    onOpenAppBlocking: () -> Unit,
    web: WebStatus = WebStatus(),
    onOpenWebsites: () -> Unit = {},
    hasGuardian: Boolean = false,
    locks: List<Lock> = emptyList(),
    now: Long = 0L,
    onLocks: () -> Unit = {},
    onAddGuardian: () -> Unit = {},
    onGuardianActivity: () -> Unit = {},
    onRemoveGuardian: () -> Unit = {},
    lockProtected: Boolean = false,
    onProtection: () -> Unit = {},
    dynamicColor: Boolean = false,
    dynamicColorAvailable: Boolean = false,
    onDynamicColorChange: (Boolean) -> Unit = {},
    alwaysAllowed: Set<String> = emptySet(),
    apps: List<AppInfo> = emptyList(),
    appsLoaded: Boolean = false,
    essentials: Set<String> = emptySet(),
    onLoadApps: () -> Unit = {},
    onSetAlwaysAllowed: (Set<String>) -> Unit = {},
    onDiagnostics: () -> Unit = {},
    hideNotifications: Boolean = false,
    onHideNotificationsChange: (Boolean) -> Unit = {},
    onOpenNotificationAccess: () -> Unit = {},
) {
    val is24h = LocalIs24Hour.current
    var confirmRemove by remember { mutableStateOf(false) }
    var pickingAllowed by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Settings")
        SectionCard(title = "Blocking") {
            NavRow(
                "App blocker",
                when {
                    !health.protecting -> "Tap to set it up"
                    health.usageEngine -> "Payment-app friendly: closes blocked apps within about a second"
                    else -> "Instant: closes blocked apps as they open"
                },
                Icons.Outlined.Block,
                trailing = health.blockerStatus(),
                onClick = onOpenAppBlocking,
            )
            NavRow("Website blocking", "Custom DNS, strict mode and recently blocked sites", Icons.Outlined.Language, trailing = web.label(), onClick = onOpenWebsites)
            NavRow(
                "Never-blocked apps",
                when (alwaysAllowed.size) {
                    0 -> "Phone, messages, camera and Settings always open. Add apps you need, like a bank or a map."
                    1 -> "Phone, messages, camera and Settings, plus 1 app you chose"
                    else -> "Phone, messages, camera and Settings, plus ${alwaysAllowed.size} apps you chose"
                },
                Icons.Outlined.VerifiedUser,
                trailing = alwaysAllowed.size.takeIf { it > 0 }?.toString(),
                onClick = {
                    onLoadApps()
                    pickingAllowed = true
                },
            )
            SwitchRow(
                "Hide notifications from blocked apps",
                "Held back while an app is blocked and shown when the block ends. Calls, alarms, codes and FocusGuard always show.",
                checked = hideNotifications,
                onChange = onHideNotificationsChange,
            )
            if (hideNotifications && !health.notificationAccess) {
                Text(
                    "FocusGuard needs notification access for this. If Android greys out the switch, open App info, tap ⋮, then \"Allow restricted settings\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                if (lockProtected) {
                    Text(
                        "Lock protection may cover Android's page for this until the lock ends. If it does, allow access then.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onOpenNotificationAccess, modifier = Modifier.fillMaxWidth()) { Text("Allow notification access") }
            } else if (hideNotifications && !health.notificationListening) {
                Text(
                    "Android hasn't started it yet. If this stays, switch FocusGuard's notification access off and on.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onOpenNotificationAccess, modifier = Modifier.fillMaxWidth()) { Text("Open notification access") }
            }
        }
        SectionCard(title = "Locks and protection") {
            NavRow(
                "Locks",
                locks.maxByOrNull { it.endsAt ?: Long.MAX_VALUE }?.let { "Locked ${it.untilText(now, ZoneId.systemDefault(), is24h)} · ways to end early" } ?: "Keep lists from being loosened",
                Icons.Outlined.Lock,
                trailing = if (locks.isEmpty()) null else "${locks.size} on",
                onClick = onLocks,
            )
            NavRow(
                "Lock protection",
                when {
                    health.usageEngine && health.deviceAdmin -> "Uninstall shield is on"
                    health.usageEngine -> "Uninstall shield and Always-on VPN for locks"
                    lockProtected && health.protectionOn -> "Protecting FocusGuard until your lock ends"
                    lockProtected -> "Your lock needs FocusGuard Protection switched on"
                    health.deviceAdmin -> "Uninstall shield is on"
                    else -> "FocusGuard Protection, uninstall shield and Always-on VPN for locks"
                },
                Icons.Outlined.AdminPanelSettings,
                trailing = when {
                    health.usageEngine -> if (health.deviceAdmin) "Shield on" else null
                    lockProtected && health.protectionOn -> "On"
                    lockProtected -> "Off"
                    health.deviceAdmin -> "Shield on"
                    else -> null
                },
                onClick = onProtection,
            )
            if (hasGuardian) {
                NavRow("Guardian", "Their authenticator app's code ends locks early or gives a break", Icons.Outlined.Groups, trailing = "On")
                TextButton(onClick = { confirmRemove = true }) { Text("Remove guardian", color = MaterialTheme.colorScheme.error) }
            } else {
                NavRow("Add a guardian", "A friend or parent holds a 6-digit unlock code", Icons.Outlined.Groups, onClick = onAddGuardian)
            }
            NavRow("Lock activity", "Starts, ends, codes and anything odd during a lock", Icons.Outlined.History, onClick = onGuardianActivity)
        }
        SectionCard(title = "Appearance") {
            val modes = listOf(ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light", ThemeMode.SYSTEM to "System")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = themeMode == mode,
                        onClick = { onThemeChange(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    ) { Text(label) }
                }
            }
            if (dynamicColorAvailable) {
                SwitchRow("Wallpaper colors", "Use Material You colors from your wallpaper", checked = dynamicColor, onChange = onDynamicColorChange)
            }
        }
        if (locks.isEmpty()) {
            SectionCard(
                title = "Uninstall FocusGuard",
                subtitle = if (health.deviceAdmin) "No lock is running. This turns off the uninstall shield, then uninstalls." else "No lock is running, so you can uninstall right now.",
            ) {
                OutlinedButton(onClick = onUninstall, modifier = Modifier.fillMaxWidth()) { Text("Uninstall FocusGuard") }
            }
        } else {
            SectionCard(
                title = "Uninstall FocusGuard",
                subtitle = "A lock is running. End it first with " + (if (hasGuardian) "your guardian's code or " else "") + "the emergency exit, then uninstall.",
            ) {
                OutlinedButton(onClick = onLocks, modifier = Modifier.fillMaxWidth()) { Text("See your locks") }
            }
        }
        NavRow("Diagnostics", "A report to share if something seems wrong", Icons.Outlined.BugReport, onClick = onDiagnostics)
        NavRow("About", "FocusGuard $versionName", Icons.Outlined.Info)
        Text(
            "FocusGuard runs entirely on your phone. Nothing is sent to a server.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (pickingAllowed) {
        AppPickerDialog(
            apps = apps,
            loaded = appsLoaded,
            excluded = essentials - alwaysAllowed,
            selected = alwaysAllowed,
            onDone = {
                pickingAllowed = false
                onSetAlwaysAllowed(it)
            },
            onDismiss = { pickingAllowed = false },
        )
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove your guardian?") },
            text = {
                Text(
                    when {
                        locks.isEmpty() -> "Their app's codes stop working on this phone."
                        locks.any { it.endsAt == null } -> "A lock is running, so your guardian's code is needed. Locks that last until your guardian ends them end too."
                        else -> "A lock is running, so your guardian's code is needed."
                    },
                )
            },
            confirmButton = { TextButton(onClick = { confirmRemove = false; onRemoveGuardian() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}
