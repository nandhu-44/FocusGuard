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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.components.CardShape
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.core.model.AppBlocking

fun HealthState.engineTitle(): String = if (usageEngine) "Payment-app friendly" else "Instant"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBlockingScreen(
    health: HealthState,
    showRestrictedHelp: Boolean,
    onBack: () -> Unit,
    onChoose: (AppBlocking) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenOverlay: () -> Unit,
    onBattery: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onRestart: () -> Unit,
    onAllowNotifications: () -> Unit = {},
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("How FocusGuard closes apps") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            EngineOption(
                selected = !health.usageEngine,
                title = "Instant, uses Accessibility",
                body = "Closes blocked apps the moment they open, and can protect FocusGuard's own settings during a lock. " +
                    "Some payment apps, like Google Pay and super.money, refuse to work while it's on.",
                onClick = { onChoose(AppBlocking.ACCESSIBILITY) },
            )
            EngineOption(
                selected = health.usageEngine,
                title = "Payment-app friendly, uses Usage access",
                body = "Checks the app in front about once a second while your screen is on, so a blocked app can show for a moment. " +
                    "Works with payment apps that refuse Accessibility. During a lock, protection covers uninstalling only.",
                onClick = { onChoose(AppBlocking.USAGE_ACCESS) },
            )
            if (health.usageEngine) {
                UsageSetup(health, showRestrictedHelp, onOpenUsageAccess, onOpenOverlay, onBattery, onOpenAppInfo, onRestart, onOpenAccessibility, onAllowNotifications)
            } else {
                AccessibilitySetup(health, showRestrictedHelp, onOpenAccessibility, onOpenAppInfo)
            }
        }
    }
}

@Composable
private fun EngineOption(selected: Boolean, title: String, body: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = CardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StatusLine(title: String, ok: Boolean, okText: String, offText: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(
            if (ok) okText else offText,
            style = MaterialTheme.typography.labelLarge,
            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun UsageSetup(
    health: HealthState,
    showRestrictedHelp: Boolean,
    onOpenUsageAccess: () -> Unit,
    onOpenOverlay: () -> Unit,
    onBattery: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onRestart: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onAllowNotifications: () -> Unit,
) {
    SectionCard(title = "Set it up") {
        StatusLine("Usage access", health.usageAccess, "Allowed", "Not allowed")
        Text(
            "Lets FocusGuard see which app is in front. It never sees what's on your screen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!health.usageAccess) Button(onClick = onOpenUsageAccess, modifier = Modifier.fillMaxWidth()) { Text("Allow Usage access") }
        StatusLine("Open the block screen", health.overlayAllowed, "Allowed", "Not allowed")
        Text(
            "Android calls this \"Display over other apps\". FocusGuard never draws over other apps; Android needs this switch before an app can open its own block screen from the background.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!health.overlayAllowed) Button(onClick = onOpenOverlay, modifier = Modifier.fillMaxWidth()) { Text("Allow opening the block screen") }
        if (showRestrictedHelp && (!health.usageAccess || !health.overlayAllowed)) {
            PromiseRow(Icons.Outlined.Info, "If a switch is greyed out, tap it once first. Then open App info, tap ⋮, choose \"Allow restricted settings\", and try again.")
            OutlinedButton(onClick = onOpenAppInfo, modifier = Modifier.fillMaxWidth()) { Text("Open App info") }
        }
        StatusLine("Notifications", health.notificationsAllowed, "Allowed", "Off")
        Text(
            "Shows that app blocking is on, and tells you if your phone ever holds back the block screen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!health.notificationsAllowed) OutlinedButton(onClick = onAllowNotifications, modifier = Modifier.fillMaxWidth()) { Text("Allow notifications") }
        StatusLine("Battery", health.batteryUnrestricted, "Unrestricted", "Optional")
        Text(
            "Optional. Stops Android from pausing app blocking to save battery. Checking costs very little, and only while your screen is on.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!health.batteryUnrestricted) OutlinedButton(onClick = onBattery, modifier = Modifier.fillMaxWidth()) { Text("Let it run in the background") }
    }
    if (health.engineReady && !health.watcherRunning) {
        SectionCard(
            title = "App blocking isn't running",
            subtitle = if (health.watcherRefused) "Android wouldn't start it in the background. Start it again here, while FocusGuard is open. Your websites and services are still blocked."
            else "Android stopped it or hasn't started it yet. Your websites and services are still blocked.",
        ) {
            Button(onClick = onRestart, modifier = Modifier.fillMaxWidth()) { Text("Start it again") }
            PromiseRow(Icons.Outlined.BatteryChargingFull, "On Samsung phones, also add FocusGuard under Settings → Battery → Background usage limits → Never sleeping apps.")
            if (!health.batteryUnrestricted) PromiseRow(Icons.Outlined.BatteryChargingFull, "Letting FocusGuard run in the background keeps this from happening.")
        }
    }
    if (health.blockHeldBack) {
        SectionCard(
            title = "Your phone held back the block screen",
            subtitle = "Some phones add their own switch for this, often called \"Display pop-up windows while running in the background\". " +
                "Open App info, then look under Other permissions. Until then, FocusGuard shows a notification instead.",
        ) {
            OutlinedButton(onClick = onOpenAppInfo, modifier = Modifier.fillMaxWidth()) { Text("Open App info") }
        }
    }
    if (health.accessibilityEnabled || health.protectionEnabled) {
        SectionCard(
            title = "Accessibility is still on",
            subtitle = "Payment apps check for it. Turn both FocusGuard switches off in Accessibility; Usage access does the blocking now.",
        ) {
            OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) { Text("Open Accessibility settings") }
        }
    }
    SectionCard {
        PromiseRow(Icons.Outlined.Payments, "If Google Pay already refused a payment, restart your phone once. It remembers the last check until a restart.")
        PromiseRow(Icons.Outlined.VisibilityOff, "FocusGuard only learns which app is in front. Nothing leaves your phone.")
        PromiseRow(Icons.Outlined.RestartAlt, "Android shows a silent notification while app blocking runs. You can hide it in the app's notification settings.")
    }
}

@Composable
private fun AccessibilitySetup(
    health: HealthState,
    showRestrictedHelp: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenAppInfo: () -> Unit,
) {
    SectionCard(title = "Set it up") {
        StatusLine("FocusGuard in Accessibility", health.accessibilityEnabled, if (health.serviceRunning) "On" else "Starting", "Off")
        Text(
            "FocusGuard only sees which app opens, never what's on your screen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!health.accessibilityEnabled) Button(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) { Text("Open Accessibility settings") }
        if (health.needsRestart) {
            Text(
                "Android stopped it. Turn FocusGuard off and on again in Accessibility settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) { Text("Open Accessibility settings") }
        }
        if (showRestrictedHelp && !health.accessibilityEnabled) {
            PromiseRow(Icons.Outlined.Info, "If the switch is greyed out, open App info, tap ⋮, then \"Allow restricted settings\", and try again.")
            OutlinedButton(onClick = onOpenAppInfo, modifier = Modifier.fillMaxWidth()) { Text("Open App info") }
        }
    }
}
