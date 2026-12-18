package com.focusguard.app.ui.onboarding

import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.RadioButton
import com.focusguard.core.model.AppBlocking
import com.focusguard.app.system.HealthState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.focusguard.core.catalog.ServiceCatalog
import com.focusguard.core.model.Goal
import com.focusguard.app.ui.components.CardShape
import com.focusguard.app.ui.components.IconBadge
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.SectionCard
import com.focusguard.app.ui.components.ServiceChip
import com.focusguard.app.ui.theme.LocalExtraColors

private data class GoalOption(val goal: Goal, val title: String, val body: String, val icon: ImageVector)

private val goalOptions = listOf(
    GoalOption(Goal.DAILY_GUARD, "Daily guard", "Cut down on distracting apps and sites, every day.", Icons.Outlined.Shield),
    GoalOption(Goal.EXAM_LOCK_IN, "Exam lock-in", "Lock distractions away until your exams are over.", Icons.Outlined.School),
    GoalOption(Goal.GUARDIAN, "Guardian-controlled", "A friend or parent holds the code to unlock early.", Icons.Outlined.Groups),
)

private const val STEPS = 3

@Composable
fun OnboardingScreen(
    servicePackages: Map<String, String>,
    accessibilityOn: Boolean,
    showRestrictedHelp: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onFinish: (Goal, Set<String>) -> Unit,
    startStep: Int = 0,
    initialGoal: Goal? = null,
    webConsented: Boolean = false,
    onAllowWebBlocking: () -> Unit = {},
    health: HealthState = HealthState(accessibilityEnabled = accessibilityOn),
    onChooseEngine: (AppBlocking) -> Unit = {},
    onOpenUsageAccess: () -> Unit = {},
    onOpenOverlay: () -> Unit = {},
    onBattery: () -> Unit = {},
    onAllowNotifications: () -> Unit = {},
) {
    var step by rememberSaveable { mutableIntStateOf(startStep) }
    var goal by rememberSaveable { mutableStateOf(initialGoal) }
    val popular = ServiceCatalog.popular()
    var picked by rememberSaveable { mutableStateOf<Set<String>?>(null) }
    val selection = picked ?: popular.filter { it.id in servicePackages }.map { it.id }.toSet()

    key(step) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StepDots(current = step, total = STEPS)
            when (step) {
                0 -> GoalStep(goal, onSelect = { goal = it }, onContinue = { step = 1 })
                1 -> DistractionsStep(
                    selection = selection,
                    servicePackages = servicePackages,
                    onToggle = { id -> picked = if (id in selection) selection - id else selection + id },
                    onBack = { step = 0 },
                    onContinue = { step = 2 },
                )
                else -> ProtectStep(
                    health = health,
                    onChooseEngine = onChooseEngine,
                    onOpenUsageAccess = onOpenUsageAccess,
                    onOpenOverlay = onOpenOverlay,
                    onBattery = onBattery,
                    onAllowNotifications = onAllowNotifications,
                    accessibilityOn = accessibilityOn,
                    showRestrictedHelp = showRestrictedHelp,
                    webConsented = webConsented,
                    onOpenAccessibility = onOpenAccessibility,
                    onOpenAppInfo = onOpenAppInfo,
                    onAllowWebBlocking = onAllowWebBlocking,
                    onBack = { step = 1 },
                    onFinish = { goal?.let { onFinish(it, selection) } },
                )
            }
        }
    }
}

@Composable
private fun StepDots(current: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            Surface(
                shape = CardShape,
                color = if (i <= current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.width(if (i == current) 28.dp else 12.dp).height(6.dp),
            ) {}
        }
    }
}

