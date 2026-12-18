package com.focusguard.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.ToggleOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.focusguard.app.guard.CaptureState
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.components.StatusPill
import com.focusguard.app.ui.focus.rememberNow
import com.focusguard.app.ui.lock.untilText
import com.focusguard.app.ui.nav.LocalIs24Hour
import com.focusguard.core.lock.Lock
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProtectionScreen(
    guarded: Lock?,
    alwaysOn: Boolean,
    debugTools: Boolean,
    capture: CaptureState,
    onBack: () -> Unit,
    onOpenVpnSettings: () -> Unit,
    onCapture: () -> Unit,
    onShareCapture: () -> Unit,
    onClearCapture: () -> Unit,
    deviceAdmin: Boolean = false,
    onEnableDeviceAdmin: () -> Unit = {},
    onDisableDeviceAdmin: () -> Unit = {},
    protectionOn: Boolean = false,
    onOpenProtectionSettings: () -> Unit = {},
    usageEngine: Boolean = false,
    onOpenAppBlocking: () -> Unit = {},
) {
    val now = rememberNow()
    val is24h = LocalIs24Hour.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Lock protection") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Mascot(MascotPose.SHIELD, 72.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            when {
                                usageEngine && deviceAdmin -> "Uninstall shield is on"
                                usageEngine -> "Not protecting right now"
                                guarded != null && protectionOn -> "Protected ${guarded.untilText(now, ZoneId.systemDefault(), is24h)}"
                                guarded != null -> "One more step"
                                deviceAdmin -> "Uninstall shield is on"
                                else -> "Not protecting right now"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            when {
                                usageEngine && guarded == null && deviceAdmin -> "The uninstall shield is on. With no lock running, you can still turn it off below or in Android Settings and uninstall FocusGuard any time. Payment-app friendly blocking can't guard FocusGuard's settings pages, even during a lock, because Accessibility stays off for your payment apps."
                                usageEngine -> "Payment-app friendly blocking can't cover FocusGuard's own settings pages. The uninstall shield and Always-on VPN below still work."
                                guarded != null && protectionOn -> "FocusGuard Protection is on. It turns itself off when this lock ends."
                                guarded != null -> "Switch on FocusGuard Protection in Accessibility so this lock is protected. It turns itself off when the lock ends."
                                deviceAdmin -> "The uninstall shield is on, but no lock is running, so you can turn it off below or in Android Settings and uninstall FocusGuard any time."
                                else -> "Start a lock with \"Protect FocusGuard\" on, then switch on FocusGuard Protection. It turns itself off when the lock ends."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (guarded != null && !protectionOn && !usageEngine) {
                    Button(onClick = onOpenProtectionSettings, modifier = Modifier.fillMaxWidth()) { Text("Switch on FocusGuard Protection") }
                }
            }
            SectionCard(
                title = "Payment apps",
                subtitle = if (usageEngine) {
                    "You're using Payment-app friendly blocking, so payment apps keep working. To cover FocusGuard's own settings pages during a lock, switch app blocking to Accessibility."
                } else {
                    "Some payment apps, like Google Pay, refuse payments while any Accessibility service is on, including FocusGuard Protection during a protected lock. To keep them working, choose Payment-app friendly in Settings, App blocker."
                },
            ) {
                OutlinedButton(onClick = onOpenAppBlocking, modifier = Modifier.fillMaxWidth()) { Text("Open App blocker") }
            }
            SectionCard(
                title = "Uninstall shield (Device Admin)",
                subtitle = if (usageEngine) {
                    "While it's on, Android won't uninstall FocusGuard from anywhere, including app stores. During a protected lock, FocusGuard warns you and notes it if the shield is turned off, and it turns itself off when that lock ends. It uses no wipe, lock-screen or password permissions."
                } else {
                    "While it's on, Android won't uninstall FocusGuard from anywhere, including app stores. During a protected lock it can't be turned off, and it turns itself off when that lock ends. It uses no wipe, lock-screen or password permissions."
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Status", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    StatusPill(if (deviceAdmin) "On" else "Off")
                }
                when {
                    !deviceAdmin -> Button(onClick = onEnableDeviceAdmin, modifier = Modifier.fillMaxWidth()) { Text("Turn on uninstall shield") }
                    guarded == null -> OutlinedButton(onClick = onDisableDeviceAdmin, modifier = Modifier.fillMaxWidth()) { Text("Turn off") }
                    else -> Text(
                        "Stays on while your protected lock runs. It turns off automatically when the lock ends or via the emergency exit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SectionCard(
                title = "Always-on VPN",
                subtitle = "Makes website blocking harder to switch off. Set it up while no lock is running.",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Status", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    StatusPill(if (alwaysOn) "On" else "Not seen yet")
                }
                Text(
                    if (alwaysOn) {
                        "To turn it off:\n1. Open VPN settings.\n2. Tap the gear next to FocusGuard.\n3. Turn off Always-on VPN."
                    } else {
                        "1. Open VPN settings.\n2. Tap the gear next to FocusGuard.\n3. Turn on Always-on VPN.\n" +
                            "Leave \"Block connections without VPN\" off, so your internet keeps working when there are no sites to block."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onOpenVpnSettings, modifier = Modifier.fillMaxWidth()) { Text("Open VPN settings") }
            }
            if (!usageEngine) SectionCard(
                title = "Paused while a protected lock runs",
                subtitle = "FocusGuard Protection only looks at Settings, launcher dialogs and installer screens, and only during the lock. It knows FocusGuard's own screens by name and description, in any language.",
            ) {
                PromiseRow(Icons.Outlined.DeleteForever, "Uninstalling FocusGuard")
                PromiseRow(Icons.Outlined.Info, "FocusGuard's App info, where it could be force stopped or cleared")
                PromiseRow(Icons.Outlined.ToggleOff, "Turning off FocusGuard in Accessibility")
                PromiseRow(Icons.Outlined.AdminPanelSettings, "Turning off FocusGuard's uninstall shield")
            }
            SectionCard(title = "Never paused") {
                PromiseRow(Icons.Outlined.Search, "Settings search and every other setting")
                PromiseRow(Icons.Outlined.Apps, "Other apps' pages and uninstalls, including the ones exam mode removes")
                PromiseRow(Icons.Outlined.Security, "Permission and VPN prompts")
                PromiseRow(Icons.Outlined.PhoneAndroid, "Phone, messages and camera")
                PromiseRow(Icons.Outlined.RestartAlt, "If anything ever goes wrong, restarting in safe mode turns FocusGuard off.")
            }
            if (debugTools) CaptureCard(capture, onCapture, onShareCapture, onClearCapture)
        }
    }
}

@Composable
private fun CaptureCard(capture: CaptureState, onCapture: () -> Unit, onShare: () -> Unit, onClear: () -> Unit) {
    SectionCard(
        title = "Screen capture (debug builds)",
        subtitle = "Saves the structure of the next Settings or installer screen you open, so FocusGuard can learn more phones. Only that screen's text is included, and nothing leaves the phone unless you share it.",
    ) {
        when (capture) {
            CaptureState.Idle -> Button(onClick = onCapture, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Capture the next screen")
            }
            is CaptureState.Waiting -> {
                Text("Open the Settings screen within 30 seconds.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            }
            is CaptureState.Done -> {
                Text("Captured ${capture.snapshot.pkg} · ${capture.snapshot.nodes.size} items", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onShare, modifier = Modifier.fillMaxWidth()) { Text("Share capture") }
                OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) { Text("Clear") }
            }
        }
    }
}
