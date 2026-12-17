package com.focusguard.app.ui.today

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.focusguard.app.ui.components.NavRow
import androidx.compose.material.icons.outlined.Inventory2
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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.NotificationsPaused
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.focusguard.app.ui.lock.LockSummaryCard
import com.focusguard.core.lock.Lock
import com.focusguard.core.model.Blocklist
import com.focusguard.core.model.DayUsage
import com.focusguard.core.model.FocusSession
import com.focusguard.app.ui.focus.rememberNow
import com.focusguard.app.ui.format.TimeText
import com.focusguard.app.system.HealthState
import com.focusguard.app.ui.nav.LocalIs24Hour
import com.focusguard.app.ui.web.WebAction
import com.focusguard.app.ui.web.WebStatusCard
import com.focusguard.app.ui.web.describe
import com.focusguard.app.vpn.WebState
import com.focusguard.app.vpn.WebStatus
import java.time.ZoneId
import com.focusguard.app.ui.components.ActionTile
import com.focusguard.app.ui.components.CardShape
import com.focusguard.app.ui.components.Mascot
import com.focusguard.app.ui.components.MascotPose
import com.focusguard.app.ui.components.PromiseRow
import com.focusguard.app.ui.components.ScreenHeader
import com.focusguard.app.ui.components.SectionCard

data class TodayUi(
    val health: HealthState,
    val hasBlocks: Boolean,
    val blockedNow: Int,
    val blocksToday: Int,
    val web: WebStatus = WebStatus(),
    val session: FocusSession? = null,
    val today: DayUsage? = null,
    val locks: List<Lock> = emptyList(),
    val lists: List<Blocklist> = emptyList(),
    val now: Long = 0L,
    val vaultCount: Int = 0,
    val examRunning: Boolean = false,
    val hideNotifications: Boolean = false,
    val hasGuardian: Boolean = false,
)

data class TurnedOn(val title: String, val detail: String, val icon: ImageVector, val target: TurnedOnTarget, val short: String = title)

enum class TurnedOnTarget { BLOCKS, WEBSITES, SETTINGS, PROTECTION, APP_BLOCKING }

fun TodayUi.turnedOn(): List<TurnedOn> = buildList {
    val on = lists.filter { it.enabled && !it.isEmpty }
    if (on.isNotEmpty()) {
        add(TurnedOn("Block lists", namesText(on.map { it.name }) + " · switch each one on or off in Blocks", Icons.Outlined.Block, TurnedOnTarget.BLOCKS, plural(on.size, "list")))
    }
    if (web.state in setOf(WebState.ON, WebState.STARTING, WebState.WAITING)) {
        val parts = listOfNotNull(
            if (web.state == WebState.WAITING) "Waits for your schedule" else "Blocks sites in every browser and app",
            "Custom DNS".takeIf { web.usesCustomDns },
            "Strict mode".takeIf { web.strict },
        )
        add(TurnedOn("Website blocking", parts.joinToString(" · "), Icons.Outlined.Language, TurnedOnTarget.WEBSITES, "Websites"))
    }
    if (hideNotifications) {
        add(TurnedOn("Hiding notifications", "From apps that are blocked right now · in Settings", Icons.Outlined.NotificationsPaused, TurnedOnTarget.SETTINGS, "Quiet alerts"))
    }
    if (health.protectionOn) {
        add(TurnedOn("FocusGuard Protection", "Covers FocusGuard's own settings during your lock · turns itself off when it ends", Icons.Outlined.Shield, TurnedOnTarget.PROTECTION, "Protection"))
    }
    if (health.deviceAdmin) {
        val detail = if (locks.any { it.guard }) "FocusGuard can't be uninstalled until your lock ends" else "FocusGuard can't be uninstalled until you turn this off"
        add(TurnedOn("Uninstall shield", detail, Icons.Outlined.AdminPanelSettings, TurnedOnTarget.PROTECTION, "Shield"))
    }
    if (web.alwaysOn) {
        add(TurnedOn("Always-on VPN", "Set in Android's VPN settings · steps to turn it off are in Lock protection", Icons.Outlined.VpnLock, TurnedOnTarget.PROTECTION, "Always-on"))
    }
    if (hasGuardian) {
        add(TurnedOn("Guardian", "Their code can end a lock early or give a break · in Settings", Icons.Outlined.Groups, TurnedOnTarget.SETTINGS))
    }
    if (health.usageEngine) {
        add(TurnedOn("Payment-app friendly blocking", "Closes blocked apps without Accessibility, so payment apps keep working", Icons.Outlined.Payments, TurnedOnTarget.APP_BLOCKING, "Payment-app friendly"))
    }
}