@Composable
private fun ColumnScope.GoalStep(selected: Goal?, onSelect: (Goal) -> Unit, onContinue: () -> Unit) {
    Mascot(MascotPose.SHIELD, 88.dp, Modifier.align(Alignment.CenterHorizontally))
    Text("Let's lock in", style = MaterialTheme.typography.headlineMedium)
    Text(
        "What do you want FocusGuard to help with? You can change this later.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    goalOptions.forEach { option ->
        val isSelected = option.goal == selected
        Surface(
            modifier = Modifier.fillMaxWidth().selectable(isSelected, role = Role.RadioButton) { onSelect(option.goal) },
            shape = CardShape,
            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(
                if (isSelected) 2.dp else 1.dp,
                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            ),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(option.icon, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surface, 44)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(option.title, style = MaterialTheme.typography.titleMedium)
                    Text(option.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isSelected) {
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Outlined.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    Button(onClick = onContinue, enabled = selected != null, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text("Continue")
    }
}

@Composable
private fun ColumnScope.DistractionsStep(
    selection: Set<String>,
    servicePackages: Map<String, String>,
    onToggle: (String) -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    Text("What pulls you in?", style = MaterialTheme.typography.headlineMedium)
    Text(
        "Pick the apps you lose time to. Apps you have installed are already ticked. You can add any other app later.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ServiceCatalog.popular().forEach { service ->
            ServiceChip(service.name, servicePackages[service.id], service.id in selection) { onToggle(service.id) }
        }
    }
    Text(
        if (selection.isEmpty()) "Nothing picked yet. That's fine, you can add blocks later."
        else "${selection.size} picked. They go into a list called \"Distractions\".",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Continue") }
    TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Back") }
}

@Composable
private fun ColumnScope.ProtectStep(
    health: HealthState,
    onChooseEngine: (AppBlocking) -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenOverlay: () -> Unit,
    onBattery: () -> Unit,
    onAllowNotifications: () -> Unit,
    accessibilityOn: Boolean,
    showRestrictedHelp: Boolean,
    webConsented: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onAllowWebBlocking: () -> Unit,
    onBack: () -> Unit,
    onFinish: () -> Unit,
) {
    Text("Turn on the app blocker", style = MaterialTheme.typography.headlineMedium)
    Text(
        "How should FocusGuard close the apps you block? Either way it only sees which app opens, never what's on your screen.",
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    EngineChoice(
        selected = !health.usageEngine,
        title = "Instant, uses Accessibility",
        body = "Closes blocked apps the moment they open. Some payment apps, like Google Pay and super.money, refuse to work while it's on.",
        onClick = { onChooseEngine(AppBlocking.ACCESSIBILITY) },
    )
    EngineChoice(
        selected = health.usageEngine,
        title = "Payment-app friendly, uses Usage access",
        body = "Checks the app in front about once a second, so a blocked app can show for a moment. Pick this if you pay with UPI apps on this phone.",
        onClick = { onChooseEngine(AppBlocking.USAGE_ACCESS) },
    )
    if (health.usageEngine) {
        SectionCard(title = "Set it up") {
            UsageStep("Usage access", "Lets FocusGuard see which app is in front.", health.usageAccess, "Allow Usage access", onOpenUsageAccess)
            UsageStep(
                "Open the block screen",
                "Android calls this \"Display over other apps\". FocusGuard never draws over other apps; it only needs this to open its block screen.",
                health.overlayAllowed,
                "Allow opening the block screen",
                onOpenOverlay,
            )
            UsageStep(
                "Notifications",
                "Shows that app blocking is on, and tells you if your phone ever holds back the block screen.",
                health.notificationsAllowed,
                "Allow notifications",
                onAllowNotifications,
            )
            UsageStep("Run in the background (optional)", "Stops Android from pausing app blocking to save battery.", health.batteryUnrestricted, "Allow", onBattery, optional = true)
        }
        if (showRestrictedHelp && (!health.usageAccess || !health.overlayAllowed)) {
            SectionCard(title = "Switch greyed out or \"Restricted setting\"?") {
                Text("Tap the greyed-out switch once first. Then open App info, tap ⋮ in the top corner, choose \"Allow restricted settings\", and come back.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onOpenAppInfo, modifier = Modifier.fillMaxWidth()) { Text("Open App info") }
            }
        }
    }
    if (!health.usageEngine) SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                if (accessibilityOn) Icons.Outlined.CheckCircle else Icons.Outlined.Block,
                if (accessibilityOn) MaterialTheme.colorScheme.primary else LocalExtraColors.current.warn,
                MaterialTheme.colorScheme.surface,
                44,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (accessibilityOn) "App blocker is on" else "App blocker is off", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (accessibilityOn) "Your blocks will work right away." else "Open Accessibility, tap FocusGuard and switch it on.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!accessibilityOn) {
            Button(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) { Text("Open Accessibility settings") }
        }
    }
    if (showRestrictedHelp && !accessibilityOn && !health.usageEngine) {
        SectionCard(title = "Switch greyed out or \"Restricted setting\"?") {
            PromiseRow(Icons.Outlined.ErrorOutline, "Android limits apps installed from a file. This is a one-time step.")
            Text(
                "1. Tap OK on the message.\n2. Open App info below, tap ⋮ in the top corner, then \"Allow restricted settings\".\n" +
                    "3. Come back and open Accessibility settings again.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(onClick = onOpenAppInfo, modifier = Modifier.fillMaxWidth()) { Text("Open App info") }
        }
    }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(
                if (webConsented) Icons.Outlined.CheckCircle else Icons.Outlined.Language,
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.surface,
                44,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (webConsented) "Website blocking is ready" else "Block their websites too", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (webConsented) "Sites of the services you picked are blocked in every browser and app."
                    else "Optional. Android asks once; it shows as a VPN, but only DNS lookups go through FocusGuard's on-device filter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!webConsented) {
            OutlinedButton(onClick = onAllowWebBlocking, modifier = Modifier.fillMaxWidth()) { Text("Allow website blocking") }
        }
    }
    SectionCard(title = "You stay in control") {
        PromiseRow(Icons.Outlined.CheckCircle, "No lock running? Uninstall FocusGuard any time.")
        PromiseRow(Icons.Outlined.LockClock, "Every lock ends on time and has an emergency exit.")
        PromiseRow(Icons.Outlined.PhoneAndroid, "Phone, messages, camera and Settings always work.")
    }
    val ready = if (health.usageEngine) health.usageAccess && health.overlayAllowed else accessibilityOn
    Button(onClick = onFinish, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text(if (ready) "Finish" else "Finish, I'll turn it on later")
    }
    TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Back") }
}


@Composable
private fun EngineChoice(selected: Boolean, title: String, body: String, onClick: () -> Unit) {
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
private fun UsageStep(title: String, body: String, done: Boolean, action: String, onAction: () -> Unit, optional: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            if (done) "Done" else if (optional) "Optional" else "Needed",
            style = MaterialTheme.typography.labelLarge,
            color = if (done) MaterialTheme.colorScheme.primary else if (optional) MaterialTheme.colorScheme.onSurfaceVariant else LocalExtraColors.current.warn,
        )
    }
    if (!done) OutlinedButton(onClick = onAction, modifier = Modifier.fillMaxWidth()) { Text(action) }
}