fun namesText(names: List<String>): String = when (names.size) {
    0 -> ""
    1, 2 -> names.joinToString(" and ")
    else -> "${names.take(2).joinToString(", ")} and ${names.size - 2} more"
}

enum class ShieldStatus { OFF, STOPPED, EMPTY, ON }

fun TodayUi.status(): ShieldStatus = when {
    !health.engineReady -> ShieldStatus.OFF
    !health.engineRunning -> ShieldStatus.STOPPED
    !hasBlocks -> ShieldStatus.EMPTY
    else -> ShieldStatus.ON
}

@Composable
fun TodayScreen(
    ui: TodayUi,
    onTurnOn: () -> Unit,
    onStartFocus: () -> Unit,
    onExamMode: () -> Unit,
    onBlockApps: () -> Unit,
    onGuardian: () -> Unit,
    onWebAction: (WebAction) -> Unit = {},
    onInsights: () -> Unit = {},
    onLocks: () -> Unit = {},
    onOpenProtectionSettings: () -> Unit = {},
    onOpen: (TurnedOnTarget) -> Unit = {},
    now: Long = System.currentTimeMillis(),
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Today")
        val session = ui.session
        if (session != null && ui.health.protecting) FocusHero(session, onStartFocus) else StatusHero(ui, onTurnOn, onBlockApps)
        val turnedOn = ui.turnedOn()
        if (turnedOn.isNotEmpty()) StatusPills(turnedOn, onOpen)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile("Start focus", "Only the apps you choose", Icons.Outlined.Timer, Modifier.weight(1f), onStartFocus)
            ActionTile("Exam mode", if (ui.examRunning) "Exam lock running" else "Lock in until exams end", Icons.Outlined.School, Modifier.weight(1f), onExamMode)
        }
        if (ui.web.needsAction) WebStatusCard(ui.web, ui.web.describe(now, ZoneId.systemDefault(), LocalIs24Hour.current), onWebAction)
        if (ui.locks.isNotEmpty()) LockSummaryCard(ui.locks, ui.lists, ui.now, onLocks)
        if (ui.locks.any { it.guard } && !ui.health.protectionOn && !ui.health.usageEngine) {
            SectionCard(
                title = "Finish protecting your lock",
                subtitle = "Switch on FocusGuard Protection in Accessibility. It turns itself off when the lock ends. Some payment apps, like Google Pay, may refuse payments while it's on.",
            ) {
                Button(onClick = onOpenProtectionSettings, modifier = Modifier.fillMaxWidth()) { Text("Switch on FocusGuard Protection") }
            }
        }
        if (ui.vaultCount > 0 && !ui.examRunning) {
            SectionCard {
                NavRow(
                    "Exam Vault",
                    if (ui.vaultCount == 1) "Your exam is over. 1 app to reinstall" else "Your exam is over. ${ui.vaultCount} apps to reinstall",
                    Icons.Outlined.Inventory2,
                    onClick = onExamMode,
                )
            }
        }
        UsageCard(ui.today, onInsights)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile("Websites", "Custom DNS, strict mode, recently blocked", Icons.Outlined.Language, Modifier.weight(1f)) { onOpen(TurnedOnTarget.WEBSITES) }
            ActionTile("Guardian", if (ui.hasGuardian) "Set up · manage in Settings" else "Friend or parent unlock", Icons.Outlined.Groups, Modifier.weight(1f), onGuardian)
        }
        SectionCard(title = "You stay in control") {
            PromiseRow(Icons.Outlined.CheckCircle, "No lock running? Uninstall FocusGuard any time.")
            PromiseRow(Icons.Outlined.LockClock, "Every lock ends on time and has an emergency exit.")
            PromiseRow(Icons.Outlined.PhoneAndroid, "Phone, messages, camera and Settings always work.")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusPills(items: List<TurnedOn>, onOpen: (TurnedOnTarget) -> Unit) {
    var details by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item ->
            AssistChip(
                onClick = { onOpen(item.target) },
                label = { Text(item.short) },
                leadingIcon = { Icon(item.icon, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                modifier = Modifier.semantics { contentDescription = "${item.title} is on. ${item.detail}" },
            )
        }
        AssistChip(
            onClick = { details = true },
            label = { Text("What's on") },
            leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
        )
    }
    if (details) {
        AlertDialog(
            onDismissRequest = { details = false },
            title = { Text("Turned on") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Tap one to change it or turn it off.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    items.forEach { item ->
                        NavRow(item.title, item.detail, item.icon, onClick = {
                            details = false
                            onOpen(item.target)
                        })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { details = false }) { Text("Close") } },
        )
    }
}

private data class HeroContent(
    val pose: MascotPose,
    val title: String,
    val body: String,
    val action: String?,
)

@Composable
private fun StatusHero(ui: TodayUi, onTurnOn: () -> Unit, onBlockApps: () -> Unit) {
    val status = ui.status()
    val content = when (status) {
        ShieldStatus.OFF -> if (ui.health.usageEngine) {
            HeroContent(
                MascotPose.SLEEPING, "Protection is off",
                "Give FocusGuard Usage access and let it open its block screen, so your blocks can work.", "Set it up",
            )
        } else {
            HeroContent(
                MascotPose.SLEEPING, "Protection is off",
                "Turn on the FocusGuard app blocker in Accessibility so your blocks can work.", "Turn on",
            )
        }
        ShieldStatus.STOPPED -> if (ui.health.usageEngine) {
            HeroContent(
                MascotPose.SLEEPING, "App blocking paused",
                "Android stopped FocusGuard's app blocking. Your websites are still blocked. Start it again.", "Start again",
            )
        } else {
            HeroContent(
                MascotPose.SLEEPING, "Protection stopped",
                "Android stopped the app blocker. Turn FocusGuard off and on again in Accessibility settings.", "Open settings",
            )
        }
        ShieldStatus.EMPTY -> HeroContent(
            MascotPose.SHIELD, "Ready, nothing to block yet",
            "Pick the apps that pull you in and FocusGuard will close them.", "Add distractions",
        )
        ShieldStatus.ON -> HeroContent(
            MascotPose.SHIELD, "Shield on",
            "${plural(ui.blockedNow, "app")} blocked right now · ${plural(ui.blocksToday, "block")} today" + webLine(ui.web), null,
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascot(content.pose, 56.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(content.title, style = MaterialTheme.typography.titleLarge)
                    Text(content.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (content.action != null) {
                Button(
                    onClick = if (status == ShieldStatus.EMPTY) onBlockApps else onTurnOn,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(content.action) }
            }
        }
    }
}

@Composable
private fun FocusHero(session: FocusSession, onOpen: () -> Unit) {
    val now = rememberNow()
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascot(MascotPose.EXAM, 72.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Focus · ${TimeText.countdown(session.remainingMs(now))} left", style = MaterialTheme.typography.titleLarge)
                    Text(
                        session.goal.ifBlank { if (session.allowOnly) "Only your focus apps work" else "Your chosen lists are blocked" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text("Open session") }
        }
    }
}

@Composable
private fun UsageCard(today: DayUsage?, onInsights: () -> Unit) {
    SectionCard(title = "Today so far") {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Figure("Screen time", TimeText.durationMs(today?.screenMs ?: 0), Modifier.weight(1f))
            Figure("Opens", (today?.totalOpens ?: 0).toString(), Modifier.weight(1f))
            Figure("Focus", TimeText.durationMs(today?.focusMs ?: 0), Modifier.weight(1f))
        }
        TextButton(onClick = onInsights) {
            Icon(Icons.Outlined.Insights, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("See insights")
        }
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

fun webLine(web: WebStatus): String = when (web.state) {
    WebState.ON -> "\nWebsites blocked in every browser and app"
    WebState.STARTING -> "\nWebsite blocking is starting"
    WebState.WAITING -> "\nWebsite blocking waits for your schedule"
    WebState.OFF -> "\nWebsite blocking is off"
    else -> ""
}

fun plural(count: Int, word: String): String = "$count $word${if (count == 1) "" else "s"}"
